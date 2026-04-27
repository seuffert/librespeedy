package org.seuffert.net.librespeedy

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Protocol
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit

data class IpInfo(
    val ip: String,
    val isp: String = "",
)

class SpeedTestException(message: String) : Exception(message)

@Singleton
class SpeedTestEngine @Inject constructor(
    baseClient: OkHttpClient
) {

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

        const val UPLOAD_STREAMS_MAX = 8
        const val UPLOAD_STREAMS_START = 4
        const val UPLOAD_TEST_DURATION_SEC = 15

        const val PING_MEASUREMENT_COUNT = 20
        const val PING_DELAY_MS = 50L

        // Additional Suggested Parameters
        const val STREAM_SPAWN_DELAY_MS = 1_000L
        const val PROGRESS_UPDATE_INTERVAL_MS = 500L
        const val DOWNLOAD_CHUNK_SIZE_MB = 100
        const val UPLOAD_PAYLOAD_SIZE_BYTES = 1_000_000

        // Estimated overhead factor for typical HTTP(s)/TCP/IP/Ethernet framing over internet.
        // Approx 1500 MTU with ~5% headers overhead (IP/TCP/TLS layers).
        const val PROTOCOL_OVERHEAD_FACTOR = 1.05

        fun calculateMbps(bytes: Long, elapsedSeconds: Double): Double {
            if (elapsedSeconds <= 0) return 0.0
            return (bytes * 8.0) / (elapsedSeconds * 1_000_000.0)
        }
    }

    internal fun baseUrl(serverUrl: String): String {
        val url = serverUrl.trimEnd('/')
        return if (url.endsWith("/backend")) url else "$url/backend"
    }

    private fun requireSuccess(code: Int, url: String) {
        if (code !in 200..299) {
            throw SpeedTestException("HTTP $code from $url")
        }
    }

    suspend fun checkReachability(serverUrl: String, expectIpv6: Boolean): Boolean = withContext(Dispatchers.IO) {
        val clientType = getClient(expectIpv6)
        val request = Request.Builder()
            .url("${baseUrl(serverUrl)}/empty.php?r=warmup")
            .header("Cache-Control", "no-cache")
            .build()
        return@withContext try {
            clientType.newCall(request).execute().use { it.isSuccessful }
        } catch(e: Exception) {
            false
        }
    }

    suspend fun fetchIpInfo(serverUrl: String, useIpv6: Boolean = false): IpInfo = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("${baseUrl(serverUrl)}/getIP.php")
            .header("Cache-Control", "no-cache")
            .build()
        getClient(useIpv6).newCall(request).execute().use { response ->
            requireSuccess(response.code, "getIP.php")
            val body = response.body?.string() ?: "{}"
            val json = JSONObject(body)
            IpInfo(
                ip = json.optString("processedString", json.optString("rawIspInfo", "")),
                isp = json.optString("rawIspInfo", ""),
            )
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
        val activeClient = getClient(useIpv6)
        // Warmup request to establish connection (TCP + TLS handshake)
        try {
            val warmup = Request.Builder()
                .url("${baseUrl(serverUrl)}/empty.php?r=warmup")
                .header("Cache-Control", "no-cache")
                .build()
            activeClient.newCall(warmup).execute().use { requireSuccess(it.code, "empty.php") }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw SpeedTestException("Server unreachable: ${e.message}")
        }

        val pings = mutableListOf<Double>()
        var lastUpdate = 0L
        var consecutiveFailures = 0
        repeat(count) {
            if (!coroutineContext.isActive) return@withContext 0.0 to 0.0
            val start = System.nanoTime()
            val request = Request.Builder()
                .url("${baseUrl(serverUrl)}/empty.php?r=${System.currentTimeMillis()}")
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
                        onUpdate(avgPing, jitter, pings.size, count)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                consecutiveFailures++
                if (consecutiveFailures >= 3) throw SpeedTestException("Ping failed: server not responding")
            }
            if (it < count - 1) {
                delay(delayMs)
            }
        }
        if (pings.isEmpty()) throw SpeedTestException("All ping requests failed")
        val avgPing = pings.average()
        val jitter = if (pings.size >= 2) pings.zipWithNext { a, b -> kotlin.math.abs(a - b) }.average() else 0.0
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
        val activeClient = getClient(useIpv6)
        val startTime = System.currentTimeMillis()
        val endTime = startTime + durationSeconds * 1000L
        val totalBytes = AtomicLong(0L)
        val failedStreams = AtomicInteger(0)
        val startedStreams = AtomicInteger(0)
        val chunkSize = DOWNLOAD_CHUNK_SIZE_MB

        val jobs = (1..streams).map {
            launch {
                val startDelay = if (it <= DOWNLOAD_STREAMS_START) 0L else (it - DOWNLOAD_STREAMS_START) * STREAM_SPAWN_DELAY_MS
                if (startDelay > 0) delay(startDelay)
                startedStreams.incrementAndGet()
                while (System.currentTimeMillis() < endTime && coroutineContext.isActive) {
                    try {
                        val request = Request.Builder()
                            .url("${baseUrl(serverUrl)}/garbage.php?ckSize=$chunkSize&r=${System.currentTimeMillis()}-$it")
                            .header("Cache-Control", "no-cache")
                            .header("Connection", "keep-alive")
                            .build()
                        activeClient.newCall(request).execute().use { response ->
                            requireSuccess(response.code, "garbage.php")
                            val source = response.body?.source() ?: return@use
                            val buffer = ByteArray(131072) // 128KB plain byte array to minimize Okio segment allocations and JNI overhead
                            while (System.currentTimeMillis() < endTime && coroutineContext.isActive) {
                                val read = source.read(buffer)
                                if (read == -1) break
                                totalBytes.addAndGet(read.toLong())
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        failedStreams.incrementAndGet()
                        break
                    }
                }
            }
        }

        // Progress reporter
        val reporter = launch {
            while (coroutineContext.isActive && System.currentTimeMillis() < endTime) {
                if (failedStreams.get() >= streams) {
                    break
                }
                val active = startedStreams.get() - failedStreams.get()
                val elapsed = (System.currentTimeMillis() - startTime) / 1000.0
                if (elapsed > 0) {
                    val rawMbps = (totalBytes.get() * 8.0) / (elapsed * 1_000_000)
                    onProgress(rawMbps, rawMbps * PROTOCOL_OVERHEAD_FACTOR, active)
                }
                delay(PROGRESS_UPDATE_INTERVAL_MS)
            }
        }

        jobs.joinAll()
        reporter.cancel()

        if (failedStreams.get() >= streams && totalBytes.get() == 0L) {
            throw SpeedTestException("Download failed: all streams encountered errors")
        }

        val elapsed = (System.currentTimeMillis() - startTime) / 1000.0
        val rawMbps = if (elapsed > 0) (totalBytes.get() * 8.0) / (elapsed * 1_000_000) else 0.0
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
        val activeClient = getClient(useIpv6)
        val startTime = System.currentTimeMillis()
        val endTime = startTime + durationSeconds * 1000L
        val totalBytes = AtomicLong(0L)
        val failedStreams = AtomicInteger(0)
        val startedStreams = AtomicInteger(0)
        val payload = ByteArray(UPLOAD_PAYLOAD_SIZE_BYTES)

        val jobs = (1..streams).map { streamId ->
            launch {
                val startDelay = if (streamId <= UPLOAD_STREAMS_START) 0L else (streamId - UPLOAD_STREAMS_START) * STREAM_SPAWN_DELAY_MS
                if (startDelay > 0) delay(startDelay)
                startedStreams.incrementAndGet()
                while (System.currentTimeMillis() < endTime && coroutineContext.isActive) {
                    try {
                        val body = payload.toRequestBody(OCTET_STREAM)
                        val request = Request.Builder()
                            .url("${baseUrl(serverUrl)}/empty.php?r=${System.currentTimeMillis()}-$streamId")
                            .header("Connection", "keep-alive")
                            .post(body)
                            .build()
                        activeClient.newCall(request).execute().use { response ->
                            requireSuccess(response.code, "empty.php")
                        }
                        totalBytes.addAndGet(payload.size.toLong())
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        failedStreams.incrementAndGet()
                        break
                    }
                }
            }
        }

        val reporter = launch {
            while (coroutineContext.isActive && System.currentTimeMillis() < endTime) {
                if (failedStreams.get() >= streams) {
                    break
                }
                val active = startedStreams.get() - failedStreams.get()
                val elapsed = (System.currentTimeMillis() - startTime) / 1000.0
                if (elapsed > 0) {
                    val rawMbps = (totalBytes.get() * 8.0) / (elapsed * 1_000_000)
                    onProgress(rawMbps, rawMbps * PROTOCOL_OVERHEAD_FACTOR, active)
                }
                delay(PROGRESS_UPDATE_INTERVAL_MS)
            }
        }

        jobs.joinAll()
        reporter.cancel()

        if (failedStreams.get() >= streams && totalBytes.get() == 0L) {
            throw SpeedTestException("Upload failed: all streams encountered errors")
        }

        val elapsed = (System.currentTimeMillis() - startTime) / 1000.0
        val rawMbps = if (elapsed > 0) (totalBytes.get() * 8.0) / (elapsed * 1_000_000) else 0.0
        rawMbps to (rawMbps * PROTOCOL_OVERHEAD_FACTOR)
    }
}
