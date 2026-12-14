package com.manalejandro.afinador.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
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
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Captures microphone audio and emits a smoothed stream of pitch estimates.
 *
 * Emits null while there is no confident signal (silence / noise), so the UI can
 * fall back to a "listening" state.
 */
class TunerEngine {

    companion object {
        const val SAMPLE_RATE = 44100
        private const val FRAME_SIZE = 2048
        // Nylon (classical) strings are quiet at arm's length; keep the gate
        // low (-48 dBFS) and rely on the confidence threshold to reject noise.
        private const val RMS_GATE = 0.004f
        private const val MIN_CONFIDENCE = 0.80f
        private const val SILENCE_TIMEOUT_MS = 600L
        private const val MEDIAN_WINDOW = 3
    }

    private val detector = PitchDetector(SAMPLE_RATE)

    private val _pitch = MutableStateFlow<PitchResult?>(null)
    val pitch: StateFlow<PitchResult?> = _pitch.asStateFlow()

    private var job: Job? = null
    private var lastVoiceMs = 0L

    val isRunning: Boolean get() = job?.isActive == true

    /**
     * Starts recording. Requires the RECORD_AUDIO permission to be granted.
     * Safe to call repeatedly; a no-op while already running.
     */
    @SuppressLint("MissingPermission")
    fun start(scope: CoroutineScope) {
        if (isRunning) return
        job = scope.launch(Dispatchers.IO) {
            val minBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_FLOAT,
            )
            if (minBuffer <= 0) return@launch

            val record = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_FLOAT,
                maxOf(minBuffer * 2, FRAME_SIZE * 4),
            )
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                record.release()
                return@launch
            }

            val frame = FloatArray(FRAME_SIZE)
            val recent = ArrayDeque<Float>(MEDIAN_WINDOW)

            try {
                record.startRecording()
                while (currentCoroutineContext().isActive) {
                    var read = 0
                    while (read < FRAME_SIZE && currentCoroutineContext().isActive) {
                        val n = record.read(frame, read, FRAME_SIZE - read, AudioRecord.READ_BLOCKING)
                        if (n <= 0) break
                        read += n
                    }
                    if (read < FRAME_SIZE) {
                        delay(10)
                        continue
                    }

                    if (rms(frame) < RMS_GATE) {
                        expireIfSilent()
                        continue
                    }

                    val result = detector.detect(frame)
                    if (result == null || result.confidence < MIN_CONFIDENCE) {
                        expireIfSilent()
                        continue
                    }

                    lastVoiceMs = System.currentTimeMillis()
                    recent.addLast(result.frequency)
                    if (recent.size > MEDIAN_WINDOW) recent.removeFirst()
                    val smoothed = median(recent)
                    _pitch.value = PitchResult(smoothed, result.confidence)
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

    private suspend fun expireIfSilent() {
        if (_pitch.value != null &&
            System.currentTimeMillis() - lastVoiceMs > SILENCE_TIMEOUT_MS
        ) {
            _pitch.value = null
        }
    }

    private fun rms(samples: FloatArray): Float {
        var sum = 0f
        for (s in samples) sum += s * s
        return sqrt(sum / samples.size)
    }

    private fun median(values: ArrayDeque<Float>): Float {
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid]
        else (sorted[mid - 1] + sorted[mid]) / 2f
    }
}
