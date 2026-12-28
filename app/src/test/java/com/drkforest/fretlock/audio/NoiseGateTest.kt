package com.drkforest.fretlock.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NoiseGateTest {
    @Test
    fun defaultConfigIsEnabledAutoAtDefaultManualThreshold() {
        val config = NoiseGateConfig()

        assertTrue(config.enabled)
        assertEquals(NoiseGateMode.AUTO, config.mode)
        assertEquals(-65f, config.manualThresholdDb, 0f)
    }

    @Test
    fun configRejectsManualThresholdOutsideAllowedRange() {
        assertThrows(IllegalArgumentException::class.java) {
            NoiseGateConfig(manualThresholdDb = -85.1f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            NoiseGateConfig(manualThresholdDb = -19.9f)
        }
    }

    @Test
    fun dbfsToRmsMatchesKnownLevels() {
        assertEquals(1f, dbfsToRms(0f), 0.0001f)
        assertEquals(0.1f, dbfsToRms(-20f), 0.0001f)
        assertEquals(0.0005623f, dbfsToRms(-65f), 0.000001f)
        assertEquals(0.0000562f, dbfsToRms(-85f), 0.0000002f)
    }

    @Test
    fun rmsToDbfsHandlesQuietAndInvalidLevels() {
        assertNull(rmsToDbfs(0f))
        assertNull(rmsToDbfs(-0.1f))
        assertEquals(-20f, rmsToDbfs(0.1f)!!, 0.001f)
    }

    @Test
    fun manualGateUsesHysteresisAndHangTime() {
        val clock = FakeClock()
        val gate = ManualNoiseGate(
            hangTimeMs = 400L,
            clockMs = { clock.nowMs },
        )
        val thresholdDb = -30f
        val openThreshold = dbfsToRms(thresholdDb)
        val holdThreshold = openThreshold * NoiseFloorTracker.HOLD_MULTIPLIER

        assertFalse(gate.update(holdThreshold * 1.2f, thresholdDb))
        assertTrue(gate.update(openThreshold * 1.1f, thresholdDb))
        assertTrue(gate.update(holdThreshold * 1.2f, thresholdDb))
        assertTrue(gate.update(holdThreshold * 0.5f, thresholdDb))

        clock.advance(399L)
        assertTrue(gate.update(holdThreshold * 0.5f, thresholdDb))

        clock.advance(2L)
        assertFalse(gate.update(holdThreshold * 0.5f, thresholdDb))

        assertTrue(gate.update(openThreshold * 1.1f, thresholdDb))
        gate.reset()
        assertFalse(gate.gateOpen)
    }

    private class FakeClock(
        var nowMs: Long = 0L,
    ) {
        fun advance(ms: Long) {
            nowMs += ms
        }
    }
}
