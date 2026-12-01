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
        assertNull(tracker.update(pose, 12, true, true))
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
    fun eachMovementSwipesOnceAndCenterRearmsInEitherDirection() {
        val tracker = centered()
        assertNull(tracker.read(17f, 0f, 100))
        assertEquals(HeadSwipe.Direction.RIGHT, tracker.read(18f, 0f, 150))
        tracker.consume()
        for (at in 200L..350L step 50) assertNull(tracker.read(18f, 0f, at))
        assertNull(tracker.read(1f, 1f, 400))
        assertNull(tracker.read(0f, -13f, 450))
        assertEquals(HeadSwipe.Direction.UP, tracker.read(0f, -18f, 500))
    }

    @Test
    fun slowAimingMovesTheCursorWithoutSwiping() {
        val tracker = centered()
        for (i in 1..20) assertNull(tracker.read(i.toFloat(), 0f, 50L + i * 60))
        assertTrue(tracker.aim(HeadPose(20f, 0f, 1250))!!.x > .95f)
    }

    @Test
    fun lossOfTrackingRequiresCenterBeforeAValidTurn() {
        val tracker = centered()
        assertNull(tracker.read(20f, 0f, 100))
        assertNull(tracker.read(20f, 0f, 500))
        assertNull(tracker.read(20f, 0f, 550))
        assertNull(tracker.read(0f, 0f, 600))
        assertNull(tracker.read(18f, 0f, 650))
        assertEquals(HeadSwipe.Direction.RIGHT, tracker.read(20f, 0f, 700))
    }

    @Test
    fun disabledAxisStillAimsAndNeverSwipes() {
        val tracker = centered()
        val pose = HeadPose(0f, -18f, 150)
        assertNull(tracker.update(pose.copy(at = 100), 12, true, false))
        assertNull(tracker.update(pose, 12, true, false))
        assertTrue(tracker.aim(pose)!!.y < .1f)
    }

    @Test
    fun configuredThresholdAndDominantAxisControlActivation() {
        val tracker = centered()
        assertNull(tracker.update(HeadPose(24f, 0f, 100), 28, true, true))
        assertNull(tracker.update(HeadPose(26f, 0f, 150), 28, true, true))
        assertEquals(HeadSwipe.Direction.RIGHT,
            tracker.update(HeadPose(29f, 0f, 200), 28, true, true))

        val diagonal = centered()
        assertNull(diagonal.read(15f, -14f, 100))
        assertNull(diagonal.read(17f, -16f, 150))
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
        tracker.update(priorTurn, 12, true, true)
        tracker.update(priorTurn.copy(at = 700), 12, true, true)
        assertNull(tracker.aim(priorTurn))
        tracker.read(0f, 3f, 750)
        tracker.read(0f, 3f, 800)
        assertEquals(Point(.50f, .50f), tracker.aim(HeadPose(0f, 3f, 800)))
    }

    private fun flick(imageYaw: Float, cameraPitch: Float): HeadSwipe.Direction? {
        val tracker = centered()
        val mid = HeadPose.fromFaceTransform(faceMatrix(imageYaw * .65f, cameraPitch * .65f), 100)!!
        val end = HeadPose.fromFaceTransform(faceMatrix(imageYaw, cameraPitch), 150)!!
        assertNull(tracker.update(mid, 12, true, true))
        return tracker.update(end, 12, true, true)
    }

    private fun centered() = HeadSwipe().apply {
        read(0f, 0f, 0)
        read(0f, 0f, 50)
    }

    private fun HeadSwipe.read(yaw: Float, pitch: Float, at: Long) =
        update(HeadPose(yaw, pitch, at), 12, true, true)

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
