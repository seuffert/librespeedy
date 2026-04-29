package org.seuffert.net.librespeedy

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicLongArray
import javax.inject.Inject
import javax.inject.Singleton
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Protocol
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

private const val TAG = "LSP-Engine"

data class IpInfo(
    val ip: String,
    val isp: String = "",
)

class SpeedTestException(message: String) : Exception(message)

sealed class ReachabilityResult {
    object Success : ReachabilityResult()
    data class InvalidUrl(val reason: String) : ReachabilityResult()
    object DnsResolutionFailed : ReachabilityResult()
    object ConnectionTimeout : ReachabilityResult()
    data class HttpError(val code: Int) : ReachabilityResult()
    object SslError : ReachabilityResult()
    object ConnectionRefused : ReachabilityResult()
    data class Other(val reason: String) : ReachabilityResult()
}

@Singleton
class SpeedTestEngine @Inject constructor(
    baseClient: OkHttpClient,
    @ApplicationContext context: Context,
) {

    private val perStreamLoggingEnabled = context.resources.getBoolean(R.bool.enable_per_stream_logging)
    private val buildTypeName = context.resources.getString(R.string.build_type_name)

    init {
        Log.d(TAG, "Engine init: buildType=$buildTypeName, perStreamLoggingEnabled=$perStreamLoggingEnabled")
    }

    // Overcome OkHttp's default limits (maxRequestsPerHost=5) which silently queues and throttles parallel streams
    // Enforce HTTP/1.1 to avoid http/2 multiplexing window bottlenecks for pure speed testing
    private val client = baseClient.newBuilder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .dispatcher(Dispatcher().apply {
            maxRequests = 128
            maxRequestsPerHost = 64
        })
        .connectionPool(ConnectionPool(64, 5, TimeUnit.MINUTES))
        .build()

    private val ipv4Client = client.newBuilder().dns(object : Dns {
        override fun lookup(hostname: String): List<InetAddress> =
            Dns.SYSTEM.lookup(hostname).filterIsInstance<Inet4Address>()
    }).build()

    private val ipv6Client = client.newBuilder().dns(object : Dns {
        override fun lookup(hostname: String): List<InetAddress> =
            Dns.SYSTEM.lookup(hostname).filterIsInstance<Inet6Address>()
    }).build()

    private fun getClient(useIpv6: Boolean): OkHttpClient = if (useIpv6) ipv6Client else ipv4Client

    companion object {
        private val OCTET_STREAM: MediaType = "application/octet-stream".toMediaType()

        // Configurable Test Parameters
        const val DOWNLOAD_STREAMS_MAX = 8
        const val DOWNLOAD_STREAMS_START = 4
        const val DOWNLOAD_TEST_DURATION_SEC = 15

        const val UPLOAD_STREAMS_MAX = 4
        const val UPLOAD_STREAMS_START = 4
        const val UPLOAD_TEST_DURATION_SEC = 15

        const val PING_MEASUREMENT_COUNT = 20
        const val PING_DELAY_MS = 50L

        // Additional Suggested Parameters
        const val STREAM_SPAWN_DELAY_MS = 1_000L
        const val PROGRESS_UPDATE_INTERVAL_MS = 500L
        const val DOWNLOAD_CHUNK_SIZE_MB = 100
        const val UPLOAD_PAYLOAD_SIZE_BYTES = 20 * 1024 * 1024
        const val UPLOAD_WRITE_CHUNK_SIZE_BYTES = 64 * 1024
        const val UPLOAD_METRIC_START_DELAY_MS = 750L

        // Estimated overhead factor for typical HTTP(s)/TCP/IP/Ethernet framing over internet.
        // Approx 1500 MTU with ~5% headers overhead (IP/TCP/TLS layers).
        const val PROTOCOL_OVERHEAD_FACTOR = 1.05

        fun calculateMbps(bytes: Long, elapsedSeconds: Double): Double {
            if (elapsedSeconds <= 0) return 0.0
            return (bytes * 8.0) / (elapsedSeconds * 1_000_000.0)
        }
    }

    internal fun baseUrl(serverUrl: String): HttpUrl {
        Log.d(TAG, "baseUrl() parsing: $serverUrl")

        // Trim and normalize the URL
        val url = serverUrl.trim().trimEnd('/')

        // Try to parse as an HttpUrl (this validates the format)
        val httpUrl = try {
            url.toHttpUrl()
        } catch (e: IllegalArgumentException) {
            Log.e(TAG, "baseUrl() - Invalid URL format: $url", e)
            throw SpeedTestException("Invalid URL format: ${e.message}")
        }

        // Validate that it's HTTP or HTTPS
        if (httpUrl.scheme != "http" && httpUrl.scheme != "https") {
            Log.e(TAG, "baseUrl() - Unsupported scheme: ${httpUrl.scheme}")
            throw SpeedTestException("URL must use http:// or https:// scheme, got: ${httpUrl.scheme}")
        }

        // Check if already has /backend path
        val path = httpUrl.encodedPath
        val baseUrlFinal = if (path.endsWith("/backend") || path == "/backend") {
            Log.d(TAG, "baseUrl() - URL already has /backend path")
            httpUrl
        } else {
            // Add /backend to the path
            Log.d(TAG, "baseUrl() - Adding /backend to path")
            httpUrl.newBuilder()
                .addPathSegment("backend")
                .build()
        }

        Log.d(TAG, "baseUrl() result: ${baseUrlFinal.redact()}")
        return baseUrlFinal
    }

    private fun requireSuccess(code: Int, url: String) {
        if (code !in 200..299) {
            throw SpeedTestException("HTTP $code from $url")
        }
    }

    suspend fun checkReachability(serverUrl: String, expectIpv6: Boolean): ReachabilityResult = withContext(Dispatchers.IO) {
        val protocol = if (expectIpv6) "IPv6" else "IPv4"
        Log.d(TAG, "checkReachability($protocol) for: $serverUrl")

        // First, validate the URL format
        val fullUrl = try {
            baseUrl(serverUrl)
        } catch (e: SpeedTestException) {
            Log.d(TAG, "checkReachability($protocol) -> InvalidUrl: ${e.message}")
            return@withContext ReachabilityResult.InvalidUrl(e.message ?: "Invalid URL format")
        }

        val clientType = getClient(expectIpv6)
        val requestUrl = fullUrl.newBuilder()
            .addPathSegment("empty.php")
            .addQueryParameter("r", "warmup")
            .build()

        val request = Request.Builder()
            .url(requestUrl)
            .header("Cache-Control", "no-cache")
            .build()

        return@withContext try {
            clientType.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    Log.d(TAG, "checkReachability($protocol) -> Success (HTTP ${response.code})")
                    ReachabilityResult.Success
                } else {
                    Log.d(TAG, "checkReachability($protocol) -> HttpError (HTTP ${response.code})")
                    ReachabilityResult.HttpError(response.code)
                }
            }
        } catch (_: UnknownHostException) {
            Log.d(TAG, "checkReachability($protocol) -> DnsResolutionFailed")
            ReachabilityResult.DnsResolutionFailed
        } catch (_: java.net.SocketTimeoutException) {
            Log.d(TAG, "checkReachability($protocol) -> ConnectionTimeout")
            ReachabilityResult.ConnectionTimeout
        } catch (e: java.net.ConnectException) {
            // Distinguish between refused and timeout
            if (e.message?.contains("refused", ignoreCase = true) == true) {
                Log.d(TAG, "checkReachability($protocol) -> ConnectionRefused")
                ReachabilityResult.ConnectionRefused
            } else {
                Log.d(TAG, "checkReachability($protocol) -> ConnectionTimeout (ConnectException)")
                ReachabilityResult.ConnectionTimeout
            }
        } catch (_: SSLException) {
            Log.d(TAG, "checkReachability($protocol) -> SslError")
            ReachabilityResult.SslError
        } catch (e: Exception) {
            Log.d(TAG, "checkReachability($protocol) -> Other: ${e.message}")
            ReachabilityResult.Other(e.message ?: "Unknown error")
        }
    }

    suspend fun fetchIpInfo(serverUrl: String, useIpv6: Boolean = false): IpInfo = withContext(Dispatchers.IO) {
        Log.d(TAG, "fetchIpInfo() started")
        val baseHttpUrl = baseUrl(serverUrl)
        val requestUrl = baseHttpUrl.newBuilder()
            .addPathSegment("getIP.php")
            .build()

        val request = Request.Builder()
            .url(requestUrl)
            .header("Cache-Control", "no-cache")
            .build()
        getClient(useIpv6).newCall(request).execute().use { response ->
            requireSuccess(response.code, "getIP.php")
            val body = response.body.string()
            val json = JSONObject(body)
            val ipInfo = IpInfo(
                ip = json.optString("processedString", json.optString("rawIspInfo", "")),
                isp = json.optString("rawIspInfo", ""),
            )
            Log.d(TAG, "fetchIpInfo() result: ip=${ipInfo.ip}, isp=${ipInfo.isp}")
            ipInfo
        }
    }

    /**
     * Measures ping (ms) and jitter (ms) via small GET requests.
     */
    suspend fun measurePing(
        serverUrl: String,
        useIpv6: Boolean = false,
        count: Int = PING_MEASUREMENT_COUNT,
        delayMs: Long = PING_DELAY_MS,
        onUpdate: (ping: Double, jitter: Double, completed: Int, total: Int) -> Unit = { _, _, _, _ -> },
    ): Pair<Double, Double> = withContext(Dispatchers.IO) {
        Log.d(TAG, "measurePing() started - $count samples, interval=$delayMs ms")
        val activeClient = getClient(useIpv6)
        val baseHttpUrl = baseUrl(serverUrl)

        // Warmup request to establish connection (TCP + TLS handshake)
        try {
            val warmupUrl = baseHttpUrl.newBuilder()
                .addPathSegment("empty.php")
                .addQueryParameter("r", "warmup")
                .build()

            val warmup = Request.Builder()
                .url(warmupUrl)
                .header("Cache-Control", "no-cache")
                .build()
            activeClient.newCall(warmup).execute().use { requireSuccess(it.code, "empty.php") }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Ping warmup failed", e)
            throw SpeedTestException("Server unreachable: ${e.message}")
        }

        val pings = mutableListOf<Double>()
        var lastUpdate = 0L
        var consecutiveFailures = 0
        repeat(count) {
            if (!coroutineContext.isActive) return@withContext 0.0 to 0.0
            val start = System.nanoTime()
            val requestUrl = baseHttpUrl.newBuilder()
                .addPathSegment("empty.php")
                .addQueryParameter("r", "${System.currentTimeMillis()}")
                .build()

            val request = Request.Builder()
                .url(requestUrl)
                .header("Cache-Control", "no-cache")
                .build()
            try {
                activeClient.newCall(request).execute().use { response ->
                    requireSuccess(response.code, "empty.php")
                }
                val elapsed = (System.nanoTime() - start) / 1_000_000.0
                pings.add(elapsed)
                consecutiveFailures = 0
                if (pings.size >= 2) {
                    val now = System.currentTimeMillis()
                    if (now - lastUpdate >= 500L) { // Increased update frequency slightly
                        lastUpdate = now
                        val avgPing = pings.average()
                        val jitter = pings.zipWithNext { a, b -> kotlin.math.abs(a - b) }.average()
                        Log.d(TAG, "Ping samples: ${pings.size}/$count - avg=${String.format("%.2f", avgPing)}ms, jitter=${String.format("%.2f", jitter)}ms")
                        onUpdate(avgPing, jitter, pings.size, count)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                consecutiveFailures++
                if (consecutiveFailures >= 3) {
                    Log.e(TAG, "Ping failed - 3 consecutive failures")
                    throw SpeedTestException("Ping failed: server not responding")
                }
            }
            if (it < count - 1) {
                delay(delayMs)
            }
        }
        if (pings.isEmpty()) {
            Log.e(TAG, "measurePing() failed - all requests failed")
            throw SpeedTestException("All ping requests failed")
        }
        val avgPing = pings.average()
        val jitter = if (pings.size >= 2) pings.zipWithNext { a, b -> kotlin.math.abs(a - b) }.average() else 0.0
        Log.d(TAG, "measurePing() complete: ping=${String.format("%.2f", avgPing)}ms, jitter=${String.format("%.2f", jitter)}ms")
        avgPing to jitter
    }

    /**
     * Measures download speed. Calls [onProgress] with current Mbps.
     * Runs for [durationSeconds].
     */
    suspend fun measureDownload(
        serverUrl: String,
        useIpv6: Boolean = false,
        durationSeconds: Int = DOWNLOAD_TEST_DURATION_SEC,
        streams: Int = DOWNLOAD_STREAMS_MAX,
        onProgress: (rawMbps: Double, calculatedMbps: Double, activeStreams: Int) -> Unit = { _, _, _ -> },
    ): Pair<Double, Double> = withContext(Dispatchers.IO) {
        Log.d(TAG, "measureDownload() started - $streams streams, ${durationSeconds}s")
        val activeClient = getClient(useIpv6)
        val baseHttpUrl = baseUrl(serverUrl)
        val startTime = System.currentTimeMillis()
        val endTime = startTime + durationSeconds * 1000L
        val totalBytes = AtomicLong(0L)
        val streamBytes = AtomicLongArray(streams)
        val failedStreams = AtomicInteger(0)
        val startedStreams = AtomicInteger(0)
        val chunkSize = DOWNLOAD_CHUNK_SIZE_MB

        val jobs = (1..streams).map {
            launch {
                val streamIndex = it - 1
                val startDelay = if (it <= DOWNLOAD_STREAMS_START) 0L else (it - DOWNLOAD_STREAMS_START) * STREAM_SPAWN_DELAY_MS
                if (startDelay > 0) delay(startDelay)
                startedStreams.incrementAndGet()
                Log.d(TAG, "Download stream $it started (total started: ${startedStreams.get()})")
                while (System.currentTimeMillis() < endTime && coroutineContext.isActive) {
                    try {
                        val requestUrl = baseHttpUrl.newBuilder()
                            .addPathSegment("garbage.php")
                            .addQueryParameter("ckSize", chunkSize.toString())
                            .addQueryParameter("r", "${System.currentTimeMillis()}-$it")
                            .build()

                        val request = Request.Builder()
                            .url(requestUrl)
                            .header("Cache-Control", "no-cache")
                            .header("Connection", "keep-alive")
                            .build()
                        activeClient.newCall(request).execute().use { response ->
                            requireSuccess(response.code, "garbage.php")
                            val source = response.body.source()
                            val buffer = ByteArray(131072) // 128KB plain byte array to minimize Okio segment allocations and JNI overhead
                            while (System.currentTimeMillis() < endTime && coroutineContext.isActive) {
                                val read = source.read(buffer)
                                if (read == -1) break
                                totalBytes.addAndGet(read.toLong())
                                streamBytes.addAndGet(streamIndex, read.toLong())
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.d(TAG, "Download stream $it failed: ${e.message}")
                        failedStreams.incrementAndGet()
                        break
                    }
                }
            }
        }

        // Progress reporter
        var previousReportTimeMs = startTime
        var previousTotalBytes = 0L
        val previousStreamBytes = LongArray(streams)
        val reporter = launch {
            while (coroutineContext.isActive && System.currentTimeMillis() < endTime) {
                if (failedStreams.get() >= streams) {
                    break
                }
                val active = startedStreams.get() - failedStreams.get()
                val nowMs = System.currentTimeMillis()
                val elapsed = (nowMs - startTime) / 1000.0
                if (elapsed > 0) {
                    val rawMbps = (totalBytes.get() * 8.0) / (elapsed * 1_000_000)
                    if (perStreamLoggingEnabled) {
                        val intervalSeconds = (nowMs - previousReportTimeMs).coerceAtLeast(1L) / 1000.0
                        val totalBytesNow = totalBytes.get()
                        val intervalTotalMbps = ((totalBytesNow - previousTotalBytes).coerceAtLeast(0L) * 8.0) / (intervalSeconds * 1_000_000)
                        val perStreamStatus = buildString {
                            for (streamIndex in 0 until streams) {
                                val streamBytesNow = streamBytes.get(streamIndex)
                                val streamDeltaBytes = (streamBytesNow - previousStreamBytes[streamIndex]).coerceAtLeast(0L)
                                val streamMbps = (streamDeltaBytes * 8.0) / (intervalSeconds * 1_000_000)
                                if (streamIndex > 0) append(", ")
                                append("s")
                                append(streamIndex + 1)
                                append("=")
                                append(String.format(Locale.ROOT,"%.2f", streamMbps))
                            }
                        }
                        Log.d(TAG, "Download bandwidth: total=${String.format("%.2f", rawMbps)} Mbps, intervalTotal=${String.format("%.2f", intervalTotalMbps)} Mbps, perStream=[$perStreamStatus]")
                        previousReportTimeMs = nowMs
                        previousTotalBytes = totalBytesNow
                        for (streamIndex in 0 until streams) {
                            previousStreamBytes[streamIndex] = streamBytes.get(streamIndex)
                        }
                    }
                    onProgress(rawMbps, rawMbps * PROTOCOL_OVERHEAD_FACTOR, active)
                }
                delay(PROGRESS_UPDATE_INTERVAL_MS)
            }
        }

        jobs.joinAll()
        reporter.cancel()

        if (failedStreams.get() >= streams && totalBytes.get() == 0L) {
            Log.e(TAG, "measureDownload() failed - all streams error")
            throw SpeedTestException("Download failed: all streams encountered errors")
        }

        val elapsed = (System.currentTimeMillis() - startTime) / 1000.0
        val rawMbps = if (elapsed > 0) (totalBytes.get() * 8.0) / (elapsed * 1_000_000) else 0.0
        Log.d(TAG, "measureDownload() complete: ${String.format("%.2f", rawMbps)} Mbps (raw), ${String.format("%.2f", rawMbps * PROTOCOL_OVERHEAD_FACTOR)} Mbps (calc)")
        rawMbps to (rawMbps * PROTOCOL_OVERHEAD_FACTOR)
    }

    /**
     * Measures upload speed. Calls [onProgress] with current Mbps.
     */
    suspend fun measureUpload(
        serverUrl: String,
        useIpv6: Boolean = false,
        durationSeconds: Int = UPLOAD_TEST_DURATION_SEC,
        streams: Int = UPLOAD_STREAMS_MAX,
        onProgress: (rawMbps: Double, calculatedMbps: Double, activeStreams: Int) -> Unit = { _, _, _ -> },
    ): Pair<Double, Double> = withContext(Dispatchers.IO) {
        Log.d(TAG, "measureUpload() started - $streams streams, ${durationSeconds}s")
        val activeClient = getClient(useIpv6)
        val baseHttpUrl = baseUrl(serverUrl)
        val startTime = System.currentTimeMillis()
        val endTime = startTime + durationSeconds * 1000L
        val metricStartTime = minOf(endTime, startTime + UPLOAD_METRIC_START_DELAY_MS)
        val totalBytes = AtomicLong(0L)
        val streamBytes = AtomicLongArray(streams)
        val failedStreams = AtomicInteger(0)
        val startedStreams = AtomicInteger(0)
        val payload = ByteArray(UPLOAD_PAYLOAD_SIZE_BYTES)

        val jobs = (1..streams).map { streamId ->
            launch {
                val streamIndex = streamId - 1
                val startDelay = if (streamId <= UPLOAD_STREAMS_START) 0L else (streamId - UPLOAD_STREAMS_START) * STREAM_SPAWN_DELAY_MS
                if (startDelay > 0) delay(startDelay)
                startedStreams.incrementAndGet()
                Log.d(TAG, "Upload stream $streamId started (total started: ${startedStreams.get()})")
                try {
                    val body = TimedRepeatingRequestBody(
                        payload = payload,
                        mediaType = OCTET_STREAM,
                        chunkSizeBytes = UPLOAD_WRITE_CHUNK_SIZE_BYTES,
                        endTimeMs = endTime,
                    ) { writtenDelta ->
                        totalBytes.addAndGet(writtenDelta)
                        streamBytes.addAndGet(streamIndex, writtenDelta)
                    }
                    val requestUrl = baseHttpUrl.newBuilder()
                        .addPathSegment("empty.php")
                        .addQueryParameter("r", "${System.currentTimeMillis()}-$streamId")
                        .build()

                    val request = Request.Builder()
                        .url(requestUrl)
                        .header("Connection", "keep-alive")
                        .post(body)
                        .build()
                    activeClient.newCall(request).execute().use { response ->
                        requireSuccess(response.code, "empty.php")
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.d(TAG, "Upload stream $streamId failed: ${e.message}")
                    failedStreams.incrementAndGet()
                }
            }
        }

        var previousReportTimeMs = startTime
        var previousTotalBytes = 0L
        val previousStreamBytes = LongArray(streams)
        var metricBaselineCaptured = false
        var metricStartBytes = 0L
        val reporter = launch {
            while (coroutineContext.isActive && System.currentTimeMillis() < endTime) {
                if (failedStreams.get() >= streams) {
                    break
                }
                val active = startedStreams.get() - failedStreams.get()
                val nowMs = System.currentTimeMillis()
                if (!metricBaselineCaptured && nowMs >= metricStartTime) {
                    metricBaselineCaptured = true
                    metricStartBytes = totalBytes.get()
                    previousReportTimeMs = nowMs
                    previousTotalBytes = metricStartBytes
                    for (streamIndex in 0 until streams) {
                        previousStreamBytes[streamIndex] = streamBytes.get(streamIndex)
                    }
                    Log.d(TAG, "Upload measurement baseline captured after warmup (${nowMs - startTime} ms)")
                }

                val elapsed = (nowMs - metricStartTime) / 1000.0
                if (metricBaselineCaptured && elapsed > 0) {
                    val totalBytesNow = totalBytes.get()
                    val measuredTotalBytes = (totalBytesNow - metricStartBytes).coerceAtLeast(0L)
                    val rawMbps = (measuredTotalBytes * 8.0) / (elapsed * 1_000_000)
                    if (perStreamLoggingEnabled) {
                        val intervalSeconds = (nowMs - previousReportTimeMs).coerceAtLeast(1L) / 1000.0
                        val intervalTotalMbps = ((totalBytesNow - previousTotalBytes).coerceAtLeast(0L) * 8.0) / (intervalSeconds * 1_000_000)
                        val perStreamStatus = buildString {
                            for (streamIndex in 0 until streams) {
                                val streamBytesNow = streamBytes.get(streamIndex)
                                val streamDeltaBytes = (streamBytesNow - previousStreamBytes[streamIndex]).coerceAtLeast(0L)
                                val streamMbps = (streamDeltaBytes * 8.0) / (intervalSeconds * 1_000_000)
                                if (streamIndex > 0) append(", ")
                                append("s")
                                append(streamIndex + 1)
                                append("=")
                                append(String.format(Locale.ROOT, "%.2f", streamMbps))
                            }
                        }
                        Log.d(TAG, "Upload bandwidth: total=${String.format("%.2f", rawMbps)} Mbps, intervalTotal=${String.format("%.2f", intervalTotalMbps)} Mbps, perStream=[$perStreamStatus]")
                        previousReportTimeMs = nowMs
                        previousTotalBytes = totalBytesNow
                        for (streamIndex in 0 until streams) {
                            previousStreamBytes[streamIndex] = streamBytes.get(streamIndex)
                        }
                    }
                    onProgress(rawMbps, rawMbps * PROTOCOL_OVERHEAD_FACTOR, active)
                } else {
                    onProgress(0.0, 0.0, active)
                }
                delay(PROGRESS_UPDATE_INTERVAL_MS)
            }
        }

        jobs.joinAll()
        reporter.cancel()

        if (failedStreams.get() >= streams && totalBytes.get() == 0L) {
            Log.e(TAG, "measureUpload() failed - all streams error")
            throw SpeedTestException("Upload failed: all streams encountered errors")
        }

        val effectiveEndTime = maxOf(metricStartTime, minOf(System.currentTimeMillis(), endTime))
        val elapsed = (effectiveEndTime - metricStartTime) / 1000.0
        val measuredTotalBytes = (totalBytes.get() - metricStartBytes).coerceAtLeast(0L)
        val rawMbps = if (elapsed > 0) (measuredTotalBytes * 8.0) / (elapsed * 1_000_000) else 0.0
        Log.d(TAG, "measureUpload() complete: ${String.format("%.2f", rawMbps)} Mbps (raw), ${String.format("%.2f", rawMbps * PROTOCOL_OVERHEAD_FACTOR)} Mbps (calc)")
        rawMbps to (rawMbps * PROTOCOL_OVERHEAD_FACTOR)
    }
}

private class TimedRepeatingRequestBody(
    private val payload: ByteArray,
    private val mediaType: MediaType,
    private val chunkSizeBytes: Int,
    private val endTimeMs: Long,
    private val onBytesWritten: (Long) -> Unit,
) : RequestBody() {
    override fun contentType(): MediaType = mediaType

    override fun contentLength(): Long = -1L

    override fun writeTo(sink: BufferedSink) {
        var offset = 0
        while (System.currentTimeMillis() < endTimeMs) {
            if (offset >= payload.size) offset = 0
            val bytesToWrite = minOf(chunkSizeBytes, payload.size - offset)
            sink.write(payload, offset, bytesToWrite)
            sink.emitCompleteSegments()
            onBytesWritten(bytesToWrite.toLong())
            offset += bytesToWrite
        }
        sink.flush()
    }
}

