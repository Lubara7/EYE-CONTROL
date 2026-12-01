package com.eyecontrol.gaze

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DoubleBlinkTest {
    @Test
    fun clicksOnlyAfterTheSecondBilateralBlinkReopens() {
        val detector = DoubleBlink()
        assertFalse(detector.open(0))
        assertFalse(detector.blink(60))
        assertTrue(detector.closed)
        assertFalse(detector.open(145))
        assertTrue(detector.pending)
        assertFalse(detector.blink(240))
        assertTrue(detector.open(320))
        assertFalse(detector.pending)
        assertFalse(detector.open(380))
    }

    @Test
    fun separatedNaturalBlinksNeverFormAPair() {
        val detector = DoubleBlink()
        detector.open(0)
        detector.blink(100)
        detector.open(180)
        for (at in 260L..820L step 80) assertFalse(detector.open(at))
        detector.blink(900)
        assertFalse(detector.open(980))
    }

    @Test
    fun rejectsWinksAndShortSpikes() {
        val detector = DoubleBlink()
        detector.open(0)
        assertFalse(detector.update(EyeOpenness(.07f, .24f, 50)))
        assertFalse(detector.open(100))
        assertFalse(detector.blink(145))
        assertFalse(detector.open(170))
        assertFalse(detector.pending)
    }

    @Test
    fun longerClosureAndTrackingLossCancelTheFirstBlink() {
        val detector = DoubleBlink()
        detector.open(0)
        detector.blink(80)
        detector.open(160)
        for (at in 240L..600L step 60) assertFalse(detector.blink(at))
        assertFalse(detector.open(680))
        detector.blink(760)
        assertFalse(detector.open(840))
        detector.interrupt()
        assertFalse(detector.blink(920))
        assertFalse(detector.open(1000))
    }

    @Test
    fun supportsTwentyFpsAndSmallOpenEyes() {
        val detector = DoubleBlink()
        fun read(value: Float, at: Long) = detector.update(EyeOpenness(value, value, at))
        for (at in 0L..400L step 50) assertFalse(read(.146f, at))
        assertFalse(read(.05f, 450))
        assertFalse(read(.146f, 500))
        assertFalse(read(.05f, 550))
        assertTrue(read(.146f, 600))
    }

    @Test
    fun aBriefBlinkCapturedOnAThirtyThreeMillisecondFrameCanConfirmSelection() {
        val detector = DoubleBlink()
        detector.open(0)
        assertFalse(detector.blink(33))
        assertFalse(detector.open(66))
        assertFalse(detector.blink(165))
        assertTrue(detector.open(198))
    }

    private fun DoubleBlink.open(at: Long) = update(EyeOpenness(.24f, .25f, at))
    private fun DoubleBlink.blink(at: Long) = update(EyeOpenness(.070f, .065f, at))
}
