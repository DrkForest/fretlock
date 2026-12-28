package com.drkforest.fretlock.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PitchStabilizerTest {
    @Test
    fun holdsLastValidPitchDuringGraceMisses() {
        val stabilizer = PitchStabilizer(medianWindow = 3, graceMisses = 2)
        val first = stabilizer.onFrame(PitchResult(440.0, 0.9, 0.2))

        assertEquals(440.0, first!!.frequencyHz, 0.0001)

        val miss1 = stabilizer.onFrame(null)
        assertNotNull(miss1)
        assertEquals(440.0, miss1!!.frequencyHz, 0.0001)

        val miss2 = stabilizer.onFrame(null)
        assertNotNull(miss2)
        assertEquals(440.0, miss2!!.frequencyHz, 0.0001)

        assertNull(stabilizer.onFrame(null))
    }

    @Test
    fun acceptsNextValidFrameAfterGraceWindowClears() {
        val stabilizer = PitchStabilizer(medianWindow = 3, graceMisses = 2)
        stabilizer.onFrame(PitchResult(440.0, 0.9, 0.2))
        stabilizer.onFrame(null)
        stabilizer.onFrame(null)
        assertNull(stabilizer.onFrame(null))

        val next = stabilizer.onFrame(PitchResult(110.0, 0.9, 0.2))

        assertNotNull(next)
        assertEquals(110.0, next!!.frequencyHz, 0.0001)
    }

    @Test
    fun medianSmoothingRejectsSingleOctaveJump() {
        val stabilizer = PitchStabilizer(medianWindow = 3, graceMisses = 2)
        stabilizer.onFrame(PitchResult(440.0, 0.9, 0.2))
        stabilizer.onFrame(PitchResult(442.0, 0.9, 0.2))

        val outlier = stabilizer.onFrame(PitchResult(880.0, 0.9, 0.2))

        assertNotNull(outlier)
        assertEquals(442.0, outlier!!.frequencyHz, 0.0001)
    }

    @Test
    fun resetClearsHistoryAndGraceState() {
        val stabilizer = PitchStabilizer(medianWindow = 3, graceMisses = 2)
        stabilizer.onFrame(PitchResult(440.0, 0.9, 0.2))
        stabilizer.onFrame(null)
        stabilizer.reset()

        assertNull(stabilizer.onFrame(null))
        val next = stabilizer.onFrame(PitchResult(110.0, 0.9, 0.2))
        assertNotNull(next)
        assertEquals(110.0, next!!.frequencyHz, 0.0001)
    }
}
