package de.felixneumann.hydr8m8.ui.today

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.felixneumann.hydr8m8.R
import de.felixneumann.hydr8m8.domain.DaySummary
import de.felixneumann.hydr8m8.domain.MateMood
import de.felixneumann.hydr8m8.domain.Preset
import de.felixneumann.hydr8m8.domain.StreakState
import de.felixneumann.hydr8m8.ui.ColorDot
import de.felixneumann.hydr8m8.ui.Format
import de.felixneumann.hydr8m8.ui.LocalProfileSwitcher
import de.felixneumann.hydr8m8.ui.ProfileSwitcher
import de.felixneumann.hydr8m8.ui.ProfileSwitcherBar
import de.felixneumann.hydr8m8.ui.components.LiquidGlass
import de.felixneumann.hydr8m8.ui.components.MateView
import de.felixneumann.hydr8m8.ui.components.Pill
import de.felixneumann.hydr8m8.ui.components.PresetTile
import de.felixneumann.hydr8m8.ui.profileTitle
import de.felixneumann.hydr8m8.ui.theme.HydrTheme
import de.felixneumann.hydr8m8.ui.toColor
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TodayScreen(
    date: LocalDate,
    today: DaySummary,
    streak: StreakState,
    mood: MateMood,
    nextReminder: Instant?,
    homePresets: List<Preset>,
    onPresetClick: (Preset) -> Unit,
    onConfigureHome: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = HydrTheme.colors
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        Text(
            date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)),
            fontSize = 13.sp,
            color = colors.muted,
        )
        val switcher = LocalProfileSwitcher.current
        Text(
            profileTitle(stringResource(R.string.today)),
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            color =
                if (switcher.foreign !=
                    null
                ) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onBackground
                },
        )
        ProfileSwitcherBar()

        Box(
            Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .profileSwipe(switcher),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(width = 170.dp, height = 230.dp)) {
                val slope by rememberLiquidSlope()
                LiquidGlass(
                    fraction = if (today.goalMl > 0) today.waterMl.toFloat() / today.goalMl else 0f,
                    label = "${today.percent} %",
                    slope = slope,
                    modifier = Modifier.fillMaxSize().padding(top = 24.dp),
                )
                MateView(
                    mood = mood,
                    size = 64.dp,
                    modifier = Modifier.align(Alignment.TopEnd).offset(x = 22.dp, y = (-8).dp),
                )
            }
        }
        if (switcher.visible) PageDots(switcher, Modifier.align(Alignment.CenterHorizontally))

        Spacer(Modifier.height(8.dp))
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = 30.sp)) {
                    append(Format.litres(today.waterMl))
                }
                withStyle(SpanStyle(color = colors.muted, fontSize = 15.sp)) {
                    append("  / " + Format.litres(today.goalMl))
                }
            },
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        GoalLine(today, Modifier.align(Alignment.CenterHorizontally))

        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (nextReminder != null) {
                Pill(Format.time(nextReminder), leading = {
                    Icon(Icons.Default.NotificationsNone, null, Modifier.size(16.dp), tint = colors.muted)
                })
            }
            Pill(pluralStringResourceSafe(R.plurals.streak_days, streak.currentDays))
            Pill("× ${streak.jokers} " + stringResource(R.string.jokers), leading = {
                Icon(Icons.Outlined.Shield, null, Modifier.size(16.dp), tint = colors.muted)
            })
        }

        Spacer(Modifier.height(14.dp))
        if (homePresets.isEmpty()) {
            TextButton(onClick = onConfigureHome) { Text(stringResource(R.string.configure_home_presets)) }
        } else {
            homePresets.chunked(PRESETS_PER_ROW).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                    row.forEach { preset ->
                        PresetTile(preset, onClick = { onPresetClick(preset) }, modifier = Modifier.weight(1f))
                    }
                    repeat(PRESETS_PER_ROW - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        Spacer(Modifier.height(96.dp))
    }
}

private const val PRESETS_PER_ROW = 4

/**
 * Horizontal swipe on the glass switches to the neighbouring profile: the glass follows the
 * finger, slides out and the new one slides in. No wrap-around; at either end the glass only
 * rubber-bands back.
 */
@Composable
private fun Modifier.profileSwipe(switcher: ProfileSwitcher): Modifier {
    if (!switcher.visible) return this
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val width = with(LocalDensity.current) { SWIPE_TRAVEL.toPx() }
    val current by rememberUpdatedState(switcher)
    return this
        .graphicsLayer {
            translationX = offset.value
            alpha = 1f - (abs(offset.value) / width * SWIPE_FADE).coerceIn(0f, SWIPE_FADE)
        }.pointerInput(Unit) {
            detectHorizontalDragGestures(
                onDragEnd = {
                    scope.launch {
                        val step =
                            when {
                                offset.value < -width * SWIPE_THRESHOLD -> 1
                                offset.value > width * SWIPE_THRESHOLD -> -1
                                else -> 0
                            }
                        val target = if (step != 0) current.neighbour(step) else null
                        if (target == null) {
                            offset.animateTo(0f, spring())
                        } else {
                            offset.animateTo(-step * width, tween(SWIPE_OUT_MS))
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            current.onSelect(target)
                            offset.snapTo(step * width)
                            offset.animateTo(0f, tween(SWIPE_IN_MS))
                        }
                    }
                },
                onDragCancel = { scope.launch { offset.animateTo(0f, spring()) } },
                onHorizontalDrag = { change, amount ->
                    change.consume()
                    // Resistance where there is no neighbour in that direction.
                    val step = if (offset.value + amount < 0) 1 else -1
                    val factor = if (current.neighbour(step) == null) SWIPE_RESISTANCE else 1f
                    scope.launch { offset.snapTo(offset.value + amount * factor) }
                },
            )
        }
}

/** ●○○ under the glass: position of the selected profile in the switcher order. */
@Composable
private fun PageDots(
    switcher: ProfileSwitcher,
    modifier: Modifier = Modifier,
) {
    Row(modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        switcher.order.forEach { p ->
            val selected = p.id == switcher.selected?.id
            ColorDot(if (selected) p.color.toColor() else HydrTheme.colors.track, size = 6)
        }
    }
}

private val SWIPE_TRAVEL = 260.dp
private const val SWIPE_THRESHOLD = 0.25f
private const val SWIPE_RESISTANCE = 0.25f
private const val SWIPE_FADE = 0.6f
private const val SWIPE_OUT_MS = 140
private const val SWIPE_IN_MS = 220

@Composable
private fun pluralStringResourceSafe(
    id: Int,
    count: Int,
): String = androidx.compose.ui.res.pluralStringResource(id, count, count)

@Composable
private fun GoalLine(
    today: DaySummary,
    modifier: Modifier = Modifier,
) {
    val colors = HydrTheme.colors
    val goal = today.goal
    Text(
        buildAnnotatedString {
            append(stringResource(R.string.goal_label, Format.litres(goal.baseMl)))
            if (goal.alcoholBonusMl > 0) {
                withStyle(SpanStyle(color = colors.alcohol)) {
                    append("  +" + Format.litres(goal.alcoholBonusMl) + " " + stringResource(R.string.alcohol_short))
                }
            }
            if (goal.weatherBonusMl > 0) {
                withStyle(SpanStyle(color = colors.warm)) {
                    append("  +" + Format.litres(goal.weatherBonusMl) + " ☀")
                }
            }
        },
        fontSize = 12.sp,
        color = colors.muted,
        modifier = modifier,
    )
}
