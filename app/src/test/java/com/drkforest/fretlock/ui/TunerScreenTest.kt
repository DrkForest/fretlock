package com.drkforest.fretlock.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class TunerScreenTest {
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
