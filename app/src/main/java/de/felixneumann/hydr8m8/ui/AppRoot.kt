package de.felixneumann.hydr8m8.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import de.felixneumann.hydr8m8.R
import de.felixneumann.hydr8m8.data.AppSettings
import de.felixneumann.hydr8m8.domain.Entry
import de.felixneumann.hydr8m8.domain.MateMood
import de.felixneumann.hydr8m8.domain.Preset
import de.felixneumann.hydr8m8.domain.Profile
import de.felixneumann.hydr8m8.domain.Profiles
import de.felixneumann.hydr8m8.domain.Surfaces
import de.felixneumann.hydr8m8.ui.calendar.CalendarScreen
import de.felixneumann.hydr8m8.ui.entry.EntrySheet
import de.felixneumann.hydr8m8.ui.navigation.BottomBar
import de.felixneumann.hydr8m8.ui.navigation.Routes
import de.felixneumann.hydr8m8.ui.navigation.subTitle
import de.felixneumann.hydr8m8.ui.navigation.tabs
import de.felixneumann.hydr8m8.ui.onboarding.OnboardingScreen
import de.felixneumann.hydr8m8.ui.settings.PresetLibraryScreen
import de.felixneumann.hydr8m8.ui.settings.ProfileEditScreen
import de.felixneumann.hydr8m8.ui.settings.ProfilesScreen
import de.felixneumann.hydr8m8.ui.settings.SettingsScreen
import de.felixneumann.hydr8m8.ui.settings.ShortcutSlotsEditorScreen
import de.felixneumann.hydr8m8.ui.settings.SurfaceEditorScreen
import de.felixneumann.hydr8m8.ui.stats.StatsScreen
import de.felixneumann.hydr8m8.ui.today.TodayScreen
import de.felixneumann.hydr8m8.ui.update.UpdateDialog
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** What the entry sheet is opened for: a new entry on [date] or editing [entry]. */
private data class SheetRequest(
    val date: LocalDate,
    val entry: Entry? = null,
)

@Suppress("ktlint:compose:vm-forwarding-check") // App root shares the activity ViewModel.
@Composable
fun AppRoot(vm: MainViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val view by vm.view.collectAsStateWithLifecycle()
    val presets by vm.presets.collectAsStateWithLifecycle()
    val homePresets by vm.homePresets.collectAsStateWithLifecycle()
    val profiles by vm.profiles.collectAsStateWithLifecycle()

    val s = settings ?: return
    val v = view ?: return

    val cloudOffer by vm.cloudOffer.collectAsStateWithLifecycle()
    cloudOffer?.let { offer ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.cloud_offer_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.cloud_offer_text,
                        Format.date(
                            Instant.ofEpochMilli(
                                offer.preview.exportedAtMillis,
                            ).atZone(ZoneId.systemDefault()).toLocalDate(),
                        ),
                        offer.preview.appVersion,
                        offer.preview.profileCount,
                        offer.preview.entryCount,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = vm::restoreCloudOffer) { Text(stringResource(R.string.cloud_offer_restore)) }
            },
            dismissButton = {
                TextButton(onClick = vm::declineCloudOffer) { Text(stringResource(R.string.cloud_offer_fresh)) }
            },
        )
    }

    if (!s.onboardingDone) {
        OnboardingScreen(
            initialHomePresets = homePresets,
            library = presets,
            onFinish = vm::completeOnboarding,
            onLocationGrant = vm::onLocationPermissionGranted,
            onCreatePreset = vm::createPreset,
        )
        return
    }
    val switcher = ProfileSwitcher(Profiles.selectable(profiles), v.profile, vm::selectProfile)
    CompositionLocalProvider(LocalProfileSwitcher provides switcher) {
        ProfileAccent(switcher.foreign) {
            MainScaffold(vm, v, s, profiles, presets, homePresets)
        }
    }

    val updateState by vm.updateState.collectAsStateWithLifecycle()
    val updateDialog by vm.updateDialogVisible.collectAsStateWithLifecycle()
    if (updateDialog) {
        UpdateDialog(
            state = updateState,
            onDownload = vm::downloadUpdate,
            onInstall = vm::installUpdate,
            onRetryCheck = vm::checkForUpdates,
            onDismiss = vm::dismissUpdate,
        )
    }
}

@Suppress("ktlint:compose:vm-forwarding-check") // App root: both composables use the activity ViewModel.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScaffold(
    vm: MainViewModel,
    view: ProfileView,
    settings: AppSettings,
    profiles: List<Profile>,
    presets: List<Preset>,
    homePresets: List<Preset>,
) {
    val history = view.history
    val profile = view.profile
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val isTab = tabs.any { it.route == route } || route == null
    val snackbar = remember { SnackbarHostState() }
    val nextReminder by vm.nextReminder.collectAsStateWithLifecycle()
    val updateState by vm.updateState.collectAsStateWithLifecycle()
    var sheet by remember { mutableStateOf<SheetRequest?>(null) }
    val resources = LocalResources.current
    val switcher = LocalProfileSwitcher.current

    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        vm.events.collect { event ->
            snackbar.currentSnackbarData?.dismiss()
            scope.launch {
                when (event) {
                    is UiEvent.Logged -> {
                        val volume = Format.volume(event.totalMl)
                        val message =
                            if (event.count > 1) {
                                resources.getString(
                                    if (event.profile != null) R.string.logged_many_profile else R.string.logged_many,
                                    volume,
                                    event.count,
                                    event.profile?.name ?: "",
                                )
                            } else {
                                event.profile?.let {
                                    resources.getString(R.string.logged_snackbar_profile, volume, it.name ?: "")
                                }
                                    ?: resources.getString(R.string.logged_snackbar, volume)
                            }
                        val result =
                            snackbar.showSnackbar(
                                message = message,
                                actionLabel = resources.getString(R.string.undo),
                                duration = SnackbarDuration.Short,
                            )
                        if (result == SnackbarResult.ActionPerformed) vm.undo()
                    }

                    is UiEvent.Notice -> {
                        snackbar.showSnackbar(resources.getString(event.messageRes))
                    }

                    is UiEvent.Undone -> {
                        snackbar.showSnackbar(
                            event.undone?.let(resources::undoMessage)
                                ?: resources.getString(R.string.undo_nothing),
                        )
                    }
                }
            }
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            if (!isTab) {
                TopAppBar(
                    title = { Text(stringResource(subTitle(route, backStack?.arguments?.getString("key")))) },
                    navigationIcon = {
                        IconButton(onClick = { nav.popBackStack() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                )
            }
        },
        bottomBar = { if (isTab) BottomBar(nav, route) },
        floatingActionButton = {
            if (route == Routes.TODAY || route == null) {
                FloatingActionButton(
                    onClick = { sheet = SheetRequest(history.today) },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) { Icon(Icons.Default.Add, stringResource(R.string.add_custom)) }
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = Routes.TODAY, modifier = Modifier.padding(padding)) {
            composable(Routes.TODAY) {
                val window = profile.settings.schedule.windowFor(history.today, ZoneId.systemDefault())
                val today = history.todaySummary
                TodayScreen(
                    date = history.today,
                    today = today,
                    streak = history.streak,
                    mood = MateMood.of(Instant.now(), window, today.waterMl, today.goalMl, today.hasAlcohol),
                    nextReminder = nextReminder,
                    homePresets = homePresets,
                    onPresetClick = vm::logPreset,
                    onConfigureHome = { nav.navigate(Routes.surface(Surfaces.HOME)) },
                )
            }
            composable(Routes.CALENDAR) {
                CalendarScreen(
                    history = history,
                    onEditEntry = { sheet = SheetRequest(history.today, it) },
                    onAddForDay = { sheet = SheetRequest(it) },
                )
            }
            composable(Routes.STATS) { StatsScreen(history, presets = presets) }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    settings = settings,
                    profile = profile,
                    profileCount = profiles.size,
                    showProfileHeader = switcher.visible,
                    currentGoalMl = history.todaySummary.goal.baseMl,
                    updateState = updateState,
                    onUpdate = vm::updateSettings,
                    onUpdateProfile = { transform -> vm.updateProfile(profile.id, transform) },
                    onSetGoal = { vm.setBaseGoal(profile.id, it) },
                    onApplyBody = { vm.applyCalculatedGoal(profile.id, it) },
                    onOpenProfiles = { nav.navigate(Routes.PROFILES) },
                    onOpenPresets = { nav.navigate(Routes.PRESETS) },
                    onOpenSurface = { nav.navigate(Routes.surface(it)) },
                    onLocationGrant = vm::onLocationPermissionGranted,
                    onCheckForUpdate = vm::checkForUpdates,
                    onExportBackup = vm::exportBackup,
                    onImportBackup = vm::readBackup,
                )
            }
            composable(Routes.PRESETS) {
                PresetLibraryScreen(presets = presets, onSave = { vm.savePreset(it) }, onDelete = vm::deletePreset)
            }
            composable(Routes.SURFACE) { entry ->
                val key = entry.arguments?.getString("key") ?: Surfaces.HOME
                if (key == Surfaces.SHORTCUTS && profiles.size > 1) {
                    val slots by vm.shortcutSlots.collectAsStateWithLifecycle()
                    ShortcutSlotsEditorScreen(
                        slots = slots,
                        library = presets,
                        profiles = profiles,
                        onChange = vm::setShortcutSlots,
                    )
                } else {
                    val selected by remember(key) { vm.surface(key) }.collectAsStateWithLifecycle()
                    SurfaceEditorScreen(key, selected, presets, onChange = {
                        vm.setSurface(key, it)
                    }, onCreatePreset = vm::createPreset)
                }
            }
            composable(Routes.PROFILES) {
                ProfilesScreen(
                    profiles = profiles,
                    rememberSelection = settings.rememberSelectedProfile,
                    onRememberSelectionChange = { v -> vm.updateSettings { it.copy(rememberSelectedProfile = v) } },
                    onToggleActive = { id, active -> vm.updateProfile(id) { it.copy(active = active) } },
                    onOpen = { nav.navigate(Routes.profile(it)) },
                    onAdd = { nav.navigate(Routes.profile(Routes.NEW_PROFILE)) },
                )
            }
            composable(Routes.PROFILE) { entry ->
                val id = entry.arguments?.getString("id")?.toLongOrNull() ?: Routes.NEW_PROFILE
                val main = profiles.firstOrNull { it.isMain }
                ProfileEditScreen(
                    existing = profiles.firstOrNull { it.id == id },
                    template = main,
                    usedColors = profiles.map { it.color },
                    onCreate = { draft -> vm.createProfile(draft) { nav.popBackStack() } },
                    onSave = { updated ->
                        vm.updateProfile(updated.id) { updated }
                        nav.popBackStack()
                    },
                    onDelete = {
                        vm.deleteProfile(id)
                        nav.popBackStack()
                    },
                )
            }
        }
    }

    val pendingBackup by vm.pendingBackup.collectAsStateWithLifecycle()
    pendingBackup?.let { pending ->
        AlertDialog(
            onDismissRequest = vm::cancelImport,
            title = { Text(stringResource(R.string.backup_import_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.backup_import_text,
                        Format.date(
                            Instant.ofEpochMilli(
                                pending.preview.exportedAtMillis,
                            ).atZone(ZoneId.systemDefault()).toLocalDate(),
                        ),
                        pending.preview.appVersion,
                        pending.preview.profileCount,
                        pending.preview.entryCount,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = vm::confirmImport) { Text(stringResource(R.string.backup_import_confirm)) }
            },
            dismissButton = { TextButton(onClick = vm::cancelImport) { Text(stringResource(R.string.cancel)) } },
        )
    }

    sheet?.let { request ->
        EntrySheet(
            initialDate = request.date,
            today = history.today,
            editing = request.entry,
            forProfile = switcher.foreign,
            presets = presets.filter { !it.hidden },
            onDismiss = { sheet = null },
            onSave = { draft ->
                val editing = request.entry
                if (editing == null) {
                    if (draft.endAt != null) {
                        vm.logSpread(
                            draft.kind,
                            draft.volumeMl,
                            draft.abvPercent,
                            draft.icon,
                            draft.at,
                            draft.endAt,
                            draft.stepMinutes,
                        )
                    } else {
                        vm.log(draft.kind, draft.volumeMl, draft.abvPercent, draft.icon, draft.at)
                    }
                    if (draft.saveAsFavorite) {
                        vm.savePreset(
                            Preset(
                                0,
                                draft.kind,
                                draft.volumeMl,
                                draft.abvPercent,
                                draft.icon,
                                null,
                                false,
                                0,
                                draft.favoriteName,
                            ),
                            addToSurface = Surfaces.HOME,
                        )
                    }
                } else {
                    vm.updateEntry(
                        editing.copy(
                            kind = draft.kind,
                            volumeMl = draft.volumeMl,
                            abvPercent = draft.abvPercent,
                            icon = draft.icon,
                            at = draft.at,
                        ),
                    )
                }
                sheet = null
            },
            onDelete =
                request.entry?.let { e ->
                    {
                        vm.deleteEntryById(e.id)
                        sheet = null
                    }
                },
        )
    }
}
