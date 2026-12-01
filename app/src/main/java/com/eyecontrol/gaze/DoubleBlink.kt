package com.eyecontrol.gaze

data class EyeOpenness(val left: Float, val right: Float, val at: Long)

class DoubleBlink {
    private var leftOpen = .19f
    private var rightOpen = .19f
    private var lastOpen: Long? = null
    private var lastReading: Long? = null
    private var closedAt: Long? = null
    private var firstOpenedAt: Long? = null
    private var blockedUntilOpen = false

    val pending get() = closedAt != null || firstOpenedAt != null
    val closed get() = closedAt != null || blockedUntilOpen

    fun interrupt() {
        lastOpen = null
        lastReading = null
        closedAt = null
        firstOpenedAt = null
        blockedUntilOpen = false
    }

    fun update(eyes: EyeOpenness): Boolean {
        val at = eyes.at
        val prior = lastReading
        if (prior != null && at <= prior) return false
        if (prior != null && at - prior > 270) interrupt()
        lastReading = at
        if (firstOpenedAt?.let { at - it > 520 && closedAt == null } == true) firstOpenedAt = null

        val closed = eyes.left <= closureThreshold(leftOpen) && eyes.right <= closureThreshold(rightOpen)
        val open = eyes.left >= reopenThreshold(leftOpen) && eyes.right >= reopenThreshold(rightOpen)
        val started = closedAt
        if (started != null && at - started > 330) {
            closedAt = null
            firstOpenedAt = null
            blockedUntilOpen = true
        }
        if (open) {
            leftOpen += (eyes.left.coerceAtMost(.44f) - leftOpen) * .07f
            rightOpen += (eyes.right.coerceAtMost(.44f) - rightOpen) * .07f
            lastOpen = at
            if (blockedUntilOpen) {
                blockedUntilOpen = false
                return false
            }
            val reopening = closedAt ?: return false
            closedAt = null
            if (at - reopening < 50) return false
            val first = firstOpenedAt
            if (first != null && reopening - first in 50L..520L) {
                firstOpenedAt = null
                return true
            }
            firstOpenedAt = at
        } else if (closed && !blockedUntilOpen && closedAt == null &&
            lastOpen?.let { at - it <= 200 } == true
        ) {
            closedAt = at
        }
        return false
    }

    private fun closureThreshold(open: Float) = (open * .57f).coerceIn(.085f, .145f)
    private fun reopenThreshold(open: Float) = (open * .72f).coerceIn(.12f, .18f)
}
