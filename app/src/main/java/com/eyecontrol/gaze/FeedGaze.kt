package com.eyecontrol.gaze

/** Positions are relative to the active video window, so system bars and split windows do not shift the targets. */
class FeedGaze {
    enum class Action { PREVIOUS, NEXT }
    data class Hold(val action: Action, val progress: Float, val fire: Boolean)

    private var armed = false
    private var centerSince: Long? = null
    private var candidate: Action? = null
    private var since = 0L
    private var lastAt: Long? = null

    fun reset() {
        armed = false
        centerSince = null
        candidate = null
        lastAt = null
    }

    fun update(point: Point, at: Long, holdMs: Int): Hold? {
        lastAt?.let { last ->
            if (at <= last) return null
            if (at - last > 240) reset()
        }
        lastAt = at
        if (point.x in .22f.. .76f && point.y in .38f.. .62f) {
            val first = centerSince ?: at.also { centerSince = it }
            if (at - first >= 160) armed = true
            candidate = null
            return null
        }
        centerSince = null
        // Slightly wider exit bounds absorb jitter around a target that the user already entered.
        val action = when {
            candidate == Action.NEXT && point.x in .22f.. .76f && point.y in .72f..1f -> Action.NEXT
            candidate == Action.PREVIOUS && point.x in .22f.. .76f && point.y in 0f.. .28f -> Action.PREVIOUS
            point.x !in .27f.. .71f -> null
            point.y in .77f..1f -> Action.NEXT
            point.y in 0f.. .23f -> Action.PREVIOUS
            else -> null
        }
        if (action == null) {
            candidate = null
            return null
        }
        if (!armed) return Hold(action, 0f, false)
        if (candidate != action) {
            candidate = action
            since = at
        }
        val progress = ((at - since).toFloat() / holdMs).coerceIn(0f, 1f)
        if (progress >= 1f) {
            armed = false
            candidate = null
            return Hold(action, 1f, true)
        }
        return Hold(action, progress, false)
    }
}
