package de.felixneumann.hydr8m8

import de.felixneumann.hydr8m8.data.backup.BackupFile
import de.felixneumann.hydr8m8.domain.DrinkIcon
import de.felixneumann.hydr8m8.domain.DrinkKind
import de.felixneumann.hydr8m8.domain.Entry
import de.felixneumann.hydr8m8.domain.History
import de.felixneumann.hydr8m8.domain.Milestone
import de.felixneumann.hydr8m8.domain.Milestones
import de.felixneumann.hydr8m8.domain.Profile
import de.felixneumann.hydr8m8.domain.Profiles
import de.felixneumann.hydr8m8.domain.TimeSpread
import de.felixneumann.hydr8m8.domain.UndoResult
import de.felixneumann.hydr8m8.notifications.Notifications
import de.felixneumann.hydr8m8.widget.WidgetUpdater
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant

/** What a logging action changed, so the UI can pick the right sound / message. */
data class LogResult(
    val entry: Entry,
    val goalJustReached: Boolean,
    val newMilestone: Milestone?,
    val history: History,
    /** More than one when an amount was spread over a period; [entry] is then the last portion. */
    val count: Int = 1,
    val totalMl: Int = entry.volumeMl,
)

/** Fresh state of every profile after a refresh. */
data class RefreshResult(
    val histories: Map<Long, History>,
    /** Milestones newly reached by this refresh, per profile. */
    val milestones: Map<Long, Milestone>,
)

/**
 * Single entry point for every data change (app, widget, shortcut, notification). Each change is
 * followed by [refreshAll], which keeps reminders, widgets, shortcuts, the progress notification
 * and milestone notifications of all profiles in sync.
 */
class HydrationActions(
    private val c: AppContainer,
) {
    private val refreshMutex = Mutex()

    suspend fun logPreset(
        profileId: Long,
        presetId: Long,
    ): LogResult? {
        val preset = c.repository.preset(presetId) ?: return null
        if (c.repository.profile(profileId) == null) return null
        return log(profileId, preset.kind, preset.volumeMl, preset.abvPercent, preset.icon)
    }

    suspend fun log(
        profileId: Long,
        kind: DrinkKind,
        volumeMl: Int,
        abvPercent: Double?,
        icon: DrinkIcon,
        at: Instant = c.repository.now(),
    ): LogResult {
        val before = c.repository.historyNow(profileId)
        val entry = c.repository.log(profileId, kind, volumeMl, abvPercent, icon, at)
        c.repository.setSnoozedUntil(profileId, null)
        val refresh = refreshAll()
        val after = refresh.histories[profileId] ?: c.repository.historyNow(profileId)
        val date = (c.repository.dayClock()).logicalDate(at)
        val goalJustReached = !before.day(date).reached && after.day(date).reached
        return LogResult(entry, goalJustReached, refresh.milestones[profileId], after)
    }

    /** Logs [totalMl] spread over [start]..[end], one portion every [stepMinutes]. */
    suspend fun logSpread(
        profileId: Long,
        kind: DrinkKind,
        totalMl: Int,
        abvPercent: Double?,
        icon: DrinkIcon,
        start: Instant,
        end: Instant,
        stepMinutes: Int,
    ): LogResult {
        val before = c.repository.historyNow(profileId)
        val portions = TimeSpread.split(totalMl, start, end, stepMinutes)
        val entries = c.repository.logSpread(profileId, kind, abvPercent, icon, portions)
        c.repository.setSnoozedUntil(profileId, null)
        val refresh = refreshAll()
        val after = refresh.histories[profileId] ?: c.repository.historyNow(profileId)
        val date = c.repository.dayClock().logicalDate(entries.last().at)
        val goalJustReached = !before.day(date).reached && after.day(date).reached
        return LogResult(entries.last(), goalJustReached, refresh.milestones[profileId], after, entries.size, totalMl)
    }

    suspend fun updateEntry(entry: Entry) {
        c.repository.updateEntry(entry)
        refreshAll()
    }

    suspend fun deleteEntry(id: Long) {
        c.repository.deleteEntry(id)
        refreshAll()
    }

    /** Undoes the last entry of [profileId], or of any profile when null. */
    suspend fun undoLast(profileId: Long? = null): UndoResult? {
        val removed = c.repository.undoLast(profileId)
        if (removed != null) refreshAll()
        return removed
    }

    suspend fun snoozeReminder(profileId: Long) {
        val profile = c.repository.profile(profileId) ?: return
        val minutes = profile.settings.reminders.snoozeMinutes
        c.repository.setSnoozedUntil(profileId, c.repository.now().plusSeconds(minutes * SECONDS_PER_MINUTE))
        Notifications.cancelReminder(c.appContext, profileId)
        c.reminderScheduler.reschedule()
    }

    suspend fun exportBackup(): BackupFile = c.repository.exportBackup(BuildConfig.VERSION_NAME)

    /** Replaces all data with [file] and brings every surface (reminders, widgets, notifications) up to date. */
    suspend fun restoreBackup(file: BackupFile) {
        c.repository.restoreBackup(file)
        refreshAll()
    }

    suspend fun deleteProfile(profileId: Long) {
        if (profileId == Profiles.MAIN_ID) return
        c.repository.deleteProfile(profileId)
        c.reminderScheduler.cancel(profileId)
        refreshAll()
    }

    /**
     * Brings every derived surface up to date and returns the fresh histories plus milestones that
     * were newly reached (and notified, where the profile has notifications on) by this refresh.
     */
    suspend fun refreshAll(): RefreshResult =
        refreshMutex.withLock {
            val profiles = c.repository.profilesNow()
            val main = profiles.firstOrNull { it.isMain } ?: c.repository.mainProfile()
            val settings = c.settings.current()
            val histories = (profiles.ifEmpty { listOf(main) }).associate { it.id to c.repository.historyNow(it.id) }
            val mainHistory = histories.getValue(main.id)

            Notifications.syncProfileChannels(c.appContext, profiles)
            val milestones =
                profiles.mapNotNull { p -> checkMilestone(p, histories.getValue(p.id))?.let { p.id to it } }.toMap()
            c.reminderScheduler.reschedule(profiles, histories)
            val extras = Profiles.notifyingExtras(profiles).map { it to histories.getValue(it.id) }
            c.progressNotifier.update(main, mainHistory, extras, settings)
            c.shortcuts.publish(c.repository, profiles)
            WidgetUpdater.updateAll(c.appContext)
            c.weather.fetchIfNeeded(mainHistory.today)
            c.cloudBackup.requestWrite()
            RefreshResult(histories, milestones)
        }

    /**
     * Remembers newly reached milestones for every profile, but only notifies profiles that have
     * notifications on – so switching them on later does not replay old milestones.
     */
    private suspend fun checkMilestone(
        profile: Profile,
        history: History,
    ): Milestone? {
        val streak = history.streak
        val lastCovered = if (streak.todayCounted) history.today else history.today.minusDays(1)
        val milestone = Milestones.highestReached(streak.currentStart, streak.currentDays, lastCovered) ?: return null
        val runtime = c.repository.runtime(profile.id)
        if (milestone.key == runtime.lastMilestoneKey) return null
        c.repository.setLastMilestoneKey(profile.id, milestone.key)
        if (profile.notifies) Notifications.postMilestone(c.appContext, profile, milestone, history)
        return milestone
    }

    private companion object {
        const val SECONDS_PER_MINUTE = 60L
    }
}
