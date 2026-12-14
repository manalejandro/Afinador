package com.manalejandro.afinador

import com.manalejandro.afinador.music.NoteUtils
import com.manalejandro.afinador.music.Tunings
import org.junit.Assert.assertEquals
import org.junit.Test

class NoteUtilsTest {

    @Test
    fun concertAIsMidi69() {
        assertEquals(69, NoteUtils.nearestMidi(440f))
        assertEquals("A4", NoteUtils.noteLabel(69))
    }

    @Test
    fun lowEIsMidi40() {
        assertEquals(40, NoteUtils.nearestMidi(82.41f))
        assertEquals("E2", NoteUtils.noteLabel(40))
    }

    @Test
    fun midiRoundTrip() {
        for (midi in 36..84) {
            val f = NoteUtils.midiToFrequency(midi)
            assertEquals(midi, NoteUtils.nearestMidi(f))
        }
    }

    @Test
    fun centsAreSignedAndSymmetric() {
        val target = 440f
        assertEquals(0f, NoteUtils.centsOff(target, target), 0.001f)
        val sharp = target * Math.pow(2.0, 10.0 / 1200.0).toFloat()
        val flat = target * Math.pow(2.0, -10.0 / 1200.0).toFloat()
        assertEquals(10f, NoteUtils.centsOff(sharp, target), 0.01f)
        assertEquals(-10f, NoteUtils.centsOff(flat, target), 0.01f)
    }

    @Test
    fun a4CalibrationShiftsTargets() {
        assertEquals(442f, NoteUtils.midiToFrequency(69, a4 = 442f), 0.001f)
        assertEquals(69, NoteUtils.nearestMidi(442f, a4 = 442f))
    }

    @Test
    fun octaveNumbers() {
        assertEquals(2, NoteUtils.octave(40)) // E2
        assertEquals(4, NoteUtils.octave(64)) // E4
    }
}

class TuningsTest {

    @Test
    fun standardTuningFrequencies() {
        val expected = listOf(82.41f, 110.00f, 146.83f, 196.00f, 246.94f, 329.63f)
        Tunings.STANDARD.strings.forEachIndexed { i, string ->
            assertEquals(expected[i], string.frequency(), 0.05f)
        }
    }

    @Test
    fun everyTuningHasSixStringsOrderedLowToHigh() {
        Tunings.ALL.forEach { tuning ->
            assertEquals(6, tuning.strings.size)
            assertEquals(listOf(6, 5, 4, 3, 2, 1), tuning.strings.map { it.number })
            val midis = tuning.strings.map { it.midi }
            assertEquals(midis.sorted(), midis)
        }
    }

    @Test
    fun dropDLowersOnlyTheSixthString() {
        assertEquals(38, Tunings.DROP_D.strings[0].midi) // D2
        assertEquals(
            Tunings.STANDARD.strings.drop(1),
            Tunings.DROP_D.strings.drop(1),
        )
    }

    @Test
    fun byIdFallsBackToStandard() {
        assertEquals(Tunings.STANDARD, Tunings.byId("does-not-exist"))
        assertEquals(Tunings.DADGAD, Tunings.byId("dadgad"))
    }
}
