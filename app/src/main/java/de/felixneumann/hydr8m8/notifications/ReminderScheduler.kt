package de.felixneumann.hydr8m8.notifications

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import de.felixneumann.hydr8m8.container
import de.felixneumann.hydr8m8.data.HydrationRepository
import de.felixneumann.hydr8m8.data.SettingsRepository
import de.felixneumann.hydr8m8.domain.DayClock
import de.felixneumann.hydr8m8.domain.History
import de.felixneumann.hydr8m8.domain.Profile
import de.felixneumann.hydr8m8.domain.Profiles
import de.felixneumann.hydr8m8.domain.ReminderInput
import de.felixneumann.hydr8m8.domain.ReminderPlanner
import de.felixneumann.hydr8m8.domain.Surfaces
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/**
 * Owns one reminder alarm per notifying profile and a "tick" at the next day/wake/sleep boundary
 * that refreshes widgets and the progress notification. Reminders of additional profiles are only
 * due while the main profile (the phone owner) is awake, too.
 */
class ReminderScheduler(
    private val context: Context,
    private val repository: HydrationRepository,
    private val settings: SettingsRepository,
) {
    private val alarms = context.getSystemService(AlarmManager::class.java)

    suspend fun nextReminderAt(
        profile: Profile,
        history: History? = null,
        main: Profile? = null,
    ): Instant? {
        if (!profile.notifies) return null
        val h = history ?: repository.historyNow(profile.id)
        val runtime = repository.runtime(profile.id)
        val today = h.todaySummary
        val guard = if (profile.isMain) null else (main ?: repository.mainProfile()).settings.schedule
        return ReminderPlanner.nextReminderAt(
            ReminderInput(
                now = repository.now(),
                logicalDate = h.today,
                intakeMl = today.waterMl,
                goalMl = today.goalMl,
                lastEntryAt = repository.lastEntryAt(profile.id),
                lastReminderAt = runtime.lastReminderAt,
                snoozedUntil = runtime.snoozedUntil,
            ),
            profile.settings.schedule,
            profile.settings.reminders,
            ZoneId.systemDefault(),
            guard,
        )
    }

    /** Re-plans the reminders of all profiles; [histories] may hold already computed histories. */
    suspend fun reschedule(
        profiles: List<Profile>? = null,
        histories: Map<Long, History> = emptyMap(),
    ) {
        val all = profiles ?: repository.profilesNow()
        val main = all.firstOrNull { it.isMain } ?: repository.mainProfile()
        all.forEach { p ->
            val h = histories[p.id] ?: repository.historyNow(p.id)
            val next = nextReminderAt(p, h, main)
            val intent = reminderIntent(p.id)
            if (next == null) alarms.cancel(intent) else setAlarm(next, intent)
            if (h.todaySummary.reached || !p.notifies) Notifications.cancelReminder(context, p.id)
        }
        setAlarm(nextBoundary(all), pending(ACTION_TICK))
    }

    /** Stops the reminders of a deleted profile. */
    fun cancel(profileId: Long) {
        alarms.cancel(reminderIntent(profileId))
        Notifications.cancelAll(context, profileId)
    }

    /** Next moment where day-dependent UI must refresh: wake, sleep or logical day start of any profile. */
    private suspend fun nextBoundary(profiles: List<Profile>): Instant {
        val s = settings.current()
        val zone = ZoneId.systemDefault()
        val now = repository.now()
        val clock = DayClock(zone, s.dayStart)
        val today = clock.logicalDate(now)
        val schedules = profiles.filter { it.selectable }.map { it.settings.schedule }.distinct()
        val candidates =
            (-1L..1L).flatMap { offset ->
                val date = today.plusDays(offset)
                schedules.flatMap { schedule ->
                    val window = schedule.windowFor(date, zone)
                    listOf(window.start, window.end)
                } + clock.startOf(date)
            }
        return candidates.filter { it.isAfter(now) }.min().plusSeconds(1)
    }

    private fun setAlarm(
        at: Instant,
        intent: PendingIntent,
    ) {
        if (alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), intent)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), intent)
        }
    }

    /**
     * The main profile keeps the alarm identity of the single-person app (so an alarm set before
     * the update is replaced, not duplicated); additional profiles get one distinct alarm each.
     */
    private fun reminderIntent(profileId: Long): PendingIntent {
        if (profileId == Profiles.MAIN_ID) return pending(ACTION_REMINDER)
        return PendingIntent.getBroadcast(
            context,
            ACTION_REMINDER.hashCode() + profileId.toInt(),
            Intent(context, AlarmReceiver::class.java)
                .setAction(ACTION_REMINDER)
                .setData(Uri.parse("hydr8m8://reminder/$profileId"))
                .putExtra(Notifications.EXTRA_PROFILE_ID, profileId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun pending(action: String): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            action.hashCode(),
            Intent(context, AlarmReceiver::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    companion object {
        const val ACTION_REMINDER = "de.felixneumann.hydr8m8.REMINDER"
        const val ACTION_TICK = "de.felixneumann.hydr8m8.TICK"
    }
}

/** Receives reminder/tick alarms and system events (boot, time change, app update). */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val pending = goAsync()
        val c = context.container
        val profileId = intent.getLongExtra(Notifications.EXTRA_PROFILE_ID, Profiles.MAIN_ID)
        CoroutineScope(Dispatchers.Default).launch {
            try {
                c.repository.ensureSeeded()
                if (intent.action == ReminderScheduler.ACTION_REMINDER) maybeRemind(context, profileId)
                c.actions.refreshAll()
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun maybeRemind(
        context: Context,
        profileId: Long,
    ) {
        val c = context.container
        val profile = c.repository.profile(profileId) ?: return
        if (!profile.notifies) return
        val main = c.repository.mainProfile()
        val history = c.repository.historyNow(profileId)
        val due = c.reminderScheduler.nextReminderAt(profile, history, main) ?: return
        val now = c.repository.now()
        if (due.isAfter(now.plusSeconds(TOLERANCE_SECONDS))) return // stale alarm, refresh reschedules
        c.repository.setLastReminderAt(profileId, now)
        c.repository.setSnoozedUntil(profileId, null)
        if (profile.settings.reminders.respectDoNotDisturb && isDoNotDisturbActive(context)) return
        val zone = ZoneId.systemDefault()
        if (!profile.settings.schedule.isAwake(now, zone)) return
        if (!profile.isMain && !main.settings.schedule.isAwake(now, zone)) return
        Notifications.postReminder(
            context,
            profile,
            history,
            c.repository.lastEntryAt(profileId),
            now,
            c.repository.surfaceNow(Surfaces.NOTIFICATION),
        )
    }

    private fun isDoNotDisturbActive(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java).currentInterruptionFilter !=
            NotificationManager.INTERRUPTION_FILTER_ALL

    private companion object {
        const val TOLERANCE_SECONDS = 60L
    }
}
