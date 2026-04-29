package org.seuffert.net.librespeedy.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NetworkPing
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.seuffert.net.librespeedy.R
import org.seuffert.net.librespeedy.SpeedTestViewModel
import org.seuffert.net.librespeedy.TestPhase
import org.seuffert.net.librespeedy.ui.components.MetricCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeedTestScreen(
    viewModel: SpeedTestViewModel = viewModel(),
    onOpenAbout: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    val isRunning = state.phase != TestPhase.IDLE && state.phase != TestPhase.DONE

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    IconButton(onClick = onOpenAbout) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = stringResource(R.string.about_title),
                        )
                    }
                },
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 24.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            OutlinedTextField(
                value = state.serverUrl,
                onValueChange = viewModel::onServerUrlChange,
                label = { Text(stringResource(R.string.server_url)) },
                placeholder = { Text(stringResource(R.string.server_url_placeholder)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = { focusManager.clearFocus() }
                ),
                enabled = !isRunning,
            )

            Spacer(Modifier.height(16.dp))

            if (isRunning) {
                OutlinedButton(
                    onClick = viewModel::stopTest,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.stop))
                }
            } else {
                if (state.checkingReachability) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.padding(16.dp))
                    }
                } else {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                focusManager.clearFocus()
                                viewModel.startTest(useIpv6 = false)
                            },
                            modifier = Modifier.weight(1f),
                            enabled = state.isIpv4Reachable
                        ) {
                            Icon(Icons.Default.Speed, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.start_ipv4))
                        }

                        Button(
                            onClick = {
                                focusManager.clearFocus()
                                viewModel.startTest(useIpv6 = true)
                            },
                            modifier = Modifier.weight(1f),
                            enabled = state.isIpv6Reachable
                        ) {
                            Icon(Icons.Default.Speed, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.start_ipv6))
                        }
                    }
                }
            }

            if (isRunning) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(4.dp))
                Text(
                    text = when (state.phase) {
                        TestPhase.PING -> stringResource(R.string.measuring_ping)
                        TestPhase.DOWNLOAD -> stringResource(R.string.testing_download)
                        TestPhase.UPLOAD -> stringResource(R.string.testing_upload)
                        else -> ""
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            state.error?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }

            Spacer(Modifier.height(24.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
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
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MetricCard(
                    icon = Icons.Default.CloudDownload,
                    label = stringResource(R.string.download),
                    value = "%.2f Mbps".format(state.downloadMbps),
                    modifier = Modifier.weight(1f),
                    highlight = state.phase == TestPhase.DOWNLOAD,
                    progress = if (state.phase == TestPhase.DOWNLOAD) state.downloadProgress
                    else if (state.downloadProgress >= 1f) 1f else 0f,
                )
                MetricCard(
                    icon = Icons.Default.CloudUpload,
                    label = stringResource(R.string.upload),
                    value = "%.2f Mbps".format(state.uploadMbps),
                    modifier = Modifier.weight(1f),
                    highlight = state.phase == TestPhase.UPLOAD,
                    progress = if (state.phase == TestPhase.UPLOAD) state.uploadProgress
                    else if (state.uploadProgress >= 1f) 1f else 0f,
                )
            }

            state.ipInfo?.let { info ->
                Spacer(Modifier.height(24.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(stringResource(R.string.ip_information), style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        Text(info.ip, style = MaterialTheme.typography.bodyMedium)
                        if (info.isp.isNotBlank() && info.isp != info.ip) {
                            Text(info.isp, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            Spacer(Modifier.height(24.dp))

            if (state.statusText.isNotBlank()) {
                Spacer(Modifier.weight(1f))
                Text(
                    text = state.statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                )
            }
        }
    }
}

