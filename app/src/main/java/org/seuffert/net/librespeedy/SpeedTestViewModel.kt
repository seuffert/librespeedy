package org.seuffert.net.librespeedy

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import androidx.core.content.edit

private const val TAG = "LSP-ViewModel"

enum class TestPhase { IDLE, PING, DOWNLOAD, UPLOAD, DONE }

data class SpeedTestUiState(
    val serverUrl: String = "",
    val phase: TestPhase = TestPhase.IDLE,
    val ping: Double = 0.0,
    val jitter: Double = 0.0,
    val rawDownloadMbps: Double = 0.0,
    val downloadMbps: Double = 0.0,
    val rawUploadMbps: Double = 0.0,
    val uploadMbps: Double = 0.0,
    val downloadProgress: Float = 0f,
    val uploadProgress: Float = 0f,
    val ipInfo: IpInfo? = null,
    val error: String? = null,
    val statusText: String = "",
    val isIpv4Reachable: Boolean = false,
    val isIpv6Reachable: Boolean = false,
    val checkingReachability: Boolean = false,
)

@HiltViewModel
class SpeedTestViewModel @Inject constructor(
    application: Application,
    private val engine: SpeedTestEngine
) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("librespeedy", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(
        SpeedTestUiState(serverUrl = prefs.getString("server_url", "") ?: "")
    )
    val state: StateFlow<SpeedTestUiState> = _state.asStateFlow()

    private var testJob: Job? = null
    private var reachabilityJob: Job? = null

    init {
        checkServerUrl()
    }

    companion object {
        private const val TEST_DURATION_MS = 15_000L
        private const val DOWNLOAD_STREAMS = 8
        private const val UPLOAD_STREAMS = 4
        private const val REACHABILITY_DEBOUNCE_MS = 1_000L
    }

    fun onServerUrlChange(url: String) {
        Log.d(TAG, "User entered server URL: $url")
        _state.update { it.copy(serverUrl = url) }
        prefs.edit { putString("server_url", url) }
        checkServerUrl()
    }

    private fun checkServerUrl() {
        val url = _state.value.serverUrl.trim()
        Log.d(TAG, "checkServerUrl() called with: '$url'")
        if (url.isBlank()) {
            Log.d(TAG, "URL is blank, disabling reachability")
            _state.update { it.copy(isIpv4Reachable = false, isIpv6Reachable = false, checkingReachability = false, statusText = "") }
            return
        }
        // Cancel any pending check and immediately disable the start buttons
        // without showing the spinner — the spinner only appears during the actual
        // network probes so it never flickers while the user is still typing.
        reachabilityJob?.cancel()
        Log.d(TAG, "Cancelled previous reachability job, starting debounce...")
        _state.update { it.copy(isIpv4Reachable = false, isIpv6Reachable = false, checkingReachability = false, statusText = "") }
        reachabilityJob = viewModelScope.launch {
            try {
                delay(REACHABILITY_DEBOUNCE_MS) // wait until the user stops typing
                Log.d(TAG, "Debounce elapsed, starting reachability checks...")
                _state.update { it.copy(checkingReachability = true, statusText = getApplication<Application>().getString(R.string.checking_reachability)) } // show spinner now
                val v4Result = engine.checkReachability(url, false)
                Log.d(TAG, "IPv4 reachability result: $v4Result")
                val v6Result = engine.checkReachability(url, true)
                Log.d(TAG, "IPv6 reachability result: $v6Result")

                val v4Reachable = v4Result is ReachabilityResult.Success
                val v6Reachable = v6Result is ReachabilityResult.Success
                Log.d(TAG, "Reachability check complete: IPv4=$v4Reachable, IPv6=$v6Reachable")

                // Determine status text based on results
                val statusText = when {
                    // If both work, show the checkmarks
                    v4Reachable && v6Reachable -> {
                        Log.d(TAG, "Both protocols reachable")
                        getApplication<Application>().getString(R.string.reachability_status, "✓", "✓")
                    }
                    // If one works, show that one succeeded
                    v4Reachable || v6Reachable -> {
                        Log.d(TAG, "One protocol reachable")
                        val v4Status = if (v4Reachable) "✓" else "✗"
                        val v6Status = if (v6Reachable) "✓" else "✗"
                        getApplication<Application>().getString(R.string.reachability_status, v4Status, v6Status)
                    }
                    // Both failed - show the first error we encountered
                    else -> {
                        Log.d(TAG, "Both protocols failed, showing error: $v4Result")
                        formatReachabilityError(v4Result)
                    }
                }

                _state.update { it.copy(isIpv4Reachable = v4Reachable, isIpv6Reachable = v6Reachable, checkingReachability = false, statusText = statusText) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                Log.d(TAG, "Reachability check cancelled")
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Unexpected error during reachability check", e)
                _state.update { it.copy(isIpv4Reachable = false, isIpv6Reachable = false, checkingReachability = false, statusText = "") }
            }
        }
    }

    private fun formatReachabilityError(result: ReachabilityResult): String {
        val app = getApplication<Application>()
        return when (result) {
            is ReachabilityResult.InvalidUrl -> {
                Log.d(TAG, "Error: Invalid URL format")
                app.getString(R.string.reachability_invalid_url)
            }
            ReachabilityResult.DnsResolutionFailed -> {
                Log.d(TAG, "Error: DNS resolution failed")
                app.getString(R.string.reachability_dns_failed)
            }
            ReachabilityResult.ConnectionTimeout -> {
                Log.d(TAG, "Error: Connection timeout")
                app.getString(R.string.reachability_connection_timeout)
            }
            is ReachabilityResult.HttpError -> {
                Log.d(TAG, "Error: HTTP ${result.code}")
                app.getString(R.string.reachability_http_error, result.code)
            }
            ReachabilityResult.SslError -> {
                Log.d(TAG, "Error: SSL/TLS error")
                app.getString(R.string.reachability_ssl_error)
            }
            ReachabilityResult.ConnectionRefused -> {
                Log.d(TAG, "Error: Connection refused")
                app.getString(R.string.reachability_connection_refused)
            }
            is ReachabilityResult.Other -> {
                Log.d(TAG, "Error: ${result.reason}")
                app.getString(R.string.reachability_unknown_error, result.reason)
            }
            ReachabilityResult.Success -> "" // Should not happen in this context
        }
    }

    fun startTest(useIpv6: Boolean) {
        val url = _state.value.serverUrl.trim()
        Log.d(TAG, "startTest() called - IPv6: $useIpv6, URL: $url")
        if (url.isBlank()) {
            Log.e(TAG, "startTest() failed: URL is blank")
            _state.update { it.copy(error = getApplication<Application>().getString(R.string.error_enter_url)) }
            return
        }

        testJob?.cancel()
        _state.update {
            it.copy(
                phase = TestPhase.PING,
                ping = 0.0, jitter = 0.0,
                rawDownloadMbps = 0.0, downloadMbps = 0.0,
                rawUploadMbps = 0.0, uploadMbps = 0.0,
                downloadProgress = 0f, uploadProgress = 0f,
                ipInfo = null, error = null, statusText = "",
            )
        }

        testJob = viewModelScope.launch {
            try {
                // IP info
                Log.d(TAG, "Test started. Fetching IP info...")
                _state.update { it.copy(statusText = getApplication<Application>().getString(R.string.fetching_ip)) }
                try {
                    val ipInfo = engine.fetchIpInfo(url, useIpv6)
                    Log.d(TAG, "IP info fetched: ${ipInfo.ip}")
                    _state.update { it.copy(ipInfo = ipInfo) }
                } catch (e: Exception) {
                    Log.w(TAG, "IP fetch failed: ${e.message}")
                    _state.update { it.copy(statusText = getApplication<Application>().getString(R.string.ip_fetch_failed, e.localizedMessage)) }
                }

                // Ping & jitter
                Log.d(TAG, "Starting ping measurement...")
                _state.update { it.copy(statusText = getApplication<Application>().getString(R.string.warming_up)) }
                engine.measurePing(url, useIpv6 = useIpv6) { ping, jitter, completed, total ->
                    if (completed % 5 == 0) Log.d(TAG, "Ping progress: $completed/$total samples")
                    _state.update { it.copy(ping = ping, jitter = jitter, statusText = getApplication<Application>().getString(R.string.ping_sample, completed, total)) }
                }
                val finalPing = _state.value.ping
                val finalJitter = _state.value.jitter
                Log.d(TAG, "Ping complete: ping=${String.format("%.2f", finalPing)}ms, jitter=${String.format("%.2f", finalJitter)}ms")

                // Download
                Log.d(TAG, "Starting download test ($DOWNLOAD_STREAMS streams, ${TEST_DURATION_MS / 1000}s)...")
                _state.update { it.copy(phase = TestPhase.DOWNLOAD, downloadProgress = 0f, statusText = getApplication<Application>().getString(R.string.download_info, DOWNLOAD_STREAMS, TEST_DURATION_MS / 1000)) }
                val dlStart = System.currentTimeMillis()
                var activeDlStreams = DOWNLOAD_STREAMS
                val dlProgressJob = launch {
                    while (true) {
                        val p = ((System.currentTimeMillis() - dlStart).toFloat() / TEST_DURATION_MS).coerceIn(0f, 1f)
                        val elapsed = (System.currentTimeMillis() - dlStart) / 1000
                        _state.update { it.copy(downloadProgress = p, statusText = getApplication<Application>().getString(R.string.download_progress, activeDlStreams, elapsed, TEST_DURATION_MS / 1000)) }
                        delay(200L) // Slower updates to reduce recompositions
                    }
                }
                val dlParams = engine.measureDownload(url, useIpv6 = useIpv6, durationSeconds = (TEST_DURATION_MS / 1000).toInt(), streams = DOWNLOAD_STREAMS) { rawMbps, calcMbps, active ->
                    activeDlStreams = active
                    _state.update { it.copy(rawDownloadMbps = rawMbps, downloadMbps = calcMbps) }
                }
                dlProgressJob.cancel()
                Log.d(TAG, "Download complete: raw=${String.format("%.2f", dlParams.first)} Mbps, calc=${String.format("%.2f", dlParams.second)} Mbps")
                _state.update { it.copy(rawDownloadMbps = dlParams.first, downloadMbps = dlParams.second, downloadProgress = 1f, statusText = getApplication<Application>().getString(R.string.download_complete, dlParams.second)) }

                // Upload
                Log.d(TAG, "Starting upload test ($UPLOAD_STREAMS streams, ${TEST_DURATION_MS / 1000}s)...")
                _state.update { it.copy(phase = TestPhase.UPLOAD, uploadProgress = 0f, statusText = getApplication<Application>().getString(R.string.upload_info, UPLOAD_STREAMS, TEST_DURATION_MS / 1000)) }
                val ulStart = System.currentTimeMillis()
                var activeUlStreams = UPLOAD_STREAMS
                val ulProgressJob = launch {
                    while (true) {
                        val p = ((System.currentTimeMillis() - ulStart).toFloat() / TEST_DURATION_MS).coerceIn(0f, 1f)
                        val elapsed = (System.currentTimeMillis() - ulStart) / 1000
                        _state.update { it.copy(uploadProgress = p, statusText = getApplication<Application>().getString(R.string.upload_progress, activeUlStreams, elapsed, TEST_DURATION_MS / 1000)) }
                        delay(200L)
                    }
                }
                val ulParams = engine.measureUpload(url, useIpv6 = useIpv6, durationSeconds = (TEST_DURATION_MS / 1000).toInt(), streams = UPLOAD_STREAMS) { rawMbps, calcMbps, active ->
                    activeUlStreams = active
                    _state.update { it.copy(rawUploadMbps = rawMbps, uploadMbps = calcMbps) }
                }
                ulProgressJob.cancel()
                Log.d(TAG, "Upload complete: raw=${String.format("%.2f", ulParams.first)} Mbps, calc=${String.format("%.2f", ulParams.second)} Mbps")
                _state.update { it.copy(rawUploadMbps = ulParams.first, uploadMbps = ulParams.second, uploadProgress = 1f, phase = TestPhase.DONE, statusText = getApplication<Application>().getString(R.string.test_complete)) }
                Log.d(TAG, "✓ Test completed successfully")

            } catch (e: kotlinx.coroutines.CancellationException) {
                // Task was cancelled by the user via stopTest()
                Log.d(TAG, "Test cancelled by user")
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Test failed with error: ${e.message}", e)
                _state.update { it.copy(error = e.message ?: getApplication<Application>().getString(R.string.test_failed), phase = TestPhase.IDLE, statusText = getApplication<Application>().getString(R.string.error_msg, e.message)) }
            }
        }
    }

    fun stopTest() {
        Log.d(TAG, "stopTest() called")
        testJob?.cancel()
        _state.update { it.copy(phase = TestPhase.IDLE, statusText = getApplication<Application>().getString(R.string.test_stopped)) }
    }
}
