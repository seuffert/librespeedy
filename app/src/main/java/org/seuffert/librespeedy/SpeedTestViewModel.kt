package org.seuffert.librespeedy

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.util.Log
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "LSP-ViewModel"

enum class TestPhase {
    IDLE,
    PING,
    DOWNLOAD,
    UPLOAD,
    DONE,
}

data class BandwidthSample(val progress: Float, val mbps: Double)

data class SpeedTestUiState(
    val serverUrl: String = "",
    /**
     * The last 5 manually entered server URLs that were verified reachable (at least one of
     * IPv4/IPv6 check succeeded), ordered most-recently-used first. Public server selections are
     * never stored here.
     */
    val serverUrlHistory: List<String> = emptyList(),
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
    val preflightIpv4: String? = null,
    val preflightIpv6: String? = null,
    /**
     * ISO 3166-1 alpha-2 country code derived from the client's IP address visible to the test
     * server. IPv4 is preferred over IPv6 when both are available. `null` until a reachability
     * check or IP-info fetch completes, and for IPs not found in the bundled DB-IP database
     * (private ranges, etc.). Used by the IP information card to display a small country flag.
     */
    val ipCountryCode: String? = null,
    val selectedTestIpv6: Boolean? = null,
    val error: String? = null,
    val statusText: String = "",
    val isIpv4Reachable: Boolean = false,
    val isIpv6Reachable: Boolean = false,
    val checkingReachability: Boolean = false,
    val downloadSamples: List<BandwidthSample> = emptyList(),
    val uploadSamples: List<BandwidthSample> = emptyList(),
    /** True while the public LibreSpeed server list is being fetched. */
    val isLoadingPublicList: Boolean = false,
    /**
     * The loaded and latency-sorted public server list (sorted ascending by
     * [ResolvedServerBackend.pingMs] after [SpeedTestViewModel.loadPublicServerList] completes).
     * Empty until the first successful load.
     */
    val publicServerList: List<ResolvedServerBackend> = emptyList(),
    /**
     * The server the user most recently chose from the public list, or `null` when the server URL
     * was entered manually (or cleared).
     *
     * Used by the UI to show the server name below the URL field and to highlight the active row in
     * the server-selection sheet.
     */
    val selectedPublicServer: ResolvedServerBackend? = null,
    /**
     * When `true` the server-selection bottom sheet is shown. Driven by the globe button (once a
     * list is loaded) and cleared on dismiss or server selection.
     */
    val isServerListSheetOpen: Boolean = false,
    /**
     * When `true` the one-time public server disclaimer dialog is shown. Set before the first
     * attempt to load the public server list; cleared when the user accepts or cancels. Once
     * accepted the preference is persisted and this dialog is never shown again.
     */
    val isPublicServerDisclaimerOpen: Boolean = false,
    /**
     * When `true` the getting-started help dialog is shown. Auto-shown on first launch (when
     * PREFS_KEY_HELP_SHOWN is `false`). Persisted as `true` only when the user explicitly dismisses
     * the dialog, so a force-quit before tapping "Got it" will re-show it on the next launch. Can
     * always be re-opened via the ? icon in the top app bar.
     */
    val isHelpDialogOpen: Boolean = false,
)

@HiltViewModel
class SpeedTestViewModel
@Inject
constructor(
    application: Application,
    private val engine: SpeedTestEngine,
    private val publicServerListLoader: PublicServerListLoader,
    private val countryLookup: CountryLookupRepository,
) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("librespeedy", Context.MODE_PRIVATE)
    private val _state =
        MutableStateFlow(
            SpeedTestUiState(
                serverUrl = prefs.getString("server_url", "") ?: "",
                serverUrlHistory =
                    run {
                        val raw = prefs.getString(PREFS_KEY_SERVER_HISTORY, "") ?: ""
                        if (raw.isBlank()) emptyList()
                        else raw.split("\n").filter { it.isNotBlank() }
                    },
            )
        )
    val state: StateFlow<SpeedTestUiState> = _state.asStateFlow()

    private var testJob: Job? = null
    private var reachabilityJob: Job? = null
    private var serverListJob: Job? = null
    private val connectivityManager = application.getSystemService(ConnectivityManager::class.java)
    private var ignoreFirstNetworkCallback = true
    private val networkCallback =
        object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                Log.d(
                    TAG,
                    "Network callback: onAvailable(network=${network.idTag()}, active=${connectivityManager?.activeNetwork.idTag()}, phase=${_state.value.phase})",
                )
                handleSystemNetworkCallback(event = "onAvailable", network = network)
            }

            override fun onLost(network: Network) {
                Log.d(
                    TAG,
                    "Network callback: onLost(network=${network.idTag()}, active=${connectivityManager?.activeNetwork.idTag()}, phase=${_state.value.phase})",
                )
                handleSystemNetworkCallback(event = "onLost", network = network)
            }
        }

    init {
        registerNetworkCallback()
        checkServerUrl()
        // Auto-show the getting-started help dialog on first launch.
        if (!prefs.getBoolean(PREFS_KEY_HELP_SHOWN, false)) {
            Log.d(TAG, "init: help not yet shown, opening help dialog")
            _state.update { it.copy(isHelpDialogOpen = true) }
        }
    }

    companion object {
        private const val TEST_DURATION_MS = 15_000L
        private const val DOWNLOAD_STREAMS = 8
        private const val UPLOAD_STREAMS = 4
        private const val REACHABILITY_DEBOUNCE_MS = 1_000L
        private const val CHART_MAX_SAMPLES = 120
        private const val PREFS_KEY_DISCLAIMER_ACKNOWLEDGED = "public_server_disclaimer_ack"
        private const val PREFS_KEY_HELP_SHOWN = "help_shown"
        private const val PREFS_KEY_SERVER_HISTORY = "server_url_history"
        private const val MAX_SERVER_HISTORY = 5
    }

    fun onServerUrlChange(url: String) {
        Log.d(TAG, "User entered server URL: $url (clears selectedPublicServer)")
        // Manually editing the URL deselects any previously chosen public server.
        _state.update { it.copy(serverUrl = url, selectedPublicServer = null) }
        prefs.edit { putString("server_url", url) }
        checkServerUrl()
    }

    /**
     * Called when the user picks a URL from the server URL history dropdown.
     *
     * Moves the selected URL to the top of the history list immediately (before the reachability
     * check completes) — the server was already verified when it was added, so promoting it right
     * away gives the expected UX. The subsequent [checkServerUrl] triggered by [onServerUrlChange]
     * will call [saveUrlToHistory] again on success, which is a no-op since the URL is already at
     * position 0.
     *
     * Never called for public server selections — history is manual-entry only.
     */
    @Suppress("unused") // called via viewModel::onServerHistorySelected in SpeedTestScreen
    fun onServerHistorySelected(url: String) {
        Log.d(
            TAG,
            "onServerHistorySelected(): url='$url' (moved to top of history, triggering reachability check)",
        )
        saveUrlToHistory(url)
        onServerUrlChange(url)
    }

    /**
     * Adds or moves [url] to the front of the persisted server URL history. If [url] already exists
     * in the list it is removed from its current position and inserted at index 0 (LRU promotion).
     * The list is then truncated to [MAX_SERVER_HISTORY] and written back to SharedPreferences.
     *
     * Thread safety: must only be called from the Main thread (all callers go through the
     * ViewModel's [viewModelScope] or direct UI callbacks).
     */
    private fun saveUrlToHistory(url: String) {
        val normalized = url.trim()
        if (normalized.isBlank()) return
        val updated =
            (listOf(normalized) + _state.value.serverUrlHistory.filter { it != normalized }).take(
                MAX_SERVER_HISTORY
            )
        Log.d(TAG, "saveUrlToHistory(): saved ${updated.size} entries (top='$normalized')")
        prefs.edit { putString(PREFS_KEY_SERVER_HISTORY, updated.joinToString("\n")) }
        _state.update { it.copy(serverUrlHistory = updated) }
    }

    /**
     * Called when the user picks a server from the public server-selection sheet.
     *
     * Fills the URL field with [server]'s raw base URL, records [server] as the active selection
     * (displayed as the server name in the transformed text field), closes the sheet, and triggers
     * a reachability re-check against the new URL.
     *
     * **Not persisted to SharedPreferences.** The public server list is fetched fresh on every
     * load, so there is nothing to restore on next launch. Persisting the raw URL would cause the
     * field to appear as a plain manual URL entry on restart (confusing), and the full
     * [ResolvedServerBackend] cannot be reconstructed from the URL alone without re-fetching the
     * list.
     */
    fun onPublicServerSelected(server: ResolvedServerBackend) {
        Log.d(
            TAG,
            "onPublicServerSelected(): id=${server.id}, name='${server.name}', " +
                "url=${server.rawBaseUrl}, resolvedIp=${server.resolvedIp} (not persisted)",
        )
        _state.update {
            it.copy(
                serverUrl = server.rawBaseUrl,
                selectedPublicServer = server,
                isServerListSheetOpen = false,
            )
        }
        // Intentionally no prefs write here — see KDoc above.
        checkServerUrl()
    }

    /**
     * Opens the server-selection bottom sheet. Only meaningful when
     * [SpeedTestUiState.publicServerList] is non-empty; calling it with an empty list is a no-op to
     * avoid showing a blank sheet.
     */
    fun onServerListSheetOpen() {
        if (_state.value.publicServerList.isEmpty()) {
            Log.d(TAG, "onServerListSheetOpen(): list is empty, ignoring")
            return
        }
        Log.d(
            TAG,
            "onServerListSheetOpen(): opening sheet (${_state.value.publicServerList.size} servers)",
        )
        _state.update { it.copy(isServerListSheetOpen = true) }
    }

    /**
     * Closes the server-selection bottom sheet (swipe-to-dismiss or back gesture). Does not affect
     * the current server selection.
     */
    fun onServerListSheetDismiss() {
        Log.d(TAG, "onServerListSheetDismiss(): closing sheet")
        _state.update { it.copy(isServerListSheetOpen = false) }
    }

    fun onSystemNetworkChanged() {
        val wasRunning =
            _state.value.phase != TestPhase.IDLE && _state.value.phase != TestPhase.DONE
        Log.d(TAG, "onSystemNetworkChanged(): wasRunning=$wasRunning, phase=${_state.value.phase}")
        if (wasRunning) {
            Log.d(
                TAG,
                "onSystemNetworkChanged(): canceling active test job due to network transition",
            )
            testJob?.cancel()
            _state.update {
                it.copy(
                    phase = TestPhase.IDLE,
                    selectedTestIpv6 = null,
                    statusText =
                        getApplication<Application>().getString(R.string.network_changed_rechecking),
                )
            }
        }
        Log.d(TAG, "onSystemNetworkChanged(): scheduling debounced reachability re-check")
        checkServerUrl(fromNetworkChange = true)
    }

    /**
     * Fetches the official sponsored public LibreSpeed server list, stores the result sorted by
     * latency in [SpeedTestUiState.publicServerList], and automatically opens the server-selection
     * sheet when at least one reachable server was found.
     *
     * On the very first call (per install) [SpeedTestUiState.isPublicServerDisclaimerOpen] is set
     * to `true` instead of starting the load. The load proceeds once the user accepts the
     * disclaimer via [onPublicServerDisclaimerAccepted].
     *
     * Only one fetch can be in-flight at a time; a second tap while loading is a no-op (the button
     * is disabled in the UI, but the guard here makes the VM safe regardless).
     *
     * Progress is reflected in [SpeedTestUiState.statusText] during the DNS filter and
     * latency-probe stages.
     */
    @Suppress("unused") // called via viewModel::loadPublicServerList in SpeedTestScreen
    fun loadPublicServerList() {
        if (_state.value.isLoadingPublicList) return
        if (!prefs.getBoolean(PREFS_KEY_DISCLAIMER_ACKNOWLEDGED, false)) {
            Log.d(TAG, "loadPublicServerList(): disclaimer not yet acknowledged, showing dialog")
            _state.update { it.copy(isPublicServerDisclaimerOpen = true) }
            return
        }
        doLoadPublicServerList()
    }

    /**
     * Called when the user accepts the one-time public server disclaimer. Persists the
     * acknowledgement, closes the dialog, and starts the load.
     */
    fun onPublicServerDisclaimerAccepted() {
        Log.d(
            TAG,
            "onPublicServerDisclaimerAccepted(): persisting acknowledgement and loading list",
        )
        prefs.edit { putBoolean(PREFS_KEY_DISCLAIMER_ACKNOWLEDGED, true) }
        _state.update { it.copy(isPublicServerDisclaimerOpen = false) }
        doLoadPublicServerList()
    }

    /**
     * Called when the user dismisses the public server disclaimer without accepting. Closes the
     * dialog; the public server list is NOT loaded.
     */
    @Suppress(
        "unused"
    ) // called via viewModel::onPublicServerDisclaimerDismissed in SpeedTestScreen
    fun onPublicServerDisclaimerDismissed() {
        Log.d(TAG, "onPublicServerDisclaimerDismissed(): dialog cancelled, list not loaded")
        _state.update { it.copy(isPublicServerDisclaimerOpen = false) }
    }

    /**
     * Called when the user taps "Got it" in the getting-started help dialog. Persists the flag so
     * the dialog is not auto-shown again, and closes the dialog.
     */
    @Suppress("unused") // called via viewModel::onHelpDialogDismissed in SpeedTestScreen
    fun onHelpDialogDismissed() {
        Log.d(TAG, "onHelpDialogDismissed(): persisting help_shown flag and closing dialog")
        prefs.edit { putBoolean(PREFS_KEY_HELP_SHOWN, true) }
        _state.update { it.copy(isHelpDialogOpen = false) }
    }

    /**
     * Called when the user taps the ? help icon in the top app bar. Re-opens the help dialog
     * without changing the persisted flag — the dialog will still not auto-show on the next launch.
     */
    @Suppress("unused") // called via viewModel::onHelpIconClicked in SpeedTestScreen
    fun onHelpIconClicked() {
        Log.d(TAG, "onHelpIconClicked(): opening help dialog on user request")
        _state.update { it.copy(isHelpDialogOpen = true) }
    }

    private fun doLoadPublicServerList() {
        if (_state.value.isLoadingPublicList) return
        serverListJob?.cancel()
        serverListJob =
            viewModelScope.launch {
                Log.d(TAG, "doLoadPublicServerList() started")
                _state.update {
                    it.copy(
                        isLoadingPublicList = true,
                        statusText =
                            getApplication<Application>()
                                .getString(R.string.public_server_list_loading),
                    )
                }
                try {
                    val result =
                        publicServerListLoader.load(
                            onDnsProgress = { checked, total ->
                                Log.d(TAG, "doLoadPublicServerList() DNS progress: $checked/$total")
                                _state.update {
                                    it.copy(
                                        statusText =
                                            getApplication<Application>()
                                                .getString(
                                                    R.string.public_server_list_dns_checking,
                                                    checked,
                                                    total,
                                                )
                                    )
                                }
                            },
                            onPingProgress = { checked, total ->
                                Log.d(
                                    TAG,
                                    "doLoadPublicServerList() ping progress: $checked/$total",
                                )
                                _state.update {
                                    it.copy(
                                        statusText =
                                            getApplication<Application>()
                                                .getString(
                                                    R.string.public_server_list_pinging,
                                                    checked,
                                                    total,
                                                )
                                    )
                                }
                            },
                        )
                    Log.d(
                        TAG,
                        "doLoadPublicServerList() success: ${result.servers.size}/${result.totalParsed} servers passed DNS",
                    )
                    // Sort ascending by ping so the fastest server always appears first.
                    val sortedServers = result.servers.sortedBy { it.pingMs ?: Long.MAX_VALUE }
                    _state.update {
                        it.copy(
                            isLoadingPublicList = false,
                            publicServerList = sortedServers,
                            // Auto-open the sheet so the user can immediately pick a server.
                            isServerListSheetOpen = sortedServers.isNotEmpty(),
                            statusText =
                                getApplication<Application>()
                                    .getString(
                                        R.string.public_server_list_loaded,
                                        result.servers.size,
                                        result.totalParsed,
                                    ),
                        )
                    }
                    Log.d(
                        TAG,
                        "doLoadPublicServerList() stored ${sortedServers.size} servers, sheet opened=${sortedServers.isNotEmpty()}",
                    )
                } catch (e: kotlinx.coroutines.CancellationException) {
                    Log.d(TAG, "doLoadPublicServerList() cancelled")
                    _state.update { it.copy(isLoadingPublicList = false) }
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "doLoadPublicServerList() failed: ${e.message}", e)
                    _state.update {
                        it.copy(
                            isLoadingPublicList = false,
                            statusText =
                                getApplication<Application>()
                                    .getString(R.string.public_server_list_error, e.message),
                        )
                    }
                }
            }
    }

    private fun checkServerUrl(fromNetworkChange: Boolean = false) {
        val url = _state.value.serverUrl.trim()
        Log.d(TAG, "checkServerUrl(fromNetworkChange=$fromNetworkChange) called with: '$url'")
        if (url.isBlank()) {
            Log.d(TAG, "URL is blank, disabling reachability")
            _state.update {
                it.copy(
                    isIpv4Reachable = false,
                    isIpv6Reachable = false,
                    checkingReachability = false,
                    statusText = "",
                    ipInfo = null,
                    preflightIpv4 = null,
                    preflightIpv6 = null,
                    ipCountryCode = null,
                    selectedTestIpv6 = null,
                )
            }
            return
        }
        // Cancel any pending check and immediately disable the start buttons
        // without showing the spinner — the spinner only appears during the actual
        // network probes so it never flickers while the user is still typing.
        reachabilityJob?.cancel()
        Log.d(
            TAG,
            "Cancelled previous reachability job, starting debounce (${REACHABILITY_DEBOUNCE_MS}ms)",
        )
        _state.update {
            it.copy(
                isIpv4Reachable = false,
                isIpv6Reachable = false,
                checkingReachability = false,
                statusText =
                    if (fromNetworkChange)
                        getApplication<Application>().getString(R.string.network_changed_rechecking)
                    else "",
                ipInfo = null,
                preflightIpv4 = null,
                preflightIpv6 = null,
                ipCountryCode = null,
                selectedTestIpv6 = null,
            )
        }
        reachabilityJob =
            viewModelScope.launch {
                try {
                    delay(REACHABILITY_DEBOUNCE_MS) // wait until the user stops typing
                    Log.d(TAG, "Debounce elapsed, starting reachability checks...")
                    _state.update {
                        it.copy(
                            checkingReachability = true,
                            statusText =
                                getApplication<Application>()
                                    .getString(R.string.checking_reachability),
                        )
                    } // show spinner now

                    // If the currently-active URL belongs to a selected public server, reuse its
                    // pre-resolved backend to honour any custom endpoint overrides rather than
                    // re-resolving from the raw URL (which would use defaults only).
                    val preResolved =
                        _state.value.selectedPublicServer
                            ?.takeIf { it.rawBaseUrl.trimEnd('/') == url.trimEnd('/') }
                            .also {
                                if (it != null)
                                    Log.d(
                                        TAG,
                                        "checkServerUrl() using pre-resolved backend '${it.name}'",
                                    )
                            }

                    val v4Result = engine.checkReachability(url, false, preResolved)
                    Log.d(TAG, "IPv4 reachability result: $v4Result")
                    val v6Result = engine.checkReachability(url, true, preResolved)
                    Log.d(TAG, "IPv6 reachability result: $v6Result")

                    val v4Reachable =
                        v4Result is ReachabilityResult.Success ||
                            v4Result is ReachabilityResult.SuccessWithIp
                    val v6Reachable =
                        v6Result is ReachabilityResult.Success ||
                            v6Result is ReachabilityResult.SuccessWithIp
                    Log.d(TAG, "Reachability check complete: IPv4=$v4Reachable, IPv6=$v6Reachable")

                    var v4Ip = (v4Result as? ReachabilityResult.SuccessWithIp)?.ipAddress
                    var v6Ip = (v6Result as? ReachabilityResult.SuccessWithIp)?.ipAddress

                    // Fallback: some empty.php deployments don't return the client IP in
                    // reachability body.
                    // In that case, fetch protocol-specific IPs via getIP.php so the pre-test tile
                    // can be shown.
                    if (v4Reachable && v4Ip.isNullOrBlank()) {
                        v4Ip =
                            try {
                                engine.fetchIpInfo(url, useIpv6 = false, preResolved).ip.takeIf {
                                    it.isNotBlank()
                                }
                            } catch (e: Exception) {
                                Log.d(TAG, "IPv4 preflight IP fallback failed: ${e.message}")
                                null
                            }
                    }
                    if (v6Reachable && v6Ip.isNullOrBlank()) {
                        v6Ip =
                            try {
                                engine.fetchIpInfo(url, useIpv6 = true, preResolved).ip.takeIf {
                                    it.isNotBlank()
                                }
                            } catch (e: Exception) {
                                Log.d(TAG, "IPv6 preflight IP fallback failed: ${e.message}")
                                null
                            }
                    }

                    // Determine status text based on results
                    val statusText =
                        when {
                            // If both work, show the checkmarks
                            v4Reachable && v6Reachable -> {
                                Log.d(TAG, "Both protocols reachable")
                                getApplication<Application>()
                                    .getString(R.string.reachability_status, "✓", "✓")
                            }
                            // If one works, show that one succeeded
                            v4Reachable || v6Reachable -> {
                                Log.d(TAG, "One protocol reachable")
                                val v4Status = if (v4Reachable) "✓" else "✗"
                                val v6Status = if (v6Reachable) "✓" else "✗"
                                getApplication<Application>()
                                    .getString(R.string.reachability_status, v4Status, v6Status)
                            }
                            // Both failed - show the first error we encountered
                            else -> {
                                Log.d(TAG, "Both protocols failed, showing error: $v4Result")
                                formatReachabilityError(v4Result)
                            }
                        }

                    _state.update {
                        it.copy(
                            isIpv4Reachable = v4Reachable,
                            isIpv6Reachable = v6Reachable,
                            checkingReachability = false,
                            statusText = statusText,
                            preflightIpv4 = v4Ip,
                            preflightIpv6 = v6Ip,
                            // Prefer IPv4 for country lookup; fall back to IPv6 if no IPv4
                            // available.
                            ipCountryCode = countryLookup.lookupCountry(v4Ip ?: v6Ip),
                        )
                    }

                    // Persist to history if this is a manually entered URL that actually works.
                    // Public server selections are excluded: selectedPublicServer is non-null for
                    // them.
                    if ((v4Reachable || v6Reachable) && _state.value.selectedPublicServer == null) {
                        saveUrlToHistory(url)
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    Log.d(TAG, "Reachability check cancelled")
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Unexpected error during reachability check", e)
                    _state.update {
                        it.copy(
                            isIpv4Reachable = false,
                            isIpv6Reachable = false,
                            checkingReachability = false,
                            statusText = "",
                            ipInfo = null,
                            preflightIpv4 = null,
                            preflightIpv6 = null,
                            ipCountryCode = null,
                            selectedTestIpv6 = null,
                        )
                    }
                }
            }
    }

    @SuppressLint("MissingPermission")
    private fun registerNetworkCallback() {
        val cm = connectivityManager ?: return
        try {
            cm.registerDefaultNetworkCallback(networkCallback)
            Log.d(TAG, "Network callback registered: default network monitoring enabled")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to register network callback: ${e.message}")
        }
    }

    private fun handleSystemNetworkCallback(event: String, network: Network) {
        Log.d(
            TAG,
            "handleSystemNetworkCallback(event=$event, network=${network.idTag()}, active=${connectivityManager?.activeNetwork.idTag()}, ignoreFirst=$ignoreFirstNetworkCallback)",
        )
        if (ignoreFirstNetworkCallback) {
            ignoreFirstNetworkCallback = false
            Log.d(TAG, "handleSystemNetworkCallback(): ignoring first callback after registration")
            return
        }
        viewModelScope.launch {
            Log.d(TAG, "handleSystemNetworkCallback(): dispatching onSystemNetworkChanged()")
            onSystemNetworkChanged()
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
            ReachabilityResult.Success,
            is ReachabilityResult.SuccessWithIp -> "" // Should not happen in this context
        }
    }

    fun startTest(useIpv6: Boolean) {
        val url = _state.value.serverUrl.trim()
        Log.d(TAG, "startTest() called - IPv6: $useIpv6, URL: $url")
        if (url.isBlank()) {
            Log.e(TAG, "startTest() failed: URL is blank")
            _state.update {
                it.copy(error = getApplication<Application>().getString(R.string.error_enter_url))
            }
            return
        }

        testJob?.cancel()
        _state.update {
            it.copy(
                phase = TestPhase.PING,
                ping = 0.0,
                jitter = 0.0,
                rawDownloadMbps = 0.0,
                downloadMbps = 0.0,
                rawUploadMbps = 0.0,
                uploadMbps = 0.0,
                downloadProgress = 0f,
                uploadProgress = 0f,
                ipInfo = null,
                error = null,
                statusText = "",
                selectedTestIpv6 = useIpv6,
                downloadSamples = emptyList(),
                uploadSamples = emptyList(),
            )
        }

        testJob =
            viewModelScope.launch {
                // Capture the pre-resolved backend once at job start.  If the user picked a server
                // from the public list its endpoint overrides are already resolved; we pass it
                // through to all engine methods so they don't re-derive (and potentially lose)
                // those
                // overrides.  For manually-entered URLs this is null and the engine falls back to
                // default resolution.
                val preResolved =
                    _state.value.selectedPublicServer?.takeIf {
                        it.rawBaseUrl.trimEnd('/') == url.trimEnd('/')
                    }
                if (preResolved != null) {
                    Log.d(
                        TAG,
                        "startTest() using pre-resolved backend '${preResolved.name}' (id=${preResolved.id})",
                    )
                }

                try {
                    // IP info
                    Log.d(TAG, "Test started. Fetching IP info...")
                    _state.update {
                        it.copy(
                            statusText =
                                getApplication<Application>().getString(R.string.fetching_ip)
                        )
                    }
                    try {
                        val ipInfo = engine.fetchIpInfo(url, useIpv6, preResolved)
                        Log.d(TAG, "IP info fetched: ${ipInfo.ip}")
                        _state.update { s ->
                            s.copy(
                                ipInfo = ipInfo,
                                // Only fill if not already set by preflight (preflight uses IPv4
                                // preference; ipInfo may be IPv6 when running an IPv6 test).
                                ipCountryCode =
                                    s.ipCountryCode ?: countryLookup.lookupCountry(ipInfo.ip),
                            )
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "IP fetch failed: ${e.message}")
                        _state.update {
                            it.copy(
                                statusText =
                                    getApplication<Application>()
                                        .getString(R.string.ip_fetch_failed, e.localizedMessage)
                            )
                        }
                    }

                    // Ping & jitter
                    Log.d(TAG, "Starting ping measurement...")
                    _state.update {
                        it.copy(
                            statusText =
                                getApplication<Application>().getString(R.string.warming_up)
                        )
                    }
                    engine.measurePing(url, useIpv6 = useIpv6, preResolvedBackend = preResolved) {
                        ping,
                        jitter,
                        completed,
                        total ->
                        if (completed % 5 == 0)
                            Log.d(TAG, "Ping progress: $completed/$total samples")
                        _state.update {
                            it.copy(
                                ping = ping,
                                jitter = jitter,
                                statusText =
                                    getApplication<Application>()
                                        .getString(R.string.ping_sample, completed, total),
                            )
                        }
                    }
                    val finalPing = _state.value.ping
                    val finalJitter = _state.value.jitter
                    Log.d(
                        TAG,
                        "Ping complete: ping=${String.format("%.2f", finalPing)}ms, jitter=${String.format("%.2f", finalJitter)}ms",
                    )

                    // Download
                    Log.d(
                        TAG,
                        "Starting download test ($DOWNLOAD_STREAMS streams, ${TEST_DURATION_MS / 1000}s)...",
                    )
                    _state.update {
                        it.copy(
                            phase = TestPhase.DOWNLOAD,
                            downloadProgress = 0f,
                            statusText =
                                getApplication<Application>()
                                    .getString(
                                        R.string.download_info,
                                        DOWNLOAD_STREAMS,
                                        TEST_DURATION_MS / 1000,
                                    ),
                        )
                    }
                    val dlStart = System.currentTimeMillis()
                    var activeDlStreams = DOWNLOAD_STREAMS
                    val dlProgressJob = launch {
                        while (true) {
                            val p =
                                ((System.currentTimeMillis() - dlStart).toFloat() /
                                        TEST_DURATION_MS)
                                    .coerceIn(0f, 1f)
                            val elapsed = (System.currentTimeMillis() - dlStart) / 1000
                            _state.update {
                                it.copy(
                                    downloadProgress = p,
                                    statusText =
                                        getApplication<Application>()
                                            .getString(
                                                R.string.download_progress,
                                                activeDlStreams,
                                                elapsed,
                                                TEST_DURATION_MS / 1000,
                                            ),
                                )
                            }
                            delay(200L) // Slower updates to reduce recompositions
                        }
                    }
                    val dlParams =
                        engine.measureDownload(
                            url,
                            useIpv6 = useIpv6,
                            durationSeconds = (TEST_DURATION_MS / 1000).toInt(),
                            streams = DOWNLOAD_STREAMS,
                            preResolvedBackend = preResolved,
                        ) { rawMbps, calcMbps, active ->
                            activeDlStreams = active
                            val progress =
                                ((System.currentTimeMillis() - dlStart).toFloat() /
                                        TEST_DURATION_MS)
                                    .coerceIn(0f, 1f)
                            _state.update {
                                it.copy(
                                    rawDownloadMbps = rawMbps,
                                    downloadMbps = calcMbps,
                                    downloadSamples =
                                        appendChartSample(
                                            it.downloadSamples,
                                            BandwidthSample(progress, calcMbps),
                                        ),
                                )
                            }
                        }
                    dlProgressJob.cancel()
                    Log.d(
                        TAG,
                        "Download complete: raw=${String.format("%.2f", dlParams.first)} Mbps, calc=${String.format("%.2f", dlParams.second)} Mbps",
                    )
                    _state.update {
                        it.copy(
                            rawDownloadMbps = dlParams.first,
                            downloadMbps = dlParams.second,
                            downloadProgress = 1f,
                            statusText =
                                getApplication<Application>()
                                    .getString(R.string.download_complete, dlParams.second),
                        )
                    }

                    // Upload
                    Log.d(
                        TAG,
                        "Starting upload test ($UPLOAD_STREAMS streams, ${TEST_DURATION_MS / 1000}s)...",
                    )
                    _state.update {
                        it.copy(
                            phase = TestPhase.UPLOAD,
                            uploadProgress = 0f,
                            statusText =
                                getApplication<Application>()
                                    .getString(
                                        R.string.upload_info,
                                        UPLOAD_STREAMS,
                                        TEST_DURATION_MS / 1000,
                                    ),
                        )
                    }
                    var activeUlStreams = UPLOAD_STREAMS
                    val ulParams =
                        engine.measureUpload(
                            url,
                            useIpv6 = useIpv6,
                            durationSeconds = (TEST_DURATION_MS / 1000).toInt(),
                            streams = UPLOAD_STREAMS,
                            preResolvedBackend = preResolved,
                        ) {
                            rawMbps,
                            calcMbps,
                            active,
                            measuredElapsedSeconds,
                            isWarmup,
                            intervalChartMbps ->
                            activeUlStreams = active
                            val progress =
                                (measuredElapsedSeconds / (TEST_DURATION_MS / 1000.0))
                                    .toFloat()
                                    .coerceIn(0f, 1f)
                            val elapsedSeconds = measuredElapsedSeconds.toInt()
                            _state.update {
                                if (isWarmup) {
                                    it.copy(
                                        uploadProgress = 0f,
                                        statusText =
                                            getApplication<Application>()
                                                .getString(R.string.warming_up),
                                    )
                                } else {
                                    it.copy(
                                        rawUploadMbps = rawMbps,
                                        uploadMbps = calcMbps,
                                        uploadProgress = progress,
                                        statusText =
                                            getApplication<Application>()
                                                .getString(
                                                    R.string.upload_progress,
                                                    activeUlStreams,
                                                    elapsedSeconds,
                                                    TEST_DURATION_MS / 1000,
                                                ),
                                        // Use EMA interval Mbps for the chart so early send-buffer
                                        // fill bursts
                                        // do not skew the visual; the metric card keeps the stable
                                        // cumulative value.
                                        uploadSamples =
                                            appendChartSample(
                                                it.uploadSamples,
                                                BandwidthSample(progress, intervalChartMbps),
                                            ),
                                    )
                                }
                            }
                        }
                    Log.d(
                        TAG,
                        "Upload complete: raw=${String.format("%.2f", ulParams.first)} Mbps, calc=${String.format("%.2f", ulParams.second)} Mbps",
                    )
                    _state.update {
                        it.copy(
                            rawUploadMbps = ulParams.first,
                            uploadMbps = ulParams.second,
                            uploadProgress = 1f,
                            phase = TestPhase.DONE,
                            statusText =
                                getApplication<Application>().getString(R.string.test_complete),
                        )
                    }
                    Log.d(TAG, "✓ Test completed successfully")
                } catch (e: kotlinx.coroutines.CancellationException) {
                    // Task was cancelled by the user via stopTest()
                    Log.d(TAG, "Test cancelled by user")
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Test failed with error: ${e.message}", e)
                    _state.update {
                        it.copy(
                            error =
                                e.message
                                    ?: getApplication<Application>()
                                        .getString(R.string.test_failed),
                            phase = TestPhase.IDLE,
                            statusText =
                                getApplication<Application>()
                                    .getString(R.string.error_msg, e.message),
                        )
                    }
                }
            }
    }

    fun stopTest() {
        Log.d(TAG, "stopTest() called")
        testJob?.cancel()
        _state.update {
            it.copy(
                phase = TestPhase.IDLE,
                selectedTestIpv6 = null,
                statusText = getApplication<Application>().getString(R.string.test_stopped),
            )
        }
    }

    override fun onCleared() {
        connectivityManager?.let { cm ->
            try {
                cm.unregisterNetworkCallback(networkCallback)
                Log.d(TAG, "Network callback unregistered")
            } catch (_: Exception) {
                // Ignore: callback may already be unregistered.
                Log.d(TAG, "Network callback unregister skipped (already unregistered)")
            }
        }
        super.onCleared()
    }

    private fun Network?.idTag(): String = this?.toString() ?: "none"

    private fun appendChartSample(
        samples: List<BandwidthSample>,
        sample: BandwidthSample,
    ): List<BandwidthSample> {
        val updated = samples + sample
        return if (updated.size <= CHART_MAX_SAMPLES) updated
        else updated.takeLast(CHART_MAX_SAMPLES)
    }
}
