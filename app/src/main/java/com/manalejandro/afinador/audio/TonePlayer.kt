package com.manalejandro.afinador.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * Plays a guitar-like reference tone for tuning by ear.
 *
 * The tone is synthesized as a plucked string: a fundamental plus a handful of
 * harmonics with an exponential decay envelope.
 */
class TonePlayer {

    companion object {
        private const val SAMPLE_RATE = 44100
        private const val DURATION_SECONDS = 2.5f
        private const val HARMONICS = 6
    }

    private var track: AudioTrack? = null
    private var job: Job? = null

    /** Plays [frequency] Hz, stopping any tone already playing. */
    fun play(scope: CoroutineScope, frequency: Float) {
        stop()
        job = scope.launch(Dispatchers.IO) {
            val samples = synthesize(frequency)
            val minBuffer = AudioTrack.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_FLOAT,
            )
            if (minBuffer <= 0) return@launch

            val audioTrack = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .build()
                )
                .setBufferSizeInBytes(maxOf(minBuffer, samples.size * 4))
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            synchronized(this@TonePlayer) {
                track = audioTrack
            }
            audioTrack.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
            audioTrack.play()
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        synchronized(this) {
            track?.let {
                runCatching { it.stop() }
                it.release()
            }
            track = null
        }
    }

    fun release() = stop()

    private fun synthesize(frequency: Float): FloatArray {
        val count = (SAMPLE_RATE * DURATION_SECONDS).toInt()
        val samples = FloatArray(count)
        val attackSamples = (SAMPLE_RATE * 0.005f).toInt()
        val decay = 1.6f // seconds; higher strings ring a bit shorter

        for (i in 0 until count) {
            val t = i.toFloat() / SAMPLE_RATE
            var value = 0f
            for (h in 1..HARMONICS) {
                val harmonicFreq = frequency * h
                if (harmonicFreq > SAMPLE_RATE / 2f) break
                val amplitude = 1f / Math.pow(h.toDouble(), 1.4).toFloat()
                value += amplitude * sin(2.0 * PI * harmonicFreq * t).toFloat()
            }
            val envelope = exp(-t / decay * (frequency / 220f).coerceIn(0.6f, 2f))
            val attack = min(1f, i.toFloat() / attackSamples)
            samples[i] = value * envelope * attack * 0.25f
        }
        return samples
    }
}
