package de.felixneumann.hydr8m8.ui

import android.app.Application
import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.felixneumann.hydr8m8.LogResult
import de.felixneumann.hydr8m8.R
import de.felixneumann.hydr8m8.container
import de.felixneumann.hydr8m8.data.AppSettings
import de.felixneumann.hydr8m8.data.ShortcutSlot
import de.felixneumann.hydr8m8.data.backup.BackupCodec
import de.felixneumann.hydr8m8.data.backup.BackupException
import de.felixneumann.hydr8m8.data.backup.BackupFile
import de.felixneumann.hydr8m8.data.backup.BackupPreview
import de.felixneumann.hydr8m8.data.backup.BackupProblem
import de.felixneumann.hydr8m8.domain.BodyProfile
import de.felixneumann.hydr8m8.domain.DrinkIcon
import de.felixneumann.hydr8m8.domain.DrinkKind
import de.felixneumann.hydr8m8.domain.Entry
import de.felixneumann.hydr8m8.domain.GoalCalculator
import de.felixneumann.hydr8m8.domain.History
import de.felixneumann.hydr8m8.domain.Preset
import de.felixneumann.hydr8m8.domain.Profile
import de.felixneumann.hydr8m8.domain.Profiles
import de.felixneumann.hydr8m8.domain.Surfaces
import de.felixneumann.hydr8m8.domain.UndoResult
import de.felixneumann.hydr8m8.sound.Sound
import de.felixneumann.hydr8m8.ui.onboarding.OnboardingResult
import de.felixneumann.hydr8m8.update.ReleaseInfo
import de.felixneumann.hydr8m8.update.UpdateState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant

sealed interface UiEvent {
    /** [profile] is set for entries of an additional profile ("250 ml for Oma"). */
    data class Logged(
        val entry: Entry,
        val profile: Profile?,
        /** More than one when an amount was spread over a period. */
        val count: Int = 1,
        val totalMl: Int = entry.volumeMl,
    ) : UiEvent

    data class Undone(
        val undone: UndoResult?,
    ) : UiEvent

    /** A plain message, e.g. the result of a backup. */
    data class Notice(
        @StringRes val messageRes: Int,
    ) : UiEvent
}

/** A checked backup file and what it contains. */
data class PendingBackup(
    val file: BackupFile,
    val preview: BackupPreview,
)

private const val MAX_BACKUP_BYTES = 64 * 1024 * 1024

/** The selected profile together with its history, so both always belong together. */
data class ProfileView(
    val profile: Profile,
    val history: History,
)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(
    app: Application,
) : AndroidViewModel(app) {
    private val c = app.container
    private val repo = c.repository

    private fun <T> Flow<T>.state(initial: T): StateFlow<T> =
        stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), initial)

    val settings: StateFlow<AppSettings?> = c.settings.settings.map<AppSettings, AppSettings?> { it }.state(null)
    val presets: StateFlow<List<Preset>> = repo.presets.state(emptyList())
    val profiles: StateFlow<List<Profile>> = repo.profiles.state(emptyList())

    /** Requested profile; null until the start profile is known. Falls back to main if unusable. */
    private val requestedProfile = MutableStateFlow<Long?>(null)

    private val selectedProfile: Flow<Profile> =
        combine(requestedProfile.filterNotNull(), repo.profiles) { id, all ->
            all.firstOrNull { it.id == id && it.selectable } ?: all.firstOrNull { it.isMain }
        }.filterNotNull().distinctUntilChanged()

    val view: StateFlow<ProfileView?> =
        selectedProfile
            .flatMapLatest { p -> repo.history(p.id).map { ProfileView(p, it) } }
            .map<ProfileView, ProfileView?> { it }
            .state(null)

    private val currentProfileId: Long get() = view.value?.profile?.id ?: Profiles.MAIN_ID

    fun surface(key: String): StateFlow<List<Preset>> = repo.surface(key).state(emptyList())

    val homePresets: StateFlow<List<Preset>> = surface(Surfaces.HOME)
    val shortcutSlots: StateFlow<List<ShortcutSlot>> = repo.shortcutSlots.state(emptyList())

    val nextReminder: StateFlow<Instant?> =
        combine(view.filterNotNull(), repo.runtimes, repo.profiles) { v, _, all ->
            c.reminderScheduler.nextReminderAt(v.profile, v.history, all.firstOrNull { it.isMain })
        }.state(null)

    val updateState: StateFlow<UpdateState> = c.updates.state
    val updateDialogVisible: StateFlow<Boolean> = c.updates.dialogVisible

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<UiEvent> = _events

    init {
        viewModelScope.launch {
            repo.ensureSeeded()
            val s = c.settings.current()
            // Cold start opens the main profile unless the user wants the last one remembered.
            // An explicit request (notification, widget) that arrived meanwhile wins.
            if (requestedProfile.value == null) {
                requestedProfile.value = if (s.rememberSelectedProfile) s.lastSelectedProfileId else Profiles.MAIN_ID
            }
            if (!s.onboardingDone) {
                c.cloudBackup.readOffer()?.let { _cloudOffer.value = PendingBackup(it, BackupCodec.preview(it)) }
            }
            c.weather.captureLocation()
            c.actions.refreshAll()
            if (s.autoUpdateCheck) c.updates.checkOnStart()
        }
    }

    fun selectProfile(id: Long) {
        requestedProfile.value = id
        viewModelScope.launch { c.settings.setLastSelectedProfile(id) }
    }

    fun checkForUpdates() = c.updates.check(manual = true)

    private val _cloudOffer = MutableStateFlow<PendingBackup?>(null)

    /** After a reinstall: the backup that Google restored, waiting for the user's decision. */
    val cloudOffer: StateFlow<PendingBackup?> = _cloudOffer

    fun restoreCloudOffer() {
        val offer = _cloudOffer.value ?: return
        _cloudOffer.value = null
        viewModelScope.launch {
            runCatching { c.actions.restoreBackup(offer.file) }
                .onSuccess {
                    selectProfile(Profiles.MAIN_ID)
                    _events.tryEmit(UiEvent.Notice(R.string.backup_imported))
                }.onFailure { _events.tryEmit(UiEvent.Notice(R.string.backup_import_failed)) }
        }
    }

    fun declineCloudOffer() {
        _cloudOffer.value = null
        viewModelScope.launch { c.cloudBackup.discard() }
    }

    private val _pendingBackup = MutableStateFlow<PendingBackup?>(null)

    /** A backup file that was read and is waiting for the user to confirm replacing the data. */
    val pendingBackup: StateFlow<PendingBackup?> = _pendingBackup

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            val saved =
                runCatching {
                    val text = BackupCodec.encode(c.actions.exportBackup())
                    withContext(Dispatchers.IO) {
                        val out = c.appContext.contentResolver.openOutputStream(uri, "wt") ?: error("no output stream")
                        out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                    }
                }.isSuccess
            _events.tryEmit(UiEvent.Notice(if (saved) R.string.backup_exported else R.string.backup_export_failed))
        }
    }

    /** Reads and checks a backup file; the data is only replaced after [confirmImport]. */
    fun readBackup(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val input = c.appContext.contentResolver.openInputStream(uri) ?: error("no input stream")
                    val bytes = input.use { it.readNBytes(MAX_BACKUP_BYTES + 1) }
                    if (bytes.size > MAX_BACKUP_BYTES) throw BackupException(BackupProblem.NOT_A_BACKUP, "too large")
                    BackupCodec.decode(bytes.toString(Charsets.UTF_8))
                }
            }.onSuccess { file ->
                _pendingBackup.value = PendingBackup(file, BackupCodec.preview(file))
            }.onFailure { e ->
                val tooNew = e is BackupException && e.problem == BackupProblem.TOO_NEW
                _events.tryEmit(UiEvent.Notice(if (tooNew) R.string.backup_too_new else R.string.backup_invalid))
            }
        }
    }

    fun confirmImport() {
        val pending = _pendingBackup.value ?: return
        _pendingBackup.value = null
        viewModelScope.launch {
            runCatching { c.actions.restoreBackup(pending.file) }
                .onSuccess {
                    selectProfile(Profiles.MAIN_ID)
                    _events.tryEmit(UiEvent.Notice(R.string.backup_imported))
                }.onFailure { _events.tryEmit(UiEvent.Notice(R.string.backup_import_failed)) }
        }
    }

    fun cancelImport() {
        _pendingBackup.value = null
    }

    fun downloadUpdate(release: ReleaseInfo) = c.updates.download(release)

    fun installUpdate() = c.updates.install()

    fun dismissUpdate() = c.updates.dismiss()

    fun logPreset(preset: Preset) {
        val profileId = currentProfileId
        viewModelScope.launch { c.actions.logPreset(profileId, preset.id)?.let(::onLogged) }
    }

    fun log(
        kind: DrinkKind,
        volumeMl: Int,
        abvPercent: Double?,
        icon: DrinkIcon,
        at: Instant,
    ) {
        val profileId = currentProfileId
        viewModelScope.launch { onLogged(c.actions.log(profileId, kind, volumeMl, abvPercent, icon, at)) }
    }

    /** Logs [volumeMl] spread over [start]..[end], one portion every [stepMinutes]. */
    fun logSpread(
        kind: DrinkKind,
        volumeMl: Int,
        abvPercent: Double?,
        icon: DrinkIcon,
        start: Instant,
        end: Instant,
        stepMinutes: Int,
    ) {
        val profileId = currentProfileId
        viewModelScope.launch {
            onLogged(c.actions.logSpread(profileId, kind, volumeMl, abvPercent, icon, start, end, stepMinutes))
        }
    }

    private fun onLogged(result: LogResult) {
        val sound =
            when {
                result.newMilestone != null -> Sound.STREAK
                result.goalJustReached -> Sound.GOAL
                else -> Sound.DROP
            }
        c.sounds.play(sound, settings.value?.soundsEnabled ?: true)
        val profile = profiles.value.firstOrNull { it.id == result.entry.profileId }?.takeUnless { it.isMain }
        _events.tryEmit(UiEvent.Logged(result.entry, profile, result.count, result.totalMl))
    }

    /** Undoes the last entry of the selected profile. */
    fun undo() {
        val profileId = currentProfileId
        viewModelScope.launch { _events.tryEmit(UiEvent.Undone(c.actions.undoLast(profileId))) }
    }

    fun deleteEntryById(id: Long) {
        viewModelScope.launch { c.actions.deleteEntry(id) }
    }

    fun updateEntry(entry: Entry) {
        viewModelScope.launch { c.actions.updateEntry(entry) }
    }

    fun setSurface(
        key: String,
        ids: List<Long>,
    ) {
        viewModelScope.launch {
            repo.setSurface(key, ids)
            c.actions.refreshAll()
        }
    }

    fun setShortcutSlots(slots: List<Pair<Long, Long>>) {
        viewModelScope.launch {
            repo.setShortcutSlots(slots)
            c.actions.refreshAll()
        }
    }

    /** Saves a preset; when [addToSurface] is given, the preset is appended there if space is left. */
    fun savePreset(
        preset: Preset,
        addToSurface: String? = null,
    ) {
        viewModelScope.launch {
            val id = repo.savePreset(preset)
            if (addToSurface != null) {
                val current = repo.surfaceNow(addToSurface).map { it.id }
                if (id !in current &&
                    current.size < Surfaces.maxFor(addToSurface)
                ) {
                    repo.setSurface(addToSurface, current + id)
                }
            }
            c.actions.refreshAll()
        }
    }

    /** Adds a new preset to the library and reports its id (e.g. to select it on a surface). */
    fun createPreset(
        preset: Preset,
        onCreated: (Long) -> Unit,
    ) {
        viewModelScope.launch { onCreated(repo.savePreset(preset)) }
    }

    fun deletePreset(preset: Preset) {
        viewModelScope.launch {
            repo.deletePreset(preset)
            c.actions.refreshAll()
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            c.settings.update(transform)
            c.actions.refreshAll()
        }
    }

    // ---------------------------------------------------------------- profiles

    /** Changes a profile (name, color, active, notifications, settings). */
    fun updateProfile(
        id: Long,
        transform: (Profile) -> Profile,
    ) {
        viewModelScope.launch {
            val p = repo.profile(id) ?: return@launch
            repo.updateProfile(transform(p))
            c.actions.refreshAll()
        }
    }

    /** Sets the base goal of a profile from today on. */
    fun setBaseGoal(
        profileId: Long,
        goalMl: Int,
    ) {
        viewModelScope.launch {
            repo.setBaseGoal(profileId, goalMl)
            c.actions.refreshAll()
        }
    }

    /** Sets the base goal from the calculator and remembers the body data for later recalculation. */
    fun applyCalculatedGoal(
        profileId: Long,
        body: BodyProfile,
    ) {
        viewModelScope.launch {
            repo.setBaseGoal(profileId, GoalCalculator.recommendedMl(body))
            repo.updateProfileSettings(profileId) { it.copy(bodyProfile = body) }
            c.actions.refreshAll()
        }
    }

    fun createProfile(
        draft: Profile,
        onCreated: (Long) -> Unit = {},
    ) {
        viewModelScope.launch {
            if (!Profiles.canAdd(repo.profilesNow())) return@launch
            val id = repo.createProfile(draft)
            c.actions.refreshAll()
            onCreated(id)
        }
    }

    fun deleteProfile(id: Long) {
        viewModelScope.launch {
            if (requestedProfile.value == id) requestedProfile.value = Profiles.MAIN_ID
            c.actions.deleteProfile(id)
        }
    }

    fun onLocationPermissionGranted() {
        viewModelScope.launch {
            c.weather.captureLocation()
            c.actions.refreshAll()
        }
    }

    fun completeOnboarding(result: OnboardingResult) {
        viewModelScope.launch {
            repo.ensureSeeded()
            repo.setBaseGoal(Profiles.MAIN_ID, result.goalMl)
            repo.setSurface(Surfaces.HOME, result.homeIds)
            repo.updateProfileSettings(Profiles.MAIN_ID) {
                it.copy(defaultGoalMl = result.goalMl, schedule = result.schedule, bodyProfile = result.profile)
            }
            c.settings.update { it.copy(onboardingDone = true, progressOnLockScreen = result.progressOnLockScreen) }
            c.actions.refreshAll()
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
