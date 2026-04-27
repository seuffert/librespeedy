package org.seuffert.net.librespeedy

import android.app.Application
import android.content.Context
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
        private const val PARALLEL_STREAMS = 8
    }

    fun onServerUrlChange(url: String) {
        _state.update { it.copy(serverUrl = url) }
        prefs.edit().putString("server_url", url).apply()
        checkServerUrl()
    }

    private fun checkServerUrl() {
        val url = _state.value.serverUrl.trim()
        if (url.isBlank()) {
            _state.update { it.copy(isIpv4Reachable = false, isIpv6Reachable = false, checkingReachability = false) }
            return
        }
        reachabilityJob?.cancel()
        _state.update { it.copy(isIpv4Reachable = false, isIpv6Reachable = false, checkingReachability = true) }
        reachabilityJob = viewModelScope.launch {
            try {
                delay(300L) // debounce
                val v4 = engine.checkReachability(url, false)
                val v6 = engine.checkReachability(url, true)
                _state.update { it.copy(isIpv4Reachable = v4, isIpv6Reachable = v6, checkingReachability = false) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(isIpv4Reachable = false, isIpv6Reachable = false, checkingReachability = false) }
            }
        }
    }

    fun startTest(useIpv6: Boolean) {
        val url = _state.value.serverUrl.trim()
        if (url.isBlank()) {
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
                _state.update { it.copy(statusText = getApplication<Application>().getString(R.string.fetching_ip)) }
                try {
                    val ipInfo = engine.fetchIpInfo(url, useIpv6)
                    _state.update { it.copy(ipInfo = ipInfo) }
                } catch (e: Exception) {
                    _state.update { it.copy(statusText = getApplication<Application>().getString(R.string.ip_fetch_failed, e.localizedMessage)) }
                }

                // Ping & jitter
                _state.update { it.copy(statusText = getApplication<Application>().getString(R.string.warming_up)) }
                engine.measurePing(url, useIpv6 = useIpv6) { ping, jitter, completed, total ->
                    _state.update { it.copy(ping = ping, jitter = jitter, statusText = getApplication<Application>().getString(R.string.ping_sample, completed, total)) }
                }

                // Download
                _state.update { it.copy(phase = TestPhase.DOWNLOAD, downloadProgress = 0f, statusText = getApplication<Application>().getString(R.string.download_info, PARALLEL_STREAMS, TEST_DURATION_MS / 1000)) }
                val dlStart = System.currentTimeMillis()
                var activeDlStreams = PARALLEL_STREAMS
                val dlProgressJob = launch {
                    while (true) {
                        val p = ((System.currentTimeMillis() - dlStart).toFloat() / TEST_DURATION_MS).coerceIn(0f, 1f)
                        val elapsed = (System.currentTimeMillis() - dlStart) / 1000
                        _state.update { it.copy(downloadProgress = p, statusText = getApplication<Application>().getString(R.string.download_progress, activeDlStreams, elapsed, TEST_DURATION_MS / 1000)) }
                        delay(200L) // Slower updates to reduce recompositions
                    }
                }
                val dlParams = engine.measureDownload(url, useIpv6 = useIpv6, durationSeconds = (TEST_DURATION_MS / 1000).toInt(), streams = PARALLEL_STREAMS) { rawMbps, calcMbps, active ->
                    activeDlStreams = active
                    _state.update { it.copy(rawDownloadMbps = rawMbps, downloadMbps = calcMbps) }
                }
                dlProgressJob.cancel()
                _state.update { it.copy(rawDownloadMbps = dlParams.first, downloadMbps = dlParams.second, downloadProgress = 1f, statusText = getApplication<Application>().getString(R.string.download_complete, dlParams.second)) }

                // Upload
                _state.update { it.copy(phase = TestPhase.UPLOAD, uploadProgress = 0f, statusText = getApplication<Application>().getString(R.string.upload_info, PARALLEL_STREAMS, TEST_DURATION_MS / 1000)) }
                val ulStart = System.currentTimeMillis()
                var activeUlStreams = PARALLEL_STREAMS
                val ulProgressJob = launch {
                    while (true) {
                        val p = ((System.currentTimeMillis() - ulStart).toFloat() / TEST_DURATION_MS).coerceIn(0f, 1f)
                        val elapsed = (System.currentTimeMillis() - ulStart) / 1000
                        _state.update { it.copy(uploadProgress = p, statusText = getApplication<Application>().getString(R.string.upload_progress, activeUlStreams, elapsed, TEST_DURATION_MS / 1000)) }
                        delay(200L)
                    }
                }
                val ulParams = engine.measureUpload(url, useIpv6 = useIpv6, durationSeconds = (TEST_DURATION_MS / 1000).toInt(), streams = PARALLEL_STREAMS) { rawMbps, calcMbps, active ->
                    activeUlStreams = active
                    _state.update { it.copy(rawUploadMbps = rawMbps, uploadMbps = calcMbps) }
                }
                ulProgressJob.cancel()
                _state.update { it.copy(rawUploadMbps = ulParams.first, uploadMbps = ulParams.second, uploadProgress = 1f, phase = TestPhase.DONE, statusText = getApplication<Application>().getString(R.string.test_complete)) }

            } catch (e: kotlinx.coroutines.CancellationException) {
                // Task was cancelled by the user via stopTest()
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: getApplication<Application>().getString(R.string.test_failed), phase = TestPhase.IDLE, statusText = getApplication<Application>().getString(R.string.error_msg, e.message)) }
            }
        }
    }

    fun stopTest() {
        testJob?.cancel()
        _state.update { it.copy(phase = TestPhase.IDLE, statusText = getApplication<Application>().getString(R.string.test_stopped)) }
    }
}
