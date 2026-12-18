package com.manalejandro.afinador

import com.manalejandro.afinador.audio.PitchDetector
import com.manalejandro.afinador.music.NoteStabilizer
import com.manalejandro.afinador.music.NoteUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/**
 * End-to-end readout test: synthetic steel-string plucks → detector → median
 * smoothing → note stabilizer → note + cents, exactly like the app shows them.
 * Every string and a range of detunings must read within ~2 cents.
 */
class EndToEndTuningTest {

    private val fs = 44100
    private val detector = PitchDetector(fs)
    private val frame = 4096

    private fun sustained(frequency: Float): FloatArray {
        val random = java.util.Random(3)
        val n = fs // one second
        return FloatArray(n) { i ->
            val t = i.toFloat() / fs
            var v = 0f
            for (h in 1..12) {
                if (frequency * h > fs / 2f) break
                v += (1f / h) * Math.exp(-t * h * 0.35).toFloat() *
                    sin(2.0 * PI * frequency * h * t).toFloat()
            }
            v * 0.12f + (random.nextFloat() * 2f - 1f) * 0.002f
        }
    }

    @Test
    fun readsEveryStringWithinTwoCents() {
        val stringMidis = listOf(40, 45, 50, 55, 59, 64) // E2 A2 D3 G3 B3 E4
        val detunings = listOf(-30f, -10f, 0f, 10f, 30f)

        for (midi in stringMidis) {
            for (targetCents in detunings) {
                val frequency = NoteUtils.midiToFrequency(midi) *
                    2f.pow(targetCents / 1200f)
                val signal = sustained(frequency)

                // Three consecutive frames, median smoothed like the engine.
                val readings = listOf(0, 2048, 4096).mapNotNull { offset ->
                    detector.detect(signal.copyOfRange(offset, offset + frame))?.frequency
                }
                assertTrue("Too few readings for $midi/$targetCents", readings.size >= 2)
                val median = readings.sorted()[readings.size / 2]

                val stabilizer = NoteStabilizer()
                assertEquals(
                    "Wrong note for MIDI $midi ($targetCents cents)",
                    midi,
                    stabilizer.midiFor(median),
                )
                val cents = NoteUtils.centsOff(median, NoteUtils.midiToFrequency(midi))
                assertEquals(
                    "Wrong cents for MIDI $midi ($targetCents cents)",
                    targetCents,
                    cents,
                    2.5f,
                )
            }
        }
    }

    @Test
    fun inTuneZoneMatchesTheUiThreshold() {
        // A string within ±5 cents must be reported as in tune.
        val frequency = NoteUtils.midiToFrequency(45) * 2f.pow(3f / 1200f)
        val signal = sustained(frequency)
        val reading = detector.detect(signal.copyOfRange(0, frame))?.frequency
        val cents = NoteUtils.centsOff(reading!!, NoteUtils.midiToFrequency(45))
        assertTrue("Expected in-tune reading, got $cents cents", Math.abs(cents) <= 5f)
    }
}