package de.felixneumann.hydr8m8.data.backup

import de.felixneumann.hydr8m8.data.AppSettings
import de.felixneumann.hydr8m8.data.ThemeMode
import de.felixneumann.hydr8m8.data.db.EntryEntity
import de.felixneumann.hydr8m8.data.db.GoalChangeEntity
import de.felixneumann.hydr8m8.data.db.PresetEntity
import de.felixneumann.hydr8m8.data.db.ProfileEntity
import de.felixneumann.hydr8m8.data.db.SurfaceSlotEntity
import de.felixneumann.hydr8m8.data.db.WeatherEntity
import de.felixneumann.hydr8m8.domain.DrinkIcon
import de.felixneumann.hydr8m8.domain.DrinkKind
import de.felixneumann.hydr8m8.domain.ProfileColor
import de.felixneumann.hydr8m8.domain.Profiles
import de.felixneumann.hydr8m8.domain.WeatherRules
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.time.LocalTime

/** App-wide settings that travel with a backup. Language and widget layouts are device specific and stay out. */
@Serializable
data class BackupSettings(
    val dayStartMinutes: Int,
    val weatherEnabled: Boolean,
    val warmThresholdC: Double,
    val warmBonusMl: Int,
    val hotThresholdC: Double,
    val hotBonusMl: Int,
    val liveUpdateEnabled: Boolean,
    val soundsEnabled: Boolean,
    val themeMode: String,
    val autoUpdateCheck: Boolean,
    val progressOnLockScreen: Boolean,
    val rememberSelectedProfile: Boolean,
    val lastSelectedProfileId: Long,
) {
    /** Applies the backed-up values to [current]; unknown theme values keep the current one. */
    fun applyTo(current: AppSettings): AppSettings =
        current.copy(
            onboardingDone = true,
            dayStart = LocalTime.of(dayStartMinutes / MINUTES_PER_HOUR, dayStartMinutes % MINUTES_PER_HOUR),
            weather = WeatherRules(weatherEnabled, warmThresholdC, warmBonusMl, hotThresholdC, hotBonusMl),
            liveUpdateEnabled = liveUpdateEnabled,
            soundsEnabled = soundsEnabled,
            themeMode = runCatching { ThemeMode.valueOf(themeMode) }.getOrDefault(current.themeMode),
            autoUpdateCheck = autoUpdateCheck,
            progressOnLockScreen = progressOnLockScreen,
            rememberSelectedProfile = rememberSelectedProfile,
            lastSelectedProfileId = lastSelectedProfileId,
        )

    companion object {
        private const val MINUTES_PER_HOUR = 60

        fun of(s: AppSettings): BackupSettings =
            BackupSettings(
                dayStartMinutes = s.dayStart.hour * MINUTES_PER_HOUR + s.dayStart.minute,
                weatherEnabled = s.weather.enabled,
                warmThresholdC = s.weather.warmThresholdC,
                warmBonusMl = s.weather.warmBonusMl,
                hotThresholdC = s.weather.hotThresholdC,
                hotBonusMl = s.weather.hotBonusMl,
                liveUpdateEnabled = s.liveUpdateEnabled,
                soundsEnabled = s.soundsEnabled,
                themeMode = s.themeMode.name,
                autoUpdateCheck = s.autoUpdateCheck,
                progressOnLockScreen = s.progressOnLockScreen,
                rememberSelectedProfile = s.rememberSelectedProfile,
                lastSelectedProfileId = s.lastSelectedProfileId,
            )
    }
}

/** Reminder bookkeeping that is worth keeping: which milestone was already announced. */
@Serializable
data class BackupRuntime(
    val profileId: Long,
    val lastMilestoneKey: String?,
)

/**
 * The complete data of the app as one file. The field names of the entities are part of the file
 * format: new fields need defaults so that older backups stay readable.
 */
@Serializable
data class BackupFile(
    val app: String = APP_ID,
    val format: Int = FORMAT,
    val appVersion: String,
    val exportedAtMillis: Long,
    val settings: BackupSettings,
    val profiles: List<ProfileEntity>,
    val runtime: List<BackupRuntime> = emptyList(),
    val presets: List<PresetEntity>,
    val surfaces: List<SurfaceSlotEntity>,
    val goalChanges: List<GoalChangeEntity>,
    val entries: List<EntryEntity>,
    val weather: List<WeatherEntity> = emptyList(),
) {
    companion object {
        const val APP_ID = "Hydr8M8"
        const val FORMAT = 1
    }
}

/** What a backup file contains, for the confirmation before it replaces the current data. */
data class BackupPreview(
    val appVersion: String,
    val exportedAtMillis: Long,
    val profileCount: Int,
    val entryCount: Int,
)

enum class BackupProblem { NOT_A_BACKUP, TOO_NEW, INVALID }

class BackupException(
    val problem: BackupProblem,
    message: String,
) : Exception(message)

object BackupCodec {
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            coerceInputValues = true
        }

    fun encode(file: BackupFile): String = json.encodeToString(BackupFile.serializer(), file)

    /** Parses and checks [text]; throws [BackupException] if it is not a usable backup. */
    fun decode(text: String): BackupFile {
        val file =
            try {
                json.decodeFromString(BackupFile.serializer(), text)
            } catch (e: SerializationException) {
                throw BackupException(BackupProblem.NOT_A_BACKUP, e.message.orEmpty())
            } catch (e: IllegalArgumentException) {
                throw BackupException(BackupProblem.NOT_A_BACKUP, e.message.orEmpty())
            }
        if (file.app != BackupFile.APP_ID) throw BackupException(BackupProblem.NOT_A_BACKUP, "app=${file.app}")
        if (file.format > BackupFile.FORMAT) throw BackupException(BackupProblem.TOO_NEW, "format=${file.format}")
        validate(file)
        return file
    }

    fun preview(file: BackupFile) =
        BackupPreview(file.appVersion, file.exportedAtMillis, file.profiles.size, file.entries.size)

    /** References must resolve and enum values must be known, so that restoring can not half-fail. */
    fun validate(file: BackupFile) {
        fun fail(reason: String): Nothing = throw BackupException(BackupProblem.INVALID, reason)

        val profileIds = file.profiles.map { it.id }
        if (Profiles.MAIN_ID !in profileIds) fail("main profile missing")
        if (profileIds.toSet().size != profileIds.size) fail("duplicate profile ids")
        if (file.profiles.size > Profiles.MAX) fail("too many profiles")
        file.profiles.forEach { if (!isKnown<ProfileColor>(it.color)) fail("profile colour ${it.color}") }
        val presetIds = file.presets.map { it.id }
        if (presetIds.toSet().size != presetIds.size) fail("duplicate preset ids")
        file.presets.forEach {
            if (!isKnown<DrinkKind>(it.kind) || !isKnown<DrinkIcon>(it.icon)) fail("preset ${it.id}")
        }
        file.entries.forEach {
            if (it.profileId !in profileIds) fail("entry of unknown profile")
            if (!isKnown<DrinkKind>(it.kind) || !isKnown<DrinkIcon>(it.icon)) fail("entry ${it.id}")
            if (it.volumeMl <= 0) fail("entry volume")
        }
        file.surfaces.forEach {
            if (it.presetId !in presetIds || it.profileId !in profileIds) fail("surface ${it.surface}")
        }
        file.goalChanges.forEach { if (it.profileId !in profileIds) fail("goal of unknown profile") }
    }

    private inline fun <reified E : Enum<E>> isKnown(name: String): Boolean = enumValues<E>().any { it.name == name }
}
