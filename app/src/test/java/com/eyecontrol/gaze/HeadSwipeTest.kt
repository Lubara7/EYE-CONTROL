package com.eyecontrol.gaze

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class HeadSwipeTest {
    @Test
    fun cameraRotationMapsToScreenSwipeDirection() {
        val tracker = HeadSwipe()
        fun update(angle: Float, at: Long) =
            tracker.update(HeadPose.fromFaceTransform(yawMatrix(angle), at)!!, 12)

        assertNull(update(0f, 0))
        assertNull(update(1f, 50))
        assertNull(update(10f, 100))
        assertEquals(HeadSwipe.Direction.RIGHT, update(14f, 150))
        tracker.consume(HeadSwipe.Direction.RIGHT)

        assertNull(update(1f, 200))
        assertNull(update(-10f, 250))
        assertEquals(HeadSwipe.Direction.LEFT, update(-14f, 300))
    }

    @Test
    fun yawIgnoresTranslationAndScale() {
        val matrix = yawMatrix(22f, scale = 1.25f, translation = 11f)
        assertEquals(22f, HeadPose.fromFaceTransform(matrix, 100)!!.yawDegrees, .01f)
        assertNull(HeadPose.fromFaceTransform(yawMatrix(65f), 100))
        assertNull(HeadPose.fromFaceTransform(floatArrayOf(Float.NaN), 100))
    }

    @Test
    fun aNodWithSideTiltStillHasNoYaw() {
        val pitch = 27f * PI.toFloat() / 180f
        val roll = 23f * PI.toFloat() / 180f
        val cp = cos(pitch)
        val sp = sin(pitch)
        val cr = cos(roll)
        val sr = sin(roll)
        val tiltAndNod = floatArrayOf(
            cr, sr, 0f, 0f,
            -sr * cp, cr * cp, sp, 0f,
            sr * sp, -cr * sp, cp, 0f,
            0f, 0f, -35f, 1f,
        )
        assertEquals(0f, HeadPose.fromFaceTransform(tiltAndNod, 100)!!.yawDegrees, .01f)
    }

    @Test
    fun loneOutlierDoesNotSwipe() {
        val tracker = centeredTracker()
        assertNull(tracker.update(HeadPose(27f, 100), 12))
        assertNull(tracker.update(HeadPose(0f, 150), 12))
        assertNull(tracker.update(HeadPose(-27f, 200), 12))
        assertNull(tracker.update(HeadPose(-5f, 250), 12))
    }

    @Test
    fun heldTurnOnlySwipesOnceAndCenterRearmsImmediately() {
        val tracker = centeredTracker()
        val right = HeadSwipe.Direction.RIGHT
        assertNull(tracker.update(HeadPose(17f, 100), 12))
        assertEquals(right, tracker.update(HeadPose(18f, 150), 12))
        tracker.consume(right)
        for (at in 200L..700L step 50) assertNull(tracker.update(HeadPose(18f, at), 12))

        assertNull(tracker.update(HeadPose(3f, 750), 12))
        assertNull(tracker.update(HeadPose(17f, 800), 12))
        assertEquals(right, tracker.update(HeadPose(18f, 850), 12))
    }

    @Test
    fun aContinuousTurnBackAcrossCenterCanSwipeTheOtherWay() {
        val tracker = centeredTracker()
        tracker.update(HeadPose(18f, 100), 12)
        assertEquals(HeadSwipe.Direction.RIGHT, tracker.update(HeadPose(18f, 150), 12))
        tracker.consume(HeadSwipe.Direction.RIGHT)
        assertNull(tracker.update(HeadPose(-18f, 200), 12))
        assertEquals(HeadSwipe.Direction.LEFT, tracker.update(HeadPose(-19f, 250), 12))
    }

    @Test
    fun lossOfTrackingRequiresCenterBeforeAValidTurn() {
        val tracker = centeredTracker()
        assertNull(tracker.update(HeadPose(20f, 100), 12))
        assertNull(tracker.update(HeadPose(20f, 500), 12))
        assertNull(tracker.update(HeadPose(20f, 550), 12))
        assertNull(tracker.update(HeadPose(0f, 600), 12))
        assertNull(tracker.update(HeadPose(18f, 650), 12))
        assertEquals(HeadSwipe.Direction.RIGHT, tracker.update(HeadPose(20f, 700), 12))
    }

    @Test
    fun configuredThresholdControlsActivation() {
        val tracker = centeredTracker()
        assertNull(tracker.update(HeadPose(24f, 100), 28))
        assertNull(tracker.update(HeadPose(26f, 150), 28))
        assertEquals(HeadSwipe.Direction.RIGHT, tracker.update(HeadPose(29f, 200), 28))
    }

    private fun centeredTracker(): HeadSwipe = HeadSwipe().apply {
        update(HeadPose(0f, 0), 12)
        update(HeadPose(0f, 50), 12)
    }

    private fun yawMatrix(degrees: Float, scale: Float = 1f, translation: Float = 0f): FloatArray {
        val radians = degrees * PI.toFloat() / 180f
        val c = scale * cos(radians)
        val s = scale * sin(radians)
        return floatArrayOf(
            c, 0f, -s, 0f,
            0f, scale, 0f, 0f,
            s, 0f, c, 0f,
            translation, 0f, -35f, 1f,
        )
    }
}
