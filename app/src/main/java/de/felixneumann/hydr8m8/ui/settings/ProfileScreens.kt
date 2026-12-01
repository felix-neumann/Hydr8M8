package de.felixneumann.hydr8m8.ui.settings

import android.Manifest
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.felixneumann.hydr8m8.R
import de.felixneumann.hydr8m8.data.ShortcutSlot
import de.felixneumann.hydr8m8.domain.BodyProfile
import de.felixneumann.hydr8m8.domain.GoalCalculator
import de.felixneumann.hydr8m8.domain.Preset
import de.felixneumann.hydr8m8.domain.Profile
import de.felixneumann.hydr8m8.domain.ProfileColor
import de.felixneumann.hydr8m8.domain.ProfileSettings
import de.felixneumann.hydr8m8.domain.Profiles
import de.felixneumann.hydr8m8.domain.Surfaces
import de.felixneumann.hydr8m8.domain.WakeSchedule
import de.felixneumann.hydr8m8.notifications.Notifications
import de.felixneumann.hydr8m8.system.rememberPermissionRequest
import de.felixneumann.hydr8m8.ui.ColorDot
import de.felixneumann.hydr8m8.ui.Format
import de.felixneumann.hydr8m8.ui.components.BodyProfileForm
import de.felixneumann.hydr8m8.ui.components.DrinkIconView
import de.felixneumann.hydr8m8.ui.components.HintText
import de.felixneumann.hydr8m8.ui.components.NumberSettingRow
import de.felixneumann.hydr8m8.ui.components.PresetPickerDialog
import de.felixneumann.hydr8m8.ui.components.SectionCard
import de.felixneumann.hydr8m8.ui.components.SwitchRow
import de.felixneumann.hydr8m8.ui.components.WakeScheduleEditor
import de.felixneumann.hydr8m8.ui.displayName
import de.felixneumann.hydr8m8.ui.onColor
import de.felixneumann.hydr8m8.ui.toColor

// -------------------------------------------------------------------- profile list

/**
 * Settings → Profiles: all profiles with an "active" switch, adding new ones (up to
 * [Profiles.MAX]) and whether the app remembers the selected profile.
 */
@Composable
fun ProfilesScreen(
    profiles: List<Profile>,
    rememberSelection: Boolean,
    onRememberSelectionChange: (Boolean) -> Unit,
    onToggleActive: (Long, Boolean) -> Unit,
    onOpen: (Long) -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HintText(stringResource(R.string.profiles_hint))
        SectionCard(title = stringResource(R.string.profiles_count, profiles.size, Profiles.MAX)) {
            Profiles.sorted(profiles).forEach { p -> ProfileRow(p, onToggleActive, onOpen) }
            if (Profiles.canAdd(profiles)) {
                TextButton(onClick = onAdd) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.add_profile))
                }
            } else {
                Text(
                    stringResource(R.string.profiles_max_reached, Profiles.MAX),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
        }
        SectionCard {
            SwitchRow(
                stringResource(R.string.remember_profile),
                rememberSelection,
                onRememberSelectionChange,
                supporting = stringResource(R.string.remember_profile_hint),
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun ProfileRow(
    profile: Profile,
    onToggleActive: (Long, Boolean) -> Unit,
    onOpen: (Long) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onOpen(profile.id) }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ColorDot(profile.color.toColor(), size = 12)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(profile.displayName(), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            val status =
                when {
                    profile.isMain -> stringResource(R.string.profile_main)
                    !profile.active -> stringResource(R.string.profile_inactive)
                    profile.notificationsEnabled -> stringResource(R.string.profile_notifications_on)
                    else -> stringResource(R.string.profile_notifications_off)
                }
            Text(status, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!profile.isMain) {
            Switch(checked = profile.active, onCheckedChange = { onToggleActive(profile.id, it) })
        }
    }
}

// -------------------------------------------------------------------- create / edit

/**
 * Creates a profile on one page (name, color, goal, wake times, notifications) or edits an
 * existing one (name, color, delete). Goal, wake times and reminders of an existing profile are
 * changed in the Settings tab while it is selected.
 */
@Composable
fun ProfileEditScreen(
    existing: Profile?,
    template: Profile?,
    usedColors: List<ProfileColor>,
    onCreate: (Profile) -> Unit,
    onSave: (Profile) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (existing == null) {
        CreateProfile(template, usedColors, onCreate, modifier)
    } else {
        EditProfile(existing, onSave, onDelete, modifier)
    }
}

@Composable
private fun CreateProfile(
    template: Profile?,
    usedColors: List<ProfileColor>,
    onCreate: (Profile) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var name by rememberSaveable { mutableStateOf("") }
    var color by remember { mutableStateOf(Profiles.nextColor(usedColors)) }
    var useCalculator by rememberSaveable { mutableStateOf(true) }
    var body by remember { mutableStateOf(BodyProfile.DEFAULT) }
    var manualGoal by rememberSaveable { mutableStateOf(ProfileSettings.DEFAULT_GOAL_ML) }
    var schedule by remember { mutableStateOf(template?.settings?.schedule ?: WakeSchedule.DEFAULT) }
    var notifications by rememberSaveable { mutableStateOf(false) }
    val permission = rememberPermissionRequest { }

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionCard {
            NameField(name) { name = it }
            ColorPicker(color, onSelect = { color = it })
        }
        SectionCard(title = stringResource(R.string.section_goal)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !useCalculator,
                    onClick = { useCalculator = false },
                    label = { Text(stringResource(R.string.goal_manual)) },
                )
                FilterChip(
                    selected = useCalculator,
                    onClick = { useCalculator = true },
                    label = { Text(stringResource(R.string.calculate_goal)) },
                )
            }
            if (useCalculator) {
                BodyProfileForm(body, { body = it })
            } else {
                NumberSettingRow(
                    stringResource(R.string.daily_goal),
                    manualGoal,
                    range = GOAL_RANGE_ML,
                    step = 50,
                    format = Format::litres,
                    onChange = { manualGoal = it },
                )
            }
        }
        SectionCard(title = stringResource(R.string.section_sleep)) {
            WakeScheduleEditor(schedule, { schedule = it })
        }
        SectionCard {
            SwitchRow(
                stringResource(R.string.profile_notifications),
                notifications,
                { v ->
                    notifications = v
                    if (v && !Notifications.canPost(context)) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                },
                supporting =
                    stringResource(
                        R.string.profile_notifications_hint,
                        name.trim().ifBlank {
                            stringResource(R.string.profile_this)
                        },
                    ),
            )
        }
        val cleanName = Profiles.cleanName(name)
        Button(
            onClick = {
                val goal = if (useCalculator) GoalCalculator.recommendedMl(body) else manualGoal
                onCreate(
                    Profile(
                        id = 0,
                        name = cleanName,
                        color = color,
                        active = true,
                        notificationsEnabled = notifications,
                        settings =
                            ProfileSettings(
                                defaultGoalMl = goal,
                                schedule = schedule,
                                bodyProfile = body.takeIf { useCalculator },
                            ),
                    ),
                )
            },
            enabled = cleanName != null,
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text(stringResource(R.string.create_profile), fontWeight = FontWeight.Bold) }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun EditProfile(
    profile: Profile,
    onSave: (Profile) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var name by rememberSaveable(profile.id) { mutableStateOf(profile.name.orEmpty()) }
    var color by remember(profile.id) { mutableStateOf(profile.color) }
    var confirmDelete by remember { mutableStateOf(false) }
    val defaultName = stringResource(R.string.profile_main_default)

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionCard {
            NameField(name, placeholder = if (profile.isMain) defaultName else null) { name = it }
            if (!profile.isMain) ColorPicker(color, onSelect = { color = it })
        }
        HintText(stringResource(R.string.profile_edit_hint))
        val cleanName = Profiles.cleanName(name)
        Button(
            onClick = { onSave(profile.copy(name = cleanName, color = color)) },
            enabled = profile.isMain || cleanName != null,
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text(stringResource(R.string.save), fontWeight = FontWeight.Bold) }
        if (!profile.isMain) {
            TextButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.delete_profile), color = MaterialTheme.colorScheme.error)
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.delete_profile_title, profile.displayName())) },
            text = { Text(stringResource(R.string.delete_profile_text)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete()
                }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun NameField(
    name: String,
    placeholder: String? = null,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = name,
        onValueChange = { onChange(it.take(Profiles.MAX_NAME_LENGTH)) },
        label = { Text(stringResource(R.string.profile_name)) },
        placeholder = placeholder?.let { { Text(it) } },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ColorPicker(
    selected: ProfileColor,
    onSelect: (ProfileColor) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.padding(top = 12.dp, bottom = 8.dp)) {
        Text(
            stringResource(R.string.profile_color),
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 6.dp),
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ProfileColor.selectable.forEach { c ->
                val isSelected = c == selected
                Box(
                    Modifier
                        .size(32.dp)
                        .then(
                            if (isSelected) {
                                Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                            } else {
                                Modifier
                            },
                        ).padding(4.dp)
                        .background(c.toColor(), CircleShape)
                        .clickable { onSelect(c) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSelected) Text("✓", color = c.onColor(), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

// -------------------------------------------------------------------- shortcuts

/**
 * Launcher shortcut editor once there are additional profiles: every slot is a preset plus the
 * profile it logs for, so the same amount can be offered for two people.
 */
@Composable
fun ShortcutSlotsEditorScreen(
    slots: List<ShortcutSlot>,
    library: List<Preset>,
    profiles: List<Profile>,
    onChange: (List<Pair<Long, Long>>) -> Unit,
    modifier: Modifier = Modifier,
) {
    var picking by remember { mutableStateOf(false) }
    val pairs = slots.map { it.preset.id to it.profileId }
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HintText(stringResource(R.string.surface_shortcuts_hint, Surfaces.MAX_SHORTCUTS))
        SectionCard {
            slots.forEachIndexed { index, slot ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    DrinkIconView(slot.preset.icon)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        Format.presetDisplay(slot.preset),
                        Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    ProfilePicker(profiles, slot.profileId) { id ->
                        onChange(pairs.mapIndexed { i, p -> if (i == index) p.first to id else p })
                    }
                    IconButton(onClick = {
                        val list = pairs.toMutableList()
                        list.add(index - 1, list.removeAt(index))
                        onChange(list)
                    }, enabled = index > 0) {
                        Icon(Icons.Default.ArrowUpward, contentDescription = stringResource(R.string.move_up))
                    }
                    IconButton(onClick = { onChange(pairs.filterIndexed { i, _ -> i != index }) }) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.remove))
                    }
                }
            }
            val canAdd = slots.size < Surfaces.MAX_SHORTCUTS
            TextButton(onClick = { picking = true }, enabled = canAdd) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(
                    if (canAdd) {
                        stringResource(R.string.add_amount)
                    } else {
                        stringResource(R.string.max_reached, Surfaces.MAX_SHORTCUTS)
                    },
                )
            }
        }
    }
    if (picking) {
        PresetPickerDialog(
            presets = library.filterNot { it.hidden },
            onPick = {
                onChange(pairs + (it.id to Profiles.MAIN_ID))
                picking = false
            },
            onDismiss = { picking = false },
        )
    }
}

@Composable
private fun ProfilePicker(
    profiles: List<Profile>,
    selectedId: Long,
    onSelect: (Long) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val selected = profiles.firstOrNull { it.id == selectedId }
    Box {
        // Text in the slot's own profile color, not the accent of the profile selected in the app.
        val color = selected?.color?.toColor() ?: Color.Gray
        TextButton(onClick = { open = true }, colors = ButtonDefaults.textButtonColors(contentColor = color)) {
            ColorDot(color)
            Spacer(Modifier.width(6.dp))
            Text(selected?.displayName() ?: "–", maxLines = 1)
            Text(" ▾")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Profiles.sorted(profiles).forEach { p ->
                DropdownMenuItem(
                    text = { Text(p.displayName()) },
                    leadingIcon = { ColorDot(p.color.toColor()) },
                    onClick = {
                        open = false
                        onSelect(p.id)
                    },
                )
            }
        }
    }
}
