package com.manalejandro.afinador

import com.manalejandro.afinador.audio.PitchResult
import com.manalejandro.afinador.audio.PitchTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * JVM tests for the lock-on / smoothing behaviour that decides what the needle
 * shows. The important property: a sharp pluck attack must not be displayed as
 * the note (it sits "close but not green" and invites mis-tuning); the tracker
 * waits for the pitch to settle first.
 */
class PitchTrackerTest {

    private fun result(frequency: Float, confidence: Float = 0.95f) =
        PitchResult(frequency, confidence)

    @Test
    fun locksOntoAStableNote() {
        val tracker = PitchTracker()
        tracker.onOnset()
        // A few identical readings: the attack is already settled.
        var locked: Float? = null
        repeat(6) { locked = tracker.accept(result(196.0f)) }
        assertEquals(196.0f, locked!!, 0.01f)
    }

    @Test
    fun doesNotDisplayTheSharpAttack() {
        val tracker = PitchTracker()
        tracker.onOnset()
        // Attack starts ~30 cents sharp and settles to 196 Hz over a few frames.
        val attack = listOf(199.5f, 198.2f, 197.0f, 196.3f, 196.05f, 196.0f, 196.0f)
        val shown = mutableListOf<Float>()
        for (f in attack) tracker.accept(result(f))?.let { shown.add(it) }
        // Nothing shown while the pitch is still drifting down.
        assertTrue("Expected the attack to be held back, got $shown", shown.isNotEmpty())
        // The first displayed value must already be near the settled pitch,
        // never the sharp attack.
        assertTrue(
            "First displayed value ${shown.first()} is too sharp",
            abs(shown.first() - 196.0f) < 196.0f * 0.006f, // ~10 cents
        )
    }

    @Test
    fun settlesWithinTheWaitCapEvenIfNeverStable() {
        val tracker = PitchTracker(maxSettleWait = 4)
        tracker.onOnset()
        var locked: Float? = null
        // A slowly drifting pitch that never quite stabilizes.
        var f = 200.0f
        repeat(8) {
            locked = tracker.accept(result(f))
            f -= 0.3f
        }
        assertTrue("Tracker never locked despite the wait cap", locked != null)
    }

    @Test
    fun snapsOnAStringChange() {
        val tracker = PitchTracker()
        tracker.onOnset()
        repeat(5) { tracker.accept(result(196.0f)) } // locked on G3
        // Jump to the low E (a different string, >5% away): snap, don't glide.
        val snapped = tracker.accept(result(82.41f))
        assertEquals(82.41f, snapped!!, 0.01f)
    }

    @Test
    fun silenceResetsTheLock() {
        val tracker = PitchTracker()
        tracker.onOnset()
        repeat(5) { tracker.accept(result(196.0f)) }
        tracker.onSilence()
        assertEquals(0f, tracker.frequency, 0.001f)
        // After silence a new onset must settle again before displaying.
        tracker.onOnset()
        assertNull(tracker.accept(result(110.0f)))
    }

    @Test
    fun rejectsLowConfidenceReadings() {
        val tracker = PitchTracker()
        tracker.onOnset()
        repeat(5) { tracker.accept(result(196.0f, confidence = 0.95f)) }
        // A noisy, low-confidence frame must not move the needle.
        val before = tracker.frequency
        assertNull(tracker.accept(result(250.0f, confidence = 0.5f)))
        assertEquals(before, tracker.frequency, 0.001f)
    }

    @Test
    fun nullResultIsIgnored() {
        val tracker = PitchTracker()
        tracker.onOnset()
        repeat(5) { tracker.accept(result(196.0f)) }
        val before = tracker.frequency
        assertNull(tracker.accept(null))
        assertEquals(before, tracker.frequency, 0.001f)
    }

    @Test
    fun smoothsTowardTheMedianWithoutFlicker() {
        val tracker = PitchTracker()
        tracker.onOnset()
        repeat(5) { tracker.accept(result(196.0f)) }
        // A single-frame outlier is absorbed by the median, not shown raw.
        val after = tracker.accept(result(201.0f))!!
        assertTrue(
            "Outlier pulled the needle too far: $after",
            abs(after - 196.0f) < 2.0f,
        )
    }

    @Test
    fun settlingDoesNotLatchOntoASingleOutlier() {
        val tracker = PitchTracker(maxSettleWait = 3)
        tracker.onOnset()
        tracker.accept(result(196.0f))
        tracker.accept(result(300.0f)) // a subharmonic/noise slip while settling
        val shown = tracker.accept(result(196.0f)) // wait cap reached here
        assertNotNull("Tracker never displayed after the wait cap", shown)
        assertTrue(
            "Settling captured the outlier instead of the median: $shown",
            abs(shown!! - 196.0f) < 10f,
        )
    }
}
