package com.manalejandro.afinador.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import com.manalejandro.afinador.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.sqrt

/**
 * Captures microphone audio and emits a smoothed stream of pitch estimates.
 *
 * Emits null while there is no confident signal (silence / noise), so the UI can
 * fall back to a "listening" state.
 *
 * Real devices differ a lot in what `AudioRecord` accepts: sample rate, PCM
 * float support and the raw "unprocessed" source are all optional. The engine
 * probes combinations until one initializes, like commercial tuners do, so it
 * works on cheap phones as well as flagships.
 */
class TunerEngine {

    companion object {
        private const val TAG = "TunerEngine"

        /**
         * 4096 samples ≈ 93 ms at 44.1 kHz: enough periods of the low E2
         * (~4) for a stable estimate, still responsive enough for a tuner.
         */
        private const val FRAME_SIZE = 4096
        private val CANDIDATE_RATES = intArrayOf(44100, 48000, 22050)

        // Nylon (classical) strings are quiet at arm's length; keep the gate
        // low (-50 dBFS) and rely on the confidence threshold to reject noise.
        private const val RMS_GATE = 0.003f
        private const val MIN_CONFIDENCE = 0.75f

        /** Hold the last note briefly so the needle does not blink between plucks. */
        private const val SILENCE_TIMEOUT_MS = 1200L
    }

    private data class Capture(
        val record: AudioRecord,
        val sampleRate: Int,
        val floatRead: Boolean,
    )

    private val _pitch = MutableStateFlow<PitchResult?>(null)
    val pitch: StateFlow<PitchResult?> = _pitch.asStateFlow()

    /** Frequencies of the strings currently being tuned (for subharmonic rescue). */
    @Volatile
    private var targets: FloatArray = FloatArray(0)

    fun setTargets(frequencies: FloatArray) {
        targets = frequencies
    }

    private var job: Job? = null
    private var lastVoiceMs = 0L

    val isRunning: Boolean get() = job?.isActive == true

    /**
     * Starts recording. Requires the RECORD_AUDIO permission to be granted.
     * Safe to call repeatedly; a no-op while already running.
     */
    fun start(scope: CoroutineScope) {
        if (isRunning) return
        job = scope.launch(Dispatchers.IO) {
            val openedAt = System.currentTimeMillis()
            val capture = openCapture() ?: return@launch
            val record = capture.record
            val detector = PitchDetector(capture.sampleRate)
            if (BuildConfig.DEBUG) {
                Log.d(
                    TAG,
                    "capture opened in ${System.currentTimeMillis() - openedAt} ms " +
                        "(rate=${capture.sampleRate}, float=${capture.floatRead})",
                )
            }

            val frame = FloatArray(FRAME_SIZE)
            val shortBuffer = ShortArray(FRAME_SIZE)
            val tracker = PitchTracker(minConfidence = MIN_CONFIDENCE)
            var lastRms = 0f
            var firstFrameAt = 0L
            var firstPitchAt = 0L

            try {
                record.startRecording()
                while (currentCoroutineContext().isActive) {
                    val read = readFrame(capture, frame, shortBuffer)
                    if (read < FRAME_SIZE) {
                        delay(10)
                        continue
                    }
                    if (firstFrameAt == 0L) {
                        firstFrameAt = System.currentTimeMillis()
                        if (BuildConfig.DEBUG) {
                            Log.d(TAG, "first frame after ${firstFrameAt - openedAt} ms")
                        }
                    }

                    val level = rms(frame)
                    if (level < RMS_GATE) {
                        lastRms = 0f
                        tracker.onSilence()
                        expireIfSilent()
                        continue
                    }

                    // Right after the pluck the string is briefly sharp. Skip the
                    // onset frame (the first loud frame after silence, or a sudden
                    // 4x jump) and let the tracker wait for the attack to settle.
                    val jump = lastRms > 0f && level > lastRms * 4f
                    val onset = lastRms == 0f || jump
                    lastRms = if (lastRms == 0f) level else 0.8f * lastRms + 0.2f * level
                    if (onset) {
                        tracker.onOnset()
                        continue
                    }

                    val result = detector.detect(frame, targets)
                    val confident = result != null && result.confidence >= MIN_CONFIDENCE
                    if (confident) lastVoiceMs = System.currentTimeMillis()

                    // The tracker waits out the sharp attack, then median+EMA
                    // smooths the settled note and snaps on string changes.
                    val smoothed = tracker.accept(result)
                    if (smoothed == null) {
                        if (!confident && expireIfSilent()) tracker.onSilence()
                        continue
                    }
                    if (BuildConfig.DEBUG) {
                        if (firstPitchAt == 0L) {
                            firstPitchAt = System.currentTimeMillis()
                            Log.d(TAG, "first pitch after ${firstPitchAt - openedAt} ms")
                        }
                        Log.d(
                            TAG,
                            "rate=${capture.sampleRate} f=%.2f Hz conf=%.2f".format(
                                smoothed, result!!.confidence
                            ),
                        )
                    }
                    _pitch.value = PitchResult(smoothed, result!!.confidence)
                }
            } finally {
                runCatching { record.stop() }
                record.release()
                _pitch.value = null
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        _pitch.value = null
    }

    /**
     * Tries the unprocessed source first (cleanest signal for pitch detection),
     * then the normal microphone; each with the supported rates and both PCM
     * float and 16-bit encodings.
     */
    @SuppressLint("MissingPermission")
    private fun openCapture(): Capture? {
        val sources = intArrayOf(
            MediaRecorder.AudioSource.UNPROCESSED,
            MediaRecorder.AudioSource.MIC,
        )
        for (source in sources) {
            for (rate in CANDIDATE_RATES) {
                for (floatRead in booleanArrayOf(true, false)) {
                    val encoding = if (floatRead) {
                        AudioFormat.ENCODING_PCM_FLOAT
                    } else {
                        AudioFormat.ENCODING_PCM_16BIT
                    }
                    val minBuffer = AudioRecord.getMinBufferSize(
                        rate,
                        AudioFormat.CHANNEL_IN_MONO,
                        encoding,
                    )
                    if (minBuffer <= 0) continue

                    val record = try {
                        AudioRecord(
                            source,
                            rate,
                            AudioFormat.CHANNEL_IN_MONO,
                            encoding,
                            maxOf(minBuffer * 2, FRAME_SIZE * 4),
                        )
                    } catch (t: Throwable) {
                        null
                    } ?: continue

                    if (record.state == AudioRecord.STATE_INITIALIZED) {
                        return Capture(record, rate, floatRead)
                    }
                    record.release()
                }
            }
        }
        return null
    }

    private fun readFrame(capture: Capture, frame: FloatArray, shorts: ShortArray): Int {
        var read = 0
        if (capture.floatRead) {
            while (read < frame.size) {
                val n = capture.record.read(
                    frame, read, frame.size - read, AudioRecord.READ_BLOCKING
                )
                if (n <= 0) break
                read += n
            }
        } else {
            while (read < frame.size) {
                val n = capture.record.read(
                    shorts, read, frame.size - read, AudioRecord.READ_BLOCKING
                )
                if (n <= 0) break
                read += n
            }
            for (i in 0 until read) frame[i] = shorts[i] / 32768f
        }
        return read
    }

    private fun expireIfSilent(): Boolean {
        if (_pitch.value != null &&
            System.currentTimeMillis() - lastVoiceMs > SILENCE_TIMEOUT_MS
        ) {
            _pitch.value = null
            return true
        }
        return false
    }

    private fun rms(samples: FloatArray): Float {
        var sum = 0f
        for (s in samples) sum += s * s
        return sqrt(sum / samples.size)
    }
}