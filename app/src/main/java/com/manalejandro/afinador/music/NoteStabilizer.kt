package com.manalejandro.afinador.music

import kotlin.math.abs

/**
 * Keeps the displayed chromatic note stable when the pitch hovers around the
 * boundary between two semitones.
 *
 * Without it, a string tuned 49 cents off flickers between note A and note B
 * and the needle jumps ±100 cents. The stabilizer only changes note when the
 * new candidate is clearly closer: it must win by [switchMarginCents].
 */
class NoteStabilizer(
    private val switchMarginCents: Float = 15f,
) {
    private var current: Int? = null

    /** The MIDI note to display for [frequency], sticky around boundaries. */
    fun midiFor(frequency: Float, a4: Float = NoteUtils.DEFAULT_A4): Int {
        val candidate = NoteUtils.nearestMidi(frequency, a4)
        val active = current
        if (active == null) {
            current = candidate
            return candidate
        }
        if (candidate == active) return active

        val candidateCents = abs(
            NoteUtils.centsOff(frequency, NoteUtils.midiToFrequency(candidate, a4))
        )
        val activeCents = abs(
            NoteUtils.centsOff(frequency, NoteUtils.midiToFrequency(active, a4))
        )
        if (candidateCents + switchMarginCents < activeCents) {
            current = candidate
        }
        return current!!
    }

    /** Forgets the current note (call when the signal disappears). */
    fun reset() {
        current = null
    }
}