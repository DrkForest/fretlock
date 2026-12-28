package com.drkforest.fretlock.audio

import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

object NoteUtils {
    const val A4_FREQUENCY = 440.0
    const val A4_MIDI_NOTE = 69

    private const val LN_2 = 0.6931471805599453
    private val NOTE_NAMES = arrayOf(
        "C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B",
    )

    data class NoteInfo(
        val noteName: String,
        val octave: Int,
        val frequencyHz: Double,
        val cents: Double,
    ) {
        val fullName: String
            get() = "$noteName$octave"
    }

    fun frequencyToNote(frequencyHz: Double): NoteInfo? {
        if (!frequencyHz.isFinite() || frequencyHz <= 0.0) return null

        val midiExact = A4_MIDI_NOTE + 12.0 * ln(frequencyHz / A4_FREQUENCY) / LN_2
        val nearestMidi = midiExact.roundToInt()
        val noteIndex = ((nearestMidi % 12) + 12) % 12
        val octave = (nearestMidi - noteIndex) / 12 - 1
        val cents = ((midiExact - nearestMidi) * 100.0).coerceIn(-50.0, 50.0)

        return NoteInfo(
            noteName = NOTE_NAMES[noteIndex],
            octave = octave,
            frequencyHz = frequencyHz,
            cents = cents,
        )
    }

    fun noteToFrequency(noteName: String, octave: Int): Double? {
        val noteIndex = NOTE_NAMES.indexOf(noteName.uppercase())
        if (noteIndex < 0) return null

        val midiNote = (octave + 1) * 12 + noteIndex
        return midiToFrequency(midiNote.toDouble())
    }

    fun midiToFrequency(midiNote: Double): Double {
        return A4_FREQUENCY * 2.0.pow((midiNote - A4_MIDI_NOTE) / 12.0)
    }
}
