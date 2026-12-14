package com.manalejandro.afinador.music

/**
 * A single guitar string: its position (6 = lowest, 1 = highest) and MIDI note.
 */
data class GuitarString(
    val number: Int,
    val midi: Int,
) {
    val label: String get() = NoteUtils.noteLabel(midi)
    val shortLabel: String get() = NoteUtils.noteName(midi)

    fun frequency(a4: Float = NoteUtils.DEFAULT_A4): Float =
        NoteUtils.midiToFrequency(midi, a4)
}

/**
 * A named guitar tuning, ordered from the lowest (6th) string to the highest (1st).
 */
data class Tuning(
    val id: String,
    val displayName: String,
    val strings: List<GuitarString>,
)

object Tunings {

    val STANDARD = Tuning(
        id = "standard",
        displayName = "Standard",
        strings = listOf(
            GuitarString(6, 40), // E2
            GuitarString(5, 45), // A2
            GuitarString(4, 50), // D3
            GuitarString(3, 55), // G3
            GuitarString(2, 59), // B3
            GuitarString(1, 64), // E4
        ),
    )

    val DROP_D = Tuning(
        id = "drop_d",
        displayName = "Drop D",
        strings = listOf(
            GuitarString(6, 38), // D2
            GuitarString(5, 45),
            GuitarString(4, 50),
            GuitarString(3, 55),
            GuitarString(2, 59),
            GuitarString(1, 64),
        ),
    )

    val HALF_STEP_DOWN = Tuning(
        id = "half_step_down",
        displayName = "Half Step Down",
        strings = listOf(
            GuitarString(6, 39), // D#2
            GuitarString(5, 44), // G#2
            GuitarString(4, 49), // C#3
            GuitarString(3, 54), // F#3
            GuitarString(2, 58), // A#3
            GuitarString(1, 63), // D#4
        ),
    )

    val OPEN_G = Tuning(
        id = "open_g",
        displayName = "Open G",
        strings = listOf(
            GuitarString(6, 38), // D2
            GuitarString(5, 43), // G2
            GuitarString(4, 50), // D3
            GuitarString(3, 55), // G3
            GuitarString(2, 59), // B3
            GuitarString(1, 62), // D4
        ),
    )

    val OPEN_D = Tuning(
        id = "open_d",
        displayName = "Open D",
        strings = listOf(
            GuitarString(6, 38), // D2
            GuitarString(5, 45), // A2
            GuitarString(4, 50), // D3
            GuitarString(3, 54), // F#3
            GuitarString(2, 57), // A3
            GuitarString(1, 62), // D4
        ),
    )

    val DADGAD = Tuning(
        id = "dadgad",
        displayName = "DADGAD",
        strings = listOf(
            GuitarString(6, 38), // D2
            GuitarString(5, 45), // A2
            GuitarString(4, 50), // D3
            GuitarString(3, 55), // G3
            GuitarString(2, 57), // A3
            GuitarString(1, 62), // D4
        ),
    )

    val ALL = listOf(STANDARD, DROP_D, HALF_STEP_DOWN, OPEN_G, OPEN_D, DADGAD)

    fun byId(id: String): Tuning = ALL.firstOrNull { it.id == id } ?: STANDARD
}
