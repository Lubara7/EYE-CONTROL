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
    private var centerSample: HeadPose? = null
    private var lastAt: Long? = null
    private var centerAfter = 0L
    private var centerSince: Long? = null
    private var armed = false
    private var candidate: Direction? = null
    private var candidateAt = 0L

    fun reset(after: Long = 0L) {
        neutral = null
        lastAt = null
        centerAfter = after
        interrupt()
    }

    fun interrupt() {
        armed = false
        centerSample = null
        centerSince = null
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
        lastAt?.let { last ->
            if (pose.at <= last) return null
            if (pose.at - last > 1000) reset()
            else if (pose.at - last > 250) interrupt()
        }
        lastAt = pose.at
        val center = neutral
        if (center == null) {
            val first = centerSample
            if (abs(pose.yawDegrees) > 25f) centerSample = null
            else if (first == null || abs(pose.yawDegrees - first.yawDegrees) > 3f ||
                abs(pose.pitchDegrees - first.pitchDegrees) > 3f) centerSample = pose
            else if (pose.at - first.at >= 200) {
                neutral = HeadPose((first.yawDegrees + pose.yawDegrees) / 2f,
                    (first.pitchDegrees + pose.pitchDegrees) / 2f, pose.at)
                armed = allowSwipe
            }
            return null
        }
        if (!allowSwipe) {
            interrupt()
            return null
        }

        val x = pose.yawDegrees - center.yawDegrees
        val y = pose.pitchDegrees - center.pitchDegrees
        if (abs(x) <= 4.5f && abs(y) <= 4.5f) {
            candidate = null
            val since = centerSince ?: pose.at.also { centerSince = it }
            if (pose.at - since >= 100) armed = true
            return null
        }
        centerSince = null
        if (!armed) return null
        val direction = when {
            abs(x) >= 11f && abs(x) >= abs(y) * 1.4f -> if (x > 0) Direction.RIGHT else Direction.LEFT
            abs(y) >= 9f && abs(y) >= abs(x) * 1.4f -> if (y > 0) Direction.DOWN else Direction.UP
            else -> null
        }
        if (direction == null || direction != candidate) {
            candidate = direction
            candidateAt = pose.at
            return null
        }
        if (pose.at - candidateAt < 55) return null
        armed = false
        candidate = null
        return direction
    }
}
