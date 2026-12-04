package de.felixneumann.hydr8m8.domain

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.Duration
import java.time.Instant

class TimeSpreadTest {
    private val start = Instant.parse("2026-12-01T14:00:00Z")

    @Test
    fun `three hours at 30 minutes give six portions that add up`() {
        val parts = TimeSpread.split(2000, start, start.plus(Duration.ofHours(3)), 30)
        assertThat(parts).hasSize(6)
        assertThat(parts.map { it.volumeMl }.sum()).isEqualTo(2000)
        assertThat(parts.first().at).isEqualTo(start)
        assertThat(parts.last().at).isEqualTo(start.plus(Duration.ofMinutes(150)))
        assertThat(parts.first().volumeMl).isEqualTo(333)
        assertThat(parts.last().volumeMl).isEqualTo(335)
    }

    @Test
    fun `a shorter step gives more portions`() {
        val parts = TimeSpread.split(1000, start, start.plus(Duration.ofHours(1)), 15)
        assertThat(parts).hasSize(4)
        assertThat(parts.map { it.volumeMl }).containsExactly(250, 250, 250, 250)
    }

    @Test
    fun `periods shorter than a step or without length give one portion`() {
        assertThat(TimeSpread.split(500, start, start.plus(Duration.ofMinutes(10)), 30)).hasSize(1)
        assertThat(TimeSpread.split(500, start, start, 30)).hasSize(1)
        assertThat(TimeSpread.split(500, start, start.minus(Duration.ofHours(1)), 30)).hasSize(1)
    }

    @Test
    fun `step is limited and portions are never empty`() {
        assertThat(TimeSpread.clampStep(1)).isEqualTo(TimeSpread.MIN_STEP_MINUTES)
        assertThat(TimeSpread.clampStep(999)).isEqualTo(TimeSpread.MAX_STEP_MINUTES)
        val parts = TimeSpread.split(3, start, start.plus(Duration.ofHours(3)), 5)
        assertThat(parts).hasSize(3)
        assertThat(parts.all { it.volumeMl >= 1 }).isTrue()
    }
}
