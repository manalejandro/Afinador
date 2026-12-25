package com.manalejandro.afinador.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A detected pitch.
 *
 * @param frequency estimated fundamental frequency in Hz
 * @param confidence 0..1, higher is more reliable
 */
data class PitchResult(
    val frequency: Float,
    val confidence: Float,
)

/**
 * Pitch detector based on the YIN algorithm (de Cheveigné & Kawahara, 2002),
 * adapted for a guitar tuner:
 *
 *  1. A streaming high-pass (60 Hz) removes rumble and handling noise without
 *     the per-frame transients that bias the period estimate.
 *  2. The search floor is D2 (70 Hz + margin), so 50/60 Hz mains hum can never
 *     be reported as a note.
 *  3. YIN finds the first significant period dip; parabolic interpolation of
 *     the difference function gives sub-sample accuracy.
 *  4. The estimate is refined over 2-6 cycles, cancelling most of the bias
 *     caused by string inharmonicity.
 *  5. A harmonic-support check compares the YIN dips at τ, τ/2 and τ/3 against
 *     the actual spectrum. A weak fundamental can make YIN lock onto a
 *     subharmonic (e.g. a 330 Hz string read as 110 Hz); the spectrum still
 *     shows where the harmonics really are, so the right candidate wins.
 *
 * Pure Kotlin so it can be unit tested on the JVM.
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

        /** Anti-rumble corner. Low guitar notes (D2 73 Hz) pass with ~-2 dB. */
        private const val HIGHPASS_HZ = 60f

        /**
         * Prefer the lowest-frequency candidate whose harmonic support is at
         * least this fraction of the best one. Protects weak-fundamental low
         * E/A strings from being reported an octave high.
         */
        private const val SUPPORT_TIE_FACTOR = 1.75f

        /** Number of harmonics used for the support check. */
        private const val SUPPORT_HARMONICS = 5

        /**
         * A subharmonic reading is rescued up to a string target only when the
         * target's harmonic support exceeds the reading's by this factor. Kept
         * low enough to recover the high E when a sympathetic A2 / body boom at
         * 110 Hz competes with it (E4 = 3 x 110), yet high enough that a genuine
         * low E is never scaled up onto the B/E strings above it.
         */
        private const val RESCUE_SUPPORT_FACTOR = 1.1f
    }

    private val minTau: Int = (sampleRate / MAX_FREQUENCY).toInt().coerceAtLeast(2)
    private val maxTau: Int = (sampleRate / MIN_FREQUENCY).toInt()

    private val highPass = Biquad.highPass(sampleRate, HIGHPASS_HZ, 0.7071f)

    /** Clears the streaming filter state (call when the audio stream restarts). */
    fun reset() {
        highPass.reset()
    }

    /**
     * Detects the fundamental frequency of [samples] (mono, normalized to -1..1).
     *
     * [targets] are the frequencies of the strings being tuned (may be empty).
     * When the reading is an exact integer fraction of a target (2×, 3× or 4×
     * below), and the spectrum clearly supports the target, the frequency is
     * scaled up. This fixes subharmonic readings (e.g. an E4 string whose weak
     * fundamental makes YIN lock onto the 110 Hz A2 below it, cased by a body
     * resonance) without losing the precision of the clean lower dip.
     */
    fun detect(samples: FloatArray, targets: FloatArray = FloatArray(0)): PitchResult? {
        if (samples.size < MIN_FRAME_SIZE) return null

        val signal = FloatArray(samples.size) { highPass.process(samples[it]) }
        val half = signal.size / 2
        val maxLag = minOf(maxTau, half - 2)
        if (maxLag <= minTau + 2) return null
        // Up to three guitar periods are evaluated: the threshold search only
        // looks at the first octave-wide span, but multiples of the period let
        // us refine the estimate over several cycles.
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

        // 3. Absolute threshold: first dip below it, walking to its minimum.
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

        val yinTau = parabolicMinimum(diff, tauEst)
        if (yinTau <= 0f) return null

        // 4. YIN can report a subharmonic (τ/2, τ/3) when the fundamental is weak
        //    or a body resonance adds energy at a lower pitch. Score the
        //    harmonic dips against the spectrum and keep the one the harmonics
        //    actually support.
        val candidates = mutableListOf(yinTau)
        for (divisor in intArrayOf(2, 3)) {
            val center = yinTau / divisor
            if (center < minTau) continue
            findDip(diff, center, analysisLag)?.let { candidates += it }
        }

        val support = candidates.map { harmonicSupport(signal, sampleRate / it) }
        val bestSupport = support.maxOrNull() ?: return null
        if (bestSupport <= 0f) return null

        var selectedIndex = 0
        for (i in candidates.indices) {
            if (support[i] >= bestSupport / SUPPORT_TIE_FACTOR) {
                // Candidates are ordered from low to high frequency.
                selectedIndex = i
                break
            }
        }
        val selectedTau = candidates[selectedIndex]
        val overridden = abs(selectedTau - yinTau) > 0.5f

        // A subharmonic/resonance candidate is contaminated by the extra
        // partials; only the YIN dip is clean enough to refine over cycles.
        val refinedTau = if (overridden) selectedTau else refinePeriod(diff, selectedTau, analysisLag)
        var frequency = sampleRate / refinedTau
        if (frequency < MIN_FREQUENCY || frequency > MAX_FREQUENCY) return null

        var confidence = (1f - cmnd[tauEst.coerceAtMost(analysisLag)]).coerceIn(0f, 1f)
        if (overridden) {
            // The spectral evidence is what selected this candidate; the YIN
            // dip depth only describes the (weak) fundamental.
            confidence = max(confidence, 0.85f)
        }

        // 5. If the reading is an exact integer fraction of a string target
        //    and the spectrum clearly supports that target, scale it back up.
        if (targets.isNotEmpty()) {
            val baseSupport = harmonicSupport(signal, frequency)
            var bestTarget = 0f
            var bestMultiplier = 0
            var bestSupport = 0f
            for (target in targets) {
                if (target <= 0f) continue
                val ratio = target / frequency
                val multiplier = Math.round(ratio)
                if (multiplier !in 2..4 || abs(ratio - multiplier) > 0.035f) continue
                val support = harmonicSupport(signal, target)
                if (support > bestSupport) {
                    bestSupport = support
                    bestTarget = target
                    bestMultiplier = multiplier
                }
            }
            if (bestMultiplier > 0 && bestSupport > baseSupport * RESCUE_SUPPORT_FACTOR) {
                frequency *= bestMultiplier
                confidence = max(confidence, 0.9f)
            }
        }

        return PitchResult(frequency, confidence)
    }

    /**
     * Locates the local minimum of the difference function around a harmonic
     * candidate (τ/2, τ/3). The window scales with the lag: a narrow ±2 window
     * misses dips that sit on a rising baseline (body resonance + string).
     */
    private fun findDip(diff: FloatArray, center: Float, limit: Int): Float? {
        val c = Math.round(center).toInt()
        if (c < 2 || c >= limit) return null
        val radius = maxOf(3, Math.round(center * 0.02f))
        val lo = maxOf(1, c - radius)
        val hi = minOf(limit - 1, c + radius)

        var best = lo
        for (t in lo..hi) if (diff[t] < diff[best]) best = t
        if (best == lo || best == hi) return null
        // A dip, even a shallow one: at least 2 % below its neighbours.
        val shoulder = minOf(diff[best - 1], diff[best + 1])
        if (diff[best] >= shoulder * 0.98f) return null
        return parabolicMinimum(diff, best)
    }

    /**
     * How well a fundamental explains the spectrum: the (Hann-windowed)
     * magnitudes of its first harmonics, weighted toward the fundamental.
     * A candidate without energy in its 2nd harmonic is penalised: a room or
     * guitar-body resonance at 110 Hz looks like A2's fundamental, but lacks
     * A2's 220 Hz partial, whereas a real note always has both.
     */
    private fun harmonicSupport(signal: FloatArray, frequency: Float): Float {
        if (frequency <= 0f) return 0f
        var score = 0f
        var maxMagnitude = 0f
        var secondHarmonic = 0f
        for (k in 1..SUPPORT_HARMONICS) {
            val f = frequency * k
            if (f > sampleRate / 2f) break
            val magnitude = magnitudeAt(signal, f)
            if (k == 2) secondHarmonic = magnitude
            if (magnitude > maxMagnitude) maxMagnitude = magnitude
            score += magnitude / k
        }
        if (maxMagnitude > 0f && secondHarmonic < 0.15f * maxMagnitude) {
            score *= 0.6f
        }
        return score
    }

    /** Goertzel magnitude at an arbitrary frequency, with a Hann window. */
    private fun magnitudeAt(signal: FloatArray, frequency: Float): Float {
        val n = signal.size
        val w = 2.0 * PI * frequency / sampleRate
        val coeff = 2.0 * cos(w)
        val step = 2.0 * PI / (n - 1)
        var s1 = 0.0
        var s2 = 0.0
        for (i in 0 until n) {
            val window = 0.5 - 0.5 * cos(step * i)
            val s0 = signal[i] * window + coeff * s1 - s2
            s2 = s1
            s1 = s0
        }
        val power = s1 * s1 + s2 * s2 - coeff * s1 * s2
        return sqrt(max(0.0, power)).toFloat() / n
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

/**
 * Second-order IIR section (RBJ cookbook), used as a streaming anti-rumble
 * filter. State is kept across frames on purpose: resetting it per frame
 * injects a transient that biases the pitch estimate.
 */
private class Biquad(
    private val b0: Float,
    private val b1: Float,
    private val b2: Float,
    private val a1: Float,
    private val a2: Float,
) {
    private var x1 = 0f
    private var x2 = 0f
    private var y1 = 0f
    private var y2 = 0f

    fun process(x: Float): Float {
        val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1
        x1 = x
        y2 = y1
        y1 = y
        return y
    }

    fun reset() {
        x1 = 0f
        x2 = 0f
        y1 = 0f
        y2 = 0f
    }

    companion object {
        fun highPass(sampleRate: Int, cutoffHz: Float, q: Float): Biquad {
            val w0 = 2.0 * PI * cutoffHz / sampleRate
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            val b0 = (1.0 + cosW0) / 2.0
            val b1 = -(1.0 + cosW0)
            val b2 = (1.0 + cosW0) / 2.0
            val a1 = -2.0 * cosW0
            val a2 = 1.0 - alpha
            return Biquad(
                (b0 / a0).toFloat(),
                (b1 / a0).toFloat(),
                (b2 / a0).toFloat(),
                (a1 / a0).toFloat(),
                (a2 / a0).toFloat(),
            )
        }
    }
}