package com.manalejandro.afinador.music

import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Helpers for converting between frequencies, MIDI note numbers and cents.
 * All calculations are relative to a configurable A4 reference (default 440 Hz).
 */
object NoteUtils {

    const val DEFAULT_A4 = 440f

    private val NOTE_NAMES = arrayOf(
        "C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"
    )

    /** Number of cents considered "in tune" (green zone). */
    const val IN_TUNE_CENTS = 8f

    /** Once in tune, the needle stays green until this deviation (hysteresis). */
    const val IN_TUNE_EXIT_CENTS = 12f

    /** Returns the (fractional) MIDI note number for a frequency. */
    fun frequencyToMidi(frequency: Float, a4: Float = DEFAULT_A4): Float =
        69f + 12f * (ln(frequency / a4) / ln(2f))

    /** Returns the exact frequency of a MIDI note number. */
    fun midiToFrequency(midi: Int, a4: Float = DEFAULT_A4): Float =
        a4 * 2f.pow((midi - 69) / 12f)

    /** Note name without octave, e.g. "E" or "F#". */
    fun noteName(midi: Int): String = NOTE_NAMES[Math.floorMod(midi, 12)]

    /** Scientific octave number, e.g. 2 for E2 (MIDI 40). */
    fun octave(midi: Int): Int = midi / 12 - 1

    /** Full note label, e.g. "E2". */
    fun noteLabel(midi: Int): String = "${noteName(midi)}${octave(midi)}"

    /** Signed distance in cents from [frequency] to [targetFrequency]. */
    fun centsOff(frequency: Float, targetFrequency: Float): Float =
        1200f * (ln(frequency / targetFrequency) / ln(2f))

    /** Nearest whole MIDI note for a frequency. */
    fun nearestMidi(frequency: Float, a4: Float = DEFAULT_A4): Int =
        frequencyToMidi(frequency, a4).roundToInt()
}
