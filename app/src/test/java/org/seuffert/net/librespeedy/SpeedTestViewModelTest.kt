package org.seuffert.net.librespeedy

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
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
        Dispatchers.setMain(testDispatcher)
        every { application.getSharedPreferences(any(), any()) } returns sharedPrefs
        every { sharedPrefs.edit() } returns prefsEditor
        every { sharedPrefs.getString("server_url", "") } returns ""
        every { application.getString(any()) } returns "Mock String"
        every { application.getString(any(), *anyVararg()) } returns "Mock String with Args"
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `onServerUrlChange should update state and trigger reachability`() = runTest {
        val viewModel = SpeedTestViewModel(application, engine)
        val newUrl = "https://newserver.com"
        
        coEvery { engine.checkReachability(newUrl, false) } returns true
        coEvery { engine.checkReachability(newUrl, true) } returns false

        viewModel.onServerUrlChange(newUrl)
        
        assertEquals(newUrl, viewModel.state.value.serverUrl)
        assertTrue(viewModel.state.value.checkingReachability)

        advanceUntilIdle()

        assertFalse(viewModel.state.value.checkingReachability)
        assertTrue(viewModel.state.value.isIpv4Reachable)
        assertFalse(viewModel.state.value.isIpv6Reachable)
        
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
}
