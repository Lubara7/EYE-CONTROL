package com.eyecontrol.gaze

import org.junit.Assert.*
import org.junit.Test

class FeedGazeTest {
    private val center = Point(.50f, .50f)
    private val bottom = Point(.52f, .82f)
    private val top = Point(.48f, .17f)
    private val gate = FeedGaze()
    private fun read(point: Point, at: Long) = gate.update(point, at, 600)

    @Test fun lookingAtAnEdgeOnEntryDoesNotScroll() {
        for (t in 0L..1400 step 100) {
            val hold = read(bottom, t)!!
            assertFalse(hold.fire)
            assertEquals(0f, hold.progress, 0f)
        }
    }

    @Test fun dwellSwitchesOnceAndBothDirectionsRequireReturningToWatch() {
        for (t in 0L..200 step 100) assertNull(read(center, t))
        for (t in 300L..800 step 100) assertFalse(read(bottom, t)!!.fire)
        val next = read(bottom, 900)!!
        assertTrue(next.fire)
        assertEquals(FeedGaze.Action.NEXT, next.action)
        for (t in 1000L..1900 step 100) assertFalse(read(top, t)!!.fire)
        for (t in 2000L..2200 step 100) assertNull(read(center, t))
        for (t in 2300L..2800 step 100) assertFalse(read(top, t)!!.fire)
        val previous = read(top, 2900)!!
        assertTrue(previous.fire)
        assertEquals(FeedGaze.Action.PREVIOUS, previous.action)
    }

    @Test fun sideControlsAndReadingInTheMiddleDoNotScroll() {
        for (t in 0L..600 step 100) assertNull(read(center, t))
        for (t in 700L..1700 step 100) assertNull(read(Point(.90f, .85f), t))
        for (t in 1800L..2500 step 100) assertNull(read(Point(.2f, .12f), t))
    }

    @Test fun smallJitterKeepsTheHoldButLeavingTheZoneCancelsIt() {
        for (t in 0L..200 step 100) read(center, t)
        read(bottom, 300)
        assertTrue(read(Point(.49f, .74f), 400)!!.progress > 0f)
        assertNull(read(Point(.5f, .66f), 500))
        assertEquals(0f, read(bottom, 600)!!.progress, 0f)
    }

    @Test fun aCameraGapOrWindowChangeDiscardsTheHold() {
        for (t in 0L..200 step 100) read(center, t)
        for (t in 300L..600 step 100) read(bottom, t)
        for (t in 1000L..1800 step 100) assertFalse(read(bottom, t)!!.fire)
        for (t in 1900L..2100 step 100) read(center, t)
        read(bottom, 2200)
        gate.reset()
        for (t in 2300L..3200 step 100) assertFalse(read(bottom, t)!!.fire)
    }
}
