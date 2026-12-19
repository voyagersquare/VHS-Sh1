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
        lumaBlurPx = 1.95f,       // Real ~240 TVL horizontal softness (creamy, not razor-sharp)
        verticalSoftness = 0.28f, // Subtle 1980s lens & interlace vertical softness
        chromaBlurPx = 8.2f,      // Genuine 629 kHz "colour-under" horizontal smear
        chromaShiftPx = 2.4f,     // Classic rightward chroma lag
        ringingAmount = 0.34f,    // Natural analog edge overshoot without cartoon halos
        lumaNoise = 0.015f,       // Clean sunny-day SP oxide grain (mainly in dark shadows)
        chromaNoise = 0.022f,     // Subtle color blotching in shadows
        lineJitterPx = 0.42f,     // Subtle natural TBC-less wobble
        headSwitchLines = 4.5f,   // Thin bottom head-switching strip (matches refs 440-453)
        dropoutRate = 0.04f,
        saturation = 1.02f,       // Primaries stay rich (red hat/van, blue jacket) while shadows stay neutral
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
        lumaBlurPx = 2.45f,
        verticalSoftness = 0.38f,
        chromaBlurPx = 10.5f,
        chromaShiftPx = 3.4f,
        ringingAmount = 0.44f,
        lumaNoise = 0.032f,
        chromaNoise = 0.046f,
        lineJitterPx = 0.95f,
        headSwitchLines = 6.5f,
        dropoutRate = 0.16f,
        saturation = 0.95f,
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
        lumaBlurPx = 3.05f,
        verticalSoftness = 0.48f,
        chromaBlurPx = 13.0f,
        chromaShiftPx = 4.6f,
        ringingAmount = 0.52f,
        lumaNoise = 0.062f,
        chromaNoise = 0.088f,
        lineJitterPx = 1.85f,
        headSwitchLines = 9.0f,
        dropoutRate = 0.38f,
        saturation = 0.86f,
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
    val tracking: Float = 0.0f, // -1.0 .. 1.0 (0 = aligned)
    val showStatusMode: Boolean = true,   // Top-left: REC ● / STBY
    val showTapeSpeedOsd: Boolean = true, // Top-left: SP / LP / EP + PAL / NTSC
    val showBatteryOsd: Boolean = true,   // Top-right: Battery icon
    val showCounterOsd: Boolean = true,   // Top-right: Tape counter 0:00:00
    val showDate: Boolean = true,         // Bottom-left: Date & time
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
