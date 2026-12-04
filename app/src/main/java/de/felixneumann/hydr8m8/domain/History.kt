package de.felixneumann.hydr8m8.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class DaySummary(
    val date: LocalDate,
    val goal: DayGoal,
    val waterMl: Int,
    val entries: List<Entry>,
) {
    val goalMl: Int get() = goal.totalMl
    val percent: Int get() = Progress.percent(waterMl, goalMl)
    val reached: Boolean get() = Progress.isReached(waterMl, goalMl)
    val level: CalendarLevel get() = CalendarLevel.of(waterMl, goalMl)
    val hasAlcohol: Boolean get() = entries.any { it.kind == DrinkKind.ALCOHOL }
    val alcoholGrams: Double
        get() =
            entries.filter { it.kind == DrinkKind.ALCOHOL }.sumOf {
                AlcoholMath.gramsOfAlcohol(it.volumeMl, it.abvPercent ?: 0.0)
            }
}

/** How often one kind of drink was used in a period. */
data class DrinkUsage(
    val kind: DrinkKind,
    val icon: DrinkIcon,
    val volumeMl: Int,
    val abvPercent: Double?,
    val count: Int,
    val totalMl: Int,
)

/**
 * Everything derived from the raw data: per-day summaries, streak and totals. Recomputed from
 * scratch whenever data changes; the dataset (a few thousand entries per year) is small.
 */
class History(
    private val clock: DayClock,
    entries: List<Entry>,
    private val goalChanges: List<GoalChange>,
    private val weatherBonus: Map<LocalDate, Int>,
    private val fallbackGoalMl: Int,
    val today: LocalDate,
) {
    private val entriesByDay: Map<LocalDate, List<Entry>> =
        entries.sortedBy { it.at }.groupBy { clock.logicalDate(it.at) }

    val firstDate: LocalDate? = entriesByDay.keys.minOrNull()

    fun day(date: LocalDate): DaySummary {
        val dayEntries = entriesByDay[date].orEmpty()
        val goal =
            DayGoal(
                baseMl = GoalHistory.baseGoalOn(date, goalChanges, fallbackGoalMl),
                alcoholBonusMl = dayEntries.sumOf { it.alcoholGoalBonusMl },
                weatherBonusMl = weatherBonus[date] ?: 0,
            )
        return DaySummary(date, goal, dayEntries.sumOf { it.waterMl }, dayEntries)
    }

    val todaySummary: DaySummary by lazy { day(today) }

    val streak: StreakState by lazy {
        StreakCalculator.calculate(firstDate, today) { day(it).reached }
    }

    val totalWaterMl: Long by lazy { entriesByDay.values.sumOf { list -> list.sumOf { it.waterMl.toLong() } } }

    /** Days since first use, including today. */
    val trackedDays: Long
        get() = firstDate?.let { ChronoUnit.DAYS.between(it, today) + 1 } ?: 0

    val averagePerDayMl: Int
        get() = if (trackedDays > 0) (totalWaterMl / trackedDays).toInt() else 0

    fun days(
        from: LocalDate,
        toInclusive: LocalDate,
    ): List<DaySummary> =
        generateSequence(from) { it.plusDays(1) }
            .takeWhile { !it.isAfter(toInclusive) }
            .map { day(it) }
            .toList()

    /**
     * Average water per hour of the day (24 values, clock time) over the tracked days between [from]
     * and [toInclusive]. Days before the first entry do not dilute the average.
     */
    fun hourOfDayAverage(
        from: LocalDate,
        toInclusive: LocalDate,
    ): List<Int> {
        val start = firstDate?.let { maxOf(from, it) } ?: return List(HOURS_PER_DAY) { 0 }
        val end = minOf(toInclusive, today)
        if (end.isBefore(start)) return List(HOURS_PER_DAY) { 0 }
        val sums = LongArray(HOURS_PER_DAY)
        days(start, end).forEach { d ->
            d.entries.forEach { sums[it.at.atZone(clock.zone).hour] += it.waterMl.toLong() }
        }
        val dayCount = ChronoUnit.DAYS.between(start, end) + 1
        return sums.map { (it / dayCount).toInt() }
    }

    /** Water per hour for every hour from the start of [from] to the end of [toInclusive]. */
    fun hourlySeries(
        from: LocalDate,
        toInclusive: LocalDate,
    ): List<Int> {
        val origin = clock.startOf(from)
        val hours = (ChronoUnit.DAYS.between(from, toInclusive) + 1).toInt() * HOURS_PER_DAY
        val series = IntArray(hours)
        days(from, toInclusive).forEach { d ->
            d.entries.forEach {
                val slot = Duration.between(origin, it.at).toHours().toInt()
                if (slot in 0 until hours) series[slot] += it.waterMl
            }
        }
        return series.toList()
    }

    /** Start of hour slot [slot] of [hourlySeries], counted from the start of [from]. */
    fun slotStart(
        from: LocalDate,
        slot: Int,
    ): Instant = clock.startOf(from).plus(Duration.ofHours(slot.toLong()))

    /** Drinks used between [from] and [toInclusive], most often used first. */
    fun drinkUsage(
        from: LocalDate,
        toInclusive: LocalDate,
    ): List<DrinkUsage> =
        days(from, toInclusive)
            .flatMap { it.entries }
            .groupBy { listOf(it.kind, it.icon, it.volumeMl, it.abvPercent) }
            .values
            .map { list ->
                val e = list.first()
                DrinkUsage(e.kind, e.icon, e.volumeMl, e.abvPercent, list.size, list.sumOf { it.volumeMl })
            }.sortedWith(compareByDescending<DrinkUsage> { it.count }.thenByDescending { it.totalMl })

    private companion object {
        const val HOURS_PER_DAY = 24
    }
}
