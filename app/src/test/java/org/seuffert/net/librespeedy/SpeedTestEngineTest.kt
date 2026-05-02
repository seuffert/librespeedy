package org.seuffert.net.librespeedy

import android.content.Context
import android.content.res.Resources
import android.util.Log
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.verify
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
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.measureTimeMillis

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
        assertEquals("https://example.com/backend", engine.baseUrl("https://example.com").toString())
        assertEquals("https://example.com/backend", engine.baseUrl("https://example.com/").toString())
    }

    @Test
    fun `baseUrl should not append backend if already present`() {
        assertEquals("https://example.com/backend", engine.baseUrl("https://example.com/backend").toString())
        assertEquals("https://example.com/backend", engine.baseUrl("https://example.com/backend/").toString())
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
    fun `measureUpload should cancel active call by hard deadline when throughput never leaves warmup`() = runTest {
        val mockCall = mockk<Call>()
        val canceled = AtomicBoolean(false)
        val timeout = Timeout()
        val spiedEngine = spyk(engine, recordPrivateCalls = true)

        every { spiedEngine["getClient"](any<Boolean>()) } returns mockClient
        every { mockClient.newCall(any()) } returns mockCall
        every { mockCall.timeout() } returns timeout
        every { mockCall.cancel() } answers { canceled.set(true) }
        every { mockCall.isCanceled() } answers { canceled.get() }
        every { mockCall.execute() } answers {
            while (!canceled.get()) {
                Thread.sleep(25)
            }
            throw IOException("Canceled")
        }

        val elapsedMs = measureTimeMillis {
            val (raw, calculated) = spiedEngine.measureUpload(
                serverUrl = "https://server.com",
                durationSeconds = 1,
                streams = 1,
            )
            assertEquals(0.0, raw, 0.0)
            assertEquals(0.0, calculated, 0.0)
        }

        verify(atLeast = 1) { mockCall.cancel() }
        assertTrue("Upload should stop within warmup plus measured duration window", elapsedMs < 10_000)
    }
}
