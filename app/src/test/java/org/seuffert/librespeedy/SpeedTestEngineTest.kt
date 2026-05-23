package org.seuffert.librespeedy

import android.content.Context
import android.content.res.Resources
import android.util.Log
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.verify
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLongArray
import kotlin.system.measureTimeMillis
import kotlinx.coroutines.test.runTest
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Timeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SpeedTestEngineTest {

    private lateinit var engine: SpeedTestEngine
    private val mockClient = mockk<OkHttpClient>(relaxed = true)
    private val mockContext = mockk<Context>(relaxed = true)
    private val mockResources = mockk<Resources>(relaxed = true)

    @Before
    fun setup() {
        // Mock Log to prevent RuntimeException in unit tests
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.d(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0

        val mockBuilder = mockk<OkHttpClient.Builder>(relaxed = true)
        every { mockClient.newBuilder() } returns mockBuilder
        every { mockBuilder.build() } returns mockClient
        every { mockContext.resources } returns mockResources
        every { mockResources.getBoolean(R.bool.enable_per_stream_logging) } returns false
        engine = SpeedTestEngine(mockClient, mockContext)
    }

    @Test
    fun `baseUrl should append backend if missing`() {
        assertEquals(
            "https://example.com/backend",
            engine.baseUrl("https://example.com").toString(),
        )
        assertEquals(
            "https://example.com/backend",
            engine.baseUrl("https://example.com/").toString(),
        )
    }

    @Test
    fun `baseUrl should not append backend if already present`() {
        assertEquals(
            "https://example.com/backend",
            engine.baseUrl("https://example.com/backend").toString(),
        )
        assertEquals(
            "https://example.com/backend",
            engine.baseUrl("https://example.com/backend/").toString(),
        )
    }

    @Test
    fun `calculateMbps should return correct value`() {
        // 12.5 MB in 1 second = 100 Mbps
        val bytes = 12_500_000L
        val seconds = 1.0
        val result = SpeedTestEngine.calculateMbps(bytes, seconds)
        assertEquals(100.0, result, 0.001)
    }

    @Test
    fun `calculateMbps should handle zero time`() {
        assertEquals(0.0, SpeedTestEngine.calculateMbps(1000, 0.0), 0.0)
    }

    @Test
    fun `fetchIpInfo should parse json correctly`() = runTest {
        val json = """{"processedString": "1.2.3.4", "rawIspInfo": "My ISP"}"""
        val mockCall = mockk<Call>()
        val mockResponse = mockk<Response>()
        val spiedEngine = spyk(engine, recordPrivateCalls = true)

        every { spiedEngine["getClient"](any<Boolean>()) } returns mockClient
        every { mockClient.newCall(any()) } returns mockCall
        every { mockCall.execute() } returns mockResponse
        every { mockResponse.isSuccessful } returns true
        every { mockResponse.code } returns 200
        every { mockResponse.body } returns json.toResponseBody(null)
        every { mockResponse.close() } returns Unit

        val result = spiedEngine.fetchIpInfo("https://server.com")
        assertEquals("1.2.3.4", result.ip)
        assertEquals("My ISP", result.isp)
    }

    @Test
    fun `measureUpload should cancel active call by hard deadline when throughput never leaves warmup`() =
        runTest {
            val mockCall = mockk<Call>()
            val canceled = AtomicBoolean(false)
            val timeout = Timeout()
            val spiedEngine = spyk(engine, recordPrivateCalls = true)

            every { spiedEngine["getClient"](any<Boolean>()) } returns mockClient
            every { mockClient.newCall(any()) } returns mockCall
            every { mockCall.timeout() } returns timeout
            every { mockCall.cancel() } answers { canceled.set(true) }
            every { mockCall.isCanceled() } answers { canceled.get() }
            every { mockCall.execute() } answers
                {
                    while (!canceled.get()) {
                        Thread.sleep(25)
                    }
                    throw IOException("Canceled")
                }

            val elapsedMs = measureTimeMillis {
                val (raw, calculated) =
                    spiedEngine.measureUpload(
                        serverUrl = "https://server.com",
                        durationSeconds = 1,
                        streams = 1,
                    )
                assertEquals(0.0, raw, 0.0)
                assertEquals(0.0, calculated, 0.0)
            }

            verify(atLeast = 1) { mockCall.cancel() }
            assertTrue(
                "Upload should stop within warmup plus measured duration window",
                elapsedMs < 10_000,
            )
        }

    @Test
    fun `per-stream warmup budget correctly discards initial bytes and counts the rest`() {
        val budget = SpeedTestEngine.UPLOAD_STREAM_WARMUP_BYTES.toLong()

        // Builds an isolated accumulator that mirrors the onBytesWritten closure in measureUpload.
        fun makeAccumulator():
            Triple<AtomicLongArray, java.util.concurrent.atomic.AtomicLong, (Long) -> Unit> {
            val remaining = AtomicLongArray(1).also { it.set(0, budget) }
            val total = java.util.concurrent.atomic.AtomicLong(0L)
            val fn: (Long) -> Unit = { writtenDelta ->
                val discard = remaining.get(0)
                val countable =
                    if (discard > 0L) {
                        val consumed = minOf(discard, writtenDelta)
                        remaining.getAndAdd(0, -consumed)
                        writtenDelta - consumed
                    } else {
                        writtenDelta
                    }
                if (countable > 0L) total.addAndGet(countable)
            }
            return Triple(remaining, total, fn)
        }

        // Case 1: write exactly the budget — nothing should be counted, budget exhausted.
        val (r1, t1, a1) = makeAccumulator()
        a1(budget)
        assertEquals(0L, r1.get(0)) // budget fully consumed
        assertEquals(0L, t1.get()) // nothing counted yet
        a1(1L) // next byte post-budget must count
        assertEquals(1L, t1.get())

        // Case 2: single write spanning the boundary (budget + 100 bytes).
        val (r2, t2, a2) = makeAccumulator()
        a2(budget + 100L)
        assertEquals(0L, r2.get(0))
        assertEquals(100L, t2.get()) // only bytes past the budget are counted

        // Case 3: two writes straddling the boundary.
        val (r3, t3, a3) = makeAccumulator()
        a3(budget / 2) // first half: all discarded
        assertEquals(0L, t3.get())
        a3(budget / 2 + 50L) // second half exhausts budget; 50 bytes counted
        assertEquals(50L, t3.get())
        a3(200L) // budget gone: all 200 counted
        assertEquals(250L, t3.get())
        assertEquals(0L, r3.get(0))
    }
}
