package org.seuffert.librespeedy.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.core.graphics.withSave
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.seuffert.librespeedy.BandwidthSample
import org.seuffert.librespeedy.R
import java.util.Locale

@Composable
fun SpeedBandwidthChart(
    downloadSamples: List<BandwidthSample>,
    uploadSamples: List<BandwidthSample>,
    modifier: Modifier = Modifier,
) {
    val downloadColor = MaterialTheme.colorScheme.primary
    val uploadColor = MaterialTheme.colorScheme.tertiary
    val axisColor = MaterialTheme.colorScheme.outline
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val labelSizePx = with(LocalDensity.current) { 11.sp.toPx() }

    val downloadMax = scaleCeilingMbps(downloadSamples.maxOfOrNull { it.mbps } ?: 0.0)
    val uploadMax = scaleCeilingMbps(uploadSamples.maxOfOrNull { it.mbps } ?: 0.0)

    var syncUploadToDownload by rememberSaveable { mutableStateOf(false) }
    val effectiveUploadMax = if (syncUploadToDownload) downloadMax else uploadMax

    val uploadBaseLabel = stringResource(R.string.upload)
    val uploadAxisLabel = if (syncUploadToDownload) "$uploadBaseLabel ↔" else uploadBaseLabel

    Card(
        modifier = modifier.fillMaxWidth().clickable { syncUploadToDownload = !syncUploadToDownload },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp),
            ) {
                Canvas(modifier = Modifier.fillMaxWidth().height(104.dp)) {
                    val leftPadding = 24.dp.toPx()
                    val rightPadding = 24.dp.toPx()
                    val topPadding = 14.dp.toPx() // reserved for max value labels
                    val bottomPadding = 8.dp.toPx()

                    val plotWidth = size.width - leftPadding - rightPadding
                    val plotHeight = size.height - topPadding - bottomPadding
                    val leftX = leftPadding
                    val rightX = size.width - rightPadding
                    val topY = topPadding
                    val bottomY = size.height - bottomPadding
                    val middleY = topY + plotHeight / 2f

                    // Y axes and baseline
                    drawLine(axisColor, start = androidx.compose.ui.geometry.Offset(leftX, topY), end = androidx.compose.ui.geometry.Offset(leftX, bottomY), strokeWidth = 1.dp.toPx())
                    drawLine(axisColor, start = androidx.compose.ui.geometry.Offset(rightX, topY), end = androidx.compose.ui.geometry.Offset(rightX, bottomY), strokeWidth = 1.dp.toPx())
                    drawLine(axisColor, start = androidx.compose.ui.geometry.Offset(leftX, bottomY), end = androidx.compose.ui.geometry.Offset(rightX, bottomY), strokeWidth = 1.dp.toPx())
                    // Mid-height grid line
                    drawLine(axisColor.copy(alpha = 0.45f), start = androidx.compose.ui.geometry.Offset(leftX, middleY), end = androidx.compose.ui.geometry.Offset(rightX, middleY), strokeWidth = 1.dp.toPx())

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
                    val paint = android.graphics.Paint().apply {
                        color = labelColor.toArgb()
                        textSize = labelSizePx
                        textAlign = android.graphics.Paint.Align.CENTER
                        isAntiAlias = true
                    }
                    val labelCenterX = leftPadding / 2f
                    val labelCenterY = (topY + bottomY) / 2f
                    drawContext.canvas.nativeCanvas.apply {
                        withSave {
                            translate(labelCenterX, labelCenterY)
                            rotate(-90f)
                            drawText("Mbps", 0f, labelSizePx / 3f, paint)
                        }
                    }

                    // "Upload" label rotated 90° CCW, centered vertically in the right margin
                    val rightLabelCenterX = size.width - rightPadding / 2f
                    val rightLabelCenterY = (topY + bottomY) / 2f
                    drawContext.canvas.nativeCanvas.apply {
                        withSave {
                            translate(rightLabelCenterX, rightLabelCenterY)
                            rotate(-90f)
                            drawText(uploadAxisLabel, 0f, labelSizePx / 3f, paint)
                        }
                    }

                    val strokeWidth = 2.dp.toPx()
                    val dotEffect = PathEffect.dashPathEffect(floatArrayOf(1.dp.toPx(), 4.dp.toPx()), 0f)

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
                        drawPath(path = path, color = color, style = Stroke(width = strokeWidth, pathEffect = pathEffect))
                    }

                    drawSeries(downloadSamples, downloadMax, downloadColor)
                    drawSeries(uploadSamples, effectiveUploadMax, uploadColor, pathEffect = dotEffect)
                }

                Text(
                    text = String.format(Locale.ROOT, "%.0f", downloadMax),
                    style = MaterialTheme.typography.labelSmall,
                    color = downloadColor,
                    modifier = Modifier.align(Alignment.TopStart),
                )
                Text(
                    text = String.format(Locale.ROOT, "%.0f", effectiveUploadMax),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (syncUploadToDownload) MaterialTheme.colorScheme.primary else uploadColor,
                    modifier = Modifier.align(Alignment.TopEnd),
                )
            }
        }
    }
}

private fun scaleCeilingMbps(value: Double): Double {
    val raw = maxOf(10.0, value)
    val step = when {
        raw > 500.0 -> 50.0
        raw > 200.0 -> 25.0
        raw > 100.0 -> 20.0
        else -> 10.0
    }
    return kotlin.math.ceil(raw / step) * step
}

