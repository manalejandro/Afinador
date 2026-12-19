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
    private val frame = 4096

    /** Fresh detector per signal: the anti-rumble filter is streaming. */
    private fun detect(samples: FloatArray) = PitchDetector(fs).detect(samples)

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
                    detect(signal.copyOfRange(offset, offset + frame))?.frequency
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
        // A string within the green zone (±8 cents) must be reported as in tune.
        val frequency = NoteUtils.midiToFrequency(45) * 2f.pow(3f / 1200f)
        val signal = sustained(frequency)
        val reading = detect(signal.copyOfRange(0, frame))?.frequency
        val cents = NoteUtils.centsOff(reading!!, NoteUtils.midiToFrequency(45))
        assertTrue("Expected in-tune reading, got $cents cents", Math.abs(cents) <= 8f)
    }

    /** Karplus-Strong plucked string with a noisy excitation and decay. */
    private fun karplusStrong(nominal: Float, seconds: Float = 2f): FloatArray {
        val total = (fs * seconds).toInt()
        val delay = Math.round(fs / nominal)
        val random = java.util.Random(nominal.toLong())
        val buffer = FloatArray(delay) { random.nextFloat() * 2f - 1f }
        val out = FloatArray(total)
        var index = 0
        for (i in 0 until total) {
            val current = buffer[index]
            val next = buffer[(index + 1) % delay]
            out[i] = current
            buffer[index] = 0.5f * (current + next) * 0.998f
            index = (index + 1) % delay
        }
        return out
    }

    /**
     * Independent reference pitch for a synthesized string: normalized
     * autocorrelation restricted to ±100 cents around the nominal, with
     * parabolic interpolation. Used to check the detector against the signal's
     * own pitch (the Karplus-Strong delay line is a few cents off nominal).
     */
    private fun referencePitch(x: FloatArray, approx: Float): Float {
        val minLag = (fs / (approx * 1.06f)).toInt()
        val maxLag = (fs / (approx * 0.94f)).toInt()
        val w = x.size - maxLag

        fun corr(lag: Int): Float {
            var s = 0.0
            var a = 0.0
            var b = 0.0
            for (i in 0 until w) {
                a += x[i] * x[i]
                b += x[i + lag] * x[i + lag]
                s += x[i] * x[i + lag]
            }
            val denom = Math.sqrt(a * b)
            return if (denom > 0) (s / denom).toFloat() else 0f
        }

        var bestLag = minLag
        var best = -1f
        for (lag in minLag..maxLag) {
            val v = corr(lag)
            if (v > best) {
                best = v
                bestLag = lag
            }
        }
        val y0 = corr(bestLag - 1)
        val y1 = corr(bestLag)
        val y2 = corr(bestLag + 1)
        val denom = 2f * (2f * y1 - y2 - y0)
        val refined = if (Math.abs(denom) < 1e-6f) bestLag.toFloat()
        else bestLag + (y2 - y0) / denom
        return fs / refined
    }

    @Test
    fun readsKarplusStrongStringsWithinTwoCentsOfTheirRealPitch() {
        for (midi in listOf(40, 45, 50, 55, 59, 64)) {
            val nominal = NoteUtils.midiToFrequency(midi)
            val signal = karplusStrong(nominal)
            val readings = listOf(4410, 13230, 22050).mapNotNull { offset ->
                detect(signal.copyOfRange(offset, offset + frame))?.frequency
            }
            assertTrue("Too few readings for MIDI $midi", readings.size >= 2)
            val median = readings.sorted()[readings.size / 2]

            val segment = signal.copyOfRange(22050, 22050 + 16384)
            val reference = referencePitch(segment, nominal)
            val cents = NoteUtils.centsOff(median, reference)
            assertTrue(
                "MIDI $midi: detector ${median} Hz vs reference ${reference} Hz ($cents cents)",
                Math.abs(cents) <= 2f,
            )
            assertEquals("Wrong note for MIDI $midi", midi, NoteStabilizer().midiFor(median))
        }
    }
}