package de.felixneumann.hydr8m8.data.backup

import android.app.backup.BackupManager
import android.content.Context
import de.felixneumann.hydr8m8.BuildConfig
import de.felixneumann.hydr8m8.data.HydrationRepository
import de.felixneumann.hydr8m8.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * Keeps one backup file in the app's private storage that Android's Auto Backup (Google) uploads;
 * it is the only thing the cloud backup contains. After a reinstall Android puts the file back
 * before the app starts, and [readOffer] lets the user decide whether to restore it.
 *
 * The file is never written while the app has not been set up: after a reinstall it holds the
 * restored cloud data until the user has decided.
 */
class CloudBackup(
    context: Context,
    private val repository: HydrationRepository,
    private val settings: SettingsRepository,
    private val scope: CoroutineScope,
) {
    private val appContext = context.applicationContext
    private val file = File(File(appContext.filesDir, DIR), FILE_NAME)
    private val prefs = appContext.getSharedPreferences("cloud_backup", Context.MODE_PRIVATE)
    private val mutex = Mutex()

    /** Writes the current data soon; [force] (leaving the app) only skips the long throttle. */
    fun requestWrite(force: Boolean = false) {
        scope.launch { runCatching { write(force) } }
    }

    private suspend fun write(force: Boolean) =
        mutex.withLock {
            if (!settings.current().onboardingDone) return@withLock
            val now = System.currentTimeMillis()
            val minGap = if (force) FORCE_MIN_GAP_MS else MIN_GAP_MS
            if (file.exists() && now - prefs.getLong(KEY_LAST_WRITE, 0) < minGap) return@withLock
            val data = repository.exportBackup(BuildConfig.VERSION_NAME)
            val fingerprint = fingerprint(data)
            if (file.exists() && prefs.getString(KEY_FINGERPRINT, null) == fingerprint) return@withLock
            withContext(Dispatchers.IO) {
                file.parentFile?.mkdirs()
                val temp = File(file.parentFile, "$FILE_NAME.tmp")
                temp.writeText(BackupCodec.encode(data), Charsets.UTF_8)
                check(temp.renameTo(file)) { "could not replace the backup file" }
            }
            prefs.edit().putLong(KEY_LAST_WRITE, now).putString(KEY_FINGERPRINT, fingerprint).apply()
            BackupManager(appContext).dataChanged()
        }

    /** The backup restored by Android after a reinstall, if there is a usable one. */
    suspend fun readOffer(): BackupFile? =
        withContext(Dispatchers.IO) {
            if (!file.exists()) return@withContext null
            runCatching { BackupCodec.decode(file.readText(Charsets.UTF_8)) }.getOrNull()
        }

    /** The user chose to start fresh: the old cloud data must not come back. */
    suspend fun discard() {
        mutex.withLock {
            withContext(Dispatchers.IO) { file.delete() }
            prefs.edit().clear().apply()
        }
    }

    /** Hash of the data without the export time, so that unchanged data does not trigger another upload. */
    private fun fingerprint(data: BackupFile): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(BackupCodec.encode(data.copy(exportedAtMillis = 0)).toByteArray())
            .joinToString("") { "%02x".format(it) }

    companion object {
        /** Folder inside the app's files directory that the backup rules include. */
        const val DIR = "cloud-backup"
        private const val FILE_NAME = "hydr8m8-backup.json"
        private const val KEY_LAST_WRITE = "last_write"
        private const val KEY_FINGERPRINT = "fingerprint"
        private const val MIN_GAP_MS = 30 * 60 * 1000L
        private const val FORCE_MIN_GAP_MS = 60 * 1000L
    }
}
