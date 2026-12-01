package de.felixneumann.hydr8m8.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class ReminderSettings(
    val enabled: Boolean = true,
    val intervalMinutes: Int = 120,
    val halveWhenBehind: Boolean = true,
    val behindThresholdPercent: Int = 15,
    val quietAfterWakeMinutes: Int = 30,
    val snoozeMinutes: Int = 30,
    val respectDoNotDisturb: Boolean = true,
)

data class ReminderInput(
    val now: Instant,
    /** Logical date that [now] belongs to. */
    val logicalDate: LocalDate,
    val intakeMl: Int,
    val goalMl: Int,
    val lastEntryAt: Instant?,
    val lastReminderAt: Instant?,
    val snoozedUntil: Instant?,
)

/**
 * Computes when the next "time to drink" reminder is due. The wake window of a logical day is the
 * one starting on the same calendar date.
 */
object ReminderPlanner {
    /** How many days ahead a guarded reminder is searched before giving up. */
    private const val GUARD_SEARCH_DAYS = 7

    /**
     * @param guard wake times of the phone owner. If set (for additional profiles), a reminder is
     *   only due while both the profile and the owner are awake. Reminders that would fall into the
     *   owner's sleep are not caught up later; the next one comes once both are awake.
     */
    fun nextReminderAt(
        input: ReminderInput,
        schedule: WakeSchedule,
        settings: ReminderSettings,
        zone: ZoneId,
        guard: WakeSchedule? = null,
    ): Instant? {
        if (!settings.enabled) return null
        val first = unguarded(input, schedule, settings, zone)
        if (guard == null) return first

        val todayWindow = schedule.windowFor(input.logicalDate, zone)
        var date = if (first.isBefore(todayWindow.end)) input.logicalDate else input.logicalDate.plusDays(1)
        var candidate = first
        repeat(GUARD_SEARCH_DAYS) {
            val window = schedule.windowFor(date, zone)
            fitInto(guard, candidate, window.end, zone)?.let { return it }
            date = date.plusDays(1)
            val next = schedule.windowFor(date, zone)
            candidate = candidateIn(next, next.start, intakeMl = 0, goalMl = input.goalMl, settings = settings)
        }
        return null
    }

    /** Earliest moment ≥ [candidate] and < [until] inside one of the [guard] wake windows. */
    private fun fitInto(
        guard: WakeSchedule,
        candidate: Instant,
        until: Instant,
        zone: ZoneId,
    ): Instant? {
        val date = candidate.atZone(zone).toLocalDate()
        return (-1L..2L)
            .map { guard.windowFor(date.plusDays(it), zone) }
            .sortedBy { it.start }
            .firstNotNullOfOrNull { w ->
                val t = maxOf(candidate, w.start)
                t.takeIf { w.end.isAfter(candidate) && t.isBefore(w.end) && t.isBefore(until) }
            }
    }

    private fun unguarded(
        input: ReminderInput,
        schedule: WakeSchedule,
        settings: ReminderSettings,
        zone: ZoneId,
    ): Instant {
        val today = schedule.windowFor(input.logicalDate, zone)
        val goalReached = Progress.isReached(input.intakeMl, input.goalMl)

        if (!goalReached && input.now.isBefore(today.end)) {
            val snooze = input.snoozedUntil
            if (snooze != null && snooze.isAfter(input.now)) {
                if (snooze.isBefore(today.end)) return snooze
            } else {
                val anchor = listOfNotNull(today.start, input.lastEntryAt, input.lastReminderAt).max()
                val candidate = candidateIn(today, anchor, input.intakeMl, input.goalMl, settings)
                if (candidate.isBefore(today.end)) return maxOf(candidate, input.now)
            }
        }

        // Nothing more today: first reminder of the next day (nothing logged there yet).
        val tomorrow = schedule.windowFor(input.logicalDate.plusDays(1), zone)
        return candidateIn(tomorrow, tomorrow.start, intakeMl = 0, goalMl = input.goalMl, settings = settings)
    }

    private fun candidateIn(
        window: TimeWindow,
        anchor: Instant,
        intakeMl: Int,
        goalMl: Int,
        settings: ReminderSettings,
    ): Instant {
        val interval = Duration.ofMinutes(settings.intervalMinutes.toLong())
        val normal = anchor + interval
        val early = anchor + interval.dividedBy(2)
        val behindAtEarly =
            Pace.behindFraction(early, window, intakeMl, goalMl) * 100 > settings.behindThresholdPercent
        val chosen = if (settings.halveWhenBehind && behindAtEarly) early else normal
        val earliest = window.start + Duration.ofMinutes(settings.quietAfterWakeMinutes.toLong())
        return maxOf(chosen, earliest)
    }
}
