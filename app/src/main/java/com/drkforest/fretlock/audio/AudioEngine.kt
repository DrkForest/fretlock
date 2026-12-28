package com.drkforest.fretlock.audio

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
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
    private val detectorFactory: (Int) -> PitchDetector,
    dispatcher: CoroutineDispatcher,
) {
    constructor() : this(
        recorderOpener = AndroidPcmRecorderOpener,
        detectorFactory = { sampleRate -> PitchDetector(sampleRate = sampleRate) },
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
        _status.value = AudioEngineStatus.Idle
    }

    private suspend fun captureLoop() {
        when (val openResult = openRecorder()) {
            is OpenResult.Success -> capture(openResult.recorder)
            is OpenResult.PermissionDenied -> {
                if (currentCoroutineContext().isActive) {
                    _pitch.value = null
                    _status.value = AudioEngineStatus.PermissionDenied
                }
            }
            is OpenResult.Failed -> {
                if (currentCoroutineContext().isActive) {
                    _pitch.value = null
                    _status.value = AudioEngineStatus.Error(openResult.message)
                }
            }
        }
    }

    private suspend fun capture(recorder: PcmRecorder) {
        activeRecorder = recorder
        try {
            if (!currentCoroutineContext().isActive) return
            _status.value = AudioEngineStatus.Running(recorder.config)

            val detector = detectorFactory(recorder.config.sampleRate)
            val frame = ShortArray(PitchDetector.BUFFER_SIZE)
            var filled = 0

            while (currentCoroutineContext().isActive) {
                val count = recorder.read(frame, filled, frame.size - filled)
                if (count < 0) {
                    if (currentCoroutineContext().isActive) {
                        _pitch.value = null
                        _status.value = AudioEngineStatus.Error("AudioRecord read failed: $count")
                    }
                    break
                }
                if (count == 0) {
                    yield()
                    continue
                }

                filled += count
                if (filled == frame.size) {
                    _pitch.value = detector.detect(frame)
                    filled = 0
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            if (currentCoroutineContext().isActive) {
                _pitch.value = null
                _status.value = AudioEngineStatus.PermissionDenied
            }
        } catch (e: RuntimeException) {
            if (currentCoroutineContext().isActive) {
                _pitch.value = null
                _status.value = AudioEngineStatus.Error(e.message ?: "Audio capture failed")
            }
        } finally {
            if (activeRecorder === recorder) activeRecorder = null
            ignoreFailure { recorder.stop() }
            ignoreFailure { recorder.release() }
        }
    }

    private fun openRecorder(): OpenResult {
        var lastError: Throwable? = null

        for (config in audioConfigCandidates()) {
            var recorder: PcmRecorder? = null
            try {
                val opened = recorderOpener.open(config)
                recorder = opened
                opened.start()
                return OpenResult.Success(opened)
            } catch (e: SecurityException) {
                recorder?.let { failed ->
                    ignoreFailure { failed.stop() }
                    ignoreFailure { failed.release() }
                }
                return OpenResult.PermissionDenied
            } catch (e: RuntimeException) {
                recorder?.let { failed ->
                    ignoreFailure { failed.stop() }
                    ignoreFailure { failed.release() }
                }
                lastError = e
            }
        }

        return OpenResult.Failed(
            lastError?.message ?: "No supported audio configuration",
        )
    }

    private sealed interface OpenResult {
        data class Success(val recorder: PcmRecorder) : OpenResult
        data object PermissionDenied : OpenResult
        data class Failed(val message: String) : OpenResult
    }
}

private fun ignoreFailure(action: () -> Unit) {
    try {
        action()
    } catch (_: RuntimeException) {
    }
}
