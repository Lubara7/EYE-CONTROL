package com.eyecontrol.gaze

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

data class HeadPose(val yawDegrees: Float, val at: Long) {
    companion object {
        fun fromFaceTransform(matrix: FloatArray, at: Long): HeadPose? {
            if (matrix.size != 16 || matrix.any { !it.isFinite() }) return null

            // Extract the Z-Y-X rotation from MediaPipe's column-major similarity transform.
            // Convert the face transform's yaw to the direction of a screen swipe.
            val forwardZ = matrix[10]
            val yawBase = hypot(matrix[6], forwardZ)
            if (forwardZ <= 0f || yawBase < .001f || hypot(matrix[0], matrix[1]) < .001f) return null
            fun degrees(radians: Float) = radians * (180f / PI.toFloat())
            val yaw = -degrees(atan2(matrix[2], yawBase))
            val pitch = degrees(atan2(matrix[6], forwardZ))
            val roll = degrees(atan2(matrix[1], matrix[0]))
            if (abs(yaw) > 52f || abs(pitch) > 28f || abs(roll) > 25f) return null
            return HeadPose(yaw, at)
        }
    }
}

class HeadSwipe {
    enum class Direction { LEFT, RIGHT }

    private var neutralYaw: Float? = null
    private var previousPose: HeadPose? = null
    private var heldDirection: Direction? = null
    private var needsCenter = false

    fun reset() {
        neutralYaw = null
        heldDirection = null
        interrupt()
    }

    fun interrupt() {
        previousPose = null
        needsCenter = neutralYaw != null
    }

    fun consume(direction: Direction) {
        heldDirection = direction
    }

    fun update(pose: HeadPose, thresholdDegrees: Int): Direction? {
        var previous = previousPose
        if (previous != null && pose.at <= previous.at) return null
        if (previous != null && pose.at - previous.at > 240) {
            interrupt()
            previous = null
        }
        previousPose = pose

        val neutral = neutralYaw
        if (neutral == null) {
            if (previous != null && abs(pose.yawDegrees) <= 22f &&
                abs(pose.yawDegrees - previous.yawDegrees) <= 4f
            ) {
                neutralYaw = (pose.yawDegrees + previous.yawDegrees) / 2f
            }
            return null
        }

        val threshold = thresholdDegrees.coerceIn(10, 30).toFloat()
        val delta = pose.yawDegrees - neutral
        if (abs(delta) <= threshold * .60f) {
            needsCenter = false
            heldDirection = null
        }
        if (needsCenter || previous == null || abs(delta) < threshold) return null

        val direction = if (delta < 0f) Direction.LEFT else Direction.RIGHT
        if (heldDirection == direction) return null
        val previousDelta = previous.yawDegrees - neutral
        // Accept a turn as soon as adjacent frames agree on the side of the threshold.
        if (abs(previousDelta) < threshold - 3f || delta * previousDelta <= 0f) return null
        return direction
    }
}
