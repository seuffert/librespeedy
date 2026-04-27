package org.seuffert.net.librespeedy

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.NetworkPing
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dagger.hilt.android.AndroidEntryPoint
import org.seuffert.net.librespeedy.ui.theme.LibreSpeedyTheme

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LibreSpeedyTheme {
                SpeedTestScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeedTestScreen(viewModel: SpeedTestViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    val isRunning = state.phase != TestPhase.IDLE && state.phase != TestPhase.DONE

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.app_name)) }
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

            // Status text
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

@Composable
fun MetricCard(
    icon: ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    highlight: Boolean = false,
    progress: Float = 0f,
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(durationMillis = 300),
        label = "borderProgress",
    )
    val progressColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.outlineVariant

    Box(modifier = modifier) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (highlight)
                    MaterialTheme.colorScheme.primaryContainer
                else
                    MaterialTheme.colorScheme.surfaceVariant,
            ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    icon, contentDescription = label,
                    tint = if (highlight) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (highlight) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    value,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    color = if (highlight) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        // Draw rounded-rect border progress on top
        if (animatedProgress > 0f) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val cornerPx = 12.dp.toPx()
                val strokeWidth = 3.dp.toPx()
                val inset = strokeWidth / 2f

                val path = createRoundedRectPath(
                    size = Size(size.width - strokeWidth, size.height - strokeWidth),
                    cornerRadius = cornerPx,
                    offset = Offset(inset, inset),
                )

                val totalLength = android.graphics.PathMeasure(
                    path.asAndroidPath(), false
                ).length

                // Track (faint)
                drawPath(
                    path = path,
                    color = trackColor,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                )


                // Filled portion
                drawPath(
                    path = path,
                    color = progressColor,
                    style = Stroke(
                        width = strokeWidth,
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(
                            floatArrayOf(totalLength * animatedProgress, totalLength),
                            0f,
                        ),
                    ),
                )
            }
        }
    }
}

private fun createRoundedRectPath(
    size: Size,
    cornerRadius: Float,
    offset: Offset,
): Path {
    val r = cornerRadius.coerceAtMost(minOf(size.width, size.height) / 2f)
    return Path().apply {
        moveTo(offset.x + r, offset.y)
        lineTo(offset.x + size.width - r, offset.y)
        arcTo(
            androidx.compose.ui.geometry.Rect(
                offset.x + size.width - 2 * r, offset.y,
                offset.x + size.width, offset.y + 2 * r,
            ), -90f, 90f, false
        )
        lineTo(offset.x + size.width, offset.y + size.height - r)
        arcTo(
            androidx.compose.ui.geometry.Rect(
                offset.x + size.width - 2 * r, offset.y + size.height - 2 * r,
                offset.x + size.width, offset.y + size.height,
            ), 0f, 90f, false
        )
        lineTo(offset.x + r, offset.y + size.height)
        arcTo(
            androidx.compose.ui.geometry.Rect(
                offset.x, offset.y + size.height - 2 * r,
                offset.x + 2 * r, offset.y + size.height,
            ), 90f, 90f, false
        )
        lineTo(offset.x, offset.y + r)
        arcTo(
            androidx.compose.ui.geometry.Rect(
                offset.x, offset.y,
                offset.x + 2 * r, offset.y + 2 * r,
            ), 180f, 90f, false
        )
        close()
    }
}
