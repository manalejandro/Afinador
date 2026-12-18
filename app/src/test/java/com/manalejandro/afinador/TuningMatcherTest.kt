package com.manalejandro.afinador

import com.manalejandro.afinador.music.NoteUtils
import com.manalejandro.afinador.music.TuningMatcher
import com.manalejandro.afinador.music.Tunings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class TuningMatcherTest {

    private fun detune(midi: Int, cents: Float): Float =
        NoteUtils.midiToFrequency(midi) * 2f.pow(cents / 1200f)

    @Test
    fun matchesEveryOpenString() {
        val standard = Tunings.STANDARD
        standard.strings.forEachIndexed { index, string ->
            val match = TuningMatcher.match(string.frequency(), standard)
            assertEquals(index, match!!.index)
            assertEquals(0f, match.cents, 0.01f)
            assertEquals(false, match.octaveFolded)
        }
    }

    @Test
    fun reportsDeviationFromThePlayedString() {
        val match = TuningMatcher.match(detune(45, -22f), Tunings.STANDARD)
        assertEquals(1, match!!.index) // A2
        assertEquals(-22f, match.cents, 0.5f)
    }

    @Test
    fun keepsTheHighEInItsOwnOctave() {
        // E4 must match the 1st string, not be folded onto the low E.
        val match = TuningMatcher.match(detune(64, 4f), Tunings.STANDARD)
        assertEquals(5, match!!.index)
        assertEquals(false, match.octaveFolded)
    }

    @Test
    fun foldsAnOctaveHighReadingOntoTheString() {
        // Low E detected an octave high (weak fundamental) -> must target E2.
        val match = TuningMatcher.match(NoteUtils.midiToFrequency(52), Tunings.STANDARD)
        assertEquals(0, match!!.index)
        assertTrue(match.octaveFolded)
        assertEquals(0f, match.cents, 1f)
    }

    @Test
    fun foldsAPlayedHarmonicOntoItsString() {
        // 12th-fret harmonic of the low E (E3) should tune the 6th string.
        val match = TuningMatcher.match(NoteUtils.midiToFrequency(52), Tunings.STANDARD)
        assertEquals(0, match!!.index)
    }

    @Test
    fun rejectsNotesThatAreNotNearAnyString() {
        // A4 (440 Hz) is not an open string in standard tuning.
        assertNull(TuningMatcher.match(440f, Tunings.STANDARD))
    }

    @Test
    fun respectsADifferentTuning() {
        // C2 belongs to no standard string but Drop C players... here DADGAD's D2.
        val match = TuningMatcher.match(NoteUtils.midiToFrequency(38), Tunings.DADGAD)
        assertEquals(0, match!!.index) // D2
        assertEquals(0f, match.cents, 0.01f)
    }

    @Test
    fun respectsA4Calibration() {
        val a4 = 442f
        val target = NoteUtils.midiToFrequency(45, a4)
        val match = TuningMatcher.match(target, Tunings.STANDARD, a4)
        assertEquals(1, match!!.index)
        assertEquals(0f, match.cents, 0.01f)
    }
}