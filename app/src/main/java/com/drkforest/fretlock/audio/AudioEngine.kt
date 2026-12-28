package com.drkforest.fretlock.audio

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

private const val LOG_TAG = "FretLockAudio"
private const val LOG_EVERY_ITERATIONS = 30
internal const val UNPROCESSED_RMS_THRESHOLD = 0.003
internal const val UNPROCESSED_PROBE_FRAMES = 8
internal const val PITCH_GRACE_MISSES = 2
internal const val PITCH_MEDIAN_WINDOW = 3

enum class AudioSourceKind {
    UNPROCESSED,
    MIC,
}

data class AudioConfig(
    val source: AudioSourceKind,
    val sampleRate: Int,
)

sealed interface AudioEngineStatus {
    data object Idle : AudioEngineStatus
    data object Starting : AudioEngineStatus
    data class Running(val config: AudioConfig) : AudioEngineStatus
    data object PermissionDenied : AudioEngineStatus
    data class Error(val message: String) : AudioEngineStatus
}

internal fun audioConfigCandidates(): List<AudioConfig> = listOf(
    AudioConfig(AudioSourceKind.UNPROCESSED, PitchDetector.DEFAULT_SAMPLE_RATE),
    AudioConfig(AudioSourceKind.MIC, PitchDetector.DEFAULT_SAMPLE_RATE),
    AudioConfig(AudioSourceKind.UNPROCESSED, PitchDetector.FALLBACK_SAMPLE_RATE),
    AudioConfig(AudioSourceKind.MIC, PitchDetector.FALLBACK_SAMPLE_RATE),
)

internal interface PcmRecorder {
    val config: AudioConfig
    fun start()
    fun read(buffer: ShortArray, offset: Int, size: Int): Int
    fun stop()
    fun release()
}

internal fun interface PcmRecorderOpener {
    fun open(config: AudioConfig): PcmRecorder
}

internal class PitchStabilizer(
    private val medianWindow: Int = PITCH_MEDIAN_WINDOW,
    private val graceMisses: Int = PITCH_GRACE_MISSES,
) {
    private val recentFrequencies = ArrayDeque<Double>()
    private var lastPitch: PitchResult? = null
    private var consecutiveMisses = 0

    init {
        require(medianWindow > 0) { "Median window must be positive" }
        require(graceMisses >= 0) { "Grace misses must be non-negative" }
    }

    fun onFrame(raw: PitchResult?): PitchResult? {
        if (raw == null) {
            val held = lastPitch
            if (held != null && consecutiveMisses < graceMisses) {
                consecutiveMisses++
                return held
            }
            reset()
            return null
        }

        consecutiveMisses = 0
        recentFrequencies.addLast(raw.frequencyHz)
        while (recentFrequencies.size > medianWindow) {
            recentFrequencies.removeFirst()
        }

        val sorted = recentFrequencies.sorted()
        val middle = sorted.size / 2
        val medianFrequency = if (sorted.size % 2 == 1) {
            sorted[middle]
        } else {
            (sorted[middle - 1] + sorted[middle]) / 2.0
        }
        val stabilized = raw.copy(frequencyHz = medianFrequency)
        lastPitch = stabilized
        return stabilized
    }

    fun reset() {
        recentFrequencies.clear()
        lastPitch = null
        consecutiveMisses = 0
    }
}

private class AndroidPcmRecorder(
    private val record: AudioRecord,
    override val config: AudioConfig,
) : PcmRecorder {
    override fun start() {
        record.startRecording()
        check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
            "AudioRecord failed to start recording"
        }
    }

    override fun read(buffer: ShortArray, offset: Int, size: Int): Int {
        return record.read(buffer, offset, size, AudioRecord.READ_BLOCKING)
    }

    override fun stop() {
        record.stop()
    }

    override fun release() {
        record.release()
    }
}

private object AndroidPcmRecorderOpener : PcmRecorderOpener {
    override fun open(config: AudioConfig): PcmRecorder {
        val source = when (config.source) {
            AudioSourceKind.UNPROCESSED -> MediaRecorder.AudioSource.UNPROCESSED
            AudioSourceKind.MIC -> MediaRecorder.AudioSource.MIC
        }
        val minBufferSize = AudioRecord.getMinBufferSize(
            config.sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        check(minBufferSize > 0) {
            "Unsupported audio configuration: ${config.source} @ ${config.sampleRate} Hz"
        }

        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(config.sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()
        val bufferSizeBytes = maxOf(
            minBufferSize,
            PitchDetector.BUFFER_SIZE * Short.SIZE_BYTES * 2,
        )
        val record = AudioRecord.Builder()
            .setAudioSource(source)
            .setAudioFormat(format)
            .setBufferSizeInBytes(bufferSizeBytes)
            .build()
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            error("AudioRecord was not initialized for ${config.source} @ ${config.sampleRate} Hz")
        }
        return AndroidPcmRecorder(record, config)
    }
}

class AudioEngine internal constructor(
    private val recorderOpener: PcmRecorderOpener,
    private val detectorFactory: (AudioConfig) -> PitchDetector,
    dispatcher: CoroutineDispatcher,
) {
    constructor() : this(
        recorderOpener = AndroidPcmRecorderOpener,
        detectorFactory = { config ->
            PitchDetector(
                sampleRate = config.sampleRate,
                rmsThreshold = 0.0,
            )
        },
        dispatcher = Dispatchers.IO,
    )

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val lock = Any()
    private var captureJob: Job? = null
    @Volatile
    private var activeRecorder: PcmRecorder? = null

    private val _pitch = MutableStateFlow<PitchResult?>(null)
    val pitch: StateFlow<PitchResult?> = _pitch.asStateFlow()

    private val _status = MutableStateFlow<AudioEngineStatus>(AudioEngineStatus.Idle)
    val status: StateFlow<AudioEngineStatus> = _status.asStateFlow()

    private val _signalLevel = MutableStateFlow(0f)
    val signalLevel: StateFlow<Float> = _signalLevel.asStateFlow()

    private val initialAutoThresholdDb: Float =
        requireNotNull(rmsToDbfs(NoiseFloorTracker().openThreshold))
    @Volatile
    private var lastAutoThresholdDb: Float = initialAutoThresholdDb

    private val _noiseGateConfig = MutableStateFlow(NoiseGateConfig())
    val noiseGateConfig: StateFlow<NoiseGateConfig> = _noiseGateConfig.asStateFlow()

    private val _effectiveThresholdDb = MutableStateFlow<Float?>(initialAutoThresholdDb)
    val effectiveThresholdDb: StateFlow<Float?> = _effectiveThresholdDb.asStateFlow()

    private val _gateOpen = MutableStateFlow(false)
    val gateOpen: StateFlow<Boolean> = _gateOpen.asStateFlow()

    fun setNoiseGateConfig(config: NoiseGateConfig) {
        val previous = _noiseGateConfig.value
        _noiseGateConfig.value = config
        if (!config.enabled) {
            _effectiveThresholdDb.value = null
            _gateOpen.value = true
            return
        }
        _effectiveThresholdDb.value = when (config.mode) {
            NoiseGateMode.AUTO -> lastAutoThresholdDb
            NoiseGateMode.MANUAL -> config.manualThresholdDb
        }
        if (!previous.enabled || previous.mode != config.mode) {
            _gateOpen.value = false
        }
    }

    fun start() {
        synchronized(lock) {
            if (captureJob?.isActive == true) return
            _status.value = AudioEngineStatus.Starting
            captureJob = scope.launch { captureLoop() }
        }
    }

    fun stop() {
        val jobToCancel: Job?
        synchronized(lock) {
            jobToCancel = captureJob
            captureJob = null
        }
        activeRecorder?.let { recorder ->
            ignoreFailure { recorder.stop() }
        }
        jobToCancel?.cancel()
        _pitch.value = null
        _signalLevel.value = 0f
        _gateOpen.value = !_noiseGateConfig.value.enabled
        _status.value = AudioEngineStatus.Idle
    }

    private suspend fun captureLoop() {
        val configs = audioConfigCandidates()
        var index = 0
        var lastError: String? = null

        while (index < configs.size && currentCoroutineContext().isActive) {
            val config = configs[index]
            when (val openResult = openRecorder(config)) {
                is OpenResult.Success -> {
                    when (val outcome = capture(openResult.recorder)) {
                        CaptureOutcome.Terminated -> return
                        is CaptureOutcome.SilentSource -> {
                            index = fallbackIndexAfterSilentSource(configs, index, config)
                            lastError = null
                            if (currentCoroutineContext().isActive) {
                                _status.value = AudioEngineStatus.Starting
                            }
                        }
                    }
                }
                is OpenResult.PermissionDenied -> {
                    if (currentCoroutineContext().isActive) {
                        _pitch.value = null
                        _signalLevel.value = 0f
                        _gateOpen.value = !_noiseGateConfig.value.enabled
                        _status.value = AudioEngineStatus.PermissionDenied
                    }
                    return
                }
                is OpenResult.Failed -> {
                    lastError = openResult.message
                    index++
                }
            }
        }

        if (currentCoroutineContext().isActive) {
            _pitch.value = null
            _signalLevel.value = 0f
            _gateOpen.value = !_noiseGateConfig.value.enabled
            _status.value = AudioEngineStatus.Error(
                lastError ?: "No supported audio configuration",
            )
        }
    }

    private suspend fun capture(recorder: PcmRecorder): CaptureOutcome {
        activeRecorder = recorder
        try {
            if (!currentCoroutineContext().isActive) return CaptureOutcome.Terminated
            _signalLevel.value = 0f
            _status.value = AudioEngineStatus.Running(recorder.config)
            val detector = detectorFactory(recorder.config)
            val noiseFloorTracker = NoiseFloorTracker()
            val manualGate = ManualNoiseGate()
            val pitchStabilizer = PitchStabilizer()
            val initialGateConfig = _noiseGateConfig.value
            _gateOpen.value = !initialGateConfig.enabled
            if (!initialGateConfig.enabled) {
                _effectiveThresholdDb.value = null
            } else if (initialGateConfig.mode == NoiseGateMode.MANUAL) {
                _effectiveThresholdDb.value = initialGateConfig.manualThresholdDb
            } else {
                val thresholdDb = rmsToDbfs(noiseFloorTracker.openThreshold)
                _effectiveThresholdDb.value = thresholdDb
                if (thresholdDb != null) lastAutoThresholdDb = thresholdDb
            }
            var lastGateEnabled = initialGateConfig.enabled
            var lastGateMode = initialGateConfig.mode
            logAudio(
                "capture start config=${recorder.config} " +
                    "noiseFloor=${noiseFloorTracker.noiseFloor} " +
                    "openThreshold=${noiseFloorTracker.openThreshold} " +
                    "gateConfig=$initialGateConfig",
            )

            val frame = ShortArray(PitchDetector.BUFFER_SIZE)
            var filled = 0
            var iteration = 0
            var lastReadResult = 0
            var lastReadMs = 0L
            var lastRms = 0.0
            var lastPitch: PitchResult? = null
            var probeFrames = 0
            var probePeakRms = 0.0
            var probeSumRms = 0.0
            var unprocessedProbeDone =
                recorder.config.source != AudioSourceKind.UNPROCESSED

            fun logSnapshot() {
                val gateConfig = _noiseGateConfig.value
                val openThreshold = when {
                    !gateConfig.enabled -> null
                    gateConfig.mode == NoiseGateMode.AUTO -> noiseFloorTracker.openThreshold
                    else -> dbfsToRms(gateConfig.manualThresholdDb)
                }
                val holdThreshold = when {
                    !gateConfig.enabled -> null
                    gateConfig.mode == NoiseGateMode.AUTO -> noiseFloorTracker.holdThreshold
                    else -> dbfsToRms(gateConfig.manualThresholdDb) *
                        NoiseFloorTracker.HOLD_MULTIPLIER
                }
                logAudio(
                    "iter=$iteration readResult=$lastReadResult readMs=$lastReadMs " +
                        "rms=$lastRms pitch=${lastPitch?.frequencyHz ?: "null"} " +
                        "pitchFlow=${_pitch.value?.frequencyHz ?: "null"} " +
                        "statusFlow=${_status.value} signalFlow=${_signalLevel.value} " +
                        "noiseFloor=${noiseFloorTracker.noiseFloor} " +
                        "openThreshold=${openThreshold ?: "off"} " +
                        "holdThreshold=${holdThreshold ?: "off"} " +
                        "gateEnabled=${gateConfig.enabled} gateMode=${gateConfig.mode} " +
                        "effectiveThresholdDb=${_effectiveThresholdDb.value ?: "off"} " +
                        "gateOpen=${_gateOpen.value}",
                )
            }

            while (currentCoroutineContext().isActive) {
                val readStartedNs = System.nanoTime()
                val count = recorder.read(frame, filled, frame.size - filled)
                lastReadMs = (System.nanoTime() - readStartedNs) / 1_000_000
                iteration++
                lastReadResult = count

                if (count < 0) {
                    logSnapshot()
                    _pitch.value = null
                    _signalLevel.value = 0f
                    _gateOpen.value = !_noiseGateConfig.value.enabled
                    if (currentCoroutineContext().isActive) {
                        _status.value = AudioEngineStatus.Error("AudioRecord read failed: $count")
                    }
                    return CaptureOutcome.Terminated
                }
                if (count == 0) {
                    if (iteration % LOG_EVERY_ITERATIONS == 0) logSnapshot()
                    yield()
                    continue
                }

                filled += count
                if (filled == frame.size) {
                    val rms = calculateSignalRms(frame)
                    _signalLevel.value = rms.toFloat()
                    lastRms = rms
                    val gateConfig = _noiseGateConfig.value
                    if (gateConfig.enabled != lastGateEnabled || gateConfig.mode != lastGateMode) {
                        noiseFloorTracker.resetGate()
                        manualGate.reset()
                        lastGateEnabled = gateConfig.enabled
                        lastGateMode = gateConfig.mode
                    }
                    val gateOpen = when {
                        !gateConfig.enabled -> {
                            _effectiveThresholdDb.value = null
                            true
                        }
                        gateConfig.mode == NoiseGateMode.AUTO -> {
                            val open = noiseFloorTracker.update(rms.toFloat())
                            val thresholdDb = rmsToDbfs(noiseFloorTracker.openThreshold)
                            _effectiveThresholdDb.value = thresholdDb
                            if (thresholdDb != null) lastAutoThresholdDb = thresholdDb
                            open
                        }
                        else -> {
                            val open = manualGate.update(rms.toFloat(), gateConfig.manualThresholdDb)
                            _effectiveThresholdDb.value = gateConfig.manualThresholdDb
                            open
                        }
                    }
                    _gateOpen.value = gateOpen

                    if (!unprocessedProbeDone) {
                        probeFrames++
                        probePeakRms = maxOf(probePeakRms, rms)
                        probeSumRms += rms
                        if (probeFrames >= UNPROCESSED_PROBE_FRAMES) {
                            unprocessedProbeDone = true
                            if (probePeakRms < UNPROCESSED_RMS_THRESHOLD) {
                                val averageRms = probeSumRms / probeFrames
                                logAudio(
                                    "source silent config=${recorder.config} " +
                                        "frames=$probeFrames peakRms=$probePeakRms " +
                                        "avgRms=$averageRms " +
                                        "expectedRms=$UNPROCESSED_RMS_THRESHOLD " +
                                        "noiseFloor=${noiseFloorTracker.noiseFloor} " +
                                        "openThreshold=${noiseFloorTracker.openThreshold} " +
                                        "gateEnabled=${_noiseGateConfig.value.enabled} " +
                                        "gateMode=${_noiseGateConfig.value.mode} " +
                                        "gateOpen=${_gateOpen.value} " +
                                        "fallbackTo=MIC",
                                )
                                _pitch.value = null
                                lastPitch = null
                                pitchStabilizer.reset()
                                return CaptureOutcome.SilentSource(
                                    peakRms = probePeakRms,
                                    averageRms = averageRms,
                                )
                            }
                        }
                    }

                    val pitch = if (gateOpen) {
                        pitchStabilizer.onFrame(detector.detect(frame))
                    } else {
                        detector.reset()
                        pitchStabilizer.reset()
                        null
                    }
                    lastPitch = pitch
                    _pitch.value = pitch
                    filled = 0
                }

                if (iteration % LOG_EVERY_ITERATIONS == 0) logSnapshot()
            }
            return CaptureOutcome.Terminated
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            if (currentCoroutineContext().isActive) {
                _pitch.value = null
                _signalLevel.value = 0f
                _gateOpen.value = !_noiseGateConfig.value.enabled
                _status.value = AudioEngineStatus.PermissionDenied
            }
            return CaptureOutcome.Terminated
        } catch (e: RuntimeException) {
            if (currentCoroutineContext().isActive) {
                _pitch.value = null
                _signalLevel.value = 0f
                _gateOpen.value = !_noiseGateConfig.value.enabled
                _status.value = AudioEngineStatus.Error(e.message ?: "Audio capture failed")
            }
            return CaptureOutcome.Terminated
        } finally {
            if (activeRecorder === recorder) {
                activeRecorder = null
                _signalLevel.value = 0f
            }
            ignoreFailure { recorder.stop() }
            ignoreFailure { recorder.release() }
        }
    }

    private fun fallbackIndexAfterSilentSource(
        configs: List<AudioConfig>,
        currentIndex: Int,
        config: AudioConfig,
    ): Int {
        val micIndex = configs.indexOfFirst { candidate ->
            candidate.source == AudioSourceKind.MIC &&
                candidate.sampleRate == config.sampleRate
        }
        return if (micIndex > currentIndex) micIndex else currentIndex + 1
    }

    private fun openRecorder(config: AudioConfig): OpenResult {
        var recorder: PcmRecorder? = null
        return try {
            val opened = recorderOpener.open(config)
            recorder = opened
            opened.start()
            OpenResult.Success(opened)
        } catch (e: SecurityException) {
            releaseRecorder(recorder)
            OpenResult.PermissionDenied
        } catch (e: RuntimeException) {
            releaseRecorder(recorder)
            OpenResult.Failed(e.message)
        }
    }

    private fun releaseRecorder(recorder: PcmRecorder?) {
        recorder?.let { failed ->
            ignoreFailure { failed.stop() }
            ignoreFailure { failed.release() }
        }
    }

    private sealed interface OpenResult {
        data class Success(val recorder: PcmRecorder) : OpenResult
        data object PermissionDenied : OpenResult
        data class Failed(val message: String?) : OpenResult
    }

    private sealed interface CaptureOutcome {
        data object Terminated : CaptureOutcome
        data class SilentSource(
            val peakRms: Double,
            val averageRms: Double,
        ) : CaptureOutcome
    }
}

private fun ignoreFailure(action: () -> Unit) {
    try {
        action()
    } catch (_: RuntimeException) {
    }
}

private fun calculateSignalRms(samples: ShortArray): Double {
    var sum = 0.0
    for (sample in samples) {
        sum += sample / 32768.0
    }
    val mean = sum / samples.size

    var sumSquares = 0.0
    for (sample in samples) {
        val value = sample / 32768.0 - mean
        sumSquares += value * value
    }
    return sqrt(sumSquares / samples.size)
}

private fun logAudio(message: String) {
    try {
        Log.d(LOG_TAG, message)
    } catch (_: RuntimeException) {
    }
}
