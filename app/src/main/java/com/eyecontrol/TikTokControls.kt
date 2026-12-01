package com.eyecontrol

import android.graphics.Rect
import com.eyecontrol.gaze.Point
import com.eyecontrol.ui.Command

data class ScreenElement(val bounds: Rect, val description: String, val id: String)

class TikTokControls {
    private var armed = false
    private var cooldownUntil = 0L

    data class Feed(val like: Rect?, val comments: Rect?, val playback: Rect?)

    fun read(packageName: String, elements: List<ScreenElement>, editing: Boolean, screen: Rect): Feed? {
        if (packageName !in packages || editing || screen.width() > screen.height()) return null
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
        if (comments == null || like == null && share == null) return null
        val playback = elements.firstOrNull {
            val value = it.description.lowercase()
            value in listOf("play", "pause", "воспроизвести", "пауза", "приостановить")
        }?.bounds
        return Feed(like, comments, playback)
    }

    fun zone(point: Point, settings: EyeSettings, now: Long): Command? {
        if (point.y in .30f.. .70f) armed = true
        if (!armed || now < cooldownUntil || point.x !in .21f.. .79f) return null
        return when {
            point.y < settings.topZone -> Command.NEWS_PREVIOUS
            point.y > 1f - settings.bottomZone -> Command.NEWS_NEXT
            else -> null
        }
    }

    fun inZone(point: Point, settings: EyeSettings): Boolean =
        point.x in .21f.. .79f && (point.y < settings.topZone || point.y > 1f - settings.bottomZone)

    fun consume(now: Long) {
        armed = false
        cooldownUntil = now + 1_500
    }

    fun reset() {
        armed = false
    }

    companion object {
        val packages = setOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")
    }
}
