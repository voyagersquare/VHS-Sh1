package com.voyagersquare.vhssh1.gl

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.util.Size
import android.view.Surface
import com.voyagersquare.vhssh1.VhsSettings
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.exp

/**
 * Dedicated GL thread managing the full multi-pass VHS pipeline:
 * Camera2 SurfaceTexture -> Pass 1 (CCD/4:3) -> Pass 2 (Interlace weave + OSD burn-in)
 * -> Pass 3 (YIQ Chroma bleed, jitter, dropouts, head switching)
 * -> Pass 4 (Blit to Preview EGLSurface + optional MediaCodec Encoder EGLSurface)
 *
 * Includes live display rotation lookup + texMatrix axis-swap compensation + manual rotation
 * override so Xiaomi 17T Pro / Android 17 orientation is always rock-solid.
 */
class VhsGlRenderer(
    private val displayRotationProvider: () -> Int,
    private val onSurfaceTextureReady: (SurfaceTexture) -> Unit,
    private val onRecordingFrameEncoded: (Long) -> Unit,
    private val onRotationDebugUpdated: (String) -> Unit = {}
) {
    private var glThread: HandlerThread? = null
    private var glHandler: Handler? = null

    private var eglCore: EglCore? = null
    private var previewEglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var encoderEglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var dummyEglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    private var previewWidth = 0
    private var previewHeight = 0
    private var encoderWidth = 960
    private var encoderHeight = 720
    private var isRecording = false
    private var recordingStartNs = 0L

    private var cameraTexId = 0
    private var cameraSurfaceTexture: SurfaceTexture? = null
    private val texMatrix = FloatArray(16)
    private var osdTexId = 0
    private val osdRenderer = OsdBitmapRenderer(384, 288)

    private var fboW = 768
    private var fboH = 576
    private val fboIds = IntArray(4)
    private val fboTexIds = IntArray(4)
    private var currIndex = 0
    private var fieldParity = 0.0f
    private var frameCounter = 0L

    private var progPass1 = 0
    private var progPass2 = 0
    private var progPass3 = 0
    private var progPass4 = 0

    @Volatile
    private var settings: VhsSettings = VhsSettings()
    @Volatile
    private var batteryPercent: Int = 85
    @Volatile
    private var sensorOrientation: Int = 90
    @Volatile
    private var displayRotationDegrees: Int = 90
    @Volatile
    private var isFrontCamera: Boolean = false
    @Volatile
    private var cameraFrameSize: Size = Size(1280, 960)
    @Volatile
    private var recordingElapsedMs: Long = 0L

    @Volatile
    private var zoomRatio: Float = 1.0f
    @Volatile
    private var zoomMin: Float = 0.6f
    @Volatile
    private var zoomMax: Float = 10.0f
    @Volatile
    private var zoomBarUntilMs: Long = 0L

    private var glitchBurstStartMs: Long = -10_000L
    private var osdHintText: String? = null
    private var osdHintUntilMs: Long = 0L
    private var lastOsdUpdateMs: Long = 0L
    private var lastRotDebug: String = ""
    private var startTimeMs: Long = SystemClock.elapsedRealtime()
    private var lastEncodedFrameNs: Long = 0L

    private val quadVertices: FloatBuffer = ByteBuffer
        .allocateDirect(QUAD_DATA.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(QUAD_DATA)
            position(0)
        }
    private var quadVao = 0
    private var quadVbo = 0

    private var frameAvailable = false
    private val frameLock = Any()

    fun start() {
        if (glThread != null) return
        glThread = HandlerThread("VhsGlRenderer").apply { start() }
        glHandler = Handler(glThread!!.looper)
        glHandler?.post { initGl() }
    }

    fun updateSettings(newSettings: VhsSettings) {
        val oldStandard = settings.tvStandard
        val oldSpeed = settings.tapeSpeed
        val oldFormat = settings.tapeFormat
        val oldRot = settings.rotationOverride
        settings = newSettings
        if (oldStandard != newSettings.tvStandard) {
            showOsdHint(newSettings.tvStandard.label, 900L)
        } else if (oldFormat != newSettings.tapeFormat) {
            showOsdHint(newSettings.tapeFormat.label, 950L)
        } else if (oldSpeed != newSettings.tapeSpeed) {
            showOsdHint("${newSettings.tapeSpeed.label} MODE", 900L)
        } else if (oldRot != newSettings.rotationOverride) {
            showOsdHint("ROT ${newSettings.rotationOverride.label}", 800L)
        }
        glHandler?.post {
            if (oldStandard != newSettings.tvStandard && eglCore != null) {
                recreateFbos(newSettings.tvStandard.fboWidth, newSettings.tvStandard.fboHeight)
            }
            lastOsdUpdateMs = 0L
        }
    }

    fun updateZoomIndicator(ratio: Float, minZoom: Float, maxZoom: Float) {
        zoomRatio = ratio
        zoomMin = minZoom
        zoomMax = maxZoom
        zoomBarUntilMs = SystemClock.elapsedRealtime() + 1_250L
    }

    fun showExposureHint(ev: Float) {
        val text = String.format(Locale.US, "EXP %+.1f", ev)
        showOsdHint(text, 1000L)
        glHandler?.post { lastOsdUpdateMs = 0L }
    }

    fun updateBattery(percent: Int) {
        batteryPercent = percent.coerceIn(0, 100)
    }

    fun updateCameraGeometry(
        sensorOrientation: Int,
        isFrontCamera: Boolean,
        frameSize: Size
    ) {
        this.sensorOrientation = sensorOrientation
        this.isFrontCamera = isFrontCamera
        this.cameraFrameSize = frameSize
    }

    fun updateDisplayRotation(rotationDegrees: Int) {
        displayRotationDegrees = rotationDegrees
    }

    fun triggerGlitchBurst(hint: String? = null) {
        glitchBurstStartMs = SystemClock.elapsedRealtime()
        if (hint != null) {
            showOsdHint(hint, 700L)
        }
    }

    private fun showOsdHint(text: String, durationMs: Long) {
        osdHintText = text
        osdHintUntilMs = SystemClock.elapsedRealtime() + durationMs
    }

    fun setPreviewSurface(surface: Surface?, width: Int, height: Int) {
        glHandler?.post {
            previewWidth = width
            previewHeight = height
            eglCore?.releaseSurface(previewEglSurface)
            previewEglSurface = EGL14.EGL_NO_SURFACE
            if (surface != null && surface.isValid && eglCore != null) {
                try {
                    previewEglSurface = eglCore!!.createWindowSurface(surface)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed creating preview EGLSurface", e)
                }
            }
        }
    }

    fun startRecordingSurface(
        surface: Surface,
        width: Int,
        height: Int
    ) {
        glHandler?.post {
            encoderWidth = width
            encoderHeight = height
            eglCore?.releaseSurface(encoderEglSurface)
            encoderEglSurface = EGL14.EGL_NO_SURFACE
            try {
                encoderEglSurface = eglCore!!.createWindowSurface(surface)
                isRecording = true
                recordingStartNs = 0L
                lastEncodedFrameNs = 0L
                recordingElapsedMs = 0L
                glitchBurstStartMs = SystemClock.elapsedRealtime()
                lastOsdUpdateMs = 0L
            } catch (e: Exception) {
                Log.e(TAG, "Failed creating encoder EGLSurface", e)
            }
        }
    }

    fun stopRecordingSurface(onDone: () -> Unit = {}) {
        glHandler?.post {
            isRecording = false
            glitchBurstStartMs = SystemClock.elapsedRealtime()
            lastOsdUpdateMs = 0L
            eglCore?.releaseSurface(encoderEglSurface)
            encoderEglSurface = EGL14.EGL_NO_SURFACE
            onDone()
        }
    }

    fun updateRecordingElapsedMs(elapsedMs: Long) {
        recordingElapsedMs = elapsedMs
    }

    fun release() {
        val handler = glHandler
        if (handler != null) {
            val done = CountDownLatch(1)
            handler.post {
                releaseGlResources()
                done.countDown()
            }
            try {
                done.await(1000, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
            }
        }
        glThread?.quitSafely()
        try {
            glThread?.join(500)
        } catch (_: InterruptedException) {
        }
        glThread = null
        glHandler = null
    }

    private fun initGl() {
        try {
            val core = EglCore()
            eglCore = core
            dummyEglSurface = core.createOffscreenSurface(1, 1)
            core.makeCurrent(dummyEglSurface)

            setupQuadVao()
            progPass1 = linkProgram(VhsShaders.FULLSCREEN_VERTEX_SHADER, VhsShaders.PASS1_CCD_CAPTURE_FRAG)
            progPass2 = linkProgram(VhsShaders.FULLSCREEN_VERTEX_SHADER, VhsShaders.PASS2_INTERLACE_OSD_FRAG)
            progPass3 = linkProgram(VhsShaders.FULLSCREEN_VERTEX_SHADER, VhsShaders.PASS3_VHS_COMPOSITE_FRAG)
            progPass4 = linkProgram(VhsShaders.FULLSCREEN_VERTEX_SHADER, VhsShaders.PASS4_BLIT_FRAG)

            cameraTexId = createExternalTexture()
            osdTexId = createTexture2D()
            recreateFbos(settings.tvStandard.fboWidth, settings.tvStandard.fboHeight)

            val st = SurfaceTexture(cameraTexId)
            cameraSurfaceTexture = st
            st.setOnFrameAvailableListener({
                synchronized(frameLock) {
                    frameAvailable = true
                }
                glHandler?.post { renderFrameIfAvailable() }
            }, glHandler)

            onSurfaceTextureReady(st)
        } catch (e: Exception) {
            Log.e(TAG, "GL init failed", e)
        }
    }

    private fun renderFrameIfAvailable() {
        val core = eglCore ?: return
        val st = cameraSurfaceTexture ?: return

        val hasNewFrame: Boolean
        synchronized(frameLock) {
            hasNewFrame = frameAvailable
            frameAvailable = false
        }
        if (!hasNewFrame) return

        val drawBaseSurface = if (previewEglSurface != EGL14.EGL_NO_SURFACE) previewEglSurface else dummyEglSurface
        core.makeCurrent(drawBaseSurface)

        try {
            st.updateTexImage()
            st.getTransformMatrix(texMatrix)
        } catch (e: Exception) {
            Log.w(TAG, "updateTexImage failed", e)
            return
        }

        // Always read fresh display rotation (prevents stale 0° captured during cold-start transition)
        displayRotationDegrees = displayRotationProvider()

        val nowMs = SystemClock.elapsedRealtime()
        val timeSec = (nowMs - startTimeMs) * 0.001f
        val curSettings = settings
        val std = curSettings.tvStandard
        val speed = curSettings.tapeSpeed

        val sinceBurstMs = (nowMs - glitchBurstStartMs).toFloat()
        val glitchBurst = if (sinceBurstMs in 0f..900f) {
            exp(-sinceBurstMs / 210f)
        } else 0f

        val fmt = curSettings.tapeFormat
        val showZoomNow = nowMs < zoomBarUntilMs
        if (nowMs - lastOsdUpdateMs >= (if (showZoomNow) 80L else 240L)) {
            lastOsdUpdateMs = nowMs
            val blink = ((nowMs / 500L) % 2L) == 0L
            val activeHint = if (nowMs < osdHintUntilMs) osdHintText else null
            osdRenderer.render(
                isRecording = isRecording,
                elapsedMs = recordingElapsedMs,
                tapeSpeed = speed,
                tapeFormat = fmt,
                tvStandard = std,
                batteryPercent = batteryPercent,
                showStatusMode = curSettings.showStatusMode,
                showTapeSpeedOsd = curSettings.showTapeSpeedOsd,
                showBatteryOsd = curSettings.showBatteryOsd,
                showCounterOsd = curSettings.showCounterOsd,
                showDate = curSettings.showDate,
                yearOverride = curSettings.yearOverride,
                blinkPhase = blink,
                trackingOffset = curSettings.tracking,
                showZoomBar = showZoomNow,
                zoomRatio = zoomRatio,
                minZoom = zoomMin,
                maxZoom = zoomMax,
                osdModeHint = activeHint
            )
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, osdTexId)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, osdRenderer.bitmap, 0)
        }

        // Exact determinant-aware SurfaceTexture transform cancellation (fixes det=-1 Y-flip sign reversal!)
        val rotResult = computeCameraUvRotation(
            sensorOrientation = sensorOrientation,
            displayRotationDegrees = displayRotationDegrees,
            isFrontCamera = isFrontCamera,
            texMatrix = texMatrix,
            overrideDegrees = curSettings.rotationOverride.extraDegrees
        )
        val rotDeg = rotResult.finalUvRotDeg
        val rotRad = (rotDeg * PI / 180.0).toFloat()

        val dbg = "S:$sensorOrientation D:$displayRotationDegrees M:${rotResult.matrixAngleDeg}(${if (rotResult.det < 0f) "-" else "+"}) → ${rotDeg}°"
        if (dbg != lastRotDebug) {
            lastRotDebug = dbg
            Log.i(TAG, "Camera rotation: $dbg (base=${rotResult.baseDeg} override=${curSettings.rotationOverride.label})")
            onRotationDebugUpdated(dbg)
        }

        // Compute aspect-preserving 4:3 crop from logical screen-space baseDeg (not raw cancelled rotDeg)
        val rawW = cameraFrameSize.width.toFloat()
        val rawH = cameraFrameSize.height.toFloat()
        val orientedW = if (rotResult.baseDeg == 90 || rotResult.baseDeg == 270) rawH else rawW
        val orientedH = if (rotResult.baseDeg == 90 || rotResult.baseDeg == 270) rawW else rawH
        val srcAspect = orientedW / orientedH
        val targetAspect = 4.0f / 3.0f
        val cropX = if (srcAspect > targetAspect) targetAspect / srcAspect else 1.0f
        val cropY = if (srcAspect < targetAspect) srcAspect / targetAspect else 1.0f

        val prevIndex = 1 - currIndex
        GLES30.glBindVertexArray(quadVao)

        // -------- PASS 1: 1980s/90s CCD/lens capture scaled by TapeFormat --------
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboIds[currIndex])
        GLES30.glViewport(0, 0, fboW, fboH)
        GLES30.glUseProgram(progPass1)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTexId)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(progPass1, "uCameraTex"), 0)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(progPass1, "uTexMatrix"), 1, false, texMatrix, 0)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(progPass1, "uCropScale"), cropX, cropY)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(progPass1, "uTexelSize"), 1f / fboW, 1f / fboH)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progPass1, "uMirrorX"), if (isFrontCamera) 1f else 0f)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progPass1, "uUvRotRad"), rotRad)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progPass1, "uBlackLift"), fmt.blackLift)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progPass1, "uBloomStrength"), fmt.bloomStrength)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progPass1, "uSmearStrength"), fmt.smearStrength)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progPass1, "uLensSoftness"), fmt.lensSoftness)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        // -------- PASS 2: True Interlace weave + OSD burn-in --------
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboIds[2])
        GLES30.glViewport(0, 0, fboW, fboH)
        GLES30.glUseProgram(progPass2)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboTexIds[currIndex])
        GLES30.glUniform1i(GLES30.glGetUniformLocation(progPass2, "uCurrentFrame"), 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboTexIds[prevIndex])
        GLES30.glUniform1i(GLES30.glGetUniformLocation(progPass2, "uPrevFrame"), 1)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, osdTexId)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(progPass2, "uOsdTex"), 2)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progPass2, "uFieldParity"), fieldParity)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progPass2, "uScanlines"), std.scanlines.toFloat())
        val anyOsd = curSettings.showOsd ||
            curSettings.showDate ||
            showZoomNow ||
            nowMs < osdHintUntilMs ||
            kotlin.math.abs(curSettings.tracking) > 0.04f
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progPass2, "uOsdEnabled"), if (anyOsd) 1f else 0f)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        // -------- PASS 3: Reference-tuned YIQ VHS/VHS-C/S-VHS/80S composite --------
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboIds[3])
        GLES30.glViewport(0, 0, fboW, fboH)
        GLES30.glUseProgram(progPass3)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboTexIds[2])
        GLES30.glUniform1i(GLES30.glGetUniformLocation(progPass3, "uSignalTex"), 0)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(progPass3, "uResolution"), fboW.toFloat(), fboH.toFloat())
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progPass3, "uTime"), timeSec)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progPass3, "uLumaBlurPx"), speed.lumaBlurPx * fmt.lumaBlurMul)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progPass3, "uVerticalSoftness"), (speed.verticalSoftness * fmt.verticalSoftMul).coerceIn(0f, 0.75f))
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progPass3, "uChromaBlurPx"), speed.chromaBlurPx * fmt.chromaBlurMul)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progPass3, "uChromaShiftPx"), speed.chromaShiftPx * fmt.chromaShiftMul)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progPass3, "uRinging"), speed.ringingAmount * fmt.ringingMul)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progPass3, "uLumaNoise"), speed.lumaNoise * fmt.lumaNoiseMul)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progPass3, "uChromaNoise"), speed.chromaNoise * fmt.chromaNoiseMul)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progPass3, "uLineJitterPx"), speed.lineJitterPx * fmt.jitterMul)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progPass3, "uHeadSwitchLines"), speed.headSwitchLines * fmt.headSwitchMul)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progPass3, "uDropoutRate"), speed.dropoutRate * fmt.dropoutMul)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progPass3, "uSaturation"), speed.saturation * fmt.saturationMul)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progPass3, "uTracking"), curSettings.tracking)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progPass3, "uGlitchBurst"), glitchBurst)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progPass3, "uSubcarrierFreq"), std.subcarrierFreq)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progPass3, "uChromaHueTint"), std.chromaHueTint)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        // -------- PASS 4a: Preview blit --------
        if (previewEglSurface != EGL14.EGL_NO_SURFACE && previewWidth > 0 && previewHeight > 0) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glClearColor(0f, 0f, 0f, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

            val viewAspect = previewWidth.toFloat() / previewHeight.toFloat()
            val vpW: Int
            val vpH: Int
            if (viewAspect > targetAspect) {
                vpH = previewHeight
                vpW = (previewHeight * targetAspect).toInt()
            } else {
                vpW = previewWidth
                vpH = (previewWidth / targetAspect).toInt()
            }
            val vpX = (previewWidth - vpW) / 2
            val vpY = (previewHeight - vpH) / 2
            GLES30.glViewport(vpX, vpY, vpW, vpH)

            GLES30.glUseProgram(progPass4)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboTexIds[3])
            GLES30.glUniform1i(GLES30.glGetUniformLocation(progPass4, "uTexture"), 0)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            core.swapBuffers(previewEglSurface)
        }

        // -------- PASS 4b: Encoder blit --------
        if (isRecording && encoderEglSurface != EGL14.EGL_NO_SURFACE) {
            val frameNs = SystemClock.elapsedRealtimeNanos()
            if (recordingStartNs == 0L) recordingStartNs = frameNs
            val ptsNs = (frameNs - recordingStartNs).coerceAtLeast(lastEncodedFrameNs + 1_000_000L)
            lastEncodedFrameNs = ptsNs

            core.makeCurrent(encoderEglSurface)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, encoderWidth, encoderHeight)
            GLES30.glBindVertexArray(quadVao)
            GLES30.glUseProgram(progPass4)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboTexIds[3])
            GLES30.glUniform1i(GLES30.glGetUniformLocation(progPass4, "uTexture"), 0)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            core.setPresentationTime(encoderEglSurface, ptsNs)
            core.swapBuffers(encoderEglSurface)
            onRecordingFrameEncoded(ptsNs)
        }

        currIndex = prevIndex
        fieldParity = 1.0f - fieldParity
        frameCounter++
    }

    private fun recreateFbos(width: Int, height: Int) {
        if (fboIds[0] != 0) {
            GLES30.glDeleteFramebuffers(fboIds.size, fboIds, 0)
            GLES30.glDeleteTextures(fboTexIds.size, fboTexIds, 0)
        }
        fboW = width
        fboH = height
        GLES30.glGenFramebuffers(fboIds.size, fboIds, 0)
        GLES30.glGenTextures(fboTexIds.size, fboTexIds, 0)

        for (i in fboIds.indices) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboTexIds[i])
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8,
                fboW, fboH, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null
            )
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboIds[i])
            GLES30.glFramebufferTexture2D(
                GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
                GLES30.GL_TEXTURE_2D, fboTexIds[i], 0
            )
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun setupQuadVao() {
        val vaos = IntArray(1)
        val vbos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        GLES30.glGenBuffers(1, vbos, 0)
        quadVao = vaos[0]
        quadVbo = vbos[0]

        GLES30.glBindVertexArray(quadVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, QUAD_DATA.size * 4, quadVertices, GLES30.GL_STATIC_DRAW)

        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, 8)
        GLES30.glBindVertexArray(0)
    }

    private fun createExternalTexture(): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, ids[0])
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        return ids[0]
    }

    private fun createTexture2D(): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[0])
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        return ids[0]
    }

    private fun linkProgram(vertSrc: String, fragSrc: String): Int {
        val v = compileShader(GLES30.GL_VERTEX_SHADER, vertSrc)
        val f = compileShader(GLES30.GL_FRAGMENT_SHADER, fragSrc)
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, v)
        GLES30.glAttachShader(p, f)
        GLES30.glLinkProgram(p)
        val status = IntArray(1)
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(p)
            GLES30.glDeleteProgram(p)
            throw RuntimeException("GL program link failed: $log")
        }
        GLES30.glDeleteShader(v)
        GLES30.glDeleteShader(f)
        return p
    }

    private fun compileShader(type: Int, src: String): Int {
        val s = GLES30.glCreateShader(type)
        GLES30.glShaderSource(s, src)
        GLES30.glCompileShader(s)
        val status = IntArray(1)
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(s)
            GLES30.glDeleteShader(s)
            throw RuntimeException("GL shader compile failed: $log")
        }
        return s
    }

    private fun releaseGlResources() {
        cameraSurfaceTexture?.release()
        cameraSurfaceTexture = null
        if (cameraTexId != 0) GLES30.glDeleteTextures(1, intArrayOf(cameraTexId), 0)
        if (osdTexId != 0) GLES30.glDeleteTextures(1, intArrayOf(osdTexId), 0)
        if (fboIds[0] != 0) {
            GLES30.glDeleteFramebuffers(fboIds.size, fboIds, 0)
            GLES30.glDeleteTextures(fboTexIds.size, fboTexIds, 0)
        }
        listOf(progPass1, progPass2, progPass3, progPass4).forEach {
            if (it != 0) GLES30.glDeleteProgram(it)
        }
        if (quadVao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(quadVao), 0)
        if (quadVbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(quadVbo), 0)
        eglCore?.releaseSurface(previewEglSurface)
        eglCore?.releaseSurface(encoderEglSurface)
        eglCore?.releaseSurface(dummyEglSurface)
        previewEglSurface = EGL14.EGL_NO_SURFACE
        encoderEglSurface = EGL14.EGL_NO_SURFACE
        dummyEglSurface = EGL14.EGL_NO_SURFACE
        eglCore?.release()
        eglCore = null
    }

    companion object {
        private const val TAG = "VhsGlRenderer"
        private val QUAD_DATA = floatArrayOf(
            -1f, -1f, 0f, 0f,
             1f, -1f, 1f, 0f,
            -1f,  1f, 0f, 1f,
             1f,  1f, 1f, 1f
        )
    }
}
