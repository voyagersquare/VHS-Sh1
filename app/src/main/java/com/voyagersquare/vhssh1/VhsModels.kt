package com.voyagersquare.vhssh1

import java.time.LocalDate

enum class TvStandard(
    val label: String,
    val fboWidth: Int,
    val fboHeight: Int,
    val encodeWidth: Int,
    val encodeHeight: Int,
    val targetFps: Int,
    val fallbackFps: Int,
    val scanlines: Int,
    val subcarrierFreq: Float,
    val chromaHueTint: Float
) {
    PAL_50I(
        label = "PAL",
        fboWidth = 768,
        fboHeight = 576,
        encodeWidth = 960,
        encodeHeight = 720,
        targetFps = 50,
        fallbackFps = 25,
        scanlines = 576,
        subcarrierFreq = 4.4336f,
        chromaHueTint = 0.0f
    ),
    NTSC_60I(
        label = "NTSC",
        fboWidth = 640,
        fboHeight = 480,
        encodeWidth = 960,
        encodeHeight = 720,
        targetFps = 60,
        fallbackFps = 30,
        scanlines = 480,
        subcarrierFreq = 3.5795f,
        chromaHueTint = 0.028f // Classic subtle NTSC phase tint
    )
}

/**
 * Calibrated directly against real 1988–1995 sunny-day VHS camcorder footage
 * (measured black floor p1 ≈ 0.074, highlight clip p99 ≈ 0.992, clean daylight HF noise,
 * ~240 TVL luma bandwidth, ~30–45 TVL / 629 kHz colour-under chroma bleed).
 */
enum class TapeSpeed(
    val label: String,
    val subLabel: String,
    val lumaBlurPx: Float,
    val verticalSoftness: Float,
    val chromaBlurPx: Float,
    val chromaShiftPx: Float,
    val ringingAmount: Float,
    val lumaNoise: Float,
    val chromaNoise: Float,
    val lineJitterPx: Float,
    val headSwitchLines: Float,
    val dropoutRate: Float,
    val saturation: Float,
    val videoBitrateBps: Int,
    val audioHighPassHz: Float,
    val audioLowPassHz: Float,
    val audioHissLevel: Float,
    val audioWowDepth: Float,
    val audioFlutterDepth: Float,
    val audioSaturation: Float,
    val audioMono: Boolean
) {
    SP(
        label = "SP",
        subLabel = "HI-FI",
        lumaBlurPx = 2.35f,       // Smooth ~240 TVL look without sharp smartphone micro-detail
        verticalSoftness = 0.44f, // Creamy interlaced vertical blend (matches refs 471-548)
        chromaBlurPx = 8.8f,      // Genuine 629 kHz "colour-under" horizontal smear
        chromaShiftPx = 2.4f,     // Classic rightward chroma lag
        ringingAmount = 0.24f,    // Softer analog overshoot (less harsh outlines)
        lumaNoise = 0.010f,       // Very smooth daylight oxide texture (no pepper dots)
        chromaNoise = 0.015f,     // Subtle soft shadow blotching
        lineJitterPx = 0.38f,     // Subtle natural TBC-less wobble
        headSwitchLines = 4.5f,   // Thin bottom head-switching strip
        dropoutRate = 0.04f,
        saturation = 0.84f,       // Slightly desaturated natural VHS color balance
        videoBitrateBps = 6_500_000,
        audioHighPassHz = 75f,
        audioLowPassHz = 9_500f,
        audioHissLevel = 0.0040f,
        audioWowDepth = 0.0007f,
        audioFlutterDepth = 0.00022f,
        audioSaturation = 1.18f,
        audioMono = false
    ),
    LP(
        label = "LP",
        subLabel = "LONG",
        lumaBlurPx = 2.85f,
        verticalSoftness = 0.54f,
        chromaBlurPx = 11.2f,
        chromaShiftPx = 3.4f,
        ringingAmount = 0.32f,
        lumaNoise = 0.022f,
        chromaNoise = 0.032f,
        lineJitterPx = 0.88f,
        headSwitchLines = 6.5f,
        dropoutRate = 0.16f,
        saturation = 0.78f,
        videoBitrateBps = 4_800_000,
        audioHighPassHz = 95f,
        audioLowPassHz = 7_200f,
        audioHissLevel = 0.0085f,
        audioWowDepth = 0.0015f,
        audioFlutterDepth = 0.0005f,
        audioSaturation = 1.38f,
        audioMono = false
    ),
    EP(
        label = "EP",
        subLabel = "SLP",
        lumaBlurPx = 3.45f,
        verticalSoftness = 0.62f,
        chromaBlurPx = 13.8f,
        chromaShiftPx = 4.6f,
        ringingAmount = 0.40f,
        lumaNoise = 0.044f,
        chromaNoise = 0.062f,
        lineJitterPx = 1.75f,
        headSwitchLines = 9.0f,
        dropoutRate = 0.36f,
        saturation = 0.70f,
        videoBitrateBps = 3_400_000,
        audioHighPassHz = 120f,
        audioLowPassHz = 5_200f,
        audioHissLevel = 0.016f,
        audioWowDepth = 0.0028f,
        audioFlutterDepth = 0.0010f,
        audioSaturation = 1.65f,
        audioMono = true
    )
}

enum class TapeFormat(
    val label: String,
    val osdBadge: String,
    val subLabel: String,
    val lumaBlurMul: Float,
    val verticalSoftMul: Float,
    val chromaBlurMul: Float,
    val chromaShiftMul: Float,
    val ringingMul: Float,
    val lumaNoiseMul: Float,
    val chromaNoiseMul: Float,
    val jitterMul: Float,
    val headSwitchMul: Float,
    val dropoutMul: Float,
    val saturationMul: Float,
    val blackLift: Float,
    val bloomStrength: Float,
    val smearStrength: Float,
    val lensSoftness: Float,
    val audioHighBoostHz: Float,
    val audioHissMul: Float
) {
    VHS(
        label = "VHS",
        osdBadge = "",
        subLabel = "240 TVL",
        lumaBlurMul = 1.00f,
        verticalSoftMul = 1.00f,
        chromaBlurMul = 1.00f,
        chromaShiftMul = 1.00f,
        ringingMul = 1.00f,
        lumaNoiseMul = 1.00f,
        chromaNoiseMul = 1.00f,
        jitterMul = 1.00f,
        headSwitchMul = 1.00f,
        dropoutMul = 1.00f,
        saturationMul = 1.00f,
        blackLift = 0.082f,
        bloomStrength = 0.48f,
        smearStrength = 0.075f,
        lensSoftness = 1.00f,
        audioHighBoostHz = 0f,
        audioHissMul = 1.00f
    ),
    VHS_C(
        label = "VHS-C",
        osdBadge = "C",
        subLabel = "COMPACT",
        lumaBlurMul = 1.12f,
        verticalSoftMul = 1.15f,
        chromaBlurMul = 1.14f,
        chromaShiftMul = 1.12f,
        ringingMul = 1.08f,
        lumaNoiseMul = 1.22f,
        chromaNoiseMul = 1.25f,
        jitterMul = 1.28f,
        headSwitchMul = 1.12f,
        dropoutMul = 1.35f,
        saturationMul = 1.06f,
        blackLift = 0.088f,
        bloomStrength = 0.56f,
        smearStrength = 0.095f,
        lensSoftness = 1.15f,
        audioHighBoostHz = -600f,
        audioHissMul = 1.20f
    ),
    S_VHS(
        label = "S-VHS",
        osdBadge = "S-VHS",
        subLabel = "400 TVL",
        lumaBlurMul = 0.50f,      // Real >400 TVL luminance carrier (5.4–7.0 MHz)
        verticalSoftMul = 0.58f,
        chromaBlurMul = 0.58f,    // Separated Y/C path reduces chroma smear
        chromaShiftMul = 0.52f,
        ringingMul = 0.70f,
        lumaNoiseMul = 0.52f,
        chromaNoiseMul = 0.55f,
        jitterMul = 0.60f,
        headSwitchMul = 0.72f,
        dropoutMul = 0.45f,
        saturationMul = 1.04f,
        blackLift = 0.056f,
        bloomStrength = 0.30f,
        smearStrength = 0.042f,
        lensSoftness = 0.46f,     // Better glass optics on S-VHS camcorders
        audioHighBoostHz = 2_000f,
        audioHissMul = 0.65f
    ),
    CAM_80S(
        label = "80S",
        osdBadge = "80S",
        subLabel = "TUBE/CCD",
        lumaBlurMul = 1.22f,
        verticalSoftMul = 1.20f,
        chromaBlurMul = 1.28f,
        chromaShiftMul = 1.25f,
        ringingMul = 0.90f,
        lumaNoiseMul = 1.15f,
        chromaNoiseMul = 1.30f,
        jitterMul = 1.30f,
        headSwitchMul = 1.28f,
        dropoutMul = 1.50f,
        saturationMul = 0.90f,
        blackLift = 0.108f,       // Milkier 80s tube blacks
        bloomStrength = 0.72f,    // Stronger vintage halation
        smearStrength = 0.130f,   // Prominent bright-light smear
        lensSoftness = 1.26f,     // Softest vintage molded lens feel
        audioHighBoostHz = -1_100f,
        audioHissMul = 1.40f
    )
}

enum class LensOption(val label: String, val targetZoomRatio: Float, val isFront: Boolean = false) {
    ULTRA_WIDE("0.6×", 0.6f),
    MAIN("1×", 1.0f),
    TELE("5×", 5.0f),
    FRONT("PR.", 1.0f, isFront = true)
}

enum class RotationOverride(val label: String, val extraDegrees: Int?) {
    AUTO("AUTO", null),
    R0("0°", 0),
    R90("90°", 90),
    R180("180°", 180),
    R270("270°", 270)
}

data class VhsSettings(
    val tvStandard: TvStandard = TvStandard.PAL_50I,
    val tapeSpeed: TapeSpeed = TapeSpeed.SP,
    val tapeFormat: TapeFormat = TapeFormat.VHS,
    val tracking: Float = 0.0f, // -1.0 .. 1.0 (0 = aligned)
    val showStatusMode: Boolean = true,   // Top-left: REC ● / STBY
    val showTapeSpeedOsd: Boolean = true, // Top-left: SP / LP / EP + PAL / NTSC
    val showBatteryOsd: Boolean = true,   // Top-right: Battery icon
    val showCounterOsd: Boolean = true,   // Top-right: Tape counter 0:00:00
    val showDate: Boolean = true,         // Bottom-left: Date & time
    val zoomMotorSoundEnabled: Boolean = true, // Subtle servo whine in audio during motorized zoom
    val yearOverride: Int? = 1996, // Default retro year; null uses current system year
    val lens: LensOption = LensOption.MAIN,
    val exposureIndex: Int = 0, // Hardware Camera2 AE compensation step index
    val rotationOverride: RotationOverride = RotationOverride.AUTO
) {
    val showOsd: Boolean
        get() = showStatusMode || showTapeSpeedOsd || showBatteryOsd || showCounterOsd

    fun effectiveYear(): Int = yearOverride ?: LocalDate.now().year
}

data class VhsUiState(
    val settings: VhsSettings = VhsSettings(),
    val isRecording: Boolean = false,
    val recordingElapsedMs: Long = 0L,
    val hasCameraPermission: Boolean = false,
    val hasAudioPermission: Boolean = false,
    val availableLenses: List<LensOption> = listOf(LensOption.MAIN, LensOption.FRONT),
    val minZoomRatio: Float = 1.0f,
    val maxZoomRatio: Float = 5.0f,
    val currentZoomRatio: Float = 1.0f,
    val isZooming: Boolean = false,
    val minExposureIndex: Int = -12,
    val maxExposureIndex: Int = 12,
    val exposureStepEv: Float = 1f / 3f,
    val rotationDebugInfo: String = "",
    val batteryPercent: Int = 85,
    val statusMessage: String? = null,
    val lastSavedFileName: String? = null,
    val isSettingsOpen: Boolean = false,
    val errorMessage: String? = null
) {
    val currentExposureEv: Float
        get() = settings.exposureIndex * exposureStepEv
}
