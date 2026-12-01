package de.felixneumann.hydr8m8.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import de.felixneumann.hydr8m8.domain.BodyBuild
import de.felixneumann.hydr8m8.domain.BodyProfile
import de.felixneumann.hydr8m8.domain.DayClock
import de.felixneumann.hydr8m8.domain.ProfileSettings
import de.felixneumann.hydr8m8.domain.Profiles
import de.felixneumann.hydr8m8.domain.ReminderSettings
import de.felixneumann.hydr8m8.domain.Sex
import de.felixneumann.hydr8m8.domain.WakeSchedule
import de.felixneumann.hydr8m8.domain.WakeWindow
import de.felixneumann.hydr8m8.domain.WeatherRules
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalTime

/** App-wide settings. Per-person settings (goal, wake times, reminders) live in the profiles. */
data class AppSettings(
    val onboardingDone: Boolean = false,
    val dayStart: LocalTime = DayClock.DEFAULT_DAY_START,
    val weather: WeatherRules = WeatherRules(),
    val liveUpdateEnabled: Boolean = true,
    val soundsEnabled: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val autoUpdateCheck: Boolean = true,
    /** Show the progress Live Update on the lock screen (otherwise only after unlocking). */
    val progressOnLockScreen: Boolean = true,
    /** Reopen the app in the last selected profile instead of the main profile. */
    val rememberSelectedProfile: Boolean = false,
    val lastSelectedProfileId: Long = Profiles.MAIN_ID,
)

/** App design: follow the system or force light/dark. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Reminder/milestone bookkeeping of one profile. */
data class ProfileRuntime(
    val lastReminderAt: Instant? = null,
    val snoozedUntil: Instant? = null,
    val lastMilestoneKey: String? = null,
)

/** Settings of the single-person app before profiles existed; migrated into the main profile once. */
data class LegacyMainProfile(
    val settings: ProfileSettings,
    val runtime: ProfileRuntime,
)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepository(
    private val context: Context,
) {
    private object Keys {
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val DAY_START = intPreferencesKey("day_start_minutes")
        val WEATHER_ENABLED = booleanPreferencesKey("weather_enabled")
        val WEATHER_WARM_C = doublePreferencesKey("weather_warm_c")
        val WEATHER_WARM_ML = intPreferencesKey("weather_warm_ml")
        val WEATHER_HOT_C = doublePreferencesKey("weather_hot_c")
        val WEATHER_HOT_ML = intPreferencesKey("weather_hot_ml")
        val LIVE_UPDATE = booleanPreferencesKey("live_update_enabled")
        val SOUNDS = booleanPreferencesKey("sounds_enabled")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val AUTO_UPDATE = booleanPreferencesKey("auto_update_check")
        val PROGRESS_LOCK_SCREEN = booleanPreferencesKey("progress_on_lock_screen")
        val REMEMBER_PROFILE = booleanPreferencesKey("remember_selected_profile")
        val LAST_PROFILE = longPreferencesKey("last_selected_profile")

        // Legacy single-person keys, read once to create the main profile.
        val DEFAULT_GOAL = intPreferencesKey("default_goal_ml")
        val WEEKDAY_WAKE = intPreferencesKey("weekday_wake_minutes")
        val WEEKDAY_SLEEP = intPreferencesKey("weekday_sleep_minutes")
        val WEEKEND_WAKE = intPreferencesKey("weekend_wake_minutes")
        val WEEKEND_SLEEP = intPreferencesKey("weekend_sleep_minutes")
        val REMINDERS_ENABLED = booleanPreferencesKey("reminders_enabled")
        val REMINDER_INTERVAL = intPreferencesKey("reminder_interval_minutes")
        val HALVE_WHEN_BEHIND = booleanPreferencesKey("reminder_halve_when_behind")
        val BEHIND_THRESHOLD = intPreferencesKey("reminder_behind_threshold_percent")
        val QUIET_AFTER_WAKE = intPreferencesKey("reminder_quiet_after_wake_minutes")
        val SNOOZE_MINUTES = intPreferencesKey("reminder_snooze_minutes")
        val RESPECT_DND = booleanPreferencesKey("reminder_respect_dnd")
        val PROFILE_SEX = stringPreferencesKey("profile_sex")
        val PROFILE_AGE = intPreferencesKey("profile_age")
        val PROFILE_HEIGHT = intPreferencesKey("profile_height_cm")
        val PROFILE_WEIGHT = intPreferencesKey("profile_weight_kg")
        val PROFILE_BUILD = stringPreferencesKey("profile_build")
        val LAST_REMINDER = longPreferencesKey("last_reminder_at")
        val SNOOZED_UNTIL = longPreferencesKey("snoozed_until")
        val LAST_MILESTONE = stringPreferencesKey("last_milestone_key")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { it.toSettings() }

    suspend fun current(): AppSettings = settings.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { prefs ->
            val s = transform(prefs.toSettings())
            prefs[Keys.ONBOARDING_DONE] = s.onboardingDone
            prefs[Keys.DAY_START] = s.dayStart.toMinutes()
            prefs[Keys.WEATHER_ENABLED] = s.weather.enabled
            prefs[Keys.WEATHER_WARM_C] = s.weather.warmThresholdC
            prefs[Keys.WEATHER_WARM_ML] = s.weather.warmBonusMl
            prefs[Keys.WEATHER_HOT_C] = s.weather.hotThresholdC
            prefs[Keys.WEATHER_HOT_ML] = s.weather.hotBonusMl
            prefs[Keys.LIVE_UPDATE] = s.liveUpdateEnabled
            prefs[Keys.SOUNDS] = s.soundsEnabled
            prefs[Keys.THEME_MODE] = s.themeMode.name
            prefs[Keys.AUTO_UPDATE] = s.autoUpdateCheck
            prefs[Keys.PROGRESS_LOCK_SCREEN] = s.progressOnLockScreen
            prefs[Keys.REMEMBER_PROFILE] = s.rememberSelectedProfile
            prefs[Keys.LAST_PROFILE] = s.lastSelectedProfileId
        }
    }

    suspend fun setLastSelectedProfile(id: Long) {
        context.dataStore.edit { it[Keys.LAST_PROFILE] = id }
    }

    /** Values of the single-person app (or defaults on a fresh install). */
    suspend fun legacyMainProfile(): LegacyMainProfile {
        val p = context.dataStore.data.first()
        val d = ProfileSettings()

        fun time(
            key: Preferences.Key<Int>,
            fallback: LocalTime,
        ) = p[key]?.let(::minutesToTime) ?: fallback
        val settings =
            ProfileSettings(
                defaultGoalMl = p[Keys.DEFAULT_GOAL] ?: d.defaultGoalMl,
                schedule =
                    WakeSchedule(
                        weekday =
                            WakeWindow(
                                time(Keys.WEEKDAY_WAKE, d.schedule.weekday.wake),
                                time(Keys.WEEKDAY_SLEEP, d.schedule.weekday.sleep),
                            ),
                        weekend =
                            WakeWindow(
                                time(Keys.WEEKEND_WAKE, d.schedule.weekend.wake),
                                time(Keys.WEEKEND_SLEEP, d.schedule.weekend.sleep),
                            ),
                    ),
                reminders =
                    ReminderSettings(
                        enabled = p[Keys.REMINDERS_ENABLED] ?: d.reminders.enabled,
                        intervalMinutes = p[Keys.REMINDER_INTERVAL] ?: d.reminders.intervalMinutes,
                        halveWhenBehind = p[Keys.HALVE_WHEN_BEHIND] ?: d.reminders.halveWhenBehind,
                        behindThresholdPercent = p[Keys.BEHIND_THRESHOLD] ?: d.reminders.behindThresholdPercent,
                        quietAfterWakeMinutes = p[Keys.QUIET_AFTER_WAKE] ?: d.reminders.quietAfterWakeMinutes,
                        snoozeMinutes = p[Keys.SNOOZE_MINUTES] ?: d.reminders.snoozeMinutes,
                        respectDoNotDisturb = p[Keys.RESPECT_DND] ?: d.reminders.respectDoNotDisturb,
                    ),
                bodyProfile = p.readBodyProfile(),
            )
        val runtime =
            ProfileRuntime(
                lastReminderAt = p[Keys.LAST_REMINDER]?.let(Instant::ofEpochMilli),
                snoozedUntil = p[Keys.SNOOZED_UNTIL]?.let(Instant::ofEpochMilli),
                lastMilestoneKey = p[Keys.LAST_MILESTONE],
            )
        return LegacyMainProfile(settings, runtime)
    }

    private fun Preferences.readBodyProfile(): BodyProfile? {
        val sex = this[Keys.PROFILE_SEX]?.let { runCatching { Sex.valueOf(it) }.getOrNull() } ?: return null
        val build = this[Keys.PROFILE_BUILD]?.let { runCatching { BodyBuild.valueOf(it) }.getOrNull() } ?: return null
        val age = this[Keys.PROFILE_AGE] ?: return null
        val height = this[Keys.PROFILE_HEIGHT] ?: return null
        val weight = this[Keys.PROFILE_WEIGHT] ?: return null
        return BodyProfile(sex, age, height, weight, build)
    }

    private fun Preferences.toSettings(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            onboardingDone = this[Keys.ONBOARDING_DONE] ?: d.onboardingDone,
            dayStart = this[Keys.DAY_START]?.let(::minutesToTime) ?: d.dayStart,
            weather =
                WeatherRules(
                    enabled = this[Keys.WEATHER_ENABLED] ?: d.weather.enabled,
                    warmThresholdC = this[Keys.WEATHER_WARM_C] ?: d.weather.warmThresholdC,
                    warmBonusMl = this[Keys.WEATHER_WARM_ML] ?: d.weather.warmBonusMl,
                    hotThresholdC = this[Keys.WEATHER_HOT_C] ?: d.weather.hotThresholdC,
                    hotBonusMl = this[Keys.WEATHER_HOT_ML] ?: d.weather.hotBonusMl,
                ),
            liveUpdateEnabled = this[Keys.LIVE_UPDATE] ?: d.liveUpdateEnabled,
            soundsEnabled = this[Keys.SOUNDS] ?: d.soundsEnabled,
            autoUpdateCheck = this[Keys.AUTO_UPDATE] ?: d.autoUpdateCheck,
            progressOnLockScreen = this[Keys.PROGRESS_LOCK_SCREEN] ?: d.progressOnLockScreen,
            themeMode = this[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: d.themeMode,
            rememberSelectedProfile = this[Keys.REMEMBER_PROFILE] ?: d.rememberSelectedProfile,
            lastSelectedProfileId = this[Keys.LAST_PROFILE] ?: d.lastSelectedProfileId,
        )
    }
}

private const val MINUTES_PER_HOUR = 60

internal fun LocalTime.toMinutes(): Int = hour * MINUTES_PER_HOUR + minute

internal fun minutesToTime(minutes: Int): LocalTime =
    LocalTime.of(
        minutes / MINUTES_PER_HOUR,
        minutes % MINUTES_PER_HOUR,
    )
