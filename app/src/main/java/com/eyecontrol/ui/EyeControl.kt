package com.eyecontrol.ui

import android.app.Activity
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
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
import com.eyecontrol.gaze.HeadSwipe
import kotlin.math.roundToInt

private enum class Page(val title: Int) {
    HOME(R.string.app_name), OPTIONS(R.string.options), GUIDE(R.string.guide),
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EyeControl(
    status: EyeStatus,
    prefs: EyeSettings,
    editing: ((EyeSettings) -> EyeSettings) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onCalibration: () -> Unit,
    onRecenter: () -> Unit,
    onAccessibility: () -> Unit,
    onAppSettings: () -> Unit,
    onBattery: () -> Unit,
    onAddTile: () -> Unit,
    onPause: () -> Unit,
) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val base = if (dark) darkColorScheme(
        primary = Color(0xFFA8CBFF), onPrimary = Color(0xFF122C51), background = Color(0xFF10131C),
        surface = Color(0xFF1A202E), surfaceVariant = Color(0xFF253047),
        onSurface = Color(0xFFE7EEFC), onSurfaceVariant = Color(0xFFACB9D2),
    ) else lightColorScheme(
        primary = Color(0xFF185CA9), onPrimary = Color.White, background = Color(0xFFF0F4FA),
        surface = Color(0xFFFBFCFF), surfaceVariant = Color(0xFFE5EDFA),
        onSurface = Color(0xFF182238), onSurfaceVariant = Color(0xFF4E607A),
    )
    val colors = if (Build.VERSION.SDK_INT >= 31) {
        val system = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        base.copy(primary = system.primary, onPrimary = system.onPrimary,
            primaryContainer = system.primaryContainer, onPrimaryContainer = system.onPrimaryContainer)
    } else base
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
    val page = Page.entries.firstOrNull { it.name == pageName } ?: Page.HOME
    val calibrating = status.calibration == CalibrationStatus.RUNNING
    val swipeOnly = prefs.swipeOnly
    val online = status.camera == CameraPhase.ACTIVE
    val session = CameraTrackingService.active(status.camera)
    val hasAim = online && (prefs.mode == ControlMode.HEAD || status.calibrated)
    BackHandler(enabled = page != Page.HOME && !calibrating) { pageName = Page.HOME.name }
    MaterialExpressiveTheme(colorScheme = colors, motionScheme = MotionScheme.expressive()) {
        val motion = MaterialTheme.motionScheme
        GlisseBackdrop(dark) {
            AnimatedContent(page, transitionSpec = {
                fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec())
            }, label = "navigation") { visible ->
                Box(
                    Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Column(
                        Modifier.widthIn(max = 570.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                            .padding(start = 22.dp, end = 22.dp, top = 14.dp, bottom = 32.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        if (visible != Page.HOME) {
                            TextButton(onClick = { pageName = Page.HOME.name }) { Text(stringResource(R.string.back)) }
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(visible.title), Modifier.weight(1f), style = MaterialTheme.typography.headlineLarge,
                                fontWeight = FontWeight.SemiBold)
                            if (visible == Page.HOME) {
                                TextButton(onClick = { pageName = Page.OPTIONS.name }) { Text(stringResource(R.string.options)) }
                            }
                        }
                        when (visible) {
                            Page.HOME -> {
                                val (action, callback) = when {
                                    !status.connected -> R.string.enable_accessibility to onAccessibility
                                    calibrating -> R.string.cancel to onCalibration
                                    session && !online -> R.string.stop to onStop
                                    online && !hasAim -> R.string.start_calibration to onCalibration
                                    online -> (if (status.paused) R.string.resume else R.string.pause) to onPause
                                    else -> R.string.start to onStart
                                }
                                ModePicker(prefs) { mode -> editing { it.copy(mode = mode) } }
                                SessionCard(status, prefs, hasAim, action, callback,
                                    if (session && online) onStop else null)
                                if (hasAim && !calibrating) {
                                    val head = prefs.mode == ControlMode.HEAD
                                    TextButton(onClick = if (head) onRecenter else onCalibration) {
                                        Text(stringResource(if (head) R.string.recenter_head else R.string.recalibrate))
                                    }
                                }
                                TextButton(onClick = { pageName = Page.GUIDE.name }) { Text(stringResource(R.string.guide)) }
                            }
                            Page.OPTIONS -> {
                                if (prefs.mode == ControlMode.HEAD) {
                                    Panel {
                                        SettingSwitch(R.string.head_pointer, R.string.head_pointer_details, !swipeOnly) { enabled ->
                                            editing { it.copy(headFlicks = !enabled) }
                                        }
                                    }
                                }
                                if (!swipeOnly) PointerSettings(prefs, editing)
                                Panel {
                                    TextButton(onClick = onAppSettings) { Text(stringResource(R.string.app_permissions)) }
                                    TextButton(onClick = onBattery) { Text(stringResource(R.string.battery_settings)) }
                                    TextButton(onClick = onAddTile) { Text(stringResource(R.string.add_tile)) }
                                }
                                BodyText(R.string.privacy)
                                Text(stringResource(R.string.app_version, BuildConfig.VERSION_NAME),
                                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                            }
                            Page.GUIDE -> {
                                if (hasAim && !status.paused && !swipeOnly) {
                                    var tried by rememberSaveable { mutableStateOf(false) }
                                    Button(onClick = { tried = true }, modifier = Modifier.fillMaxWidth()) {
                                        Text(stringResource(if (tried) R.string.practice_done else R.string.practice_tap))
                                    }
                                }
                                Panel {
                                    GuideSection(R.string.guide_setup, R.string.simple_setup)
                                    Rule()
                                    GuideSection(if (prefs.mode == ControlMode.HEAD) R.string.control_head else R.string.control_eyes,
                                        when {
                                            swipeOnly -> R.string.simple_guide_head
                                            prefs.mode == ControlMode.HEAD -> R.string.head_pointer_guide
                                            else -> R.string.simple_guide_eyes
                                        })
                                    if (!swipeOnly) {
                                        Rule()
                                        GuideSection(R.string.simple_tap, if (prefs.dwell) R.string.simple_guide_dwell else R.string.guide_blink)
                                    }
                                    Rule()
                                    GuideSection(R.string.tiktok, when {
                                        swipeOnly -> R.string.simple_tiktok_head
                                        prefs.mode == ControlMode.HEAD -> R.string.head_pointer_feed
                                        else -> R.string.simple_tiktok_eyes
                                    })
                                }
                                Panel {
                                    GuideSection(R.string.guide_trouble_title, R.string.simple_troubleshooting)
                                    status.cameraError?.let { error ->
                                        Text(error, Modifier.padding(horizontal = 13.dp),
                                            color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                                    }
                                    TextButton(onClick = onAccessibility) { Text(stringResource(R.string.open_accessibility)) }
                                    TextButton(onClick = onAppSettings) { Text(stringResource(R.string.app_permissions)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SessionCard(
    status: EyeStatus, prefs: EyeSettings, hasAim: Boolean,
    action: Int, onAction: () -> Unit, onStop: (() -> Unit)?,
) {
    val started = status.camera == CameraPhase.ACTIVE
    val label = when {
        !status.connected -> R.string.guide_setup
        status.calibration == CalibrationStatus.RUNNING -> R.string.calibrating
        status.paused -> R.string.paused
        status.camera == CameraPhase.STARTING -> R.string.starting
        status.camera == CameraPhase.BUSY -> R.string.camera_busy
        status.camera == CameraPhase.ERROR -> R.string.camera_error
        started && !hasAim -> R.string.calibration_needed
        started -> R.string.active
        else -> R.string.session_off
    }
    val detail = when {
        !status.connected -> R.string.hero_setup
        status.camera == CameraPhase.ERROR || status.camera == CameraPhase.BUSY -> R.string.simple_camera_busy
        status.calibration == CalibrationStatus.INVALID -> R.string.calibration_invalid
        status.calibration == CalibrationStatus.TIMED_OUT -> R.string.calibration_timeout
        status.paused -> R.string.simple_pause_details
        status.feedback == ActionFeedback.BLOCKED -> R.string.gesture_blocked
        started && status.reading.signal == Signal.LIGHT -> R.string.signal_light
        started && status.reading.signal == Signal.NO_FACE -> R.string.signal_face
        started && status.reading.signal == Signal.DISTANCE -> R.string.signal_distance
        started && status.reading.headPose == null && status.reading.signal == Signal.ANGLE -> R.string.signal_angle
        started && !hasAim -> R.string.calibration_instructions
        prefs.swipeOnly && started && status.practicedDirection != null -> R.string.head_practice_done
        prefs.swipeOnly && started -> R.string.head_practice
        prefs.swipeOnly -> R.string.control_head_details
        prefs.mode == ControlMode.HEAD -> R.string.head_pointer_guide
        else -> R.string.control_eyes_details
    }
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().glisseSurface(32.dp, colors.surface, frost = .56f)) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(stringResource(label), color = colors.onSurface, style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold)
                    Text(stringResource(detail), color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
                }
                if (prefs.swipeOnly) {
                    status.practicedDirection?.let { direction ->
                        val label = when (direction) {
                            HeadSwipe.Direction.LEFT -> R.string.swipe_left
                            HeadSwipe.Direction.RIGHT -> R.string.swipe_right
                            HeadSwipe.Direction.UP -> R.string.swipe_up
                            HeadSwipe.Direction.DOWN -> R.string.swipe_down
                        }
                        val description = stringResource(label)
                        Text(direction.glyph, modifier = Modifier.padding(horizontal = 10.dp)
                            .clearAndSetSemantics { contentDescription = description },
                            color = colors.primary, style = MaterialTheme.typography.displaySmall)
                    }
                } else EyeGraphic(Modifier.size(78.dp), started && !status.paused)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onAction, shapes = ButtonDefaults.shapes()) { Text(stringResource(action)) }
                if (onStop != null) {
                    TextButton(onClick = onStop) {
                        Text(stringResource(R.string.stop))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ModePicker(prefs: EyeSettings, onChange: (ControlMode) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    BoxWithConstraints(Modifier.fillMaxWidth().glisseSurface(29.dp, colors.surface, frost = .46f).padding(5.dp)) {
        val segmentWidth = maxWidth / 2
        val shift by animateDpAsState(if (prefs.mode == ControlMode.HEAD) 0.dp else segmentWidth,
            motion.fastSpatialSpec(), label = "control mode")
        Box(Modifier.matchParentSize()) {
            Box(Modifier.offset { IntOffset(shift.roundToPx(), 0) }.width(segmentWidth).fillMaxHeight()
                .glisseSurface(24.dp, colors.primaryContainer, frost = .73f))
        }
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            for (option in listOf(ControlMode.HEAD, ControlMode.EYES)) {
                val head = option == ControlMode.HEAD
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(24.dp))
                        .selectable(option == prefs.mode, role = Role.RadioButton) { onChange(option) }
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(stringResource(if (head) R.string.control_head else R.string.control_eyes),
                        color = colors.onSurface, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(when {
                        head && !prefs.headFlicks -> R.string.head_pointer
                        head -> R.string.mode_head_caption
                        else -> R.string.mode_eyes_caption
                    }),
                        color = colors.onSurface, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun PointerSettings(prefs: EyeSettings, editing: ((EyeSettings) -> EyeSettings) -> Unit) {
    Panel {
        SettingSwitch(R.string.dwell, R.string.simple_dwell_details, prefs.dwell) { enabled ->
            editing { it.withDwell(enabled) }
        }
        if (prefs.dwell || prefs.mode == ControlMode.EYES) {
            ControlSlider(R.string.dwell_time, stringResource(R.string.dwell_ms, prefs.dwellMs),
                prefs.dwellMs.toFloat(), 600f..1600f) { value ->
                editing { it.copy(dwellMs = (value / 50f).roundToInt() * 50) }
            }
        }
        Rule()
        SettingSwitch(R.string.snap_items, R.string.snap_items_details, prefs.snapToItems) { enabled ->
            editing { it.copy(snapToItems = enabled) }
        }
        Rule()
        ControlSlider(R.string.cursor_size, stringResource(R.string.dp_value, prefs.cursorDp),
            prefs.cursorDp.toFloat(), 20f..64f) { editing { s -> s.copy(cursorDp = it.roundToInt()) } }
        ControlSlider(R.string.sensitivity, "${(prefs.sensitivity * 100).roundToInt()}%",
            prefs.sensitivity, .65f..1.55f) { editing { s -> s.copy(sensitivity = it) } }
    }
}

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().glisseSurface(24.dp, MaterialTheme.colorScheme.surface, frost = .65f).padding(5.dp),
        content = content)
}

@Composable
private fun Rule() {
    HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .08f))
}

@Composable
private fun GuideSection(title: Int, details: Int) {
    Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(stringResource(title), fontWeight = FontWeight.SemiBold)
        BodyText(details)
    }
}

@Composable
private fun BodyText(id: Int) {
    Text(stringResource(id), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun SettingSwitch(title: Int, details: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(13.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(title), fontWeight = FontWeight.Medium)
            BodyText(details)
        }
        Switch(checked, onCheckedChange = null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ControlSlider(title: Int, label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    val state = remember(range) { SliderState(value = value, trackRange = range) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 7.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(title), fontWeight = FontWeight.Medium)
            Text(label, color = MaterialTheme.colorScheme.primary)
        }
        Slider(state, onValueChange = {
            state.value = it
            onChange(it)
        }, onValueChangeFinished = null)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EyeGraphic(modifier: Modifier, active: Boolean) {
    val scale by animateFloatAsState(if (active) .98f else .86f,
        MaterialTheme.motionScheme.defaultSpatialSpec(), label = "iris")
    val blue = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val w = size.width
        val h = size.height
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
        drawPath(eye, blue, style = Stroke(w * .018f))
        drawCircle(blue.copy(alpha = .23f), w * .21f * scale)
        drawCircle(blue, w * .17f * scale, style = Stroke(w * .018f))
        drawCircle(blue, w * .065f)
        drawCircle(Color.White, w * .022f, Offset(w * .54f, h * .45f))
    }
}
