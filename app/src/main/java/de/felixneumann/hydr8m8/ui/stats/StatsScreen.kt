package de.felixneumann.hydr8m8.ui.stats

import android.content.res.Resources
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.felixneumann.hydr8m8.R
import de.felixneumann.hydr8m8.domain.DrinkUsage
import de.felixneumann.hydr8m8.domain.History
import de.felixneumann.hydr8m8.domain.Preset
import de.felixneumann.hydr8m8.ui.Format
import de.felixneumann.hydr8m8.ui.ProfileSwitcherBar
import de.felixneumann.hydr8m8.ui.components.DrinkIconView
import de.felixneumann.hydr8m8.ui.components.SectionCard
import de.felixneumann.hydr8m8.ui.label
import de.felixneumann.hydr8m8.ui.profileTitle
import de.felixneumann.hydr8m8.ui.theme.HydrTheme
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** One bar of a chart: label, value and the goal it is compared against. */
private data class Bar(
    val label: String,
    val valueMl: Int,
    val goalMl: Int,
)

private const val WEEK_DAYS = 7L
private const val HOURS_PER_DAY = 24
private const val MONTHS_PER_YEAR = 12L
private const val ALCOHOL_WEEKS = 8L
private const val TOTAL_TWO_DECIMALS_BELOW_ML = 100_000L

@Composable
fun StatsScreen(
    history: History,
    modifier: Modifier = Modifier,
    presets: List<Preset> = emptyList(),
) {
    val colors = HydrTheme.colors
    var range by rememberSaveable { mutableIntStateOf(0) }
    var view by rememberSaveable { mutableIntStateOf(VIEW_DAYS) }
    val locale = LocalConfiguration.current.locales[0]
    val resources = LocalResources.current
    val bars = remember(history, range) { bars(history, range, locale) }
    val timeChart = remember(history, range, view, locale) { timeChart(history, range, view, locale, resources) }
    val streak = history.streak

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            profileTitle(stringResource(R.string.nav_stats)),
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(top = 8.dp),
        )
        ProfileSwitcherBar()
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(
                stringResource(R.string.stat_total),
                Format.litres(
                    history.totalWaterMl,
                    decimals =
                        if (history.totalWaterMl <
                            TOTAL_TWO_DECIMALS_BELOW_ML
                        ) {
                            2
                        } else {
                            1
                        },
                ),
                Modifier.weight(1f),
            )
            StatTile(stringResource(R.string.stat_average), Format.litres(history.averagePerDayMl), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(
                stringResource(R.string.stat_streak),
                "🔥 ${streak.currentDays}",
                Modifier.weight(1f),
                sub = stringResource(R.string.stat_best, streak.bestDays),
            )
            StatTile(
                stringResource(R.string.stat_jokers),
                "🛡 ${streak.jokers}",
                Modifier.weight(1f),
                sub =
                    pluralStringResource(
                        R.plurals.tracked_days,
                        history.trackedDays.toInt(),
                        history.trackedDays.toInt(),
                    ),
            )
        }

        SectionCard {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf(R.string.range_week, R.string.range_month, R.string.range_year).forEachIndexed { i, label ->
                    SegmentedButton(
                        selected = range == i,
                        onClick = { range = i },
                        shape = SegmentedButtonDefaults.itemShape(i, 3),
                    ) { Text(stringResource(label)) }
                }
            }
            Spacer(Modifier.height(8.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth(VIEW_SWITCH_WIDTH)) {
                listOf(R.string.view_days, R.string.view_time_of_day, R.string.view_course).forEachIndexed { i, label ->
                    SegmentedButton(
                        selected = view == i,
                        onClick = { view = i },
                        shape = SegmentedButtonDefaults.itemShape(i, 3),
                    ) { Text(stringResource(label), fontSize = 12.sp, maxLines = 1) }
                }
            }
            Spacer(Modifier.height(12.dp))
            if (view == VIEW_DAYS) {
                BarChart(bars, colors.water, colors.track, colors.muted)
                val avg = bars.filter { it.valueMl > 0 }.map { it.valueMl }.average().takeIf { !it.isNaN() } ?: 0.0
                Text(
                    stringResource(R.string.chart_average, Format.litres(avg.toInt())),
                    fontSize = 12.sp,
                    color = colors.muted,
                    modifier = Modifier.padding(top = 6.dp),
                )
            } else {
                AreaChart(timeChart.values, timeChart.xLabels, { Format.volume(it) }, timeChart.tooltip)
                Text(
                    timeChart.caption + " · " + stringResource(R.string.chart_tap_hint),
                    fontSize = 12.sp,
                    color = colors.muted,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }

        MostUsedCard(history, range, presets)

        SectionCard(title = stringResource(R.string.alcohol_per_week)) {
            val weeks = remember(history) { alcoholWeeks(history) }
            BarChart(
                weeks.map { (start, grams) -> Bar("${start.dayOfMonth}.${start.monthValue}.", grams.toInt(), 0) },
                colors.alcohol,
                colors.track,
                colors.muted,
                valueLabel = { "${it}g" },
            )
            Text(stringResource(R.string.alcohol_hint), fontSize = 12.sp, color = colors.muted)
        }
        Spacer(Modifier.height(24.dp))
    }
}

private const val VIEW_DAYS = 0
private const val VIEW_TIME_OF_DAY = 1
private const val VIEW_SWITCH_WIDTH = 0.85f
private const val MOST_USED_COLLAPSED = 5
private const val BAR_HEIGHT_DP = 6
private val SIX_HOURS = listOf(0, 6, 12, 18)

private class TimeChartData(
    val values: List<Int>,
    val xLabels: List<Pair<Int, String>>,
    val caption: String,
    val tooltip: (Int) -> String,
)

/** "Fr., 03." – short weekday and day of month in the user's language. */
private fun weekdayAndDay(
    date: LocalDate,
    locale: Locale,
): String = DateTimeFormatter.ofPattern("EEE, dd.", locale).format(date)

private fun mondayOf(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

/** First and last day of the period shown for [range]; the week always runs Monday to Sunday. */
private fun rangeDates(
    history: History,
    range: Int,
): Pair<LocalDate, LocalDate> =
    when (range) {
        0 -> mondayOf(history.today).let { it to it.plusDays(WEEK_DAYS - 1) }
        1 -> history.today.withDayOfMonth(1) to history.today
        else -> YearMonth.from(history.today).minusMonths(MONTHS_PER_YEAR - 1).atDay(1) to history.today
    }

private fun timeChart(
    history: History,
    range: Int,
    view: Int,
    locale: Locale,
    resources: Resources,
): TimeChartData {
    val (from, to) = rangeDates(history, range)
    if (view == VIEW_TIME_OF_DAY) {
        val values = history.hourOfDayAverage(from, to)
        return TimeChartData(
            values,
            SIX_HOURS.map { it to "$it" } + ((values.size - 1) to "${values.size - 1}"),
            resources.getString(R.string.chart_caption_hour),
        ) { h ->
            resources.getString(
                R.string.chart_tip_hour,
                Format.time(LocalTime.of(h, 0)),
                Format.time(LocalTime.of((h + 1) % values.size, 0)),
                Format.volume(values[h]),
            )
        }
    }
    if (range == 0) {
        val values = history.hourlySeries(from, to)
        val days = values.size / HOURS_PER_DAY
        return TimeChartData(
            values,
            (0 until days).map { d ->
                d * HOURS_PER_DAY to from.plusDays(d.toLong()).dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
            },
            resources.getString(R.string.chart_caption_hourly),
        ) { i ->
            val at = history.slotStart(from, i).atZone(ZoneId.systemDefault())
            "${weekdayAndDay(at.toLocalDate(), locale)} ${Format.time(at.toLocalTime())} · " + Format.volume(values[i])
        }
    }
    val days = history.days(from, to)
    val values = days.map { it.waterMl }
    val labels =
        days.withIndex().mapNotNull { (i, d) ->
            when {
                range == 1 && (d.date.dayOfMonth == 1 || d.date.dayOfMonth % 5 == 0) -> i to "${d.date.dayOfMonth}"
                range == 2 && d.date.dayOfMonth == 1 -> i to d.date.month.getDisplayName(TextStyle.NARROW, locale)
                else -> null
            }
        }
    return TimeChartData(values, labels, resources.getString(R.string.chart_caption_daily)) { i ->
        "${Format.date(days[i].date)} · ${Format.volume(values[i])}"
    }
}

/** Ranking of the drinks (amount and kind) used most often in the selected period. */
@Composable
private fun MostUsedCard(
    history: History,
    range: Int,
    presets: List<Preset>,
) {
    val colors = HydrTheme.colors
    var expanded by rememberSaveable { mutableStateOf(false) }
    val usage = remember(history, range) { rangeDates(history, range).let { history.drinkUsage(it.first, it.second) } }
    SectionCard(title = stringResource(R.string.most_used)) {
        if (usage.isEmpty()) {
            Text(stringResource(R.string.most_used_empty), color = colors.muted, fontSize = 13.sp)
            return@SectionCard
        }
        val top = usage.first().count.coerceAtLeast(1)
        (if (expanded) usage else usage.take(MOST_USED_COLLAPSED)).forEach { u ->
            Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                DrinkIconView(u.icon, size = 28.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text(usageName(u, presets), fontSize = 14.sp, maxLines = 1, modifier = Modifier.weight(1f))
                        Text(
                            stringResource(R.string.usage_count, u.count, Format.volume(u.totalMl)),
                            fontSize = 12.sp,
                            color = colors.muted,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                    Box(
                        Modifier
                            .padding(top = 4.dp)
                            .fillMaxWidth()
                            .height(BAR_HEIGHT_DP.dp)
                            .clip(RoundedCornerShape(BAR_HEIGHT_DP.dp))
                            .background(colors.track),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(u.count.toFloat() / top)
                                .fillMaxHeight()
                                .background(colors.forKind(u.kind)),
                        )
                    }
                }
            }
        }
        if (usage.size > MOST_USED_COLLAPSED) {
            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text(
                    if (expanded) {
                        stringResource(R.string.show_less)
                    } else {
                        stringResource(R.string.show_all, usage.size)
                    },
                )
            }
        }
    }
}

/** Preset name if the user named one for exactly this drink, otherwise the icon's name; plus amount (and ABV). */
@Composable
private fun usageName(
    u: DrinkUsage,
    presets: List<Preset>,
): String {
    val amount = Format.volume(u.volumeMl) + (u.abvPercent?.let { " · " + Format.abv(it) } ?: "")
    val named =
        presets.firstOrNull {
            it.name != null && it.kind == u.kind && it.icon == u.icon && it.volumeMl == u.volumeMl &&
                it.abvPercent == u.abvPercent
        }
    return "${named?.name ?: stringResource(u.icon.label())} · $amount"
}

@Composable
private fun StatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    sub: String? = null,
) {
    SectionCard(modifier) {
        Text(label, fontSize = 12.sp, color = HydrTheme.colors.muted)
        Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        if (sub != null) Text(sub, fontSize = 11.sp, color = HydrTheme.colors.muted)
    }
}

@Composable
private fun BarChart(
    bars: List<Bar>,
    barColor: Color,
    trackColor: Color,
    labelColor: Color,
    modifier: Modifier = Modifier,
    valueLabel: ((Int) -> String)? = null,
) {
    Column(modifier) {
        BarCanvas(bars, barColor, trackColor)
        BarLabels(bars, labelColor, valueLabel)
    }
}

@Composable
private fun BarCanvas(
    bars: List<Bar>,
    barColor: Color,
    trackColor: Color,
) {
    val max = (bars.maxOfOrNull { maxOf(it.valueMl, it.goalMl) } ?: 1).coerceAtLeast(1)
    val goalLineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
    Canvas(Modifier.fillMaxWidth().height(140.dp)) {
        val gap = 4.dp.toPx()
        val barW = (size.width - gap * (bars.size - 1)) / bars.size.coerceAtLeast(1)
        bars.forEachIndexed { i, bar ->
            val x = i * (barW + gap)
            drawRoundRect(trackColor, Offset(x, 0f), Size(barW, size.height), CornerRadius(6f))
            val h = size.height * bar.valueMl / max
            val reached = bar.goalMl > 0 && bar.valueMl >= bar.goalMl
            drawRoundRect(
                if (reached || bar.goalMl == 0) barColor else barColor.copy(alpha = 0.55f),
                Offset(x, size.height - h),
                Size(barW, h),
                CornerRadius(6f),
            )
            if (bar.goalMl > 0) {
                val gy = size.height - size.height * bar.goalMl / max
                drawLine(
                    goalLineColor,
                    Offset(x, gy),
                    Offset(x + barW, gy),
                    strokeWidth = 2f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f)),
                )
            }
        }
    }
}

@Composable
private fun BarLabels(
    bars: List<Bar>,
    labelColor: Color,
    valueLabel: ((Int) -> String)?,
) {
    Row(Modifier.fillMaxWidth()) {
        bars.forEach { bar ->
            Text(
                bar.label + (valueLabel?.let { "\n" + it(bar.valueMl) } ?: ""),
                modifier = Modifier.weight(1f),
                fontSize = 9.sp,
                color = labelColor,
                textAlign = TextAlign.Center,
                maxLines = 2,
            )
        }
    }
}

private fun bars(
    history: History,
    range: Int,
    locale: Locale,
): List<Bar> =
    when (range) {
        0 -> {
            // Calendar week, Monday to Sunday; days that have not happened yet stay empty.
            val monday = mondayOf(history.today)
            history.days(monday, monday.plusDays(WEEK_DAYS - 1)).map {
                val label = weekdayAndDay(it.date, locale)
                if (it.date.isAfter(history.today)) Bar(label, 0, 0) else Bar(label, it.waterMl, it.goalMl)
            }
        }

        1 -> {
            val start = history.today.withDayOfMonth(1)
            history.days(start, start.plusMonths(1).minusDays(1)).map {
                val label = if (it.date.dayOfMonth % 5 == 0 || it.date.dayOfMonth == 1) "${it.date.dayOfMonth}" else ""
                if (it.date.isAfter(history.today)) Bar(label, 0, 0) else Bar(label, it.waterMl, it.goalMl)
            }
        }

        else -> {
            val current = YearMonth.from(history.today)
            (MONTHS_PER_YEAR - 1 downTo 0).map { back ->
                val ym = current.minusMonths(back)
                val end = minOf(ym.atEndOfMonth(), history.today)
                val days =
                    history.days(ym.atDay(1), end).filter { d ->
                        history.firstDate?.let { !d.date.isBefore(it) } ==
                            true
                    }
                val avg = if (days.isEmpty()) 0 else days.sumOf { it.waterMl } / days.size
                val goal = if (days.isEmpty()) 0 else days.sumOf { it.goalMl } / days.size
                Bar(ym.month.getDisplayName(TextStyle.NARROW, locale), avg, goal)
            }
        }
    }

/** Grams of alcohol per week (week starting Monday) for the last 8 weeks. */
private fun alcoholWeeks(history: History): List<Pair<LocalDate, Double>> {
    val thisWeek = history.today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    return (ALCOHOL_WEEKS - 1 downTo 0).map { back ->
        val start = thisWeek.minusWeeks(back)
        val end = minOf(start.plusDays(WEEK_DAYS - 1), history.today)
        start to history.days(start, end).sumOf { it.alcoholGrams }
    }
}
