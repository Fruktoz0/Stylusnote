package hu.bdev.stylusnote.core.math

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Immutable screen-space geometry for the translucent Magnetic Ruler & Protractor overlay.
 */
data class MagneticRulerState(
    val isVisible: Boolean = false,
    val centerXPx: Float = 640f,
    val centerYPx: Float = 440f,
    val angleDeg: Float = 0f,
    val lengthPx: Float = 920f,
    val thicknessPx: Float = 116f
) {
    val angleRad: Float get() = (angleDeg * PI.toFloat()) / 180f

    /**
     * Checks whether `(screenXPx, screenYPx)` lies inside the rotated ruler strip extended by
     * [tolerancePx], ensuring 2-finger gestures outside the ruler keep zooming/panning the canvas.
     */
    fun containsScreenPoint(
        screenXPx: Float,
        screenYPx: Float,
        tolerancePx: Float = 36f
    ): Boolean {
        val dx = screenXPx - centerXPx
        val dy = screenYPx - centerYPx
        val rad = -angleRad
        val c = cos(rad)
        val s = sin(rad)
        val localU = dx * c - dy * s
        val localV = dx * s + dy * c
        return abs(localU) <= lengthPx * 0.5f + tolerancePx &&
            abs(localV) <= thicknessPx * 0.5f + tolerancePx
    }

    /**
     * Projects a stylus screen point `(screenXPx, screenYPx)` onto whichever long edge of the
     * ruler (`-thicknessPx/2` or `+thicknessPx/2`) is within [snapRadiusPx]. Returns `null` if the
     * stylus is not near either edge.
     */
    fun snapPointToRulerEdge(
        screenXPx: Float,
        screenYPx: Float,
        snapRadiusPx: Float = 44f
    ): RulerEdgeSnapResult? {
        if (!isVisible) return null
        val dx = screenXPx - centerXPx
        val dy = screenYPx - centerYPx
        val rad = angleRad
        val c = cos(rad)
        val s = sin(rad)
        val localU = dx * c + dy * s
        val localV = -dx * s + dy * c

        val halfLen = lengthPx * 0.5f
        if (abs(localU) > halfLen + 24f) return null

        val halfThick = thicknessPx * 0.5f
        val distTop = abs(localV + halfThick)
        val distBottom = abs(localV - halfThick)
        val (edgeV, dist, isTopEdge) = if (distTop <= distBottom) {
            Triple(-halfThick, distTop, true)
        } else {
            Triple(halfThick, distBottom, false)
        }
        if (dist > snapRadiusPx) return null

        val clampedU = localU.coerceIn(-halfLen, halfLen)
        val outX = centerXPx + clampedU * c - edgeV * s
        val outY = centerYPx + clampedU * s + edgeV * c
        return RulerEdgeSnapResult(
            snappedScreenXPx = outX,
            snappedScreenYPx = outY,
            isTopEdge = isTopEdge,
            localOffsetPx = clampedU + halfLen
        )
    }
}

data class RulerEdgeSnapResult(
    val snappedScreenXPx: Float,
    val snappedScreenYPx: Float,
    val isTopEdge: Boolean,
    val localOffsetPx: Float
)

data class RulerAngleSnapResult(
    val angleDeg: Float,
    val isMagneticallySnapped: Boolean
)

/**
 * Pure-Kotlin magnetic angle & stroke edge-projection helpers for [MagneticRulerState].
 */
object MagneticRulerGeometry {
    private val CANONICAL_ANGLES_DEG = floatArrayOf(
        -180f, -150f, -135f, -120f, -90f, -60f, -45f, -30f,
        0f, 30f, 45f, 60f, 90f, 120f, 135f, 150f, 180f
    )

    fun normalizeAngleDeg(deg: Float): Float {
        var a = deg % 360f
        if (a > 180f) a -= 360f
        if (a <= -180f) a += 360f
        return a
    }

    /**
     * Snaps [rawAngleDeg] to `0° / 30° / 45° / 60° / 90°` (and their quadrant equivalents)
     * when within ±[snapThresholdDeg].
     */
    fun snapAngle(rawAngleDeg: Float, snapThresholdDeg: Float = 3.2f): RulerAngleSnapResult {
        val norm = normalizeAngleDeg(rawAngleDeg)
        var bestAngle = norm
        var bestDist = Float.MAX_VALUE
        for (target in CANONICAL_ANGLES_DEG) {
            val dist = abs(norm - target)
            if (dist < bestDist) {
                bestDist = dist
                bestAngle = target
            }
        }
        return if (bestDist <= snapThresholdDeg) {
            RulerAngleSnapResult(
                angleDeg = if (bestAngle == -180f) 180f else bestAngle,
                isMagneticallySnapped = true
            )
        } else {
            RulerAngleSnapResult(angleDeg = norm, isMagneticallySnapped = false)
        }
    }

    /** Formats acute/standard ruler display angle in degrees (e.g. `0°`, `45°`, `-30°`). */
    fun formatDisplayAngle(angleDeg: Float): String {
        val rounded = kotlin.math.round(angleDeg).toInt()
        return "$rounded°"
    }
}
