package com.manalejandro.afinador.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.manalejandro.afinador.audio.TonePlayer
import com.manalejandro.afinador.audio.TunerEngine
import com.manalejandro.afinador.music.GuitarString
import com.manalejandro.afinador.music.NoteStabilizer
import com.manalejandro.afinador.music.NoteUtils
import com.manalejandro.afinador.music.Tuning
import com.manalejandro.afinador.music.Tunings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlin.math.abs

enum class TunerMode { AUTO, MANUAL }

/** What the tuner currently hears, mapped onto the active tuning. */
data class DetectedNote(
    val label: String,
    val frequency: Float,
    val cents: Float,
    val inTune: Boolean,
    val stringIndex: Int?,
)

data class TunerUiState(
    val hasPermission: Boolean = false,
    val listening: Boolean = false,
    val tuning: Tuning = Tunings.STANDARD,
    val mode: TunerMode = TunerMode.AUTO,
    val selectedStringIndex: Int = 0,
    val a4: Float = NoteUtils.DEFAULT_A4,
    val detected: DetectedNote? = null,
)

class TunerViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("afinador", Context.MODE_PRIVATE)

    private val engine = TunerEngine()
    private val tonePlayer = TonePlayer()

    /** Keeps the chromatic note from flickering around semitone boundaries. */
    private val noteStabilizer = NoteStabilizer()

    private val settings = MutableStateFlow(
        Settings(
            tuning = Tunings.byId(prefs.getString(KEY_TUNING, null) ?: Tunings.STANDARD.id),
            mode = if (prefs.getString(KEY_MODE, null) == TunerMode.MANUAL.name) {
                TunerMode.MANUAL
            } else {
                TunerMode.AUTO
            },
            selectedStringIndex = prefs.getInt(KEY_STRING, 0).coerceIn(0, 5),
            a4 = prefs.getFloat(KEY_A4, NoteUtils.DEFAULT_A4),
        )
    )
    private val permission = MutableStateFlow(false)

    private data class Settings(
        val tuning: Tuning,
        val mode: TunerMode,
        val selectedStringIndex: Int,
        val a4: Float,
    )

    val uiState: StateFlow<TunerUiState> =
        combine(settings, permission, engine.pitch) { s, granted, pitch ->
            if (pitch == null) noteStabilizer.reset()
            TunerUiState(
                hasPermission = granted,
                listening = granted && engine.isRunning,
                tuning = s.tuning,
                mode = s.mode,
                selectedStringIndex = s.selectedStringIndex,
                a4 = s.a4,
                detected = pitch?.let { mapPitch(it.frequency, s) },
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = TunerUiState(),
        )

    private fun mapPitch(frequency: Float, s: Settings): DetectedNote {
        val nearestStringIndex = s.tuning.strings.indices.minByOrNull { i ->
            abs(NoteUtils.centsOff(frequency, s.tuning.strings[i].frequency(s.a4)))
        }
        return when (s.mode) {
            TunerMode.AUTO -> {
                val midi = noteStabilizer.midiFor(frequency, s.a4)
                val target = NoteUtils.midiToFrequency(midi, s.a4)
                val cents = NoteUtils.centsOff(frequency, target)
                DetectedNote(
                    label = NoteUtils.noteLabel(midi),
                    frequency = frequency,
                    cents = cents,
                    inTune = abs(cents) <= NoteUtils.IN_TUNE_CENTS,
                    stringIndex = nearestStringIndex,
                )
            }
            TunerMode.MANUAL -> {
                val string = s.tuning.strings[s.selectedStringIndex]
                val cents = NoteUtils.centsOff(frequency, string.frequency(s.a4))
                DetectedNote(
                    label = string.label,
                    frequency = frequency,
                    cents = cents,
                    inTune = abs(cents) <= NoteUtils.IN_TUNE_CENTS,
                    stringIndex = s.selectedStringIndex,
                )
            }
        }
    }

    fun onPermissionResult(granted: Boolean) {
        permission.value = granted
        if (granted) engine.start(viewModelScope) else engine.stop()
    }

    /** Called from the Activity's onResume. */
    fun onScreenVisible() {
        if (permission.value) engine.start(viewModelScope)
    }

    /** Called from the Activity's onPause. */
    fun onScreenHidden() {
        engine.stop()
        tonePlayer.stop()
    }

    fun setTuning(tuning: Tuning) {
        settings.value = settings.value.copy(tuning = tuning)
        prefs.edit().putString(KEY_TUNING, tuning.id).apply()
    }

    fun setMode(mode: TunerMode) {
        settings.value = settings.value.copy(mode = mode)
        prefs.edit().putString(KEY_MODE, mode.name).apply()
    }

    /** Targets a string (switches to manual mode) and plays its reference tone. */
    fun selectString(index: Int) {
        val s = settings.value
        if (index !in s.tuning.strings.indices) return
        settings.value = s.copy(selectedStringIndex = index, mode = TunerMode.MANUAL)
        prefs.edit()
            .putInt(KEY_STRING, index)
            .putString(KEY_MODE, TunerMode.MANUAL.name)
            .apply()
        playReference(s.tuning.strings[index])
    }

    fun setA4(a4: Float) {
        val clamped = a4.coerceIn(MIN_A4, MAX_A4)
        settings.value = settings.value.copy(a4 = clamped)
        prefs.edit().putFloat(KEY_A4, clamped).apply()
    }

    /** Plays the reference tone of the targeted (or currently detected) string. */
    fun playReference() {
        val s = settings.value
        val index = if (s.mode == TunerMode.MANUAL) {
            s.selectedStringIndex
        } else {
            uiState.value.detected?.stringIndex ?: s.selectedStringIndex
        }
        playReference(s.tuning.strings[index])
    }

    private fun playReference(string: GuitarString) {
        tonePlayer.play(viewModelScope, string.frequency(settings.value.a4))
    }

    override fun onCleared() {
        engine.stop()
        tonePlayer.release()
        super.onCleared()
    }

    companion object {
        const val MIN_A4 = 430f
        const val MAX_A4 = 450f
        private const val KEY_TUNING = "tuning"
        private const val KEY_MODE = "mode"
        private const val KEY_STRING = "string"
        private const val KEY_A4 = "a4"
    }
}
