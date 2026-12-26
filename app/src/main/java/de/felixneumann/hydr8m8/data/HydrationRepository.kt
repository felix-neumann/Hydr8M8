package de.felixneumann.hydr8m8.data

import androidx.room.withTransaction
import de.felixneumann.hydr8m8.data.backup.BackupFile
import de.felixneumann.hydr8m8.data.backup.BackupRuntime
import de.felixneumann.hydr8m8.data.backup.BackupSettings
import de.felixneumann.hydr8m8.data.db.AppDatabase
import de.felixneumann.hydr8m8.data.db.EntryEntity
import de.felixneumann.hydr8m8.data.db.GoalChangeEntity
import de.felixneumann.hydr8m8.data.db.PresetEntity
import de.felixneumann.hydr8m8.data.db.ProfileEntity
import de.felixneumann.hydr8m8.data.db.ProfileRuntimeEntity
import de.felixneumann.hydr8m8.data.db.WeatherEntity
import de.felixneumann.hydr8m8.data.db.WidgetConfigEntity
import de.felixneumann.hydr8m8.domain.BodyBuild
import de.felixneumann.hydr8m8.domain.BodyProfile
import de.felixneumann.hydr8m8.domain.BuiltInPresets
import de.felixneumann.hydr8m8.domain.DayClock
import de.felixneumann.hydr8m8.domain.DrinkIcon
import de.felixneumann.hydr8m8.domain.DrinkKind
import de.felixneumann.hydr8m8.domain.Entry
import de.felixneumann.hydr8m8.domain.GoalChange
import de.felixneumann.hydr8m8.domain.History
import de.felixneumann.hydr8m8.domain.Preset
import de.felixneumann.hydr8m8.domain.Profile
import de.felixneumann.hydr8m8.domain.ProfileColor
import de.felixneumann.hydr8m8.domain.ProfileSettings
import de.felixneumann.hydr8m8.domain.Profiles
import de.felixneumann.hydr8m8.domain.ReminderSettings
import de.felixneumann.hydr8m8.domain.Sex
import de.felixneumann.hydr8m8.domain.SpreadPortion
import de.felixneumann.hydr8m8.domain.Surfaces
import de.felixneumann.hydr8m8.domain.UndoResult
import de.felixneumann.hydr8m8.domain.WakeSchedule
import de.felixneumann.hydr8m8.domain.WakeWindow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** Per-widget appearance; the preset buttons live in the surface table under `widget:<id>`. */
data class WidgetConfig(
    val appWidgetId: Int,
    val showMate: Boolean = true,
    val showInfo: Boolean = true,
    val showUndo: Boolean = false,
    val tapPresetId: Long? = null,
    val background: WidgetBackground = WidgetBackground.DARK,
    val opacityPercent: Int = 90,
    /** Profile the widget shows and logs for. May point to a deleted profile (hint state). */
    val profileId: Long = Profiles.MAIN_ID,
)

enum class WidgetBackground { DARK, LIGHT, TRANSPARENT }

/** One launcher shortcut: a preset logged for a profile. */
data class ShortcutSlot(
    val preset: Preset,
    val profileId: Long,
)

class HydrationRepository(
    private val db: AppDatabase,
    private val settings: SettingsRepository,
    private val clock: Clock = Clock.systemDefaultZone(),
) {
    private val seedMutex = Mutex()

    fun now(): Instant = clock.instant()

    suspend fun dayClock(): DayClock = DayClock(clock.zone, settings.current().dayStart)

    // ---------------------------------------------------------------- seeding

    /**
     * Creates the built-in preset library and default surface selections on first launch, and the
     * main profile (from the settings of the single-person app) on first launch after the update.
     */
    suspend fun ensureSeeded() =
        seedMutex.withLock {
            ensureMainProfile()
            if (db.presets().count() > 0) return@withLock
            val idsByKey =
                BuiltInPresets.all.mapIndexed { index, t ->
                    t.key to
                        db.presets().insert(
                            PresetEntity(
                                kind = t.icon.kind.name,
                                volumeMl = t.volumeMl,
                                abvPercent = t.abvPercent,
                                icon = t.icon.name,
                                builtInKey = t.key,
                                hidden = false,
                                sortOrder = index,
                            ),
                        )
                }.toMap()
            db.surfaces().replace(Surfaces.HOME, BuiltInPresets.defaultHome.mapNotNull(idsByKey::get))
            db.surfaces().replace(Surfaces.SHORTCUTS, BuiltInPresets.defaultShortcuts.mapNotNull(idsByKey::get))
            db.surfaces().replace(Surfaces.NOTIFICATION, BuiltInPresets.defaultNotification.mapNotNull(idsByKey::get))
        }

    private suspend fun ensureMainProfile() {
        if (db.profiles().byId(Profiles.MAIN_ID) != null) return
        val legacy = settings.legacyMainProfile()
        db.profiles().insert(
            Profile(Profiles.MAIN_ID, name = null, color = ProfileColor.BLUE, settings = legacy.settings).toEntity(),
        )
        db.profileRuntime().upsert(legacy.runtime.toEntity(Profiles.MAIN_ID))
    }

    // ---------------------------------------------------------------- backup

    /** Everything worth keeping as one file; widget layouts and the language are device specific. */
    suspend fun exportBackup(appVersion: String): BackupFile {
        val profiles = db.profiles().all()
        return BackupFile(
            appVersion = appVersion,
            exportedAtMillis = now().toEpochMilli(),
            settings = BackupSettings.of(settings.current()),
            profiles = profiles,
            runtime = db.profileRuntime().all().map { BackupRuntime(it.profileId, it.lastMilestoneKey) },
            presets = db.presets().all(),
            surfaces = db.surfaces().all().filterNot { it.surface.startsWith(Surfaces.WIDGET_PREFIX) },
            goalChanges = profiles.flatMap { db.goals().allFor(it.id) },
            entries = profiles.flatMap { db.entries().allFor(it.id) },
            weather = db.weather().all(),
        )
    }

    /**
     * Replaces all data with [file] (already checked by [BackupCodec]) in one transaction. Widgets that
     * exist on this device are kept; what they point to is dropped if the backup does not have it.
     */
    suspend fun restoreBackup(file: BackupFile) {
        val presetIds = file.presets.map { it.id }.toSet()
        val profileIds = file.profiles.map { it.id }.toSet()
        val keptWidgetSlots = db.surfaces().all().filter { it.surface.startsWith(Surfaces.WIDGET_PREFIX) }
        val milestones = file.runtime.associate { it.profileId to it.lastMilestoneKey }
        val nowMillis = now().toEpochMilli()
        db.withTransaction {
            db.entries().deleteAll()
            db.surfaces().deleteAll()
            db.goals().deleteAll()
            db.weather().deleteAll()
            db.presets().deleteAll()
            db.profileRuntime().deleteAll()
            db.profiles().deleteAll()

            file.profiles.forEach { db.profiles().insert(it) }
            // Reminders start counting now, so a restore does not fire one immediately.
            file.profiles.forEach {
                db.profileRuntime().upsert(ProfileRuntimeEntity(it.id, nowMillis, null, milestones[it.id]))
            }
            db.presets().insertAll(file.presets)
            db.surfaces().insertAll(file.surfaces + keptWidgetSlots.filter { it.presetId in presetIds })
            file.goalChanges.forEach { db.goals().upsert(it) }
            db.entries().insertAll(file.entries)
            file.weather.forEach { db.weather().upsert(it) }
            db.widgetConfigs().all().filter { it.tapPresetId != null && it.tapPresetId !in presetIds }.forEach {
                db.widgetConfigs().upsert(it.copy(tapPresetId = null))
            }
        }
        settings.update { current ->
            file.settings.applyTo(current).let {
                if (it.lastSelectedProfileId in profileIds) it else it.copy(lastSelectedProfileId = Profiles.MAIN_ID)
            }
        }
    }

    // ---------------------------------------------------------------- profiles

    /** All profiles, main profile first. */
    val profiles: Flow<List<Profile>> =
        db.profiles().observeAll().map { list -> Profiles.sorted(list.map { it.toDomain() }) }

    suspend fun profilesNow(): List<Profile> = Profiles.sorted(db.profiles().all().map { it.toDomain() })

    suspend fun profile(id: Long): Profile? = db.profiles().byId(id)?.toDomain()

    /** The main profile; falls back to defaults until [ensureSeeded] has run. */
    suspend fun mainProfile(): Profile =
        profile(Profiles.MAIN_ID) ?: Profile(Profiles.MAIN_ID, null, ProfileColor.BLUE)

    fun profileFlow(id: Long): Flow<Profile?> =
        profiles.map { all ->
            all.firstOrNull { it.id == id }
        }.distinctUntilChanged()

    /** Adds a profile (at the end) and starts its goal history today. Returns the new id. */
    suspend fun createProfile(draft: Profile): Long {
        val order = (db.profiles().all().maxOfOrNull { it.sortOrder } ?: 0) + 1
        val id = db.profiles().insert(draft.copy(id = 0, sortOrder = order).toEntity())
        setBaseGoal(id, draft.settings.defaultGoalMl)
        if (draft.notifies) setLastReminderAt(id, now())
        return id
    }

    suspend fun updateProfile(profile: Profile) {
        val before = profile(profile.id)
        db.profiles().update(profile.toEntity())
        // Switching notifications on should not fire a reminder right away: start counting now.
        if (before != null && !before.notifies && profile.notifies) setLastReminderAt(profile.id, now())
    }

    suspend fun updateProfileSettings(
        id: Long,
        transform: (ProfileSettings) -> ProfileSettings,
    ) {
        val p = profile(id) ?: return
        updateProfile(p.copy(settings = transform(p.settings)))
    }

    /** Removes an additional profile with all its data. Widgets keep pointing to it (hint state). */
    suspend fun deleteProfile(id: Long) {
        if (id == Profiles.MAIN_ID) return
        db.entries().deleteFor(id)
        db.goals().deleteFor(id)
        db.profileRuntime().delete(id)
        db.surfaces().removeProfile(id)
        db.profiles().delete(id)
    }

    // ---------------------------------------------------------------- runtime

    suspend fun runtime(profileId: Long): ProfileRuntime =
        db.profileRuntime().byId(profileId)?.toDomain() ?: ProfileRuntime()

    val runtimes: Flow<Map<Long, ProfileRuntime>> =
        db.profileRuntime().observeAll().map { list -> list.associate { it.profileId to it.toDomain() } }

    private suspend fun editRuntime(
        profileId: Long,
        transform: (ProfileRuntime) -> ProfileRuntime,
    ) {
        db.profileRuntime().upsert(transform(runtime(profileId)).toEntity(profileId))
    }

    suspend fun setLastReminderAt(
        profileId: Long,
        at: Instant,
    ) = editRuntime(profileId) { it.copy(lastReminderAt = at) }

    suspend fun setSnoozedUntil(
        profileId: Long,
        at: Instant?,
    ) = editRuntime(profileId) { it.copy(snoozedUntil = at) }

    suspend fun setLastMilestoneKey(
        profileId: Long,
        key: String,
    ) = editRuntime(profileId) { it.copy(lastMilestoneKey = key) }

    // ---------------------------------------------------------------- presets

    val presets: Flow<List<Preset>> = db.presets().observeAll().map { list -> list.map { it.toDomain() } }

    suspend fun allPresets(): List<Preset> = db.presets().all().map { it.toDomain() }

    suspend fun preset(id: Long): Preset? = db.presets().byId(id)?.toDomain()

    suspend fun savePreset(preset: Preset): Long =
        if (preset.id == 0L) {
            val order = (db.presets().all().maxOfOrNull { it.sortOrder } ?: 0) + 1
            db.presets().insert(preset.copy(sortOrder = order).toEntity())
        } else {
            db.presets().update(preset.toEntity())
            preset.id
        }

    suspend fun deletePreset(preset: Preset) {
        if (preset.isBuiltIn) return
        db.surfaces().removePreset(preset.id)
        db.presets().deleteCustom(preset.id)
    }

    /** Presets selected for a surface, in order, skipping hidden ones. */
    fun surface(surface: String): Flow<List<Preset>> =
        combine(db.surfaces().observeAll(), presets) { slots, all ->
            val byId = all.associateBy { it.id }
            slots.filter { it.surface == surface }.mapNotNull { byId[it.presetId] }.filterNot { it.hidden }
        }

    suspend fun surfaceNow(surface: String): List<Preset> {
        val byId = allPresets().associateBy { it.id }
        return db.surfaces().slots(surface).mapNotNull { byId[it.presetId] }.filterNot { it.hidden }
    }

    suspend fun setSurface(
        surface: String,
        presetIds: List<Long>,
    ) {
        db.surfaces().replace(surface, presetIds.distinct().take(Surfaces.maxFor(surface)))
    }

    /** Launcher shortcuts with the profile each one logs for (skipping hidden presets). */
    val shortcutSlots: Flow<List<ShortcutSlot>> =
        combine(db.surfaces().observeAll(), presets) { slots, all ->
            val byId = all.associateBy { it.id }
            slots
                .filter { it.surface == Surfaces.SHORTCUTS }
                .mapNotNull { s -> byId[s.presetId]?.takeUnless { it.hidden }?.let { ShortcutSlot(it, s.profileId) } }
        }

    suspend fun shortcutSlotsNow(): List<ShortcutSlot> {
        val byId = allPresets().associateBy { it.id }
        return db.surfaces().slots(Surfaces.SHORTCUTS).mapNotNull { s ->
            byId[s.presetId]?.takeUnless { it.hidden }?.let { ShortcutSlot(it, s.profileId) }
        }
    }

    /** Sets the launcher shortcuts as (presetId, profileId) pairs; the same preset may appear per profile. */
    suspend fun setShortcutSlots(slots: List<Pair<Long, Long>>) {
        db.surfaces().replaceSlots(Surfaces.SHORTCUTS, slots.distinct().take(Surfaces.MAX_SHORTCUTS))
    }

    // ---------------------------------------------------------------- entries

    suspend fun log(
        profileId: Long,
        kind: DrinkKind,
        volumeMl: Int,
        abvPercent: Double?,
        icon: DrinkIcon,
        at: Instant = now(),
    ): Entry {
        val entity =
            EntryEntity(
                atMillis = at.toEpochMilli(),
                kind = kind.name,
                volumeMl = volumeMl,
                abvPercent = if (kind == DrinkKind.ALCOHOL) abvPercent else null,
                icon = icon.name,
                createdAtMillis = now().toEpochMilli(),
                profileId = profileId,
            )
        val id = db.entries().insert(entity)
        return entity.copy(id = id).toDomain()
    }

    /** Logs one amount that was spread over a period. All portions share one creation time, so undo removes them together. */
    suspend fun logSpread(
        profileId: Long,
        kind: DrinkKind,
        abvPercent: Double?,
        icon: DrinkIcon,
        portions: List<SpreadPortion>,
    ): List<Entry> {
        val createdAt = now().toEpochMilli()
        return portions.map { portion ->
            val entity =
                EntryEntity(
                    atMillis = portion.at.toEpochMilli(),
                    kind = kind.name,
                    volumeMl = portion.volumeMl,
                    abvPercent = if (kind == DrinkKind.ALCOHOL) abvPercent else null,
                    icon = icon.name,
                    createdAtMillis = createdAt,
                    profileId = profileId,
                )
            entity.copy(id = db.entries().insert(entity)).toDomain()
        }
    }

    suspend fun updateEntry(entry: Entry) {
        db.entries().update(entry.toEntity())
    }

    suspend fun deleteEntry(id: Long) {
        db.entries().delete(id)
    }

    /**
     * Removes the most recently created entry if it is at most 24 h old – of [profileId], or of any
     * profile when null (launcher shortcut).
     */
    suspend fun undoLast(profileId: Long? = null): UndoResult? {
        val since = now().minus(UNDO_WINDOW).toEpochMilli()
        val last =
            (
                if (profileId ==
                    null
                ) {
                    db.entries().lastCreatedSince(since)
                } else {
                    db.entries().lastCreatedSince(profileId, since)
                }
            )
                ?: return null
        val group = db.entries().createdTogether(last.profileId, last.createdAtMillis)
        db.entries().deleteCreatedTogether(last.profileId, last.createdAtMillis)
        return UndoResult(last.toDomain(), group.size, group.sumOf { it.volumeMl })
    }

    suspend fun lastEntryAt(profileId: Long): Instant? =
        db.entries().lastEntryAt(profileId, now().toEpochMilli())?.let(Instant::ofEpochMilli)

    // ---------------------------------------------------------------- goal & weather

    /** Sets the base goal of a profile from [from] (default: today) onwards; past days keep their goal. */
    suspend fun setBaseGoal(
        profileId: Long,
        goalMl: Int,
        from: LocalDate? = null,
    ) {
        val date = from ?: dayClock().logicalDate(now())
        db.goals().upsert(GoalChangeEntity(profileId, date.toEpochDay(), goalMl))
        updateProfileSettings(profileId) { it.copy(defaultGoalMl = goalMl) }
    }

    suspend fun weatherFor(date: LocalDate): WeatherEntity? = db.weather().byDay(date.toEpochDay())

    suspend fun saveWeather(
        date: LocalDate,
        maxTempC: Double,
        bonusMl: Int,
    ) {
        db.weather().upsert(WeatherEntity(date.toEpochDay(), maxTempC, bonusMl))
    }

    // ---------------------------------------------------------------- history

    /** Ticks every minute so that "today" and time-based state stay current in the UI. */
    private val minuteTicker: Flow<Instant> =
        flow {
            while (true) {
                emit(now())
                delay(TICK)
            }
        }

    fun history(profileId: Long): Flow<History> {
        val data =
            combine(
                db.entries().observeFor(profileId),
                db.goals().observeFor(profileId),
                db.weather().observeAll(),
            ) { entries, goals, weather -> Triple(entries, goals, weather) }
        val goalFallback = profileFlow(profileId).map { it?.settings?.defaultGoalMl ?: ProfileSettings.DEFAULT_GOAL_ML }
        return combine(data, settings.settings, goalFallback, minuteTicker) {
            (entries, goals, weather),
            s,
            fallback,
            now,
            ->
            buildHistory(entries, goals, weather, s, fallback, now)
        }
    }

    suspend fun historyNow(profileId: Long): History =
        buildHistory(
            db.entries().allFor(profileId),
            db.goals().allFor(profileId),
            db.weather().all(),
            settings.current(),
            profile(profileId)?.settings?.defaultGoalMl ?: ProfileSettings.DEFAULT_GOAL_ML,
            now(),
        )

    private fun buildHistory(
        entries: List<EntryEntity>,
        goals: List<GoalChangeEntity>,
        weather: List<WeatherEntity>,
        s: AppSettings,
        fallbackGoalMl: Int,
        now: Instant,
    ): History {
        val dayClock = DayClock(clock.zone, s.dayStart)
        return History(
            clock = dayClock,
            entries = entries.map { it.toDomain() },
            goalChanges = goals.map { GoalChange(LocalDate.ofEpochDay(it.effectiveFromEpochDay), it.goalMl) },
            weatherBonus = weather.associate { LocalDate.ofEpochDay(it.epochDay) to it.bonusMl },
            fallbackGoalMl = fallbackGoalMl,
            today = dayClock.logicalDate(now),
        )
    }

    // ---------------------------------------------------------------- widgets

    suspend fun widgetConfig(appWidgetId: Int): WidgetConfig =
        db.widgetConfigs().byId(appWidgetId)?.toDomain() ?: WidgetConfig(appWidgetId)

    fun widgetConfigFlow(appWidgetId: Int): Flow<WidgetConfig> =
        db.widgetConfigs().observeAll().map { all ->
            all.firstOrNull { it.appWidgetId == appWidgetId }?.toDomain() ?: WidgetConfig(appWidgetId)
        }

    suspend fun saveWidgetConfig(config: WidgetConfig) {
        db.widgetConfigs().upsert(config.toEntity())
    }

    suspend fun deleteWidget(appWidgetId: Int) {
        db.widgetConfigs().delete(appWidgetId)
        db.surfaces().clear(Surfaces.widget(appWidgetId))
    }

    /** Gives a freshly placed widget the default buttons if it has none yet. */
    suspend fun ensureWidgetDefaults(appWidgetId: Int) {
        val key = Surfaces.widget(appWidgetId)
        if (db.surfaces().slots(key).isNotEmpty()) return
        val byKey = allPresets().filter { it.builtInKey != null }.associateBy { it.builtInKey }
        setSurface(key, BuiltInPresets.defaultWidget.mapNotNull { byKey[it]?.id })
    }

    companion object {
        val UNDO_WINDOW: Duration = Duration.ofHours(24)
        private const val TICK = 60_000L
    }
}

// -------------------------------------------------------------------- mapping

private fun PresetEntity.toDomain() =
    Preset(
        id = id,
        kind = DrinkKind.valueOf(kind),
        volumeMl = volumeMl,
        abvPercent = abvPercent,
        icon = DrinkIcon.valueOf(icon),
        builtInKey = builtInKey,
        hidden = hidden,
        sortOrder = sortOrder,
        name = name,
    )

private fun Preset.toEntity() =
    PresetEntity(
        id = id,
        kind = kind.name,
        volumeMl = volumeMl,
        abvPercent = if (kind == DrinkKind.ALCOHOL) abvPercent else null,
        icon = icon.name,
        builtInKey = builtInKey,
        hidden = hidden,
        sortOrder = sortOrder,
        name = name?.trim()?.take(Preset.MAX_NAME_LENGTH)?.ifBlank { null },
    )

private fun EntryEntity.toDomain() =
    Entry(
        id = id,
        at = Instant.ofEpochMilli(atMillis),
        kind = DrinkKind.valueOf(kind),
        volumeMl = volumeMl,
        abvPercent = abvPercent,
        icon = DrinkIcon.valueOf(icon),
        createdAt = Instant.ofEpochMilli(createdAtMillis),
        profileId = profileId,
    )

private fun Entry.toEntity() =
    EntryEntity(
        id = id,
        atMillis = at.toEpochMilli(),
        kind = kind.name,
        volumeMl = volumeMl,
        abvPercent = if (kind == DrinkKind.ALCOHOL) abvPercent else null,
        icon = icon.name,
        createdAtMillis = createdAt.toEpochMilli(),
        profileId = profileId,
    )

private fun WidgetConfigEntity.toDomain() =
    WidgetConfig(
        appWidgetId = appWidgetId,
        showMate = showMate,
        showInfo = showInfo,
        showUndo = showUndo,
        tapPresetId = tapPresetId,
        background = WidgetBackground.valueOf(background),
        opacityPercent = opacityPercent,
        profileId = profileId,
    )

private fun WidgetConfig.toEntity() =
    WidgetConfigEntity(
        appWidgetId = appWidgetId,
        showMate = showMate,
        showInfo = showInfo,
        showUndo = showUndo,
        tapPresetId = tapPresetId,
        background = background.name,
        opacityPercent = opacityPercent,
        profileId = profileId,
    )

private fun ProfileEntity.toDomain(): Profile {
    val sex = bodySex
    val age = bodyAgeYears
    val height = bodyHeightCm
    val weight = bodyWeightKg
    val build = bodyBuild
    val body =
        if (sex != null && age != null && height != null && weight != null && build != null) {
            runCatching { BodyProfile(Sex.valueOf(sex), age, height, weight, BodyBuild.valueOf(build)) }.getOrNull()
        } else {
            null
        }
    return Profile(
        id = id,
        name = name,
        color = runCatching { ProfileColor.valueOf(color) }.getOrDefault(ProfileColor.MINT),
        active = active,
        notificationsEnabled = notificationsEnabled,
        sortOrder = sortOrder,
        settings =
            ProfileSettings(
                defaultGoalMl = defaultGoalMl,
                schedule =
                    WakeSchedule(
                        weekday = WakeWindow(minutesToTime(weekdayWakeMinutes), minutesToTime(weekdaySleepMinutes)),
                        weekend = WakeWindow(minutesToTime(weekendWakeMinutes), minutesToTime(weekendSleepMinutes)),
                    ),
                reminders =
                    ReminderSettings(
                        enabled = remindersEnabled,
                        intervalMinutes = reminderIntervalMinutes,
                        halveWhenBehind = halveWhenBehind,
                        behindThresholdPercent = behindThresholdPercent,
                        quietAfterWakeMinutes = quietAfterWakeMinutes,
                        snoozeMinutes = snoozeMinutes,
                        respectDoNotDisturb = respectDoNotDisturb,
                    ),
                bodyProfile = body,
            ),
    )
}

private fun Profile.toEntity(): ProfileEntity {
    val s = settings
    val body = s.bodyProfile
    return ProfileEntity(
        id = id,
        name = name?.let(Profiles::cleanName),
        color = (if (isMain) ProfileColor.BLUE else color).name,
        active = isMain || active,
        notificationsEnabled = notificationsEnabled,
        sortOrder = if (isMain) 0 else sortOrder,
        defaultGoalMl = s.defaultGoalMl,
        weekdayWakeMinutes = s.schedule.weekday.wake.toMinutes(),
        weekdaySleepMinutes = s.schedule.weekday.sleep.toMinutes(),
        weekendWakeMinutes = s.schedule.weekend.wake.toMinutes(),
        weekendSleepMinutes = s.schedule.weekend.sleep.toMinutes(),
        remindersEnabled = s.reminders.enabled,
        reminderIntervalMinutes = s.reminders.intervalMinutes,
        halveWhenBehind = s.reminders.halveWhenBehind,
        behindThresholdPercent = s.reminders.behindThresholdPercent,
        quietAfterWakeMinutes = s.reminders.quietAfterWakeMinutes,
        snoozeMinutes = s.reminders.snoozeMinutes,
        respectDoNotDisturb = s.reminders.respectDoNotDisturb,
        bodySex = body?.sex?.name,
        bodyAgeYears = body?.ageYears,
        bodyHeightCm = body?.heightCm,
        bodyWeightKg = body?.weightKg,
        bodyBuild = body?.build?.name,
    )
}

private fun ProfileRuntimeEntity.toDomain() =
    ProfileRuntime(
        lastReminderAt = lastReminderAtMillis?.let(Instant::ofEpochMilli),
        snoozedUntil = snoozedUntilMillis?.let(Instant::ofEpochMilli),
        lastMilestoneKey = lastMilestoneKey,
    )

private fun ProfileRuntime.toEntity(profileId: Long) =
    ProfileRuntimeEntity(
        profileId = profileId,
        lastReminderAtMillis = lastReminderAt?.toEpochMilli(),
        snoozedUntilMillis = snoozedUntil?.toEpochMilli(),
        lastMilestoneKey = lastMilestoneKey,
    )
