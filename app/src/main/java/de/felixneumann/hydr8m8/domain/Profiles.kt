package de.felixneumann.hydr8m8.domain

/** Settings every profile has on its own (goal, wake times, reminders, body data). */
data class ProfileSettings(
    val defaultGoalMl: Int = DEFAULT_GOAL_ML,
    val schedule: WakeSchedule = WakeSchedule.DEFAULT,
    val reminders: ReminderSettings = ReminderSettings(),
    /** Body data for the goal calculator; null if the goal was set manually. Stored only locally. */
    val bodyProfile: BodyProfile? = null,
) {
    companion object {
        const val DEFAULT_GOAL_ML = 2000
    }
}

/**
 * Profile colors: [BLUE] is the brand color and reserved for the main profile. The palette avoids
 * the lilac/pink used for alcohol. [dark]/[light] are tuned for the dark and light theme.
 */
enum class ProfileColor(
    private val darkArgb: Long,
    private val lightArgb: Long,
    private val onDarkArgb: Long,
) {
    BLUE(0xFF3FA7FF, 0xFF1F6DAB, 0xFF04223D),
    MINT(0xFF5EE0B0, 0xFF0F8A63, 0xFF06301F),
    CORAL(0xFFFF9A7A, 0xFFC4502E, 0xFF3A1408),
    AMBER(0xFFFFC35C, 0xFF9A6200, 0xFF3A2600),
    TEAL(0xFF4FD6E0, 0xFF0B7F88, 0xFF04302F),
    VIOLET(0xFF9B8CFF, 0xFF5A47D1, 0xFF16104A),
    LIME(0xFFB5E85C, 0xFF5B8A12, 0xFF223305),
    PINK(0xFFFF7FB6, 0xFFC2306F, 0xFF3D0920),
    ;

    val dark: Int get() = darkArgb.toInt()
    val light: Int get() = lightArgb.toInt()

    /** Content color on top of [dark] (and, being dark, on top of the dark variant only). */
    val onDark: Int get() = onDarkArgb.toInt()

    companion object {
        /** Colors that additional profiles can choose from. */
        val selectable: List<ProfileColor> get() = entries.filter { it != BLUE }
    }
}

/**
 * A person whose drinking is tracked. The main profile ([Profiles.MAIN_ID]) is the phone owner; it
 * always exists, cannot be deactivated and keeps the original notification behavior. Additional
 * profiles (e.g. a child or grandparents) are opt-in for notifications.
 */
data class Profile(
    val id: Long,
    /** Custom name; null for the main profile means the localized default ("Me"). */
    val name: String?,
    val color: ProfileColor,
    val active: Boolean = true,
    val notificationsEnabled: Boolean = false,
    val sortOrder: Int = 0,
    val settings: ProfileSettings = ProfileSettings(),
) {
    val isMain: Boolean get() = id == Profiles.MAIN_ID

    /** Shown in the profile switcher and usable for logging. */
    val selectable: Boolean get() = isMain || active

    /** Gets reminders, milestones and a place in the progress notification. */
    val notifies: Boolean get() = isMain || (active && notificationsEnabled)
}

object Profiles {
    const val MAIN_ID = 1L
    const val MAX = 6
    const val MAX_NAME_LENGTH = 20

    /** First selectable color not used yet; cycles through the palette when all are taken. */
    fun nextColor(used: Collection<ProfileColor>): ProfileColor {
        val palette = ProfileColor.selectable
        return palette.firstOrNull { it !in used } ?: palette[used.size % palette.size]
    }

    /** Main profile first, then the others in their order. */
    fun sorted(profiles: List<Profile>): List<Profile> =
        profiles.sortedWith(compareBy<Profile> { !it.isMain }.thenBy { it.sortOrder }.thenBy { it.id })

    /** Profiles offered by the switcher (chip bar / swipe). */
    fun selectable(profiles: List<Profile>): List<Profile> = sorted(profiles).filter { it.selectable }

    /** The switcher is shown only when at least one additional profile is active. */
    fun switcherVisible(profiles: List<Profile>): Boolean = profiles.any { !it.isMain && it.active }

    /** Additional profiles that take part in notifications. */
    fun notifyingExtras(profiles: List<Profile>): List<Profile> = sorted(profiles).filter { !it.isMain && it.notifies }

    fun canAdd(profiles: List<Profile>): Boolean = profiles.size < MAX

    /**
     * Neighbour of [currentId] in [order] for a swipe ([step] = +1 next, −1 previous). Does not wrap
     * around; returns null at either end or if [currentId] is unknown.
     */
    fun neighbour(
        order: List<Profile>,
        currentId: Long,
        step: Int,
    ): Long? {
        val index = order.indexOfFirst { it.id == currentId }
        if (index < 0) return null
        return order.getOrNull(index + step)?.id
    }

    fun cleanName(name: String): String? = name.trim().take(MAX_NAME_LENGTH).ifBlank { null }
}
