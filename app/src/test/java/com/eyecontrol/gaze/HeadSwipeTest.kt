package com.eyecontrol.gaze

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
        val pose = HeadPose.fromFaceTransform(matrix, 300)!!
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
    fun turnsFireOnTheWayOutAndAHeldTurnCannotRepeat() {
        val tracker = centered()
        assertNull(tracker.read(13f, 0f, 100))
        assertEquals(HeadSwipe.Direction.RIGHT, tracker.read(14f, 1f, 165))
        for (t in 220L..720L step 50) assertNull(tracker.read(18f, 0f, t))
        assertNull(tracker.read(0f, 0f, 760))
        assertNull(tracker.read(0f, 1f, 880))
        assertNull(tracker.read(0f, -12f, 950))
        assertEquals(HeadSwipe.Direction.UP, tracker.read(0f, -14f, 1020))
    }

    @Test
    fun comfortableSlowTurnsAtLowFrameRateCanSwipe() {
        val tracker = centered()
        for (i in 1..11) assertNull(tracker.read(i.toFloat(), 0f, i * 120L))
        assertEquals(HeadSwipe.Direction.RIGHT, tracker.read(12f, 0f, 1440))
        assertNull(tracker.read(-16f, 0f, 1560))
        assertNull(tracker.read(-16f, 0f, 1680))
    }

    @Test
    fun lossDuringAnOutwardMovementRequiresNeutralBeforeACommand() {
        val tracker = centered()
        assertNull(tracker.read(0f, 15f, 100))
        assertNull(tracker.read(0f, 16f, 500))
        assertNull(tracker.read(0f, 18f, 580))
        assertNull(tracker.read(0f, 0f, 650))
        assertNull(tracker.read(0f, 0f, 760))
        assertNull(tracker.read(0f, 14f, 820))
        assertEquals(HeadSwipe.Direction.DOWN, tracker.read(0f, 15f, 890))
    }

    @Test
    fun aLongTrackingLossLearnsTheNewNeutralWithoutMovingThePage() {
        val tracker = centered()
        for (at in 1450L..1850L step 50) assertNull(tracker.read(14f, -7f, at))
        assertEquals(Point(.5f, .5f), tracker.aim(HeadPose(14f, -7f, 1850)))
        assertNull(tracker.read(-1f, -7f, 1900))
        assertEquals(HeadSwipe.Direction.LEFT, tracker.read(-1f, -7f, 1960))
    }

    @Test
    fun pointerOnlyModeKeepsAimingAndCannotSendSwipes() {
        val tracker = centered()
        for (at in 100L..400L step 50) {
            assertNull(tracker.update(HeadPose(0f, -15f, at + 200), false))
        }
        assertTrue(tracker.aim(HeadPose(0f, -15f, 400))!!.y < .1f)
        assertNull(tracker.read(0f, -15f, 450))
        assertNull(tracker.read(0f, -15f, 530))
    }

    @Test
    fun diagonalMovementAndSingleFrameReboundsAreIgnored() {
        val tracker = centered()
        for (at in 100L..350L step 50) assertNull(tracker.read(15f, -14f, at))
        assertNull(tracker.read(15f, 0f, 400))
        assertNull(tracker.read(-15f, 0f, 450))
        assertNull(tracker.read(0f, 0f, 500))
    }

    @Test
    fun duplicateFramesCannotConfirmMovement() {
        val tracker = centered()
        assertNull(tracker.read(15f, 0f, 100))
        assertNull(tracker.read(17f, 0f, 100))
        assertNull(tracker.read(17f, 0f, 144))
        assertEquals(HeadSwipe.Direction.RIGHT, tracker.read(17f, 0f, 160))
    }

    @Test
    fun videoStrokesUseFeedSemanticsAndTheArrowStillShowsTheHeadMovement() {
        val down = HeadSwipe.Direction.DOWN
        assertEquals("↓", down.glyph)
        val center = Point(.5f, .5f)
        val (nextStart, nextEnd) = Command.fromHead(down).stroke(center)
        assertTrue(nextStart.y > nextEnd.y)
        val up = HeadSwipe.Direction.UP
        assertEquals("↑", up.glyph)
        val (previousStart, previousEnd) = Command.fromHead(up).stroke(center)
        assertTrue(previousStart.y < previousEnd.y)
        val (rightStart, rightEnd) = Command.fromHead(HeadSwipe.Direction.RIGHT).stroke(center)
        val (leftStart, leftEnd) = Command.fromHead(HeadSwipe.Direction.LEFT).stroke(center)
        assertTrue(rightStart.x < rightEnd.x)
        assertTrue(leftStart.x > leftEnd.x)
    }

    @Test
    fun recenterWaitsForTimeToFaceTheDisplay() {
        val tracker = centered()
        tracker.reset(after = 750)
        val priorTurn = HeadPose(20f, -10f, 650)
        tracker.update(priorTurn, true)
        tracker.update(priorTurn.copy(at = 700), true)
        assertNull(tracker.aim(priorTurn))
        tracker.update(HeadPose(0f, 3f, 750), true)
        tracker.update(HeadPose(0f, 3f, 850), true)
        assertNull(tracker.aim(priorTurn))
        tracker.update(HeadPose(0f, 3f, 950), true)
        assertEquals(Point(.50f, .50f), tracker.aim(HeadPose(0f, 3f, 800)))
    }

    private fun flick(imageYaw: Float, cameraPitch: Float): HeadSwipe.Direction? {
        val tracker = centered()
        val mid = HeadPose.fromFaceTransform(faceMatrix(imageYaw * .65f, cameraPitch * .65f), 300)!!
        val end = HeadPose.fromFaceTransform(faceMatrix(imageYaw, cameraPitch), 350)!!
        assertNull(tracker.update(mid, true))
        assertNull(tracker.update(end, true))
        return tracker.update(end.copy(at = 420), true)
    }

    private fun centered() = HeadSwipe().apply {
        for (t in 0L..200L step 50) update(HeadPose(0f, 0f, t), true)
    }

    private fun HeadSwipe.read(yaw: Float, pitch: Float, at: Long) =
        update(HeadPose(yaw, pitch, at + 200), true)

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
