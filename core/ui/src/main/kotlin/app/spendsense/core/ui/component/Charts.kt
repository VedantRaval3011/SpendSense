package app.spendsense.core.ui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Charts are drawn directly with Compose (see docs/decisions/0005-charts.md). Each takes a
// plain-language description for screen readers, because a picture alone isn't accessible.

data class ChartSlice(val value: Long, val color: Color)

/** A ring divided in proportion to [slices]; [center] is drawn in the middle. */
@Composable
fun DonutChart(
    slices: List<ChartSlice>,
    description: String,
    modifier: Modifier = Modifier,
    diameter: Dp = 168.dp,
    thickness: Dp = 26.dp,
    emptyColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    center: @Composable () -> Unit = {},
) {
    val total = slices.sumOf { it.value.coerceAtLeast(0) }.toFloat()
    Box(modifier.size(diameter).semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(diameter)) {
            val stroke = thickness.toPx()
            val arcSize = Size(size.width - stroke, size.height - stroke)
            val topLeft = Offset(stroke / 2, stroke / 2)
            if (total <= 0f) {
                drawArc(emptyColor, 0f, 360f, useCenter = false, topLeft = topLeft, size = arcSize, style = Stroke(stroke))
                return@Canvas
            }
            // A small gap between slices keeps neighbouring colours distinguishable.
            val gap = if (slices.count { it.value > 0 } > 1) 1.5f else 0f
            var start = -90f
            slices.filter { it.value > 0 }.forEach { slice ->
                val sweep = slice.value / total * 360f
                drawArc(slice.color, start + gap / 2, (sweep - gap).coerceAtLeast(0.5f), useCenter = false, topLeft = topLeft, size = arcSize, style = Stroke(stroke))
                start += sweep
            }
        }
        center()
    }
}

data class BarGroup(val label: String, val values: List<Long>)

/**
 * Side-by-side bars per group (for example income and spending per month), scaled to the
 * largest value. Labels sit under each group.
 */
@Composable
fun GroupedBarChart(
    groups: List<BarGroup>,
    colors: List<Color>,
    description: String,
    modifier: Modifier = Modifier,
    chartHeight: Dp = 140.dp,
) {
    val max = groups.flatMap { it.values }.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    val baseline = MaterialTheme.colorScheme.outlineVariant
    Column(modifier.fillMaxWidth().semantics { contentDescription = description }) {
        Canvas(Modifier.fillMaxWidth().height(chartHeight)) {
            if (groups.isEmpty()) return@Canvas
            val slot = size.width / groups.size
            val barsPerGroup = groups.maxOf { it.values.size }.coerceAtLeast(1)
            val barWidth = (slot * 0.7f) / barsPerGroup
            val corner = CornerRadius(barWidth / 4, barWidth / 4)
            groups.forEachIndexed { g, group ->
                val groupStart = g * slot + slot * 0.15f
                group.values.forEachIndexed { b, value ->
                    val h = if (value <= 0) 0f else (value.toFloat() / max) * size.height
                    if (h > 0f) {
                        drawRoundRect(
                            color = colors[b % colors.size],
                            topLeft = Offset(groupStart + b * barWidth, size.height - h),
                            size = Size(barWidth * 0.9f, h),
                            cornerRadius = corner,
                        )
                    }
                }
            }
            drawLine(baseline, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
        }
        Row(Modifier.fillMaxWidth()) {
            groups.forEach { group ->
                Text(
                    group.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** A coloured dot with a label, for chart legends. */
@Composable
fun LegendItem(color: Color, label: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.size(10.dp)) { drawCircle(color) }
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}

/** A thin horizontal bar showing [fraction] (0..1), used for category shares in lists. */
@Composable
fun ShareBar(fraction: Float, color: Color, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier.fillMaxWidth().height(6.dp)) {
        val r = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(track, size = size, cornerRadius = r)
        val w = size.width * fraction.coerceIn(0f, 1f)
        if (w > 0f) drawRoundRect(color, size = Size(w, size.height), cornerRadius = r)
    }
}
