package com.eyecontrol

import android.graphics.Rect
import com.eyecontrol.gaze.HeadSwipe
import com.eyecontrol.gaze.Point
import com.eyecontrol.ui.Command

data class ScreenElement(val bounds: Rect, val description: String, val id: String)

class TikTokControls {
    enum class Mode { REGULAR, SWIPES, MENU_ONLY }

    data class Selection(val command: Command, val progress: Float, val ready: Boolean)

    data class Feed(val like: Rect?, val comments: Rect?, val playback: Rect?) {
        val actions get() = buildList {
            if (playback != null) add(Command.TIKTOK_PLAY)
            if (like != null) add(Command.TIKTOK_LIKE)
            if (comments != null) add(Command.TIKTOK_COMMENTS)
        }
    }

    private var armed = false
    private var centeredSince: Long? = null
    private var direction: Command? = null
    private var zoneSince = 0L
    private var lastAt: Long? = null
    private var cooldownUntil = 0L

    fun readControls(elements: List<ScreenElement>, screen: Rect): Feed {
        fun control(predicate: (String) -> Boolean): Rect? {
            return elements.filter { element ->
                element.bounds.centerX() > screen.left + screen.width() * .70f &&
                    element.bounds.centerY() in (screen.top + screen.height() / 5)..(screen.bottom - screen.height() / 10) &&
                    element.bounds.height() < screen.height() / 5 &&
                    predicate(element.description.lowercase() + " " + element.id.lowercase())
            }.minByOrNull { it.bounds.width() * it.bounds.height() }?.bounds
        }
        val comments = control { it.contains("comment") || it.contains("коммент") }
        val like = control {
            it.contains("like") || it.contains("нравит") || it.contains("лайк") || it.contains("digg")
        }
        val share = control { it.contains("share") || it.contains("поделиться") }
        val playback = elements.firstOrNull {
            val value = it.description.lowercase()
            value in listOf("play", "pause", "воспроизвести", "пауза", "приостановить")
        }?.bounds
        val center = Rect(screen.centerX(), screen.centerY(), screen.centerX() + 1, screen.centerY() + 1)
        return Feed(like, comments, playback ?: center.takeIf { comments != null && (like != null || share != null) })
    }

    fun select(point: Point, settings: EyeSettings, at: Long): Selection? {
        val last = lastAt
        if (last != null && at - last > 350) interrupt()
        lastAt = at
        if (!armed) {
            if (point.x in .20f.. .80f && point.y in .32f.. .68f) {
                val since = centeredSince ?: at.also { centeredSince = it }
                armed = at - since >= 180
            } else {
                centeredSince = null
            }
        }
        if (!armed || at < cooldownUntil) return null

        val top = settings.topZone
        val bottom = 1f - settings.bottomZone
        val previous = direction
        direction = when {
            previous == Command.NEWS_PREVIOUS && point.x in .10f.. .90f && point.y <= top + .035f -> previous
            previous == Command.NEWS_NEXT && point.x in .10f.. .90f && point.y >= bottom - .035f -> previous
            point.x !in .17f.. .83f -> null
            point.y <= top -> Command.NEWS_PREVIOUS
            point.y >= bottom -> Command.NEWS_NEXT
            else -> null
        }
        val command = direction ?: return null
        if (command != previous) zoneSince = at
        val progress = ((at - zoneSince).toFloat() / settings.videoDwellMs).coerceIn(0f, 1f)
        return Selection(command, progress, progress >= 1f)
    }

    fun consume(at: Long) {
        reset()
        cooldownUntil = at + 1_400
    }

    fun interrupt() {
        direction = null
        centeredSince = null
        lastAt = null
    }

    fun reset() {
        interrupt()
        armed = false
    }

    companion object {
        val packages = setOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")

        fun mode(packageName: String, enabled: Boolean, fullPortraitWindow: Boolean, blocked: Boolean): Mode =
            when {
                !enabled || packageName !in packages -> Mode.REGULAR
                blocked || !fullPortraitWindow -> Mode.MENU_ONLY
                else -> Mode.SWIPES
            }

        fun isPanel(description: String, id: String): Boolean {
            val resourceName = id.substringAfterLast('/').lowercase()
            return resourceName.contains("comment_panel") || resourceName.contains("comment_sheet") ||
                resourceName.contains("bottom_sheet") || description.equals("Comments", ignoreCase = true) ||
                description.equals("Комментарии", ignoreCase = true)
        }

        fun stroke(command: Command): Pair<Point, Point> = when (command) {
            Command.NEWS_NEXT -> Point(.50f, .79f) to Point(.50f, .28f)
            Command.NEWS_PREVIOUS -> Point(.50f, .28f) to Point(.50f, .79f)
            else -> error("Not a video swipe: $command")
        }

        fun videoCommand(direction: HeadSwipe.Direction): Command? = when (direction) {
            HeadSwipe.Direction.DOWN -> Command.NEWS_NEXT
            HeadSwipe.Direction.UP -> Command.NEWS_PREVIOUS
            HeadSwipe.Direction.LEFT, HeadSwipe.Direction.RIGHT -> null
        }
    }
}
