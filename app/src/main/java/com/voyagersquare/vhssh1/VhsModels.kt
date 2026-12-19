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
        chromaHueTint = 0.04f // Classic subtle NTSC tint shift
    )
}

enum class TapeSpeed(
    val label: String,
    val subLabel: String,
    val lumaBlurPx: Float,
    val chromaBlurPx: Float,
    val chromaShiftPx: Float,
    val ringingAmount: Float,
    val lumaNoise: Float,
    val chromaNoise: Float,
    val lineJitterPx: Float,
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
        lumaBlurPx = 1.15f,
        chromaBlurPx = 5.5f,
        chromaShiftPx = 2.0f,
        ringingAmount = 0.38f,
        lumaNoise = 0.042f,
        chromaNoise = 0.055f,
        lineJitterPx = 0.65f,
        dropoutRate = 0.08f,
        saturation = 0.90f,
        videoBitrateBps = 6_500_000,
        audioHighPassHz = 75f,
        audioLowPassHz = 9_500f,
        audioHissLevel = 0.0045f,
        audioWowDepth = 0.0008f,
        audioFlutterDepth = 0.00025f,
        audioSaturation = 1.18f,
        audioMono = false
    ),
    LP(
        label = "LP",
        subLabel = "LONG",
        lumaBlurPx = 1.75f,
        chromaBlurPx = 8.0f,
        chromaShiftPx = 3.1f,
        ringingAmount = 0.48f,
        lumaNoise = 0.072f,
        chromaNoise = 0.095f,
        lineJitterPx = 1.25f,
        dropoutRate = 0.25f,
        saturation = 0.84f,
        videoBitrateBps = 4_800_000,
        audioHighPassHz = 95f,
        audioLowPassHz = 7_200f,
        audioHissLevel = 0.009f,
        audioWowDepth = 0.0016f,
        audioFlutterDepth = 0.00055f,
        audioSaturation = 1.38f,
        audioMono = false
    ),
    EP(
        label = "EP",
        subLabel = "SLP",
        lumaBlurPx = 2.4f,
        chromaBlurPx = 11.5f,
        chromaShiftPx = 4.5f,
        ringingAmount = 0.58f,
        lumaNoise = 0.115f,
        chromaNoise = 0.155f,
        lineJitterPx = 2.25f,
        dropoutRate = 0.55f,
        saturation = 0.76f,
        videoBitrateBps = 3_400_000,
        audioHighPassHz = 120f,
        audioLowPassHz = 5_200f,
        audioHissLevel = 0.017f,
        audioWowDepth = 0.0029f,
        audioFlutterDepth = 0.0010f,
        audioSaturation = 1.65f,
        audioMono = true
    )
}

enum class LensOption(val label: String, val targetZoomRatio: Float, val isFront: Boolean = false) {
    ULTRA_WIDE("0.6×", 0.6f),
    MAIN("1×", 1.0f),
    TELE("5×", 5.0f),
    FRONT("SELFI", 1.0f, isFront = true)
}

data class VhsSettings(
    val tvStandard: TvStandard = TvStandard.PAL_50I,
    val tapeSpeed: TapeSpeed = TapeSpeed.SP,
    val tracking: Float = 0.0f, // -1.0 .. 1.0 (0 = aligned)
    val showOsd: Boolean = true,
    val showDate: Boolean = true,
    val yearOverride: Int? = 1996, // Default retro year; null uses current system year
    val lens: LensOption = LensOption.MAIN,
    val zoomMultiplier: Float = 1.0f // Smooth motorized zoom slider multiplier
) {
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
    val batteryPercent: Int = 85,
    val statusMessage: String? = null,
    val lastSavedFileName: String? = null,
    val isSettingsOpen: Boolean = false,
    val errorMessage: String? = null
)
