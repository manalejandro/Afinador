package com.manalejandro.afinador.audio

import kotlin.math.abs

/**
 * Turns a stream of per-frame pitch estimates into a stable, settled reading.
 *
 * A plucked string is briefly sharp right after the attack (pick/finger
 * displacement raises the tension, and the bright inharmonic partials that
 * dominate the first milliseconds pull the period estimate up). Showing that
 * transient makes the needle sit "close but not green" and invites the player
 * to chase a pitch that is about to drop on its own.
 *
 * After each onset the tracker therefore holds the display until the pitch
 * stops drifting. It does NOT latch onto a single frame: the readings gathered
 * while settling seed the median, so a lone outlier (a subharmonic slip or a
 * noisy low-string frame) cannot capture the needle. Once settled, a small
 * median kills single-frame outliers and an EMA keeps the needle from
 * flickering at the edge of the green zone. A large jump is a new string, so it
 * snaps instead of gliding through wrong intermediate notes.
 *
 * Pure Kotlin so the lock-on behaviour can be unit tested on the JVM.
 */
class PitchTracker(
    private val minConfidence: Float = 0.75f,
    private val medianWindow: Int = 3,
    private val smoothingAlpha: Float = 0.4f,
    /** A reading this far from the smoothed value is a different string. */
    private val jumpFraction: Float = 0.05f,
    /** Two consecutive readings within this fraction count as "settled". */
    private val settleTolerance: Float = 0.002f,
    /** Never hold the display longer than this many frames after an onset. */
    private val maxSettleWait: Int = 5,
) {

    private var smoothed = 0f
    private val recent = ArrayDeque<Float>()

    private var settling = false
    private val settleBuf = ArrayDeque<Float>()
    private var settleWait = 0

    /** The last locked frequency (0 while nothing is locked). */
    val frequency: Float get() = smoothed

    /** A new pluck began: drop the old note and wait for the attack to settle. */
    fun onOnset() {
        settling = true
        settleBuf.clear()
        settleWait = 0
        recent.clear()
        smoothed = 0f
    }

    /** The signal disappeared: forget everything so the next pluck starts clean. */
    fun onSilence() {
        settling = false
        settleBuf.clear()
        recent.clear()
        smoothed = 0f
    }

    /**
     * Feeds one detector result. Returns the smoothed frequency to display, or
     * null while the attack is still settling or there is no confident reading.
     */
    fun accept(result: PitchResult?): Float? {
        if (result == null || result.confidence < minConfidence) return null

        if (settling) {
            settleWait++
            settleBuf.addLast(result.frequency)
            if (settleBuf.size > medianWindow) settleBuf.removeFirst()
            val n = settleBuf.size
            val stable = n >= 2 &&
                abs(settleBuf[n - 1] - settleBuf[n - 2]) < settleBuf[n - 1] * settleTolerance
            if (!stable && settleWait < maxSettleWait) return null
            // Settled (or waited long enough): seed the median with the gathered
            // readings so a lone outlier cannot capture the needle. The median
            // discards the odd sharp-attack or subharmonic slip in the window.
            settling = false
            recent.clear()
            for (f in settleBuf) recent.addLast(f)
            smoothed = median(recent)
            return smoothed
        }

        val isJump = smoothed > 0f &&
            abs(result.frequency - smoothed) > smoothed * jumpFraction
        if (isJump) {
            recent.clear()
            smoothed = result.frequency
        } else {
            recent.addLast(result.frequency)
            if (recent.size > medianWindow) recent.removeFirst()
            val medianValue = median(recent)
            smoothed = if (smoothed == 0f) {
                medianValue
            } else {
                smoothed + smoothingAlpha * (medianValue - smoothed)
            }
        }
        return smoothed
    }

    private fun median(values: ArrayDeque<Float>): Float {
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid]
        else (sorted[mid - 1] + sorted[mid]) / 2f
    }
}
