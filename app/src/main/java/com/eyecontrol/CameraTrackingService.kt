package com.eyecontrol

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.service.quicksettings.TileService
import android.content.ComponentName
import android.util.Log
import android.util.Size
import android.view.Surface
import android.view.WindowManager
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.eyecontrol.gaze.HeadPose
import com.eyecontrol.gaze.IrisTracker
import com.eyecontrol.gaze.Landmark
import com.eyecontrol.gaze.Reading
import com.eyecontrol.gaze.Signal
import com.google.mediapipe.framework.image.ByteBufferImageBuilder
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class CameraTrackingService : LifecycleService() {
    private val worker = Executors.newSingleThreadExecutor()
    private var provider: ProcessCameraProvider? = null
    private var analysis: ImageAnalysis? = null
    private var detector: FaceLandmarker? = null
    private var packedRows: ByteBuffer? = null
    private var nextFrame = 0L
    private var rotationSettlesAt = 0L
    private lateinit var power: PowerManager
    private var lastEmit = 0L
    private var fpsStart = 0L
    private var frameCount = 0
    private var measuredFps = 0
    @Volatile private var currentRotation = Surface.ROTATION_0
    @Volatile private var running = false
    @Volatile private var cameraAvailable = false
    private var screenReceiverRegistered = false
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) stopSelf()
        }
    }

    override fun onCreate() {
        super.onCreate()
        EyeRuntime.initialize(this)
        power = getSystemService(PowerManager::class.java)
        lifecycleScope.launch {
            EyeRuntime.status.map { it.paused }.distinctUntilChanged().collect {
                if (running && (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
                    this@CameraTrackingService, Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED)) {
                    getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification())
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == PAUSE || intent?.action == RESUME) {
            if (running) EyeRuntime.pause(intent.action == PAUSE) else stopSelf()
            return START_NOT_STICKY
        }
        if (running) return START_NOT_STICKY
        if (!EyeRuntime.status.value.connected || ContextCompat.checkSelfPermission(
                this, Manifest.permission.CAMERA
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification(),
                if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0,
            )
        } catch (e: RuntimeException) {
            fail(e)
            return START_NOT_STICKY
        }
        running = true
        setPhase(CameraPhase.STARTING)
        ContextCompat.registerReceiver(
            this, screenReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        screenReceiverRegistered = true
        worker.execute {
            try {
                detector = FaceLandmarker.createFromOptions(
                    this, FaceLandmarker.FaceLandmarkerOptions.builder()
                        .setBaseOptions(BaseOptions.builder().setModelAssetPath("face_landmarker.task").build())
                        .setRunningMode(RunningMode.VIDEO)
                        .setNumFaces(1)
                        .setOutputFacialTransformationMatrixes(true)
                        .setMinFaceDetectionConfidence(.55f)
                        .setMinFacePresenceConfidence(.55f)
                        .setMinTrackingConfidence(.60f)
                        .build(),
                )
                mainExecutorCompat.execute { if (running) bindCamera() }
            } catch (e: RuntimeException) {
                mainExecutorCompat.execute { if (running) fail(e) }
            } catch (e: LinkageError) {
                mainExecutorCompat.execute { if (running) fail(e) }
            }
        }
        return START_NOT_STICKY
    }

    private val mainExecutorCompat get() = ContextCompat.getMainExecutor(this)

    @Suppress("DEPRECATION")
    private fun rotation(): Int = getSystemService(WindowManager::class.java).defaultDisplay.rotation

    private fun bindCamera() {
        val ready = ProcessCameraProvider.getInstance(this)
        ready.addListener({
            if (!running) return@addListener
            try {
                val cameraProvider = ready.get()
                provider = cameraProvider
                val displayRotation = rotation()
                currentRotation = displayRotation
                val stream = ImageAnalysis.Builder()
                    .setResolutionSelector(
                        ResolutionSelector.Builder().setResolutionStrategy(
                            ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                        ).build()
                    )
                    .setTargetRotation(displayRotation)
                    .setOutputImageRotationEnabled(true)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis = stream
                stream.setAnalyzer(worker, ::analyze)
                val camera = cameraProvider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, stream)
                camera.cameraInfo.cameraState.observe(this) { state ->
                    if (!running) return@observe
                    cameraAvailable = state.type == CameraState.Type.OPEN && state.error == null
                    when {
                        cameraAvailable -> setPhase(CameraPhase.ACTIVE)
                        state.error?.code == CameraState.ERROR_CAMERA_FATAL_ERROR ||
                            state.error?.code == CameraState.ERROR_DO_NOT_DISTURB_MODE_ENABLED ->
                            fail(IllegalStateException("CameraX state " + state.error?.code))
                        else -> setPhase(
                            if (state.error == null && state.type == CameraState.Type.OPENING) {
                                CameraPhase.STARTING
                            } else CameraPhase.BUSY,
                            state.error?.let { "CameraX " + it.code },
                        )
                    }
                }
            } catch (e: Exception) {
                fail(e)
            }
        }, mainExecutorCompat)
    }

    private fun analyze(frame: ImageProxy) {
        try {
            if (!running || !cameraAvailable) return
            val start = SystemClock.elapsedRealtime()
            if (EyeRuntime.settings.value.swipeOnly && EyeRuntime.status.value.paused) return
            val requestedFps = 24
            val fpsCeiling = when {
                EyeRuntime.status.value.let { it.paused && it.calibration != CalibrationStatus.RUNNING } -> 18
                Build.VERSION.SDK_INT >= 29 &&
                    power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE -> 10
                power.isPowerSaveMode -> 12
                else -> 30
            }
            val period = 1000 / minOf(requestedFps, fpsCeiling)
            if (start < nextFrame) return
            val rotation = rotation()
            if (rotation != currentRotation) {
                currentRotation = rotation
                rotationSettlesAt = start + 180
                mainExecutorCompat.execute { analysis?.targetRotation = rotation }
                publish(Reading(Signal.WAITING))
                return
            }
            if (start < rotationSettlesAt || frame.imageInfo.rotationDegrees != 0) return
            nextFrame = maxOf(nextFrame + period, start + period / 3)
            val pixels = frame.planes[0]
            val rowSize = frame.width * 4
            val source = pixels.buffer
            source.rewind()
            val rgba = if (pixels.rowStride == rowSize) {
                source
            } else {
                val size = frame.height * rowSize
                val packed = packedRows?.takeIf { it.capacity() == size }
                    ?: ByteBuffer.allocateDirect(size).also { packedRows = it }
                packed.clear()
                val row = source.duplicate()
                repeat(frame.height) { y ->
                    val startOfRow = y * pixels.rowStride
                    row.limit(startOfRow + rowSize)
                    row.position(startOfRow)
                    packed.put(row)
                }
                packed.flip()
                packed
            }
            var light = 0
            for (x in 2..6) {
                for (y in 2..6) {
                    val pixel = frame.height * y / 8 * rowSize + frame.width * x / 8 * 4
                    val red = rgba.get(pixel).toInt() and 255
                    val green = rgba.get(pixel + 1).toInt() and 255
                    val blue = rgba.get(pixel + 2).toInt() and 255
                    light += (77 * red + 150 * green + 29 * blue) shr 8
                }
            }
            val model = detector ?: return
            val mpImage = ByteBufferImageBuilder(rgba, frame.width, frame.height, MPImage.IMAGE_FORMAT_RGBA)
                .build()
            val result = mpImage.use { model.detectForVideo(it, start) }
            val landmarks = result.faceLandmarks().firstOrNull().orEmpty().map { Landmark(it.x(), it.y(), it.z()) }
            frameCount++
            if (fpsStart == 0L) fpsStart = start
            val fpsElapsed = start - fpsStart
            if (fpsElapsed >= 1000) {
                measuredFps = (1000L * frameCount / fpsElapsed).toInt()
                fpsStart = start
                frameCount = 0
            }
            if (running && cameraAvailable) {
                val reading = IrisTracker.estimate(landmarks, frame.width.toFloat() / frame.height, light / 25, start)
                val headPose = if (EyeRuntime.settings.value.mode == ControlMode.HEAD &&
                    (reading.signal == Signal.GOOD || reading.signal == Signal.BLINK || reading.signal == Signal.ANGLE)
                ) {
                    result.facialTransformationMatrixes().orElse(emptyList()).firstOrNull()
                        ?.let { HeadPose.fromFaceTransform(it, start) }
                } else null
                publish(reading.copy(fps = measuredFps, headPose = headPose))
            }
        } catch (e: RuntimeException) {
            mainExecutorCompat.execute { if (running) fail(e) }
        } finally {
            frame.close()
        }
    }

    private fun publish(reading: Reading) {
        EyeRuntime.readings.value = reading
        val now = SystemClock.elapsedRealtime()
        if (now - lastEmit >= 450) {
            lastEmit = now
            EyeRuntime.status.update { it.copy(reading = reading) }
        }
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.camera_active), NotificationManager.IMPORTANCE_LOW))
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), flags)
        val stop = PendingIntent.getService(this, 2, Intent(this, CameraTrackingService::class.java).setAction(STOP), flags)
        val paused = EyeRuntime.status.value.paused
        val pause = PendingIntent.getService(this, 3,
            Intent(this, CameraTrackingService::class.java).setAction(if (paused) RESUME else PAUSE), flags)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_eye)
            .setContentTitle(getString(if (paused) R.string.paused else R.string.camera_active)).setContentText(getString(R.string.camera_notification))
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(R.drawable.ic_eye, getString(if (paused) R.string.resume else R.string.pause), pause)
            .addAction(R.drawable.ic_eye, getString(R.string.stop), stop).build()
    }

    private fun fail(error: Throwable) {
        Log.w("EyeControl", "Tracking camera or model failed", error)
        setPhase(CameraPhase.ERROR, error.javaClass.simpleName)
        stopSelf()
    }

    private fun setPhase(phase: CameraPhase, error: String? = null) {
        if (phase != CameraPhase.ACTIVE) EyeRuntime.readings.value = Reading(Signal.WAITING)
        EyeRuntime.status.update {
            it.copy(camera = phase, cameraError = error,
                reading = if (phase == CameraPhase.ACTIVE) it.reading else Reading(Signal.WAITING))
        }
        TileService.requestListeningState(this, ComponentName(this, EyeTile::class.java))
    }

    override fun onDestroy() {
        running = false
        cameraAvailable = false
        if (screenReceiverRegistered) unregisterReceiver(screenReceiver)
        analysis?.clearAnalyzer()
        analysis?.let { provider?.unbind(it) }
        worker.execute {
            detector?.close()
            packedRows = null
        }
        worker.shutdown()
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (EyeRuntime.status.value.camera != CameraPhase.ERROR) setPhase(CameraPhase.OFF)
        super.onDestroy()
    }

    companion object {
        private const val PAUSE = "com.eyecontrol.PAUSE"
        private const val RESUME = "com.eyecontrol.RESUME"
        const val STOP = "com.eyecontrol.STOP"
        private const val CHANNEL = "camera_tracking"
        private const val NOTIFICATION_ID = 101

        fun active(phase: CameraPhase) = phase in CameraPhase.STARTING..CameraPhase.BUSY
    }
}
