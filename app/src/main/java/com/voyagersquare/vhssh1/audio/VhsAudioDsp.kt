package com.voyagersquare.vhssh1.audio

import com.voyagersquare.vhssh1.TapeFormat
import com.voyagersquare.vhssh1.TapeSpeed
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

/**
 * Pure Kotlin real-time VHS magnetic-tape audio DSP processor (no Android deps, unit-testable).
 *
 * Emulates:
 * - Band-pass response tailored to SP Hi-Fi / LP / EP linear mono tape speed + TapeFormat (S-VHS/VHS-C/80s)
 * - Soft magnetic tape saturation (tanh)
 * - Gentle AGC ("pumping" noise floor during silence like a 90s camcorder mic)
 * - Wow & flutter pitch drift via fractional delay ring buffer
 * - Filtered pink-ish tape hiss + tracking crackle
 * - Mechanical solenoid/button thud on REC start
 * - Subtle camcorder zoom-motor servo whir while using W/T power zoom
 */
class VhsAudioDsp(
    private val sampleRate: Int = 48_000
) {
    private val delaySize = 2048
    private val delayBuffer = FloatArray(delaySize)
    private var writePos = 0

    private var wowPhase = 0.0
    private var flutterPhase = 0.0
    private var motorPhase1 = 0.0
    private var motorPhase2 = 0.0
    private var motorEnv = 0.0f
    private var env = 0.05f
    private var clickSamplesRemaining = 0
    private var clickTotalSamples = 1

    // Biquad states (HP + LP)
    private var hpX1 = 0f; private var hpX2 = 0f; private var hpY1 = 0f; private var hpY2 = 0f
    private var lpX1 = 0f; private var lpX2 = 0f; private var lpY1 = 0f; private var lpY2 = 0f
    private var hpB0 = 1f; private var hpB1 = 0f; private var hpB2 = 0f; private var hpA1 = 0f; private var hpA2 = 0f
    private var lpB0 = 1f; private var lpB1 = 0f; private var lpB2 = 0f; private var lpA1 = 0f; private var lpA2 = 0f

    private var hissLp = 0f
    private var configuredSpeed: TapeSpeed? = null
    private var configuredFormat: TapeFormat? = null
    private val rng = Random(1996)

    fun triggerRecClick() {
        clickTotalSamples = (sampleRate * 0.032f).toInt().coerceAtLeast(1)
        clickSamplesRemaining = clickTotalSamples
    }

    fun configure(speed: TapeSpeed, format: TapeFormat = TapeFormat.VHS) {
        if (configuredSpeed == speed && configuredFormat == format) return
        configuredSpeed = speed
        configuredFormat = format
        computeHighPass(speed.audioHighPassHz, 0.707f)
        val lpCutoff = (speed.audioLowPassHz + format.audioHighBoostHz).coerceIn(2_500f, 14_000f)
        computeLowPass(lpCutoff, 0.707f)
    }

    fun processInPlace(
        samples: ShortArray,
        count: Int,
        speed: TapeSpeed,
        tracking: Float,
        format: TapeFormat = TapeFormat.VHS,
        zoomMotorActive: Boolean = false
    ) {
        configure(speed, format)
        val trackAmt = abs(tracking).coerceIn(0f, 1f)
        val sr = sampleRate.toDouble()
        val wowInc = 2.0 * PI * 0.55 / sr
        val flutterInc = 2.0 * PI * 6.8 / sr
        val motorInc1 = 2.0 * PI * 142.0 / sr
        val motorInc2 = 2.0 * PI * 426.0 / sr
        val baseDelay = 260.0f
        val maxMod = (sampleRate * 0.003f)
        val motorTarget = if (zoomMotorActive) 1.0f else 0.0f

        for (i in 0 until count) {
            var x = samples[i] / 32768f

            if (clickSamplesRemaining > 0) {
                val p = 1f - (clickSamplesRemaining.toFloat() / clickTotalSamples)
                val clickEnv = (1f - p) * (1f - p)
                val thud = sin(2.0 * PI * (180.0 - 95.0 * p) * p * 0.05).toFloat() * 0.22f
                val snap = (rng.nextFloat() * 2f - 1f) * 0.14f * (if (p < 0.25f) 1f else 0.1f)
                x += (thud + snap) * clickEnv
                clickSamplesRemaining--
            }

            // Subtle camcorder zoom-motor servo hum (authentic built-in mic pickup!)
            motorEnv += (motorTarget - motorEnv) * 0.0018f
            if (motorEnv > 0.002f) {
                val hum = sin(motorPhase1).toFloat() * 0.011f +
                    sin(motorPhase2).toFloat() * 0.0055f +
                    (rng.nextFloat() * 2f - 1f) * 0.0032f
                x += hum * motorEnv
                motorPhase1 += motorInc1
                motorPhase2 += motorInc2
                if (motorPhase1 > 2.0 * PI) motorPhase1 -= 2.0 * PI
                if (motorPhase2 > 2.0 * PI) motorPhase2 -= 2.0 * PI
            }

            val absX = abs(x)
            env = if (absX > env) env * 0.996f + absX * 0.004f else env * 0.9997f + absX * 0.0003f
            val agcGain = (0.18f / (env + 0.09f)).coerceIn(0.65f, 1.85f)
            x *= agcGain

            val white = rng.nextFloat() * 2f - 1f
            hissLp = hissLp * 0.62f + white * 0.38f
            val hissGain = speed.audioHissLevel * format.audioHissMul * (1f + trackAmt * 2.5f)
            var hiss = hissLp * hissGain
            if (trackAmt > 0.08f && rng.nextFloat() < trackAmt * 0.0045f) {
                hiss += (rng.nextFloat() * 2f - 1f) * 0.24f * trackAmt
            }
            x += hiss

            x = tanh((x * speed.audioSaturation).toDouble()).toFloat() * 0.92f

            val hpOut = hpB0 * x + hpB1 * hpX1 + hpB2 * hpX2 - hpA1 * hpY1 - hpA2 * hpY2
            hpX2 = hpX1; hpX1 = x; hpY2 = hpY1; hpY1 = hpOut

            val lpOut = lpB0 * hpOut + lpB1 * lpX1 + lpB2 * lpX2 - lpA1 * lpY1 - lpA2 * lpY2
            lpX2 = lpX1; lpX1 = hpOut; lpY2 = lpY1; lpY1 = lpOut

            delayBuffer[writePos] = lpOut
            val wow = sin(wowPhase).toFloat() * speed.audioWowDepth
            val flutter = sin(flutterPhase).toFloat() * speed.audioFlutterDepth
            wowPhase += wowInc
            flutterPhase += flutterInc
            if (wowPhase > 2.0 * PI) wowPhase -= 2.0 * PI
            if (flutterPhase > 2.0 * PI) flutterPhase -= 2.0 * PI

            val delaySamples = (baseDelay + (wow + flutter) * maxMod * (1f + trackAmt * 1.8f))
                .coerceIn(2f, (delaySize - 4).toFloat())
            var readPos = writePos - delaySamples
            if (readPos < 0f) readPos += delaySize
            val idx0 = readPos.toInt() % delaySize
            val idx1 = (idx0 + 1) % delaySize
            val frac = readPos - readPos.toInt()
            val y = delayBuffer[idx0] * (1f - frac) + delayBuffer[idx1] * frac

            writePos = (writePos + 1) % delaySize

            samples[i] = (y.coerceIn(-0.99f, 0.99f) * 32767f).toInt().toShort()
        }
    }

    private fun computeHighPass(cutoffHz: Float, q: Float) {
        val omega = 2.0 * PI * cutoffHz / sampleRate
        val sn = sin(omega)
        val cs = cos(omega)
        val alpha = sn / (2.0 * q)
        val a0 = 1.0 + alpha
        hpB0 = (((1.0 + cs) / 2.0) / a0).toFloat()
        hpB1 = (-(1.0 + cs) / a0).toFloat()
        hpB2 = (((1.0 + cs) / 2.0) / a0).toFloat()
        hpA1 = ((-2.0 * cs) / a0).toFloat()
        hpA2 = ((1.0 - alpha) / a0).toFloat()
    }

    private fun computeLowPass(cutoffHz: Float, q: Float) {
        val safeCutoff = cutoffHz.coerceIn(200f, sampleRate * 0.45f)
        val omega = 2.0 * PI * safeCutoff / sampleRate
        val sn = sin(omega)
        val cs = cos(omega)
        val alpha = sn / (2.0 * q)
        val a0 = 1.0 + alpha
        lpB0 = (((1.0 - cs) / 2.0) / a0).toFloat()
        lpB1 = ((1.0 - cs) / a0).toFloat()
        lpB2 = (((1.0 - cs) / 2.0) / a0).toFloat()
        lpA1 = ((-2.0 * cs) / a0).toFloat()
        lpA2 = ((1.0 - alpha) / a0).toFloat()
    }
}
