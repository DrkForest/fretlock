package com.drkforest.fretlock.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TunerScreenTest {
    @Test
    fun signalBarUsesLogScaleForQuietLevels() {
        assertEquals(0f, signalLevelFraction(0f), 0.0001f)
        assertTrue(signalLevelFraction(0.0001f) > 0.05f)
        assertTrue(signalLevelFraction(0.003f) > signalLevelFraction(0.0001f))
        assertTrue(signalLevelFraction(0.003f) < 1f)
        assertEquals(1f, signalLevelFraction(1f), 0.0001f)
    }

    @Test
    fun dbfsReflectsQuietRmsLevels() {
        assertNull(signalDbfs(0f))
        assertEquals(-80f, signalDbfs(0.0001f)!!, 0.1f)
        assertEquals(-50.46f, signalDbfs(0.003f)!!, 0.1f)
    }

    @Test
    fun thresholdMarkerMapsDbfsRangeToBarFraction() {
        assertNull(signalThresholdFraction(null))
        assertEquals(0f, signalThresholdFraction(-90f)!!, 0.0001f)
        assertEquals(25f / 90f, signalThresholdFraction(-65f)!!, 0.0001f)
        assertEquals(1f, signalThresholdFraction(0f)!!, 0.0001f)
        assertEquals(0f, signalThresholdFraction(-120f)!!, 0.0001f)
        assertEquals(1f, signalThresholdFraction(10f)!!, 0.0001f)
    }

    @Test
    fun inTuneZoneCoversPlusMinusThreeCents() {
        assertEquals(TuningAccuracy.IN_TUNE, classifyTuning(0.0))
        assertEquals(TuningAccuracy.IN_TUNE, classifyTuning(3.0))
        assertEquals(TuningAccuracy.IN_TUNE, classifyTuning(-3.0))
    }

    @Test
    fun closeZoneCoversBeyondThreeUpToFifteenCents() {
        assertEquals(TuningAccuracy.CLOSE, classifyTuning(3.01))
        assertEquals(TuningAccuracy.CLOSE, classifyTuning(-3.01))
        assertEquals(TuningAccuracy.CLOSE, classifyTuning(15.0))
        assertEquals(TuningAccuracy.CLOSE, classifyTuning(-15.0))
    }

    @Test
    fun farZoneCoversBeyondFifteenCents() {
        assertEquals(TuningAccuracy.FAR, classifyTuning(15.01))
        assertEquals(TuningAccuracy.FAR, classifyTuning(-15.01))
        assertEquals(TuningAccuracy.FAR, classifyTuning(50.0))
        assertEquals(TuningAccuracy.FAR, classifyTuning(-50.0))
    }
}
