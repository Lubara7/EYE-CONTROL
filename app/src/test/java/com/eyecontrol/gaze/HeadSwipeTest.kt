package com.eyecontrol.gaze

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class HeadSwipeTest {
    @Test
    fun unmirroredCameraPoseProducesSubjectLeftAndRight() {
        val detector = HeadSwipe()
        fun update(angle: Float, at: Long) =
            detector.update(HeadPose.fromFaceTransform(yawMatrix(angle), at)!!, 18)
        for (at in 0L..400L step 50) assertNull(update(0f, at))
        val right = (450L..850L step 50).mapNotNull { update(-27f, it) }.first { it.ready }
        assertEquals(HeadSwipe.Direction.RIGHT, right.direction)

        detector.reset()
        for (at in 1_000L..1_400L step 50) assertNull(update(0f, at))
        val left = (1_450L..1_850L step 50).mapNotNull { update(27f, it) }.first { it.ready }
        assertEquals(HeadSwipe.Direction.LEFT, left.direction)
    }

    @Test
    fun yawIgnoresTranslationScaleAndNods() {
        val matrix = yawMatrix(22f, scale = 1.25f, translation = 11f)
        assertEquals(-22f, HeadPose.fromFaceTransform(matrix, 100)!!.yawDegrees, .01f)

        val nod = 16f * PI.toFloat() / 180f
        val nodMatrix = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, cos(nod), sin(nod), 0f,
            0f, -sin(nod), cos(nod), 0f,
            0f, 0f, -35f, 1f,
        )
        assertEquals(0f, HeadPose.fromFaceTransform(nodMatrix, 100)!!.yawDegrees, .01f)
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
    fun briefTurnAndSmallYawDoNotFire() {
        val detector = HeadSwipe()
        for (at in 0L..400L step 50) detector.update(HeadPose(3f, at), 18)
        for (at in 450L..900L step 50) {
            val jitter = if (at % 100 == 0L) 8f else -6f
            assertNull(detector.update(HeadPose(jitter, at), 18))
        }
        assertFalse(detector.update(HeadPose(34f, 950), 18)?.ready == true)
        for (at in 1_000L..1_450L step 50) {
            assertFalse(detector.update(HeadPose(3f, at), 18)?.ready == true)
        }
    }

    @Test
    fun heldTurnFiresOnceAndReturnToCenterRearms() {
        val detector = HeadSwipe()
        for (at in 0L..400L step 50) detector.update(HeadPose(0f, at), 18)
        var fired = 0
        for (at in 450L..1_500L step 50) {
            if (detector.update(HeadPose(27f, at), 18)?.ready == true) {
                fired++
                detector.consume(at)
            }
        }
        assertEquals(1, fired)
        for (at in 1_550L..1_900L step 50) {
            assertFalse(detector.update(HeadPose(-27f, at), 18)?.ready == true)
        }
        for (at in 1_950L..2_400L step 50) detector.update(HeadPose(0f, at), 18)
        assertTrue((2_450L..2_900L step 50).any {
            detector.update(HeadPose(-27f, it), 18)?.ready == true
        })
    }

    @Test
    fun lossOfTrackingRequiresFreshCenterAndHold() {
        val detector = HeadSwipe()
        for (at in 0L..400L step 50) detector.update(HeadPose(0f, at), 18)
        for (at in 450L..600L step 50) {
            assertFalse(detector.update(HeadPose(29f, at), 18)?.ready == true)
        }
        for (at in 1_000L..1_500L step 50) {
            assertFalse(detector.update(HeadPose(29f, at), 18)?.ready == true)
        }
        for (at in 1_550L..1_950L step 50) detector.update(HeadPose(0f, at), 18)
        assertTrue((2_000L..2_500L step 50).any {
            detector.update(HeadPose(29f, it), 18)?.ready == true
        })
    }

    @Test
    fun configuredThresholdControlsActivation() {
        val detector = HeadSwipe()
        for (at in 0L..400L step 50) detector.update(HeadPose(0f, at), 28)
        for (at in 450L..1_150L step 50) {
            assertFalse(detector.update(HeadPose(21f, at), 28)?.ready == true)
        }
        assertTrue((1_200L..1_650L step 50).any {
            detector.update(HeadPose(33f, it), 28)?.ready == true
        })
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
