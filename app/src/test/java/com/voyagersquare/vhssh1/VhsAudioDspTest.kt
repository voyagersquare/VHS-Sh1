package com.voyagersquare.vhssh1

import com.voyagersquare.vhssh1.audio.VhsAudioDsp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class VhsAudioDspTest {

    @Test
    fun dspProducesFiniteBoundedAudioAcrossTapeSpeeds() {
        val sampleRate = 48_000
        val dsp = VhsAudioDsp(sampleRate)
        dsp.triggerRecClick()

        for (speed in TapeSpeed.entries) {
            val buf = ShortArray(2048) { i ->
                (sin(2.0 * PI * 440.0 * i / sampleRate) * 18_000).toInt().toShort()
            }
            dsp.processInPlace(buf, buf.size, speed, tracking = 0.25f)
            val maxSample = buf.maxOf { abs(it.toInt()) }
            assertTrue("Expected non-silent output for $speed", maxSample > 500)
            assertTrue("Expected bounded output for $speed", maxSample <= 32767)
        }
    }

    @Test
    fun hissFloorIsNonZeroInSilence() {
        val dsp = VhsAudioDsp(48_000)
        val silence = ShortArray(4096) { 0 }
        dsp.processInPlace(silence, silence.size, TapeSpeed.EP, tracking = 0.0f)
        val nonZero = silence.count { it.toInt() != 0 }
        assertTrue("EP tape hiss should be audible even in silence", nonZero > 1000)
    }

    @Test
    fun defaultSettingsMatchUserSpec() {
        val s = VhsSettings()
        assertEquals(TvStandard.PAL_50I, s.tvStandard)
        assertEquals(TapeSpeed.SP, s.tapeSpeed)
        assertTrue(s.showOsd)
        assertTrue(s.showStatusMode)
        assertTrue(s.showTapeSpeedOsd)
        assertTrue(s.showBatteryOsd)
        assertTrue(s.showCounterOsd)
        assertTrue(s.showDate)
        assertEquals(1996, s.yearOverride)

        val noDate = s.copy(showDate = false)
        assertTrue(noDate.showOsd)
        assertFalse(noDate.showDate)
        assertNotEquals(s.showDate, noDate.showDate)

        val onlyBattery = s.copy(
            showStatusMode = false,
            showTapeSpeedOsd = false,
            showCounterOsd = false
        )
        assertTrue(onlyBattery.showOsd)
        assertTrue(onlyBattery.showBatteryOsd)

        val clean = s.copy(
            showStatusMode = false,
            showTapeSpeedOsd = false,
            showBatteryOsd = false,
            showCounterOsd = false,
            showDate = false
        )
        assertFalse(clean.showOsd)
        assertFalse(clean.showDate)
    }

    @Test
    fun formatProfilesAndZoomMotorProduceBoundedAudio() {
        val dsp = VhsAudioDsp(48_000)
        assertEquals(TapeFormat.VHS, VhsSettings().tapeFormat)
        assertTrue(TapeFormat.S_VHS.lumaBlurMul < TapeFormat.VHS.lumaBlurMul)
        assertTrue(TapeFormat.VHS_C.jitterMul > TapeFormat.VHS.jitterMul)
        assertTrue(TapeFormat.CAM_80S.blackLift > TapeFormat.VHS.blackLift)

        for (fmt in TapeFormat.entries) {
            val buf = ShortArray(2048) { 0 }
            dsp.processInPlace(
                samples = buf,
                count = buf.size,
                speed = TapeSpeed.SP,
                tracking = 0f,
                format = fmt,
                zoomMotorActive = true
            )
            val maxSample = buf.maxOf { abs(it.toInt()) }
            assertTrue("Expected subtle zoom motor servo hum for $fmt", maxSample > 50)
            assertTrue("Expected bounded servo output for $fmt", maxSample <= 32767)
        }
    }
}
