package de.felixneumann.hydr8m8.ui.settings

import android.Manifest
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.felixneumann.hydr8m8.BuildConfig
import de.felixneumann.hydr8m8.R
import de.felixneumann.hydr8m8.data.AppSettings
import de.felixneumann.hydr8m8.data.ThemeMode
import de.felixneumann.hydr8m8.domain.BodyProfile
import de.felixneumann.hydr8m8.domain.Profile
import de.felixneumann.hydr8m8.domain.ReminderSettings
import de.felixneumann.hydr8m8.domain.Surfaces
import de.felixneumann.hydr8m8.domain.WeatherRules
import de.felixneumann.hydr8m8.notifications.Notifications
import de.felixneumann.hydr8m8.system.AppLanguage
import de.felixneumann.hydr8m8.system.Permissions
import de.felixneumann.hydr8m8.system.rememberPermissionRequest
import de.felixneumann.hydr8m8.ui.ColorDot
import de.felixneumann.hydr8m8.ui.Format
import de.felixneumann.hydr8m8.ui.ProfileSwitcherBar
import de.felixneumann.hydr8m8.ui.components.BodyProfileForm
import de.felixneumann.hydr8m8.ui.components.ChoiceSettingRow
import de.felixneumann.hydr8m8.ui.components.NumberSettingRow
import de.felixneumann.hydr8m8.ui.components.PermissionRows
import de.felixneumann.hydr8m8.ui.components.SectionCard
import de.felixneumann.hydr8m8.ui.components.SettingRow
import de.felixneumann.hydr8m8.ui.components.SwitchRow
import de.felixneumann.hydr8m8.ui.components.TimeSettingRow
import de.felixneumann.hydr8m8.ui.components.WakeScheduleEditor
import de.felixneumann.hydr8m8.ui.displayName
import de.felixneumann.hydr8m8.ui.theme.HydrTheme
import de.felixneumann.hydr8m8.ui.toColor
import de.felixneumann.hydr8m8.update.UpdateState

/** Changes the settings via a pure transform; persisted by the caller. */
typealias SettingsUpdate = ((AppSettings) -> AppSettings) -> Unit

/** Changes the selected profile via a pure transform; persisted by the caller. */
typealias ProfileUpdate = ((Profile) -> Profile) -> Unit

/**
 * Settings tab. With additional profiles it is split: first the settings of the selected profile
 * ("Profile · Oma"), then the app-wide ones.
 */
@Composable
fun SettingsScreen(
    settings: AppSettings,
    profile: Profile,
    profileCount: Int,
    showProfileHeader: Boolean,
    currentGoalMl: Int,
    updateState: UpdateState,
    onUpdate: SettingsUpdate,
    onUpdateProfile: ProfileUpdate,
    onSetGoal: (Int) -> Unit,
    onApplyBody: (BodyProfile) -> Unit,
    onOpenProfiles: () -> Unit,
    onOpenPresets: () -> Unit,
    onOpenSurface: (String) -> Unit,
    onLocationGrant: () -> Unit,
    onCheckForUpdate: () -> Unit,
    onExportBackup: (Uri) -> Unit,
    onImportBackup: (Uri) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(R.string.nav_settings),
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 8.dp),
        )
        ProfileSwitcherBar()
        if (showProfileHeader) {
            GroupHeader(
                stringResource(R.string.settings_profile_header, profile.displayName()),
                profile.color.toColor(),
            )
        }
        GoalSection(profile, currentGoalMl, onSetGoal, onApplyBody)
        SectionCard(title = stringResource(R.string.section_sleep)) {
            WakeScheduleEditor(profile.settings.schedule, { schedule ->
                onUpdateProfile { it.copy(settings = it.settings.copy(schedule = schedule)) }
            })
        }
        ReminderSection(profile, onUpdateProfile)
        if (showProfileHeader) GroupHeader(stringResource(R.string.settings_general_header), null)
        ProfilesSection(profileCount, onOpenProfiles)
        AmountsSection(onOpenPresets, onOpenSurface)
        WeatherSection(settings.weather, onLocationGrant) { change ->
            onUpdate { it.copy(weather = change(it.weather)) }
        }
        ExtrasSection(settings, onUpdate)
        AppearanceSection(settings.themeMode) { mode -> onUpdate { it.copy(themeMode = mode) } }
        UpdateSection(settings, updateState, onUpdate, onCheckForUpdate)
        BackupSection(onExportBackup, onImportBackup)
        SectionCard(title = stringResource(R.string.section_permissions)) { PermissionRows(onLocationGrant) }
        Spacer(Modifier.height(24.dp))
    }
}

/** "● PROFILE · OMA" / "GENERAL" above a group of sections. */
@Composable
private fun GroupHeader(
    text: String,
    dot: Color?,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp, start = 2.dp)) {
        if (dot != null) {
            ColorDot(dot)
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text.uppercase(),
            fontSize = 12.sp,
            letterSpacing = 1.sp,
            fontWeight = FontWeight.SemiBold,
            color = HydrTheme.colors.muted,
        )
    }
}

@Composable
private fun GoalSection(
    profile: Profile,
    goalMl: Int,
    onSetGoal: (Int) -> Unit,
    onApplyBody: (BodyProfile) -> Unit,
) {
    var calculating by remember { mutableStateOf(false) }
    SectionCard(title = stringResource(R.string.section_goal)) {
        NumberSettingRow(
            stringResource(R.string.daily_goal),
            goalMl,
            range = GOAL_RANGE_ML,
            step = 50,
            format = Format::litres,
            onChange = onSetGoal,
            supporting = stringResource(R.string.daily_goal_hint),
        )
        SettingRow(
            stringResource(R.string.calculate_goal),
            "›",
            { calculating = true },
            supporting = stringResource(R.string.calculate_goal_hint),
        )
    }
    if (calculating) {
        GoalCalculatorDialog(
            initial = profile.settings.bodyProfile ?: BodyProfile.DEFAULT,
            onApply = {
                onApplyBody(it)
                calculating = false
            },
            onDismiss = { calculating = false },
        )
    }
}

/** Daily goals that can be set by hand (children need less than adults). */
internal val GOAL_RANGE_ML = 300..5000

@Composable
internal fun GoalCalculatorDialog(
    initial: BodyProfile,
    onApply: (BodyProfile) -> Unit,
    onDismiss: () -> Unit,
) {
    var profile by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.calculate_goal)) },
        text = { BodyProfileForm(profile, { profile = it }, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = { onApply(profile) }) { Text(stringResource(R.string.apply_goal)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun ProfilesSection(
    count: Int,
    onOpenProfiles: () -> Unit,
) {
    SectionCard(title = stringResource(R.string.profiles_title)) {
        SettingRow(
            stringResource(R.string.manage_profiles),
            if (count > 1) "$count ›" else "›",
            onOpenProfiles,
            supporting = stringResource(R.string.manage_profiles_hint),
        )
    }
}

@Composable
private fun AmountsSection(
    onOpenPresets: () -> Unit,
    onOpenSurface: (String) -> Unit,
) {
    SectionCard(title = stringResource(R.string.section_amounts)) {
        SettingRow(stringResource(R.string.preset_library), "›", onOpenPresets)
        HorizontalDivider()
        SettingRow(stringResource(R.string.surface_home), "›", { onOpenSurface(Surfaces.HOME) })
        SettingRow(stringResource(R.string.surface_shortcuts), "›", { onOpenSurface(Surfaces.SHORTCUTS) })
        SettingRow(stringResource(R.string.surface_notification), "›", { onOpenSurface(Surfaces.NOTIFICATION) })
    }
}

/**
 * Reminders of the selected profile. The main profile keeps its reminder switch; an additional
 * profile has one opt-in switch for all its notifications (reminders and milestones), which only
 * come while the phone owner is awake, too.
 */
@Composable
private fun ReminderSection(
    profile: Profile,
    onUpdateProfile: ProfileUpdate,
) {
    val context = LocalContext.current
    val r = profile.settings.reminders
    val onChange: ((ReminderSettings) -> ReminderSettings) -> Unit = { change ->
        onUpdateProfile { it.copy(settings = it.settings.copy(reminders = change(it.settings.reminders))) }
    }
    val permission = rememberPermissionRequest { }
    val minuteUnit = stringResource(R.string.minutes_short)
    val minutesFormat: (Int) -> String = { "$it $minuteUnit" }
    SectionCard(title = stringResource(R.string.section_reminders)) {
        if (profile.isMain) {
            SwitchRow(stringResource(R.string.reminders_enabled), r.enabled, { v -> onChange { it.copy(enabled = v) } })
        } else {
            SwitchRow(
                stringResource(R.string.profile_notifications),
                profile.notificationsEnabled,
                { v ->
                    onUpdateProfile { it.copy(notificationsEnabled = v) }
                    if (v && !Notifications.canPost(context)) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                },
                supporting = stringResource(R.string.profile_notifications_hint, profile.displayName()),
            )
            if (!profile.notificationsEnabled) return@SectionCard
            SettingRow(
                stringResource(R.string.profile_sound_details),
                "›",
                { context.startActivity(Notifications.channelSettingsIntent(context, profile)) },
                supporting = stringResource(R.string.profile_sound_details_hint),
            )
        }
        NumberSettingRow(
            stringResource(R.string.reminder_interval),
            r.intervalMinutes,
            range = 30..240,
            step = 15,
            format = minutesFormat,
            onChange = { v -> onChange { it.copy(intervalMinutes = v) } },
            supporting = stringResource(R.string.reminder_interval_hint),
        )
        SwitchRow(
            stringResource(R.string.halve_when_behind),
            r.halveWhenBehind,
            { v -> onChange { it.copy(halveWhenBehind = v) } },
        )
        NumberSettingRow(
            stringResource(R.string.behind_threshold),
            r.behindThresholdPercent,
            range = 5..50,
            step = 5,
            format = { "$it %" },
            onChange = { v -> onChange { it.copy(behindThresholdPercent = v) } },
        )
        NumberSettingRow(
            stringResource(R.string.quiet_after_wake),
            r.quietAfterWakeMinutes,
            range = 0..120,
            step = 15,
            format = minutesFormat,
            onChange = { v -> onChange { it.copy(quietAfterWakeMinutes = v) } },
        )
        NumberSettingRow(
            stringResource(R.string.snooze_duration),
            r.snoozeMinutes,
            range = 10..120,
            step = 5,
            format = minutesFormat,
            onChange = { v -> onChange { it.copy(snoozeMinutes = v) } },
        )
        SwitchRow(
            stringResource(R.string.respect_dnd),
            r.respectDoNotDisturb,
            { v -> onChange { it.copy(respectDoNotDisturb = v) } },
            supporting = stringResource(R.string.respect_dnd_hint),
        )
    }
}

@Composable
private fun WeatherSection(
    w: WeatherRules,
    onLocationGrant: () -> Unit,
    onChange: ((WeatherRules) -> WeatherRules) -> Unit,
) {
    val context = LocalContext.current
    val locationLauncher = rememberPermissionRequest { granted -> if (granted) onLocationGrant() }
    val bonusFormat: (Int) -> String = { "+" + Format.volume(it) }
    SectionCard(title = stringResource(R.string.section_weather)) {
        SwitchRow(
            stringResource(R.string.weather_enabled),
            w.enabled,
            { v ->
                onChange { it.copy(enabled = v) }
                if (v && !Permissions.locationGranted(context)) {
                    locationLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                }
            },
            supporting = stringResource(R.string.weather_hint),
        )
        NumberSettingRow(
            stringResource(R.string.warm_from),
            w.warmThresholdC.toInt(),
            range = 18..35,
            step = 1,
            format = { "$it °C" },
            onChange = { v -> onChange { it.copy(warmThresholdC = v.toDouble()) } },
        )
        NumberSettingRow(
            stringResource(R.string.warm_bonus),
            w.warmBonusMl,
            range = 50..1000,
            step = 50,
            format = bonusFormat,
            onChange = { v -> onChange { it.copy(warmBonusMl = v) } },
        )
        NumberSettingRow(
            stringResource(R.string.hot_from),
            w.hotThresholdC.toInt(),
            range = 20..45,
            step = 1,
            format = { "$it °C" },
            onChange = { v -> onChange { it.copy(hotThresholdC = v.toDouble()) } },
        )
        NumberSettingRow(
            stringResource(R.string.hot_bonus),
            w.hotBonusMl,
            range = 50..1500,
            step = 50,
            format = bonusFormat,
            onChange = { v -> onChange { it.copy(hotBonusMl = v) } },
        )
    }
}

@Composable
private fun ExtrasSection(
    settings: AppSettings,
    onUpdate: SettingsUpdate,
) {
    SectionCard(title = stringResource(R.string.section_extras)) {
        TimeSettingRow(
            stringResource(R.string.day_start),
            settings.dayStart,
            { t -> onUpdate { it.copy(dayStart = t) } },
            supporting = stringResource(R.string.day_start_hint),
        )
        SwitchRow(
            stringResource(R.string.live_update),
            settings.liveUpdateEnabled,
            { v -> onUpdate { it.copy(liveUpdateEnabled = v) } },
            supporting = stringResource(R.string.live_update_hint),
        )
        SwitchRow(
            stringResource(R.string.progress_lock_screen),
            settings.progressOnLockScreen,
            { v -> onUpdate { it.copy(progressOnLockScreen = v) } },
            supporting = stringResource(R.string.progress_lock_screen_hint),
            enabled = settings.liveUpdateEnabled,
        )
        SwitchRow(
            stringResource(R.string.sounds),
            settings.soundsEnabled,
            { v -> onUpdate { it.copy(soundsEnabled = v) } },
            supporting = stringResource(R.string.sounds_hint),
        )
    }
}

@Composable
private fun AppearanceSection(
    themeMode: ThemeMode,
    onThemeMode: (ThemeMode) -> Unit,
) {
    val context = LocalContext.current
    SectionCard(title = stringResource(R.string.section_appearance)) {
        ChoiceSettingRow(
            stringResource(R.string.design),
            ThemeMode.entries.map { it to stringResource(themeLabel(it)) },
            themeMode,
            onThemeMode,
        )
        ChoiceSettingRow(
            stringResource(R.string.language),
            AppLanguage.supported.map { it to languageLabel(it) },
            AppLanguage.current(context),
            { AppLanguage.set(context, it) },
        )
    }
}

@Composable
private fun UpdateSection(
    settings: AppSettings,
    state: UpdateState,
    onUpdate: SettingsUpdate,
    onCheck: () -> Unit,
) {
    SectionCard(title = stringResource(R.string.section_updates)) {
        SwitchRow(
            stringResource(R.string.auto_update_check),
            settings.autoUpdateCheck,
            { v -> onUpdate { it.copy(autoUpdateCheck = v) } },
            supporting = stringResource(R.string.auto_update_check_hint),
        )
        SettingRow(
            stringResource(R.string.check_updates),
            updateStatusText(state),
            onCheck,
            supporting = stringResource(R.string.installed_version, BuildConfig.VERSION_NAME),
        )
    }
}

@Composable
private fun updateStatusText(state: UpdateState): String =
    when (state) {
        UpdateState.Idle -> "›"
        UpdateState.Checking -> stringResource(R.string.update_checking)
        is UpdateState.UpToDate -> stringResource(R.string.update_up_to_date)
        is UpdateState.Available -> stringResource(R.string.update_available_short, state.release.version.toString())
        is UpdateState.Downloading -> "${(state.progress * 100).toInt()} %"
        is UpdateState.ReadyToInstall -> stringResource(R.string.update_ready_short)
        is UpdateState.Failed -> stringResource(R.string.update_failed_short)
    }

private fun themeLabel(mode: ThemeMode): Int =
    when (mode) {
        ThemeMode.SYSTEM -> R.string.theme_system
        ThemeMode.LIGHT -> R.string.theme_light
        ThemeMode.DARK -> R.string.theme_dark
    }

/** Language names are shown in their own language; "system" is localized. */
@Composable
private fun languageLabel(tag: String): String =
    when (tag) {
        "de" -> "Deutsch"
        "en" -> "English"
        else -> stringResource(R.string.language_system)
    }
