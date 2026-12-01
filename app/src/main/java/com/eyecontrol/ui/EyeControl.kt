package com.eyecontrol.ui

import android.app.Activity
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.eyecontrol.ActionFeedback
import com.eyecontrol.BuildConfig
import com.eyecontrol.CalibrationStatus
import com.eyecontrol.CameraPhase
import com.eyecontrol.CameraTrackingService
import com.eyecontrol.ControlMode
import com.eyecontrol.EyeRuntime
import com.eyecontrol.EyeSettings
import com.eyecontrol.EyeStatus
import com.eyecontrol.R
import com.eyecontrol.gaze.Signal
import kotlin.math.roundToInt

private enum class Page(val title: Int, val caption: Int, val mark: String, val tint: Long) {
    HOME(R.string.app_name, R.string.access_tag, "◎", 0xFF2D77E6),
    TRACKING(R.string.tracking, R.string.tracking_summary, "◎", 0xFF2D77E6),
    GUIDE(R.string.guide, R.string.guide_summary, "?", 0xFF3565BC),
    CALIBRATION(R.string.calibration, R.string.calibration_summary, "⌾", 0xFF7259C5),
    TIKTOK(R.string.tiktok, R.string.tiktok_summary, "♪", 0xFFCA4C79),
    CURSOR(R.string.cursor, R.string.cursor_summary, "◉", 0xFF3977DE),
    SENSITIVITY(R.string.sensitivity, R.string.sensitivity_summary, "≋", 0xFF047A83),
    GESTURES(R.string.gestures, R.string.gestures_summary, "↗", 0xFF3565BC),
    APPEARANCE(R.string.appearance, R.string.appearance_summary, "◐", 0xFF8A50B8),
    POWER(R.string.power, R.string.power_summary, "ϟ", 0xFF207658),
    DIAGNOSTICS(R.string.diagnostics, R.string.diagnostics_summary, "⌁", 0xFF467686),
    ABOUT(R.string.about, R.string.about_summary, "i", 0xFF52657D),
}

@Composable
fun EyeControl(
    status: EyeStatus,
    prefs: EyeSettings,
    editing: ((EyeSettings) -> EyeSettings) -> Unit,
    onTracking: () -> Unit,
    onCalibration: () -> Unit,
    onRecenter: () -> Unit,
    onAccessibility: () -> Unit,
    onAppSettings: () -> Unit,
    onBattery: () -> Unit,
    onAddTile: () -> Unit,
    onPause: () -> Unit,
    onGithub: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val dark = when (prefs.theme) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
    val darkColors = darkColorScheme(
        primary = Color(0xFFA8CBFF), onPrimary = Color(0xFF122C51), background = Color(0xFF10131C),
        surface = Color(0xFF1A202E), surfaceVariant = Color(0xFF253047),
        onSurface = Color(0xFFE7EEFC), onSurfaceVariant = Color(0xFFACB9D2),
    )
    val lightColors = lightColorScheme(
        primary = Color(0xFF185CA9), onPrimary = Color.White, background = Color(0xFFF0F4FA),
        surface = Color(0xFFFBFCFF), surfaceVariant = Color(0xFFE5EDFA),
        onSurface = Color(0xFF182238), onSurfaceVariant = Color(0xFF4E607A),
    )
    val colors = when {
        prefs.dynamic && Build.VERSION.SDK_INT >= 31 -> {
            val system = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            val base = if (dark) darkColors else lightColors
            base.copy(primary = system.primary, onPrimary = system.onPrimary,
                primaryContainer = system.primaryContainer, onPrimaryContainer = system.onPrimaryContainer,
                secondaryContainer = system.secondaryContainer, onSecondaryContainer = system.onSecondaryContainer,
                outline = system.outline)
        }
        dark -> darkColors
        else -> lightColors
    }
    SideEffect {
        EyeRuntime.accentColor = (if (dark) colors.primary else lerp(colors.primary, Color.White, .42f)).toArgb()
        (context as? Activity)?.window?.let { window ->
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    var pageName by rememberSaveable { mutableStateOf(Page.HOME.name) }
    val page = Page.valueOf(pageName)
    fun act(action: () -> Unit) {
        if (prefs.haptics) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        action()
    }
    fun navigate(next: Page) = act { pageName = next.name }

    BackHandler(enabled = page != Page.HOME && status.calibration != CalibrationStatus.RUNNING) {
        navigate(Page.HOME)
    }
    MaterialTheme(colorScheme = colors) {
        Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
            AnimatedContent(
                targetState = page,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = {
                    val forward = targetState != Page.HOME
                    (fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
                        slideInHorizontally(spring(stiffness = Spring.StiffnessMediumLow)) { if (forward) it / 7 else -it / 7 })
                        .togetherWith(fadeOut() + slideOutHorizontally { if (forward) -it / 9 else it / 9 })
                },
                label = "navigation",
            ) { visible ->
                Box(
                    Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Column(
                        Modifier.widthIn(max = 680.dp).fillMaxWidth()
                            .verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, bottom = 32.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        if (visible != Page.HOME) {
                            Row(
                                Modifier.padding(top = 6.dp).clip(CircleShape)
                                    .clickable(role = Role.Button) { navigate(Page.HOME) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(9.dp),
                            ) {
                                Text("‹", fontSize = 26.sp, color = colors.primary)
                                Text(stringResource(R.string.app_name), color = colors.primary,
                                    style = MaterialTheme.typography.labelLarge)
                            }
                        } else Spacer(Modifier.height(6.dp))
                        Text(stringResource(visible.title), style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.SemiBold, letterSpacing = (-1.6).sp)
                        if (visible != Page.HOME) {
                            Text(stringResource(visible.caption), color = colors.onSurfaceVariant)
                        }
                        when (visible) {
                            Page.HOME -> {
                                Hero(status, onPrimary = { act(onTracking) }, onCalibration = { navigate(Page.CALIBRATION) })
                                val groups = listOf(
                                    R.string.group_control to listOf(Page.TRACKING, Page.CALIBRATION, Page.TIKTOK, Page.GUIDE),
                                    R.string.group_custom to listOf(Page.CURSOR, Page.SENSITIVITY, Page.GESTURES, Page.APPEARANCE),
                                    R.string.group_device to listOf(Page.POWER, Page.DIAGNOSTICS, Page.ABOUT),
                                )
                                for ((title, pages) in groups) {
                                    Heading(title)
                                    GlassCard {
                                        pages.forEachIndexed { index, item ->
                                            if (index > 0) Divider()
                                            NavRow(item) { navigate(item) }
                                        }
                                    }
                                }
                            }
                            Page.TRACKING -> {
                                Hero(status, { act(onTracking) }, { navigate(Page.CALIBRATION) })
                                ControlModeCard(prefs.mode) { mode -> act { editing { it.copy(mode = mode) } } }
                                if (prefs.mode == ControlMode.HEAD && status.camera == CameraPhase.ACTIVE) {
                                    GlassCard { ActionRow(R.string.recenter_head, R.string.recenter_details) { act(onRecenter) } }
                                }
                                GlassCard {
                                    ActionRow(R.string.open_accessibility, R.string.accessibility_description, onAccessibility)
                                    Divider()
                                    ActionRow(R.string.app_permissions, R.string.permissions_details, onAppSettings)
                                    Divider()
                                    ActionRow(R.string.add_tile, R.string.tile_details, onAddTile)
                                    if (CameraTrackingService.active(status.camera)) {
                                        Divider()
                                        ActionRow(if (status.paused) R.string.resume else R.string.pause, R.string.pause_details, onPause)
                                    }
                                }
                            }
                            Page.GUIDE -> {
                                Heading(R.string.guide_setup)
                                GlassCard {
                                    Paragraph(R.string.guide_start)
                                    Divider()
                                    ActionRow(R.string.open_accessibility, R.string.accessibility_description, onAccessibility)
                                    Divider()
                                    NavRow(Page.TRACKING) { navigate(Page.TRACKING) }
                                }
                                Heading(R.string.control_eyes)
                                GlassCard {
                                    Paragraph(R.string.guide_eyes)
                                    Divider()
                                    NavRow(Page.CALIBRATION) { navigate(Page.CALIBRATION) }
                                }
                                Heading(R.string.control_head)
                                GlassCard {
                                    Paragraph(R.string.guide_head)
                                    Divider()
                                    NavRow(Page.GESTURES) { navigate(Page.GESTURES) }
                                }
                                Heading(R.string.double_blink)
                                GlassCard { Paragraph(R.string.guide_blink) }
                                Heading(R.string.tiktok)
                                GlassCard {
                                    Paragraph(R.string.guide_tiktok)
                                    Divider()
                                    NavRow(Page.TIKTOK) { navigate(Page.TIKTOK) }
                                }
                                Heading(R.string.diagnostics)
                                GlassCard {
                                    Paragraph(R.string.guide_troubleshoot)
                                    Divider()
                                    NavRow(Page.DIAGNOSTICS) { navigate(Page.DIAGNOSTICS) }
                                }
                            }
                            Page.CALIBRATION -> {
                                GlassCard {
                                    Paragraph(R.string.calibration_instructions)
                                    Text(stringResource(calibrationLabel(status)), Modifier.padding(horizontal = 18.dp),
                                        color = colors.primary, fontWeight = FontWeight.Medium)
                                    Button(onClick = { act(onCalibration) }, modifier = Modifier.padding(18.dp)) {
                                        Text(stringResource(if (status.calibration == CalibrationStatus.RUNNING) R.string.cancel
                                            else R.string.start_calibration))
                                    }
                                }
                                GlassCard {
                                    Toggle(R.string.auto_calibrate, R.string.auto_calibrate_details, prefs.autoCalibrate,
                                        { editing { it.copy(autoCalibrate = !it.autoCalibrate) } })
                                }
                            }
                            Page.TIKTOK -> {
                                if (prefs.mode == ControlMode.HEAD) {
                                    GlassCard {
                                        Toggle(R.string.head_vertical_swipes, R.string.head_vertical_details,
                                            prefs.headVerticalSwipes, { editing { it.copy(headVerticalSwipes = !it.headVerticalSwipes) } })
                                        Divider()
                                        Paragraph(R.string.head_tiktok_instructions)
                                    }
                                } else {
                                    GlassCard {
                                        Toggle(R.string.video_mode, R.string.video_mode_details, prefs.tiktok,
                                            { editing { it.copy(tiktok = !it.tiktok) } })
                                        Divider()
                                        Paragraph(R.string.video_instructions)
                                    }
                                    GlassCard {
                                        Tune(R.string.top_zone, "${(prefs.topZone * 100).roundToInt()}%",
                                            prefs.topZone, .07f.. .27f) { value -> editing { it.copy(topZone = value) } }
                                        Divider()
                                        Tune(R.string.bottom_zone, "${(prefs.bottomZone * 100).roundToInt()}%",
                                            prefs.bottomZone, .07f.. .27f) { value -> editing { it.copy(bottomZone = value) } }
                                        Divider()
                                        Tune(R.string.video_hold, stringResource(R.string.ms_value, prefs.videoDwellMs),
                                            prefs.videoDwellMs.toFloat(), 650f..2_000f) { value ->
                                            editing { it.copy(videoDwellMs = (value / 25).roundToInt() * 25) }
                                        }
                                    }
                                }
                                GlassCard {
                                    if (CameraTrackingService.active(status.camera)) {
                                        ActionRow(if (status.paused) R.string.resume else R.string.pause, R.string.pause_details, onPause)
                                    } else {
                                        ActionRow(R.string.enable_tracking, R.string.tracking_summary, onTracking)
                                    }
                                }
                            }
                            Page.CURSOR -> {
                                GlassCard {
                                    CursorPreview(prefs.cursorDp)
                                    Tune(R.string.cursor_size, stringResource(R.string.dp_value, prefs.cursorDp),
                                        prefs.cursorDp.toFloat(), 20f..64f) { value -> editing { it.copy(cursorDp = value.roundToInt()) } }
                                    Divider()
                                    Toggle(R.string.snap, R.string.snap_details, prefs.snap,
                                        { editing { it.copy(snap = !it.snap) } })
                                }
                            }
                            Page.SENSITIVITY -> GlassCard {
                                Tune(R.string.sensitivity, "${(prefs.sensitivity * 100).roundToInt()}%",
                                    prefs.sensitivity, .65f..1.55f) { value -> editing { it.copy(sensitivity = value) } }
                                Divider()
                                Tune(R.string.smoothing, "${(prefs.smoothing * 100).roundToInt()}%",
                                    prefs.smoothing, 0f..1f) { value -> editing { it.copy(smoothing = value) } }
                                Paragraph(R.string.smoothing_details)
                            }
                            Page.GESTURES -> {
                                ControlModeCard(prefs.mode) { mode -> act { editing { it.copy(mode = mode) } } }
                                GlassCard {
                                    Paragraph(R.string.guide_blink)
                                    Divider()
                                    Toggle(R.string.haptics, R.string.haptics_details, prefs.haptics,
                                        { editing { it.copy(haptics = !it.haptics) } })
                                }
                                if (prefs.mode == ControlMode.HEAD) {
                                    GlassCard {
                                        Toggle(R.string.head_swipes, R.string.head_swipes_details, prefs.headHorizontalSwipes,
                                            { editing { it.copy(headHorizontalSwipes = !it.headHorizontalSwipes) } })
                                        Divider()
                                        Toggle(R.string.head_vertical_swipes, R.string.head_vertical_details, prefs.headVerticalSwipes,
                                            { editing { it.copy(headVerticalSwipes = !it.headVerticalSwipes) } })
                                        if (prefs.headHorizontalSwipes || prefs.headVerticalSwipes) {
                                            Divider()
                                            Tune(R.string.head_swipe_angle, stringResource(R.string.degrees_value, prefs.headSwipeDegrees),
                                                prefs.headSwipeDegrees.toFloat(), 10f..30f, 19) { value ->
                                                editing { it.copy(headSwipeDegrees = value.roundToInt()) }
                                            }
                                        }
                                    }
                                } else {
                                    GlassCard {
                                        Toggle(R.string.dwell, R.string.dwell_details, prefs.dwell,
                                            { editing { it.copy(dwell = !it.dwell) } })
                                        Divider()
                                        Tune(R.string.dwell_time, stringResource(R.string.ms_value, prefs.dwellMs),
                                            prefs.dwellMs.toFloat(), 450f..2_000f) { value ->
                                            editing { it.copy(dwellMs = (value / 25).roundToInt() * 25) }
                                        }
                                        Divider()
                                        Toggle(R.string.edge_scroll, R.string.edge_scroll_details, prefs.edgeScroll,
                                            { editing { it.copy(edgeScroll = !it.edgeScroll) } })
                                    }
                                }
                                GlassCard { NavRow(Page.GUIDE) { navigate(Page.GUIDE) } }
                            }
                            Page.APPEARANCE -> GlassCard {
                                Text(stringResource(R.string.theme), Modifier.padding(start = 18.dp, top = 17.dp),
                                    fontWeight = FontWeight.Medium)
                                FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp),
                                    horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                    listOf(R.string.theme_system, R.string.theme_light, R.string.theme_dark)
                                        .forEachIndexed { index, label ->
                                            FilterChip(prefs.theme == index, onClick = { act { editing { it.copy(theme = index) } } },
                                                label = { Text(stringResource(label), maxLines = 1) })
                                        }
                                }
                                Divider()
                                Toggle(R.string.dynamic_colors, R.string.dynamic_details, prefs.dynamic,
                                    { editing { it.copy(dynamic = !it.dynamic) } }, Build.VERSION.SDK_INT >= 31)
                            }
                            Page.POWER -> {
                                GlassCard {
                                    Tune(R.string.frame_rate, stringResource(R.string.fps_value, prefs.fps),
                                        prefs.fps.toFloat(), 10f..30f, 3) { value ->
                                        editing { it.copy(fps = (value / 5).roundToInt() * 5) }
                                    }
                                    Paragraph(R.string.power_instructions)
                                }
                                GlassCard {
                                    ActionRow(R.string.battery_settings, R.string.battery_details, onBattery)
                                    Divider()
                                    ActionRow(R.string.app_permissions, R.string.oem_battery, onAppSettings)
                                }
                            }
                            Page.DIAGNOSTICS -> {
                                GlassCard {
                                    Metric(R.string.accessibility, stringResource(if (status.connected) R.string.connected else R.string.disconnected))
                                    Divider()
                                    Metric(R.string.camera, stringResource(cameraLabel(status)))
                                    Divider()
                                    Metric(R.string.signal, stringResource(signalLabel(status.reading.signal)))
                                    if (prefs.mode == ControlMode.EYES) {
                                        Divider()
                                        Metric(R.string.calibration, stringResource(calibrationLabel(status)))
                                    }
                                    Divider()
                                    Metric(R.string.frame_rate, stringResource(R.string.fps_value, status.reading.fps))
                                    Divider()
                                    Metric(R.string.latency, stringResource(R.string.ms_value, status.reading.processingMs.toInt()))
                                    Divider()
                                    Metric(R.string.brightness, status.reading.light.toString() + " / 255")
                                    Divider()
                                    Metric(R.string.tiktok_feed, stringResource(if (status.tiktokFeed) R.string.detected else R.string.waiting))
                                    status.cameraError?.let { error ->
                                        Divider()
                                        Metric(R.string.error, error)
                                    }
                                    if (status.feedback != ActionFeedback.NONE) {
                                        Divider()
                                        Paragraph(if (status.feedback == ActionFeedback.BLOCKED) R.string.gesture_blocked else R.string.action_unavailable)
                                    }
                                }
                                GlassCard { ActionRow(R.string.open_accessibility, R.string.accessibility_description, onAccessibility) }
                            }
                            Page.ABOUT -> {
                                GlassCard {
                                    Metric(R.string.version, BuildConfig.VERSION_NAME)
                                    Divider()
                                    Metric(R.string.android, Build.VERSION.RELEASE + " / API " + Build.VERSION.SDK_INT)
                                    Divider()
                                    Paragraph(R.string.privacy)
                                    Divider()
                                    Paragraph(R.string.adaptive_sleep)
                                }
                                GlassCard { ActionRow(R.string.source, R.string.source_details, onGithub) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ControlModeCard(mode: ControlMode, onChange: (ControlMode) -> Unit) {
    GlassCard {
        Text(stringResource(R.string.control_mode), Modifier.padding(start = 18.dp, top = 17.dp),
            fontWeight = FontWeight.Medium)
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((option, label) in listOf(ControlMode.EYES to R.string.control_eyes, ControlMode.HEAD to R.string.control_head)) {
                FilterChip(selected = mode == option, onClick = { onChange(option) },
                    label = { Text(stringResource(label)) })
            }
        }
        Paragraph(if (mode == ControlMode.HEAD) R.string.control_head_details else R.string.control_eyes_details)
    }
}

@Composable
private fun Hero(status: EyeStatus, onPrimary: () -> Unit, onCalibration: () -> Unit) {
    val active = CameraTrackingService.active(status.camera)
    val color = if (active && !status.paused) Color(0xFF8DF3CA) else Color(0xFFA7BBDF)
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(34.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF142448), Color(0xFF10203D), Color(0xFF142F58)))),
    ) {
        Box(
            Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 4.dp)
                .size(168.dp).blur(26.dp).background(Color(0x66599AFF), CircleShape),
        )
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val narrow = maxWidth < 336.dp
            val showGraphic = maxWidth >= 280.dp
            if (showGraphic) {
                EyeGraphic(Modifier.align(Alignment.TopEnd).padding(top = 28.dp, end = 10.dp)
                    .size(if (narrow) 88.dp else 120.dp), active)
            }
            Column(
                Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(7.dp).background(color, CircleShape))
                    Text(stringResource(cameraLabel(status)), color = color,
                        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                }
                Text(stringResource(R.string.hero_title), Modifier.fillMaxWidth(if (showGraphic) .78f else 1f),
                    color = Color(0xFFF0F6FF), fontSize = 27.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold)
                Text(stringResource(if (!status.connected) R.string.hero_setup else R.string.hero_local),
                    Modifier.fillMaxWidth(if (showGraphic) .78f else 1f),
                    color = Color(0xFFB7C9E7), fontSize = 13.sp, lineHeight = 19.sp)
                Row(
                    Modifier.fillMaxWidth().padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = onPrimary,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD8E8FF),
                            contentColor = Color(0xFF142D51)),
                    ) { Text(stringResource(if (active) R.string.stop else if (status.connected) R.string.start else R.string.setup)) }
                    Box(Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onCalibration)
                        .padding(vertical = 10.dp, horizontal = 8.dp)) {
                        Text(stringResource(R.string.calibration), color = Color(0xFFBDD7FF),
                            style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun EyeGraphic(modifier: Modifier, active: Boolean) {
    val scale by animateFloatAsState(if (active) .98f else .86f, spring(dampingRatio = .58f), label = "iris")
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val blue = Color(0xFF7FB9FF)
        drawCircle(blue.copy(alpha = .14f), w * .46f, style = Stroke(w * .009f))
        drawCircle(blue.copy(alpha = .24f), w * .38f, style = Stroke(w * .008f))
        drawCircle(blue.copy(alpha = .18f), w * .11f, Offset(w * .83f, h * .21f))
        val eye = Path().apply {
            moveTo(w * .12f, h * .51f)
            cubicTo(w * .34f, h * .19f, w * .65f, h * .19f, w * .88f, h * .51f)
            cubicTo(w * .67f, h * .81f, w * .34f, h * .81f, w * .12f, h * .51f)
            close()
        }
        drawPath(eye, blue.copy(alpha = .11f))
        drawPath(eye, Color(0xFFB4DBFF), style = Stroke(w * .018f))
        drawCircle(blue.copy(alpha = .23f), w * .21f * scale)
        drawCircle(blue, w * .17f * scale, style = Stroke(w * .018f))
        drawCircle(Color(0xFFD2EDFF), w * .065f)
        drawCircle(Color.White, w * .022f, Offset(w * .54f, h * .45f))
    }
}

@Composable
private fun GlassCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = .88f)),
        content = content,
    )
}

@Composable
private fun Heading(label: Int) {
    Text(stringResource(label), Modifier.padding(start = 6.dp, top = 4.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun NavRow(page: Page, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(38.dp).background(Color(page.tint).copy(alpha = .16f), RoundedCornerShape(13.dp)),
            contentAlignment = Alignment.Center) {
            Text(page.mark, color = MaterialTheme.colorScheme.primary, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(page.title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(stringResource(page.caption), color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall)
        }
        Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 24.sp)
    }
}

@Composable
private fun Divider() = HorizontalDivider(Modifier.padding(horizontal = 16.dp),
    color = MaterialTheme.colorScheme.onSurface.copy(alpha = .07f))

@Composable
private fun ActionRow(title: Int, description: Int, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 18.dp, vertical = 15.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), fontWeight = FontWeight.Medium)
            Text(stringResource(description), color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall)
        }
        Text("›", color = MaterialTheme.colorScheme.primary, fontSize = 26.sp)
    }
}

@Composable
private fun Toggle(title: Int, description: Int, checked: Boolean, change: () -> Unit, enabled: Boolean = true) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch) { change() }
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), fontWeight = FontWeight.Medium)
            Text(stringResource(description), color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun Tune(title: Int, value: String, setting: Float, range: ClosedFloatingPointRange<Float>,
    steps: Int = 0, onChange: (Float) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 14.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(title), fontWeight = FontWeight.Medium)
            Text(value, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        }
        Slider(setting, onChange, valueRange = range, steps = steps)
    }
}

@Composable
private fun Metric(label: Int, value: String) {
    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Paragraph(text: Int) {
    Text(stringResource(text), Modifier.padding(horizontal = 18.dp, vertical = 15.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun CursorPreview(radius: Int) {
    val accent = MaterialTheme.colorScheme.primary
    val sizeDp by animateFloatAsState(radius.toFloat(), spring(dampingRatio = .66f), label = "cursor size")
    Canvas(Modifier.fillMaxWidth().height(104.dp)) {
        val r = sizeDp.dp.toPx() / 2
        drawCircle(accent.copy(alpha = .15f), r + 8.dp.toPx())
        drawCircle(accent, r, style = Stroke(2.dp.toPx()))
        drawArc(accent.copy(alpha = .78f), -90f, 232f, false,
            topLeft = Offset(center.x - r, center.y - r), size = Size(r * 2, r * 2),
            style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
        drawCircle(accent, 2.dp.toPx())
    }
}

private fun cameraLabel(status: EyeStatus): Int = when (status.camera) {
    CameraPhase.OFF -> R.string.inactive
    CameraPhase.STARTING -> R.string.starting
    CameraPhase.ACTIVE -> if (status.paused) R.string.paused else R.string.active
    CameraPhase.BUSY -> R.string.camera_busy
    CameraPhase.ERROR -> R.string.camera_error
}

private fun calibrationLabel(status: EyeStatus): Int = when (status.calibration) {
    CalibrationStatus.IDLE -> if (status.calibrated) R.string.calibrated else R.string.calibration_needed
    CalibrationStatus.RUNNING -> R.string.calibrating
    CalibrationStatus.SAVED -> R.string.calibrated
    CalibrationStatus.INVALID -> R.string.calibration_invalid
    CalibrationStatus.TIMED_OUT -> R.string.calibration_timeout
}

private fun signalLabel(signal: Signal): Int = when (signal) {
    Signal.WAITING -> R.string.waiting
    Signal.GOOD -> R.string.signal_good
    Signal.NO_FACE -> R.string.signal_face
    Signal.BLINK -> R.string.signal_blink
    Signal.LIGHT -> R.string.signal_light
    Signal.DISTANCE -> R.string.signal_distance
    Signal.ANGLE -> R.string.signal_angle
}
