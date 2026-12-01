package com.eyecontrol

import android.Manifest
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.update

class MainActivity : ComponentActivity() {
    private var startWhenVisible = false
    private var waitingForCalibration = false
    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) withNotifications()
        else toast(R.string.camera_denied)
    }
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { queueStart() }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        EyeRuntime.initialize(this)
        waitingForCalibration = savedInstanceState?.getBoolean("calibrate") ?: false
        startWhenVisible = savedInstanceState?.getBoolean("pendingStart") ?: false
        splash.setOnExitAnimationListener { splashView ->
            splashView.iconView.animate().scaleX(1.16f).scaleY(1.16f).setDuration(220).start()
            splashView.view.animate().alpha(0f).setDuration(245).withEndAction(splashView::remove).start()
        }
        setContent {
            val status by EyeRuntime.status.collectAsStateWithLifecycle()
            val prefs by EyeRuntime.settings.collectAsStateWithLifecycle()
            BackHandler(enabled = status.calibration == CalibrationStatus.RUNNING) {
                EyeRuntime.cancelCalibration?.invoke()
            }
            com.eyecontrol.ui.EyeControl(
                status = status,
                prefs = prefs,
                editing = EyeRuntime::edit,
                onTracking = {
                    if (CameraTrackingService.active(EyeRuntime.status.value.camera)) stop()
                    else prepare(false)
                },
                onCalibration = {
                    if (EyeRuntime.status.value.calibration == CalibrationStatus.RUNNING) {
                        EyeRuntime.cancelCalibration?.invoke()
                    } else {
                        EyeRuntime.edit { it.copy(mode = ControlMode.EYES) }
                        if (EyeRuntime.status.value.camera == CameraPhase.ACTIVE) {
                            EyeRuntime.requestCalibration?.invoke()
                        } else prepare(true)
                    }
                },
                onRecenter = { EyeRuntime.recenterHead?.invoke() },
                onAccessibility = { open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                onAppSettings = { open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri())) },
                onBattery = { open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) },
                onAddTile = ::addTile,
                onPause = { EyeRuntime.pause(!EyeRuntime.status.value.paused) },
                onGithub = { open(Intent(Intent.ACTION_VIEW, "https://github.com/Lubara7/EYE-CONTROL".toUri())) },
            )
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("calibrate", waitingForCalibration)
        outState.putBoolean("pendingStart", startWhenVisible)
        super.onSaveInstanceState(outState)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) startTracking()
    }

    override fun onPostResume() {
        super.onPostResume()
        if (hasWindowFocus()) startTracking()
    }

    private fun prepare(calibrate: Boolean) {
        if (!EyeRuntime.status.value.connected) {
            open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            return
        }
        waitingForCalibration = calibrate
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            withNotifications()
        } else cameraPermission.launch(Manifest.permission.CAMERA)
    }

    private fun withNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED &&
            !getPreferences(MODE_PRIVATE).getBoolean("notificationsAsked", false)
        ) {
            getPreferences(MODE_PRIVATE).edit { putBoolean("notificationsAsked", true) }
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else queueStart()
    }

    private fun queueStart() {
        startWhenVisible = true
        if (hasWindowFocus()) startTracking()
    }

    private fun startTracking() {
        if (!startWhenVisible || isFinishing) return
        startWhenVisible = false
        try {
            ContextCompat.startForegroundService(this, Intent(this, CameraTrackingService::class.java))
            if (waitingForCalibration) EyeRuntime.requestCalibration?.invoke()
        } catch (e: RuntimeException) {
            EyeRuntime.status.update { it.copy(camera = CameraPhase.ERROR, cameraError = e.javaClass.simpleName) }
        } finally {
            waitingForCalibration = false
        }
    }

    private fun stop() {
        EyeRuntime.emergencyStop?.invoke() ?: stopService(Intent(this, CameraTrackingService::class.java))
    }

    private fun addTile() {
        if (Build.VERSION.SDK_INT < 33) {
            toast(R.string.tile_manual)
            return
        }
        val manager = getSystemService(StatusBarManager::class.java)
        manager.requestAddTileService(
            ComponentName(this, EyeTile::class.java), getString(R.string.app_name),
            Icon.createWithResource(this, R.drawable.ic_eye), ContextCompat.getMainExecutor(this),
        ) { result ->
            if (result != StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED &&
                result != StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED
            ) toast(R.string.tile_manual)
        }
    }

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: android.content.ActivityNotFoundException) {
            toast(R.string.action_unavailable)
        }
    }

    private fun toast(text: Int) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
}
