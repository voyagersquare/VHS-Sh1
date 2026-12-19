package com.voyagersquare.vhssh1.gl

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.roundToInt

data class UvRotationResult(
    val baseDeg: Int,
    val matrixAngleDeg: Int,
    val det: Float,
    val finalUvRotDeg: Int
)

/**
 * Computes the exact pre-multiplication CCW UV rotation angle to apply BEFORE
 * Android's SurfaceTexture transform matrix (`uTexMatrix * vec4(rotated, 0, 1)`).
 *
 * Crucial algebraic detail:
 * Android's SurfaceTexture matrix normally includes a V-flip (`det < 0`).
 * Because a reflection reverses rotation direction, cancelling an embedded angle `M`
 * requires ADDING `+M` when `det < 0` (NOT subtracting `-M`!).
 * When `det > 0` (no reflection in matrix), cancelling requires subtracting `-M`.
 */
fun computeCameraUvRotation(
    sensorOrientation: Int,
    displayRotationDegrees: Int,
    isFrontCamera: Boolean,
    texMatrix: FloatArray,
    overrideDegrees: Int? = null
): UvRotationResult {
    val det = texMatrix[0] * texMatrix[5] - texMatrix[4] * texMatrix[1]
    val rawAngle = (atan2(texMatrix[1].toDouble(), texMatrix[0].toDouble()) * 180.0 / PI).roundToInt()
    val normAngle = ((rawAngle % 360) + 360) % 360
    // Quantize cleanly to nearest 90° step (ignoring tiny floating point noise from crop scaling)
    val matrixAngleDeg = (((normAngle + 45) / 90) * 90) % 360

    val autoBaseDeg = if (isFrontCamera) {
        (sensorOrientation + displayRotationDegrees + 720) % 360
    } else {
        (sensorOrientation - displayRotationDegrees + 720) % 360
    }
    val baseDeg = overrideDegrees ?: autoBaseDeg

    // det < 0 (standard SurfaceTexture Y-flip): R_fix = base + matrixAngle
    // det > 0 (pure rotation, no flip):         R_fix = base - matrixAngle
    val finalUvRotDeg = if (det < 0f) {
        (baseDeg + matrixAngleDeg + 720) % 360
    } else {
        (baseDeg - matrixAngleDeg + 720) % 360
    }

    return UvRotationResult(
        baseDeg = baseDeg,
        matrixAngleDeg = matrixAngleDeg,
        det = det,
        finalUvRotDeg = finalUvRotDeg
    )
}
