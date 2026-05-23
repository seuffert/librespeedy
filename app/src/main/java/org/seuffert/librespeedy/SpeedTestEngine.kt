package org.seuffert.librespeedy

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.UnknownHostException
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicLongArray
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import org.json.JSONObject

private const val TAG = "LSP-Engine"

data class IpInfo(val ip: String, val isp: String = "")

class SpeedTestException(message: String, cause: Throwable? = null) : Exception(message, cause)

sealed class ReachabilityResult {
    object Success : ReachabilityResult()

    data class SuccessWithIp(val ipAddress: String) : ReachabilityResult()

    data class InvalidUrl(val reason: String) : ReachabilityResult()

    object DnsResolutionFailed : ReachabilityResult()

    object ConnectionTimeout : ReachabilityResult()

    data class HttpError(val code: Int) : ReachabilityResult()

    object SslError : ReachabilityResult()

    object ConnectionRefused : ReachabilityResult()

    data class Other(val reason: String) : ReachabilityResult()
}

@Singleton
class SpeedTestEngine
@Inject
constructor(baseClient: OkHttpClient, @ApplicationContext context: Context) {

    private val perStreamLoggingEnabled =
        context.resources.getBoolean(R.bool.enable_per_stream_logging)
    private val buildTypeName = context.resources.getString(R.string.build_type_name)

    init {
        Log.d(
            TAG,
            "Engine init: buildType=$buildTypeName, perStreamLoggingEnabled=$perStreamLoggingEnabled",
        )
    }

    // Overcome OkHttp's default limits (maxRequestsPerHost=5) which silently queues and throttles
    // parallel streams
    // Enforce HTTP/1.1 to avoid http/2 multiplexing window bottlenecks for pure speed testing
    private val client =
        baseClient
            .newBuilder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .dispatcher(
                Dispatcher().apply {
                    maxRequests = 128
                    maxRequestsPerHost = 64
                }
            )
            .connectionPool(ConnectionPool(64, 5, TimeUnit.MINUTES))
            .build()

    private val ipv4Client =
        client
            .newBuilder()
            .dns { hostname -> Dns.SYSTEM.lookup(hostname).filterIsInstance<Inet4Address>() }
            .build()

    private val ipv6Client =
        client
            .newBuilder()
            .dns { hostname -> Dns.SYSTEM.lookup(hostname).filterIsInstance<Inet6Address>() }
            .build()

    private fun getClient(useIpv6: Boolean): OkHttpClient = if (useIpv6) ipv6Client else ipv4Client

    companion object {
        private val OCTET_STREAM: MediaType = "application/octet-stream".toMediaType()

        // Configurable Test Parameters
        const val DOWNLOAD_STREAMS_MAX = 8
        const val DOWNLOAD_STREAMS_START = 4
        const val DOWNLOAD_TEST_DURATION_SEC = 15

        const val UPLOAD_STREAMS_MAX = 4
        const val UPLOAD_STREAMS_START = 1
        const val UPLOAD_TEST_DURATION_SEC = 15

        const val PING_MEASUREMENT_COUNT = 20
        const val PING_DELAY_MS = 50L

        // Additional Suggested Parameters
        const val STREAM_SPAWN_DELAY_MS = 1_000L
        const val PROGRESS_UPDATE_INTERVAL_MS = 500L
        const val DOWNLOAD_CHUNK_SIZE_MB = 100
        const val UPLOAD_PAYLOAD_SIZE_BYTES = 20 * 1024 * 1024
        const val UPLOAD_WRITE_CHUNK_SIZE_BYTES = 64 * 1024
        const val UPLOAD_WARMUP_MAX_MS = 5_000L
        const val UPLOAD_WARMUP_SKIP_MBPS = 1.0
        // Number of bytes discarded from each upload stream's byte counter before it starts
        // contributing to the measurement. Covers the initial OS TCP send-buffer fill burst
        // (~208 KB default SO_SNDBUF on Android); 256 KB gives a safe margin. Bytes consumed
        // before the measurement baseline is captured are doubly excluded (also excluded by
        // metricStartBytes), so this only meaningfully applies to streams that activate or
        // restart during the measurement phase (adaptive ramp-up streams 2 and 4).
        const val UPLOAD_STREAM_WARMUP_BYTES = 256 * 1024
        // After the warmup condition is met, bytes are accumulated but the measurement baseline
        // is not captured until this additional window elapses. This lets TCP slow-start finish
        // and the OS send-buffer drain to steady state before we start counting.
        const val UPLOAD_RAMP_EXCLUSION_MS = 1_500L
        // Smoothing factor for the interval-Mbps EMA used in chart samples (α ≈ 0.35 at 500 ms
        // intervals).
        const val UPLOAD_EMA_ALPHA = 0.35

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
        val resolved = ServerBackendResolver.resolve(name = "Custom", rawBaseUrl = serverUrl)
        Log.d(TAG, "baseUrl() result: ${resolved.baseUrl.redact()}")
        return resolved.baseUrl
    }

    /**
     * Resolves the [ResolvedServerBackend] for [serverUrl], preferring [preResolved] when non-null.
     *
     * Callers that already hold a [ResolvedServerBackend] (e.g. from the public server list) should
     * pass it here to avoid an unnecessary re-parse and to preserve any custom endpoint overrides
     * (non-standard `dlURL`, `ulURL`, etc.) that were captured when the list was loaded. Callers
     * with only a raw URL (custom manual entry) pass `null` and the backend is derived from
     * [serverUrl] with default endpoints.
     */
    private fun resolveBackend(
        serverUrl: String,
        preResolved: ResolvedServerBackend? = null,
    ): ResolvedServerBackend {
        if (preResolved != null) {
            Log.d(
                TAG,
                "resolveBackend() using pre-resolved backend: '${preResolved.name}' (id=${preResolved.id})",
            )
            return preResolved
        }
        Log.d(TAG, "resolveBackend() deriving from URL: $serverUrl")
        return ServerBackendResolver.resolve(name = "Custom", rawBaseUrl = serverUrl)
    }

    private fun requireSuccess(code: Int, url: String) {
        if (code !in 200..299) {
            throw SpeedTestException("HTTP $code from $url")
        }
    }

    private fun extractIpFromReachabilityBody(body: String, expectIpv6: Boolean): String? {
        val candidate =
            body
                .trim()
                .lineSequence()
                .firstOrNull()
                ?.trim()
                ?.removeSurrounding("\"")
                ?.removePrefix("[")
                ?.removeSuffix("]")
                ?.takeIf { it.isNotBlank() } ?: return null

        val looksLikeIpv4 = candidate.count { it == '.' } == 3
        val looksLikeIpv6 = candidate.contains(':')

        return when {
            expectIpv6 && looksLikeIpv6 -> candidate
            !expectIpv6 && looksLikeIpv4 -> candidate
            else -> null
        }
    }

    suspend fun checkReachability(
        serverUrl: String,
        expectIpv6: Boolean,
        preResolvedBackend: ResolvedServerBackend? = null,
    ): ReachabilityResult =
        withContext(Dispatchers.IO) {
            val protocol = if (expectIpv6) "IPv6" else "IPv4"
            Log.d(TAG, "checkReachability($protocol) for: $serverUrl")

            // First, validate the URL format
            val backend =
                try {
                    resolveBackend(serverUrl, preResolvedBackend)
                } catch (e: SpeedTestException) {
                    Log.d(TAG, "checkReachability($protocol) -> InvalidUrl: ${e.message}")
                    return@withContext ReachabilityResult.InvalidUrl(
                        e.message ?: "Invalid URL format"
                    )
                }

            val clientType = getClient(expectIpv6)
            val requestUrl = backend.pingUrl.newBuilder().addQueryParameter("r", "warmup").build()

            val request =
                Request.Builder().url(requestUrl).header("Cache-Control", "no-cache").build()

            return@withContext try {
                clientType.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        val responseBody = response.body.string()
                        val ipAddress = extractIpFromReachabilityBody(responseBody, expectIpv6)
                        if (ipAddress != null) {
                            Log.d(TAG, "checkReachability($protocol) -> Success with IP $ipAddress")
                            ReachabilityResult.SuccessWithIp(ipAddress)
                        } else {
                            Log.d(
                                TAG,
                                "checkReachability($protocol) -> Success (HTTP ${response.code})",
                            )
                            ReachabilityResult.Success
                        }
                    } else {
                        Log.d(
                            TAG,
                            "checkReachability($protocol) -> HttpError (HTTP ${response.code})",
                        )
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
                    Log.d(
                        TAG,
                        "checkReachability($protocol) -> ConnectionTimeout (ConnectException)",
                    )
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

    suspend fun fetchIpInfo(
        serverUrl: String,
        useIpv6: Boolean = false,
        preResolvedBackend: ResolvedServerBackend? = null,
    ): IpInfo =
        withContext(Dispatchers.IO) {
            Log.d(TAG, "fetchIpInfo() started")
            val backend = resolveBackend(serverUrl, preResolvedBackend)
            val requestUrl = backend.getIpUrl

            val request =
                Request.Builder().url(requestUrl).header("Cache-Control", "no-cache").build()
            getClient(useIpv6).newCall(request).execute().use { response ->
                requireSuccess(response.code, "getIP.php")
                val body = response.body.string()
                val json = JSONObject(body)
                val ipInfo =
                    IpInfo(
                        ip = json.optString("processedString", json.optString("rawIspInfo", "")),
                        isp = json.optString("rawIspInfo", ""),
                    )
                Log.d(TAG, "fetchIpInfo() result: ip=${ipInfo.ip}, isp=${ipInfo.isp}")
                ipInfo
            }
        }

    /**
     * Measures ping (ms) and jitter (ms) via small GET requests.
     *
     * @param preResolvedBackend When non-null, endpoint URLs are taken from this pre-resolved
     *   backend instead of being derived from [serverUrl]. Pass the [ResolvedServerBackend]
     *   returned by the public server list loader to honour any custom endpoint overrides.
     */
    suspend fun measurePing(
        serverUrl: String,
        useIpv6: Boolean = false,
        count: Int = PING_MEASUREMENT_COUNT,
        delayMs: Long = PING_DELAY_MS,
        preResolvedBackend: ResolvedServerBackend? = null,
        onUpdate: (ping: Double, jitter: Double, completed: Int, total: Int) -> Unit =
            { _, _, _, _ ->
            },
    ): Pair<Double, Double> =
        withContext(Dispatchers.IO) {
            Log.d(TAG, "measurePing() started - $count samples, interval=$delayMs ms")
            val activeClient = getClient(useIpv6)
            val backend = resolveBackend(serverUrl, preResolvedBackend)

            // Warmup request to establish connection (TCP + TLS handshake)
            try {
                val warmupUrl =
                    backend.pingUrl.newBuilder().addQueryParameter("r", "warmup").build()

                val warmup =
                    Request.Builder().url(warmupUrl).header("Cache-Control", "no-cache").build()
                activeClient.newCall(warmup).execute().use { requireSuccess(it.code, "empty.php") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Ping warmup failed", e)
                throw SpeedTestException("Server unreachable: ${e.message}", cause = e)
            }

            val pings = mutableListOf<Double>()
            var lastUpdate = 0L
            var consecutiveFailures = 0
            repeat(count) {
                if (!coroutineContext.isActive) return@withContext 0.0 to 0.0
                val start = System.nanoTime()
                val requestUrl =
                    backend.pingUrl
                        .newBuilder()
                        .addQueryParameter("r", "${System.currentTimeMillis()}")
                        .build()

                val request =
                    Request.Builder().url(requestUrl).header("Cache-Control", "no-cache").build()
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
                            val jitter =
                                pings.zipWithNext { a, b -> kotlin.math.abs(a - b) }.average()
                            Log.d(
                                TAG,
                                "Ping samples: ${pings.size}/$count - avg=${String.format("%.2f", avgPing)}ms, jitter=${String.format("%.2f", jitter)}ms",
                            )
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
            val jitter =
                if (pings.size >= 2) pings.zipWithNext { a, b -> kotlin.math.abs(a - b) }.average()
                else 0.0
            Log.d(
                TAG,
                "measurePing() complete: ping=${String.format("%.2f", avgPing)}ms, jitter=${String.format("%.2f", jitter)}ms",
            )
            avgPing to jitter
        }

    /**
     * Measures download speed. Calls [onProgress] with current Mbps. Runs for [durationSeconds].
     *
     * @param preResolvedBackend When non-null, endpoint URLs are taken from this pre-resolved
     *   backend instead of being derived from [serverUrl].
     */
    suspend fun measureDownload(
        serverUrl: String,
        useIpv6: Boolean = false,
        durationSeconds: Int = DOWNLOAD_TEST_DURATION_SEC,
        streams: Int = DOWNLOAD_STREAMS_MAX,
        preResolvedBackend: ResolvedServerBackend? = null,
        onProgress: (rawMbps: Double, calculatedMbps: Double, activeStreams: Int) -> Unit =
            { _, _, _ ->
            },
    ): Pair<Double, Double> =
        withContext(Dispatchers.IO) {
            Log.d(TAG, "measureDownload() started - $streams streams, ${durationSeconds}s")
            val activeClient = getClient(useIpv6)
            val backend = resolveBackend(serverUrl, preResolvedBackend)
            val startTime = System.currentTimeMillis()
            val endTime = startTime + durationSeconds * 1000L
            val totalBytes = AtomicLong(0L)
            val streamBytes = AtomicLongArray(streams)
            val failedStreams = AtomicInteger(0)
            val startedStreams = AtomicInteger(0)
            val chunkSize = DOWNLOAD_CHUNK_SIZE_MB

            val jobs =
                (1..streams).map {
                    launch {
                        val streamIndex = it - 1
                        val startDelay =
                            if (it <= DOWNLOAD_STREAMS_START) 0L
                            else (it - DOWNLOAD_STREAMS_START) * STREAM_SPAWN_DELAY_MS
                        if (startDelay > 0) delay(startDelay)
                        startedStreams.incrementAndGet()
                        Log.d(
                            TAG,
                            "Download stream $it started (total started: ${startedStreams.get()})",
                        )
                        while (System.currentTimeMillis() < endTime && coroutineContext.isActive) {
                            try {
                                val requestUrl =
                                    backend.downloadUrl
                                        .newBuilder()
                                        .addQueryParameter("ckSize", chunkSize.toString())
                                        .addQueryParameter("r", "${System.currentTimeMillis()}-$it")
                                        .build()

                                val request =
                                    Request.Builder()
                                        .url(requestUrl)
                                        .header("Cache-Control", "no-cache")
                                        .header("Connection", "keep-alive")
                                        .build()
                                activeClient.newCall(request).execute().use { response ->
                                    requireSuccess(response.code, "garbage.php")
                                    val source = response.body.source()
                                    val buffer =
                                        ByteArray(
                                            131072
                                        ) // 128KB plain byte array to minimize Okio segment
                                    // allocations and JNI overhead
                                    while (
                                        System.currentTimeMillis() < endTime &&
                                            coroutineContext.isActive
                                    ) {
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
                            val intervalSeconds =
                                (nowMs - previousReportTimeMs).coerceAtLeast(1L) / 1000.0
                            val totalBytesNow = totalBytes.get()
                            val intervalTotalMbps =
                                ((totalBytesNow - previousTotalBytes).coerceAtLeast(0L) * 8.0) /
                                    (intervalSeconds * 1_000_000)
                            val perStreamStatus = buildString {
                                for (streamIndex in 0 until streams) {
                                    val streamBytesNow = streamBytes.get(streamIndex)
                                    val streamDeltaBytes =
                                        (streamBytesNow - previousStreamBytes[streamIndex])
                                            .coerceAtLeast(0L)
                                    val streamMbps =
                                        (streamDeltaBytes * 8.0) / (intervalSeconds * 1_000_000)
                                    if (streamIndex > 0) append(", ")
                                    append("s")
                                    append(streamIndex + 1)
                                    append("=")
                                    append(String.format(Locale.ROOT, "%.2f", streamMbps))
                                }
                            }
                            Log.d(
                                TAG,
                                "Download bandwidth: total=${String.format("%.2f", rawMbps)} Mbps, intervalTotal=${String.format("%.2f", intervalTotalMbps)} Mbps, perStream=[$perStreamStatus]",
                            )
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
            Log.d(
                TAG,
                "measureDownload() complete: ${String.format("%.2f", rawMbps)} Mbps (raw), ${String.format("%.2f", rawMbps * PROTOCOL_OVERHEAD_FACTOR)} Mbps (calc)",
            )
            rawMbps to (rawMbps * PROTOCOL_OVERHEAD_FACTOR)
        }

    /**
     * Measures upload speed. Calls [onProgress] with current Mbps.
     *
     * @param preResolvedBackend When non-null, endpoint URLs are taken from this pre-resolved
     *   backend instead of being derived from [serverUrl].
     */
    suspend fun measureUpload(
        serverUrl: String,
        useIpv6: Boolean = false,
        durationSeconds: Int = UPLOAD_TEST_DURATION_SEC,
        streams: Int = UPLOAD_STREAMS_MAX,
        preResolvedBackend: ResolvedServerBackend? = null,
        onProgress:
            (
                rawMbps: Double,
                calculatedMbps: Double,
                activeStreams: Int,
                measuredElapsedSeconds: Double,
                isWarmup: Boolean,
                intervalChartMbps: Double,
            ) -> Unit =
            { _, _, _, _, _, _ ->
            },
    ): Pair<Double, Double> =
        withContext(Dispatchers.IO) {
            Log.d(TAG, "measureUpload() started - $streams streams, ${durationSeconds}s")
            val activeClient = getClient(useIpv6)
            val backend = resolveBackend(serverUrl, preResolvedBackend)
            val startTime = System.currentTimeMillis()
            val warmupDeadline = startTime + UPLOAD_WARMUP_MAX_MS
            val hardEndTime = warmupDeadline + UPLOAD_RAMP_EXCLUSION_MS + durationSeconds * 1000L
            val totalBytes = AtomicLong(0L)
            val streamBytes = AtomicLongArray(streams)
            val failedStreams = AtomicInteger(0)
            val startedStreams = AtomicInteger(0)
            val targetStreams = AtomicInteger(UPLOAD_STREAMS_START.coerceIn(1, streams))
            val payload = ByteArray(UPLOAD_PAYLOAD_SIZE_BYTES)
            val activeCalls = Collections.newSetFromMap(ConcurrentHashMap<Call, Boolean>())
            val deadlineReached = AtomicBoolean(false)
            // Per-stream byte budget that must be exhausted before writes count toward totalBytes.
            // Each slot is decremented as the stream writes; once it hits zero the stream
            // contributes normally.
            val streamWarmupBytesRemaining =
                AtomicLongArray(streams).also { arr ->
                    for (i in 0 until streams) arr.set(i, UPLOAD_STREAM_WARMUP_BYTES.toLong())
                }

            val deadlineCanceler = launch {
                val remainingMs = (hardEndTime - System.currentTimeMillis()).coerceAtLeast(0L)
                delay(remainingMs)
                deadlineReached.set(true)
                activeCalls.toList().forEach { it.cancel() }
                Log.d(
                    TAG,
                    "Upload hard deadline reached: canceled ${activeCalls.size} active call(s)",
                )
            }

            val jobs =
                (1..streams).map { streamId ->
                    launch {
                        val streamIndex = streamId - 1
                        var streamActivated = false
                        var call: Call? = null
                        while (!deadlineReached.get() && coroutineContext.isActive) {
                            if (streamId > targetStreams.get()) {
                                delay(25L)
                                continue
                            }
                            if (!streamActivated) {
                                streamActivated = true
                                startedStreams.incrementAndGet()
                                Log.d(
                                    TAG,
                                    "Upload stream $streamId activated (active target: ${targetStreams.get()})",
                                )
                            }
                            try {
                                val body =
                                    TimedRepeatingRequestBody(
                                        payload = payload,
                                        mediaType = OCTET_STREAM,
                                        chunkSizeBytes = UPLOAD_WRITE_CHUNK_SIZE_BYTES,
                                        endTimeMs = hardEndTime,
                                        shouldStop = { deadlineReached.get() },
                                    ) { writtenDelta ->
                                        // Consume per-stream warmup budget before crediting the
                                        // global counter.
                                        val discard = streamWarmupBytesRemaining.get(streamIndex)
                                        val countable =
                                            if (discard > 0L) {
                                                val consumed = minOf(discard, writtenDelta)
                                                streamWarmupBytesRemaining.getAndAdd(
                                                    streamIndex,
                                                    -consumed,
                                                )
                                                writtenDelta - consumed
                                            } else {
                                                writtenDelta
                                            }
                                        if (countable > 0L) {
                                            totalBytes.addAndGet(countable)
                                            streamBytes.addAndGet(streamIndex, countable)
                                        }
                                    }
                                val requestUrl =
                                    backend.uploadUrl
                                        .newBuilder()
                                        .addQueryParameter(
                                            "r",
                                            "${System.currentTimeMillis()}-$streamId",
                                        )
                                        .build()

                                val request =
                                    Request.Builder()
                                        .url(requestUrl)
                                        .header("Connection", "keep-alive")
                                        .post(body)
                                        .build()

                                call = activeClient.newCall(request)
                                activeCalls.add(call)

                                // Bound each call to remaining hard window as a safety net.
                                val callTimeoutMs =
                                    (hardEndTime - System.currentTimeMillis()).coerceAtLeast(1L) +
                                        250L
                                call.timeout().timeout(callTimeoutMs, TimeUnit.MILLISECONDS)

                                call.execute().use { response ->
                                    requireSuccess(response.code, "empty.php")
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                if (deadlineReached.get()) {
                                    return@launch
                                }
                                Log.d(TAG, "Upload stream $streamId failed: ${e.message}")
                                failedStreams.incrementAndGet()
                                return@launch
                            } finally {
                                call?.let { activeCalls.remove(it) }
                            }
                        }
                    }
                }

            var previousReportTimeMs = startTime
            var previousTotalBytes = 0L
            val previousStreamBytes = LongArray(streams)
            var metricBaselineCaptured = false
            var metricStartBytes = 0L
            var metricStartTime = 0L
            var metricEndTime = 0L
            // Phase B: tracks when the warmup condition was first met; the measurement baseline is
            // only captured after UPLOAD_RAMP_EXCLUSION_MS has elapsed from this point.
            var rampStartTime = -1L
            // Phase A: EMA of per-interval Mbps, initialised on the first post-baseline sample.
            var emaIntervalMbps = 0.0
            val reporter = launch {
                while (
                    coroutineContext.isActive &&
                        System.currentTimeMillis() < hardEndTime &&
                        !deadlineReached.get()
                ) {
                    if (failedStreams.get() >= streams) {
                        break
                    }
                    val active = startedStreams.get() - failedStreams.get()
                    val nowMs = System.currentTimeMillis()
                    val intervalSeconds = (nowMs - previousReportTimeMs).coerceAtLeast(1L) / 1000.0
                    val totalBytesNow = totalBytes.get()
                    val intervalTotalMbps =
                        ((totalBytesNow - previousTotalBytes).coerceAtLeast(0L) * 8.0) /
                            (intervalSeconds * 1_000_000)

                    if (!metricBaselineCaptured) {
                        val warmupReachedFloor = intervalTotalMbps > UPLOAD_WARMUP_SKIP_MBPS
                        val warmupTimedOut = nowMs >= warmupDeadline
                        // Phase B step 1: detect when warmup condition is first satisfied.
                        if (rampStartTime < 0 && (warmupReachedFloor || warmupTimedOut)) {
                            rampStartTime = nowMs
                            Log.d(
                                TAG,
                                "Upload ramp exclusion started (${if (warmupReachedFloor) "warmup skipped" else "warmup timeout"}, elapsed=${nowMs - startTime}ms)",
                            )
                        }
                        // Phase B step 2: wait for UPLOAD_RAMP_EXCLUSION_MS after ramp start before
                        // capturing the baseline. During this window isWarmup=true is still
                        // reported.
                        if (
                            rampStartTime >= 0 && nowMs >= rampStartTime + UPLOAD_RAMP_EXCLUSION_MS
                        ) {
                            metricBaselineCaptured = true
                            metricStartTime = nowMs
                            metricEndTime = metricStartTime + durationSeconds * 1000L
                            metricStartBytes = totalBytesNow
                            for (streamIndex in 0 until streams) {
                                previousStreamBytes[streamIndex] = streamBytes.get(streamIndex)
                            }
                            Log.d(
                                TAG,
                                "Upload measurement baseline captured (ramp exclusion complete, elapsed=${nowMs - startTime}ms)",
                            )
                        }
                    }

                    // Phase A: update interval-Mbps EMA only after the baseline is locked in,
                    // so buffer-fill bursts during warmup/ramp cannot contaminate chart samples.
                    if (metricBaselineCaptured) {
                        emaIntervalMbps =
                            if (emaIntervalMbps == 0.0) intervalTotalMbps
                            else
                                UPLOAD_EMA_ALPHA * intervalTotalMbps +
                                    (1.0 - UPLOAD_EMA_ALPHA) * emaIntervalMbps
                    }

                    // Adaptive upload ramp: double stream count only when every active stream has
                    // positive interval throughput.
                    if (active > 0 && targetStreams.get() < streams) {
                        var activeWithData = 0
                        for (streamIndex in 0 until streams) {
                            val streamBytesNow = streamBytes.get(streamIndex)
                            val streamDeltaBytes =
                                (streamBytesNow - previousStreamBytes[streamIndex]).coerceAtLeast(
                                    0L
                                )
                            if (streamIndex < targetStreams.get() && streamDeltaBytes > 0L) {
                                activeWithData++
                            }
                        }
                        if (activeWithData >= targetStreams.get()) {
                            val nextTarget = (targetStreams.get() * 2).coerceAtMost(streams)
                            if (targetStreams.getAndSet(nextTarget) != nextTarget) {
                                Log.d(
                                    TAG,
                                    "Upload ramp-up: all ${activeWithData} active streams produced traffic, increasing target streams to $nextTarget",
                                )
                            }
                        }
                    }

                    val measuredElapsed =
                        if (metricBaselineCaptured)
                            (nowMs - metricStartTime).coerceAtLeast(0L) / 1000.0
                        else 0.0
                    if (metricBaselineCaptured && measuredElapsed > 0) {
                        val measuredTotalBytes =
                            (totalBytesNow - metricStartBytes).coerceAtLeast(0L)
                        val rawMbps = (measuredTotalBytes * 8.0) / (measuredElapsed * 1_000_000)
                        if (perStreamLoggingEnabled) {
                            val perStreamStatus = buildString {
                                for (streamIndex in 0 until streams) {
                                    val streamBytesNow = streamBytes.get(streamIndex)
                                    val streamDeltaBytes =
                                        (streamBytesNow - previousStreamBytes[streamIndex])
                                            .coerceAtLeast(0L)
                                    val streamMbps =
                                        (streamDeltaBytes * 8.0) / (intervalSeconds * 1_000_000)
                                    if (streamIndex > 0) append(", ")
                                    append("s")
                                    append(streamIndex + 1)
                                    append("=")
                                    append(String.format(Locale.ROOT, "%.2f", streamMbps))
                                }
                            }
                            Log.d(
                                TAG,
                                "Upload bandwidth: total=${String.format("%.2f", rawMbps)} Mbps, intervalTotal=${String.format("%.2f", intervalTotalMbps)} Mbps, perStream=[$perStreamStatus]",
                            )
                        }
                        onProgress(
                            rawMbps,
                            rawMbps * PROTOCOL_OVERHEAD_FACTOR,
                            active,
                            measuredElapsed,
                            false,
                            emaIntervalMbps * PROTOCOL_OVERHEAD_FACTOR,
                        )
                    } else {
                        onProgress(0.0, 0.0, active, 0.0, true, 0.0)
                    }

                    previousReportTimeMs = nowMs
                    previousTotalBytes = totalBytesNow
                    for (streamIndex in 0 until streams) {
                        previousStreamBytes[streamIndex] = streamBytes.get(streamIndex)
                    }

                    if (metricBaselineCaptured && nowMs >= metricEndTime) {
                        deadlineReached.set(true)
                        activeCalls.toList().forEach { it.cancel() }
                        break
                    }
                    delay(PROGRESS_UPDATE_INTERVAL_MS)
                }
            }

            jobs.joinAll()
            deadlineCanceler.cancel()
            reporter.cancel()

            if (failedStreams.get() >= streams && totalBytes.get() == 0L) {
                Log.e(TAG, "measureUpload() failed - all streams error")
                throw SpeedTestException("Upload failed: all streams encountered errors")
            }

            if (!metricBaselineCaptured) {
                metricStartTime = minOf(System.currentTimeMillis(), hardEndTime)
                metricStartBytes = totalBytes.get()
            }
            val effectiveEndTime =
                if (metricBaselineCaptured && metricEndTime > 0L) {
                    minOf(System.currentTimeMillis(), metricEndTime)
                } else {
                    minOf(System.currentTimeMillis(), hardEndTime)
                }
            val elapsed = (effectiveEndTime - metricStartTime).coerceAtLeast(0L) / 1000.0
            val measuredTotalBytes = (totalBytes.get() - metricStartBytes).coerceAtLeast(0L)
            val rawMbps =
                if (elapsed > 0) (measuredTotalBytes * 8.0) / (elapsed * 1_000_000) else 0.0
            Log.d(
                TAG,
                "measureUpload() complete: ${String.format("%.2f", rawMbps)} Mbps (raw), ${String.format("%.2f", rawMbps * PROTOCOL_OVERHEAD_FACTOR)} Mbps (calc)",
            )
            rawMbps to (rawMbps * PROTOCOL_OVERHEAD_FACTOR)
        }
}

private class TimedRepeatingRequestBody(
    private val payload: ByteArray,
    private val mediaType: MediaType,
    private val chunkSizeBytes: Int,
    private val endTimeMs: Long,
    private val shouldStop: () -> Boolean,
    private val onBytesWritten: (Long) -> Unit,
) : RequestBody() {
    override fun contentType(): MediaType = mediaType

    override fun contentLength(): Long = -1L

    override fun writeTo(sink: BufferedSink) {
        var offset = 0
        while (
            System.currentTimeMillis() < endTimeMs &&
                !shouldStop() &&
                !Thread.currentThread().isInterrupted
        ) {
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
