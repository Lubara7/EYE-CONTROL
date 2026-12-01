package com.eyecontrol

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import com.eyecontrol.gaze.GazeProfile
import com.eyecontrol.gaze.Reading
import com.eyecontrol.gaze.Signal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

enum class ControlMode { EYES, HEAD }

data class EyeSettings(
    val sensitivity: Float = 1.05f,
    val smoothing: Float = .54f,
    val dwellMs: Int = 850,
    val cursorDp: Int = 34,
    val dwell: Boolean = false,
    val snap: Boolean = true,
    val autoCalibrate: Boolean = true,
    val haptics: Boolean = true,
    val edgeScroll: Boolean = false,
    val mode: ControlMode = ControlMode.EYES,
    val headHorizontalSwipes: Boolean = true,
    val headVerticalSwipes: Boolean = false,
    val headSwipeDegrees: Int = 12,
    val tiktok: Boolean = false,
    val topZone: Float = .21f,
    val bottomZone: Float = .21f,
    val videoDwellMs: Int = 950,
    val fps: Int = 20,
    val theme: Int = 0,
    val dynamic: Boolean = true,
)

enum class CameraPhase { OFF, STARTING, ACTIVE, BUSY, ERROR }
enum class CalibrationStatus { IDLE, RUNNING, SAVED, INVALID, TIMED_OUT }
enum class ActionFeedback { NONE, UNAVAILABLE, BLOCKED }

data class EyeStatus(
    val connected: Boolean = false,
    val camera: CameraPhase = CameraPhase.OFF,
    val cameraError: String? = null,
    val reading: Reading = Reading(Signal.WAITING),
    val paused: Boolean = false,
    val calibrated: Boolean = false,
    val calibration: CalibrationStatus = CalibrationStatus.IDLE,
    val tiktokFeed: Boolean = false,
    val feedback: ActionFeedback = ActionFeedback.NONE,
)

object EyeRuntime {
    val settings = MutableStateFlow(EyeSettings())
    val status = MutableStateFlow(EyeStatus())
    val readings = MutableStateFlow(Reading(Signal.WAITING))
    var accentColor: Int = Color.rgb(115, 173, 255)
    var requestCalibration: (() -> Unit)? = null
    var recenterHead: (() -> Unit)? = null
    var cancelCalibration: (() -> Unit)? = null
    var emergencyStop: (() -> Unit)? = null

    private lateinit var preferences: SharedPreferences

    fun initialize(context: Context) {
        if (::preferences.isInitialized) return
        preferences = context.applicationContext.getSharedPreferences("eyecontrol", Context.MODE_PRIVATE)
        val p = preferences
        val defaults = EyeSettings()
        val savedHeadAngle = p.getInt("headSwipeDegrees", defaults.headSwipeDegrees)
        val headAngle = if (!p.getBoolean("quickHeadSwipes", false) && savedHeadAngle == 18) {
            defaults.headSwipeDegrees
        } else savedHeadAngle.coerceIn(10, 30)
        val mode = ControlMode.entries.firstOrNull { it.name == p.getString("controlMode", null) }
            ?: if (p.getBoolean("headSwipes", false)) ControlMode.HEAD else ControlMode.EYES
        val dwell = p.getBoolean("doubleBlinkTapDefault", false) && p.getBoolean("dwell", defaults.dwell)
        p.edit().putBoolean("quickHeadSwipes", true).putInt("headSwipeDegrees", headAngle)
            .putString("controlMode", mode.name).putBoolean("doubleBlinkTapDefault", true).putBoolean("dwell", dwell)
            .apply()
        settings.value = EyeSettings(
            sensitivity = p.getFloat("sensitivity", defaults.sensitivity),
            smoothing = p.getFloat("smoothing", defaults.smoothing),
            dwellMs = p.getInt("dwellMs", defaults.dwellMs),
            cursorDp = p.getInt("cursorDp", defaults.cursorDp),
            dwell = dwell,
            snap = p.getBoolean("snap", defaults.snap),
            autoCalibrate = p.getBoolean("autoCalibrate", defaults.autoCalibrate),
            haptics = p.getBoolean("haptics", defaults.haptics),
            edgeScroll = p.getBoolean("edgeScroll", defaults.edgeScroll),
            mode = mode,
            headHorizontalSwipes = p.getBoolean("headHorizontalSwipes", defaults.headHorizontalSwipes),
            headVerticalSwipes = p.getBoolean("headVerticalSwipes", defaults.headVerticalSwipes),
            headSwipeDegrees = headAngle,
            tiktok = p.getBoolean("tiktok", defaults.tiktok),
            topZone = p.getFloat("topZone", defaults.topZone),
            bottomZone = p.getFloat("bottomZone", defaults.bottomZone),
            videoDwellMs = p.getInt("videoDwellMs", defaults.videoDwellMs),
            fps = p.getInt("fps", defaults.fps),
            theme = p.getInt("theme", defaults.theme),
            dynamic = p.getBoolean("dynamic", defaults.dynamic),
        )
    }

    fun edit(transform: (EyeSettings) -> EyeSettings) {
        val s = transform(settings.value)
        settings.value = s
        preferences.edit().putFloat("sensitivity", s.sensitivity).putFloat("smoothing", s.smoothing)
            .putInt("dwellMs", s.dwellMs).putInt("cursorDp", s.cursorDp).putBoolean("dwell", s.dwell)
            .putBoolean("snap", s.snap).putBoolean("autoCalibrate", s.autoCalibrate)
            .putBoolean("haptics", s.haptics).putBoolean("edgeScroll", s.edgeScroll)
            .putString("controlMode", s.mode.name).putInt("headSwipeDegrees", s.headSwipeDegrees)
            .putBoolean("headHorizontalSwipes", s.headHorizontalSwipes)
            .putBoolean("headVerticalSwipes", s.headVerticalSwipes)
            .putBoolean("tiktok", s.tiktok).putFloat("topZone", s.topZone)
            .putFloat("bottomZone", s.bottomZone).putInt("videoDwellMs", s.videoDwellMs)
            .putInt("fps", s.fps).putInt("theme", s.theme).putBoolean("dynamic", s.dynamic)
            .apply()
    }

    fun loadProfile(display: String): GazeProfile? {
        val exact = "calibration-v2-$display"
        readProfile(exact)?.let { return it }

        val rotation = display.substringBefore('-')
        val aspect = viewportAspect(display.substringAfter('-')) ?: return null
        val prefix = "calibration-v2-$rotation-"
        return preferences.all.keys.asSequence()
            .filter { it != exact && it.startsWith(prefix) }
            .mapNotNull { key ->
                viewportAspect(key.removePrefix(prefix))?.let { ratio ->
                    key to kotlin.math.abs(ratio / aspect - 1f)
                }
            }
            .filter { it.second <= .08f }
            .sortedBy { it.second }
            .firstNotNullOfOrNull { readProfile(it.first) }
    }

    private fun viewportAspect(dimensions: String): Float? {
        val width = dimensions.substringBefore('x').toIntOrNull() ?: return null
        val height = dimensions.substringAfter('x').toIntOrNull() ?: return null
        return if (width > 0 && height > 0) width.toFloat() / height else null
    }

    private fun readProfile(key: String): GazeProfile? = runCatching {
        val json = JSONObject(preferences.getString(key, null) ?: return null)
        fun doubles(key: String) = json.getJSONArray(key).let { values ->
            List(values.length()) { values.getDouble(it) }
        }
        val x = doubles("x")
        val y = doubles("y")
        val pose = doubles("pose")
        if (x.size != GazeProfile.FEATURE_COUNT || y.size != GazeProfile.FEATURE_COUNT ||
            pose.size != 5 || (x + y + pose).any { !it.isFinite() }
        ) return null
        GazeProfile(x, y, pose.map(Double::toFloat))
    }.getOrNull()

    fun saveProfile(display: String, profile: GazeProfile) {
        val json = JSONObject().put("x", JSONArray(profile.horizontal))
            .put("y", JSONArray(profile.vertical)).put("pose", JSONArray(profile.neutralPose))
        preferences.edit().putString("calibration-v2-$display", json.toString()).apply()
    }

    fun pause(pause: Boolean) {
        status.update { it.copy(paused = pause, feedback = ActionFeedback.NONE) }
    }
}
