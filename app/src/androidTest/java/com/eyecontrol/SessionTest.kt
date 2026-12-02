package com.eyecontrol

import android.app.UiAutomation
import android.content.ComponentName
import android.content.Intent
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.eyecontrol.gaze.HeadPose
import com.eyecontrol.gaze.Reading
import com.eyecontrol.gaze.Signal
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SessionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val ui = instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
    private val context = instrumentation.targetContext

    @Test
    fun startsCameraPausesAndDeliversDirectionalSwipesToAnotherApplication() {
        val app = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        // Instrumentation restarts the target process. Bind the service after the restart on this test AVD.
        val setting = "secure enabled_accessibility_services"
        val previous = shell("settings get $setting").takeUnless { it == "null" }.orEmpty()
        val component = ComponentName(context, EyeService::class.java).flattenToString()
        val enabled = previous.split(':').filter { it.isNotBlank() && it != component }
        fun setServices(services: List<String>) {
            if (services.isEmpty()) shell("settings delete $setting")
            else shell("settings put $setting ${services.joinToString(":")}")
        }
        try {
            setServices(enabled)
            setServices(enabled + component)
            await("Accessibility service connected", 30000) { EyeRuntime.status.value.connected }
            click(R.string.start)
            await("CameraX opened the front camera and MediaPipe processed a frame", 60000) {
                EyeRuntime.status.value.camera == CameraPhase.ACTIVE && EyeRuntime.readings.value.signal != Signal.WAITING
            }
            click(R.string.pause)
            await("Session paused") { EyeRuntime.status.value.paused }
            click(R.string.resume)
            await("Session resumed") { !EyeRuntime.status.value.paused }
            click(R.string.stop)
            await("Camera service stopped") { EyeRuntime.status.value.camera == CameraPhase.OFF }

            // Supply repeatable poses at the vision output. The real AccessibilityService and Android input
            // dispatcher deliver the resulting gesture to the second APK, outside the application under test.
            val receiver = ComponentName(instrumentation.context.packageName, SwipeReceiverActivity::class.java.name)
            val launch = shell("am start -W -n ${receiver.flattenToString()}")
            await("Test window opened ($launch)") { hasLabel("Waiting for touch") }
            EyeRuntime.status.update { it.copy(camera = CameraPhase.ACTIVE) }
            poses(0f, 0f, 1300)
            poses(17f, 0f, 240)
            await("Right head turn delivered a rightward stroke") { hasLabel("Swipe right") }
            poses(0f, 0f, 920)
            poses(0f, 14f, 260)
            await("Chin down delivered the upward finger stroke for the next page") { hasLabel("Swipe up") }
        } finally {
            instrumentation.runOnMainSync {
                EyeRuntime.emergencyStop?.invoke()
                app.finish()
            }
            setServices(previous.split(':').filter { it.isNotBlank() })
        }
    }

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(command)).bufferedReader().use { it.readText().trim() }

    private fun poses(yaw: Float, pitch: Float, durationMs: Long) {
        val end = SystemClock.elapsedRealtime() + durationMs
        while (SystemClock.elapsedRealtime() < end) {
            val at = SystemClock.elapsedRealtime()
            EyeRuntime.readings.value = Reading(Signal.GOOD, headPose = HeadPose(yaw, pitch, at))
            SystemClock.sleep(45)
        }
    }

    private fun nodes(): Sequence<AccessibilityNodeInfo> = sequence {
        val root = ui.rootInActiveWindow ?: return@sequence
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            yield(node)
            for (index in 0 until node.childCount) node.getChild(index)?.let(queue::addLast)
        }
    }

    private fun findLabel(label: String) = nodes().firstOrNull {
        it.text?.toString() == label || it.contentDescription?.toString() == label
    }

    private fun hasLabel(label: String) = findLabel(label) != null

    private fun click(labelRes: Int) {
        val label = context.getString(labelRes)
        await("Visible button '$label'") {
            var node = findLabel(label) ?: return@await false
            while (!node.isClickable) node = node.parent ?: return@await false
            node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
    }

    private fun await(message: String, timeoutMs: Long = 12000, check: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < end) {
            if (check()) return
            SystemClock.sleep(120)
        }
        val screen = nodes().take(80).joinToString(" | ") { "${it.packageName}/${it.className} ${it.text} ${it.contentDescription}" }
        assertTrue("$message; camera=${EyeRuntime.status.value.camera}, error=${EyeRuntime.status.value.cameraError}, " +
            "signal=${EyeRuntime.readings.value.signal}, screen=$screen", check())
    }
}
