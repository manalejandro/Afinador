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
    private val detector = PitchDetector(sampleRate)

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
        val result = detector.detect(pluck(frequency))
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
        val result = detector.detect(sine)
        assertNotNull(result)
        assertEquals(196.0f, result!!.frequency, 0.5f)
    }

    @Test
    fun rejectsSilence() {
        assertNull(detector.detect(FloatArray(2048)))
    }

    @Test
    fun rejectsWhiteNoise() {
        val random = java.util.Random(42)
        val noise = FloatArray(2048) { (random.nextFloat() * 2f - 1f) * 0.3f }
        assertNull(detector.detect(noise))
    }

    @Test
    fun rejectsOutOfRangeFrequency() {
        // 30 Hz is below the supported guitar range.
        assertNull(detector.detect(pluck(30f)))
    }
}
