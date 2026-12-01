package com.eyecontrol

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class EyeTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        refresh()
    }

    override fun onClick() {
        super.onClick()
        if (CameraTrackingService.active(EyeRuntime.status.value.camera)) {
            EyeRuntime.emergencyStop?.invoke() ?: stopService(Intent(this, CameraTrackingService::class.java))
            qsTile?.apply {
                state = Tile.STATE_INACTIVE
                updateTile()
            }
            return
        }
        val activity = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 30, activity, PendingIntent.FLAG_IMMUTABLE))
        } else {
            openLegacy(activity)
        }
    }

    @Suppress("DEPRECATION")
    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openLegacy(activity: Intent) {
        // Called only on Android 13 and earlier, where the PendingIntent overload is unavailable.
        startActivityAndCollapse(activity)
    }

    private fun refresh() {
        qsTile?.apply {
            val active = CameraTrackingService.active(EyeRuntime.status.value.camera)
            state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            if (Build.VERSION.SDK_INT >= 29) subtitle = getString(if (active) R.string.stop else R.string.open_app)
            updateTile()
        }
    }
}
