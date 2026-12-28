package com.drkforest.fretlock.audio

import kotlin.math.log10
import kotlin.math.pow

enum class NoiseGateMode {
    AUTO,
    MANUAL,
}

data class NoiseGateConfig(
    val enabled: Boolean = true,
    val mode: NoiseGateMode = NoiseGateMode.AUTO,
    val manualThresholdDb: Float = DEFAULT_MANUAL_THRESHOLD_DB,
) {
    init {
        require(manualThresholdDb.isFinite()) { "Manual threshold must be finite" }
        require(manualThresholdDb in MIN_MANUAL_THRESHOLD_DB..MAX_MANUAL_THRESHOLD_DB) {
            "Manual threshold must be in $MIN_MANUAL_THRESHOLD_DB..$MAX_MANUAL_THRESHOLD_DB dBFS"
        }
    }

    companion object {
        const val DEFAULT_MANUAL_THRESHOLD_DB = -65f
        const val MIN_MANUAL_THRESHOLD_DB = -85f
        const val MAX_MANUAL_THRESHOLD_DB = -20f
    }
}

internal fun dbfsToRms(dbfs: Float): Float = 10.0.pow(dbfs / 20.0).toFloat()

internal fun rmsToDbfs(rms: Float): Float? {
    if (!rms.isFinite() || rms <= 0f) return null
    return 20f * log10(rms.coerceIn(1e-6f, 1f))
}

internal class ManualNoiseGate(
    hangTimeMs: Long = NoiseFloorTracker.DEFAULT_HANG_TIME_MS,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val hangDurationMs = hangTimeMs.coerceAtLeast(0L)
    private var holdUntilMs: Long? = null

    var gateOpen: Boolean = false
        private set

    fun update(rms: Float, thresholdDb: Float): Boolean {
        val safeRms = if (rms.isFinite()) rms.coerceAtLeast(0f) else 0f
        val openThreshold = dbfsToRms(thresholdDb)
        val holdThreshold = openThreshold * NoiseFloorTracker.HOLD_MULTIPLIER
        val nowMs = clockMs()

        gateOpen = if (gateOpen) {
            if (safeRms >= holdThreshold) {
                holdUntilMs = null
                true
            } else {
                val deadline = holdUntilMs ?: (nowMs + hangDurationMs).also {
                    holdUntilMs = it
                }
                if (nowMs < deadline) {
                    true
                } else {
                    holdUntilMs = null
                    false
                }
            }
        } else {
            holdUntilMs = null
            safeRms >= openThreshold
        }
        return gateOpen
    }

    fun reset() {
        gateOpen = false
        holdUntilMs = null
    }
}
