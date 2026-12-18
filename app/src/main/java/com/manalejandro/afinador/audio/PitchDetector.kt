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
 * Pitch detector based on the YIN algorithm (de Cheveigné & Kawahara, 2002),
 * adapted for a guitar tuner:
 *
 *  1. DC offset removal; the search range starts at D2 (73.4 Hz), the lowest
 *     guitar note, so 50/60 Hz mains hum can never be mistaken for a note.
 *  2. The difference function is only evaluated up to the longest period that
 *     matters, which keeps the detector fast enough for 4k-sample frames
 *     (~1 ms per frame on a current phone).
 *  3. Parabolic interpolation of the difference-function dip gives sub-sample
 *     (≈1 cent) accuracy.
 *  4. The first dip below the absolute threshold is chosen, which avoids the
 *     classic octave-below (subharmonic) error of plain autocorrelation.
 *
 * Pure Kotlin and stateless, so it can be unit tested on the JVM.
 */
class PitchDetector(
    private val sampleRate: Int,
    private val threshold: Float = 0.15f,
) {

    companion object {
        /** Lowest guitar note is D2 (73.42 Hz); stay clear of 50/60 Hz hum. */
        const val MIN_FREQUENCY = 70f
        const val MAX_FREQUENCY = 1500f

        /** Minimum samples needed for a trustworthy period estimate. */
        const val MIN_FRAME_SIZE = 1024
    }

    private val minTau: Int = (sampleRate / MAX_FREQUENCY).toInt().coerceAtLeast(2)
    private val maxTau: Int = (sampleRate / MIN_FREQUENCY).toInt()

    /**
     * Detects the fundamental frequency of [samples] (mono, normalized to -1..1).
     * Returns null when no confident periodic signal is found.
     */
    fun detect(samples: FloatArray): PitchResult? {
        if (samples.size < MIN_FRAME_SIZE) return null

        val signal = preprocess(samples)
        val half = signal.size / 2
        val maxLag = minOf(maxTau, half - 2)
        if (maxLag <= minTau + 2) return null
        // Up to three guitar periods are evaluated: the threshold search only
        // looks at the first octave-wide span, but multiples of the period let
        // us refine the estimate over several cycles (real strings are slightly
        // inharmonic, so a single-cycle parabola is a few cents off).
        val analysisLag = minOf(maxLag * 3, half - 2, sampleRate / 20)

        // 1. Difference function.
        val diff = FloatArray(analysisLag + 1)
        for (tau in 1..analysisLag) {
            var sum = 0f
            for (i in 0 until half) {
                val d = signal[i] - signal[i + tau]
                sum += d * d
            }
            diff[tau] = sum
        }

        // 2. Cumulative mean normalized difference.
        val cmnd = FloatArray(analysisLag + 1)
        cmnd[0] = 1f
        var runningSum = 0f
        for (tau in 1..analysisLag) {
            runningSum += diff[tau]
            cmnd[tau] = if (runningSum > 0f) diff[tau] * tau / runningSum else 1f
        }

        // 3. Absolute threshold: first dip below it, then walk to its minimum.
        var tauEst = -1
        var tau = minTau
        while (tau <= maxLag) {
            if (cmnd[tau] < threshold) {
                while (tau + 1 <= maxLag && cmnd[tau + 1] < cmnd[tau]) {
                    tau++
                }
                tauEst = tau
                break
            }
            tau++
        }
        if (tauEst < 0) return null

        // 4. Parabolic interpolation for sub-sample accuracy. The original YIN
        //    interpolates the difference function (not the normalized curve,
        //    whose 1/τ weighting would bias the estimate toward flat).
        val betterTau = parabolicMinimum(diff, tauEst)
        if (betterTau <= 0f) return null

        // 5. Multi-period refinement: average the estimate over 2-6 cycles by
        //    locating the later dips and dividing by their cycle count.
        val refinedTau = refinePeriod(diff, betterTau, analysisLag)

        val frequency = sampleRate / refinedTau
        if (frequency < MIN_FREQUENCY || frequency > MAX_FREQUENCY) return null

        val confidence = (1f - cmnd[tauEst]).coerceIn(0f, 1f)
        return PitchResult(frequency, confidence)
    }

    /**
     * Looks for the difference-function minima at 2×, 3×… the detected period
     * and averages the result. The dip at cycle k is k times more sensitive to
     * sub-sample timing, so dividing its interpolated position by k removes
     * most of the bias caused by string inharmonicity or noise.
     */
    private fun refinePeriod(diff: FloatArray, initial: Float, limit: Int): Float {
        var period = initial
        var best = initial
        var k = 2
        while (k <= 8) {
            val center = Math.round(k * period).toInt()
            if (center + 2 >= limit) break
            val radius = maxOf(2, Math.round(center * 0.004f))
            val lo = maxOf(1, center - radius)
            val hi = minOf(limit - 1, center + radius)

            var minIndex = lo
            for (t in lo..hi) if (diff[t] < diff[minIndex]) minIndex = t
            if (minIndex > lo && minIndex < hi) {
                val candidate = parabolicMinimum(diff, minIndex) / k
                if (abs(candidate - initial) < initial * 0.03f) {
                    best = candidate
                    period = candidate
                }
            }
            k++
        }
        return best
    }

    /**
     * Removes the DC offset. YIN's difference function is inherently insensitive
     * to constant offsets, and the 70 Hz search floor already rejects mains hum
     * and room rumble, so no IIR band-pass is applied: resetting IIR state on
     * every frame would inject a phase-dependent transient that biases the
     * period estimate by several cents.
     */
    private fun preprocess(input: FloatArray): FloatArray {
        var mean = 0f
        for (s in input) mean += s
        mean /= input.size
        val out = FloatArray(input.size)
        for (i in input.indices) out[i] = input[i] - mean
        return out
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