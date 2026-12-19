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
import com.manalejandro.afinador.music.TuningMatcher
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
    /** In manual mode: the string the user seems to be playing, if different. */
    val suggestionLabel: String? = null,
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
            // Always start in Auto: a leftover Manual target is the number one
            // reason a tuner looks "way off" when comparing apps.
            mode = TunerMode.AUTO,
            selectedStringIndex = prefs.getInt(KEY_STRING, 0).coerceIn(0, 5),
            a4 = prefs.getFloat(KEY_A4, NoteUtils.DEFAULT_A4),
        )
    )
    private val permission = MutableStateFlow(false)

    init {
        updateTargets()
    }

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
        return when (s.mode) {
            TunerMode.AUTO -> {
                // String-aware auto mode: show the string being played, like a
                // guitar tuner, instead of the nearest chromatic note. Falls
                // back to chromatic for notes outside every string.
                val match = TuningMatcher.match(frequency, s.tuning, s.a4)
                if (match != null) {
                    noteStabilizer.reset()
                    val string = s.tuning.strings[match.index]
                    DetectedNote(
                        label = string.label,
                        frequency = frequency,
                        cents = match.cents,
                        inTune = abs(match.cents) <= NoteUtils.IN_TUNE_CENTS,
                        stringIndex = match.index,
                    )
                } else {
                    val midi = noteStabilizer.midiFor(frequency, s.a4)
                    val target = NoteUtils.midiToFrequency(midi, s.a4)
                    val cents = NoteUtils.centsOff(frequency, target)
                    DetectedNote(
                        label = NoteUtils.noteLabel(midi),
                        frequency = frequency,
                        cents = cents,
                        inTune = abs(cents) <= NoteUtils.IN_TUNE_CENTS,
                        stringIndex = null,
                    )
                }
            }
            TunerMode.MANUAL -> {
                val string = s.tuning.strings[s.selectedStringIndex]
                val cents = NoteUtils.centsOff(frequency, string.frequency(s.a4))
                // If the user is clearly playing another string, say so instead
                // of showing a huge deviation against the selected target.
                val other = TuningMatcher.match(frequency, s.tuning, s.a4)
                val suggestion = if (
                    other != null &&
                    other.index != s.selectedStringIndex &&
                    abs(other.cents) <= 35f
                ) {
                    s.tuning.strings[other.index].label
                } else {
                    null
                }
                DetectedNote(
                    label = string.label,
                    frequency = frequency,
                    cents = cents,
                    inTune = abs(cents) <= NoteUtils.IN_TUNE_CENTS,
                    stringIndex = s.selectedStringIndex,
                    suggestionLabel = suggestion,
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
        updateTargets()
    }

    fun setMode(mode: TunerMode) {
        settings.value = settings.value.copy(mode = mode)
    }

    /** Targets a string (switches to manual mode) and plays its reference tone. */
    fun selectString(index: Int) {
        val s = settings.value
        if (index !in s.tuning.strings.indices) return
        settings.value = s.copy(selectedStringIndex = index, mode = TunerMode.MANUAL)
        // Only the target is remembered; the mode is not, so the app always
        // starts in Auto on the next launch.
        prefs.edit().putInt(KEY_STRING, index).apply()
        playReference(s.tuning.strings[index])
    }

    fun setA4(a4: Float) {
        val clamped = a4.coerceIn(MIN_A4, MAX_A4)
        settings.value = settings.value.copy(a4 = clamped)
        prefs.edit().putFloat(KEY_A4, clamped).apply()
        updateTargets()
    }

    /** Keeps the engine's subharmonic rescue in sync with the active tuning. */
    private fun updateTargets() {
        val s = settings.value
        engine.setTargets(s.tuning.strings.map { it.frequency(s.a4) }.toFloatArray())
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
        private const val KEY_STRING = "string"
        private const val KEY_A4 = "a4"
    }
}
