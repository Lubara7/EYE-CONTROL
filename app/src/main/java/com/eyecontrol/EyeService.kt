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
import android.widget.Toast
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.eyecontrol.gaze.Calibration
import com.eyecontrol.gaze.DoubleBlink
import com.eyecontrol.gaze.DwellGate
import com.eyecontrol.gaze.GazeFilter
import com.eyecontrol.gaze.GazeProfile
import com.eyecontrol.gaze.HeadSwipe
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
    private val headSwipe = HeadSwipe()
    private val doubleBlink = DoubleBlink()
    private var controlMode: ControlMode? = null
    private var lastFocus: ClickFocus? = null
    private var blinkFocus: ClickFocus? = null
    private var feed: TikTokControls.Feed? = null
    private var videoMode = TikTokControls.Mode.REGULAR
    private var snapped: Rect? = null
    private var currentPackage = ""
    private var currentWindowId = -1
    private var headSwipeBounds: Rect? = null
    private var elements = emptyList<ScreenElement>()
    private var scannedAt = 0L
    private var profileKey = ""
    private var profile: GazeProfile? = null
    private var calibration: Calibration? = null
    private var nextAction = 0L
    private var gestureInProgress = false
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
        EyeRuntime.recenterHead = { recenterHead(SystemClock.elapsedRealtime() + RECENTER_DELAY) }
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
                    headSwipe.interrupt()
                    clearBlink()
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
                val reading = EyeRuntime.readings.value
                val latestAt = maxOf(reading.sample?.at ?: 0L, reading.headPose?.at ?: 0L, reading.eyes?.at ?: 0L)
                if (now - latestAt > 450) overlay?.render(null)
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (!connectionReady || event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) scannedAt = 0
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.packageName?.toString() != packageName
        ) {
            scannedAt = 0
            dwell.clear()
            tiktok.interrupt()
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
            EyeRuntime.recenterHead = null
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
        lastCursor = null
        clearBlink()
        headSwipe.reset()
        profileKey = ""
        profile = null
        filter.reset()
        dwell.clear()
        tiktok.reset()
        snapped = null
        updateVideoMode(TikTokControls.Mode.REGULAR, null)
    }

    private fun layoutKey(view: GazeOverlay): String {
        val display = view.display ?: return ""
        return "${display.rotation}-${view.width}x${view.height}"
    }

    private fun startCalibration() {
        val view = overlay?.takeIf { it.isLaidOut } ?: return
        pendingCalibration = false
        val session = Calibration(SystemClock.elapsedRealtime())
        clearBlink()
        headSwipe.reset()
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
        EyeRuntime.status.update {
            if (result == CalibrationStatus.SAVED) {
                it.copy(calibration = result, calibrated = true, paused = false)
            } else it.copy(calibration = result)
        }
        if (result == CalibrationStatus.INVALID && profile == null) {
            Toast.makeText(this, R.string.calibration_invalid, Toast.LENGTH_LONG).show()
        }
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
        val settings = EyeRuntime.settings.value
        val key = layoutKey(view)
        val modeChanged = controlMode != settings.mode
        if (modeChanged || key != profileKey) {
            controlMode = settings.mode
            view.menuOpen = false
            recenterHead()
            if (key != profileKey) {
                val restartCalibration = calibration != null || pendingCalibration
                endCalibration(CalibrationStatus.IDLE)
                profileKey = key
                profile = EyeRuntime.loadProfile(key)
                EyeRuntime.status.update { it.copy(calibrated = profile != null) }
                pendingCalibration = restartCalibration
            }
            if (settings.mode == ControlMode.HEAD) {
                pendingCalibration = false
                endCalibration(CalibrationStatus.IDLE)
            } else if (profile == null && settings.autoCalibrate) {
                pendingCalibration = true
            }
            scannedAt = 0
        }
        if (pendingCalibration) startCalibration()
        val sample = reading.sample
        calibration?.let { session ->
            if (sample != null && now - sample.at <= 330) {
                session.sample(sample)
            } else if (reading.signal != Signal.BLINK) {
                session.interrupt()
            }
            if (session.complete) {
                val fit = session.fit()
                if (fit == null) {
                    endCalibration(CalibrationStatus.INVALID)
                } else {
                    profile = fit
                    EyeRuntime.saveProfile(profileKey, fit)
                    endCalibration(CalibrationStatus.SAVED)
                    nextAction = now + 650
                }
            } else {
                view.calibration = CalibrationDrawing(session.points[session.index], session.index,
                    session.points.size, session.progress, reading.signal)
            }
            return
        }
        view.getLocationOnScreen(offset)
        val screen = Rect(offset[0], offset[1], offset[0] + view.width, offset[1] + view.height)
        val eyes = reading.eyes?.takeIf { now - it.at <= 330 }
        val head = reading.headPose?.takeIf { now - it.at <= 330 && settings.mode == ControlMode.HEAD }
        if (now - scannedAt >= 250 && (eyes != null || head != null)) scan(screen)

        val busy = gestureInProgress || now < nextAction
        if (eyes != null && !busy) {
            val wasPending = doubleBlink.pending
            val click = doubleBlink.update(eyes)
            if (!wasPending && doubleBlink.pending) blinkFocus = lastFocus?.takeIf { eyes.at - it.at in 0L..260 }
            if (click) {
                val selected = blinkFocus
                clearBlink()
                dwell.clear()
                tiktok.interrupt()
                if (selected != null) clickFocus(selected, view, screen, now)
                return
            }
            if (!doubleBlink.pending) blinkFocus = null
        } else {
            clearBlink()
        }

        if (head == null) {
            headSwipe.interrupt()
        } else {
            val direction = headSwipe.update(head, settings.headSwipeDegrees,
                settings.headHorizontalSwipes, settings.headVerticalSwipes,
                allowSwipe = !doubleBlink.closed && canSwipeWithHead(view))
            if (direction != null && handleHeadSwipe(direction, view, settings, screen, now)) return
        }

        val raw = when {
            doubleBlink.closed -> null
            settings.mode == ControlMode.HEAD -> head?.let(headSwipe::aim)
            sample != null && now - sample.at <= 330 -> profile?.locate(sample)
            else -> null
        }
        if (raw == null) {
            val holdingCursor = doubleBlink.closed || reading.signal == Signal.BLINK
            view.render(lastCursor.takeIf { holdingCursor })
            if (!holdingCursor) lastFocus = null
            dwell.interrupt()
            tiktok.interrupt()
            return
        }
        val at = head?.at ?: sample?.at ?: return
        val scaled = Point(
            (.5f + (raw.x - .5f) * settings.sensitivity).coerceIn(0f, 1f),
            (.5f + (raw.y - .5f) * settings.sensitivity).coerceIn(0f, 1f),
        )
        val tracked = filter.update(scaled, at, settings.smoothing)
        val pixel = Point(tracked.x * (view.width - 1), tracked.y * (view.height - 1))
        lastCursor = pixel
        val button = view.buttons().firstOrNull { it.second.contains(pixel.x, pixel.y) }
        val canTap = !status.paused && !view.menuOpen && currentPackage.isNotEmpty()
        val absolute = Point(pixel.x + offset[0], pixel.y + offset[1])
        val selected = if (button == null && canTap && settings.snap) snap(absolute, view.width) else null
        snapped = selected
        val center = selected?.let { Point(it.exactCenterX() - offset[0], it.exactCenterY() - offset[1]) }
        val displayed = center?.let {
            val range = min(view.width, view.height) * .12f
            pixel.lerp(it, .30f * (1f - pixel.distance(it) / range).coerceIn(0f, 1f))
        } ?: pixel
        val focusMark = selected?.let { Rect(it).apply { offset(-this@EyeService.offset[0], -this@EyeService.offset[1]) } }
        val tapPoint = selected?.let { Point(it.exactCenterX(), it.exactCenterY()) } ?: absolute
        lastFocus = if (button != null || canTap) {
            ClickFocus(pixel, tapPoint, button?.first, currentPackage, currentWindowId, at)
        } else null
        blinkFocus?.let {
            if (it.command != button?.first || pixel.distance(it.cursor) > min(view.width, view.height) * .085f) {
                doubleBlink.interrupt()
                blinkFocus = null
            }
        }

        if (button == null && videoMode == TikTokControls.Mode.SWIPES && canTap &&
            settings.mode == ControlMode.EYES && settings.tiktok
        ) {
            dwell.clear()
            val selection = if (!busy && !doubleBlink.pending) tiktok.select(tracked, settings, at) else null
            view.render(displayed, selection?.progress ?: 0f, focusMark, selection?.command, reading.fps)
            if (selection?.ready == true) executeVideoSwipe(selection.command, screen)
            return
        }

        tiktok.interrupt()
        val eyeDwell = settings.mode == ControlMode.EYES && settings.dwell
        val command = button?.first ?: if (canTap && videoMode == TikTokControls.Mode.REGULAR &&
            settings.mode == ControlMode.EYES && settings.edgeScroll && tracked.x in .20f.. .80f
        ) {
            when {
                tracked.y < .10f -> Command.SCROLL_UP
                tracked.y > .90f -> Command.SCROLL_DOWN
                else -> null
            }
        } else null
        val autoScroll = command == Command.SCROLL_UP || command == Command.SCROLL_DOWN
        val canDwell = autoScroll || (eyeDwell && (button != null ||
            (canTap && videoMode == TikTokControls.Mode.REGULAR)))
        if (!canDwell || busy || doubleBlink.pending) {
            dwell.interrupt()
            view.render(displayed, target = focusMark, command = command, fps = reading.fps)
            return
        }
        val target = command ?: selected ?: PointTarget
        val focus = button?.second?.let { Point(it.centerX(), it.centerY()) } ?: center ?: displayed
        val result = dwell.update(target, focus, at, settings.dwellMs,
            min(view.width, view.height) * if (command == null) .035f else .08f)
        view.render(displayed, result.progress, focusMark, command, reading.fps)
        if (result.fire) {
            if (command != null) execute(command, absolute, screen, now)
            else lastFocus?.let { clickFocus(it, view, screen, now) }
        }
    }

    private fun clearBlink() {
        doubleBlink.interrupt()
        blinkFocus = null
        lastFocus = null
    }

    private fun recenterHead(after: Long = 0L) {
        headSwipe.reset(after)
        filter.reset()
        dwell.clear()
        tiktok.reset()
        clearBlink()
        lastCursor = null
        snapped = null
        overlay?.render(null)
    }

    private fun clickFocus(focus: ClickFocus, view: GazeOverlay, screen: Rect, now: Long) {
        val command = focus.command
        if (command != null) {
            if (view.buttons().any { (action, bounds) ->
                action == command && bounds.contains(focus.cursor.x, focus.cursor.y)
            }) {
                execute(command, focus.destination, screen, now)
            }
            return
        }
        if (EyeRuntime.status.value.paused || view.menuOpen ||
            !screen.contains(focus.destination.x.toInt(), focus.destination.y.toInt())
        ) return
        val root = rootInActiveWindow ?: return
        val sameWindow = root.windowId == focus.windowId && root.packageName?.toString() == focus.packageName
        @Suppress("DEPRECATION")
        root.recycle()
        if (sameWindow) {
            if (EyeRuntime.settings.value.haptics) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            tap(focus.destination)
        }
    }

    private fun handleHeadSwipe(
        direction: HeadSwipe.Direction, view: GazeOverlay, settings: EyeSettings, screen: Rect, now: Long,
    ): Boolean {
        if (gestureInProgress) return false
        val expectedPackage = currentPackage
        val expectedWindow = currentWindowId
        scan(screen)
        val bounds = headSwipeBounds ?: return false
        if (!canSwipeWithHead(view) || currentPackage != expectedPackage || currentWindowId != expectedWindow) return false

        val command = when (direction) {
            HeadSwipe.Direction.LEFT -> Command.LEFT
            HeadSwipe.Direction.RIGHT -> Command.RIGHT
            HeadSwipe.Direction.UP -> Command.UP
            HeadSwipe.Direction.DOWN -> Command.DOWN
        }
        val videoCommand = TikTokControls.videoCommand(direction).takeIf { videoMode == TikTokControls.Mode.SWIPES }
        val center = Point(bounds.exactCenterX(), bounds.exactCenterY())
        val accepted = if (videoCommand != null) sendVideoStroke(videoCommand, bounds, 230)
            else swipe(command, center, bounds, duration = 230)
        if (!accepted) return false
        headSwipe.consume()
        if (settings.haptics) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        dwell.clear()
        clearBlink()
        tiktok.interrupt()
        snapped = null
        view.showHeadSwipe(direction, now)
        return true
    }

    private fun canSwipeWithHead(view: GazeOverlay): Boolean =
        headSwipeBounds != null && videoMode != TikTokControls.Mode.MENU_ONLY && !view.menuOpen &&
            !EyeRuntime.status.value.paused

    private fun executeVideoSwipe(command: Command, screen: Rect) {
        val expectedPackage = currentPackage
        val expectedWindow = currentWindowId
        scan(screen)
        if (videoMode != TikTokControls.Mode.SWIPES || EyeRuntime.status.value.paused ||
            currentPackage != expectedPackage || currentWindowId != expectedWindow) return
        if (sendVideoStroke(command, screen, 300)) {
            tiktok.consume(SystemClock.elapsedRealtime())
            clearBlink()
        }
    }

    private fun sendVideoStroke(command: Command, screen: Rect, duration: Long): Boolean {
        val (start, end) = TikTokControls.stroke(command)
        fun toScreen(point: Point) = Point(screen.left + point.x * screen.width(), screen.top + point.y * screen.height())
        return send(toScreen(start), toScreen(end), duration)
    }

    private var lastCursor: Point? = null

    private fun scan(screen: Rect) {
        scannedAt = SystemClock.elapsedRealtime()
        val root = rootInActiveWindow
        val nextPackage = root?.packageName?.toString().orEmpty()
        val nextWindow = root?.windowId ?: -1
        if (nextPackage != currentPackage || nextWindow != currentWindowId) {
            currentPackage = nextPackage
            currentWindowId = nextWindow
            dwell.clear()
            tiktok.reset()
            clearBlink()
            headSwipe.interrupt()
            snapped = null
        }
        headSwipeBounds = null
        if (root == null) {
            elements = emptyList()
            updateVideoMode(TikTokControls.Mode.REGULAR, null)
            return
        }
        val settings = EyeRuntime.settings.value
        val headMode = settings.mode == ControlMode.HEAD
        val includeSemantics = (settings.tiktok || (headMode && settings.headVerticalSwipes)) &&
            currentPackage in TikTokControls.packages
        val headCandidate = headMode && (settings.headHorizontalSwipes || settings.headVerticalSwipes) &&
            currentPackage.isNotEmpty() && currentPackage != packageName
        val interactiveWindows = if (includeSemantics || headCandidate) windows else emptyList()
        val keyboardVisible = interactiveWindows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        val appWindow = interactiveWindows.firstOrNull {
            it.id == nextWindow && it.type == AccessibilityWindowInfo.TYPE_APPLICATION
        }
        val appBounds = Rect()
        appWindow?.getBoundsInScreen(appBounds)
        if (appBounds.isEmpty) root.getBoundsInScreen(appBounds)
        val fullPortraitWindow = screen.width() < screen.height() &&
            (appBounds.isEmpty || (appBounds.width() >= screen.width() * .80f &&
                appBounds.height() >= screen.height() * .70f))
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        val visible = mutableListOf<ScreenElement>()
        var editing = keyboardVisible || root.className?.toString()?.endsWith("Dialog") == true
        var processed = 0
        queue.add(root)
        while (queue.isNotEmpty() && processed++ < 250) {
            val node = queue.removeFirst()
            if (node.isVisibleToUser) {
                if ((includeSemantics && node.isEditable) || (headCandidate && node.isEditable && node.isFocused)) {
                    editing = true
                }
                if (node.isEnabled && (node.isClickable || includeSemantics)) {
                    val bounds = Rect()
                    node.getBoundsInScreen(bounds)
                    if (!bounds.isEmpty && bounds.intersect(screen)) {
                        val description = if (includeSemantics) {
                            node.contentDescription?.toString() ?: node.text?.toString().orEmpty()
                        } else ""
                        val id = if (includeSemantics) node.viewIdResourceName.orEmpty() else ""
                        if (includeSemantics && bounds.top > screen.top + screen.height() / 5 &&
                            bounds.width() > screen.width() * .24f && TikTokControls.isPanel(description, id)
                        ) editing = true
                        if (node.isClickable || includeSemantics) visible.add(ScreenElement(bounds, description, id))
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
        if (headCandidate && appWindow != null && !editing && appBounds.intersect(screen)) {
            headSwipeBounds = appBounds
        }
        val mode = TikTokControls.mode(currentPackage, includeSemantics, fullPortraitWindow, editing)
        updateVideoMode(mode, if (mode == TikTokControls.Mode.SWIPES) tiktok.readControls(visible, screen) else null)
    }

    private fun updateVideoMode(mode: TikTokControls.Mode, controls: TikTokControls.Feed?) {
        if (videoMode != mode) {
            tiktok.reset()
            dwell.clear()
        }
        videoMode = mode
        feed = controls
        overlay?.videoActions = controls?.actions.orEmpty()
        val active = mode == TikTokControls.Mode.SWIPES
        if (EyeRuntime.status.value.tiktokFeed != active) {
            EyeRuntime.status.update { it.copy(tiktokFeed = active) }
        }
    }

    private fun snap(point: Point, displayWidth: Int): Rect? {
        val threshold = displayWidth * .032f
        fun distance(bounds: Rect): Float = point.distance(Point(
            point.x.coerceIn(bounds.left.toFloat(), bounds.right.toFloat()),
            point.y.coerceIn(bounds.top.toFloat(), bounds.bottom.toFloat()),
        ))
        snapped?.let { prior ->
            if (elements.any { it.bounds == prior } && distance(prior) < threshold * 1.45f) return prior
        }
        return elements.asSequence().map { it.bounds }
            .filter { it.width() < displayWidth * .89f && it.height() < displayWidth * .55f }
            .map { it to distance(it) }
            .filter { it.second < threshold }
            .minByOrNull { (bounds, gap) -> gap * 10 + Point(bounds.exactCenterX(), bounds.exactCenterY()).distance(point) }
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
            Command.CENTER_HEAD -> {
                view.menuOpen = false
                recenterHead(now + RECENTER_DELAY)
            }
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
                    else -> detected.playback
                }
                if (target == null) report(ActionFeedback.UNAVAILABLE)
                else tap(Point(target.exactCenterX(), target.exactCenterY()))
            }
            else -> {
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

    private fun swipe(command: Command, point: Point, screen: Rect, duration: Long = 333): Boolean {
        fun x(fraction: Float) = screen.left + fraction * screen.width()
        fun y(fraction: Float) = screen.top + fraction * screen.height()
        val centerX = point.x.coerceIn(x(.20f), x(.80f))
        val centerY = point.y.coerceIn(y(.20f), y(.80f))
        val (start, end) = when (command) {
            Command.LEFT -> Point(x(.79f), centerY) to Point(x(.21f), centerY)
            Command.RIGHT -> Point(x(.21f), centerY) to Point(x(.79f), centerY)
            Command.DOWN, Command.SCROLL_UP -> Point(centerX, y(.30f)) to Point(centerX, y(.74f))
            else -> Point(centerX, y(.74f)) to Point(centerX, y(.30f))
        }
        return send(start, end, duration)
    }

    private fun send(start: Point, end: Point, duration: Long): Boolean {
        if (keyguard.isKeyguardLocked || gestureInProgress || overlay == null) return false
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
        return gestureInProgress
    }

    private fun report(feedback: ActionFeedback) {
        EyeRuntime.status.update { it.copy(feedback = feedback) }
        if (feedback != ActionFeedback.NONE) {
            android.widget.Toast.makeText(this, if (feedback == ActionFeedback.BLOCKED) {
                R.string.gesture_blocked
            } else R.string.action_unavailable, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private data class ClickFocus(
        val cursor: Point,
        val destination: Point,
        val command: Command?,
        val packageName: String,
        val windowId: Int,
        val at: Long,
    )

    private object PointTarget
    companion object {
        private const val TAG = "EyeControl"
        private const val RECENTER_DELAY = 650L
    }
}
