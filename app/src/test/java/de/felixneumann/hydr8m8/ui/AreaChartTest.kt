package de.felixneumann.hydr8m8.ui

import com.google.common.truth.Truth.assertThat
import de.felixneumann.hydr8m8.ui.stats.niceMax
import org.junit.Test

class AreaChartTest {
    @Test
    fun `axis maximum is round and splits into whole parts`() {
        assertThat(niceMax(0)).isEqualTo(100)
        assertThat(niceMax(75)).isEqualTo(100)
        assertThat(niceMax(300)).isEqualTo(400)
        assertThat(niceMax(667)).isEqualTo(800)
        assertThat(niceMax(1000)).isEqualTo(1000)
        assertThat(niceMax(2300)).isEqualTo(4000)
        assertThat(niceMax(9000)).isEqualTo(10000)
        listOf(0, 1, 99, 250, 801, 1234, 5000, 123456).forEach { assertThat(niceMax(it) % 4).isEqualTo(0) }
    }
}
