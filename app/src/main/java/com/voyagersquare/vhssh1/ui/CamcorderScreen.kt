package com.voyagersquare.vhssh1.ui

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.voyagersquare.vhssh1.LensOption
import com.voyagersquare.vhssh1.R
import com.voyagersquare.vhssh1.RotationOverride
import com.voyagersquare.vhssh1.TapeFormat
import com.voyagersquare.vhssh1.TapeSpeed
import com.voyagersquare.vhssh1.TvStandard
import com.voyagersquare.vhssh1.VhsUiState
import java.time.LocalDate
import java.util.Locale

private val ChassisBg = Color(0xFF0B0B0D)
private val PanelBg = Color(0xFF151519)
private val ButtonIdleBg = Color(0xFF202026)
private val ButtonActiveBg = Color(0xFF33302A)
private val BorderSubtle = Color(0xFF2D2D35)
private val TextMain = Color(0xFFECE7DA)
private val TextMuted = Color(0xFF8C887E)
private val LedRed = Color(0xFFE53128)
private val LedAmber = Color(0xFFE5B552)
private val LedGreen = Color(0xFF66E26A)

@Composable
fun CamcorderScreen(
    uiState: VhsUiState,
    onRequestPermissions: () -> Unit,
    onSurfaceReady: (SurfaceHolder, Int, Int) -> Unit,
    onSurfaceDestroyed: () -> Unit,
    onTapFocus: (Float, Float) -> Unit,
    onToggleRecord: () -> Unit,
    onSelectStandard: (TvStandard) -> Unit,
    onSelectSpeed: (TapeSpeed) -> Unit,
    onSelectFormat: (TapeFormat) -> Unit,
    onSelectLens: (LensOption) -> Unit,
    onZoomMotorStart: (Int) -> Unit,
    onZoomMotorStop: () -> Unit,
    onToggleZoomMotorSound: () -> Unit,
    onExposureDelta: (Int) -> Unit,
    onExposureReset: () -> Unit,
    onTrackingChange: (Float) -> Unit,
    onToggleOsd: () -> Unit,
    onToggleStatusMode: () -> Unit,
    onToggleTapeSpeedOsd: () -> Unit,
    onToggleBatteryOsd: () -> Unit,
    onToggleCounterOsd: () -> Unit,
    onToggleDate: () -> Unit,
    onSelectYear: (Int?) -> Unit,
    onSelectRotation: (RotationOverride) -> Unit,
    onToggleSettings: () -> Unit,
    onDismissMessage: () -> Unit
) {
    if (!uiState.hasCameraPermission) {
        PermissionScreen(onRequestPermissions = onRequestPermissions)
        return
    }

    var showTrackingDrawer by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ChassisBg)
    ) {
        val isLandscape = maxWidth >= maxHeight

        if (isLandscape) {
            Row(modifier = Modifier.fillMaxSize()) {
                LeftDeck(
                    uiState = uiState,
                    onSelectStandard = onSelectStandard,
                    onSelectSpeed = onSelectSpeed,
                    onSelectFormat = onSelectFormat,
                    onSelectLens = onSelectLens,
                    modifier = Modifier
                        .width(126.dp)
                        .fillMaxHeight()
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    ViewfinderSurface(
                        onSurfaceReady = onSurfaceReady,
                        onSurfaceDestroyed = onSurfaceDestroyed,
                        onTapFocus = onTapFocus,
                        modifier = Modifier
                            .fillMaxHeight()
                            .aspectRatio(4f / 3f, matchHeightConstraintsFirst = true)
                    )

                    StatusToastOverlay(
                        message = uiState.errorMessage ?: uiState.statusMessage,
                        isError = uiState.errorMessage != null,
                        onDismiss = onDismissMessage,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 12.dp)
                    )
                }

                RightDeck(
                    uiState = uiState,
                    trackingOpen = showTrackingDrawer,
                    onToggleRecord = onToggleRecord,
                    onZoomMotorStart = onZoomMotorStart,
                    onZoomMotorStop = onZoomMotorStop,
                    onExposureDelta = onExposureDelta,
                    onExposureReset = onExposureReset,
                    onToggleOsd = onToggleOsd,
                    onToggleDate = onToggleDate,
                    onToggleTracking = { showTrackingDrawer = !showTrackingDrawer },
                    onToggleSettings = onToggleSettings,
                    modifier = Modifier
                        .width(138.dp)
                        .fillMaxHeight()
                )
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                PortraitTopBar(
                    uiState = uiState,
                    onSelectStandard = onSelectStandard,
                    onSelectSpeed = onSelectSpeed,
                    onSelectFormat = onSelectFormat,
                    onSelectLens = onSelectLens
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    ViewfinderSurface(
                        onSurfaceReady = onSurfaceReady,
                        onSurfaceDestroyed = onSurfaceDestroyed,
                        onTapFocus = onTapFocus,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(4f / 3f)
                    )

                    StatusToastOverlay(
                        message = uiState.errorMessage ?: uiState.statusMessage,
                        isError = uiState.errorMessage != null,
                        onDismiss = onDismissMessage,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 12.dp)
                    )
                }

                PortraitBottomDeck(
                    uiState = uiState,
                    trackingOpen = showTrackingDrawer,
                    onToggleRecord = onToggleRecord,
                    onZoomMotorStart = onZoomMotorStart,
                    onZoomMotorStop = onZoomMotorStop,
                    onExposureDelta = onExposureDelta,
                    onExposureReset = onExposureReset,
                    onToggleOsd = onToggleOsd,
                    onToggleDate = onToggleDate,
                    onToggleTracking = { showTrackingDrawer = !showTrackingDrawer },
                    onToggleSettings = onToggleSettings
                )
            }
        }

        AnimatedVisibility(
            visible = showTrackingDrawer && !uiState.isSettingsOpen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = if (isLandscape) 16.dp else 184.dp)
        ) {
            TrackingBar(
                tracking = uiState.settings.tracking,
                onTrackingChange = onTrackingChange,
                onClose = { showTrackingDrawer = false }
            )
        }

        AnimatedVisibility(
            visible = uiState.isSettingsOpen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            SettingsOverlay(
                uiState = uiState,
                onSelectFormat = onSelectFormat,
                onToggleZoomMotorSound = onToggleZoomMotorSound,
                onToggleStatusMode = onToggleStatusMode,
                onToggleTapeSpeedOsd = onToggleTapeSpeedOsd,
                onToggleBatteryOsd = onToggleBatteryOsd,
                onToggleCounterOsd = onToggleCounterOsd,
                onToggleDate = onToggleDate,
                onSelectYear = onSelectYear,
                onSelectRotation = onSelectRotation,
                onExposureDelta = onExposureDelta,
                onExposureReset = onExposureReset,
                onTrackingChange = onTrackingChange,
                onClose = onToggleSettings
            )
        }
    }
}

@Composable
private fun ViewfinderSurface(
    onSurfaceReady: (SurfaceHolder, Int, Int) -> Unit,
    onSurfaceDestroyed: () -> Unit,
    onTapFocus: (Float, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    AndroidView(
        modifier = modifier
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val nx = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    val ny = (offset.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                    onTapFocus(nx, ny)
                }
            },
        factory = { ctx ->
            SurfaceView(ctx).apply {
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) {
                        val f = holder.surfaceFrame
                        onSurfaceReady(holder, f.width(), f.height())
                    }

                    override fun surfaceChanged(
                        holder: SurfaceHolder,
                        format: Int,
                        width: Int,
                        height: Int
                    ) {
                        onSurfaceReady(holder, width, height)
                    }

                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                        onSurfaceDestroyed()
                    }
                })
            }
        }
    )
}

@Composable
private fun LeftDeck(
    uiState: VhsUiState,
    onSelectStandard: (TvStandard) -> Unit,
    onSelectSpeed: (TapeSpeed) -> Unit,
    onSelectFormat: (TapeFormat) -> Unit,
    onSelectLens: (LensOption) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = modifier
            .background(PanelBg)
            .border(width = 1.dp, color = BorderSubtle)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Brand + PAL / NTSC
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "VHS-SH1",
                color = LedAmber,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 1.sp
            )
            Spacer(modifier = Modifier.height(5.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TvStandard.entries.forEach { std ->
                    CamKey(
                        label = std.label,
                        selected = uiState.settings.tvStandard == std,
                        enabled = !uiState.isRecording,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectStandard(std)
                        }
                    )
                }
            }
        }

        // Format Profile (VHS / VHS-C / S-VHS / 80S)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            SectionLabel("FORMAT")
            TapeFormat.entries.chunked(2).forEach { pair ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    pair.forEach { fmt ->
                        CamKey(
                            label = fmt.label,
                            selected = uiState.settings.tapeFormat == fmt,
                            accent = if (fmt == TapeFormat.S_VHS) LedGreen else LedAmber,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectFormat(fmt)
                            }
                        )
                    }
                }
            }
        }

        // Tape Speed (SP / LP / EP compact row)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            SectionLabel("BRZINA VRPCE")
            Row(
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                TapeSpeed.entries.forEach { speed ->
                    CamKey(
                        label = speed.label,
                        selected = uiState.settings.tapeSpeed == speed,
                        accent = if (speed == TapeSpeed.EP) LedAmber else LedGreen,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectSpeed(speed)
                        }
                    )
                }
            }
        }

        // Lens Presets (smooth glide on back cameras)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            SectionLabel("OBJEKTIV")
            val lenses = uiState.availableLenses
            lenses.chunked(2).forEach { pair ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    pair.forEach { lens ->
                        CamKey(
                            label = lens.label,
                            selected = uiState.settings.lens == lens,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectLens(lens)
                            }
                        )
                    }
                    if (pair.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun RightDeck(
    uiState: VhsUiState,
    trackingOpen: Boolean,
    onToggleRecord: () -> Unit,
    onZoomMotorStart: (Int) -> Unit,
    onZoomMotorStop: () -> Unit,
    onExposureDelta: (Int) -> Unit,
    onExposureReset: () -> Unit,
    onToggleOsd: () -> Unit,
    onToggleDate: () -> Unit,
    onToggleTracking: () -> Unit,
    onToggleSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = modifier
            .background(PanelBg)
            .border(width = 1.dp, color = BorderSubtle)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Top: OSD / DAT + Exposure EV
        Column(
            verticalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                CamKey(
                    label = "OSD",
                    subLabel = if (uiState.settings.showOsd) "ON" else "OFF",
                    selected = uiState.settings.showOsd,
                    accent = LedGreen,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleOsd()
                    }
                )
                CamKey(
                    label = "DAT",
                    subLabel = if (uiState.settings.showDate) "${uiState.settings.effectiveYear()}" else "OFF",
                    selected = uiState.settings.showDate,
                    accent = LedAmber,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleDate()
                    }
                )
            }

            ExposureStrip(
                exposureEv = uiState.currentExposureEv,
                onMinus = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onExposureDelta(-1)
                },
                onPlus = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onExposureDelta(1)
                },
                onReset = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onExposureReset()
                }
            )
        }

        // Center: REC button + timer
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            RecButton(
                isRecording = uiState.isRecording,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onToggleRecord()
                }
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = if (uiState.isRecording) formatElapsed(uiState.recordingElapsedMs) else "STBY",
                color = if (uiState.isRecording) LedRed else TextMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }

        // Bottom: Motorized W/T Zoom Rocker + Tracking / Settings
        Column(
            verticalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            ZoomRocker(
                zoomRatio = uiState.currentZoomRatio,
                isZooming = uiState.isZooming,
                enabled = !uiState.settings.lens.isFront,
                onZoomStart = onZoomMotorStart,
                onZoomStop = onZoomMotorStop
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                CamKey(
                    label = "TRK",
                    subLabel = String.format(Locale.US, "%+.1f", uiState.settings.tracking),
                    selected = trackingOpen || kotlin.math.abs(uiState.settings.tracking) > 0.05f,
                    accent = LedGreen,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleTracking()
                    }
                )
                CamKey(
                    label = "POST.",
                    subLabel = uiState.settings.tapeFormat.label,
                    selected = uiState.isSettingsOpen,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleSettings()
                    }
                )
            }
        }
    }
}

/**
 * Tactile spring-loaded camcorder W / T power-zoom rocker.
 * Press & hold W to smoothly zoom wide, press & hold T to smoothly zoom tele.
 */
@Composable
private fun ZoomRocker(
    zoomRatio: Float,
    isZooming: Boolean,
    enabled: Boolean,
    onZoomStart: (Int) -> Unit,
    onZoomStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    val border = when {
        !enabled -> BorderSubtle.copy(alpha = 0.5f)
        isZooming -> LedAmber
        else -> BorderSubtle
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .background(ButtonIdleBg)
            .border(1.dp, border, RoundedCornerShape(4.dp))
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(width = 34.dp, height = 30.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(if (enabled) Color(0xFF2B2B33) else Color(0xFF1A1A20))
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        onZoomStart(-1)
                        waitForUpOrCancellation()
                        onZoomStop()
                    }
                }
        ) {
            Text(
                text = "W",
                color = if (enabled) TextMain else TextMuted.copy(alpha = 0.4f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
            Text(
                text = "ZOOM",
                color = TextMuted,
                fontSize = 7.sp,
                fontFamily = FontFamily.Monospace
            )
            Text(
                text = String.format(Locale.US, "%.1f×", zoomRatio),
                color = if (isZooming) LedAmber else TextMain,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(width = 34.dp, height = 30.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(if (enabled) Color(0xFF2B2B33) else Color(0xFF1A1A20))
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        onZoomStart(1)
                        waitForUpOrCancellation()
                        onZoomStop()
                    }
                }
        ) {
            Text(
                text = "T",
                color = if (enabled) TextMain else TextMuted.copy(alpha = 0.4f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
private fun ExposureStrip(
    exposureEv: Float,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    val active = kotlin.math.abs(exposureEv) > 0.05f
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .background(ButtonIdleBg)
            .border(1.dp, if (active) LedAmber else BorderSubtle, RoundedCornerShape(4.dp))
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(width = 28.dp, height = 28.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(0xFF2B2B33))
                .clickable(onClick = onMinus)
        ) {
            Text("−", color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .weight(1f)
                .clickable(onClick = onReset)
        ) {
            Text("EV", color = TextMuted, fontSize = 7.sp, fontFamily = FontFamily.Monospace)
            Text(
                text = String.format(Locale.US, "%+.1f", exposureEv),
                color = if (active) LedAmber else TextMain,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(width = 28.dp, height = 28.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(0xFF2B2B33))
                .clickable(onClick = onPlus)
        ) {
            Text("+", color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
private fun PortraitTopBar(
    uiState: VhsUiState,
    onSelectStandard: (TvStandard) -> Unit,
    onSelectSpeed: (TapeSpeed) -> Unit,
    onSelectFormat: (TapeFormat) -> Unit,
    onSelectLens: (LensOption) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(PanelBg)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("VHS-SH1", color = LedAmber, fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TvStandard.entries.forEach { std ->
                    CamKey(
                        label = std.label,
                        selected = uiState.settings.tvStandard == std,
                        enabled = !uiState.isRecording,
                        modifier = Modifier.width(50.dp),
                        onClick = { onSelectStandard(std) }
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                TapeSpeed.entries.forEach { speed ->
                    CamKey(
                        label = speed.label,
                        selected = uiState.settings.tapeSpeed == speed,
                        modifier = Modifier.width(40.dp),
                        onClick = { onSelectSpeed(speed) }
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            TapeFormat.entries.forEach { fmt ->
                CamKey(
                    label = fmt.label,
                    selected = uiState.settings.tapeFormat == fmt,
                    accent = if (fmt == TapeFormat.S_VHS) LedGreen else LedAmber,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectFormat(fmt) }
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            uiState.availableLenses.forEach { lens ->
                CamKey(
                    label = lens.label,
                    selected = uiState.settings.lens == lens,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectLens(lens) }
                )
            }
        }
    }
}

@Composable
private fun PortraitBottomDeck(
    uiState: VhsUiState,
    trackingOpen: Boolean,
    onToggleRecord: () -> Unit,
    onZoomMotorStart: (Int) -> Unit,
    onZoomMotorStop: () -> Unit,
    onExposureDelta: (Int) -> Unit,
    onExposureReset: () -> Unit,
    onToggleOsd: () -> Unit,
    onToggleDate: () -> Unit,
    onToggleTracking: () -> Unit,
    onToggleSettings: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(PanelBg)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ZoomRocker(
                zoomRatio = uiState.currentZoomRatio,
                isZooming = uiState.isZooming,
                enabled = !uiState.settings.lens.isFront,
                onZoomStart = onZoomMotorStart,
                onZoomStop = onZoomMotorStop,
                modifier = Modifier.weight(1f)
            )
            ExposureStrip(
                exposureEv = uiState.currentExposureEv,
                onMinus = { onExposureDelta(-1) },
                onPlus = { onExposureDelta(1) },
                onReset = onExposureReset,
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CamKey(
                label = "OSD",
                subLabel = if (uiState.settings.showOsd) "ON" else "OFF",
                selected = uiState.settings.showOsd,
                accent = LedGreen,
                modifier = Modifier.width(56.dp),
                onClick = onToggleOsd
            )
            CamKey(
                label = "DAT",
                subLabel = if (uiState.settings.showDate) "${uiState.settings.effectiveYear()}" else "OFF",
                selected = uiState.settings.showDate,
                accent = LedAmber,
                modifier = Modifier.width(56.dp),
                onClick = onToggleDate
            )
            RecButton(isRecording = uiState.isRecording, onClick = onToggleRecord)
            CamKey(
                label = "TRK",
                selected = trackingOpen || kotlin.math.abs(uiState.settings.tracking) > 0.05f,
                accent = LedGreen,
                modifier = Modifier.width(56.dp),
                onClick = onToggleTracking
            )
            CamKey(
                label = "POST.",
                selected = uiState.isSettingsOpen,
                modifier = Modifier.width(58.dp),
                onClick = onToggleSettings
            )
        }
    }
}

@Composable
private fun RecButton(isRecording: Boolean, onClick: () -> Unit) {
    val pulse = rememberInfiniteTransition(label = "rec_pulse")
    val alpha by pulse.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(animation = tween(600), repeatMode = RepeatMode.Reverse),
        label = "rec_alpha"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(68.dp)
            .clip(CircleShape)
            .background(Color(0xFF23232A))
            .border(
                width = 3.dp,
                color = if (isRecording) LedRed.copy(alpha = alpha) else Color(0xFF5A5A64),
                shape = CircleShape
            )
            .clickable(onClick = onClick)
    ) {
        if (isRecording) {
            Box(modifier = Modifier.size(26.dp).clip(RoundedCornerShape(5.dp)).background(LedRed))
        } else {
            Box(modifier = Modifier.size(46.dp).clip(CircleShape).background(LedRed))
        }
    }
}

@Composable
private fun CamKey(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subLabel: String? = null,
    enabled: Boolean = true,
    accent: Color = LedAmber
) {
    val bg = when {
        !enabled -> Color(0xFF141418)
        selected -> ButtonActiveBg
        else -> ButtonIdleBg
    }
    val border = if (selected && enabled) accent else BorderSubtle
    val textColor = when {
        !enabled -> TextMuted.copy(alpha = 0.45f)
        selected -> accent
        else -> TextMain
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(4.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 3.dp, vertical = 5.dp)
    ) {
        Text(text = label, color = textColor, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, maxLines = 1)
        if (subLabel != null) {
            Text(
                text = subLabel,
                color = if (selected && enabled) accent.copy(alpha = 0.85f) else TextMuted,
                fontSize = 7.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun TrackingBar(
    tracking: Float,
    onTrackingChange: (Float) -> Unit,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(340.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xE816161B))
            .border(1.dp, LedGreen.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "TRACKING ${String.format(Locale.US, "%+.2f", tracking)}",
                color = LedGreen,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("CENTAR", color = LedAmber, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, modifier = Modifier.clickable { onTrackingChange(0f) })
                Text("ZATVORI", color = TextMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.clickable(onClick = onClose))
            }
        }
        Slider(
            value = tracking,
            onValueChange = onTrackingChange,
            valueRange = -1f..1f,
            colors = SliderDefaults.colors(thumbColor = LedGreen, activeTrackColor = LedGreen, inactiveTrackColor = BorderSubtle)
        )
    }
}

@Composable
private fun SettingsOverlay(
    uiState: VhsUiState,
    onSelectFormat: (TapeFormat) -> Unit,
    onToggleZoomMotorSound: () -> Unit,
    onToggleStatusMode: () -> Unit,
    onToggleTapeSpeedOsd: () -> Unit,
    onToggleBatteryOsd: () -> Unit,
    onToggleCounterOsd: () -> Unit,
    onToggleDate: () -> Unit,
    onSelectYear: (Int?) -> Unit,
    onSelectRotation: (RotationOverride) -> Unit,
    onExposureDelta: (Int) -> Unit,
    onExposureReset: () -> Unit,
    onTrackingChange: (Float) -> Unit,
    onClose: () -> Unit
) {
    val years = remember { listOf<Int?>(null) + (1985..2006).toList() }
    val currentSystemYear = remember { LocalDate.now().year }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xB8000000))
            .clickable(onClick = onClose),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(460.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(PanelBg)
                .border(1.5.dp, LedAmber, RoundedCornerShape(8.dp))
                .clickable(enabled = false) {}
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "POSTAVKE KAMERE (v1.0.4)",
                    color = LedAmber,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                CamKey(label = "OK", selected = true, onClick = onClose, modifier = Modifier.width(48.dp))
            }

            // Tape Format Profile
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("FORMAT KAMKORDERA", color = TextMain, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                    TapeFormat.entries.forEach { fmt ->
                        CamKey(
                            label = fmt.label,
                            subLabel = fmt.subLabel,
                            selected = uiState.settings.tapeFormat == fmt,
                            accent = if (fmt == TapeFormat.S_VHS) LedGreen else LedAmber,
                            modifier = Modifier.weight(1f),
                            onClick = { onSelectFormat(fmt) }
                        )
                    }
                }
            }

            // Zoom motor audio toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Zvuk zum motora", color = TextMain, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    Text("Diskretno zujanje servo motora dok držiš W / T", color = TextMuted, fontSize = 9.sp)
                }
                Switch(
                    checked = uiState.settings.zoomMotorSoundEnabled,
                    onCheckedChange = { onToggleZoomMotorSound() },
                    colors = SwitchDefaults.colors(checkedThumbColor = LedGreen, checkedTrackColor = Color(0xFF204822))
                )
            }

            // Orientation override + diagnostic info
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    text = "ORIJENTACIJA (${uiState.rotationDebugInfo.ifEmpty { "AUTO" }})",
                    color = TextMain,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                    RotationOverride.entries.forEach { rot ->
                        CamKey(
                            label = rot.label,
                            selected = uiState.settings.rotationOverride == rot,
                            accent = LedGreen,
                            modifier = Modifier.weight(1f),
                            onClick = { onSelectRotation(rot) }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("EKSPOZICIJA (EV)", color = TextMain, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                ExposureStrip(
                    exposureEv = uiState.currentExposureEv,
                    onMinus = { onExposureDelta(-1) },
                    onPlus = { onExposureDelta(1) },
                    onReset = onExposureReset,
                    modifier = Modifier.width(150.dp)
                )
            }

            // Independent OSD element toggles
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("OZNAKE NA SNIMCI (OSD)", color = TextMain, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    CamKey(label = "STBY / REC", subLabel = "GORE LIJEVO", selected = uiState.settings.showStatusMode, accent = LedGreen, modifier = Modifier.weight(1f), onClick = onToggleStatusMode)
                    CamKey(label = "SP / PAL", subLabel = "GORE LIJEVO", selected = uiState.settings.showTapeSpeedOsd, accent = LedGreen, modifier = Modifier.weight(1f), onClick = onToggleTapeSpeedOsd)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    CamKey(label = "BATERIJA", subLabel = "GORE DESNO", selected = uiState.settings.showBatteryOsd, accent = LedGreen, modifier = Modifier.weight(1f), onClick = onToggleBatteryOsd)
                    CamKey(label = "BROJAČ", subLabel = "GORE DESNO", selected = uiState.settings.showCounterOsd, accent = LedGreen, modifier = Modifier.weight(1f), onClick = onToggleCounterOsd)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Datum i sat na snimci", color = TextMain, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    Text("Dolje lijevo — nezavisno od ostalih oznaka", color = TextMuted, fontSize = 9.sp)
                }
                Switch(
                    checked = uiState.settings.showDate,
                    onCheckedChange = { onToggleDate() },
                    colors = SwitchDefaults.colors(checkedThumbColor = LedAmber, checkedTrackColor = Color(0xFF4F3E1E))
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("GODINA DATUMA (${uiState.settings.effectiveYear()}.)", color = TextMain, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    items(years) { year ->
                        val label = year?.toString() ?: "SADA ($currentSystemYear)"
                        CamKey(label = label, selected = uiState.settings.yearOverride == year, onClick = { onSelectYear(year) }, modifier = Modifier.padding(vertical = 2.dp))
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("TRACKING: ${String.format(Locale.US, "%+.2f", uiState.settings.tracking)}", color = TextMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                CamKey(label = "RESET TRK", selected = false, onClick = { onTrackingChange(0f) }, modifier = Modifier.width(96.dp))
            }
        }
    }
}

@Composable
private fun StatusToastOverlay(
    message: String?,
    isError: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(visible = message != null, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        if (message != null) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (isError) Color(0xDC6B1510) else Color(0xDC162616))
                    .border(1.dp, if (isError) LedRed else LedGreen, RoundedCornerShape(4.dp))
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(text = message, color = TextMain, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text = text, color = TextMuted, fontSize = 8.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, letterSpacing = 0.8.sp)
}

@Composable
private fun PermissionScreen(onRequestPermissions: () -> Unit) {
    Box(modifier = Modifier.fillMaxSize().background(ChassisBg).padding(32.dp), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.width(360.dp).clip(RoundedCornerShape(8.dp)).background(PanelBg).border(1.dp, LedAmber, RoundedCornerShape(8.dp)).padding(24.dp)
        ) {
            Text(stringResource(R.string.perm_title), color = LedAmber, fontSize = 16.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, textAlign = TextAlign.Center)
            Text(stringResource(R.string.perm_body), color = TextMain, fontSize = 13.sp, textAlign = TextAlign.Center)
            Button(onClick = onRequestPermissions, colors = ButtonDefaults.buttonColors(containerColor = LedRed, contentColor = TextMain)) {
                Text(stringResource(R.string.perm_grant), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
            }
        }
    }
}

private fun formatElapsed(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    return String.format(Locale.US, "%02d:%02d", totalSec / 60L, totalSec % 60L)
}
