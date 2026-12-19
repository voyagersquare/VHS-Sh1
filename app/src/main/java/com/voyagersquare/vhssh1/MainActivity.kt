package com.voyagersquare.vhssh1

import android.Manifest
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.Surface
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.voyagersquare.vhssh1.camera.VhsCameraController
import com.voyagersquare.vhssh1.gl.VhsGlRenderer
import com.voyagersquare.vhssh1.record.VhsRecorder
import com.voyagersquare.vhssh1.ui.CamcorderScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    private val uiState = MutableStateFlow(VhsUiState())
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var cameraController: VhsCameraController
    private lateinit var glRenderer: VhsGlRenderer
    private lateinit var recorder: VhsRecorder
    private lateinit var displayManager: DisplayManager

    private var cameraSurfaceTexture: SurfaceTexture? = null
    private var recordingStartWallMs: Long = 0L
    private var toastClearRunnable: Runnable? = null

    // Smooth logarithmic motorized servo zoom state
    private val isZoomMotorActive = AtomicBoolean(false)
    private var zoomMotorDirection: Int = 0 // -1 Wide, 0 idle, +1 Tele
    private var zoomGlideTarget: Float? = null
    private var lastZoomTickMs: Long = 0L
    private var currentZoomRatio: Float = 1.0f

    private val zoomTicker = object : Runnable {
        override fun run() {
            val state = uiState.value
            val minZ = state.minZoomRatio.coerceAtLeast(0.5f)
            val maxZ = state.maxZoomRatio.coerceAtLeast(minZ + 0.1f).coerceAtMost(10.0f)
            val nowMs = SystemClock.elapsedRealtime()
            val dtSec = ((nowMs - lastZoomTickMs).coerceIn(1L, 60L)) * 0.001f
            lastZoomTickMs = nowMs

            var nextZoom = currentZoomRatio
            var keepRunning = false

            val dir = zoomMotorDirection
            val target = zoomGlideTarget
            if (dir != 0) {
                // Constant optical speed in log space (~0.75 octaves/sec feels authentic camcorder servo)
                nextZoom = (currentZoomRatio * exp(dir * ZOOM_SERVO_LOG_SPEED * dtSec)).coerceIn(minZ, maxZ)
                keepRunning = (dir > 0 && nextZoom < maxZ - 0.005f) || (dir < 0 && nextZoom > minZ + 0.005f)
            } else if (target != null) {
                val clampedTarget = target.coerceIn(minZ, maxZ)
                val curLn = ln(currentZoomRatio.coerceAtLeast(minZ).toDouble())
                val tgtLn = ln(clampedTarget.toDouble())
                val delta = tgtLn - curLn
                val maxStep = ZOOM_GLIDE_LOG_SPEED * dtSec
                if (abs(delta) <= maxStep) {
                    nextZoom = clampedTarget
                    zoomGlideTarget = null
                    keepRunning = false
                } else {
                    val step = if (delta > 0) maxStep else -maxStep
                    nextZoom = exp(curLn + step).toFloat().coerceIn(minZ, maxZ)
                    keepRunning = true
                }
            }

            if (abs(nextZoom - currentZoomRatio) > 0.001f) {
                currentZoomRatio = nextZoom
                cameraController.setZoomRatio(nextZoom)
                glRenderer.updateZoomIndicator(nextZoom, minZ, maxZ)
                uiState.update { it.copy(currentZoomRatio = nextZoom, isZooming = keepRunning) }
            }

            if (keepRunning) {
                isZoomMotorActive.set(true)
                mainHandler.postDelayed(this, 16L)
            } else {
                isZoomMotorActive.set(false)
                uiState.update { it.copy(isZooming = false) }
            }
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) {
                glRenderer.updateDisplayRotation(currentDisplayRotationDegrees())
            }
        }
    }

    private val elapsedTicker = object : Runnable {
        override fun run() {
            if (uiState.value.isRecording) {
                val elapsed = (System.currentTimeMillis() - recordingStartWallMs).coerceAtLeast(0L)
                uiState.update { it.copy(recordingElapsedMs = elapsed) }
                glRenderer.updateRecordingElapsedMs(elapsed)
                mainHandler.postDelayed(this, 200L)
            }
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val cam = results[Manifest.permission.CAMERA] == true ||
            hasPermission(Manifest.permission.CAMERA)
        val mic = results[Manifest.permission.RECORD_AUDIO] == true ||
            hasPermission(Manifest.permission.RECORD_AUDIO)
        uiState.update { it.copy(hasCameraPermission = cam, hasAudioPermission = mic) }
        if (cam) {
            tryOpenCamera()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        displayManager = getSystemService(DISPLAY_SERVICE) as DisplayManager
        displayManager.registerDisplayListener(displayListener, mainHandler)

        val hasCam = hasPermission(Manifest.permission.CAMERA)
        val hasMic = hasPermission(Manifest.permission.RECORD_AUDIO)
        uiState.update {
            it.copy(
                hasCameraPermission = hasCam,
                hasAudioPermission = hasMic,
                batteryPercent = readBatteryPercent()
            )
        }

        recorder = VhsRecorder(
            context = applicationContext,
            settingsProvider = { uiState.value.settings },
            isZoomMotorActiveProvider = { isZoomMotorActive.get() },
            onSaved = { fileName ->
                mainHandler.post {
                    showStatus("Spremljeno: $fileName", isError = false)
                    uiState.update { it.copy(lastSavedFileName = fileName) }
                }
            },
            onError = { err ->
                mainHandler.post { showStatus(err, isError = true) }
            }
        )

        glRenderer = VhsGlRenderer(
            displayRotationProvider = { currentDisplayRotationDegrees() },
            onSurfaceTextureReady = { st ->
                mainHandler.post {
                    cameraSurfaceTexture = st
                    tryOpenCamera()
                }
            },
            onRecordingFrameEncoded = { _ -> },
            onRotationDebugUpdated = { dbg ->
                mainHandler.post {
                    uiState.update { it.copy(rotationDebugInfo = dbg) }
                }
            }
        )

        cameraController = VhsCameraController(
            context = applicationContext,
            onCapabilitiesReady = { info ->
                glRenderer.updateCameraGeometry(
                    sensorOrientation = info.sensorOrientation,
                    isFrontCamera = info.isFrontCamera,
                    frameSize = info.selectedSize
                )
                mainHandler.post {
                    val cappedMax = info.maxZoomRatio.coerceAtMost(10.0f)
                    val clampedCurrent = currentZoomRatio.coerceIn(info.minZoomRatio, cappedMax)
                    currentZoomRatio = if (info.isFrontCamera) 1.0f else clampedCurrent
                    uiState.update {
                        it.copy(
                            availableLenses = info.availableLenses,
                            minZoomRatio = info.minZoomRatio,
                            maxZoomRatio = cappedMax,
                            currentZoomRatio = currentZoomRatio,
                            minExposureIndex = info.minExposureIndex,
                            maxExposureIndex = info.maxExposureIndex,
                            exposureStepEv = info.exposureStepEv
                        )
                    }
                }
            },
            onError = { err ->
                mainHandler.post { showStatus(err, isError = true) }
            }
        )

        glRenderer.start()
        glRenderer.updateBattery(readBatteryPercent())
        glRenderer.updateDisplayRotation(currentDisplayRotationDegrees())

        if (!hasCam) {
            requestCamPermissions()
        }

        setContent {
            val state by uiState.collectAsState()
            CamcorderScreen(
                uiState = state,
                onRequestPermissions = { requestCamPermissions() },
                onSurfaceReady = { holder, w, h ->
                    glRenderer.updateDisplayRotation(currentDisplayRotationDegrees())
                    glRenderer.setPreviewSurface(holder.surface, w, h)
                },
                onSurfaceDestroyed = {
                    glRenderer.setPreviewSurface(null, 0, 0)
                },
                onTapFocus = { nx, ny ->
                    cameraController.triggerRefocus(nx, ny)
                },
                onToggleRecord = { toggleRecording() },
                onSelectStandard = { std ->
                    if (!uiState.value.isRecording) {
                        val updated = uiState.value.settings.copy(tvStandard = std)
                        uiState.update { it.copy(settings = updated) }
                        glRenderer.updateSettings(updated)
                        cameraController.updateTvStandard(std)
                    }
                },
                onSelectSpeed = { speed ->
                    val updated = uiState.value.settings.copy(tapeSpeed = speed)
                    uiState.update { it.copy(settings = updated) }
                    glRenderer.updateSettings(updated)
                },
                onSelectFormat = { format ->
                    val updated = uiState.value.settings.copy(tapeFormat = format)
                    uiState.update { it.copy(settings = updated) }
                    glRenderer.updateSettings(updated)
                },
                onSelectLens = { lens ->
                    val prevFront = uiState.value.settings.lens.isFront
                    val updated = uiState.value.settings.copy(lens = lens)
                    uiState.update { it.copy(settings = updated) }
                    if (prevFront == lens.isFront && !lens.isFront) {
                        // Smooth motorized glide between 0.6× / 1× / 5× on Xiaomi 17T Pro!
                        glideToZoomRatio(lens.targetZoomRatio)
                    } else {
                        stopZoomMotor()
                        currentZoomRatio = lens.targetZoomRatio
                        uiState.update { it.copy(currentZoomRatio = currentZoomRatio) }
                        cameraSurfaceTexture?.let { st ->
                            cameraController.openCamera(st, lens, updated.tvStandard, updated.exposureIndex)
                        }
                    }
                },
                onZoomMotorStart = { direction ->
                    startZoomMotor(direction)
                },
                onZoomMotorStop = {
                    stopZoomMotor()
                },
                onToggleZoomMotorSound = {
                    val updated = uiState.value.settings.copy(
                        zoomMotorSoundEnabled = !uiState.value.settings.zoomMotorSoundEnabled
                    )
                    uiState.update { it.copy(settings = updated) }
                    glRenderer.updateSettings(updated)
                },
                onExposureDelta = { evSteps ->
                    stepExposure(evSteps)
                },
                onExposureReset = {
                    applyExposureIndex(0)
                },
                onTrackingChange = { value ->
                    val clamped = value.coerceIn(-1f, 1f)
                    val snapped = if (abs(clamped) < 0.04f) 0f else clamped
                    val updated = uiState.value.settings.copy(tracking = snapped)
                    uiState.update { it.copy(settings = updated) }
                    glRenderer.updateSettings(updated)
                },
                onToggleOsd = {
                    val enableAll = !uiState.value.settings.showOsd
                    val updated = uiState.value.settings.copy(
                        showStatusMode = enableAll,
                        showTapeSpeedOsd = enableAll,
                        showBatteryOsd = enableAll,
                        showCounterOsd = enableAll
                    )
                    uiState.update { it.copy(settings = updated) }
                    glRenderer.updateSettings(updated)
                },
                onToggleStatusMode = {
                    val updated = uiState.value.settings.copy(
                        showStatusMode = !uiState.value.settings.showStatusMode
                    )
                    uiState.update { it.copy(settings = updated) }
                    glRenderer.updateSettings(updated)
                },
                onToggleTapeSpeedOsd = {
                    val updated = uiState.value.settings.copy(
                        showTapeSpeedOsd = !uiState.value.settings.showTapeSpeedOsd
                    )
                    uiState.update { it.copy(settings = updated) }
                    glRenderer.updateSettings(updated)
                },
                onToggleBatteryOsd = {
                    val updated = uiState.value.settings.copy(
                        showBatteryOsd = !uiState.value.settings.showBatteryOsd
                    )
                    uiState.update { it.copy(settings = updated) }
                    glRenderer.updateSettings(updated)
                },
                onToggleCounterOsd = {
                    val updated = uiState.value.settings.copy(
                        showCounterOsd = !uiState.value.settings.showCounterOsd
                    )
                    uiState.update { it.copy(settings = updated) }
                    glRenderer.updateSettings(updated)
                },
                onToggleDate = {
                    val updated = uiState.value.settings.copy(showDate = !uiState.value.settings.showDate)
                    uiState.update { it.copy(settings = updated) }
                    glRenderer.updateSettings(updated)
                },
                onSelectYear = { year ->
                    val updated = uiState.value.settings.copy(yearOverride = year)
                    uiState.update { it.copy(settings = updated) }
                    glRenderer.updateSettings(updated)
                },
                onSelectRotation = { rot ->
                    val updated = uiState.value.settings.copy(rotationOverride = rot)
                    uiState.update { it.copy(settings = updated) }
                    glRenderer.updateSettings(updated)
                },
                onToggleSettings = {
                    uiState.update { it.copy(isSettingsOpen = !it.isSettingsOpen) }
                },
                onDismissMessage = {
                    uiState.update { it.copy(statusMessage = null, errorMessage = null) }
                }
            )
        }
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        glRenderer.updateDisplayRotation(currentDisplayRotationDegrees())
        val bat = readBatteryPercent()
        uiState.update { it.copy(batteryPercent = bat) }
        glRenderer.updateBattery(bat)
        if (uiState.value.hasCameraPermission) {
            tryOpenCamera()
        }
    }

    override fun onPause() {
        stopZoomMotor()
        if (uiState.value.isRecording) {
            stopRecordingInternal()
        }
        cameraController.close()
        super.onPause()
    }

    override fun onDestroy() {
        stopZoomMotor()
        mainHandler.removeCallbacksAndMessages(null)
        try {
            displayManager.unregisterDisplayListener(displayListener)
        } catch (_: Exception) {
        }
        if (uiState.value.isRecording) {
            stopRecordingInternal()
        }
        cameraController.close()
        glRenderer.release()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemBars()
            glRenderer.updateDisplayRotation(currentDisplayRotationDegrees())
        }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        glRenderer.updateDisplayRotation(currentDisplayRotationDegrees())
    }

    private fun startZoomMotor(direction: Int) {
        if (direction == 0) return
        zoomGlideTarget = null
        zoomMotorDirection = if (direction > 0) 1 else -1
        lastZoomTickMs = SystemClock.elapsedRealtime()
        isZoomMotorActive.set(true)
        uiState.update { it.copy(isZooming = true) }
        mainHandler.removeCallbacks(zoomTicker)
        mainHandler.post(zoomTicker)
    }

    private fun stopZoomMotor() {
        zoomMotorDirection = 0
        zoomGlideTarget = null
        isZoomMotorActive.set(false)
        mainHandler.removeCallbacks(zoomTicker)
        uiState.update { it.copy(isZooming = false) }
    }

    private fun glideToZoomRatio(targetRatio: Float) {
        zoomMotorDirection = 0
        zoomGlideTarget = targetRatio
        lastZoomTickMs = SystemClock.elapsedRealtime()
        isZoomMotorActive.set(true)
        uiState.update { it.copy(isZooming = true) }
        mainHandler.removeCallbacks(zoomTicker)
        mainHandler.post(zoomTicker)
    }

    private fun stepExposure(deltaThirds: Int) {
        val state = uiState.value
        val stepSize = (1f / 3f / state.exposureStepEv.coerceAtLeast(0.05f)).roundToInt().coerceAtLeast(1)
        applyExposureIndex(state.settings.exposureIndex + deltaThirds * stepSize)
    }

    private fun applyExposureIndex(index: Int) {
        val state = uiState.value
        val clamped = index.coerceIn(state.minExposureIndex, state.maxExposureIndex)
        val updated = state.settings.copy(exposureIndex = clamped)
        uiState.update { it.copy(settings = updated) }
        cameraController.setExposureCompensation(clamped)
        glRenderer.updateSettings(updated)
        glRenderer.showExposureHint(clamped * state.exposureStepEv)
    }

    private fun toggleRecording() {
        if (uiState.value.isRecording) {
            stopRecordingInternal()
        } else {
            startRecordingInternal()
        }
    }

    private fun startRecordingInternal() {
        val currentSettings = uiState.value.settings
        val started = recorder.start(
            settings = currentSettings,
            withAudio = uiState.value.hasAudioPermission
        )
        if (started) {
            val encSurface = recorder.inputSurface
            if (encSurface != null) {
                recordingStartWallMs = System.currentTimeMillis()
                uiState.update { it.copy(isRecording = true, recordingElapsedMs = 0L, isSettingsOpen = false) }
                glRenderer.startRecordingSurface(encSurface, recorder.width, recorder.height)
                mainHandler.post(elapsedTicker)
            } else {
                recorder.stop()
                showStatus("Enkoder nije spreman.", isError = true)
            }
        }
    }

    private fun stopRecordingInternal() {
        mainHandler.removeCallbacks(elapsedTicker)
        uiState.update { it.copy(isRecording = false) }
        glRenderer.stopRecordingSurface {
            Thread({ recorder.stop() }, "VhsStopFinalize").start()
        }
    }

    private fun tryOpenCamera() {
        val st = cameraSurfaceTexture ?: return
        if (!uiState.value.hasCameraPermission) return
        val cur = uiState.value.settings
        cameraController.openCamera(st, cur.lens, cur.tvStandard, cur.exposureIndex)
    }

    private fun requestCamPermissions() {
        permissionLauncher.launch(
            arrayOf(
                Manifest.permission.CAMERA,
                Manifest.permission.RECORD_AUDIO
            )
        )
    }

    private fun hasPermission(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun readBatteryPercent(): Int {
        val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        return if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt() else 85
    }

    private fun currentDisplayRotationDegrees(): Int {
        val rot = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            display?.rotation ?: Surface.ROTATION_90
        } else {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.rotation
        }
        return when (rot) {
            Surface.ROTATION_0 -> 0
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 90
        }
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun showStatus(message: String, isError: Boolean) {
        toastClearRunnable?.let { mainHandler.removeCallbacks(it) }
        uiState.update {
            if (isError) it.copy(errorMessage = message, statusMessage = null)
            else it.copy(statusMessage = message, errorMessage = null)
        }
        toastClearRunnable = Runnable {
            uiState.update { it.copy(statusMessage = null, errorMessage = null) }
        }
        mainHandler.postDelayed(toastClearRunnable!!, 3200L)
    }

    companion object {
        // Logarithmic zoom speeds (natural log units per second)
        private const val ZOOM_SERVO_LOG_SPEED = 0.72f
        private const val ZOOM_GLIDE_LOG_SPEED = 1.65f
    }
}
