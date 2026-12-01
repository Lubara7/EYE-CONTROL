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
            // Negate camera yaw because the user's right is image-left in unmirrored frames.
            val forwardZ = matrix[10]
            val yawBase = hypot(matrix[6], forwardZ)
            if (forwardZ <= 0f || yawBase < .001f || hypot(matrix[0], matrix[1]) < .001f) return null
            fun degrees(radians: Float) = radians * (180f / PI.toFloat())
            val yaw = degrees(atan2(matrix[2], yawBase))
            val pitch = degrees(atan2(matrix[6], forwardZ))
            val roll = degrees(atan2(matrix[1], matrix[0]))
            if (abs(yaw) > 52f || abs(pitch) > 28f || abs(roll) > 25f) return null
            return HeadPose(yaw, at)
        }
    }
}

class HeadSwipe {
    enum class Direction { LEFT, RIGHT }

    data class Turn(val direction: Direction, val progress: Float, val ready: Boolean)

    private var neutralYaw: Float? = null
    private var neutralStartYaw = 0f
    private var centeredSince: Long? = null
    private var lastAt: Long? = null
    private var smoothedYaw: Float? = null
    private var armed = false
    private var candidate: Direction? = null
    private var turnSince = 0L
    private var cooldownUntil = 0L

    fun reset() {
        neutralYaw = null
        cooldownUntil = 0
        interrupt()
    }

    fun interrupt() {
        centeredSince = null
        lastAt = null
        smoothedYaw = null
        candidate = null
        armed = false
    }

    fun consume(at: Long) {
        armed = false
        centeredSince = null
        candidate = null
        cooldownUntil = at + 650
    }

    fun update(pose: HeadPose, thresholdDegrees: Int): Turn? {
        val at = pose.at
        val last = lastAt
        if (last != null && at <= last) return null
        if (last != null && at - last > 240) interrupt()
        lastAt = at
        val yaw = smoothedYaw?.let { it + .55f * (pose.yawDegrees - it) } ?: pose.yawDegrees
        smoothedYaw = yaw
        val neutral = neutralYaw
        if (neutral == null) {
            if (abs(yaw) > 16f || abs(pose.yawDegrees) > 16f) {
                centeredSince = null
                return null
            }
            val since = centeredSince
            if (since == null || abs(yaw - neutralStartYaw) > 4f) {
                centeredSince = at
                neutralStartYaw = yaw
            } else if (at - since >= 350) {
                neutralYaw = yaw
                armed = true
            }
            return null
        }

        val delta = yaw - neutral
        val rawDelta = pose.yawDegrees - neutral
        val magnitude = abs(delta)
        if (magnitude <= 6f && abs(rawDelta) <= 7f) {
            val since = centeredSince ?: at.also { centeredSince = it }
            if (at - since >= 180 && at >= cooldownUntil) armed = true
            candidate = null
            return null
        }
        centeredSince = null

        val direction = if (delta < 0f) Direction.LEFT else Direction.RIGHT
        val enter = thresholdDegrees.coerceIn(12, 30).toFloat()
        val exit = enter - 4f
        if (magnitude < exit || abs(rawDelta) < exit || delta * rawDelta <= 0f) {
            candidate = null
            return null
        }
        // Keep gaze actions suspended while a turn is underway or held after a swipe.
        if (!armed || at < cooldownUntil) return Turn(direction, 0f, false)
        if (candidate != direction) {
            candidate = null
            if (magnitude < enter) return Turn(direction, 0f, false)
            candidate = direction
            turnSince = at
        }
        val progress = ((at - turnSince) / 260f).coerceIn(0f, 1f)
        return Turn(direction, progress, progress >= 1f)
    }
}
