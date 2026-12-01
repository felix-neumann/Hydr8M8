package de.felixneumann.hydr8m8.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.felixneumann.hydr8m8.R
import de.felixneumann.hydr8m8.domain.Profile
import de.felixneumann.hydr8m8.domain.ProfileColor
import de.felixneumann.hydr8m8.domain.Profiles

/** Custom name, or the localized default ("Me") for an unnamed main profile. */
fun Profile.displayName(context: Context): String = name ?: context.getString(R.string.profile_main_default)

@Composable
fun Profile.displayName(): String = name ?: stringResource(R.string.profile_main_default)

private val isDarkScheme: Boolean
    @Composable get() = MaterialTheme.colorScheme.background.luminance() < DARK_LUMINANCE

/** The profile color tuned for the current (light/dark) theme. */
@Composable
fun ProfileColor.toColor(): Color = Color(if (isDarkScheme) dark else light)

/** Content color on top of [toColor]. */
@Composable
fun ProfileColor.onColor(): Color = if (isDarkScheme) Color(onDark) else Color.White

private const val DARK_LUMINANCE = 0.5f

/**
 * Everything the profile switcher needs; provided once by the app root so every tab can show the
 * chip bar and the Today glass can switch by swiping.
 */
@Immutable
data class ProfileSwitcher(
    /** Selectable profiles in switcher order (main first). */
    val order: List<Profile> = emptyList(),
    val selected: Profile? = null,
    val onSelect: (Long) -> Unit = {},
) {
    val visible: Boolean get() = order.size > 1

    /** The selected profile if it is an additional one (for "Today · Oma" titles and accents). */
    val foreign: Profile? get() = selected?.takeUnless { it.isMain || !visible }

    fun neighbour(step: Int): Long? = selected?.let { Profiles.neighbour(order, it.id, step) }
}

val LocalProfileSwitcher = staticCompositionLocalOf { ProfileSwitcher() }

/** "Today · Oma" while an additional profile is selected. */
@Composable
fun profileTitle(base: String): String {
    val foreign = LocalProfileSwitcher.current.foreign ?: return base
    return stringResource(R.string.profile_prefixed_title, base, foreign.displayName())
}

/** Chip bar to switch profiles; shown only while an additional profile is active. */
@Composable
fun ProfileSwitcherBar(modifier: Modifier = Modifier) {
    val switcher = LocalProfileSwitcher.current
    if (!switcher.visible) return
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        switcher.order.forEach { p ->
            val selected = p.id == switcher.selected?.id
            val color = p.color.toColor()
            FilterChip(
                selected = selected,
                onClick = { switcher.onSelect(p.id) },
                label = { Text(p.displayName(), fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal) },
                leadingIcon = { ColorDot(if (selected) p.color.onColor() else color) },
                colors =
                    FilterChipDefaults.filterChipColors(
                        selectedContainerColor = color,
                        selectedLabelColor = p.color.onColor(),
                    ),
            )
        }
    }
}

@Composable
fun ColorDot(
    color: Color,
    modifier: Modifier = Modifier,
    size: Int = 9,
) {
    Box(
        modifier
            .size(size.dp)
            .background(color, CircleShape),
        contentAlignment = Alignment.Center,
    ) {}
}

/** Tints the primary color (FAB, selected tab, switches) with an additional profile's color. */
@Composable
fun ProfileAccent(
    profile: Profile?,
    content: @Composable () -> Unit,
) {
    if (profile == null || profile.isMain) {
        content()
        return
    }
    val scheme = MaterialTheme.colorScheme
    val color = profile.color.toColor()
    MaterialTheme(
        colorScheme =
            scheme.copy(
                primary = color,
                onPrimary = profile.color.onColor(),
                secondary = color,
                secondaryContainer = color.copy(alpha = ACCENT_CONTAINER_ALPHA),
            ),
        content = content,
    )
}

private const val ACCENT_CONTAINER_ALPHA = 0.3f
