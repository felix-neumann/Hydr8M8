package de.felixneumann.hydr8m8.data

import com.google.common.truth.Truth.assertThat
import de.felixneumann.hydr8m8.data.backup.BackupCodec
import de.felixneumann.hydr8m8.data.backup.BackupException
import de.felixneumann.hydr8m8.data.backup.BackupFile
import de.felixneumann.hydr8m8.data.backup.BackupProblem
import de.felixneumann.hydr8m8.data.backup.BackupSettings
import de.felixneumann.hydr8m8.data.db.EntryEntity
import de.felixneumann.hydr8m8.data.db.GoalChangeEntity
import de.felixneumann.hydr8m8.data.db.PresetEntity
import de.felixneumann.hydr8m8.data.db.ProfileEntity
import de.felixneumann.hydr8m8.data.db.SurfaceSlotEntity
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupCodecTest {
    private fun profile(
        id: Long,
        name: String? = null,
    ) = ProfileEntity(
        id = id,
        name = name,
        color = "BLUE",
        active = true,
        notificationsEnabled = false,
        sortOrder = id.toInt(),
        defaultGoalMl = 2000,
        weekdayWakeMinutes = 420,
        weekdaySleepMinutes = 1320,
        weekendWakeMinutes = 480,
        weekendSleepMinutes = 1380,
        remindersEnabled = true,
        reminderIntervalMinutes = 90,
        halveWhenBehind = true,
        behindThresholdPercent = 50,
        quietAfterWakeMinutes = 30,
        snoozeMinutes = 30,
        respectDoNotDisturb = true,
        bodySex = "FEMALE",
        bodyAgeYears = 34,
        bodyHeightCm = 170,
        bodyWeightKg = 65,
        bodyBuild = null,
    )

    private fun backup(
        profiles: List<ProfileEntity> = listOf(profile(1), profile(2, "Mia")),
        entries: List<EntryEntity> =
            listOf(
                EntryEntity(1, 1_000, "WATER", 250, null, "GLASS", 1_000, 1),
                EntryEntity(2, 2_000, "ALCOHOL", 500, 5.0, "BEER", 2_000, 2),
            ),
        surfaces: List<SurfaceSlotEntity> = listOf(SurfaceSlotEntity("home", 0, 10, 1)),
    ) = BackupFile(
        appVersion = "0.15.0",
        exportedAtMillis = 123,
        settings = BackupSettings.of(AppSettings()),
        profiles = profiles,
        presets = listOf(PresetEntity(10, "WATER", 250, null, "GLASS", "water_250", false, 0, "Büro")),
        surfaces = surfaces,
        goalChanges = listOf(GoalChangeEntity(1, 20_000, 2200)),
        entries = entries,
    )

    private fun problemOf(text: String): BackupProblem =
        assertThrows(BackupException::class.java) { BackupCodec.decode(text) }.problem

    @Test
    fun `a backup survives encoding and decoding`() {
        val file = backup()
        assertThat(BackupCodec.decode(BackupCodec.encode(file))).isEqualTo(file)
    }

    @Test
    fun `preview counts profiles and entries`() {
        val preview = BackupCodec.preview(backup())
        assertThat(preview.profileCount).isEqualTo(2)
        assertThat(preview.entryCount).isEqualTo(2)
        assertThat(preview.appVersion).isEqualTo("0.15.0")
    }

    @Test
    fun `unknown fields from newer versions are ignored`() {
        val text = BackupCodec.encode(backup()).replaceFirst("{", "{\"somethingNew\":42,")
        assertThat(BackupCodec.decode(text).entries).hasSize(2)
    }

    @Test
    fun `text that is not a backup is rejected`() {
        assertThat(problemOf("not json")).isEqualTo(BackupProblem.NOT_A_BACKUP)
        assertThat(problemOf("{\"hello\":1}")).isEqualTo(BackupProblem.NOT_A_BACKUP)
        val foreign = BackupCodec.encode(backup()).replace("\"app\":\"Hydr8M8\"", "\"app\":\"Other\"")
        assertThat(problemOf(foreign)).isEqualTo(BackupProblem.NOT_A_BACKUP)
    }

    @Test
    fun `a newer format is refused`() {
        val text = BackupCodec.encode(backup().copy(format = BackupFile.FORMAT + 1))
        assertThat(problemOf(text)).isEqualTo(BackupProblem.TOO_NEW)
    }

    @Test
    fun `broken references are rejected before anything is restored`() {
        val noMain = BackupCodec.encode(backup(profiles = listOf(profile(2, "Mia"))))
        assertThat(problemOf(noMain)).isEqualTo(BackupProblem.INVALID)

        val orphan = EntryEntity(3, 3_000, "WATER", 250, null, "GLASS", 3_000, 99)
        assertThat(problemOf(BackupCodec.encode(backup(entries = listOf(orphan))))).isEqualTo(BackupProblem.INVALID)

        val unknownIcon = EntryEntity(3, 3_000, "WATER", 250, null, "TEAPOT", 3_000, 1)
        assertThat(
            problemOf(BackupCodec.encode(backup(entries = listOf(unknownIcon)))),
        ).isEqualTo(BackupProblem.INVALID)

        val missingPreset = listOf(SurfaceSlotEntity("home", 0, 777, 1))
        assertThat(problemOf(BackupCodec.encode(backup(surfaces = missingPreset)))).isEqualTo(BackupProblem.INVALID)
    }
}
