package com.drkforest.fretlock.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
            detectorFactory = { config ->
                PitchDetector(
                    sampleRate = config.sampleRate,
                    rmsThreshold = 0.0,
                )
            },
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
            detectorFactory = { config ->
                PitchDetector(
                    sampleRate = config.sampleRate,
                    rmsThreshold = 0.0,
                )
            },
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
    fun silentUnprocessedFallsBackToMicAndEmitsPitch() {
        val attempts = mutableListOf<AudioConfig>()
        val unprocessedConfig = AudioConfig(AudioSourceKind.UNPROCESSED, 44100)
        val micConfig = AudioConfig(AudioSourceKind.MIC, 44100)
        val unprocessed = FakeRecorder(
            config = unprocessedConfig,
            frames = List(UNPROCESSED_PROBE_FRAMES) {
                ShortArray(PitchDetector.BUFFER_SIZE)
            },
        )
        val mic = FakeRecorder(
            config = micConfig,
            frames = listOf(pcmSine(440.0, 44100)),
        )
        val engine = AudioEngine(
            recorderOpener = PcmRecorderOpener { config ->
                attempts += config
                when (config) {
                    unprocessedConfig -> unprocessed
                    micConfig -> mic
                    else -> error("unexpected config $config")
                }
            },
            detectorFactory = { config ->
                PitchDetector(
                    sampleRate = config.sampleRate,
                    rmsThreshold = 0.0,
                )
            },
            dispatcher = Dispatchers.Unconfined,
        )

        engine.start()

        assertEquals(listOf(unprocessedConfig, micConfig), attempts)
        assertTrue(unprocessed.stopped)
        assertTrue(unprocessed.released)
        val pitch = engine.pitch.value
        assertNotNull(pitch)
        assertFrequency(440.0, pitch!!.frequencyHz)
        assertEquals(AudioEngineStatus.Running(micConfig), engine.status.value)
        assertTrue(mic.stopped)
        assertTrue(mic.released)
    }

    @Test
    fun closedGateSuppressesQuietMicFrame() {
        val config = AudioConfig(AudioSourceKind.MIC, 44100)
        val recorder = FakeRecorder(
            config = config,
            frames = listOf(pcmSine(440.0, 44100, amplitude = 0.002)),
        )
        val engine = AudioEngine(
            recorderOpener = PcmRecorderOpener { recorder },
            detectorFactory = { attempted ->
                PitchDetector(
                    sampleRate = attempted.sampleRate,
                    rmsThreshold = 0.0,
                )
            },
            dispatcher = Dispatchers.Unconfined,
        )

        engine.start()

        assertEquals(AudioEngineStatus.Running(config), engine.status.value)
        assertNull(engine.pitch.value)
        assertTrue(recorder.stopped)
        assertTrue(recorder.released)
    }

    @Test
    fun graceWindowHoldsLastPitchAcrossShortMissedFrames() {
        val config = AudioConfig(AudioSourceKind.MIC, 44100)
        val recorder = FakeRecorder(
            config = config,
            frames = listOf(
                pcmSine(440.0, 44100),
                pcmSine(1800.0, 44100),
                pcmSine(1800.0, 44100),
            ),
        )
        val engine = AudioEngine(
            recorderOpener = PcmRecorderOpener { recorder },
            detectorFactory = { attempted ->
                PitchDetector(
                    sampleRate = attempted.sampleRate,
                    rmsThreshold = 0.0,
                )
            },
            dispatcher = Dispatchers.Unconfined,
        )

        engine.start()

        val pitch = engine.pitch.value
        assertNotNull(pitch)
        assertFrequency(440.0, pitch!!.frequencyHz)
    }

    @Test
    fun graceWindowClearsPitchAfterRepeatedMisses() {
        val config = AudioConfig(AudioSourceKind.MIC, 44100)
        val recorder = FakeRecorder(
            config = config,
            frames = listOf(
                pcmSine(440.0, 44100),
                pcmSine(1800.0, 44100),
                pcmSine(1800.0, 44100),
                pcmSine(1800.0, 44100),
            ),
        )
        val engine = AudioEngine(
            recorderOpener = PcmRecorderOpener { recorder },
            detectorFactory = { attempted ->
                PitchDetector(
                    sampleRate = attempted.sampleRate,
                    rmsThreshold = 0.0,
                )
            },
            dispatcher = Dispatchers.Unconfined,
        )

        engine.start()

        assertEquals(AudioEngineStatus.Running(config), engine.status.value)
        assertNull(engine.pitch.value)
    }

    @Test
    fun negativeReadResultStopsLoopAndClearsState() {
        val config = AudioConfig(AudioSourceKind.UNPROCESSED, 44100)
        val attempts = mutableListOf<AudioConfig>()
        val recorder = FakeRecorder(
            config = config,
            frames = listOf(pcmSine(440.0, 44100)),
            readFailure = -3,
        )
        val engine = AudioEngine(
            recorderOpener = PcmRecorderOpener { attempted ->
                attempts += attempted
                if (attempted == config) recorder else error("unexpected config $attempted")
            },
            detectorFactory = { attempted ->
                PitchDetector(
                    sampleRate = attempted.sampleRate,
                    rmsThreshold = 0.0,
                )
            },
            dispatcher = Dispatchers.Unconfined,
        )

        engine.start()

        assertEquals(listOf(config), attempts)
        assertEquals(
            AudioEngineStatus.Error("AudioRecord read failed: -3"),
            engine.status.value,
        )
        assertNull(engine.pitch.value)
        assertEquals(0f, engine.signalLevel.value, 0f)
        assertTrue(recorder.stopped)
        assertTrue(recorder.released)
    }

    @Test
    fun permissionDeniedStopsFallbackAndUpdatesStatus() {
        val attempts = mutableListOf<AudioConfig>()
        val engine = AudioEngine(
            recorderOpener = PcmRecorderOpener { config ->
                attempts += config
                throw SecurityException("RECORD_AUDIO denied")
            },
            detectorFactory = { config ->
                PitchDetector(
                    sampleRate = config.sampleRate,
                    rmsThreshold = 0.0,
                )
            },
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
            detectorFactory = { config ->
                PitchDetector(
                    sampleRate = config.sampleRate,
                    rmsThreshold = 0.0,
                )
            },
            dispatcher = Dispatchers.Unconfined,
        )

        engine.start()

        assertEquals(audioConfigCandidates(), attempts)
        assertEquals(AudioEngineStatus.Error("no audio input"), engine.status.value)
        assertNull(engine.pitch.value)
    }

    @Test
    fun disabledGatePassesQuietMicFrameToDetector() {
        val config = AudioConfig(AudioSourceKind.MIC, 44100)
        val recorder = FakeRecorder(
            config = config,
            frames = listOf(pcmSine(440.0, 44100, amplitude = 0.002)),
        )
        val engine = AudioEngine(
            recorderOpener = PcmRecorderOpener { recorder },
            detectorFactory = { attempted ->
                PitchDetector(
                    sampleRate = attempted.sampleRate,
                    rmsThreshold = 0.0,
                )
            },
            dispatcher = Dispatchers.Unconfined,
        )

        engine.setNoiseGateConfig(NoiseGateConfig(enabled = false))
        engine.start()

        assertEquals(AudioEngineStatus.Running(config), engine.status.value)
        assertNull(engine.effectiveThresholdDb.value)
        assertTrue(engine.gateOpen.value)
        val pitch = engine.pitch.value
        assertNotNull(pitch)
        assertFrequency(440.0, pitch!!.frequencyHz)
    }

    @Test
    fun manualGateSuppressesFrameBelowManualThreshold() {
        val config = AudioConfig(AudioSourceKind.MIC, 44100)
        val recorder = FakeRecorder(
            config = config,
            frames = listOf(pcmSine(440.0, 44100, amplitude = 0.01)),
        )
        val engine = AudioEngine(
            recorderOpener = PcmRecorderOpener { recorder },
            detectorFactory = { attempted ->
                PitchDetector(
                    sampleRate = attempted.sampleRate,
                    rmsThreshold = 0.0,
                )
            },
            dispatcher = Dispatchers.Unconfined,
        )

        engine.setNoiseGateConfig(
            NoiseGateConfig(
                mode = NoiseGateMode.MANUAL,
                manualThresholdDb = -30f,
            ),
        )
        engine.start()

        assertEquals(AudioEngineStatus.Running(config), engine.status.value)
        assertEquals(-30f, engine.effectiveThresholdDb.value!!, 0.0001f)
        assertFalse(engine.gateOpen.value)
        assertNull(engine.pitch.value)
    }

    @Test
    fun manualGateOpensQuietFrameAboveManualThreshold() {
        val config = AudioConfig(AudioSourceKind.MIC, 44100)
        val recorder = FakeRecorder(
            config = config,
            frames = listOf(pcmSine(440.0, 44100, amplitude = 0.002)),
        )
        val engine = AudioEngine(
            recorderOpener = PcmRecorderOpener { recorder },
            detectorFactory = { attempted ->
                PitchDetector(
                    sampleRate = attempted.sampleRate,
                    rmsThreshold = 0.0,
                )
            },
            dispatcher = Dispatchers.Unconfined,
        )

        engine.setNoiseGateConfig(
            NoiseGateConfig(
                mode = NoiseGateMode.MANUAL,
                manualThresholdDb = -65f,
            ),
        )
        engine.start()

        assertEquals(AudioEngineStatus.Running(config), engine.status.value)
        assertEquals(-65f, engine.effectiveThresholdDb.value!!, 0.0001f)
        assertTrue(engine.gateOpen.value)
        val pitch = engine.pitch.value
        assertNotNull(pitch)
        assertFrequency(440.0, pitch!!.frequencyHz)
    }

    @Test
    fun autoGateReportsEffectiveThresholdFromTracker() {
        val config = AudioConfig(AudioSourceKind.MIC, 44100)
        val recorder = FakeRecorder(
            config = config,
            frames = listOf(pcmSine(440.0, 44100, amplitude = 0.002)),
        )
        val engine = AudioEngine(
            recorderOpener = PcmRecorderOpener { recorder },
            detectorFactory = { attempted ->
                PitchDetector(
                    sampleRate = attempted.sampleRate,
                    rmsThreshold = 0.0,
                )
            },
            dispatcher = Dispatchers.Unconfined,
        )

        engine.start()

        val thresholdDb = engine.effectiveThresholdDb.value
        assertNotNull(thresholdDb)
        assertTrue(thresholdDb!! in -49f..-47f)
        assertFalse(engine.gateOpen.value)
        assertNull(engine.pitch.value)
    }

    @Test
    fun gateConfigStateUpdatesEffectiveThresholdAndGateState() {
        val engine = AudioEngine(
            recorderOpener = PcmRecorderOpener { error("not started") },
            detectorFactory = { config ->
                PitchDetector(
                    sampleRate = config.sampleRate,
                    rmsThreshold = 0.0,
                )
            },
            dispatcher = Dispatchers.Unconfined,
        )

        engine.setNoiseGateConfig(NoiseGateConfig(enabled = false))
        assertNull(engine.effectiveThresholdDb.value)
        assertTrue(engine.gateOpen.value)

        engine.setNoiseGateConfig(
            NoiseGateConfig(
                mode = NoiseGateMode.MANUAL,
                manualThresholdDb = -55f,
            ),
        )
        assertEquals(-55f, engine.effectiveThresholdDb.value!!, 0.0001f)
        assertFalse(engine.gateOpen.value)

        engine.setNoiseGateConfig(NoiseGateConfig(mode = NoiseGateMode.AUTO))
        assertNotNull(engine.effectiveThresholdDb.value)
        assertFalse(engine.gateOpen.value)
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
        private val readFailure: Int? = null,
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
            if (frame == null) {
                readFailure?.let { return it }
                throw CancellationException("test input finished")
            }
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
