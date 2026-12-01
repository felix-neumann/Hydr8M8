package de.felixneumann.hydr8m8.domain

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ProfilesTest {
    private val main = Profile(Profiles.MAIN_ID, null, ProfileColor.BLUE)
    private val mia = Profile(2, "Mia", ProfileColor.MINT, sortOrder = 1)
    private val oma = Profile(3, "Oma", ProfileColor.CORAL, sortOrder = 2, notificationsEnabled = true)

    @Test
    fun `switcher only shows with an active additional profile`() {
        assertThat(Profiles.switcherVisible(listOf(main))).isFalse()
        assertThat(Profiles.switcherVisible(listOf(main, mia.copy(active = false)))).isFalse()
        assertThat(Profiles.switcherVisible(listOf(main, mia))).isTrue()
    }

    @Test
    fun `main profile comes first and inactive profiles are not selectable`() {
        val order = Profiles.selectable(listOf(oma, mia.copy(active = false), main))
        assertThat(order.map { it.id }).containsExactly(Profiles.MAIN_ID, 3L).inOrder()
    }

    @Test
    fun `swipe neighbours do not wrap around`() {
        val order = Profiles.selectable(listOf(main, mia, oma))
        assertThat(Profiles.neighbour(order, Profiles.MAIN_ID, +1)).isEqualTo(2L)
        assertThat(Profiles.neighbour(order, 2L, -1)).isEqualTo(Profiles.MAIN_ID)
        assertThat(Profiles.neighbour(order, Profiles.MAIN_ID, -1)).isNull()
        assertThat(Profiles.neighbour(order, 3L, +1)).isNull()
        assertThat(Profiles.neighbour(order, 99L, +1)).isNull()
    }

    @Test
    fun `notifications are opt-in for additional profiles`() {
        assertThat(main.notifies).isTrue()
        assertThat(mia.notifies).isFalse()
        assertThat(oma.notifies).isTrue()
        assertThat(oma.copy(active = false).notifies).isFalse()
        assertThat(Profiles.notifyingExtras(listOf(main, mia, oma)).map { it.id }).containsExactly(3L)
    }

    @Test
    fun `next color skips used ones and never picks the brand blue`() {
        assertThat(Profiles.nextColor(listOf(ProfileColor.BLUE))).isEqualTo(ProfileColor.MINT)
        assertThat(Profiles.nextColor(listOf(ProfileColor.BLUE, ProfileColor.MINT))).isEqualTo(ProfileColor.CORAL)
        assertThat(Profiles.nextColor(ProfileColor.entries)).isNotEqualTo(ProfileColor.BLUE)
    }

    @Test
    fun `at most six profiles`() {
        val five = (1L..5L).map { Profile(it, "P$it", ProfileColor.MINT) }
        assertThat(Profiles.canAdd(five)).isTrue()
        assertThat(Profiles.canAdd(five + Profile(6, "P6", ProfileColor.MINT))).isFalse()
    }

    @Test
    fun `names are trimmed and limited`() {
        assertThat(Profiles.cleanName("  Oma  ")).isEqualTo("Oma")
        assertThat(Profiles.cleanName("   ")).isNull()
        assertThat(Profiles.cleanName("x".repeat(40))).hasLength(Profiles.MAX_NAME_LENGTH)
    }
}
