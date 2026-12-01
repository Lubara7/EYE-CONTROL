package com.eyecontrol.gaze

import com.eyecontrol.TikTokControls
import com.eyecontrol.ui.Command
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class HeadSwipeTest {
    @Test
    fun unmirroredProjectionUsesTheUsersLeftRightAndVerticalDirections() {
        assertEquals(HeadSwipe.Direction.RIGHT, flick(-16f, 0f))
        assertEquals(HeadSwipe.Direction.LEFT, flick(16f, 0f))
        assertEquals(HeadSwipe.Direction.UP, flick(0f, 16f))
        assertEquals(HeadSwipe.Direction.DOWN, flick(0f, -16f))
    }

    @Test
    fun faceForwardDirectionIgnoresTranslationAndScale() {
        val pose = HeadPose.fromFaceTransform(faceMatrix(-17f, 12f, scale = 1.6f), 25)
        assertNotNull(pose)
        assertEquals(17f, pose!!.yawDegrees, .01f)
        assertEquals(-12f, pose.pitchDegrees, .01f)
    }

    @Test
    fun rollingTheHeadWithoutTurningDoesNotMoveTheCursor() {
        val tracker = centered()
        val roll = Math.toRadians(18.0)
        val c = cos(roll).toFloat()
        val s = sin(roll).toFloat()
        val matrix = floatArrayOf(c, s, 0f, 0f, -s, c, 0f, 0f, 0f, 0f, 1f, 0f, 3f, 2f, -30f, 1f)
        val pose = HeadPose.fromFaceTransform(matrix, 100)!!
        assertNull(tracker.update(pose, true))
        assertEquals(Point(.5f, .5f), tracker.aim(pose))
    }

    @Test
    fun aLoneOutlierDoesNotSwipe() {
        val tracker = centered()
        assertNull(tracker.read(26f, 0f, 100))
        assertNull(tracker.read(0f, 0f, 150))
        assertNull(tracker.read(-28f, 0f, 200))
        assertNull(tracker.read(-4f, 0f, 250))
    }

    @Test
    fun swipeWaitsForReturnAndFiresOnce() {
        val tracker = centered()
        assertNull(tracker.read(17f, 0f, 100))
        assertNull(tracker.read(18f, 0f, 150))
        assertNull(tracker.read(10f, 0f, 230))
        assertEquals(HeadSwipe.Direction.RIGHT, tracker.read(1f, 1f, 300))
        assertNull(tracker.read(0f, 0f, 350))
        assertNull(tracker.read(0f, -13f, 450))
        assertNull(tracker.read(0f, -18f, 500))
        assertEquals(HeadSwipe.Direction.UP, tracker.read(0f, -1f, 620))
    }

    @Test
    fun slowAimingAndFastTurnWithHoldMoveTheCursorWithoutSwiping() {
        val tracker = centered()
        for (i in 1..20) assertNull(tracker.read(i.toFloat(), 0f, 50L + i * 60))
        assertTrue(tracker.aim(HeadPose(20f, 0f, 1250))!!.x > .95f)
        assertNull(tracker.read(0f, 0f, 1300))
        assertNull(tracker.read(-13f, 0f, 1350))
        assertNull(tracker.read(-15f, 0f, 1400))
        for (at in 1450L..2100L step 50L) assertNull(tracker.read(-15f, 0f, at))
        assertNull(tracker.read(0f, 0f, 2150))
    }

    @Test
    fun losingTrackingCancelsAPendingSwipe() {
        val tracker = centered()
        assertNull(tracker.read(20f, 0f, 100))
        assertNull(tracker.read(20f, 0f, 150))
        assertNull(tracker.read(0f, 0f, 500))
        assertNull(tracker.read(0f, 18f, 550))
        assertNull(tracker.read(0f, 20f, 600))
        assertEquals(HeadSwipe.Direction.DOWN, tracker.read(0f, 0f, 690))
    }

    @Test
    fun openingMenusOrBeginningAClickCancelsTheGestureWithoutRecenter() {
        val tracker = centered()
        assertNull(tracker.read(0f, -13f, 100))
        assertNull(tracker.read(0f, -17f, 150))
        val pose = HeadPose(0f, -18f, 200)
        assertNull(tracker.update(pose, false))
        assertTrue(tracker.aim(pose)!!.y < .1f)
        assertNull(tracker.read(0f, 0f, 250))
    }

    @Test
    fun diagonalAndOvershootingMotionsDoNotSwipe() {
        val tracker = centered()
        assertNull(tracker.read(15f, -14f, 100))
        assertNull(tracker.read(17f, -16f, 150))
        assertNull(tracker.read(0f, 0f, 200))
        assertNull(tracker.read(18f, 0f, 250))
        assertNull(tracker.read(20f, 0f, 300))
        assertNull(tracker.read(-16f, 0f, 350))
        assertNull(tracker.read(0f, 0f, 400))
    }

    @Test
    fun videoStrokesUseFeedSemanticsAndTheArrowStillShowsTheHeadMovement() {
        val down = HeadSwipe.Direction.DOWN
        assertEquals("↓", down.glyph)
        assertEquals(Command.NEWS_NEXT, TikTokControls.videoCommand(down))
        val (nextStart, nextEnd) = TikTokControls.stroke(TikTokControls.videoCommand(down)!!)
        assertTrue(nextStart.y > nextEnd.y)

        val up = HeadSwipe.Direction.UP
        assertEquals("↑", up.glyph)
        assertEquals(Command.NEWS_PREVIOUS, TikTokControls.videoCommand(up))
        val (previousStart, previousEnd) = TikTokControls.stroke(TikTokControls.videoCommand(up)!!)
        assertTrue(previousStart.y < previousEnd.y)
        assertNull(TikTokControls.videoCommand(HeadSwipe.Direction.RIGHT))
    }

    @Test
    fun recenterWaitsForTimeToFaceTheDisplay() {
        val tracker = centered()
        tracker.reset(after = 750)
        val priorTurn = HeadPose(20f, -10f, 650)
        tracker.update(priorTurn, true)
        tracker.update(priorTurn.copy(at = 700), true)
        assertNull(tracker.aim(priorTurn))
        tracker.read(0f, 3f, 750)
        tracker.read(0f, 3f, 800)
        assertEquals(Point(.50f, .50f), tracker.aim(HeadPose(0f, 3f, 800)))
    }

    private fun flick(imageYaw: Float, cameraPitch: Float): HeadSwipe.Direction? {
        val tracker = centered()
        val mid = HeadPose.fromFaceTransform(faceMatrix(imageYaw * .65f, cameraPitch * .65f), 100)!!
        val end = HeadPose.fromFaceTransform(faceMatrix(imageYaw, cameraPitch), 150)!!
        assertNull(tracker.update(mid, true))
        assertNull(tracker.update(end, true))
        return tracker.read(0f, 0f, 260)
    }

    private fun centered() = HeadSwipe().apply {
        read(0f, 0f, 0)
        read(0f, 0f, 50)
    }

    private fun HeadSwipe.read(yaw: Float, pitch: Float, at: Long) =
        update(HeadPose(yaw, pitch, at), true)

    private fun faceMatrix(imageYaw: Float, cameraPitch: Float, scale: Float = 1f): FloatArray {
        val yaw = Math.toRadians(imageYaw.toDouble())
        val pitch = Math.toRadians(cameraPitch.toDouble())
        val cy = cos(yaw).toFloat()
        val sy = sin(yaw).toFloat()
        val cp = cos(pitch).toFloat()
        val sp = sin(pitch).toFloat()
        return floatArrayOf(
            cy * scale, -sy * sp * scale, -sy * cp * scale, 0f,
            0f, cp * scale, -sp * scale, 0f,
            sy * scale, cy * sp * scale, cy * cp * scale, 0f,
            2f, -3f, -35f, 1f,
        )
    }
}
