package org.seuffert.librespeedy.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.withSave
import java.util.Locale
import org.seuffert.librespeedy.BandwidthSample
import org.seuffert.librespeedy.R
import org.seuffert.librespeedy.TestPhase

@Composable
fun SpeedBandwidthChart(
    downloadSamples: List<BandwidthSample>,
    uploadSamples: List<BandwidthSample>,
    phase: TestPhase,
    modifier: Modifier = Modifier,
) {
    val leftPadding = 24.dp
    val rightPadding = 24.dp
    val topPadding = 14.dp
    val bottomPadding = 8.dp

    val downloadColor = MaterialTheme.colorScheme.primary
    val uploadColor = MaterialTheme.colorScheme.tertiary
    val axisColor = MaterialTheme.colorScheme.outline
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val labelSizePx = with(LocalDensity.current) { 11.sp.toPx() }

    val downloadMax = scaleCeilingMbps(downloadSamples.maxOfOrNull { it.mbps } ?: 0.0)
    val uploadMax = scaleCeilingMbps(uploadSamples.maxOfOrNull { it.mbps } ?: 0.0)
    val isPreTestEmpty =
        phase == TestPhase.IDLE && downloadSamples.isEmpty() && uploadSamples.isEmpty()

    var syncUploadToDownload by rememberSaveable { mutableStateOf(false) }
    val syncedMax = if (syncUploadToDownload) maxOf(downloadMax, uploadMax) else null
    val effectiveDlMax = syncedMax ?: downloadMax
    val effectiveUlMax = syncedMax ?: uploadMax

    val uploadBaseLabel = stringResource(R.string.upload)
    val uploadAxisLabel = if (syncUploadToDownload) "$uploadBaseLabel ↔" else uploadBaseLabel

    Card(
        modifier =
            modifier.fillMaxWidth().clickable { syncUploadToDownload = !syncUploadToDownload },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Box(modifier = Modifier.fillMaxWidth().height(104.dp)) {
                Canvas(modifier = Modifier.fillMaxWidth().height(104.dp)) {
                    val leftPaddingPx = leftPadding.toPx()
                    val rightPaddingPx = rightPadding.toPx()
                    val topPaddingPx = topPadding.toPx() // reserved for max value labels
                    val bottomPaddingPx = bottomPadding.toPx()

                    val plotWidth = size.width - leftPaddingPx - rightPaddingPx
                    val plotHeight = size.height - topPaddingPx - bottomPaddingPx
                    val leftX = leftPaddingPx
                    val rightX = size.width - rightPaddingPx
                    val topY = topPaddingPx
                    val bottomY = size.height - bottomPaddingPx
                    val middleY = topY + plotHeight / 2f

                    // Y axes and baseline
                    drawLine(
                        axisColor,
                        start = androidx.compose.ui.geometry.Offset(leftX, topY),
                        end = androidx.compose.ui.geometry.Offset(leftX, bottomY),
                        strokeWidth = 1.dp.toPx(),
                    )
                    drawLine(
                        axisColor,
                        start = androidx.compose.ui.geometry.Offset(rightX, topY),
                        end = androidx.compose.ui.geometry.Offset(rightX, bottomY),
                        strokeWidth = 1.dp.toPx(),
                    )
                    drawLine(
                        axisColor,
                        start = androidx.compose.ui.geometry.Offset(leftX, bottomY),
                        end = androidx.compose.ui.geometry.Offset(rightX, bottomY),
                        strokeWidth = 1.dp.toPx(),
                    )
                    // Mid-height grid line
                    drawLine(
                        axisColor.copy(alpha = 0.45f),
                        start = androidx.compose.ui.geometry.Offset(leftX, middleY),
                        end = androidx.compose.ui.geometry.Offset(rightX, middleY),
                        strokeWidth = 1.dp.toPx(),
                    )

                    // X-axis tick marks at 0%, 25%, 50%, 75%, 100%
                    val tickHeight = 4.dp.toPx()
                    listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { frac ->
                        val tickX = leftX + frac * plotWidth
                        drawLine(
                            axisColor,
                            start = androidx.compose.ui.geometry.Offset(tickX, bottomY),
                            end = androidx.compose.ui.geometry.Offset(tickX, bottomY + tickHeight),
                            strokeWidth = 1.dp.toPx(),
                        )
                    }

                    // "Mbps" label rotated 90° CCW, centered vertically in the left margin
                    val paint =
                        android.graphics.Paint().apply {
                            color = labelColor.toArgb()
                            textSize = labelSizePx
                            textAlign = android.graphics.Paint.Align.CENTER
                            isAntiAlias = true
                        }
                    val labelCenterX = leftPaddingPx / 2f
                    val labelCenterY = (topY + bottomY) / 2f
                    drawContext.canvas.nativeCanvas.apply {
                        withSave {
                            translate(labelCenterX, labelCenterY)
                            rotate(-90f)
                            drawText("Mbps", 0f, labelSizePx / 3f, paint)
                        }
                    }

                    // "Upload" label rotated 90° CCW, centered vertically in the right margin
                    val rightLabelCenterX = size.width - rightPaddingPx / 2f
                    val rightLabelCenterY = (topY + bottomY) / 2f
                    drawContext.canvas.nativeCanvas.apply {
                        withSave {
                            translate(rightLabelCenterX, rightLabelCenterY)
                            rotate(-90f)
                            drawText(uploadAxisLabel, 0f, labelSizePx / 3f, paint)
                        }
                    }

                    val strokeWidth = 2.dp.toPx()
                    val dotEffect =
                        PathEffect.dashPathEffect(floatArrayOf(1.dp.toPx(), 4.dp.toPx()), 0f)

                    fun drawSeries(
                        samples: List<BandwidthSample>,
                        maxMbps: Double,
                        color: androidx.compose.ui.graphics.Color,
                        pathEffect: PathEffect? = null,
                    ) {
                        if (samples.size < 2) return
                        val path = Path()
                        samples.forEachIndexed { index, sample ->
                            val x = leftX + sample.progress.coerceIn(0f, 1f) * plotWidth
                            val normalized = (sample.mbps / maxMbps).toFloat().coerceIn(0f, 1f)
                            val y = bottomY - normalized * plotHeight
                            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        drawPath(
                            path = path,
                            color = color,
                            style = Stroke(width = strokeWidth, pathEffect = pathEffect),
                        )
                    }

                    drawSeries(downloadSamples, effectiveDlMax, downloadColor)
                    drawSeries(uploadSamples, effectiveUlMax, uploadColor, pathEffect = dotEffect)
                }

                Text(
                    text = String.format(Locale.ROOT, "%.0f", effectiveDlMax),
                    style = MaterialTheme.typography.labelSmall,
                    color = downloadColor,
                    modifier = Modifier.align(Alignment.TopStart),
                )
                Text(
                    text = String.format(Locale.ROOT, "%.0f", effectiveUlMax),
                    style = MaterialTheme.typography.labelSmall,
                    color = uploadColor,
                    modifier = Modifier.align(Alignment.TopEnd),
                )

                if (isPreTestEmpty) {
                    Column(
                        modifier =
                            Modifier.fillMaxSize()
                                .padding(top = topPadding, bottom = bottomPadding)
                                .padding(horizontal = 20.dp)
                    ) {
                        Box(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.bandwidth_chart_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Box(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(18.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                EmptyStateLegendItem(
                                    label = stringResource(R.string.download),
                                    color = downloadColor,
                                    dotted = false,
                                )
                                EmptyStateLegendItem(
                                    label = stringResource(R.string.upload),
                                    color = uploadColor,
                                    dotted = true,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyStateLegendItem(
    label: String,
    color: androidx.compose.ui.graphics.Color,
    dotted: Boolean,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Canvas(modifier = Modifier.width(36.dp).height(8.dp)) {
            drawLine(
                color = color,
                start = androidx.compose.ui.geometry.Offset(0f, size.height / 2f),
                end = androidx.compose.ui.geometry.Offset(size.width, size.height / 2f),
                strokeWidth = 2.dp.toPx(),
                pathEffect =
                    if (dotted)
                        PathEffect.dashPathEffect(floatArrayOf(1.dp.toPx(), 4.dp.toPx()), 0f)
                    else null,
            )
        }
    }
}

private fun scaleCeilingMbps(value: Double): Double {
    val raw = maxOf(10.0, value)
    val step =
        when {
            raw > 500.0 -> 50.0
            raw > 200.0 -> 25.0
            raw > 100.0 -> 20.0
            else -> 10.0
        }
    return kotlin.math.ceil(raw / step) * step
}
