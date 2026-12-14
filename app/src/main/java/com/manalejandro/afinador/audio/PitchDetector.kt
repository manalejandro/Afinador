package com.manalejandro.afinador.audio

import kotlin.math.abs

/**
 * A detected pitch.
 *
 * @param frequency estimated fundamental frequency in Hz
 * @param confidence 0..1, higher is more reliable (derived from the YIN dip depth)
 */
data class PitchResult(
    val frequency: Float,
    val confidence: Float,
)

/**
 * Pitch detector based on the YIN algorithm (de Cheveigné & Kawahara, 2002).
 *
 * YIN is robust for monophonic, harmonic-rich signals such as a plucked guitar
 * string, and works well for the low E2 (~82 Hz) of both classical and electric
 * guitars. Pure Kotlin so it can be unit tested on the JVM.
 */
class PitchDetector(
    private val sampleRate: Int,
    private val threshold: Float = 0.15f,
) {

    companion object {
        /** Guitar fundamentals live roughly between D2 (~73 Hz) and ~1.3 kHz. */
        const val MIN_FREQUENCY = 60f
        const val MAX_FREQUENCY = 1500f
    }

    /**
     * Detects the fundamental frequency of [samples] (mono, normalized to -1..1).
     * Returns null when no confident periodic signal is found.
     */
    fun detect(samples: FloatArray): PitchResult? {
        val half = samples.size / 2
        if (half < 4) return null

        // 1. Difference function.
        val diff = FloatArray(half)
        for (tau in 1 until half) {
            var sum = 0f
            for (i in 0 until half) {
                val d = samples[i] - samples[i + tau]
                sum += d * d
            }
            diff[tau] = sum
        }

        // 2. Cumulative mean normalized difference.
        val cmnd = FloatArray(half)
        cmnd[0] = 1f
        var runningSum = 0f
        for (tau in 1 until half) {
            runningSum += diff[tau]
            cmnd[tau] = if (runningSum > 0f) diff[tau] * tau / runningSum else 1f
        }

        // 3. Absolute threshold: first dip below the threshold, then walk to its minimum.
        var tauEst = -1
        var tau = 2
        while (tau < half) {
            if (cmnd[tau] < threshold) {
                while (tau + 1 < half && cmnd[tau + 1] < cmnd[tau]) {
                    tau++
                }
                tauEst = tau
                break
            }
            tau++
        }
        if (tauEst < 0) return null

        // 4. Parabolic interpolation around the dip for sub-sample accuracy.
        val betterTau = parabolicMinimum(cmnd, tauEst)
        if (betterTau <= 0f) return null

        val frequency = sampleRate / betterTau
        if (frequency < MIN_FREQUENCY || frequency > MAX_FREQUENCY) return null

        val confidence = (1f - cmnd[tauEst]).coerceIn(0f, 1f)
        return PitchResult(frequency, confidence)
    }

    private fun parabolicMinimum(values: FloatArray, x: Int): Float {
        if (x <= 0 || x >= values.size - 1) return x.toFloat()
        val s0 = values[x - 1]
        val s1 = values[x]
        val s2 = values[x + 1]
        val denominator = 2f * (2f * s1 - s2 - s0)
        if (abs(denominator) < 1e-9f) return x.toFloat()
        return x + (s2 - s0) / denominator
    }
}
