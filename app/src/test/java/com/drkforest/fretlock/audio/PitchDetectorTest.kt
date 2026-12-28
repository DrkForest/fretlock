package com.drkforest.fretlock.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PitchDetectorTest {
    @Test
    fun sineA4IsDetectedAt44100Hz() {
        val detector = PitchDetector(44100)
        val result = detector.detect(sine(440.0, 44100))
        assertNotNull(result)
        assertFrequency(440.0, result!!.frequencyHz)
        assertTrue(result.confidence > 0.9)
        assertEquals(0.35, result.rms, 0.02)
    }

    @Test
    fun lowBassSinesAreDetectedAt44100Hz() {
        val detector = PitchDetector(44100)
        val frequencies = listOf(
            NoteUtils.noteToFrequency("E", 1)!!,
            NoteUtils.noteToFrequency("B", 1)!!,
            NoteUtils.noteToFrequency("E", 2)!!,
        )

        for (frequency in frequencies) {
            detector.reset()
            val result = detector.detect(sine(frequency, 44100))
            assertNotNull("No pitch for $frequency Hz", result)
            assertFrequency(frequency, result!!.frequencyHz, 8.0)
        }
    }

    @Test
    fun lowBassSinesAreDetectedAt48000Hz() {
        val detector = PitchDetector(PitchDetector.FALLBACK_SAMPLE_RATE)
        val frequencies = listOf(
            NoteUtils.noteToFrequency("E", 1)!!,
            NoteUtils.noteToFrequency("B", 1)!!,
            NoteUtils.noteToFrequency("E", 2)!!,
        )

        for (frequency in frequencies) {
            detector.reset()
            val result = detector.detect(sine(frequency, 48000))
            assertNotNull("No pitch for $frequency Hz", result)
            assertFrequency(frequency, result!!.frequencyHz, 8.0)
        }
    }

    @Test
    fun highSineNearUpperRangeIsDetected() {
        val detector = PitchDetector(44100)
        val result = detector.detect(sine(1480.0, 44100))
        assertNotNull(result)
        assertFrequency(1480.0, result!!.frequencyHz, 15.0)
    }

    @Test
    fun harmonicRichBassNoteDetectsFundamental() {
        val detector = PitchDetector(44100)
        val e2 = NoteUtils.noteToFrequency("E", 2)!!
        val signal = harmonics(
            fundamental = e2,
            sampleRate = 44100,
            amplitudes = listOf(0.55, 0.45, 0.30, 0.20, 0.12, 0.08),
        )

        val result = detector.detect(signal)
        assertNotNull(result)
        val note = NoteUtils.frequencyToNote(result!!.frequencyHz)
        assertNotNull(note)
        assertEquals("E", note!!.noteName)
        assertEquals(2, note.octave)
        assertTrue(abs(note.cents) < 10.0)
    }

    @Test
    fun strongSecondHarmonicDoesNotCauseOctaveError() {
        val detector = PitchDetector(44100)
        val e2 = NoteUtils.noteToFrequency("E", 2)!!
        val signal = harmonics(
            fundamental = e2,
            sampleRate = 44100,
            amplitudes = listOf(0.45, 0.90, 0.35, 0.20),
        )

        val result = detector.detect(signal)
        assertNotNull(result)
        val note = NoteUtils.frequencyToNote(result!!.frequencyHz)
        assertNotNull(note)
        assertEquals("E", note!!.noteName)
        assertEquals(2, note.octave)
        assertTrue(abs(note.cents) < 15.0)
    }

    @Test
    fun harmonicRichLowE1DetectsFundamental() {
        val detector = PitchDetector(44100)
        val e1 = NoteUtils.noteToFrequency("E", 1)!!
        val signal = harmonics(
            fundamental = e1,
            sampleRate = 44100,
            amplitudes = listOf(0.60, 0.40, 0.25, 0.15),
        )

        val result = detector.detect(signal)
        assertNotNull(result)
        val note = NoteUtils.frequencyToNote(result!!.frequencyHz)
        assertNotNull(note)
        assertEquals("E", note!!.noteName)
        assertEquals(1, note.octave)
        assertTrue(abs(note.cents) < 15.0)
    }

    @Test
    fun powerChordProducesStableBassPitch() {
        val detector = PitchDetector(44100)
        val e2 = NoteUtils.noteToFrequency("E", 2)!!
        val b2 = NoteUtils.noteToFrequency("B", 2)!!
        val chord = mix(
            sine(e2, 44100, amplitude = 0.55),
            sine(b2, 44100, amplitude = 0.45),
        )

        val result = detector.detect(chord)
        assertNotNull(result)
        assertTrue(result!!.frequencyHz in PitchDetector.MIN_FREQUENCY_HZ..250.0)
        assertTrue(result.confidence in 0.5..1.0)
    }

    @Test
    fun majorTriadIsHandledWithinSupportedRange() {
        val detector = PitchDetector(44100)
        val c4 = NoteUtils.noteToFrequency("C", 4)!!
        val e4 = NoteUtils.noteToFrequency("E", 4)!!
        val g4 = NoteUtils.noteToFrequency("G", 4)!!
        val chord = mix(
            sine(c4, 44100, amplitude = 0.4),
            sine(e4, 44100, amplitude = 0.35),
            sine(g4, 44100, amplitude = 0.3),
        )

        val result = detector.detect(chord)
        assertNotNull(result)
        assertTrue(result!!.frequencyHz in PitchDetector.MIN_FREQUENCY_HZ..250.0)
        assertTrue(result.confidence in 0.5..1.0)
        assertTrue(result.rms > 0.0)
    }

    @Test
    fun pcm16InputIsDetected() {
        val detector = PitchDetector(44100)
        val source = sine(440.0, 44100, amplitude = 0.5)
        val pcm = ShortArray(source.size) { index ->
            (source[index] * 32767.0).roundToInt().toShort()
        }

        val result = detector.detect(pcm)
        assertNotNull(result)
        assertFrequency(440.0, result!!.frequencyHz)
    }

    @Test
    fun silenceAndLowLevelSignalsAreRejected() {
        val detector = PitchDetector(rmsThreshold = 0.01)

        assertNull(detector.detect(DoubleArray(PitchDetector.BUFFER_SIZE)))
        assertNull(detector.detect(sine(440.0, 44100, amplitude = 0.005)))
        assertNotNull(detector.detect(sine(440.0, 44100, amplitude = 0.5)))
        assertNull(detector.detect(DoubleArray(PitchDetector.BUFFER_SIZE)))
    }

    @Test
    fun outOfRangeAndInvalidInputsReturnNull() {
        val detector = PitchDetector(44100)

        assertNull(detector.detect(DoubleArray(0)))
        assertNull(detector.detect(DoubleArray(100)))
        assertNull(detector.detect(DoubleArray(PitchDetector.BUFFER_SIZE) { Double.NaN }))
        assertNull(detector.detect(sine(20.0, 44100)))
        assertNull(detector.detect(sine(1800.0, 44100)))
    }

    @Test
    fun smoothingRejectsSingleFrameOutlier() {
        val detector = PitchDetector(44100, smoothingFrames = 3)
        val a4 = sine(440.0, 44100)
        val e2 = sine(NoteUtils.noteToFrequency("E", 2)!!, 44100)

        repeat(3) {
            val result = detector.detect(a4)
            assertNotNull(result)
            assertFrequency(440.0, result!!.frequencyHz)
        }

        val outlier = detector.detect(e2)
        assertNotNull(outlier)
        assertFrequency(440.0, outlier!!.frequencyHz, 15.0)

        val settled = detector.detect(e2)
        assertNotNull(settled)
        assertFrequency(NoteUtils.noteToFrequency("E", 2)!!, settled!!.frequencyHz, 15.0)
    }

    @Test
    fun resetClearsSmoothingState() {
        val detector = PitchDetector(44100, smoothingFrames = 5)
        detector.detect(sine(440.0, 44100))
        detector.detect(sine(440.0, 44100))
        detector.reset()

        val result = detector.detect(sine(NoteUtils.noteToFrequency("E", 2)!!, 44100))
        assertNotNull(result)
        assertFrequency(NoteUtils.noteToFrequency("E", 2)!!, result!!.frequencyHz, 8.0)
    }

    private fun sine(
        frequencyHz: Double,
        sampleRate: Int,
        size: Int = PitchDetector.BUFFER_SIZE,
        amplitude: Double = 0.5,
        phase: Double = 0.0,
    ): DoubleArray {
        return DoubleArray(size) { index ->
            amplitude * sin(2.0 * PI * frequencyHz * index / sampleRate + phase)
        }
    }

    private fun harmonics(
        fundamental: Double,
        sampleRate: Int,
        amplitudes: List<Double>,
        size: Int = PitchDetector.BUFFER_SIZE,
    ): DoubleArray {
        val signal = DoubleArray(size)
        for (index in 0 until size) {
            var value = 0.0
            for (harmonicIndex in amplitudes.indices) {
                val harmonic = harmonicIndex + 1
                value += amplitudes[harmonicIndex] *
                    sin(2.0 * PI * fundamental * harmonic * index / sampleRate)
            }
            signal[index] = value
        }
        return signal
    }

    private fun mix(vararg signals: DoubleArray): DoubleArray {
        val size = signals.minOf { it.size }
        return DoubleArray(size) { index ->
            signals.sumOf { it[index] }
        }
    }

    private fun assertFrequency(
        expectedHz: Double,
        actualHz: Double,
        toleranceCents: Double = 5.0,
    ) {
        val cents = 1200.0 * log2(actualHz / expectedHz)
        assertTrue(
            "Expected $expectedHz Hz but got $actualHz Hz ($cents cents)",
            abs(cents) <= toleranceCents,
        )
    }
}
