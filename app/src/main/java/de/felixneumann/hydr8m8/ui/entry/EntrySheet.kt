package de.felixneumann.hydr8m8.ui.entry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.felixneumann.hydr8m8.R
import de.felixneumann.hydr8m8.domain.BuiltInPresets
import de.felixneumann.hydr8m8.domain.DrinkIcon
import de.felixneumann.hydr8m8.domain.DrinkKind
import de.felixneumann.hydr8m8.domain.Entry
import de.felixneumann.hydr8m8.domain.Preset
import de.felixneumann.hydr8m8.domain.Profile
import de.felixneumann.hydr8m8.domain.TimeSpread
import de.felixneumann.hydr8m8.ui.ColorDot
import de.felixneumann.hydr8m8.ui.Format
import de.felixneumann.hydr8m8.ui.components.DatePickerDialogFor
import de.felixneumann.hydr8m8.ui.components.DrinkForm
import de.felixneumann.hydr8m8.ui.components.DrinkIconView
import de.felixneumann.hydr8m8.ui.components.PresetNameField
import de.felixneumann.hydr8m8.ui.components.TimePickerDialog
import de.felixneumann.hydr8m8.ui.components.rememberDrinkDraft
import de.felixneumann.hydr8m8.ui.displayName
import de.felixneumann.hydr8m8.ui.toColor
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

private const val MAX_STEP_DIGITS = 3
private const val MAX_PREVIEW_TIMES = 8

/** Result of the entry sheet. */
data class EntryDraft(
    val kind: DrinkKind,
    val volumeMl: Int,
    val abvPercent: Double?,
    val icon: DrinkIcon,
    val at: Instant,
    val saveAsFavorite: Boolean,
    /** Name for the new favorite, if any. */
    val favoriteName: String? = null,
    /** Set when the amount is spread over a period: [at] is the start, one portion every [stepMinutes]. */
    val endAt: Instant? = null,
    val stepMinutes: Int = TimeSpread.DEFAULT_STEP_MINUTES,
)

/**
 * Bottom sheet to add a custom amount, back-date an entry ([initialDate]) or edit [editing].
 * The drink itself is edited with the shared [DrinkForm].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EntrySheet(
    initialDate: LocalDate,
    today: LocalDate,
    onDismiss: () -> Unit,
    onSave: (EntryDraft) -> Unit,
    modifier: Modifier = Modifier,
    editing: Entry? = null,
    onDelete: (() -> Unit)? = null,
    forProfile: Profile? = null,
    presets: List<Preset> = emptyList(),
) {
    val zone = ZoneId.systemDefault()
    val defaultIcon = BuiltInPresets.defaultIcon(DrinkKind.WATER)
    val drink =
        rememberDrinkDraft(
            kind = editing?.kind ?: DrinkKind.WATER,
            icon = editing?.icon ?: defaultIcon,
            volumeMl = editing?.volumeMl ?: BuiltInPresets.templateFor(defaultIcon)!!.volumeMl,
            abvPercent = editing?.abvPercent,
        )
    var date by remember { mutableStateOf(editing?.at?.atZone(zone)?.toLocalDate() ?: initialDate) }
    var time by remember {
        mutableStateOf(
            editing?.at?.atZone(zone)?.toLocalTime()?.withSecond(0)?.withNano(0)
                ?: if (initialDate == today) LocalTime.now().withSecond(0).withNano(0) else LocalTime.NOON,
        )
    }
    var favorite by remember { mutableStateOf(false) }
    var favoriteName by remember { mutableStateOf("") }
    var showDate by remember { mutableStateOf(false) }
    var showTime by remember { mutableStateOf(false) }
    var showEnd by remember { mutableStateOf(false) }
    var spread by remember { mutableStateOf(false) }
    var endTime by remember { mutableStateOf(time) }
    var stepText by remember { mutableStateOf(TimeSpread.DEFAULT_STEP_MINUTES.toString()) }
    val step = TimeSpread.clampStep(stepText.toIntOrNull() ?: TimeSpread.DEFAULT_STEP_MINUTES)
    val startAt = date.atTime(time).atZone(zone).toInstant()
    // A period never reaches into the future: its end is limited to "now".
    val endAt =
        date.atTime(endTime).atZone(zone).toInstant().let { end ->
            val now = Instant.now()
            if (end.isAfter(now)) maxOf(now, startAt) else end
        }
    val validPeriod = !spread || endAt.isAfter(startAt)
    val portions = if (spread && validPeriod) TimeSpread.split(drink.volumeMl, startAt, endAt, step) else emptyList()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = modifier,
    ) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding(),
        ) {
            if (forProfile != null) {
                // Second guard against logging for the wrong person.
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
                    ColorDot(forProfile.color.toColor())
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(R.string.entry_for_profile, forProfile.displayName()),
                        color = forProfile.color.toColor(),
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            if (editing == null) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                    listOf(false, true).forEachIndexed { i, isSpread ->
                        SegmentedButton(
                            selected = spread == isSpread,
                            onClick = {
                                if (isSpread && !spread) {
                                    // Sensible default period: the last two hours (or noon to 14:00 on past days).
                                    if (date == today) {
                                        endTime = LocalTime.now().withSecond(0).withNano(0)
                                        time = endTime.minusHours(2).takeIf { it < endTime } ?: LocalTime.MIDNIGHT
                                    } else {
                                        time = LocalTime.NOON
                                        endTime = LocalTime.NOON.plusHours(2)
                                    }
                                }
                                spread = isSpread
                                drink.changeSpread(isSpread)
                            },
                            shape = SegmentedButtonDefaults.itemShape(i, 2),
                        ) {
                            Text(
                                stringResource(if (isSpread) R.string.entry_mode_period else R.string.entry_mode_point),
                            )
                        }
                    }
                }
            }
            if (editing == null && presets.isNotEmpty()) {
                Text(
                    stringResource(R.string.saved_amounts),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
                ) {
                    items(presets, key = { it.id }) { preset ->
                        FilterChip(
                            selected =
                                drink.kind == preset.kind && drink.icon == preset.icon &&
                                    drink.volumeMl == preset.volumeMl,
                            onClick = { drink.load(preset) },
                            label = { Text(Format.presetDisplay(preset)) },
                            leadingIcon = { DrinkIconView(preset.icon, size = 20.dp) },
                        )
                    }
                }
            }
            DrinkForm(drink, showStepButtons = true)

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { showDate = true }) {
                    Text("📅 " + if (date == today) stringResource(R.string.today) else Format.date(date))
                }
                TextButton(onClick = { showTime = true }) { Text("🕘 " + Format.time(time)) }
                if (spread) TextButton(onClick = { showEnd = true }) { Text("→ " + Format.time(endTime)) }
            }
            if (spread) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(stringResource(R.string.spread_every))
                    OutlinedTextField(
                        value = stepText,
                        onValueChange = { stepText = it.filter(Char::isDigit).take(MAX_STEP_DIGITS) },
                        modifier = Modifier.width(84.dp),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    Text(stringResource(R.string.minutes_short))
                }
                Text(
                    when {
                        !validPeriod -> {
                            stringResource(R.string.spread_invalid)
                        }

                        else -> {
                            pluralStringResource(
                                R.plurals.spread_preview,
                                portions.size,
                                portions.size,
                                step,
                                Format.volume(portions.first().volumeMl),
                            ) + "\n" + portions.take(MAX_PREVIEW_TIMES).joinToString(" · ") { Format.time(it.at) } +
                                if (portions.size > MAX_PREVIEW_TIMES) " …" else ""
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color =
                        if (validPeriod) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            if (editing == null && !spread) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = favorite, onCheckedChange = { favorite = it })
                    Text(stringResource(R.string.save_as_favorite))
                }
                if (favorite) PresetNameField(favoriteName, { favoriteName = it })
            }

            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    onSave(
                        EntryDraft(
                            kind = drink.kind,
                            volumeMl = drink.volumeMl,
                            abvPercent = drink.storedAbv,
                            icon = drink.icon,
                            at = startAt,
                            saveAsFavorite = favorite && !spread,
                            favoriteName = favoriteName.trim().ifBlank { null },
                            endAt = if (spread) endAt else null,
                            stepMinutes = step,
                        ),
                    )
                },
                enabled = validPeriod,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                val label =
                    if (editing == null && forProfile != null) {
                        stringResource(R.string.add_volume_for, Format.volume(drink.volumeMl), forProfile.displayName())
                    } else if (editing == null) {
                        stringResource(R.string.add_volume, Format.volume(drink.volumeMl))
                    } else {
                        stringResource(R.string.save)
                    }
                Text(label, fontWeight = FontWeight.Bold)
            }
            if (onDelete != null) {
                TextButton(onClick = onDelete, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.delete_entry), color = MaterialTheme.colorScheme.error)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showDate) {
        DatePickerDialogFor(
            initial = date,
            maxDate = today,
            onConfirm = {
                date = it
                showDate = false
            },
            onDismiss = { showDate = false },
        )
    }
    if (showTime) {
        TimePickerDialog(
            initial = time,
            onConfirm = {
                time = it
                showTime = false
            },
            onDismiss = { showTime = false },
        )
    }
    if (showEnd) {
        TimePickerDialog(
            initial = endTime,
            onConfirm = {
                endTime = it
                showEnd = false
            },
            onDismiss = { showEnd = false },
        )
    }
}
