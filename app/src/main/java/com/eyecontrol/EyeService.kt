package com.eyecontrol

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.eyecontrol.gaze.Calibration
import com.eyecontrol.gaze.DwellGate
import com.eyecontrol.gaze.GazeFilter
import com.eyecontrol.gaze.GazeProfile
import com.eyecontrol.gaze.Point
import com.eyecontrol.gaze.Reading
import com.eyecontrol.gaze.Signal
import com.eyecontrol.ui.CalibrationDrawing
import com.eyecontrol.ui.Command
import com.eyecontrol.ui.GazeOverlay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.min
import kotlin.math.roundToInt

class EyeService : AccessibilityService() {
    private val lifecycle = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var manager: WindowManager
    private lateinit var keyguard: KeyguardManager
    private var overlay: GazeOverlay? = null
    private val filter = GazeFilter()
    private val dwell = DwellGate()
    private val tiktok = TikTokControls()
    private var feed: TikTokControls.Feed? = null
    private var currentPackage = ""
    private var elements = emptyList<ScreenElement>()
    private var scannedAt = 0L
    private var profileKey = ""
    private var profile: GazeProfile? = null
    private var calibration: Calibration? = null
    private var movedAt = 0L
    private var browsingSince = 0L
    private var nextAction = 0L
    private var gestureInProgress = false
    private var restoreModeUntil = 0L
    private var pendingCalibration = false
    private var connectionReady = false
    private val offset = IntArray(2)

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (connectionReady) return
        connectionReady = true
        EyeRuntime.initialize(this)
        manager = getSystemService(WindowManager::class.java)
        keyguard = getSystemService(KeyguardManager::class.java)
        EyeRuntime.requestCalibration = {
            pendingCalibration = true
            if (EyeRuntime.status.value.camera == CameraPhase.ACTIVE) startCalibration()
        }
        EyeRuntime.cancelCalibration = { endCalibration(CalibrationStatus.IDLE) }
        EyeRuntime.emergencyStop = ::stopTracking
        EyeRuntime.status.update { it.copy(connected = true) }
        lifecycle.launch {
            EyeRuntime.readings.collect(::onReading)
        }
        lifecycle.launch {
            EyeRuntime.status.collect { state ->
                if (!CameraTrackingService.active(state.camera)) {
                    removeOverlay()
                    pendingCalibration = false
                    endCalibration(CalibrationStatus.IDLE)
                    if (state.paused) EyeRuntime.pause(false)
                } else if (state.camera == CameraPhase.ACTIVE && !keyguard.isKeyguardLocked) {
                    ensureOverlay()
                    if (pendingCalibration && overlay?.isLaidOut == true) {
                        pendingCalibration = false
                        startCalibration()
                    }
                } else {
                    overlay?.render(null)
                }
            }
        }
        lifecycle.launch {
            while (true) {
                delay(275)
                val now = SystemClock.elapsedRealtime()
                if (calibration?.expired(now) == true) endCalibration(CalibrationStatus.TIMED_OUT)
                if (keyguard.isKeyguardLocked) removeOverlay()
                val sampleAt = EyeRuntime.readings.value.sample?.at ?: 0L
                if (now - sampleAt > 450) overlay?.render(null)
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (!connectionReady || event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.packageName?.toString() != packageName
        ) {
            scannedAt = 0
            dwell.clear()
        }
    }

    override fun onInterrupt() {
        if (connectionReady) stopTracking()
    }

    private fun stopTracking() {
        endCalibration(CalibrationStatus.IDLE)
        pendingCalibration = false
        stopService(Intent(this, CameraTrackingService::class.java))
        EyeRuntime.status.update { it.copy(camera = CameraPhase.OFF) }
        removeOverlay()
        EyeRuntime.pause(false)
    }

    override fun onDestroy() {
        if (connectionReady) {
            stopTracking()
            EyeRuntime.requestCalibration = null
            EyeRuntime.cancelCalibration = null
            EyeRuntime.emergencyStop = null
            EyeRuntime.status.update { it.copy(connected = false, calibrated = false) }
        }
        lifecycle.cancel()
        super.onDestroy()
    }

    private fun ensureOverlay(): GazeOverlay? {
        overlay?.let { return it }
        val view = GazeOverlay(this) { endCalibration(CalibrationStatus.IDLE) }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
        }
        return try {
            manager.addView(view, params)
            overlay = view
            view
        } catch (e: RuntimeException) {
            Log.w(TAG, "Overlay unavailable", e)
            EyeRuntime.status.update { it.copy(feedback = ActionFeedback.BLOCKED) }
            null
        }
    }

    private fun removeOverlay() {
        overlay?.let { view ->
            if (view.isAttachedToWindow) manager.removeViewImmediate(view)
        }
        overlay = null
        profileKey = ""
        profile = null
        filter.reset()
        dwell.clear()
        tiktok.reset()
        updateFeed(null)
    }

    private fun layoutKey(view: GazeOverlay): String {
        val display = view.display ?: return ""
        return "${display.rotation}-${view.width}x${view.height}"
    }

    private fun startCalibration() {
        val view = overlay?.takeIf { it.isLaidOut } ?: return
        pendingCalibration = false
        val session = Calibration(SystemClock.elapsedRealtime())
        calibration = session
        view.menuOpen = false
        view.calibration = CalibrationDrawing(session.points.first(), 0, session.points.size, 0f, Signal.WAITING)
        setCalibrationTouchable(view, true)
        filter.reset()
        dwell.clear()
        tiktok.reset()
        EyeRuntime.status.update { it.copy(calibration = CalibrationStatus.RUNNING) }
    }

    private fun endCalibration(result: CalibrationStatus) {
        if (calibration == null) return
        calibration = null
        overlay?.let {
            it.calibration = null
            setCalibrationTouchable(it, false)
        }
        filter.reset()
        dwell.clear()
        movedAt = 0L
        if (result != CalibrationStatus.SAVED) {
            restoreModeUntil = SystemClock.elapsedRealtime() + 15_000
        }
        EyeRuntime.status.update { it.copy(calibration = result) }
    }

    private fun setCalibrationTouchable(view: GazeOverlay, touchable: Boolean) {
        if (!view.isAttachedToWindow) return
        val params = view.layoutParams as WindowManager.LayoutParams
        val flag = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        params.flags = if (touchable) params.flags and flag.inv() else params.flags or flag
        manager.updateViewLayout(view, params)
    }

    private fun onReading(reading: Reading) {
        val status = EyeRuntime.status.value
        if (status.camera != CameraPhase.ACTIVE || keyguard.isKeyguardLocked) return
        val view = overlay?.takeIf { it.width > 0 && it.height > 0 } ?: return
        val now = SystemClock.elapsedRealtime()
        val key = layoutKey(view)
        if (key != profileKey) {
            profileKey = key
            val restartCalibration = calibration != null || pendingCalibration
            endCalibration(CalibrationStatus.IDLE)
            profile = EyeRuntime.loadProfile(key)
            EyeRuntime.status.update { it.copy(calibrated = profile != null) }
            filter.reset()
            dwell.clear()
            browsingSince = now
            restoreModeUntil = now + 500
            pendingCalibration = restartCalibration || (profile == null && EyeRuntime.settings.value.autoCalibrate)
        }
        if (pendingCalibration) startCalibration()
        val sample = reading.sample
        calibration?.let { session ->
            if (sample != null) session.sample(sample)
            if (session.complete) {
                val fit = session.fit()
                if (fit == null) {
                    endCalibration(CalibrationStatus.INVALID)
                } else {
                    profile = fit
                    EyeRuntime.saveProfile(profileKey, fit)
                    EyeRuntime.status.update { it.copy(calibrated = true) }
                    endCalibration(CalibrationStatus.SAVED)
                    nextAction = now + 650
                }
            } else {
                view.calibration = CalibrationDrawing(session.points[session.index], session.index,
                    session.points.size, session.progress, reading.signal)
            }
            return
        }
        if (sample == null || now - sample.at > 330) {
            if (reading.signal != Signal.BLINK) {
                view.render(null)
                movedAt = 0
            } else {
                view.render(lastCursor)
            }
            dwell.interrupt()
            return
        }
        val map = profile ?: return
        val settings = EyeRuntime.settings.value
        if (!status.paused && settings.autoCalibrate && now > restoreModeUntil) {
            if (map.moved(sample)) {
                if (movedAt == 0L) movedAt = now
                if (now - movedAt > 3_200 && now - browsingSince > 1_000) {
                    startCalibration()
                    return
                }
                dwell.interrupt()
                view.render(null)
                return
            }
            movedAt = 0
        }
        val raw = map.locate(sample)
        val scaled = Point(
            (.5f + (raw.x - .5f) * settings.sensitivity).coerceIn(0f, 1f),
            (.5f + (raw.y - .5f) * settings.sensitivity).coerceIn(0f, 1f),
        )
        val tracked = filter.update(scaled, sample.at, settings.smoothing)
        val pixel = Point(tracked.x * (view.width - 1), tracked.y * (view.height - 1))
        lastCursor = pixel
        view.getLocationOnScreen(offset)
        val screen = Rect(offset[0], offset[1], offset[0] + view.width, offset[1] + view.height)
        if (now - scannedAt >= 250) scan(screen)
        val button = view.buttons().firstOrNull { it.second.contains(pixel.x, pixel.y) }
        val command = button?.first ?: when {
            view.menuOpen || status.paused -> null
            feed != null && settings.tiktok -> tiktok.zone(tracked, settings, now)
            settings.edgeScroll && settings.dwell && tracked.x in .20f.. .80f -> when {
                tracked.y < .10f -> Command.SCROLL_UP
                tracked.y > .90f -> Command.SCROLL_DOWN
                else -> null
            }
            else -> null
        }
        val protectedVideoEdge = feed != null && settings.tiktok && tiktok.inZone(tracked, settings)
        if (command == null && (status.paused || view.menuOpen || !settings.dwell || protectedVideoEdge)) {
            dwell.clear()
            view.render(pixel, fps = reading.fps)
            return
        }
        val absolute = Point(pixel.x + offset[0], pixel.y + offset[1])
        val selected = if (command == null && settings.snap) snap(absolute, view.width) else null
        val displayed = selected?.let { Point(it.centerX().toFloat() - offset[0], it.centerY().toFloat() - offset[1]) }
            ?: pixel
        val focusMark = selected?.let { Rect(it).apply { offset(-this@EyeService.offset[0], -this@EyeService.offset[1]) } }
        if (gestureInProgress || now < nextAction || currentPackage.isEmpty()) {
            view.render(displayed, target = focusMark, command = command, fps = reading.fps)
            return
        }
        val target = command ?: selected ?: PointTarget
        val focus = button?.second?.let { Point(it.centerX(), it.centerY()) } ?: displayed
        val threshold = if (command == Command.NEWS_NEXT || command == Command.NEWS_PREVIOUS) {
            settings.videoDwellMs
        } else settings.dwellMs
        val result = dwell.update(target, focus, sample.at, threshold,
            min(view.width, view.height) * if (command == null) .035f else .08f)
        view.render(displayed, result.progress, focusMark, command, reading.fps)
        if (result.fire) {
            if (command != null) execute(command, absolute, screen, now)
            else tap(selected?.let { Point(it.exactCenterX(), it.exactCenterY()) } ?: absolute)
        }
    }

    private var lastCursor: Point? = null

    private fun scan(screen: Rect) {
        scannedAt = SystemClock.elapsedRealtime()
        val root = rootInActiveWindow
        val nextPackage = root?.packageName?.toString().orEmpty()
        if (nextPackage != currentPackage) {
            currentPackage = nextPackage
            browsingSince = scannedAt
            dwell.clear()
            tiktok.reset()
            updateFeed(null)
        }
        if (root == null) {
            elements = emptyList()
            return
        }
        val includeSemantics = EyeRuntime.settings.value.tiktok && currentPackage in TikTokControls.packages
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        val visible = mutableListOf<ScreenElement>()
        var editing = false
        var processed = 0
        queue.add(root)
        while (queue.isNotEmpty() && processed++ < 250) {
            val node = queue.removeFirst()
            if (node.isVisibleToUser) {
                if (includeSemantics && node.isEditable) editing = true
                if (node.isEnabled && (node.isClickable || includeSemantics)) {
                    val bounds = Rect()
                    node.getBoundsInScreen(bounds)
                    if (!bounds.isEmpty && bounds.intersect(screen)) {
                        val description = if (includeSemantics) {
                            node.contentDescription?.toString() ?: node.text?.toString().orEmpty()
                        } else ""
                        val id = if (includeSemantics) node.viewIdResourceName.orEmpty() else ""
                        if (node.isClickable) visible.add(ScreenElement(bounds, description, id))
                    }
                }
                for (i in 0 until min(node.childCount, 75)) {
                    node.getChild(i)?.let(queue::addLast)
                }
            }
            @Suppress("DEPRECATION")
            node.recycle()
        }
        @Suppress("DEPRECATION")
        queue.forEach { it.recycle() }
        elements = visible
        updateFeed(if (includeSemantics) tiktok.read(currentPackage, visible, editing, screen) else null)
    }

    private fun updateFeed(value: TikTokControls.Feed?) {
        if (value == null && feed != null) tiktok.reset()
        feed = value
        val detected = value != null
        if (EyeRuntime.status.value.tiktokFeed != detected) {
            EyeRuntime.status.update { it.copy(tiktokFeed = detected) }
            overlay?.postInvalidateOnAnimation()
        }
    }

    private fun snap(point: Point, displayWidth: Int): Rect? {
        val threshold = displayWidth * .032f
        return elements.asSequence().map { it.bounds }
            .filter { it.width() < displayWidth * .89f && it.height() < displayWidth * .55f }
            .map { bounds ->
                val nearest = Point(point.x.coerceIn(bounds.left.toFloat(), bounds.right.toFloat()),
                    point.y.coerceIn(bounds.top.toFloat(), bounds.bottom.toFloat()))
                bounds to point.distance(nearest)
            }
            .filter { it.second < threshold }
            .minByOrNull { (bounds, distance) -> distance * 10 + Point(bounds.exactCenterX(), bounds.exactCenterY()).distance(point) }
            ?.first
    }

    private fun execute(command: Command, point: Point, screen: Rect, now: Long) {
        val view = overlay ?: return
        nextAction = now + 420
        if (EyeRuntime.settings.value.haptics) {
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }
        when (command) {
            Command.MENU -> { view.menuOpen = true; dwell.clear() }
            Command.CLOSE -> { view.menuOpen = false; dwell.clear() }
            Command.PAUSE, Command.RESUME -> {
                EyeRuntime.pause(command == Command.PAUSE)
                tiktok.reset()
                view.menuOpen = false
                dwell.clear()
            }
            Command.STOP -> stopTracking()
            Command.CALIBRATE -> startCalibration()
            Command.BACK, Command.HOME, Command.RECENTS -> {
                view.menuOpen = false
                dwell.clear()
                val action = when (command) {
                    Command.BACK -> GLOBAL_ACTION_BACK
                    Command.HOME -> GLOBAL_ACTION_HOME
                    else -> GLOBAL_ACTION_RECENTS
                }
                report(if (performGlobalAction(action)) ActionFeedback.NONE else ActionFeedback.BLOCKED)
            }
            Command.TIKTOK_PLAY, Command.TIKTOK_LIKE, Command.TIKTOK_COMMENTS -> {
                view.menuOpen = false
                dwell.clear()
                scan(screen)
                val detected = feed
                if (detected == null) {
                    report(ActionFeedback.UNAVAILABLE)
                    return
                }
                val target = when (command) {
                    Command.TIKTOK_LIKE -> detected.like
                    Command.TIKTOK_COMMENTS -> detected.comments
                    else -> detected.playback ?: Rect(screen.centerX(), screen.centerY(),
                        screen.centerX() + 1, screen.centerY() + 1)
                }
                if (target == null) report(ActionFeedback.UNAVAILABLE)
                else tap(Point(target.exactCenterX(), target.exactCenterY()))
            }
            else -> {
                val video = command == Command.NEWS_NEXT || command == Command.NEWS_PREVIOUS
                if (video) {
                    scan(screen)
                    if (feed == null) return
                    tiktok.consume(now)
                }
                if (view.menuOpen) {
                    view.menuOpen = false
                    dwell.clear()
                }
                swipe(command, point, screen)
            }
        }
    }

    private fun tap(point: Point) {
        send(point, point, 55)
    }

    private fun swipe(command: Command, point: Point, screen: Rect) {
        fun x(fraction: Float) = screen.left + fraction * screen.width()
        fun y(fraction: Float) = screen.top + fraction * screen.height()
        val centerX = point.x.coerceIn(x(.20f), x(.80f))
        val centerY = point.y.coerceIn(y(.20f), y(.80f))
        val (start, end) = when (command) {
            Command.LEFT -> Point(x(.79f), centerY) to Point(x(.21f), centerY)
            Command.RIGHT -> Point(x(.21f), centerY) to Point(x(.79f), centerY)
            Command.DOWN, Command.SCROLL_UP, Command.NEWS_PREVIOUS ->
                Point(if (command == Command.NEWS_PREVIOUS) x(.49f) else centerX, y(.30f)).let {
                    it to Point(it.x, y(.74f))
                }
            else -> Point(if (command == Command.NEWS_NEXT) x(.49f) else centerX, y(.74f)).let {
                it to Point(it.x, y(.30f))
            }
        }
        send(start, end, 333)
    }

    private fun send(start: Point, end: Point, duration: Long) {
        if (keyguard.isKeyguardLocked || gestureInProgress || overlay == null) return
        nextAction = SystemClock.elapsedRealtime() + duration + 300
        val path = Path().apply {
            moveTo(start.x.roundToInt().coerceAtLeast(0).toFloat(), start.y.roundToInt().coerceAtLeast(0).toFloat())
            if (start != end) lineTo(end.x, end.y)
        }
        val description = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, duration)).build()
        gestureInProgress = dispatchGesture(description, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription) {
                gestureInProgress = false
                report(ActionFeedback.NONE)
            }
            override fun onCancelled(gestureDescription: GestureDescription) {
                gestureInProgress = false
                report(ActionFeedback.BLOCKED)
            }
        }, null)
        if (!gestureInProgress) report(ActionFeedback.BLOCKED)
    }

    private fun report(feedback: ActionFeedback) {
        EyeRuntime.status.update { it.copy(feedback = feedback) }
        if (feedback != ActionFeedback.NONE) {
            android.widget.Toast.makeText(this, if (feedback == ActionFeedback.BLOCKED) {
                R.string.gesture_blocked
            } else R.string.action_unavailable, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private object PointTarget
    companion object { private const val TAG = "EyeControl" }
}
