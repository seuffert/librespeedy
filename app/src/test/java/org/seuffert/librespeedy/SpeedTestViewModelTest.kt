package org.seuffert.librespeedy

import android.app.Application
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.util.Log
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SpeedTestViewModelTest {

    private val application = mockk<Application>(relaxed = true)
    private val engine = mockk<SpeedTestEngine>(relaxed = true)
    private val publicServerListLoader = mockk<PublicServerListLoader>(relaxed = true)
    private val noOpCountryLookup: CountryLookupRepository = mockk {
        every { lookupCountry(any()) } returns null
    }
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
        every { application.getSystemService(ConnectivityManager::class.java) } returns null
        every { sharedPrefs.edit() } returns prefsEditor
        every { sharedPrefs.getString("server_url", "") } returns ""
        // Treat all boolean preferences as already set (e.g. disclaimer acknowledged) so
        // tests that exercise list-loading behaviour are not blocked by the disclaimer guard.
        // Override per-key in individual tests that specifically need the unacknowledged state.
        every { sharedPrefs.getBoolean(any(), any()) } returns true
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
        val viewModel =
            SpeedTestViewModel(application, engine, publicServerListLoader, noOpCountryLookup)
        val newUrl = "https://newserver.com"

        coEvery { engine.checkReachability(newUrl, false) } returns ReachabilityResult.Success
        coEvery { engine.checkReachability(newUrl, true) } returns
            ReachabilityResult.DnsResolutionFailed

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
        val viewModel =
            SpeedTestViewModel(application, engine, publicServerListLoader, noOpCountryLookup)

        // Mocking strings for stopTest
        every { application.getString(R.string.test_stopped) } returns "Stopped"

        viewModel.stopTest()

        assertEquals(TestPhase.IDLE, viewModel.state.value.phase)
        assertEquals("Stopped", viewModel.state.value.statusText)
        assertEquals(null, viewModel.state.value.selectedTestIpv6)
    }

    @Test
    fun `onServerUrlChange with blank URL should disable reachability and clear status`() =
        runTest {
            val viewModel =
                SpeedTestViewModel(application, engine, publicServerListLoader, noOpCountryLookup)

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
        val viewModel =
            SpeedTestViewModel(application, engine, publicServerListLoader, noOpCountryLookup)
        val url = "https://invalid-domain-that-does-not-exist.com"

        coEvery { engine.checkReachability(url, false) } returns
            ReachabilityResult.DnsResolutionFailed
        coEvery { engine.checkReachability(url, true) } returns
            ReachabilityResult.DnsResolutionFailed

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
        val viewModel =
            SpeedTestViewModel(application, engine, publicServerListLoader, noOpCountryLookup)
        val url = "https://server.example.com"

        coEvery { engine.checkReachability(url, false) } returns
            ReachabilityResult.ConnectionTimeout
        coEvery { engine.checkReachability(url, true) } returns ReachabilityResult.ConnectionTimeout

        viewModel.onServerUrlChange(url)
        advanceUntilIdle()

        // Both should be unreachable
        assertFalse(viewModel.state.value.isIpv4Reachable)
        assertFalse(viewModel.state.value.isIpv6Reachable)
        // And the status should contain something (error message)
        assertFalse(viewModel.state.value.statusText.isBlank())
    }

    @Test
    fun `startTest should collect bandwidth samples for chart`() = runTest {
        val url = "https://server.com"
        coEvery { engine.checkReachability(url, false) } returns ReachabilityResult.Success
        coEvery { engine.checkReachability(url, true) } returns ReachabilityResult.Success
        coEvery { engine.fetchIpInfo(url, false) } returns IpInfo(ip = "1.1.1.1", isp = "Test ISP")
        coEvery { engine.measurePing(url, false, any(), any(), any(), any()) } coAnswers
            {
                val onUpdate = arg<(Double, Double, Int, Int) -> Unit>(5)
                onUpdate(12.0, 1.2, 20, 20)
                12.0 to 1.2
            }
        coEvery { engine.measureDownload(url, false, any(), any(), any(), any()) } coAnswers
            {
                val onProgress = arg<(Double, Double, Int) -> Unit>(5)
                onProgress(50.0, 52.5, 8)
                onProgress(60.0, 63.0, 8)
                60.0 to 63.0
            }
        coEvery { engine.measureUpload(url, false, any(), any(), any(), any()) } coAnswers
            {
                val onProgress = arg<(Double, Double, Int, Double, Boolean, Double) -> Unit>(5)
                onProgress(0.0, 0.0, 1, 0.0, true, 0.0)
                onProgress(20.0, 21.0, 2, 2.0, false, 21.0)
                onProgress(30.0, 31.5, 4, 5.0, false, 31.5)
                30.0 to 31.5
            }

        val viewModel =
            SpeedTestViewModel(application, engine, publicServerListLoader, noOpCountryLookup)
        viewModel.onServerUrlChange(url)
        advanceUntilIdle()

        viewModel.startTest(useIpv6 = false)
        advanceUntilIdle()

        assertTrue(viewModel.state.value.downloadSamples.isNotEmpty())
        assertTrue(viewModel.state.value.uploadSamples.isNotEmpty())
        assertEquals(TestPhase.DONE, viewModel.state.value.phase)
    }

    @Test
    fun `onServerUrlChange should populate ip info from reachability ips`() = runTest {
        val viewModel =
            SpeedTestViewModel(application, engine, publicServerListLoader, noOpCountryLookup)
        val url = "https://server.com"

        coEvery { engine.checkReachability(url, false) } returns
            ReachabilityResult.SuccessWithIp("198.51.100.7")
        coEvery { engine.checkReachability(url, true) } returns
            ReachabilityResult.SuccessWithIp("2001:db8::7")

        viewModel.onServerUrlChange(url)
        advanceUntilIdle()

        assertTrue(viewModel.state.value.isIpv4Reachable)
        assertTrue(viewModel.state.value.isIpv6Reachable)
        assertEquals("198.51.100.7", viewModel.state.value.preflightIpv4)
        assertEquals("2001:db8::7", viewModel.state.value.preflightIpv6)
    }

    @Test
    fun `onServerUrlChange should fallback to fetchIpInfo for preflight ips`() = runTest {
        val viewModel =
            SpeedTestViewModel(application, engine, publicServerListLoader, noOpCountryLookup)
        val url = "https://server.com"

        coEvery { engine.checkReachability(url, false) } returns ReachabilityResult.Success
        coEvery { engine.checkReachability(url, true) } returns ReachabilityResult.Success
        coEvery { engine.fetchIpInfo(url, false) } returns IpInfo(ip = "203.0.113.9")
        coEvery { engine.fetchIpInfo(url, true) } returns IpInfo(ip = "2001:db8::9")

        viewModel.onServerUrlChange(url)
        advanceUntilIdle()

        assertEquals("203.0.113.9", viewModel.state.value.preflightIpv4)
        assertEquals("2001:db8::9", viewModel.state.value.preflightIpv6)
    }

    @Test
    fun `onSystemNetworkChanged should show status and trigger debounced recheck`() = runTest {
        val viewModel =
            SpeedTestViewModel(application, engine, publicServerListLoader, noOpCountryLookup)
        val url = "https://server.com"

        every { application.getString(R.string.network_changed_rechecking) } returns
            "Network changed"
        coEvery { engine.checkReachability(url, false) } returns ReachabilityResult.Success
        coEvery { engine.checkReachability(url, true) } returns ReachabilityResult.Success

        viewModel.onServerUrlChange(url)
        advanceUntilIdle()

        viewModel.onSystemNetworkChanged()

        // Immediately after event, user sees network-change message.
        assertEquals("Network changed", viewModel.state.value.statusText)

        // Recheck should still be debounced.
        advanceTimeBy(999)
        coVerify(exactly = 1) { engine.checkReachability(url, false) }
        coVerify(exactly = 1) { engine.checkReachability(url, true) }

        advanceUntilIdle()
        coVerify(exactly = 2) { engine.checkReachability(url, false) }
        coVerify(exactly = 2) { engine.checkReachability(url, true) }
    }

    // -------------------------------------------------------------------------
    // Public server list and selection
    // -------------------------------------------------------------------------

    /**
     * Helper that builds a minimal [ResolvedServerBackend] via the resolver so concrete URL fields
     * are populated (avoids manual construction of HttpUrl).
     */
    private fun makeServer(name: String, id: Int, pingMs: Long?) =
        ServerBackendResolver.resolve(
                name = name,
                rawBaseUrl = "https://${name.lowercase().replace(" ", "")}.example.com/backend",
                id = id,
            )
            .copy(pingMs = pingMs)

    @Test
    fun `loadPublicServerList stores sorted server list and opens sheet`() = runTest {
        val servers =
            listOf(
                makeServer("Slow", id = 3, pingMs = 200L),
                makeServer("Fast", id = 1, pingMs = 10L),
                makeServer("Medium", id = 2, pingMs = 75L),
            )
        coEvery { publicServerListLoader.load(any(), any(), any()) } returns
            PublicServerListResult(servers = servers, totalParsed = servers.size)

        val viewModel =
            SpeedTestViewModel(application, engine, publicServerListLoader, noOpCountryLookup)
        viewModel.loadPublicServerList()
        advanceUntilIdle()

        val state = viewModel.state.value
        assertFalse(state.isLoadingPublicList)
        assertEquals(3, state.publicServerList.size)
        // Sorted by ping ascending: Fast (10) → Medium (75) → Slow (200).
        assertEquals("Fast", state.publicServerList[0].name)
        assertEquals("Medium", state.publicServerList[1].name)
        assertEquals("Slow", state.publicServerList[2].name)
        // Sheet should be auto-opened after a successful load.
        assertTrue(state.isServerListSheetOpen)
    }

    @Test
    fun `onPublicServerSelected sets url, records selection, closes sheet, triggers check`() =
        runTest {
            val server = makeServer("TestNode", id = 42, pingMs = 18L)
            val url = server.rawBaseUrl
            // The ViewModel passes the pre-resolved backend to the engine when a public server is
            // selected, so we match any() for the third (preResolvedBackend) argument.
            coEvery { engine.checkReachability(url, false, any()) } returns
                ReachabilityResult.Success
            coEvery { engine.checkReachability(url, true, any()) } returns
                ReachabilityResult.DnsResolutionFailed

            val viewModel =
                SpeedTestViewModel(application, engine, publicServerListLoader, noOpCountryLookup)
            viewModel.onPublicServerSelected(server)

            // Immediate state: URL filled, server recorded, sheet closed.
            assertEquals(url, viewModel.state.value.serverUrl)
            assertEquals(server, viewModel.state.value.selectedPublicServer)
            assertFalse(viewModel.state.value.isServerListSheetOpen)

            advanceUntilIdle()

            // Reachability check must have been triggered with the pre-resolved backend.
            coVerify { engine.checkReachability(url, false, any()) }
            assertTrue(viewModel.state.value.isIpv4Reachable)

            // Public server selection must NOT be persisted to SharedPreferences.
            // On next launch the list would be gone, causing the URL to appear as a
            // plain manual entry with no associated ResolvedServerBackend.
            verify(exactly = 0) { prefsEditor.putString("server_url", url) }
        }

    @Test
    fun `onServerUrlChange clears selectedPublicServer`() = runTest {
        val server = makeServer("TestNode", id = 42, pingMs = 5L)
        val viewModel =
            SpeedTestViewModel(application, engine, publicServerListLoader, noOpCountryLookup)

        // Select a public server first.
        viewModel.onPublicServerSelected(server)
        assertEquals(server, viewModel.state.value.selectedPublicServer)

        // Manually editing the URL field must clear the selection.
        viewModel.onServerUrlChange("https://custom.example.com")
        assertNull(viewModel.state.value.selectedPublicServer)
    }

    @Test
    fun `onServerListSheetOpen does nothing when list is empty`() = runTest {
        val viewModel =
            SpeedTestViewModel(application, engine, publicServerListLoader, noOpCountryLookup)
        // No list loaded yet.
        viewModel.onServerListSheetOpen()
        assertFalse(viewModel.state.value.isServerListSheetOpen)
    }

    @Test
    fun `onServerListSheetDismiss closes sheet without clearing selection`() = runTest {
        val server = makeServer("TestNode", id = 1, pingMs = 20L)
        val servers = listOf(server)
        coEvery { publicServerListLoader.load(any(), any(), any()) } returns
            PublicServerListResult(servers = servers, totalParsed = 1)

        val viewModel =
            SpeedTestViewModel(application, engine, publicServerListLoader, noOpCountryLookup)
        viewModel.loadPublicServerList()
        advanceUntilIdle()
        // Sheet was auto-opened; select a server so selection is non-null.
        viewModel.onPublicServerSelected(server)
        // Re-open the sheet manually for the dismiss test.
        viewModel.onServerListSheetOpen()
        assertTrue(viewModel.state.value.isServerListSheetOpen)

        viewModel.onServerListSheetDismiss()

        assertFalse(viewModel.state.value.isServerListSheetOpen)
        // Selection must NOT be cleared by a dismiss.
        assertEquals(server, viewModel.state.value.selectedPublicServer)
    }

    // -------------------------------------------------------------------------
    // Public server disclaimer
    // -------------------------------------------------------------------------

    @Test
    fun `loadPublicServerList shows disclaimer when not yet acknowledged`() = runTest {
        // Override setup so disclaimer has NOT been acknowledged.
        every { sharedPrefs.getBoolean(any(), any()) } returns false

        val viewModel =
            SpeedTestViewModel(application, engine, publicServerListLoader, noOpCountryLookup)
        viewModel.loadPublicServerList()

        // Dialog must be open; list must NOT have started loading.
        assertTrue(viewModel.state.value.isPublicServerDisclaimerOpen)
        assertFalse(viewModel.state.value.isLoadingPublicList)
        coVerify(exactly = 0) { publicServerListLoader.load(any(), any(), any()) }
    }

    @Test
    fun `onPublicServerDisclaimerDismissed closes dialog without loading list`() = runTest {
        every { sharedPrefs.getBoolean(any(), any()) } returns false

        val viewModel =
            SpeedTestViewModel(application, engine, publicServerListLoader, noOpCountryLookup)
        viewModel.loadPublicServerList() // triggers dialog
        assertTrue(viewModel.state.value.isPublicServerDisclaimerOpen)

        viewModel.onPublicServerDisclaimerDismissed()

        assertFalse(viewModel.state.value.isPublicServerDisclaimerOpen)
        coVerify(exactly = 0) { publicServerListLoader.load(any(), any(), any()) }
    }

    @Test
    fun `onPublicServerDisclaimerAccepted persists flag and loads list`() = runTest {
        every { sharedPrefs.getBoolean(any(), any()) } returns false
        val servers = listOf(makeServer("Fast", id = 1, pingMs = 10L))
        coEvery { publicServerListLoader.load(any(), any(), any()) } returns
            PublicServerListResult(servers = servers, totalParsed = 1)

        val viewModel =
            SpeedTestViewModel(application, engine, publicServerListLoader, noOpCountryLookup)
        viewModel.loadPublicServerList() // triggers dialog
        viewModel.onPublicServerDisclaimerAccepted()
        advanceUntilIdle()

        // Dialog must be closed.
        assertFalse(viewModel.state.value.isPublicServerDisclaimerOpen)
        // Acknowledgement flag must have been persisted.
        verify { prefsEditor.putBoolean("public_server_disclaimer_ack", true) }
        // List must have been loaded and sheet opened.
        assertEquals(1, viewModel.state.value.publicServerList.size)
        assertTrue(viewModel.state.value.isServerListSheetOpen)
    }

    // -------------------------------------------------------------------------
    // Getting-started help dialog
    // -------------------------------------------------------------------------

    @Test
    fun `on first run isHelpDialogOpen is true`() = runTest {
        // help_shown not set → false; disclaimer already ack'd so it doesn't interfere.
        every { sharedPrefs.getBoolean("help_shown", false) } returns false
        every { sharedPrefs.getBoolean("public_server_disclaimer_ack", false) } returns true

        val viewModel =
            SpeedTestViewModel(application, engine, publicServerListLoader, noOpCountryLookup)

        assertTrue(viewModel.state.value.isHelpDialogOpen)
    }

    @Test
    fun `on subsequent runs isHelpDialogOpen is false`() = runTest {
        // Default setup already returns true for all booleans (help already shown).
        val viewModel =
            SpeedTestViewModel(application, engine, publicServerListLoader, noOpCountryLookup)

        assertFalse(viewModel.state.value.isHelpDialogOpen)
    }

    @Test
    fun `onHelpDialogDismissed persists flag and closes dialog`() = runTest {
        every { sharedPrefs.getBoolean("help_shown", false) } returns false
        every { sharedPrefs.getBoolean("public_server_disclaimer_ack", false) } returns true

        val viewModel =
            SpeedTestViewModel(application, engine, publicServerListLoader, noOpCountryLookup)
        assertTrue(viewModel.state.value.isHelpDialogOpen)

        viewModel.onHelpDialogDismissed()

        assertFalse(viewModel.state.value.isHelpDialogOpen)
        verify { prefsEditor.putBoolean("help_shown", true) }
    }

    @Test
    fun `onHelpIconClicked reopens dialog`() = runTest {
        // Default setup: help already shown → dialog starts closed.
        val viewModel =
            SpeedTestViewModel(application, engine, publicServerListLoader, noOpCountryLookup)
        assertFalse(viewModel.state.value.isHelpDialogOpen)

        viewModel.onHelpIconClicked()

        assertTrue(viewModel.state.value.isHelpDialogOpen)
    }
}
