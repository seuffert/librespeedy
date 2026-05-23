package org.seuffert.librespeedy.ui.screen

import android.content.ClipData
import android.content.ClipboardManager
import android.content.res.Configuration
import android.os.Build
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NetworkPing
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import org.seuffert.librespeedy.BandwidthSample
import org.seuffert.librespeedy.R
import org.seuffert.librespeedy.ResolvedServerBackend
import org.seuffert.librespeedy.SpeedTestUiState
import org.seuffert.librespeedy.SpeedTestViewModel
import org.seuffert.librespeedy.TestPhase
import org.seuffert.librespeedy.ui.components.HelpDialog
import org.seuffert.librespeedy.ui.components.MetricCard
import org.seuffert.librespeedy.ui.components.PublicServerDisclaimerDialog
import org.seuffert.librespeedy.ui.components.ServerSelectionSheet
import org.seuffert.librespeedy.ui.components.SpeedBandwidthChart
import org.seuffert.librespeedy.ui.components.countryFlagEmoji
import org.seuffert.librespeedy.ui.theme.LibreSpeedyTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeedTestScreen(viewModel: SpeedTestViewModel = viewModel(), onOpenAbout: () -> Unit = {}) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    SpeedTestScreenContent(
        state = state,
        onServerUrlChange = viewModel::onServerUrlChange,
        onServerHistorySelected = viewModel::onServerHistorySelected,
        onStartTest = viewModel::startTest,
        onStopTest = viewModel::stopTest,
        onLoadPublicList = viewModel::loadPublicServerList,
        onServerListSheetOpen = viewModel::onServerListSheetOpen,
        onServerListSheetDismiss = viewModel::onServerListSheetDismiss,
        onSelectPublicServer = viewModel::onPublicServerSelected,
        onDisclaimerAccepted = viewModel::onPublicServerDisclaimerAccepted,
        onDisclaimerDismissed = viewModel::onPublicServerDisclaimerDismissed,
        onHelpIconClicked = viewModel::onHelpIconClicked,
        onHelpDismissed = viewModel::onHelpDialogDismissed,
        onOpenAbout = onOpenAbout,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpeedTestScreenContent(
    state: SpeedTestUiState,
    onServerUrlChange: (String) -> Unit,
    onServerHistorySelected: (String) -> Unit,
    onStartTest: (Boolean) -> Unit,
    onStopTest: () -> Unit,
    onLoadPublicList: () -> Unit,
    onServerListSheetOpen: () -> Unit,
    onServerListSheetDismiss: () -> Unit,
    onSelectPublicServer: (ResolvedServerBackend) -> Unit,
    onDisclaimerAccepted: () -> Unit,
    onDisclaimerDismissed: () -> Unit,
    onHelpIconClicked: () -> Unit,
    onHelpDismissed: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val isRunning = state.phase != TestPhase.IDLE && state.phase != TestPhase.DONE
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // Server-selection sheet — rendered outside the Scaffold so it overlays correctly.
    ServerSelectionSheet(
        servers = state.publicServerList,
        selectedServer = state.selectedPublicServer,
        isVisible = state.isServerListSheetOpen,
        onServerSelected = { server ->
            focusManager.clearFocus()
            onSelectPublicServer(server)
        },
        onDismiss = onServerListSheetDismiss,
    )

    // One-time disclaimer dialog — shown before the first public server list load.
    if (state.isPublicServerDisclaimerOpen) {
        PublicServerDisclaimerDialog(
            onAccept = onDisclaimerAccepted,
            onDismiss = onDisclaimerDismissed,
        )
    }

    // Getting-started help dialog — shown automatically on first launch and on demand.
    if (state.isHelpDialogOpen) {
        HelpDialog(onDismiss = onHelpDismissed)
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    // size(40.dp) collapses the touch target to match the visual state layer,
                    // bringing ? and ℹ into a visually tight pair at the top-right corner.
                    IconButton(onClick = onHelpIconClicked, modifier = Modifier.size(40.dp)) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                            contentDescription = stringResource(R.string.help_dialog_title),
                        )
                    }
                    IconButton(onClick = onOpenAbout) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = stringResource(R.string.about_title),
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            // Scrollable content takes all available space.
            // No end padding here — the URL row's globe button must sit flush right to
            // visually align with the ℹ action icon in the top app bar.
            // All other rows restore the 24 dp end margin via their own padding modifier.
            Column(
                modifier =
                    Modifier.weight(1f)
                        .padding(start = 24.dp, end = 4.dp)
                        .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    // Option A: the text field transforms in-place when a public server is
                    // selected, showing the server name instead of the raw URL.  This avoids
                    // the layout-shift that `supportingText` introduces.  Tapping × clears
                    // the selection and returns the field to normal URL-entry mode.
                    val selectedServer = state.selectedPublicServer
                    if (selectedServer != null) {
                        // ---- Selected-server mode ----
                        // Display the server name; the field is read-only.
                        // Leading icon: country flag (🌐 until MaxMind GeoLite2 is wired up).
                        // Trailing icon: × to deselect.
                        OutlinedTextField(
                            value = selectedServer.name,
                            onValueChange = {},
                            label = { Text(stringResource(R.string.server_selected_label)) },
                            leadingIcon = {
                                Text(
                                    text = countryFlagEmoji(selectedServer.countryCode),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = {
                                        focusManager.clearFocus()
                                        // Clearing the URL also clears selectedPublicServer
                                        // via onServerUrlChange() in the ViewModel.
                                        onServerUrlChange("")
                                    },
                                    enabled = !isRunning,
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription =
                                            stringResource(R.string.server_list_clear_selection_cd),
                                    )
                                }
                            },
                            readOnly = true,
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        // ---- URL-entry mode ----
                        // Wrap in a Box so the history DropdownMenu anchors directly below
                        // the text field without affecting the surrounding Row weights.
                        var showHistory by remember { mutableStateOf(false) }

                        // Use an InteractionSource to detect every press on the field —
                        // including re-taps when it is already focused.  onFocusChanged alone
                        // misses those because it only fires on focus *transitions*.
                        val historyInteractionSource = remember { MutableInteractionSource() }
                        LaunchedEffect(historyInteractionSource) {
                            historyInteractionSource.interactions.collect { interaction ->
                                if (interaction is PressInteraction.Release) {
                                    // Let DropdownMenu.expanded guard visibility when history
                                    // is empty; always setting true here keeps the logic simple.
                                    showHistory = true
                                }
                            }
                        }

                        Box(modifier = Modifier.weight(1f)) {
                            OutlinedTextField(
                                value = state.serverUrl,
                                onValueChange = { newUrl ->
                                    // Hide history dropdown as soon as the user starts typing —
                                    // they are entering a new URL, not picking from the list.
                                    showHistory = false
                                    onServerUrlChange(newUrl)
                                },
                                label = { Text(stringResource(R.string.server_url)) },
                                placeholder = {
                                    Text(stringResource(R.string.server_url_placeholder))
                                },
                                singleLine = true,
                                interactionSource = historyInteractionSource,
                                modifier =
                                    Modifier.fillMaxWidth()
                                        // Hide the dropdown when focus truly leaves the field
                                        // (keyboard dismissed, another element tapped, navigation).
                                        .onFocusChanged { if (!it.isFocused) showHistory = false },
                                keyboardOptions =
                                    KeyboardOptions(
                                        keyboardType = KeyboardType.Uri,
                                        imeAction = ImeAction.Done,
                                    ),
                                keyboardActions =
                                    KeyboardActions(onDone = { focusManager.clearFocus() }),
                                enabled = !isRunning,
                            )

                            // History dropdown — shown when the field is focused/pressed and
                            // history is non-empty. Each entry was previously verified reachable.
                            DropdownMenu(
                                expanded = showHistory && state.serverUrlHistory.isNotEmpty(),
                                onDismissRequest = { showHistory = false },
                            ) {
                                // Non-interactive section header
                                Text(
                                    text = stringResource(R.string.server_url_history_recent),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                )
                                state.serverUrlHistory.forEach { historyUrl ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = historyUrl,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Default.History,
                                                // Decorative — the URL text is the meaningful label
                                                contentDescription = null,
                                            )
                                        },
                                        onClick = {
                                            showHistory = false
                                            focusManager.clearFocus()
                                            onServerHistorySelected(historyUrl)
                                        },
                                    )
                                }
                            }
                        }
                    }

                    // Globe button:
                    //  • If a list is already loaded → open the selection sheet.
                    //  • If no list yet and not loading → fetch the list.
                    //  • While loading → disabled spinner (current behaviour).
                    IconButton(
                        onClick = {
                            if (state.publicServerList.isNotEmpty()) {
                                onServerListSheetOpen()
                            } else {
                                onLoadPublicList()
                            }
                        },
                        enabled = !isRunning && !state.isLoadingPublicList,
                    ) {
                        if (state.isLoadingPublicList) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Public,
                                contentDescription =
                                    stringResource(R.string.public_server_list_load_cd),
                                tint =
                                    if (state.publicServerList.isNotEmpty())
                                        MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                // Control area: always maintains consistent layout to prevent shift
                if (isRunning) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(end = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val stopButton =
                            @Composable {
                                OutlinedButton(
                                    onClick = onStopTest,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(stringResource(R.string.stop_test))
                                }
                            }
                        val runningIndicator =
                            @Composable {
                                Column(
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text =
                                            when (state.phase) {
                                                TestPhase.PING ->
                                                    stringResource(R.string.measuring_ping)
                                                TestPhase.DOWNLOAD ->
                                                    stringResource(R.string.testing_download)
                                                TestPhase.UPLOAD ->
                                                    stringResource(R.string.testing_upload)
                                            },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                        // Stop button on same side as the test that's running
                        if (state.selectedTestIpv6 == true) {
                            // IPv6 test running: indicator on left, stop on right
                            runningIndicator()
                            stopButton()
                        } else {
                            // IPv4 test running: stop on left, indicator on right
                            stopButton()
                            runningIndicator()
                        }
                    }
                } else {
                    if (state.checkingReachability) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(end = 20.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(modifier = Modifier.padding(16.dp))
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(end = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Button(
                                onClick = {
                                    focusManager.clearFocus()
                                    onStartTest(false)
                                },
                                modifier = Modifier.weight(1f),
                                enabled = state.isIpv4Reachable,
                            ) {
                                Icon(Icons.Default.Speed, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.start_ipv4))
                            }

                            Button(
                                onClick = {
                                    focusManager.clearFocus()
                                    onStartTest(true)
                                },
                                modifier = Modifier.weight(1f),
                                enabled = state.isIpv6Reachable,
                            ) {
                                Icon(Icons.Default.Speed, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.start_ipv6))
                            }
                        }
                    }
                }

                state.error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.fillMaxWidth().padding(end = 20.dp),
                    )
                }

                Spacer(Modifier.height(24.dp))

                Row(
                    modifier = Modifier.fillMaxWidth().padding(end = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    MetricCard(
                        icon = Icons.Default.NetworkPing,
                        label = stringResource(R.string.ping),
                        value = "%.1f ms".format(state.ping),
                        modifier = Modifier.weight(1f),
                    )
                    MetricCard(
                        icon = Icons.Default.NetworkPing,
                        label = stringResource(R.string.jitter),
                        value = "%.1f ms".format(state.jitter),
                        modifier = Modifier.weight(1f),
                    )
                }

                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth().padding(end = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    MetricCard(
                        icon = Icons.Default.CloudDownload,
                        label = stringResource(R.string.download),
                        value = "%.2f Mbps".format(state.downloadMbps),
                        modifier = Modifier.weight(1f),
                        highlight = state.phase == TestPhase.DOWNLOAD,
                        progress =
                            if (state.phase == TestPhase.DOWNLOAD) state.downloadProgress
                            else if (state.downloadProgress >= 1f) 1f else 0f,
                    )
                    MetricCard(
                        icon = Icons.Default.CloudUpload,
                        label = stringResource(R.string.upload),
                        value = "%.2f Mbps".format(state.uploadMbps),
                        modifier = Modifier.weight(1f),
                        highlight = state.phase == TestPhase.UPLOAD,
                        progress =
                            if (state.phase == TestPhase.UPLOAD) state.uploadProgress
                            else if (state.uploadProgress >= 1f) 1f else 0f,
                    )
                }

                Spacer(Modifier.height(24.dp))

                SpeedBandwidthChart(
                    downloadSamples = state.downloadSamples,
                    uploadSamples = state.uploadSamples,
                    phase = state.phase,
                    modifier = Modifier.padding(end = 20.dp),
                )

                val hasPreflightIp =
                    !state.preflightIpv4.isNullOrBlank() || !state.preflightIpv6.isNullOrBlank()
                if (hasPreflightIp || state.ipInfo != null) {
                    // Build raw-IP copy text: preflight IPs if available, else the ipInfo address.
                    val ipCopyText =
                        buildList {
                                state.preflightIpv4?.takeIf { it.isNotBlank() }?.let { add(it) }
                                state.preflightIpv6?.takeIf { it.isNotBlank() }?.let { add(it) }
                                if (isEmpty()) {
                                    state.ipInfo?.ip?.takeIf { it.isNotBlank() }?.let { add(it) }
                                }
                            }
                            .joinToString("\n")

                    val ipCopiedMessage = stringResource(R.string.ip_copied)

                    Spacer(Modifier.height(24.dp))
                    Card(
                        onClick = {
                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                            clipboard.setPrimaryClip(ClipData.newPlainText("ip", ipCopyText))
                            // Android 13+ (API 33) shows a system clipboard confirmation toast
                            // automatically; only show our Snackbar on older API levels.
                            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                                scope.launch { snackbarHostState.showSnackbar(ipCopiedMessage) }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(end = 20.dp),
                        colors =
                            CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant
                            ),
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(R.string.ip_information),
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f),
                                )
                                // Small country flag — shown when the client IP resolves to a
                                // known country via the bundled DB-IP database.
                                state.ipCountryCode?.let { code ->
                                    Text(
                                        text = countryFlagEmoji(code),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Spacer(Modifier.width(6.dp))
                                }
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = stringResource(R.string.ip_copy_cd),
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.height(4.dp))

                            state.preflightIpv4?.let {
                                Text(
                                    stringResource(R.string.ip_information_ipv4, it),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight =
                                        if (state.selectedTestIpv6 == false) FontWeight.Bold
                                        else FontWeight.Normal,
                                )
                            }
                            state.preflightIpv6?.let {
                                Text(
                                    stringResource(R.string.ip_information_ipv6, it),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight =
                                        if (state.selectedTestIpv6 == true) FontWeight.Bold
                                        else FontWeight.Normal,
                                )
                            }

                            // Avoid duplicate selected-IP row during tests when preflight IPs are
                            // already shown.
                            if (!hasPreflightIp) {
                                state.ipInfo?.let { info ->
                                    Text(info.ip, style = MaterialTheme.typography.bodyMedium)
                                    if (info.isp.isNotBlank() && info.isp != info.ip) {
                                        Text(
                                            info.isp,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(24.dp))
            } // end scrollable column

            // Pinned status footer - always visible, never scrolled away
            if (state.statusText.isNotBlank()) {
                Text(
                    text = state.statusText,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                )
            }
        } // end outer column
    }
}

@Preview(showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun SpeedTestScreenPreview() {
    LibreSpeedyTheme {
        SpeedTestScreenContent(
            state =
                SpeedTestUiState(
                    serverUrl = "https://speed.example.com",
                    phase = TestPhase.DONE,
                    ping = 14.7,
                    jitter = 1.9,
                    downloadMbps = 312.45,
                    uploadMbps = 94.22,
                    isIpv4Reachable = true,
                    isIpv6Reachable = true,
                    statusText = "IPv4 ✓ • IPv6 ✓",
                    preflightIpv4 = "198.51.100.7",
                    preflightIpv6 = "2001:db8::7",
                    serverUrlHistory =
                        listOf("https://speed.example.com", "https://speedtest.another.net"),
                    downloadSamples =
                        listOf(
                            BandwidthSample(0.0f, 40.0),
                            BandwidthSample(0.25f, 120.0),
                            BandwidthSample(0.5f, 260.0),
                            BandwidthSample(0.75f, 310.0),
                            BandwidthSample(1.0f, 300.0),
                        ),
                    uploadSamples =
                        listOf(
                            BandwidthSample(0.0f, 12.0),
                            BandwidthSample(0.25f, 38.0),
                            BandwidthSample(0.5f, 71.0),
                            BandwidthSample(0.75f, 88.0),
                            BandwidthSample(1.0f, 94.0),
                        ),
                ),
            onServerUrlChange = {},
            onServerHistorySelected = {},
            onStartTest = {},
            onStopTest = {},
            onLoadPublicList = {},
            onServerListSheetOpen = {},
            onServerListSheetDismiss = {},
            onSelectPublicServer = {},
            onDisclaimerAccepted = {},
            onDisclaimerDismissed = {},
            onHelpIconClicked = {},
            onHelpDismissed = {},
            onOpenAbout = {},
        )
    }
}

@Preview(
    name = "Running Dark",
    showBackground = true,
    widthDp = 411,
    heightDp = 891,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun SpeedTestScreenDarkRunningPreview() {
    LibreSpeedyTheme(darkTheme = true) {
        SpeedTestScreenContent(
            state =
                SpeedTestUiState(
                    serverUrl = "https://speed.example.com",
                    phase = TestPhase.DOWNLOAD,
                    ping = 15.6,
                    jitter = 2.4,
                    downloadMbps = 186.8,
                    uploadMbps = 42.1,
                    downloadProgress = 0.46f,
                    uploadProgress = 0f,
                    selectedTestIpv6 = true,
                    isIpv4Reachable = true,
                    isIpv6Reachable = true,
                    statusText = "Download: 4 streams · 7s / 15s",
                    preflightIpv4 = "198.51.100.7",
                    preflightIpv6 = "2001:db8::7",
                    downloadSamples =
                        listOf(
                            BandwidthSample(0.0f, 32.0),
                            BandwidthSample(0.12f, 88.0),
                            BandwidthSample(0.24f, 124.0),
                            BandwidthSample(0.36f, 173.0),
                            BandwidthSample(0.46f, 187.0),
                        ),
                    uploadSamples =
                        listOf(
                            BandwidthSample(0.0f, 0.0),
                            BandwidthSample(0.2f, 18.0),
                            BandwidthSample(0.4f, 33.0),
                        ),
                ),
            onServerUrlChange = {},
            onServerHistorySelected = {},
            onStartTest = {},
            onStopTest = {},
            onLoadPublicList = {},
            onServerListSheetOpen = {},
            onServerListSheetDismiss = {},
            onSelectPublicServer = {},
            onDisclaimerAccepted = {},
            onDisclaimerDismissed = {},
            onHelpIconClicked = {},
            onHelpDismissed = {},
            onOpenAbout = {},
        )
    }
}
