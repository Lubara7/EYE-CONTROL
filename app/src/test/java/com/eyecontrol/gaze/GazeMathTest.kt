package com.eyecontrol.gaze

import com.eyecontrol.EyeSettings
import com.eyecontrol.TikTokControls
import com.eyecontrol.ui.Command
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class GazeMathTest {
    private fun sample(point: Point, at: Long = 1_000L, shift: Float = 0f) = GazeSample(
        eyeX = (point.x - .5f) * .27f + shift * .06f,
        eyeY = (point.y - .5f) * .18f - shift * .04f,
        headX = shift,
        headY = 0f,
        yaw = shift * .3f,
        pitch = .29f,
        distance = .29f,
        at = at,
    )

    @Test
    fun mapsBothAxesAndAccountsForPose() {
        val targets = Calibration(0).points
        val groups = targets.map { point ->
            point to List(12) { sample(point, shift = (it - 6) * .021f) }
        }
        val model = GazeProfile.train(groups)
        assertNotNull(model)
        val target = Point(.71f, .29f)
        assertTrue(model!!.locate(sample(target, shift = .09f)).distance(target) < .055f)
        assertFalse(model.moved(sample(target, shift = .10f)))
        assertTrue(model.moved(sample(target, shift = .55f)))
    }

    @Test
    fun rejectsCalibrationWithoutIrisMovement() {
        val center = Point(.5f, .5f)
        assertNull(GazeProfile.train(Calibration(0).points.map { it to listOf(sample(center)) }))
    }

    @Test
    fun calibrationRequiresSettledConsecutiveReadings() {
        val calibration = Calibration(0)
        val center = calibration.points.first()
        for (t in 0L..1_350L step 50L) {
            if (t !in 750L..1_050L) calibration.sample(sample(center, t))
        }
        assertEquals(0, calibration.index)
        for (t in 1_400L..1_850L step 50L) calibration.sample(sample(center, t))
        assertEquals(1, calibration.index)
        assertEquals(0f, calibration.progress, 0f)
        assertTrue(calibration.expired(95_001))
    }

    @Test
    fun dampensJitterButRespondsToLookAway() {
        val filter = GazeFilter()
        val center = Point(.5f, .5f)
        assertEquals(center, filter.update(center, 1_000, .65f))
        assertEquals(center, filter.update(Point(.506f, .505f), 1_040, .65f))
        assertTrue(filter.update(Point(.87f, .51f), 1_080, .65f).x > .77f)
        filter.reset()
        assertEquals(center, filter.update(center, 1_120, .65f))
    }

    @Test
    fun dwellFiresOnceBeforeMovingAway() {
        val gate = DwellGate()
        val point = Point(.30f, .4f)
        for (t in 0L..750L step 150L) assertFalse(gate.update("a", point, t, 900, .04f).fire)
        assertTrue(gate.update("a", point, 900, 900, .04f).fire)
        gate.interrupt()
        assertFalse(gate.update("a", point, 1_700, 900, .04f).fire)
        val moved = Point(.54f, .4f)
        for (t in 1_850L..2_600L step 150L) assertFalse(gate.update("a", moved, t, 900, .04f).fire)
        assertTrue(gate.update("a", moved, 2_750, 900, .04f).fire)
    }

    @Test
    fun invalidReadingInterruptsDwell() {
        val gate = DwellGate()
        val point = Point(.5f, .5f)
        gate.update("a", point, 0, 500, .04f)
        gate.update("a", point, 250, 500, .04f)
        gate.interrupt()
        assertEquals(0f, gate.update("a", point, 500, 500, .04f).progress, 0f)
    }

    @Test
    fun tiktokRequiresCenterAndCooldownBeforeNextSwipe() {
        val zone = TikTokControls()
        val settings = EyeSettings()
        val upper = Point(.5f, .08f)
        val lower = Point(.5f, .93f)
        val center = Point(.5f, .50f)
        assertNull(zone.zone(upper, settings, 0))
        assertNull(zone.zone(center, settings, 50))
        assertEquals(Command.NEWS_PREVIOUS, zone.zone(upper, settings, 100))
        zone.consume(100)
        assertNull(zone.zone(lower, settings, 1_650))
        assertNull(zone.zone(center, settings, 1_700))
        assertEquals(Command.NEWS_NEXT, zone.zone(lower, settings, 1_750))
        zone.consume(1_750)
        assertNull(zone.zone(center, settings, 1_800))
        assertNull(zone.zone(upper, settings, 2_900))
        assertFalse(zone.inZone(Point(.95f, .95f), settings))
    }

    @Test
    fun compensatesImageRollAndUsesIrisMovement() {
        fun face(irisShift: Float, roll: Float = 0f, blink: Boolean = false): List<Landmark> {
            val result = MutableList(478) { Landmark(.5f, .5f, 0f) }
            fun write(i: Int, x: Float, y: Float, z: Float = 0f) {
                val dx = x - .5f
                val dy = y - .5f
                result[i] = Landmark(.5f + dx * cos(roll) - dy * sin(roll),
                    .5f + dx * sin(roll) + dy * cos(roll), z)
            }
            write(33, .24f, .4f)
            write(133, .44f, .4f)
            write(362, .56f, .4f)
            write(263, .76f, .4f)
            write(159, .34f, if (blink) .39f else .365f)
            write(145, .34f, if (blink) .40f else .435f)
            write(386, .66f, .365f)
            write(374, .66f, .435f)
            write(1, .50f, .55f)
            for ((i, x) in listOf(468 to .34f, 473 to .66f)) {
                write(i, x + irisShift, .40f)
                write(i + 1, x + irisShift + .024f, .40f)
                write(i + 2, x + irisShift, .42f)
                write(i + 3, x + irisShift - .024f, .40f)
                write(i + 4, x + irisShift, .38f)
            }
            return result
        }
        val neutral = IrisTracker.estimate(face(0f), 1f, 130, 100)
        val moved = IrisTracker.estimate(face(.026f), 1f, 130, 150)
        val rolled = IrisTracker.estimate(face(.026f, .40f), 1f, 130, 200)
        assertEquals(Signal.GOOD, neutral.signal)
        assertTrue(moved.sample!!.eyeX < neutral.sample!!.eyeX - .10f)
        assertEquals(moved.sample.eyeX, rolled.sample!!.eyeX, .005f)
        assertEquals(Signal.BLINK, IrisTracker.estimate(face(0f, blink = true), 1f, 130, 250).signal)
        assertEquals(Signal.LIGHT, IrisTracker.estimate(face(0f), 1f, 10, 300).signal)
        assertEquals(Signal.NO_FACE, IrisTracker.estimate(emptyList(), 1f, 130, 350).signal)
    }
}
