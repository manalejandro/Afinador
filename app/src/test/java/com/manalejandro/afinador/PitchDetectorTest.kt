package com.manalejandro.afinador

import com.manalejandro.afinador.audio.PitchDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/**
 * JVM tests for the YIN pitch detector using synthetic guitar-like signals.
 */
class PitchDetectorTest {

    private val sampleRate = 44100

    /** Fresh detector per signal: the anti-rumble filter is streaming. */
    private fun detect(
        signal: FloatArray,
        targets: FloatArray = FloatArray(0),
    ) = PitchDetector(sampleRate).detect(signal, targets)

    private fun standardTargets() =
        com.manalejandro.afinador.music.Tunings.STANDARD.strings
            .map { it.frequency() }
            .toFloatArray()

    /** Fundamental + decaying harmonics, like a plucked string. */
    private fun pluck(frequency: Float, seconds: Float = 0.25f): FloatArray {
        val n = (sampleRate * seconds).toInt()
        return FloatArray(n) { i ->
            val t = i.toFloat() / sampleRate
            var v = 0f
            for (h in 1..5) {
                v += (1f / h) * sin(2.0 * PI * frequency * h * t).toFloat()
            }
            v * 0.3f
        }
    }

    private fun assertDetects(frequency: Float, tolerancePercent: Float = 0.5f) {
        val result = detect(pluck(frequency))
        assertNotNull("No pitch detected for $frequency Hz", result)
        val errorPercent = Math.abs(result!!.frequency - frequency) / frequency * 100f
        assertTrue(
            "Expected ~$frequency Hz, got ${result.frequency} ($errorPercent% off)",
            errorPercent < tolerancePercent,
        )
        assertTrue("Low confidence: ${result.confidence}", result.confidence > 0.8f)
    }

    @Test
    fun detectsStandardTuningStrings() {
        // E2 A2 D3 G3 B3 E4
        listOf(82.41f, 110.00f, 146.83f, 196.00f, 246.94f, 329.63f)
            .forEach { assertDetects(it) }
    }

    @Test
    fun detectsDropDAndConcertA() {
        assertDetects(73.42f)  // D2
        assertDetects(440.0f)  // A4
    }

    @Test
    fun detectsPureSine() {
        val n = 4096
        val sine = FloatArray(n) { i ->
            0.5f * sin(2.0 * PI * 196.0 * i / sampleRate).toFloat()
        }
        val result = detect(sine)
        assertNotNull(result)
        assertEquals(196.0f, result!!.frequency, 0.5f)
    }

    @Test
    fun rejectsSilence() {
        assertNull(detect(FloatArray(2048)))
    }

    @Test
    fun rejectsWhiteNoise() {
        val random = java.util.Random(42)
        val noise = FloatArray(2048) { (random.nextFloat() * 2f - 1f) * 0.3f }
        assertNull(detect(noise))
    }

    @Test
    fun rejectsOutOfRangeFrequency() {
        // 30 Hz is below the supported guitar range.
        assertNull(detect(pluck(30f)))
    }

    /** Nylon-like timbre: strong fundamental, weak harmonics, quiet level. */
    private fun nylonPluck(frequency: Float, amplitude: Float = 0.02f): FloatArray {
        val n = (sampleRate * 0.3f).toInt()
        val harmonicAmps = floatArrayOf(1f, 0.22f, 0.07f, 0.02f)
        return FloatArray(n) { i ->
            val t = i.toFloat() / sampleRate
            var v = 0f
            for (h in harmonicAmps.indices) {
                v += harmonicAmps[h] * sin(2.0 * PI * frequency * (h + 1) * t).toFloat()
            }
            v * amplitude * Math.exp(-t / 1.2).toFloat()
        }
    }

    @Test
    fun detectsQuietNylonStrings() {
        // Classical guitar: fundamental-dominant timbre at low level.
        listOf(82.41f, 110.00f, 146.83f, 196.00f, 246.94f, 329.63f).forEach { f ->
            val result = detect(nylonPluck(f))
            assertNotNull("No pitch for nylon $f Hz", result)
            val errorPercent = Math.abs(result!!.frequency - f) / f * 100f
            assertTrue("Nylon $f Hz read as ${result.frequency}", errorPercent < 0.5f)
        }
    }

    @Test
    fun reportsCentsOfADetunedString() {
        // A classical low E gone 30 cents flat must read ~-30 cents, not a new note.
        val flat = 82.41f * Math.pow(2.0, -30.0 / 1200.0).toFloat()
        val result = detect(nylonPluck(flat))
        assertNotNull(result)
        val midi = com.manalejandro.afinador.music.NoteUtils.nearestMidi(result!!.frequency)
        assertEquals(40, midi) // still E2
        val cents = com.manalejandro.afinador.music.NoteUtils.centsOff(
            result.frequency,
            com.manalejandro.afinador.music.NoteUtils.midiToFrequency(40),
        )
        assertEquals(-30f, cents, 2f)
    }

    /** Rich steel-string timbre: 12 harmonics with per-harmonic decay. */
    private fun realisticPluck(frequency: Float, noise: Float = 0f): FloatArray {
        val random = java.util.Random(7)
        val n = (sampleRate * 0.25f).toInt()
        return FloatArray(n) { i ->
            val t = i.toFloat() / sampleRate
            var v = 0f
            for (h in 1..12) {
                if (frequency * h > sampleRate / 2f) break
                val amp = 1f / h * Math.exp(-t * h * 0.6).toFloat()
                v += amp * sin(2.0 * PI * frequency * h * t).toFloat()
            }
            v * 0.15f + (random.nextFloat() * 2f - 1f) * noise
        }
    }

    @Test
    fun detectsAllStringsWithRealisticTimbre() {
        listOf(82.41f, 110.00f, 146.83f, 196.00f, 246.94f, 329.63f).forEach { f ->
            val result = detect(realisticPluck(f))
            assertNotNull("No pitch for realistic $f Hz", result)
            val errorPercent = Math.abs(result!!.frequency - f) / f * 100f
            assertTrue("$f Hz read as ${result.frequency}", errorPercent < 0.5f)
        }
    }

    @Test
    fun detectsThroughBackgroundNoise() {
        // ~12 dB SNR: a phone microphone in a normal room.
        val f = 146.83f // D3
        val result = detect(realisticPluck(f, noise = 0.04f))
        assertNotNull(result)
        val errorPercent = Math.abs(result!!.frequency - f) / f * 100f
        assertTrue("Noisy D3 read as ${result.frequency}", errorPercent < 1f)
    }

    @Test
    fun detectsThroughMainsHum() {
        // 60 Hz hum must not win over the string (range starts at 70 Hz).
        val f = 110.00f // A2
        val signal = realisticPluck(f)
        val random = java.util.Random(11)
        for (i in signal.indices) {
            val t = i.toFloat() / sampleRate
            signal[i] += 0.01f * sin(2.0 * PI * 60.0 * t).toFloat() +
                (random.nextFloat() * 2f - 1f) * 0.002f
        }
        val result = detect(signal)
        assertNotNull(result)
        val errorPercent = Math.abs(result!!.frequency - f) / f * 100f
        assertTrue("Hum test read as ${result.frequency}", errorPercent < 1f)
    }

    @Test
    fun accuracyWithinOneCentOnStableTone() {
        val result = detect(realisticPluck(196.00f))
        assertNotNull(result)
        val cents = com.manalejandro.afinador.music.NoteUtils.centsOff(
            result!!.frequency,
            196.00f,
        )
        assertTrue("Off by $cents cents", Math.abs(cents) < 1f)
    }

    @Test
    fun detectsDetunedStringsAcrossTheRange() {
        // 25 cents sharp and flat on every string must read within 1 %.
        listOf(82.41f, 110.00f, 146.83f, 196.00f, 246.94f, 329.63f).forEach { f ->
            for (cents in listOf(-25f, 25f)) {
                val detuned = f * Math.pow(2.0, cents / 1200.0).toFloat()
                val result = detect(realisticPluck(detuned))
                assertNotNull("No pitch for $f Hz $cents cents", result)
                val errorPercent = Math.abs(result!!.frequency - detuned) / detuned * 100f
                assertTrue(
                    "Detuned $f Hz $cents cents read as ${result.frequency}",
                    errorPercent < 1f,
                )
            }
        }
    }

    @Test
    fun doesNotReportAThirdSubharmonicOnWeakFundamental() {
        // High E with a weak fundamental (common with phone mics) plus a quiet
        // sympathetic A2: E4 is 3x A2, so YIN can slip to 110 Hz. Must read 330.
        val n = (sampleRate * 0.25f).toInt()
        val random = java.util.Random(5)
        val signal = FloatArray(n) { i ->
            val t = i.toFloat() / sampleRate
            val e4 = 1.0f * sin(2.0 * PI * 329.63 * t).toFloat() * 0.25f +
                0.5f * sin(2.0 * PI * 659.26 * t).toFloat() +
                0.25f * sin(2.0 * PI * 988.89 * t).toFloat() +
                0.1f * sin(2.0 * PI * 1318.52 * t).toFloat()
            val sympatheticA2 = 0.1f * sin(2.0 * PI * 110.0 * t).toFloat() +
                0.05f * sin(2.0 * PI * 220.0 * t).toFloat() +
                0.02f * sin(2.0 * PI * 330.0 * t).toFloat()
            (e4 + sympatheticA2) * 0.15f + (random.nextFloat() * 2f - 1f) * 0.002f
        }
        val result = detect(signal)
        assertNotNull("No pitch for weak-fundamental E4", result)
        val cents = com.manalejandro.afinador.music.NoteUtils.centsOff(result!!.frequency, 329.63f)
        assertTrue("E4 read as ${result.frequency} Hz ($cents cents)", Math.abs(cents) < 20f)
    }

    @Test
    fun rejectsBodyResonanceBoomOnHighE() {
        // Classical guitars have a strong air/body resonance near 110 Hz. With
        // the E4 string ringing, that boom can look like A2 (E4 = 3 x 110) even
        // though there is no 220 Hz partial. The detector must keep E4.
        val n = (sampleRate * 0.25f).toInt()
        val signal = FloatArray(n) { i ->
            val t = i.toFloat() / sampleRate
            val e4 = sin(2.0 * PI * 329.63 * t).toFloat() +
                0.5f * sin(2.0 * PI * 659.26 * t).toFloat() +
                0.25f * sin(2.0 * PI * 988.89 * t).toFloat()
            val boom = 0.8f * sin(2.0 * PI * 110.0 * t).toFloat()
            (e4 + boom) * 0.1f
        }
        val result = detect(signal, standardTargets())
        assertNotNull(result)
        val cents = com.manalejandro.afinador.music.NoteUtils.centsOff(result!!.frequency, 329.63f)
        assertTrue("E4 read as ${result.frequency} Hz ($cents cents)", Math.abs(cents) < 20f)
    }

    @Test
    fun keepsWeakFundamentalLowEInItsOctave() {
        // Low E with the fundamental 20 dB down: must not jump to E3.
        val n = (sampleRate * 0.25f).toInt()
        val signal = FloatArray(n) { i ->
            val t = i.toFloat() / sampleRate
            val v = 0.1f * sin(2.0 * PI * 82.41 * t).toFloat() +
                1.0f * sin(2.0 * PI * 164.82 * t).toFloat() +
                0.5f * sin(2.0 * PI * 247.23 * t).toFloat() +
                0.3f * sin(2.0 * PI * 329.64 * t).toFloat()
            v * 0.15f
        }
        val result = detect(signal)
        assertNotNull(result)
        val cents = com.manalejandro.afinador.music.NoteUtils.centsOff(result!!.frequency, 82.41f)
        assertTrue("Low E read as ${result.frequency} Hz ($cents cents)", Math.abs(cents) < 20f)
    }

    @Test
    fun keepsHighEWithLoudSympatheticA2() {
        // E4 with a weak fundamental and a fairly loud sympathetic A2 (110+220).
        // E4 = 3 x 110, so YIN can slip to the A string; the subharmonic rescue
        // must still recover the high E instead of reporting the 5th string.
        val n = (sampleRate * 0.25f).toInt()
        val random = java.util.Random(5)
        val amps = floatArrayOf(0.12f, 0.5f, 0.25f, 0.12f, 0.08f)
        val signal = FloatArray(n) { i ->
            val t = i.toFloat() / sampleRate
            var v = 0f
            for (h in 1..5) {
                val fh = 329.63f * h
                v += amps[h - 1] * Math.exp(-t * h * 0.7).toFloat() *
                    sin(2.0 * PI * fh * t).toFloat()
            }
            v += 0.25f * Math.exp(-t * 1.2).toFloat() * sin(2.0 * PI * 110.0 * t).toFloat()
            v += 0.125f * Math.exp(-t * 1.5).toFloat() * sin(2.0 * PI * 220.0 * t).toFloat()
            v * 0.15f + (random.nextFloat() * 2f - 1f) * 0.003f
        }
        val result = detect(signal, standardTargets())
        assertNotNull("No pitch for E4 with sympathetic A2", result)
        val cents = com.manalejandro.afinador.music.NoteUtils.centsOff(result!!.frequency, 329.63f)
        assertTrue("E4 read as ${result.frequency} Hz ($cents cents)", Math.abs(cents) < 20f)
    }
}
