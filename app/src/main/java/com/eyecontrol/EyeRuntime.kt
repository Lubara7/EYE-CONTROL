package com.eyecontrol

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import com.eyecontrol.gaze.GazeProfile
import com.eyecontrol.gaze.HeadSwipe
import com.eyecontrol.gaze.Reading
import com.eyecontrol.gaze.Signal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

enum class ControlMode { EYES, HEAD }

data class EyeSettings(
    val sensitivity: Float = 1.05f,
    val cursorDp: Int = 34,
    val eyesDwell: Boolean = true,
    val headDwell: Boolean = false,
    val dwellMs: Int = 850,
    val snapToItems: Boolean = true,
    val mode: ControlMode = ControlMode.HEAD,
    val headFlicks: Boolean = true,
) {
    val swipeOnly get() = mode == ControlMode.HEAD && headFlicks
    val dwell get() = if (mode == ControlMode.EYES) eyesDwell else headDwell

    fun withDwell(enabled: Boolean) = when (mode) {
        ControlMode.EYES -> copy(eyesDwell = enabled)
        ControlMode.HEAD -> copy(headDwell = enabled)
    }
}

enum class CameraPhase { OFF, STARTING, ACTIVE, BUSY, ERROR }
enum class CalibrationStatus { IDLE, RUNNING, SAVED, INVALID, TIMED_OUT }
enum class ActionFeedback { NONE, BLOCKED }

data class EyeStatus(
    val connected: Boolean = false,
    val camera: CameraPhase = CameraPhase.OFF,
    val cameraError: String? = null,
    val reading: Reading = Reading(Signal.WAITING),
    val paused: Boolean = false,
    val calibrated: Boolean = false,
    val practicedDirection: HeadSwipe.Direction? = null,
    val calibration: CalibrationStatus = CalibrationStatus.IDLE,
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
        val modeName = p.getString("controlMode", null)
        val mode = ControlMode.entries.firstOrNull { it.name == modeName }
            ?: when {
                p.getBoolean("headSwipes", false) -> ControlMode.HEAD
                p.contains("headSwipes") || p.all.keys.any { it.startsWith("calibration-") } -> ControlMode.EYES
                else -> defaults.mode
            }
        settings.value = EyeSettings(
            sensitivity = p.getFloat("sensitivity", defaults.sensitivity).coerceIn(.65f, 1.55f),
            cursorDp = p.getInt("cursorDp", defaults.cursorDp).coerceIn(20, 64),
            eyesDwell = p.getBoolean("eyesDwell", defaults.eyesDwell),
            headDwell = p.getBoolean("headDwell",
                p.getBoolean("doubleBlinkTapDefault", false) && p.getBoolean("dwell", defaults.headDwell)),
            dwellMs = p.getInt("dwellMs", defaults.dwellMs).coerceIn(600, 1600),
            snapToItems = p.getBoolean("snapToItems", defaults.snapToItems),
            mode = mode,
            headFlicks = p.getBoolean("headFlicks", true),
        )
    }

    fun edit(transform: (EyeSettings) -> EyeSettings) {
        val s = transform(settings.value)
        settings.value = s
        preferences.edit().putFloat("sensitivity", s.sensitivity).putInt("cursorDp", s.cursorDp)
            .putBoolean("eyesDwell", s.eyesDwell).putBoolean("headDwell", s.headDwell)
            .putInt("dwellMs", s.dwellMs).putBoolean("snapToItems", s.snapToItems)
            .putString("controlMode", s.mode.name).putBoolean("headFlicks", s.headFlicks).apply()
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
