package com.drkforest.fretlock.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoiseFloorTrackerTest {
    @Test
    fun startsAtInitialFloorWithExpectedThresholds() {
        val tracker = NoiseFloorTracker()

        assertEquals(0.001f, tracker.noiseFloor, 0.000001f)
        assertEquals(0.004f, tracker.openThreshold, 0.000001f)
        assertEquals(0.002f, tracker.holdThreshold, 0.000001f)
        assertFalse(tracker.gateOpen)
    }

    @Test
    fun quietFramesLowerNoiseFloorQuickly() {
        val tracker = NoiseFloorTracker(initialNoiseFloor = 0.01f)

        tracker.update(0.005f)

        assertEquals(0.009f, tracker.noiseFloor, 0.000001f)
    }

    @Test
    fun loudFramesRaiseNoiseFloorSlowly() {
        val tracker = NoiseFloorTracker(initialNoiseFloor = 0.01f)

        tracker.update(0.02f)

        assertEquals(0.01005f, tracker.noiseFloor, 0.000001f)
    }

    @Test
    fun noiseFloorNeverDropsBelowMinimum() {
        val tracker = NoiseFloorTracker()
        repeat(50) { tracker.update(0f) }

        assertEquals(NoiseFloorTracker.MIN_RMS_FLOOR, tracker.noiseFloor, 0f)

        val lowInitial = NoiseFloorTracker(initialNoiseFloor = 0.0001f)
        assertEquals(NoiseFloorTracker.MIN_RMS_FLOOR, lowInitial.noiseFloor, 0f)
    }

    @Test
    fun thresholdsStayWithinConfiguredBounds() {
        val loudAmbient = NoiseFloorTracker(initialNoiseFloor = 0.01f)

        assertEquals(0.02f, loudAmbient.openThreshold, 0.000001f)
        assertEquals(0.01f, loudAmbient.holdThreshold, 0.000001f)

        repeat(50) { loudAmbient.update(0f) }

        assertEquals(0.002f, loudAmbient.openThreshold, 0.000001f)
        assertEquals(0.001f, loudAmbient.holdThreshold, 0.000001f)
    }

    @Test
    fun gateUsesHysteresisToOpenAndHold() {
        val tracker = NoiseFloorTracker()

        assertFalse(tracker.update(0.003f))
        assertFalse(tracker.gateOpen)

        assertTrue(tracker.update(tracker.openThreshold))
        assertTrue(tracker.gateOpen)

        val betweenThresholds = (tracker.holdThreshold + tracker.openThreshold) / 2f
        assertTrue(tracker.update(betweenThresholds))
        assertTrue(tracker.gateOpen)

        val belowHold = tracker.holdThreshold * 0.9f
        assertFalse(tracker.update(belowHold))
        assertFalse(tracker.gateOpen)
    }
}
