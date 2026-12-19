package com.voyagersquare.vhssh1.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Range
import android.util.Rational
import android.util.Size
import android.view.Surface
import com.voyagersquare.vhssh1.LensOption
import com.voyagersquare.vhssh1.TvStandard
import kotlin.math.abs

data class CameraCapabilitiesInfo(
    val availableLenses: List<LensOption>,
    val minZoomRatio: Float,
    val maxZoomRatio: Float,
    val minExposureIndex: Int,
    val maxExposureIndex: Int,
    val exposureStepEv: Float,
    val sensorOrientation: Int,
    val isFrontCamera: Boolean,
    val selectedSize: Size
)

/**
 * Camera2 controller tuned for Xiaomi 17T Pro (Android 17 / API 37).
 *
 * Deliberately disables aggressive modern sharpening, heavy denoising, and EIS/HDR tone mapping
 * where the HAL supports it so the downstream GLSL YIQ/VHS pipeline receives natural analog-like
 * raw optical frames, and exposes real hardware AE exposure compensation (- / + EV).
 */
class VhsCameraController(
    context: Context,
    private val onCapabilitiesReady: (CameraCapabilitiesInfo) -> Unit,
    private val onError: (String) -> Unit
) {
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private var backgroundThread: HandlerThread? = null
    private var backgroundHandler: Handler? = null

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewRequestBuilder: CaptureRequest.Builder? = null
    private var targetSurface: Surface? = null
    private var currentSurfaceTexture: SurfaceTexture? = null

    private var backCameraId: String? = null
    private var frontCameraId: String? = null
    private var activeCameraId: String? = null
    private var currentCharacteristics: CameraCharacteristics? = null
    private var backZoomRange: Range<Float> = Range(1.0f, 5.0f)

    private var currentZoomRatio: Float = 1.0f
    private var currentExposureIndex: Int = 0
    private var currentStandard: TvStandard = TvStandard.PAL_50I
    private var currentLens: LensOption = LensOption.MAIN

    private val lock = Any()

    init {
        discoverCameras()
    }

    private fun discoverCameras() {
        try {
            var bestBackId: String? = null
            var bestBackScore = -1
            var bestFrontId: String? = null

            for (id in cameraManager.cameraIdList) {
                val chars = cameraManager.getCameraCharacteristics(id)
                val facing = chars.get(CameraCharacteristics.LENS_FACING) ?: continue
                if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                    val caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
                    val isLogicalMulti = caps?.contains(
                        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA
                    ) == true
                    val zoomRange = chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
                    val wideEnough = (zoomRange?.lower ?: 1.0f) < 0.9f
                    val score = (if (isLogicalMulti) 4 else 0) +
                        (if (wideEnough) 2 else 0) +
                        if (bestBackId == null) 1 else 0
                    if (score > bestBackScore) {
                        bestBackScore = score
                        bestBackId = id
                        if (zoomRange != null) {
                            backZoomRange = zoomRange
                        }
                    }
                } else if (facing == CameraCharacteristics.LENS_FACING_FRONT && bestFrontId == null) {
                    bestFrontId = id
                }
            }

            backCameraId = bestBackId
            frontCameraId = bestFrontId
            Log.i(TAG, "Discovered back=$backCameraId (zoom=$backZoomRange), front=$frontCameraId")
        } catch (e: Exception) {
            Log.e(TAG, "Failed discovering cameras", e)
            onError("Greška kod pronalaženja kamera: ${e.message}")
        }
    }

    fun getAvailableLenses(): List<LensOption> = buildList {
        if (backCameraId != null) {
            if (backZoomRange.lower <= 0.75f) add(LensOption.ULTRA_WIDE)
            add(LensOption.MAIN)
            if (backZoomRange.upper >= 4.0f) add(LensOption.TELE)
        }
        if (frontCameraId != null) {
            add(LensOption.FRONT)
        }
    }

    fun startThread() {
        synchronized(lock) {
            if (backgroundThread != null) return
            backgroundThread = HandlerThread("VhsCamera2").apply { start() }
            backgroundHandler = Handler(backgroundThread!!.looper)
        }
    }

    fun stopThread() {
        synchronized(lock) {
            backgroundThread?.quitSafely()
            try {
                backgroundThread?.join(500)
            } catch (_: InterruptedException) {
            }
            backgroundThread = null
            backgroundHandler = null
        }
    }

    @SuppressLint("MissingPermission")
    fun openCamera(
        surfaceTexture: SurfaceTexture,
        lens: LensOption,
        tvStandard: TvStandard,
        exposureIndex: Int = currentExposureIndex
    ) {
        startThread()
        currentSurfaceTexture = surfaceTexture
        currentLens = lens
        currentStandard = tvStandard
        currentExposureIndex = exposureIndex

        val targetId = if (lens.isFront) {
            frontCameraId ?: backCameraId
        } else {
            backCameraId ?: frontCameraId
        } ?: run {
            onError("Kamera nije dostupna na uređaju.")
            return
        }

        if (activeCameraId == targetId && cameraDevice != null && captureSession != null) {
            val clamped = clampZoom(lens.targetZoomRatio)
            setZoomRatio(clamped)
            return
        }

        closeCameraOnly()
        activeCameraId = targetId

        try {
            val chars = cameraManager.getCameraCharacteristics(targetId)
            currentCharacteristics = chars
            val zoomRange = chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
                ?: Range(1.0f, 4.0f)
            val expRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
                ?: Range(0, 0)
            val expStep: Rational = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)
                ?: Rational(1, 3)
            val expStepFloat = if (expStep.denominator != 0) expStep.toFloat() else (1f / 3f)
            val chosenSize = chooseOptimalSize(chars)
            val sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            val isFront = chars.get(CameraCharacteristics.LENS_FACING) ==
                CameraCharacteristics.LENS_FACING_FRONT

            currentZoomRatio = if (isFront) 1.0f else lens.targetZoomRatio.coerceIn(
                zoomRange.lower,
                zoomRange.upper
            )
            currentExposureIndex = exposureIndex.coerceIn(expRange.lower, expRange.upper)

            surfaceTexture.setDefaultBufferSize(chosenSize.width, chosenSize.height)
            targetSurface?.release()
            targetSurface = Surface(surfaceTexture)

            onCapabilitiesReady(
                CameraCapabilitiesInfo(
                    availableLenses = getAvailableLenses(),
                    minZoomRatio = zoomRange.lower,
                    maxZoomRatio = zoomRange.upper,
                    minExposureIndex = expRange.lower,
                    maxExposureIndex = expRange.upper,
                    exposureStepEv = expStepFloat,
                    sensorOrientation = sensorOrientation,
                    isFrontCamera = isFront,
                    selectedSize = chosenSize
                )
            )

            val handler = backgroundHandler ?: return
            cameraManager.openCamera(
                targetId,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(device: CameraDevice) {
                        cameraDevice = device
                        createCaptureSession(device, chars, tvStandard)
                    }

                    override fun onDisconnected(device: CameraDevice) {
                        device.close()
                        if (cameraDevice === device) {
                            cameraDevice = null
                        }
                    }

                    override fun onError(device: CameraDevice, error: Int) {
                        device.close()
                        if (cameraDevice === device) {
                            cameraDevice = null
                        }
                        this@VhsCameraController.onError("Greška kamere (kod $error)")
                    }
                },
                handler
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed opening camera $targetId", e)
            onError("Nije moguće otvoriti kameru: ${e.message}")
        }
    }

    private fun chooseOptimalSize(chars: CameraCharacteristics): Size {
        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?: return Size(1280, 960)
        val candidates = map.getOutputSizes(SurfaceTexture::class.java)
            ?.filter { it.width >= 640 && it.height >= 480 }
            ?: return Size(1280, 960)

        val exactFourThree = candidates.filter {
            val ratio = it.width.toFloat() / it.height.toFloat()
            abs(ratio - (4f / 3f)) < 0.04f && it.width in 960..1920
        }
        if (exactFourThree.isNotEmpty()) {
            return exactFourThree.minByOrNull { abs(it.width - 1280) }!!
        }

        return candidates.minByOrNull {
            val ratioPenalty = abs((it.width.toFloat() / it.height.toFloat()) - (4f / 3f)) * 2000f
            ratioPenalty + abs(it.width - 1280)
        } ?: Size(1280, 960)
    }

    private fun chooseFpsRange(chars: CameraCharacteristics, standard: TvStandard): Range<Int>? {
        val ranges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
            ?: return null
        val preferred = listOf(standard.targetFps, standard.fallbackFps, 30)
        for (fps in preferred) {
            val exact = ranges.firstOrNull { it.lower == fps && it.upper == fps }
            if (exact != null) return exact
        }
        for (fps in preferred) {
            val matchingUpper = ranges.filter { it.upper == fps }.maxByOrNull { it.lower }
            if (matchingUpper != null) return matchingUpper
        }
        return ranges.maxByOrNull { it.upper }
    }

    private fun createCaptureSession(
        device: CameraDevice,
        chars: CameraCharacteristics,
        standard: TvStandard
    ) {
        val surface = targetSurface ?: return
        val handler = backgroundHandler ?: return

        try {
            val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                addTarget(surface)
                applyCamcorderTuning(this, chars, standard)
            }
            previewRequestBuilder = builder

            val outputConfig = OutputConfiguration(surface)
            val sessionConfig = SessionConfiguration(
                SessionConfiguration.SESSION_REGULAR,
                listOf(outputConfig),
                { runnable -> handler.post(runnable) },
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (cameraDevice == null) return
                        captureSession = session
                        try {
                            session.setRepeatingRequest(builder.build(), null, handler)
                        } catch (e: Exception) {
                            Log.e(TAG, "Failed starting repeating request", e)
                        }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        onError("Konfiguracija sesije kamere nije uspjela.")
                    }
                }
            )
            device.createCaptureSession(sessionConfig)
        } catch (e: Exception) {
            Log.e(TAG, "Failed creating capture session", e)
            onError("Sesija kamere greška: ${e.message}")
        }
    }

    private fun applyCamcorderTuning(
        builder: CaptureRequest.Builder,
        chars: CameraCharacteristics,
        standard: TvStandard
    ) {
        val afModes = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: intArrayOf()
        when {
            afModes.contains(CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO) ->
                builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
            afModes.contains(CameraMetadata.CONTROL_AF_MODE_AUTO) ->
                builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_AUTO)
        }

        // Disable aggressive edge sharpening so softness + ringing come purely from the analog VHS shader
        val edgeModes = chars.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES) ?: intArrayOf()
        if (edgeModes.contains(CameraMetadata.EDGE_MODE_OFF)) {
            builder.set(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_OFF)
        } else if (edgeModes.contains(CameraMetadata.EDGE_MODE_FAST)) {
            builder.set(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_FAST)
        }

        val nrModes = chars.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES) ?: intArrayOf()
        if (nrModes.contains(CameraMetadata.NOISE_REDUCTION_MODE_MINIMAL)) {
            builder.set(CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_MINIMAL)
        } else if (nrModes.contains(CameraMetadata.NOISE_REDUCTION_MODE_OFF)) {
            builder.set(CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_OFF)
        }

        val eisModes = chars.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES) ?: intArrayOf()
        if (eisModes.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF)) {
            builder.set(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF
            )
        }

        builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
        builder.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_AUTO)

        // Apply hardware AE exposure compensation (- / + EV)
        val expRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
        if (expRange != null && expRange.lower < expRange.upper) {
            val clampedExp = currentExposureIndex.coerceIn(expRange.lower, expRange.upper)
            currentExposureIndex = clampedExp
            builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, clampedExp)
        }

        chooseFpsRange(chars, standard)?.let { fpsRange ->
            builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fpsRange)
            Log.i(TAG, "Set AE FPS range $fpsRange for ${standard.label}")
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val range = chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            if (range != null) {
                val clamped = currentZoomRatio.coerceIn(range.lower, range.upper)
                currentZoomRatio = clamped
                builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, clamped)
            }
        }
    }

    fun setExposureCompensation(index: Int) {
        val chars = currentCharacteristics ?: return
        val expRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE) ?: return
        val clamped = index.coerceIn(expRange.lower, expRange.upper)
        currentExposureIndex = clamped

        val builder = previewRequestBuilder ?: return
        val session = captureSession ?: return
        val handler = backgroundHandler ?: return

        builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, clamped)
        try {
            session.setRepeatingRequest(builder.build(), null, handler)
        } catch (e: Exception) {
            Log.w(TAG, "Failed updating exposure compensation", e)
        }
    }

    fun updateTvStandard(standard: TvStandard) {
        currentStandard = standard
        val builder = previewRequestBuilder ?: return
        val session = captureSession ?: return
        val chars = currentCharacteristics ?: return
        val handler = backgroundHandler ?: return

        chooseFpsRange(chars, standard)?.let { fpsRange ->
            builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fpsRange)
            try {
                session.setRepeatingRequest(builder.build(), null, handler)
            } catch (e: Exception) {
                Log.w(TAG, "Failed updating FPS range", e)
            }
        }
    }

    fun setZoomRatio(ratio: Float) {
        val builder = previewRequestBuilder ?: return
        val session = captureSession ?: return
        val chars = currentCharacteristics ?: return
        val handler = backgroundHandler ?: return

        val clamped = clampZoom(ratio)
        currentZoomRatio = clamped
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, clamped)
            try {
                session.setRepeatingRequest(builder.build(), null, handler)
            } catch (e: Exception) {
                Log.w(TAG, "Failed updating zoom ratio", e)
            }
        }
    }

    fun triggerRefocus(normalizedX: Float, normalizedY: Float) {
        val builder = previewRequestBuilder ?: return
        val session = captureSession ?: return
        val chars = currentCharacteristics ?: return
        val handler = backgroundHandler ?: return

        val rect = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return
        val boxW = (rect.width() * 0.18f).toInt().coerceAtLeast(1)
        val boxH = (rect.height() * 0.18f).toInt().coerceAtLeast(1)
        val cx = (normalizedX.coerceIn(0.1f, 0.9f) * rect.width()).toInt()
        val cy = (normalizedY.coerceIn(0.1f, 0.9f) * rect.height()).toInt()
        val left = (cx - boxW / 2).coerceIn(rect.left, rect.right - boxW)
        val top = (cy - boxH / 2).coerceIn(rect.top, rect.bottom - boxH)
        val area = arrayOf(MeteringRectangle(left, top, boxW, boxH, MeteringRectangle.METERING_WEIGHT_MAX))

        try {
            builder.set(CaptureRequest.CONTROL_AF_REGIONS, area)
            builder.set(CaptureRequest.CONTROL_AE_REGIONS, area)
            builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)
            session.capture(builder.build(), null, handler)
            builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_IDLE)
            session.setRepeatingRequest(builder.build(), null, handler)
        } catch (e: Exception) {
            Log.w(TAG, "Tap focus failed", e)
        }
    }

    private fun clampZoom(ratio: Float): Float {
        val range = currentCharacteristics?.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            ?: return 1.0f
        return ratio.coerceIn(range.lower, range.upper)
    }

    private fun closeCameraOnly() {
        try {
            captureSession?.stopRepeating()
            captureSession?.close()
        } catch (_: Exception) {
        }
        captureSession = null
        previewRequestBuilder = null

        try {
            cameraDevice?.close()
        } catch (_: Exception) {
        }
        cameraDevice = null
    }

    fun close() {
        closeCameraOnly()
        targetSurface?.release()
        targetSurface = null
        currentSurfaceTexture = null
        activeCameraId = null
        stopThread()
    }

    companion object {
        private const val TAG = "VhsCameraController"
    }
}
