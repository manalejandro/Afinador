package com.manalejandro.afinador.music

import kotlin.math.abs

/**
 * Maps a detected frequency onto the closest string of a tuning.
 *
 * This is what makes "auto" mode behave like a guitar tuner instead of a
 * chromatic tuner: plucking any string shows that string and its deviation,
 * and the correct target is highlighted.
 *
 * Weak-fundamental signals (some pickups/mics) can make the detector report
 * an octave above the real note. When no string is close to the raw reading,
 * the matcher retries at half the frequency, which folds such readings back
 * onto the string that produced them.
 */
data class StringMatch(
    /** Index into [Tuning.strings]. */
    val index: Int,
    /** Deviation from that string's target, in cents. */
    val cents: Float,
    /** True if the reading was folded down by one octave. */
    val octaveFolded: Boolean,
)

object TuningMatcher {

    /** Readings farther than this from every string are not a string match. */
    const val MAX_PLAUSIBLE_CENTS = 150f

    /** A raw reading this close to a string is accepted without folding. */
    private const val DIRECT_MATCH_CENTS = 60f

    /** An octave-folded reading must land this close to a string. */
    private const val FOLDED_MATCH_CENTS = 40f

    fun match(
        frequency: Float,
        tuning: Tuning,
        a4: Float = NoteUtils.DEFAULT_A4,
    ): StringMatch? {
        if (frequency <= 0f) return null

        val direct = tuning.strings.map { string ->
            NoteUtils.centsOff(frequency, string.frequency(a4))
        }
        val directIndex = direct.indices.minByOrNull { abs(direct[it]) } ?: return null
        val directCents = direct[directIndex]
        if (abs(directCents) <= DIRECT_MATCH_CENTS) {
            return StringMatch(directIndex, directCents, octaveFolded = false)
        }

        // Maybe the detector locked onto a harmonic: try one octave down.
        val folded = tuning.strings.map { string ->
            NoteUtils.centsOff(frequency / 2f, string.frequency(a4))
        }
        val foldedIndex = folded.indices.minByOrNull { abs(folded[it]) } ?: return null
        val foldedCents = folded[foldedIndex]
        if (abs(foldedCents) <= FOLDED_MATCH_CENTS) {
            return StringMatch(foldedIndex, foldedCents, octaveFolded = true)
        }

        return if (abs(directCents) <= MAX_PLAUSIBLE_CENTS) {
            StringMatch(directIndex, directCents, octaveFolded = false)
        } else {
            null
        }
    }
}