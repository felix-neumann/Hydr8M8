package de.felixneumann.hydr8m8.domain

import java.time.Duration
import java.time.Instant

/** One portion of an amount that is spread over a period. */
data class SpreadPortion(
    val at: Instant,
    val volumeMl: Int,
)

/**
 * Spreads one amount over a period ("2 l between 14:00 and 17:00") into evenly timed portions, one
 * every [stepMinutes], each at the start of its step. The rounding remainder goes to the last portion.
 */
object TimeSpread {
    const val DEFAULT_STEP_MINUTES = 30
    const val MIN_STEP_MINUTES = 5
    const val MAX_STEP_MINUTES = 120

    fun clampStep(minutes: Int): Int = minutes.coerceIn(MIN_STEP_MINUTES, MAX_STEP_MINUTES)

    /** Number of portions for a period; periods shorter than one step give a single portion. */
    fun count(
        start: Instant,
        end: Instant,
        stepMinutes: Int,
    ): Int {
        val minutes = Duration.between(start, end).toMinutes()
        return if (minutes <= 0) 1 else (minutes / clampStep(stepMinutes)).toInt().coerceAtLeast(1)
    }

    fun split(
        totalMl: Int,
        start: Instant,
        end: Instant,
        stepMinutes: Int,
    ): List<SpreadPortion> {
        val step = clampStep(stepMinutes)
        // Never create portions of 0 ml.
        val n = count(start, end, step).coerceAtMost(totalMl.coerceAtLeast(1))
        val each = totalMl / n
        return (0 until n).map { i ->
            SpreadPortion(
                at = start.plus(Duration.ofMinutes(i.toLong() * step)),
                volumeMl = if (i == n - 1) totalMl - each * (n - 1) else each,
            )
        }
    }
}
