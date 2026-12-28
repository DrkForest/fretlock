package com.drkforest.fretlock.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class NoiseGateConfigStoreTest {
    @Test
    fun persistedConfigRoundTripsThroughParser() {
        val config = NoiseGateConfig(
            enabled = false,
            mode = NoiseGateMode.MANUAL,
            manualThresholdDb = -42f,
        )

        val restored = parseNoiseGateConfig(
            enabled = config.enabled,
            modeName = config.mode.name,
            manualThresholdDb = config.manualThresholdDb,
        )

        assertEquals(config, restored)
    }

    @Test
    fun missingOrInvalidPersistedValuesFallBackToDefaults() {
        val defaults = NoiseGateConfig()

        assertEquals(
            defaults,
            parseNoiseGateConfig(
                enabled = null,
                modeName = null,
                manualThresholdDb = null,
            ),
        )
        assertEquals(
            defaults,
            parseNoiseGateConfig(
                enabled = true,
                modeName = "INVALID",
                manualThresholdDb = Float.NaN,
            ),
        )
    }

    @Test
    fun persistedManualThresholdIsClampedToAllowedRange() {
        assertEquals(
            NoiseGateConfig.MIN_MANUAL_THRESHOLD_DB,
            parseNoiseGateConfig(
                enabled = true,
                modeName = NoiseGateMode.MANUAL.name,
                manualThresholdDb = -120f,
            ).manualThresholdDb,
            0f,
        )
        assertEquals(
            NoiseGateConfig.MAX_MANUAL_THRESHOLD_DB,
            parseNoiseGateConfig(
                enabled = true,
                modeName = NoiseGateMode.MANUAL.name,
                manualThresholdDb = 5f,
            ).manualThresholdDb,
            0f,
        )
    }
}
