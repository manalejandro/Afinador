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
import kotlin.math.pow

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
    val offsetCents: Int = 0,
    val detected: DetectedNote? = null,
)

class TunerViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("afinador", Context.MODE_PRIVATE)

    private val engine = TunerEngine()
    private val tonePlayer = TonePlayer()

    /** Keeps the chromatic note from flickering around semitone boundaries. */
    private val noteStabilizer = NoteStabilizer()

    /** Green-zone hysteresis latch. */
    private var inTuneLatch = false

    private val settings = MutableStateFlow(
        Settings(
            tuning = Tunings.byId(prefs.getString(KEY_TUNING, null) ?: Tunings.STANDARD.id),
            // Always start in Auto: a leftover Manual target is the number one
            // reason a tuner looks "way off" when comparing apps.
            mode = TunerMode.AUTO,
            selectedStringIndex = prefs.getInt(KEY_STRING, 0).coerceIn(0, 5),
            a4 = prefs.getFloat(KEY_A4, NoteUtils.DEFAULT_A4),
            offsetCents = prefs.getInt(KEY_OFFSET, 0).coerceIn(-MAX_OFFSET_CENTS, MAX_OFFSET_CENTS),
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
        val offsetCents: Int,
    )

    val uiState: StateFlow<TunerUiState> =
        combine(settings, permission, engine.pitch) { s, granted, pitch ->
            if (pitch == null) {
                noteStabilizer.reset()
                inTuneLatch = false
            }
            TunerUiState(
                hasPermission = granted,
                listening = granted && engine.isRunning,
                tuning = s.tuning,
                mode = s.mode,
                selectedStringIndex = s.selectedStringIndex,
                a4 = s.a4,
                offsetCents = s.offsetCents,
                detected = pitch?.let { mapPitch(it.frequency, s) },
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = TunerUiState(),
        )

    /**
     * Green zone with hysteresis: the needle lights up within ±8 cents and
     * stays green until ±12, so it does not flicker at the edge.
     */
    private fun inTune(cents: Float): Boolean {
        val threshold = if (inTuneLatch) {
            NoteUtils.IN_TUNE_EXIT_CENTS
        } else {
            NoteUtils.IN_TUNE_CENTS
        }
        inTuneLatch = abs(cents) <= threshold
        return inTuneLatch
    }

    private fun mapPitch(frequency: Float, s: Settings): DetectedNote {
        // The fine offset is a calibration shift: applying it to the reference
        // A4 is equivalent to shifting every reading by that many cents.
        val a4 = s.a4 * 2f.pow(s.offsetCents / 1200f)
        return when (s.mode) {
            TunerMode.AUTO -> {
                // String-aware auto mode: show the string being played, like a
                // guitar tuner, instead of the nearest chromatic note. Falls
                // back to chromatic for notes outside every string.
                val match = TuningMatcher.match(frequency, s.tuning, a4)
                if (match != null) {
                    noteStabilizer.reset()
                    val string = s.tuning.strings[match.index]
                    DetectedNote(
                        label = string.label,
                        frequency = frequency,
                        cents = match.cents,
                        inTune = inTune(match.cents),
                        stringIndex = match.index,
                    )
                } else {
                    val midi = noteStabilizer.midiFor(frequency, a4)
                    val target = NoteUtils.midiToFrequency(midi, a4)
                    val cents = NoteUtils.centsOff(frequency, target)
                    DetectedNote(
                        label = NoteUtils.noteLabel(midi),
                        frequency = frequency,
                        cents = cents,
                        inTune = inTune(cents),
                        stringIndex = null,
                    )
                }
            }
            TunerMode.MANUAL -> {
                val string = s.tuning.strings[s.selectedStringIndex]
                val cents = NoteUtils.centsOff(frequency, string.frequency(a4))
                // If the user is clearly playing another string, say so instead
                // of showing a huge deviation against the selected target.
                val other = TuningMatcher.match(frequency, s.tuning, a4)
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
                    inTune = inTune(cents),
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
        val a4 = s.a4 * 2f.pow(s.offsetCents / 1200f)
        engine.setTargets(s.tuning.strings.map { it.frequency(a4) }.toFloatArray())
    }

    /**
     * Fine calibration offset in cents, to align with another tuner or a
     * reference instrument when a constant difference is observed.
     */
    fun setOffsetCents(cents: Int) {
        val clamped = cents.coerceIn(-MAX_OFFSET_CENTS, MAX_OFFSET_CENTS)
        settings.value = settings.value.copy(offsetCents = clamped)
        prefs.edit().putInt(KEY_OFFSET, clamped).apply()
        updateTargets()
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
        val s = settings.value
        val a4 = s.a4 * 2f.pow(s.offsetCents / 1200f)
        tonePlayer.play(viewModelScope, string.frequency(a4))
    }

    override fun onCleared() {
        engine.stop()
        tonePlayer.release()
        super.onCleared()
    }

    companion object {
        const val MIN_A4 = 430f
        const val MAX_A4 = 450f
        const val MAX_OFFSET_CENTS = 10
        private const val KEY_TUNING = "tuning"
        private const val KEY_STRING = "string"
        private const val KEY_A4 = "a4"
        private const val KEY_OFFSET = "offset"
    }
}
