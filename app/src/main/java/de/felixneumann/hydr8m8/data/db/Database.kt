package de.felixneumann.hydr8m8.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/** Id of the main profile; the 2→3 migration assigns all existing data to it. */
const val MAIN_PROFILE_ID = 1L

@Serializable
@Entity(tableName = "entries", indices = [Index("profileId")])
data class EntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val atMillis: Long,
    val kind: String,
    val volumeMl: Int,
    val abvPercent: Double?,
    val icon: String,
    val createdAtMillis: Long,
    @ColumnInfo(defaultValue = "1") val profileId: Long = MAIN_PROFILE_ID,
)

@Serializable
@Entity(tableName = "presets")
data class PresetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String,
    val volumeMl: Int,
    val abvPercent: Double?,
    val icon: String,
    val builtInKey: String?,
    val hidden: Boolean,
    val sortOrder: Int,
    @ColumnInfo(defaultValue = "NULL") val name: String? = null,
)

/**
 * Ordered preset selection for one surface (home, shortcuts, notification, widget:<id>). Only the
 * shortcuts surface uses [profileId]: each launcher shortcut logs for one profile.
 */
@Serializable
@Entity(tableName = "surface_slots", primaryKeys = ["surface", "position"])
data class SurfaceSlotEntity(
    val surface: String,
    val position: Int,
    val presetId: Long,
    @ColumnInfo(defaultValue = "1") val profileId: Long = MAIN_PROFILE_ID,
)

@Serializable
@Entity(tableName = "goal_changes", primaryKeys = ["profileId", "effectiveFromEpochDay"])
data class GoalChangeEntity(
    val profileId: Long,
    val effectiveFromEpochDay: Long,
    val goalMl: Int,
)

@Serializable
@Entity(tableName = "weather")
data class WeatherEntity(
    @PrimaryKey val epochDay: Long,
    val maxTempC: Double,
    val bonusMl: Int,
)

@Entity(tableName = "widget_configs")
data class WidgetConfigEntity(
    @PrimaryKey val appWidgetId: Int,
    val showMate: Boolean,
    val showInfo: Boolean,
    val showUndo: Boolean,
    val tapPresetId: Long?,
    val background: String,
    val opacityPercent: Int,
    @ColumnInfo(defaultValue = "1") val profileId: Long = MAIN_PROFILE_ID,
)

/** A tracked person with its own goal, wake times, reminder settings and body data. */
@Serializable
@Entity(tableName = "profiles")
data class ProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String?,
    val color: String,
    val active: Boolean,
    val notificationsEnabled: Boolean,
    val sortOrder: Int,
    val defaultGoalMl: Int,
    val weekdayWakeMinutes: Int,
    val weekdaySleepMinutes: Int,
    val weekendWakeMinutes: Int,
    val weekendSleepMinutes: Int,
    val remindersEnabled: Boolean,
    val reminderIntervalMinutes: Int,
    val halveWhenBehind: Boolean,
    val behindThresholdPercent: Int,
    val quietAfterWakeMinutes: Int,
    val snoozeMinutes: Int,
    val respectDoNotDisturb: Boolean,
    val bodySex: String?,
    val bodyAgeYears: Int?,
    val bodyHeightCm: Int?,
    val bodyWeightKg: Int?,
    val bodyBuild: String?,
)

/** Volatile reminder/milestone bookkeeping per profile. */
@Entity(tableName = "profile_runtime")
data class ProfileRuntimeEntity(
    @PrimaryKey val profileId: Long,
    val lastReminderAtMillis: Long?,
    val snoozedUntilMillis: Long?,
    val lastMilestoneKey: String?,
)

@Dao
interface EntryDao {
    @Query("SELECT * FROM entries WHERE profileId = :profileId ORDER BY atMillis")
    fun observeFor(profileId: Long): Flow<List<EntryEntity>>

    @Query("SELECT * FROM entries WHERE profileId = :profileId ORDER BY atMillis")
    suspend fun allFor(profileId: Long): List<EntryEntity>

    @Insert
    suspend fun insert(entry: EntryEntity): Long

    @Update
    suspend fun update(entry: EntryEntity)

    @Query("DELETE FROM entries WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM entries WHERE profileId = :profileId AND createdAtMillis = :createdAtMillis")
    suspend fun createdTogether(
        profileId: Long,
        createdAtMillis: Long,
    ): List<EntryEntity>

    @Query("DELETE FROM entries WHERE profileId = :profileId AND createdAtMillis = :createdAtMillis")
    suspend fun deleteCreatedTogether(
        profileId: Long,
        createdAtMillis: Long,
    )

    @Query("DELETE FROM entries WHERE profileId = :profileId")
    suspend fun deleteFor(profileId: Long)

    @Query("DELETE FROM entries")
    suspend fun deleteAll()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entries: List<EntryEntity>)

    @Query("SELECT * FROM entries WHERE id = :id")
    suspend fun byId(id: Long): EntryEntity?

    @Query("SELECT * FROM entries WHERE createdAtMillis >= :sinceMillis ORDER BY createdAtMillis DESC, id DESC LIMIT 1")
    suspend fun lastCreatedSince(sinceMillis: Long): EntryEntity?

    @Query(
        "SELECT * FROM entries WHERE profileId = :profileId AND createdAtMillis >= :sinceMillis " +
            "ORDER BY createdAtMillis DESC, id DESC LIMIT 1",
    )
    suspend fun lastCreatedSince(
        profileId: Long,
        sinceMillis: Long,
    ): EntryEntity?

    @Query("SELECT MAX(atMillis) FROM entries WHERE profileId = :profileId AND atMillis <= :nowMillis")
    suspend fun lastEntryAt(
        profileId: Long,
        nowMillis: Long,
    ): Long?
}

@Dao
interface PresetDao {
    @Query("SELECT * FROM presets ORDER BY sortOrder, id")
    fun observeAll(): Flow<List<PresetEntity>>

    @Query("SELECT * FROM presets ORDER BY sortOrder, id")
    suspend fun all(): List<PresetEntity>

    @Query("SELECT COUNT(*) FROM presets")
    suspend fun count(): Int

    @Query("DELETE FROM presets")
    suspend fun deleteAll()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(presets: List<PresetEntity>)

    @Insert
    suspend fun insert(preset: PresetEntity): Long

    @Update
    suspend fun update(preset: PresetEntity)

    @Query("DELETE FROM presets WHERE id = :id AND builtInKey IS NULL")
    suspend fun deleteCustom(id: Long)

    @Query("SELECT * FROM presets WHERE id = :id")
    suspend fun byId(id: Long): PresetEntity?
}

@Dao
interface SurfaceDao {
    @Query("SELECT * FROM surface_slots ORDER BY surface, position")
    fun observeAll(): Flow<List<SurfaceSlotEntity>>

    @Query("SELECT * FROM surface_slots WHERE surface = :surface ORDER BY position")
    suspend fun slots(surface: String): List<SurfaceSlotEntity>

    @Query("DELETE FROM surface_slots WHERE surface = :surface")
    suspend fun clear(surface: String)

    @Query("DELETE FROM surface_slots")
    suspend fun deleteAll()

    @Query("DELETE FROM surface_slots WHERE presetId = :presetId")
    suspend fun removePreset(presetId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(slots: List<SurfaceSlotEntity>)

    @Transaction
    suspend fun replace(
        surface: String,
        presetIds: List<Long>,
    ) {
        clear(surface)
        insertAll(presetIds.mapIndexed { i, id -> SurfaceSlotEntity(surface, i, id) })
    }

    /** Replaces a surface with (presetId, profileId) slots. */
    @Transaction
    suspend fun replaceSlots(
        surface: String,
        slots: List<Pair<Long, Long>>,
    ) {
        clear(surface)
        insertAll(slots.mapIndexed { i, (presetId, profileId) -> SurfaceSlotEntity(surface, i, presetId, profileId) })
    }

    /** Drops the slots of a deleted profile and closes the gaps in their surfaces. */
    @Transaction
    suspend fun removeProfile(profileId: Long) {
        val affected = all().filter { it.profileId == profileId }.map { it.surface }.distinct()
        affected.forEach { surface ->
            val remaining = slots(surface).filter { it.profileId != profileId }
            replaceSlots(surface, remaining.map { it.presetId to it.profileId })
        }
    }

    @Query("SELECT * FROM surface_slots")
    suspend fun all(): List<SurfaceSlotEntity>
}

@Dao
interface GoalDao {
    @Query("SELECT * FROM goal_changes WHERE profileId = :profileId ORDER BY effectiveFromEpochDay")
    fun observeFor(profileId: Long): Flow<List<GoalChangeEntity>>

    @Query("SELECT * FROM goal_changes WHERE profileId = :profileId ORDER BY effectiveFromEpochDay")
    suspend fun allFor(profileId: Long): List<GoalChangeEntity>

    @Upsert
    suspend fun upsert(change: GoalChangeEntity)

    @Query("DELETE FROM goal_changes WHERE profileId = :profileId")
    suspend fun deleteFor(profileId: Long)

    @Query("DELETE FROM goal_changes")
    suspend fun deleteAll()
}

@Dao
interface WeatherDao {
    @Query("SELECT * FROM weather")
    fun observeAll(): Flow<List<WeatherEntity>>

    @Query("SELECT * FROM weather")
    suspend fun all(): List<WeatherEntity>

    @Query("SELECT * FROM weather WHERE epochDay = :epochDay")
    suspend fun byDay(epochDay: Long): WeatherEntity?

    @Upsert
    suspend fun upsert(weather: WeatherEntity)

    @Query("DELETE FROM weather")
    suspend fun deleteAll()
}

@Dao
interface WidgetConfigDao {
    @Query("SELECT * FROM widget_configs WHERE appWidgetId = :id")
    suspend fun byId(id: Int): WidgetConfigEntity?

    @Query("SELECT * FROM widget_configs")
    fun observeAll(): Flow<List<WidgetConfigEntity>>

    @Upsert
    suspend fun upsert(config: WidgetConfigEntity)

    @Query("DELETE FROM widget_configs WHERE appWidgetId = :id")
    suspend fun delete(id: Int)

    @Query("SELECT * FROM widget_configs")
    suspend fun all(): List<WidgetConfigEntity>
}

@Dao
interface ProfileDao {
    @Query("SELECT * FROM profiles ORDER BY sortOrder, id")
    fun observeAll(): Flow<List<ProfileEntity>>

    @Query("SELECT * FROM profiles ORDER BY sortOrder, id")
    suspend fun all(): List<ProfileEntity>

    @Query("SELECT * FROM profiles WHERE id = :id")
    suspend fun byId(id: Long): ProfileEntity?

    @Insert
    suspend fun insert(profile: ProfileEntity): Long

    @Update
    suspend fun update(profile: ProfileEntity)

    @Query("DELETE FROM profiles WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM profiles")
    suspend fun deleteAll()
}

@Dao
interface ProfileRuntimeDao {
    @Query("SELECT * FROM profile_runtime WHERE profileId = :profileId")
    suspend fun byId(profileId: Long): ProfileRuntimeEntity?

    @Query("SELECT * FROM profile_runtime")
    fun observeAll(): Flow<List<ProfileRuntimeEntity>>

    @Upsert
    suspend fun upsert(runtime: ProfileRuntimeEntity)

    @Query("DELETE FROM profile_runtime WHERE profileId = :profileId")
    suspend fun delete(profileId: Long)

    @Query("SELECT * FROM profile_runtime")
    suspend fun all(): List<ProfileRuntimeEntity>

    @Query("DELETE FROM profile_runtime")
    suspend fun deleteAll()
}

@Database(
    entities = [
        EntryEntity::class,
        PresetEntity::class,
        SurfaceSlotEntity::class,
        GoalChangeEntity::class,
        WeatherEntity::class,
        WidgetConfigEntity::class,
        ProfileEntity::class,
        ProfileRuntimeEntity::class,
    ],
    version = 3,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun entries(): EntryDao

    abstract fun presets(): PresetDao

    abstract fun surfaces(): SurfaceDao

    abstract fun goals(): GoalDao

    abstract fun weather(): WeatherDao

    abstract fun widgetConfigs(): WidgetConfigDao

    abstract fun profiles(): ProfileDao

    abstract fun profileRuntime(): ProfileRuntimeDao

    companion object {
        const val NAME = "hydr8m8.db"

        fun create(context: Context): AppDatabase =
            Room
                .databaseBuilder(context, AppDatabase::class.java, NAME)
                .addMigrations(MIGRATION_2_3)
                .build()
    }
}

/**
 * Adds profiles: every existing entry, goal change, shortcut slot and widget belongs to the main
 * profile (id 1). The main profile row itself is created at startup from the old settings
 * (see HydrationRepository.ensureSeeded).
 */
val MIGRATION_2_3 =
    object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `entries` ADD COLUMN `profileId` INTEGER NOT NULL DEFAULT 1")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_entries_profileId` ON `entries` (`profileId`)")
            db.execSQL("ALTER TABLE `surface_slots` ADD COLUMN `profileId` INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE `widget_configs` ADD COLUMN `profileId` INTEGER NOT NULL DEFAULT 1")

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `goal_changes_new` (`profileId` INTEGER NOT NULL, " +
                    "`effectiveFromEpochDay` INTEGER NOT NULL, `goalMl` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`profileId`, `effectiveFromEpochDay`))",
            )
            db.execSQL(
                "INSERT INTO `goal_changes_new` (`profileId`, `effectiveFromEpochDay`, `goalMl`) " +
                    "SELECT 1, `effectiveFromEpochDay`, `goalMl` FROM `goal_changes`",
            )
            db.execSQL("DROP TABLE `goal_changes`")
            db.execSQL("ALTER TABLE `goal_changes_new` RENAME TO `goal_changes`")

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `profiles` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`name` TEXT, `color` TEXT NOT NULL, `active` INTEGER NOT NULL, " +
                    "`notificationsEnabled` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL, " +
                    "`defaultGoalMl` INTEGER NOT NULL, `weekdayWakeMinutes` INTEGER NOT NULL, " +
                    "`weekdaySleepMinutes` INTEGER NOT NULL, `weekendWakeMinutes` INTEGER NOT NULL, " +
                    "`weekendSleepMinutes` INTEGER NOT NULL, `remindersEnabled` INTEGER NOT NULL, " +
                    "`reminderIntervalMinutes` INTEGER NOT NULL, `halveWhenBehind` INTEGER NOT NULL, " +
                    "`behindThresholdPercent` INTEGER NOT NULL, `quietAfterWakeMinutes` INTEGER NOT NULL, " +
                    "`snoozeMinutes` INTEGER NOT NULL, `respectDoNotDisturb` INTEGER NOT NULL, " +
                    "`bodySex` TEXT, `bodyAgeYears` INTEGER, `bodyHeightCm` INTEGER, `bodyWeightKg` INTEGER, " +
                    "`bodyBuild` TEXT)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `profile_runtime` (`profileId` INTEGER NOT NULL, " +
                    "`lastReminderAtMillis` INTEGER, `snoozedUntilMillis` INTEGER, `lastMilestoneKey` TEXT, " +
                    "PRIMARY KEY(`profileId`))",
            )
        }
    }
