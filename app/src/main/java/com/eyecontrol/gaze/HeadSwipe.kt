package com.eyecontrol.gaze

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

data class HeadPose(val yawDegrees: Float, val pitchDegrees: Float, val at: Long) {
    companion object {
        fun fromFaceTransform(matrix: FloatArray, at: Long): HeadPose? {
            if (matrix.size != 16 || matrix.any { !it.isFinite() }) return null

            // The third column is face-forward in MediaPipe's right-handed camera space.
            // CameraX analysis is unmirrored: image-left is the user's right, and metric Y is up.
            val x = matrix[8]
            val y = matrix[9]
            val z = matrix[10]
            if (z <= .001f || hypot(matrix[0], matrix[1]) < .001f) return null
            fun degrees(radians: Float) = radians * (180f / PI.toFloat())
            val yaw = -degrees(atan2(x, hypot(y, z)))
            val pitch = -degrees(atan2(y, z))
            val roll = degrees(atan2(matrix[1], matrix[0]))
            if (abs(yaw) > 52f || abs(pitch) > 50f || abs(roll) > 30f) return null
            return HeadPose(yaw, pitch, at)
        }
    }
}

class HeadSwipe {
    enum class Direction(val glyph: String) { LEFT("←"), RIGHT("→"), UP("↑"), DOWN("↓") }

    private var neutral: HeadPose? = null
    private var previous: HeadPose? = null
    private var leftCenterAt: Long? = null
    private var candidate: Direction? = null
    private var armed = false
    private var centerAfter = 0L

    fun reset(after: Long = 0L) {
        neutral = null
        centerAfter = after
        interrupt()
    }

    fun interrupt() {
        previous = null
        clearGesture()
    }

    private fun clearGesture() {
        armed = false
        leftCenterAt = null
        candidate = null
    }

    fun aim(pose: HeadPose): Point? = neutral?.let { center ->
        Point(
            .5f + (pose.yawDegrees - center.yawDegrees) / 37f,
            .5f + (pose.pitchDegrees - center.pitchDegrees) / 33f,
        )
    }

    fun update(pose: HeadPose, allowSwipe: Boolean): Direction? {
        if (pose.at < centerAfter) return null
        var prior = previous
        if (prior != null && pose.at <= prior.at) return null
        if (prior != null && pose.at - prior.at > 280) {
            interrupt()
            prior = null
        }
        previous = pose

        val center = neutral
        if (center == null) {
            if (prior != null && abs(pose.yawDegrees) <= 25f &&
                abs(pose.yawDegrees - prior.yawDegrees) <= 3f &&
                abs(pose.pitchDegrees - prior.pitchDegrees) <= 3f
            ) {
                neutral = HeadPose((pose.yawDegrees + prior.yawDegrees) / 2f,
                    (pose.pitchDegrees + prior.pitchDegrees) / 2f, pose.at)
                armed = allowSwipe
            }
            return null
        }
        if (!allowSwipe) {
            clearGesture()
            return null
        }

        val x = pose.yawDegrees - center.yawDegrees
        val y = pose.pitchDegrees - center.pitchDegrees
        if (abs(x) <= CENTER && abs(y) <= CENTER) {
            val began = leftCenterAt
            val completed = candidate.takeIf { began != null && pose.at - began <= RETURN_LIMIT }
            clearGesture()
            armed = true
            return completed
        }
        if (!armed || prior == null) return null

        val started = leftCenterAt ?: pose.at.also { leftCenterAt = it }
        val elapsed = pose.at - started
        val active = candidate
        if (active != null) {
            val sameSide = when (active) {
                Direction.LEFT -> x < 0 && abs(y) <= 12f
                Direction.RIGHT -> x > 0 && abs(y) <= 12f
                Direction.UP -> y < 0 && abs(x) <= 12f
                Direction.DOWN -> y > 0 && abs(x) <= 12f
            }
            if (!sameSide || elapsed > RETURN_LIMIT) clearGesture()
        } else if (elapsed > TURN_LIMIT) {
            clearGesture()
        } else {
            val previousX = prior.yawDegrees - center.yawDegrees
            val previousY = prior.pitchDegrees - center.pitchDegrees
            candidate = when {
                abs(x) >= 12f && abs(x) > abs(y) * 1.35f && x * previousX > 0 && abs(previousX) >= 6f ->
                    if (x < 0) Direction.LEFT else Direction.RIGHT
                abs(y) >= 10f && abs(y) > abs(x) * 1.35f && y * previousY > 0 && abs(previousY) >= 5f ->
                    if (y < 0) Direction.UP else Direction.DOWN
                else -> null
            }
        }
        return null
    }

    companion object {
        private const val CENTER = 4f
        private const val TURN_LIMIT = 300L
        private const val RETURN_LIMIT = 680L
    }
}
