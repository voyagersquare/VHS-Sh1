package com.voyagersquare.vhssh1

import com.voyagersquare.vhssh1.gl.computeCameraUvRotation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class CameraRotationTest {

    private fun mat2(m0: Float, m1: Float, m4: Float, m5: Float): FloatArray = floatArrayOf(
        m0, m1, 0f, 0f,
        m4, m5, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 0f, 0f, 1f
    )

    private fun applyTexMatrix(m: FloatArray, x: Float, y: Float): Pair<Float, Float> {
        return (m[0] * x + m[4] * y) to (m[1] * x + m[5] * y)
    }

    private fun rot2d(deg: Int, x: Float, y: Float): Pair<Float, Float> {
        val rad = deg * PI / 180.0
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        return (x * c - y * s) to (x * s + y * c)
    }

    @Test
    fun cancelsAllSurfaceTextureYFlipMatrices() {
        val matrices = listOf(
            mat2(1f, 0f, 0f, -1f),   // id + flipY (0°)
            mat2(0f, 1f, 1f, 0f),    // rot90 + flipY (90°)
            mat2(-1f, 0f, 0f, 1f),   // rot180 + flipY (180°)
            mat2(0f, -1f, -1f, 0f)   // rot270 + flipY (270° — Xiaomi 17T Pro case!)
        )
        val idealFlipY = mat2(1f, 0f, 0f, -1f)

        for (m in matrices) {
            for (displayRot in listOf(0, 90, 180, 270)) {
                val res = computeCameraUvRotation(
                    sensorOrientation = 90,
                    displayRotationDegrees = displayRot,
                    isFrontCamera = false,
                    texMatrix = m
                )
                val (rx, ry) = rot2d(res.finalUvRotDeg, 0.3f, 0.4f)
                val (ax, ay) = applyTexMatrix(m, rx, ry)

                val (ex0, ey0) = rot2d(res.baseDeg, 0.3f, 0.4f)
                val (ex, ey) = applyTexMatrix(idealFlipY, ex0, ey0)

                assertTrue("X mismatch for displayRot=$displayRot", abs(ax - ex) < 1e-4f)
                assertTrue("Y mismatch for displayRot=$displayRot", abs(ay - ey) < 1e-4f)
            }
        }
    }

    @Test
    fun cancelsPureRotationMatricesWithoutFlip() {
        val pureMatrices = listOf(
            mat2(1f, 0f, 0f, 1f),
            mat2(0f, 1f, -1f, 0f),
            mat2(-1f, 0f, 0f, -1f),
            mat2(0f, -1f, 1f, 0f)
        )
        val identity = mat2(1f, 0f, 0f, 1f)

        for (m in pureMatrices) {
            val res = computeCameraUvRotation(
                sensorOrientation = 90,
                displayRotationDegrees = 90,
                isFrontCamera = false,
                texMatrix = m
            )
            assertEquals(0, res.baseDeg)
            val (rx, ry) = rot2d(res.finalUvRotDeg, 0.2f, -0.5f)
            val (ax, ay) = applyTexMatrix(m, rx, ry)
            val (ex, ey) = applyTexMatrix(identity, 0.2f, -0.5f)
            assertTrue(abs(ax - ex) < 1e-4f && abs(ay - ey) < 1e-4f)
        }
    }

    @Test
    fun manualOverrideUsesLogicalScreenAngle() {
        val xiaomiMat = mat2(0f, -1f, -1f, 0f)
        val res = computeCameraUvRotation(
            sensorOrientation = 90,
            displayRotationDegrees = 90,
            isFrontCamera = false,
            texMatrix = xiaomiMat,
            overrideDegrees = 0
        )
        assertEquals(0, res.baseDeg)
        assertEquals(270, res.finalUvRotDeg)
    }
}
