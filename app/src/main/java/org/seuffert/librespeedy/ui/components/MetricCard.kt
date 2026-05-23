package org.seuffert.librespeedy.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
fun MetricCard(
    icon: ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    highlight: Boolean = false,
    progress: Float = 0f,
) {
    val animatedProgress by
        animateFloatAsState(
            targetValue = progress,
            animationSpec = tween(durationMillis = 300),
            label = "borderProgress",
        )
    val progressColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.outlineVariant

    Box(modifier = modifier) {
        Card(
            colors =
                CardDefaults.cardColors(
                    containerColor =
                        if (highlight) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant
                )
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    icon,
                    contentDescription = label,
                    tint =
                        if (highlight) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    label,
                    style = MaterialTheme.typography.labelMedium,
                    color =
                        if (highlight) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    value,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    color =
                        if (highlight) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        if (animatedProgress > 0f) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val cornerPx = 12.dp.toPx()
                val strokeWidth = 3.dp.toPx()
                val inset = strokeWidth / 2f

                val path =
                    createRoundedRectPath(
                        size = Size(size.width - strokeWidth, size.height - strokeWidth),
                        cornerRadius = cornerPx,
                        offset = Offset(inset, inset),
                    )

                val totalLength = android.graphics.PathMeasure(path.asAndroidPath(), false).length

                drawPath(
                    path = path,
                    color = trackColor,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                )

                drawPath(
                    path = path,
                    color = progressColor,
                    style =
                        Stroke(
                            width = strokeWidth,
                            cap = StrokeCap.Round,
                            pathEffect =
                                PathEffect.dashPathEffect(
                                    floatArrayOf(totalLength * animatedProgress, totalLength),
                                    0f,
                                ),
                        ),
                )
            }
        }
    }
}

private fun createRoundedRectPath(size: Size, cornerRadius: Float, offset: Offset): Path {
    val r = cornerRadius.coerceAtMost(minOf(size.width, size.height) / 2f)
    return Path().apply {
        moveTo(offset.x + r, offset.y)
        lineTo(offset.x + size.width - r, offset.y)
        arcTo(
            androidx.compose.ui.geometry.Rect(
                offset.x + size.width - 2 * r,
                offset.y,
                offset.x + size.width,
                offset.y + 2 * r,
            ),
            -90f,
            90f,
            false,
        )
        lineTo(offset.x + size.width, offset.y + size.height - r)
        arcTo(
            androidx.compose.ui.geometry.Rect(
                offset.x + size.width - 2 * r,
                offset.y + size.height - 2 * r,
                offset.x + size.width,
                offset.y + size.height,
            ),
            0f,
            90f,
            false,
        )
        lineTo(offset.x + r, offset.y + size.height)
        arcTo(
            androidx.compose.ui.geometry.Rect(
                offset.x,
                offset.y + size.height - 2 * r,
                offset.x + 2 * r,
                offset.y + size.height,
            ),
            90f,
            90f,
            false,
        )
        lineTo(offset.x, offset.y + r)
        arcTo(
            androidx.compose.ui.geometry.Rect(
                offset.x,
                offset.y,
                offset.x + 2 * r,
                offset.y + 2 * r,
            ),
            180f,
            90f,
            false,
        )
        close()
    }
}
