package com.drkforest.fretlock.audio

import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteUtilsTest {
    @Test
    fun a4MapsToA4WithZeroCents() {
        val note = NoteUtils.frequencyToNote(440.0)
        assertNotNull(note)
        assertEquals("A", note!!.noteName)
        assertEquals(4, note.octave)
        assertEquals("A4", note.fullName)
        assertEquals(440.0, note.frequencyHz, 1e-9)
        assertEquals(0.0, note.cents, 1e-6)
    }

    @Test
    fun equalTemperamentFrequenciesAreCorrect() {
        assertEquals(440.0, NoteUtils.midiToFrequency(69.0), 1e-9)
        assertEquals(261.6255653005986, NoteUtils.noteToFrequency("C", 4)!!, 1e-9)
        assertEquals(41.20344461410874, NoteUtils.noteToFrequency("E", 1)!!, 1e-9)
        assertEquals(61.73541265701551, NoteUtils.noteToFrequency("B", 1)!!, 1e-9)
        assertEquals(82.40688922821748, NoteUtils.noteToFrequency("E", 2)!!, 1e-9)
    }

    @Test
    fun lowBassFrequenciesMapToExpectedNotes() {
        assertNote(NoteUtils.noteToFrequency("E", 1)!!, "E", 1, 0.0)
        assertNote(NoteUtils.noteToFrequency("B", 1)!!, "B", 1, 0.0)
        assertNote(NoteUtils.noteToFrequency("E", 2)!!, "E", 2, 0.0)
    }

    @Test
    fun centsAreReportedWithCorrectSignAndMagnitude() {
        val sharp = 440.0 * 2.0.pow(25.0 / 1200.0)
        val flat = 440.0 * 2.0.pow(-25.0 / 1200.0)

        assertNote(sharp, "A", 4, 25.0)
        assertNote(flat, "A", 4, -25.0)
    }

    @Test
    fun frequenciesBetweenNotesChooseNearestNote() {
        val betweenA4AndASharp4 = 440.0 * 2.0.pow(55.0 / 1200.0)
        assertNote(betweenA4AndASharp4, "A#", 4, -45.0)

        val betweenA4AndGSharp4 = 440.0 * 2.0.pow(-55.0 / 1200.0)
        assertNote(betweenA4AndGSharp4, "G#", 4, 45.0)
    }

    @Test
    fun invalidFrequenciesAndNamesReturnNull() {
        assertNull(NoteUtils.frequencyToNote(0.0))
        assertNull(NoteUtils.frequencyToNote(-440.0))
        assertNull(NoteUtils.frequencyToNote(Double.NaN))
        assertNull(NoteUtils.frequencyToNote(Double.POSITIVE_INFINITY))
        assertNull(NoteUtils.noteToFrequency("H", 4))
        assertNull(NoteUtils.noteToFrequency("", 4))
    }

    @Test
    fun notesRoundTripThroughFrequency() {
        val frequencies = listOf(
            NoteUtils.noteToFrequency("E", 1)!!,
            NoteUtils.noteToFrequency("B", 1)!!,
            NoteUtils.noteToFrequency("E", 2)!!,
            NoteUtils.noteToFrequency("G", 3)!!,
            NoteUtils.noteToFrequency("C#", 5)!!,
        )

        for (frequency in frequencies) {
            val note = NoteUtils.frequencyToNote(frequency)
            assertNotNull(note)
            val roundTrip = NoteUtils.noteToFrequency(note!!.noteName, note.octave)
            assertNotNull(roundTrip)
            assertEquals(frequency, roundTrip!!, frequency * 1e-9)
            assertTrue(note.cents in -50.0..50.0)
        }
    }

    private fun assertNote(
        frequency: Double,
        expectedName: String,
        expectedOctave: Int,
        expectedCents: Double,
    ) {
        val note = NoteUtils.frequencyToNote(frequency)
        assertNotNull(note)
        assertEquals(expectedName, note!!.noteName)
        assertEquals(expectedOctave, note.octave)
        assertEquals(expectedCents, note.cents, 1e-3)
        assertTrue(note.cents in -50.0..50.0)
    }
}
