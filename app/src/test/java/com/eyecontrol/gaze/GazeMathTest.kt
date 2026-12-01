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
        assertTrue(model.locate(sample(target, shift = .55f)).x.isFinite())
    }

    @Test
    fun gazeStillReturnsAPointWhenTheHeadMovesOutsideTheCalibratedPose() {
        val headX = List(GazeProfile.FEATURE_COUNT) { if (it == 6) .25 else 0.0 }
        val centeredY = List(GazeProfile.FEATURE_COUNT) { if (it == 0) .5 else 0.0 }
        val profile = GazeProfile(headX, centeredY, List(5) { 0f })
        val gaze = sample(Point(.5f, .5f)).copy(headX = .80f)
        val atLimit = profile.locate(gaze.copy(headX = .40f))
        assertEquals(atLimit.x, profile.locate(gaze).x, .0001f)
        assertEquals(.5f, profile.locate(gaze).y, .0001f)
    }

    @Test
    fun usableLinearCalibrationCanRecoverWhenStrictFitRejectsNoise() {
        val groups = Calibration(0).points.map { target ->
            target to List(12) { i ->
                val gaze = if (i % 4 == 3) Point(target.x + .145f, target.y) else target
                sample(gaze)
            }
        }
        val profile = GazeProfile.train(groups)
        assertNotNull(profile)
        assertTrue(profile!!.horizontal.drop(3).all { it == 0.0 })
        assertTrue(profile.locate(sample(Point(.72f, .71f))).distance(Point(.72f, .71f)) < .05f)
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
        for (t in 1_400L..1_950L step 50L) calibration.sample(sample(center, t))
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
        assertEquals(center, filter.update(Point(.87f, .51f), 1_080, .65f))
        assertEquals(center, filter.update(Point(.517f, .48f), 1_120, .65f))
        assertEquals(center, filter.update(Point(.87f, .51f), 1_160, .65f))
        assertTrue(filter.update(Point(.87f, .51f), 1_200, .65f).x > .77f)
        filter.reset()
        assertEquals(center, filter.update(center, 1_240, .65f))
    }

    @Test
    fun nearbySteadyFixationMovesTheCursorAtMaximumSmoothing() {
        val filter = GazeFilter()
        val base = Point(.50f, .50f)
        assertEquals(base, filter.update(base, 0, 1f))
        assertEquals(base, filter.update(Point(.53f, .50f), 50, 1f))
        var cursor = base
        for (at in 100L..750L step 50L) {
            cursor = filter.update(Point(.53f, .50f), at, 1f)
        }
        assertTrue(cursor.x > .51f)
        assertEquals(.5f, cursor.y, .001f)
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
    fun tiktokSwipesWithoutControlLabelsAndSuppressesTapsInBlockedWindows() {
        val app = "com.zhiliaoapp.musically"
        assertEquals(TikTokControls.Mode.SWIPES, TikTokControls.mode(app, true, true, false))
        assertEquals(TikTokControls.Mode.MENU_ONLY, TikTokControls.mode(app, true, true, true))
        assertEquals(TikTokControls.Mode.MENU_ONLY, TikTokControls.mode(app, true, false, false))
        assertEquals(TikTokControls.Mode.REGULAR, TikTokControls.mode(app, false, true, false))
        assertEquals(TikTokControls.Mode.REGULAR, TikTokControls.mode("another.app", true, true, false))
        assertTrue(TikTokControls.isPanel("Комментарии", ""))
        assertTrue(TikTokControls.isPanel("", "com.zhiliaoapp.musically:id/comment_panel"))
        assertFalse(TikTokControls.isPanel("46 comments", ""))

        val (nextStart, nextEnd) = TikTokControls.stroke(Command.NEWS_NEXT)
        val (previousStart, previousEnd) = TikTokControls.stroke(Command.NEWS_PREVIOUS)
        assertTrue(nextStart.y > nextEnd.y)
        assertEquals(nextStart.x, nextEnd.x, 0f)
        assertTrue(previousStart.y < previousEnd.y)
        assertEquals(previousStart.x, previousEnd.x, 0f)
    }

    @Test
    fun tiktokRequiresCenterAndCooldownAndToleratesZoneJitter() {
        val zone = TikTokControls()
        val settings = EyeSettings(videoDwellMs = 650)
        val upper = Point(.5f, .15f)
        val lower = Point(.5f, .90f)
        val center = Point(.5f, .50f)
        assertNull(zone.select(upper, settings, 0))
        assertNull(zone.select(center, settings, 50))
        assertNull(zone.select(center, settings, 250))
        assertEquals(Command.NEWS_PREVIOUS, zone.select(upper, settings, 300)?.command)
        assertFalse(zone.select(Point(.55f, .23f), settings, 550)!!.ready)
        assertFalse(zone.select(upper, settings, 800)!!.ready)
        assertTrue(zone.select(upper, settings, 950)!!.ready)
        zone.consume(950)

        assertNull(zone.select(lower, settings, 2_400))
        assertNull(zone.select(center, settings, 2_500))
        assertNull(zone.select(center, settings, 2_700))
        assertEquals(Command.NEWS_NEXT, zone.select(lower, settings, 2_800)?.command)
        zone.interrupt()
        assertEquals(0f, zone.select(lower, settings, 3_450)!!.progress, 0f)
    }

    @Test
    fun calibratedLookDownReachesNextVideoThroughCursorFiltering() {
        val profile = GazeProfile.train(Calibration(0).points.map { point ->
            point to List(12) { sample(point) }
        })!!
        val filter = GazeFilter()
        val video = TikTokControls()
        val settings = EyeSettings()
        var ready: TikTokControls.Selection? = null

        for (time in 0L..2_400L step 50L) {
            val target = if (time < 450) Point(.50f, .50f) else Point(.50f, .86f)
            val jitter = if (time % 100 == 0L) .008f else -.008f
            val gaze = profile.locate(sample(Point(target.x + jitter, target.y + jitter), time))
            val selection = video.select(filter.update(gaze, time, settings.smoothing), settings, time)
            if (selection?.ready == true) {
                ready = selection
                break
            }
        }

        assertEquals(Command.NEWS_NEXT, ready?.command)
    }

    @Test
    fun calibrationRestartsAWindowWhenTheFixationMoves() {
        val calibration = Calibration(0)
        val center = calibration.points.first()
        for (t in 650L..1_050L step 50L) calibration.sample(sample(center, t))
        assertTrue(calibration.progress > .4f)
        val shifted = Point(.70f, .68f)
        for (t in 1_100L..1_600L step 50L) calibration.sample(sample(shifted, t))
        assertEquals(0, calibration.index)
        for (t in 1_650L..2_050L step 50L) calibration.sample(sample(shifted, t))
        assertEquals(1, calibration.index)
    }

    @Test
    fun calibrationRejectsAPoorFitOnHeldOutReadings() {
        val targets = Calibration(0).points
        val groups = targets.map { target ->
            target to List(12) { i ->
                if (i % 4 == 3) sample(Point(1f - target.x, 1f - target.y)) else sample(target)
            }
        }
        assertNull(GazeProfile.train(groups))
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
