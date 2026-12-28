package com.drkforest.fretlock.audio

class NoiseFloorTracker(
    initialNoiseFloor: Float = INITIAL_NOISE_FLOOR,
    private val alphaDown: Float = ALPHA_DOWN,
    private val alphaUp: Float = ALPHA_UP,
) {
    var noiseFloor: Float = initialNoiseFloor.coerceAtLeast(MIN_RMS_FLOOR)
        private set

    var gateOpen: Boolean = false
        private set

    val openThreshold: Float
        get() = (noiseFloor * OPEN_MULTIPLIER).coerceIn(
            MIN_OPEN_THRESHOLD,
            MAX_OPEN_THRESHOLD,
        )

    val holdThreshold: Float
        get() = openThreshold * HOLD_MULTIPLIER

    fun update(rms: Float): Boolean {
        val safeRms = if (rms.isFinite()) rms.coerceAtLeast(0f) else 0f
        gateOpen = if (gateOpen) {
            safeRms >= holdThreshold
        } else {
            safeRms >= openThreshold
        }

        val alpha = if (safeRms < noiseFloor) alphaDown else alphaUp
        noiseFloor = (noiseFloor + alpha * (safeRms - noiseFloor))
            .coerceAtLeast(MIN_RMS_FLOOR)
        return gateOpen
    }

    companion object {
        const val INITIAL_NOISE_FLOOR = 0.001f
        const val MIN_RMS_FLOOR = 0.0005f
        const val ALPHA_DOWN = 0.2f
        const val ALPHA_UP = 0.005f
        const val OPEN_MULTIPLIER = 4f
        const val MIN_OPEN_THRESHOLD = 0.0008f
        const val MAX_OPEN_THRESHOLD = 0.02f
        const val HOLD_MULTIPLIER = 0.5f
    }
}
