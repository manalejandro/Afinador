package com.manalejandro.afinador

import com.manalejandro.afinador.music.NoteStabilizer
import com.manalejandro.afinador.music.NoteUtils
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.pow

class NoteStabilizerTest {

    private fun detune(midi: Int, cents: Float): Float =
        NoteUtils.midiToFrequency(midi) * 2f.pow(cents / 1200f)

    @Test
    fun startsOnTheNearestNote() {
        val stabilizer = NoteStabilizer()
        assertEquals(40, stabilizer.midiFor(NoteUtils.midiToFrequency(40))) // E2
        assertEquals(69, stabilizer.midiFor(440f)) // A4
    }

    @Test
    fun doesNotFlickerBetweenNeighbouringSemitones() {
        val stabilizer = NoteStabilizer()
        // E2 in tune, then drifting past the midpoint toward F2.
        assertEquals(40, stabilizer.midiFor(NoteUtils.midiToFrequency(40)))
        assertEquals(40, stabilizer.midiFor(detune(40, 45f)))
        // +52 cents is technically closer to F2, but hysteresis keeps E2.
        assertEquals(40, stabilizer.midiFor(detune(40, 52f)))
        assertEquals(40, stabilizer.midiFor(detune(40, 49f)))
        assertEquals(40, stabilizer.midiFor(detune(40, 55f)))
    }

    @Test
    fun switchesWhenTheNewNoteIsClearlyCloser() {
        val stabilizer = NoteStabilizer()
        assertEquals(40, stabilizer.midiFor(NoteUtils.midiToFrequency(40)))
        // +65 cents: F2 is 35 cents away, clearly beyond the margin.
        assertEquals(41, stabilizer.midiFor(detune(40, 65f)))
    }

    @Test
    fun resetForgetsThePreviousNote() {
        val stabilizer = NoteStabilizer()
        assertEquals(40, stabilizer.midiFor(NoteUtils.midiToFrequency(40)))
        stabilizer.reset()
        assertEquals(41, stabilizer.midiFor(detune(40, 52f))) // nearest is F2
    }
}