package com.eyecontrol

import com.eyecontrol.gaze.HeadSwipe
import com.eyecontrol.gaze.Point
import com.eyecontrol.ui.Command

object TikTokControls {
    enum class Mode { REGULAR, SWIPES, BLOCKED }

    val packages = setOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")

    fun mode(packageName: String, fullPortraitWindow: Boolean, blocked: Boolean): Mode =
        when {
            packageName !in packages -> Mode.REGULAR
            blocked || !fullPortraitWindow -> Mode.BLOCKED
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
