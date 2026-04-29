package org.seuffert.net.librespeedy

import android.app.Application
import android.content.SharedPreferences
import android.util.Log
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SpeedTestViewModelTest {

    private val application = mockk<Application>(relaxed = true)
    private val engine = mockk<SpeedTestEngine>(relaxed = true)
    private val sharedPrefs = mockk<SharedPreferences>(relaxed = true)
    private val prefsEditor = mockk<SharedPreferences.Editor>(relaxed = true)
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setup() {
        // Mock Log to prevent RuntimeException in unit tests
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.d(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0

        Dispatchers.setMain(testDispatcher)
        every { application.getSharedPreferences(any(), any()) } returns sharedPrefs
        every { sharedPrefs.edit() } returns prefsEditor
        every { sharedPrefs.getString("server_url", "") } returns ""
        // Mock all getString calls to return deterministic values
        every { application.getString(any()) } returns "Mock"
        every { application.getString(any(), *anyVararg()) } returns "Mock"
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `onServerUrlChange should update state and trigger reachability`() = runTest {
        val viewModel = SpeedTestViewModel(application, engine)
        val newUrl = "https://newserver.com"
        
        coEvery { engine.checkReachability(newUrl, false) } returns ReachabilityResult.Success
        coEvery { engine.checkReachability(newUrl, true) } returns ReachabilityResult.DnsResolutionFailed

        viewModel.onServerUrlChange(newUrl)

        // Immediately after a keystroke: URL is updated, buttons are disabled,
        // but the spinner must NOT appear yet (debounce not elapsed).
        assertEquals(newUrl, viewModel.state.value.serverUrl)
        assertFalse(viewModel.state.value.checkingReachability)
        assertFalse(viewModel.state.value.isIpv4Reachable)
        assertFalse(viewModel.state.value.isIpv6Reachable)

        advanceUntilIdle()

        // After debounce + network probes: spinner gone, reachability flags set.
        assertFalse(viewModel.state.value.checkingReachability)
        assertTrue(viewModel.state.value.isIpv4Reachable)
        assertFalse(viewModel.state.value.isIpv6Reachable)
        // Status text should be set (contains the result)
        assertFalse(viewModel.state.value.statusText.isBlank())

        verify { prefsEditor.putString("server_url", newUrl) }
    }

    @Test
    fun `stopTest should reset phase to IDLE`() = runTest {
        val viewModel = SpeedTestViewModel(application, engine)
        
        // Mocking strings for stopTest
        every { application.getString(R.string.test_stopped) } returns "Stopped"

        viewModel.stopTest()
        
        assertEquals(TestPhase.IDLE, viewModel.state.value.phase)
        assertEquals("Stopped", viewModel.state.value.statusText)
    }

    @Test
    fun `onServerUrlChange with blank URL should disable reachability and clear status`() = runTest {
        val viewModel = SpeedTestViewModel(application, engine)

        // First set a URL with reachability
        val url = "https://server.com"
        coEvery { engine.checkReachability(url, false) } returns ReachabilityResult.Success
        coEvery { engine.checkReachability(url, true) } returns ReachabilityResult.Success
        viewModel.onServerUrlChange(url)
        advanceUntilIdle()
        assertTrue(viewModel.state.value.isIpv4Reachable)
        assertTrue(viewModel.state.value.isIpv6Reachable)

        // Now clear the URL
        viewModel.onServerUrlChange("")

        // Should reset reachability and clear status
        assertFalse(viewModel.state.value.isIpv4Reachable)
        assertFalse(viewModel.state.value.isIpv6Reachable)
        assertFalse(viewModel.state.value.checkingReachability)
        assertEquals("", viewModel.state.value.statusText)
    }

    @Test
    fun `reachability check should show specific error for dns failure`() = runTest {
        val viewModel = SpeedTestViewModel(application, engine)
        val url = "https://invalid-domain-that-does-not-exist.com"

        coEvery { engine.checkReachability(url, false) } returns ReachabilityResult.DnsResolutionFailed
        coEvery { engine.checkReachability(url, true) } returns ReachabilityResult.DnsResolutionFailed

        viewModel.onServerUrlChange(url)
        advanceUntilIdle()

        // Both should be unreachable
        assertFalse(viewModel.state.value.isIpv4Reachable)
        assertFalse(viewModel.state.value.isIpv6Reachable)
        // And the status should contain something (error message)
        assertFalse(viewModel.state.value.statusText.isBlank())
    }

    @Test
    fun `reachability check should show specific error for connection timeout`() = runTest {
        val viewModel = SpeedTestViewModel(application, engine)
        val url = "https://server.example.com"

        coEvery { engine.checkReachability(url, false) } returns ReachabilityResult.ConnectionTimeout
        coEvery { engine.checkReachability(url, true) } returns ReachabilityResult.ConnectionTimeout

        viewModel.onServerUrlChange(url)
        advanceUntilIdle()

        // Both should be unreachable
        assertFalse(viewModel.state.value.isIpv4Reachable)
        assertFalse(viewModel.state.value.isIpv6Reachable)
        // And the status should contain something (error message)
        assertFalse(viewModel.state.value.statusText.isBlank())
    }
}
