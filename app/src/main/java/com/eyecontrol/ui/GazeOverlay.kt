package com.eyecontrol.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import com.eyecontrol.ControlMode
import com.eyecontrol.EyeRuntime
import com.eyecontrol.R
import com.eyecontrol.gaze.HeadSwipe
import com.eyecontrol.gaze.Point
import com.eyecontrol.gaze.Signal
import kotlin.math.min

enum class Command(val label: Int, val glyph: String) {
    MENU(R.string.menu, "⋯"),
    BACK(R.string.back, "‹"),
    HOME(R.string.home, "⌂"),
    LEFT(R.string.swipe_left, "←"),
    RIGHT(R.string.swipe_right, "→"),
    PAUSE(R.string.pause, "Ⅱ"),
    RESUME(R.string.resume, "▷"),
    CALIBRATE(R.string.calibration, "◎"),
    CENTER_HEAD(R.string.recenter_head, "◎"),
    STOP(R.string.stop, "■"),
    CLOSE(R.string.close, "×"),
    NEWS_NEXT(R.string.next_video, "↓"),
    NEWS_PREVIOUS(R.string.previous_video, "↑"),
    SCROLL_UP(R.string.scroll_up, "↑"),
    SCROLL_DOWN(R.string.scroll_down, "↓");

    companion object {
        fun fromHead(direction: HeadSwipe.Direction): Command = when (direction) {
            HeadSwipe.Direction.LEFT -> LEFT
            HeadSwipe.Direction.RIGHT -> RIGHT
            HeadSwipe.Direction.UP -> SCROLL_UP
            HeadSwipe.Direction.DOWN -> SCROLL_DOWN
        }
    }

    fun stroke(center: Point): Pair<Point, Point> {
        val x = center.x.coerceIn(.20f, .80f)
        val y = center.y.coerceIn(.20f, .80f)
        return when (this) {
            LEFT -> Point(.79f, y) to Point(.21f, y)
            RIGHT -> Point(.21f, y) to Point(.79f, y)
            SCROLL_UP, NEWS_PREVIOUS -> Point(x, .28f) to Point(x, .79f)
            SCROLL_DOWN, NEWS_NEXT -> Point(x, .79f) to Point(x, .28f)
            else -> error("No swipe for $this")
        }
    }
}

data class CalibrationDrawing(
    val point: Point,
    val index: Int,
    val total: Int,
    val progress: Float,
    val signal: Signal,
)

@SuppressLint("ViewConstructor") // Created by the Accessibility service with its cancel action.
class GazeOverlay(context: Context, private val cancelCalibration: () -> Unit) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val drawRect = RectF()
    private val dp = resources.displayMetrics.density
    private var cursor: Point? = null
    private var progress = 0f
    private var previous: Point? = null
    private var drawn: Point? = null
    private var movedAt = 0L
    private var frameMs = 45f
    private var opacityFrom = 1f
    private var opacityTo = 1f
    private var opacityAt = 0L
    private var highlight: Rect? = null
    private var focusedCommand: Command? = null
    private var headArrow: String? = null
    private var headArrowUntil = 0L
    private var targetMovedAt = 0L
    private var priorTarget: Point? = null
    var calibration: CalibrationDrawing? = null
        set(value) {
            if (value?.index != field?.index) {
                priorTarget = field?.point
                targetMovedAt = SystemClock.elapsedRealtime()
            }
            field = value
            postInvalidateOnAnimation()
        }
    var menuOpen = false
        set(value) {
            field = value
            postInvalidateOnAnimation()
        }

    private val paused get() = EyeRuntime.status.value.paused
    var videoControls = false
        set(value) {
            if (field != value) {
                field = value
                postInvalidateOnAnimation()
            }
        }

    fun render(
        point: Point?, fill: Float = 0f, target: Rect? = null, command: Command? = null,
        fps: Int = 0, dimPointer: Boolean = false,
    ) {
        val now = SystemClock.elapsedRealtime()
        val targetOpacity = if (dimPointer) .22f else 1f
        if (targetOpacity != opacityTo) {
            opacityFrom = pointerOpacity(now)
            opacityTo = targetOpacity
            opacityAt = now
        }
        if (point != cursor) {
            previous = drawn
            movedAt = now
        }
        cursor = point
        progress = fill
        highlight = target
        focusedCommand = command
        frameMs = if (fps > 0) (1000f / fps).coerceIn(24f, 90f) else 55f
        postInvalidateOnAnimation()
    }

    private fun pointerOpacity(now: Long): Float {
        val fraction = ((now - opacityAt) / 115f).coerceIn(0f, 1f)
        if (fraction >= 1f) return opacityTo
        return opacityFrom + (opacityTo - opacityFrom) * fraction
    }

    fun showHeadSwipe(direction: HeadSwipe.Direction, now: Long) {
        headArrow = direction.glyph
        headArrowUntil = now + 550
        postInvalidateOnAnimation()
        postInvalidateDelayed(550)
    }

    private fun bounds(): RectF {
        val windowInsets = rootWindowInsets
        if (windowInsets != null && Build.VERSION.SDK_INT >= 30) {
            val inset = windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
            )
            return RectF(inset.left + 10 * dp, inset.top + 10 * dp,
                width - inset.right - 10 * dp, height - inset.bottom - 10 * dp)
        }
        @Suppress("DEPRECATION")
        return RectF(
            (windowInsets?.stableInsetLeft ?: 0) + 10 * dp,
            (windowInsets?.stableInsetTop ?: 0) + 10 * dp,
            width - (windowInsets?.stableInsetRight ?: 0) - 10 * dp,
            height - (windowInsets?.stableInsetBottom ?: 0) - 10 * dp,
        )
    }

    fun buttons(): List<Pair<Command, RectF>> {
        if (width <= 0 || height <= 0 || calibration != null || EyeRuntime.settings.value.swipeOnly) return emptyList()
        val area = bounds()
        if (!menuOpen || paused) {
            val actions = when {
                paused -> listOf(Command.RESUME)
                videoControls -> listOf(Command.NEWS_PREVIOUS, Command.MENU, Command.NEWS_NEXT)
                else -> listOf(Command.MENU)
            }
            val slot = 48 * dp
            val left = area.left + 12 * dp
            val top = area.centerY() - slot * actions.size / 2
            return actions.mapIndexed { i, action ->
                val y = top + slot * i
                action to RectF(left, y, left + 52 * dp, y + slot)
            }
        }
        val center = if (EyeRuntime.settings.value.mode == ControlMode.HEAD) Command.CENTER_HEAD else Command.CALIBRATE
        val actions = listOf(Command.BACK, Command.HOME, Command.SCROLL_UP, Command.SCROLL_DOWN,
            Command.PAUSE, center, Command.STOP, Command.CLOSE)
        val columns = if (area.width() / dp < 320) 3 else 4
        val rows = (actions.size + columns - 1) / columns
        val panelWidth = min(420 * dp, area.width())
        val slotWidth = panelWidth / columns
        val slotHeight = min(62 * dp, (area.height() - 12 * dp) / rows)
        val left = area.centerX() - panelWidth / 2
        val top = area.centerY() - slotHeight * rows / 2
        return actions.mapIndexed { i, action ->
            val x = left + i % columns * slotWidth
            val y = top + i / columns * slotHeight
            action to RectF(x, y, x + slotWidth, y + slotHeight)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val accent = EyeRuntime.accentColor
        calibration?.let {
            drawCalibration(canvas, it, accent)
            return
        }
        if (EyeRuntime.settings.value.swipeOnly) {
            val arrow = headArrow
            if (arrow != null && !paused && SystemClock.elapsedRealtime() < headArrowUntil) {
                val area = bounds()
                val x = area.centerX()
                val y = area.top + 32 * dp
                drawRect.set(x - 25 * dp, y - 22 * dp, x + 25 * dp, y + 22 * dp)
                glass(canvas, drawRect, 22 * dp, 0xEB22344E.toInt())
                text(canvas, arrow, x, y, 28 * dp, 42 * dp)
            }
            return
        }
        val buttons = buttons()
        if (menuOpen && !paused && buttons.isNotEmpty()) {
            val panel = drawRect.apply { set(buttons.first().second) }
            buttons.forEach { panel.union(it.second) }
            glass(canvas, panel, 24 * dp, 0xEE151F34.toInt())
        }
        for ((command, rect) in buttons) {
            val bulb = drawRect.apply {
                set(rect)
                inset(3 * dp, 3 * dp)
            }
            val focused = command == focusedCommand
            glass(canvas, bulb, if (menuOpen && !paused) 20 * dp else 23 * dp,
                if (focused) 0xED345985.toInt() else 0xDB22344E.toInt())
            if (menuOpen && !paused) {
                text(canvas, command.glyph, rect.centerX(), rect.centerY() - 7 * dp, 20 * dp, bulb.width())
                text(canvas, context.getString(command.label), rect.centerX(), rect.centerY() + 14 * dp,
                    11 * dp, bulb.width() - 6 * dp)
            } else {
                text(canvas, command.glyph, rect.centerX(), rect.centerY(),
                    25 * dp, bulb.width())
            }
        }

        highlight?.let { bounds ->
            val border = drawRect.apply { set(bounds) }
            rounded(canvas, border, 9 * dp, (accent and 0x00FFFFFF) or 0x29000000)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 4 * dp
            paint.color = 0xD0142033.toInt()
            canvas.drawRoundRect(border, 9 * dp, 9 * dp, paint)
            paint.strokeWidth = 2 * dp
            paint.color = accent
            canvas.drawRoundRect(border, 9 * dp, 9 * dp, paint)
            paint.style = Paint.Style.FILL
        }
        val point = cursor ?: run { drawn = null; return }
        val now = SystemClock.elapsedRealtime()
        val fraction = ((now - movedAt) / frameMs).coerceIn(0f, 1f)
        val position = previous?.lerp(point, fraction) ?: point
        drawn = position
        val opacity = pointerOpacity(now)
        if (fraction < 1f || opacity != opacityTo) postInvalidateOnAnimation()
        val fullRadius = EyeRuntime.settings.value.cursorDp * dp / 2
        val radius = if (highlight != null && progress <= 0f) fullRadius * .72f else fullRadius
        circle(canvas, position.x, position.y, radius + 2 * dp, fade(0x9E111C35.toInt(), opacity))
        circle(canvas, position.x, position.y, radius, fade(0x6C213A5F, opacity))
        paint.color = fade(accent, opacity)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2 * dp
        canvas.drawCircle(position.x, position.y, radius - dp, paint)
        paint.style = Paint.Style.FILL
        val arrow = focusedCommand?.takeIf { it == Command.NEWS_NEXT || it == Command.NEWS_PREVIOUS }?.glyph
        if (progress > 0f) {
            val fill = drawRect.apply {
                set(position.x - radius, position.y - radius, position.x + radius, position.y + radius)
            }
            paint.color = fade(Color.WHITE, opacity)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3 * dp
            paint.strokeCap = Paint.Cap.ROUND
            canvas.drawArc(fill, -90f, 360f * progress, false, paint)
            paint.strokeCap = Paint.Cap.BUTT
            paint.style = Paint.Style.FILL
        }
        if (arrow != null) {
            text(canvas, arrow, position.x, position.y, radius * 1.25f, radius * 1.6f)
        } else {
            circle(canvas, position.x, position.y, 2.4f * dp, fade(Color.WHITE, opacity))
        }
    }

    private fun cancelBounds(): RectF {
        val area = bounds()
        return RectF(area.right - 91 * dp, area.bottom - 34 * dp, area.right, area.bottom)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (calibration == null) return false
        if (event.action == MotionEvent.ACTION_UP && cancelBounds().contains(event.x, event.y)) {
            performClick()
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        if (calibration == null) return false
        cancelCalibration()
        return true
    }

    private fun drawCalibration(canvas: Canvas, state: CalibrationDrawing, accent: Int) {
        canvas.drawColor(0xF5122039.toInt())
        val area = bounds()
        text(canvas, context.getString(R.string.calibration), area.centerX(), area.top + 14 * dp,
            20 * dp, area.width())
        val signal = when (state.signal) {
            Signal.GOOD, Signal.BLINK, Signal.WAITING -> R.string.follow_dot
            Signal.NO_FACE -> R.string.signal_face
            Signal.LIGHT -> R.string.signal_light
            Signal.DISTANCE -> R.string.signal_distance
            Signal.ANGLE -> R.string.signal_angle
        }
        text(canvas, context.getString(signal), area.centerX(), area.bottom - 42 * dp, 14 * dp, area.width())
        text(canvas, context.getString(R.string.calibration_count, state.index + 1, state.total),
            area.left + 64 * dp, area.bottom - 16 * dp, 13 * dp, 124 * dp)
        val stop = cancelBounds()
        rounded(canvas, stop, 17 * dp, 0x8443659A.toInt())
        text(canvas, context.getString(R.string.cancel), stop.centerX(), stop.centerY(),
            13 * dp, stop.width() - 12 * dp)
        val t = ((SystemClock.elapsedRealtime() - targetMovedAt) / 360f).coerceIn(0f, 1f)
        val ease = 1f - (1f - t) * (1f - t) * (1f - t)
        val position = priorTarget?.lerp(state.point, ease) ?: state.point
        val x = position.x * width
        val y = position.y * height
        circle(canvas, x, y, 24 * dp, 0x4D6CA9FF)
        circle(canvas, x, y, 10 * dp, accent)
        paint.color = Color.WHITE
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3 * dp
        canvas.drawArc(x - 20 * dp, y - 20 * dp, x + 20 * dp, y + 20 * dp, -90f,
            state.progress * 360f, false, paint)
        paint.style = Paint.Style.FILL
        if (t < 1f) postInvalidateOnAnimation()
    }

    private fun circle(canvas: Canvas, x: Float, y: Float, radius: Float, color: Int) {
        paint.color = color
        canvas.drawCircle(x, y, radius, paint)
    }

    private fun fade(color: Int, opacity: Float): Int =
        (color and 0x00FFFFFF) or ((Color.alpha(color) * opacity).toInt() shl 24)

    private fun glass(canvas: Canvas, rect: RectF, radius: Float, color: Int) {
        rounded(canvas, rect, radius, color)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp
        paint.color = 0x58EEF5FF
        canvas.drawRoundRect(rect, radius, radius, paint)
        paint.style = Paint.Style.FILL
    }

    private fun rounded(canvas: Canvas, rect: RectF, radius: Float, color: Int) {
        paint.color = color
        canvas.drawRoundRect(rect, radius, radius, paint)
    }

    private fun text(canvas: Canvas, value: String, x: Float, y: Float, size: Float, maxWidth: Float) {
        paint.color = Color.WHITE
        paint.textSize = size
        paint.textAlign = Paint.Align.CENTER
        val measured = paint.measureText(value)
        if (maxWidth > 0 && measured > maxWidth) paint.textSize *= maxWidth / measured
        canvas.drawText(value, x, y - (paint.ascent() + paint.descent()) / 2, paint)
    }
}
