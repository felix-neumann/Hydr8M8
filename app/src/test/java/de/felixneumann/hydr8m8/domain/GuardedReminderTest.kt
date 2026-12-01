package de.felixneumann.hydr8m8.domain

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** Reminders of additional profiles only while the profile and the phone owner are both awake. */
class GuardedReminderTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val wednesday = LocalDate.of(2026, 11, 4)
    private val owner = WakeSchedule.DEFAULT // 07:00 - 22:30
    private val settings = ReminderSettings() // 120 min, 30 min quiet after wake

    private fun at(
        time: String,
        date: LocalDate = wednesday,
    ): Instant = LocalDateTime.of(date, LocalTime.parse(time)).atZone(zone).toInstant()

    private fun window(
        wake: String,
        sleep: String,
    ) = WakeWindow(LocalTime.parse(wake), LocalTime.parse(sleep)).let { WakeSchedule(it, it) }

    private fun next(
        profile: WakeSchedule,
        now: Instant,
        lastReminderAt: Instant? = null,
        guard: WakeSchedule? = owner,
    ) = ReminderPlanner.nextReminderAt(
        ReminderInput(
            now = now,
            logicalDate = wednesday,
            intakeMl = 0,
            goalMl = 1000,
            lastEntryAt = null,
            lastReminderAt = lastReminderAt,
            snoozedUntil = null,
        ),
        schedule = profile,
        settings = settings.copy(halveWhenBehind = false),
        zone = zone,
        guard = guard,
    )

    @Test
    fun `reminder before the owner wakes up is moved to the owner's wake time`() {
        val earlyBird = window("04:30", "19:30") // first reminder would be 06:30
        assertThat(next(earlyBird, now = at("04:00"))).isEqualTo(at("07:00"))
    }

    @Test
    fun `reminder in the owner's sleep is skipped, not caught up`() {
        val nightOwl = window("09:00", "23:50")
        // 21:00 + 120 min = 23:00 – the owner sleeps from 22:30, so the next one is tomorrow 11:00.
        val result = next(nightOwl, now = at("22:00"), lastReminderAt = at("21:00"))
        assertThat(result).isEqualTo(at("11:00", wednesday.plusDays(1)))
    }

    @Test
    fun `reminders inside both windows are unchanged`() {
        val child = window("06:45", "19:30")
        assertThat(next(child, now = at("08:00"), lastReminderAt = at("07:30"))).isEqualTo(at("09:30"))
        assertThat(next(child, now = at("08:00"), lastReminderAt = at("07:30"), guard = null)).isEqualTo(at("09:30"))
    }

    @Test
    fun `child's evening ends before the owner's`() {
        val child = window("06:45", "19:30")
        // 18:00 + 120 = 20:00 is after the child's bedtime -> first reminder tomorrow 08:45.
        assertThat(next(child, now = at("18:30"), lastReminderAt = at("18:00")))
            .isEqualTo(at("08:45", wednesday.plusDays(1)))
    }

    @Test
    fun `no shared awake time means no reminder`() {
        val nightShift = window("23:00", "06:00")
        assertThat(next(nightShift, now = at("12:00"))).isNull()
    }
}
