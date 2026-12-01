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
    private var armed = false
    private var centerAfter = 0L

    fun reset(after: Long = 0L) {
        neutral = null
        centerAfter = after
        interrupt()
    }

    fun interrupt() {
        previous = null
        leftCenterAt = null
        armed = false
    }

    fun consume() {
        armed = false
        leftCenterAt = null
    }

    fun aim(pose: HeadPose): Point? = neutral?.let { center ->
        Point(
            .5f + (pose.yawDegrees - center.yawDegrees) / 37f,
            .5f + (pose.pitchDegrees - center.pitchDegrees) / 33f,
        )
    }

    fun update(
        pose: HeadPose,
        thresholdDegrees: Int,
        horizontal: Boolean,
        vertical: Boolean,
        allowSwipe: Boolean = true,
    ): Direction? {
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
            consume()
            return null
        }

        val x = pose.yawDegrees - center.yawDegrees
        val y = pose.pitchDegrees - center.pitchDegrees
        val threshold = thresholdDegrees.coerceIn(10, 30).toFloat()
        val inner = threshold * .36f
        if (abs(x) <= inner && abs(y) <= inner) {
            armed = true
            leftCenterAt = null
            return null
        }
        if (!armed || prior == null) return null
        val began = leftCenterAt ?: pose.at.also { leftCenterAt = it }
        if (pose.at - began > 320) {
            consume()
            return null
        }

        val previousX = prior.yawDegrees - center.yawDegrees
        val previousY = prior.pitchDegrees - center.pitchDegrees
        // A quick turn needs a dominant axis and agreement in two adjacent frames.
        return when {
            horizontal && abs(x) >= threshold && abs(x) > abs(y) * 1.3f &&
                x * previousX > 0 && abs(previousX) >= threshold * .52f ->
                if (x < 0) Direction.LEFT else Direction.RIGHT
            vertical && abs(y) >= threshold && abs(y) > abs(x) * 1.3f &&
                y * previousY > 0 && abs(previousY) >= threshold * .52f ->
                if (y < 0) Direction.UP else Direction.DOWN
            else -> null
        }
    }
}
