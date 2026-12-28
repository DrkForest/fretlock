package com.drkforest.fretlock.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioEngineTest {
    @Test
    fun fallbackCandidatesPreferUnprocessedThenMicAt44100Before48000() {
        assertEquals(
            listOf(
                AudioConfig(AudioSourceKind.UNPROCESSED, 44100),
                AudioConfig(AudioSourceKind.MIC, 44100),
                AudioConfig(AudioSourceKind.UNPROCESSED, 48000),
                AudioConfig(AudioSourceKind.MIC, 48000),
            ),
            audioConfigCandidates(),
        )
    }

    @Test
    fun fallsBackToMicAt44100AndEmitsPitch() {
        val attempts = mutableListOf<AudioConfig>()
        val fake = FakeRecorder(
            config = AudioConfig(AudioSourceKind.MIC, 44100),
            frames = listOf(pcmSine(440.0, 44100)),
        )
        val engine = AudioEngine(
            recorderOpener = PcmRecorderOpener { config ->
                attempts += config
                if (config == AudioConfig(AudioSourceKind.UNPROCESSED, 44100)) {
                    throw IllegalStateException("unprocessed unavailable")
                }
                fake
            },
            detectorFactory = { sampleRate -> PitchDetector(sampleRate = sampleRate) },
            dispatcher = Dispatchers.Unconfined,
        )

        engine.start()

        assertEquals(
            listOf(
                AudioConfig(AudioSourceKind.UNPROCESSED, 44100),
                AudioConfig(AudioSourceKind.MIC, 44100),
            ),
            attempts,
        )
        val pitch = engine.pitch.value
        assertNotNull(pitch)
        assertFrequency(440.0, pitch!!.frequencyHz)
        assertTrue(fake.started)
        assertTrue(fake.stopped)
        assertTrue(fake.released)
        assertEquals(AudioEngineStatus.Running(fake.config), engine.status.value)
    }

    @Test
    fun fallsBackTo48000When44100IsUnsupported() {
        val attempts = mutableListOf<AudioConfig>()
        val fallbackConfig = AudioConfig(AudioSourceKind.UNPROCESSED, 48000)
        val fake = FakeRecorder(
            config = fallbackConfig,
            frames = listOf(pcmSine(440.0, 48000)),
        )
        val engine = AudioEngine(
            recorderOpener = PcmRecorderOpener { config ->
                attempts += config
                if (config.sampleRate == 44100) {
                    throw IllegalArgumentException("44100 unsupported")
                }
                fake
            },
            detectorFactory = { sampleRate -> PitchDetector(sampleRate = sampleRate) },
            dispatcher = Dispatchers.Unconfined,
        )

        engine.start()

        assertEquals(
            listOf(
                AudioConfig(AudioSourceKind.UNPROCESSED, 44100),
                AudioConfig(AudioSourceKind.MIC, 44100),
                fallbackConfig,
            ),
            attempts,
        )
        val pitch = engine.pitch.value
        assertNotNull(pitch)
        assertFrequency(440.0, pitch!!.frequencyHz)
        assertTrue(fake.started)
        assertTrue(fake.stopped)
        assertTrue(fake.released)
        assertEquals(AudioEngineStatus.Running(fallbackConfig), engine.status.value)
    }

    @Test
    fun permissionDeniedStopsFallbackAndUpdatesStatus() {
        val attempts = mutableListOf<AudioConfig>()
        val engine = AudioEngine(
            recorderOpener = PcmRecorderOpener { config ->
                attempts += config
                throw SecurityException("RECORD_AUDIO denied")
            },
            detectorFactory = { sampleRate -> PitchDetector(sampleRate = sampleRate) },
            dispatcher = Dispatchers.Unconfined,
        )

        engine.start()

        assertEquals(
            listOf(AudioConfig(AudioSourceKind.UNPROCESSED, 44100)),
            attempts,
        )
        assertEquals(AudioEngineStatus.PermissionDenied, engine.status.value)
        assertNull(engine.pitch.value)
    }

    @Test
    fun allConfigurationsFailingProducesErrorStatus() {
        val attempts = mutableListOf<AudioConfig>()
        val engine = AudioEngine(
            recorderOpener = PcmRecorderOpener { config ->
                attempts += config
                throw IllegalStateException("no audio input")
            },
            detectorFactory = { sampleRate -> PitchDetector(sampleRate = sampleRate) },
            dispatcher = Dispatchers.Unconfined,
        )

        engine.start()

        assertEquals(audioConfigCandidates(), attempts)
        assertEquals(AudioEngineStatus.Error("no audio input"), engine.status.value)
        assertNull(engine.pitch.value)
    }

    private fun pcmSine(
        frequencyHz: Double,
        sampleRate: Int,
        size: Int = PitchDetector.BUFFER_SIZE,
        amplitude: Double = 0.5,
    ): ShortArray {
        return ShortArray(size) { index ->
            val value = amplitude * sin(2.0 * PI * frequencyHz * index / sampleRate)
            (value * 32767.0).roundToInt().toShort()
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

    private class FakeRecorder(
        override val config: AudioConfig,
        frames: List<ShortArray>,
    ) : PcmRecorder {
        private val pendingFrames = frames.toMutableList()
        var started = false
        var stopped = false
        var released = false

        override fun start() {
            started = true
        }

        override fun read(buffer: ShortArray, offset: Int, size: Int): Int {
            val frame = pendingFrames.removeFirstOrNull()
                ?: throw CancellationException("test input finished")
            val count = minOf(size, frame.size)
            frame.copyInto(buffer, offset, 0, count)
            return count
        }

        override fun stop() {
            stopped = true
        }

        override fun release() {
            released = true
        }
    }
}
