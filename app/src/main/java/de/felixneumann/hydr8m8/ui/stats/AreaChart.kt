package de.felixneumann.hydr8m8.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.felixneumann.hydr8m8.ui.theme.HydrTheme
import kotlin.math.roundToInt

private const val GRID_LINES = 4
private const val MIN_MAX = 100
private val NICE_STEPS = listOf(1, 2, 4, 8)

/** Smallest "round" maximum (1, 2, 4, 8 x 10^n) that is at least [value]; divisible into [GRID_LINES] whole parts. */
internal fun niceMax(value: Int): Int {
    var magnitude = MIN_MAX
    while (true) {
        NICE_STEPS.map { it * magnitude }.firstOrNull { it >= value }?.let { return it }
        magnitude *= 10
    }
}

/**
 * Filled line chart. Tapping or dragging selects the nearest point and shows [tooltip] for it.
 * [xLabels] are (index, text) pairs drawn under the chart.
 */
@Composable
fun AreaChart(
    values: List<Int>,
    xLabels: List<Pair<Int, String>>,
    yLabel: (Int) -> String,
    tooltip: (Int) -> String,
    modifier: Modifier = Modifier,
) {
    val colors = HydrTheme.colors
    val measurer = rememberTextMeasurer()
    val axisStyle = TextStyle(color = colors.muted, fontSize = 10.sp)
    val tipStyle = TextStyle(color = MaterialTheme.colorScheme.inverseOnSurface, fontSize = 12.sp)
    val tipBackground = MaterialTheme.colorScheme.inverseSurface
    val gridColor = colors.track
    var selected by remember(values) { mutableStateOf<Int?>(null) }
    val max = niceMax(values.maxOrNull() ?: 1)

    Canvas(
        modifier
            .fillMaxWidth()
            .height(190.dp)
            .pointerInput(values) {
                val left = AXIS_WIDTH.dp.toPx()
                val right = RIGHT_PAD.dp.toPx()

                fun indexAt(x: Float): Int =
                    (((x - left) / (size.width - left - right).coerceAtLeast(1f)) * (values.size - 1))
                        .roundToInt()
                        .coerceIn(0, values.size - 1)
                detectTapGestures { selected = if (values.isEmpty()) null else indexAt(it.x) }
            }.pointerInput(values) {
                val left = AXIS_WIDTH.dp.toPx()
                val right = RIGHT_PAD.dp.toPx()
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    if (values.isNotEmpty()) {
                        val f = (change.position.x - left) / (size.width - left - right).coerceAtLeast(1f)
                        selected = (f * (values.size - 1)).roundToInt().coerceIn(0, values.size - 1)
                    }
                }
            },
    ) {
        if (values.isEmpty()) return@Canvas
        val left = AXIS_WIDTH.dp.toPx()
        val right = RIGHT_PAD.dp.toPx()
        val top = TOP_PAD.dp.toPx()
        val bottom = BOTTOM_PAD.dp.toPx()
        val w = size.width - left - right
        val h = size.height - top - bottom

        fun x(i: Int) = left + if (values.size > 1) w * i / (values.size - 1) else w / 2

        fun y(v: Int) = top + h * (1f - v.toFloat() / max)

        for (k in 0..GRID_LINES) {
            val v = max * k / GRID_LINES
            drawLine(
                gridColor,
                Offset(left, y(v)),
                Offset(left + w, y(v)),
                strokeWidth = 1.dp.toPx(),
                pathEffect = if (k == 0) null else PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
            )
            val text = measurer.measure(yLabel(v), axisStyle)
            drawText(text, topLeft = Offset(left - text.size.width - 6.dp.toPx(), y(v) - text.size.height / 2f))
        }
        xLabels.forEach { (i, label) ->
            val text = measurer.measure(label, axisStyle)
            val tx = (x(i) - text.size.width / 2f).coerceIn(0f, size.width - text.size.width)
            drawText(text, topLeft = Offset(tx, size.height - bottom + 4.dp.toPx()))
        }

        val line =
            Path().apply {
                values.forEachIndexed { i, v ->
                    if (i ==
                        0
                    ) {
                        moveTo(x(i), y(v))
                    } else {
                        lineTo(x(i), y(v))
                    }
                }
            }
        val fill =
            Path().apply {
                addPath(line)
                lineTo(x(values.size - 1), y(0))
                lineTo(x(0), y(0))
                close()
            }
        drawPath(
            fill,
            Brush.verticalGradient(
                listOf(colors.water.copy(alpha = 0.5f), colors.water.copy(alpha = 0.03f)),
                top,
                top + h,
            ),
        )
        drawPath(line, colors.waterLight, style = Stroke(width = 2.dp.toPx()))

        selected?.takeIf { it in values.indices }?.let { i ->
            val px = x(i)
            val py = y(values[i])
            drawLine(colors.muted, Offset(px, top), Offset(px, top + h), strokeWidth = 1.dp.toPx())
            drawCircle(colors.waterLight, 5.dp.toPx(), Offset(px, py))
            drawCircle(colors.water, 3.dp.toPx(), Offset(px, py))
            val text = measurer.measure(tooltip(i), tipStyle)
            val padX = 8.dp.toPx()
            val padY = 4.dp.toPx()
            val boxW = text.size.width + padX * 2
            val boxH = text.size.height + padY * 2
            val bx = (px - boxW / 2f).coerceIn(0f, size.width - boxW)
            val by = (py - boxH - 10.dp.toPx()).coerceAtLeast(0f)
            drawRoundRect(tipBackground, Offset(bx, by), Size(boxW, boxH), CornerRadius(8.dp.toPx()))
            drawText(text, topLeft = Offset(bx + padX, by + padY))
        }
    }
}

private const val AXIS_WIDTH = 46
private const val RIGHT_PAD = 6
private const val TOP_PAD = 28
private const val BOTTOM_PAD = 20
