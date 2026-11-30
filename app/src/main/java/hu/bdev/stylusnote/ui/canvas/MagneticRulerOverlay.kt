package hu.bdev.stylusnote.ui.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import hu.bdev.stylusnote.core.math.MagneticRulerGeometry
import hu.bdev.stylusnote.core.math.MagneticRulerState
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Translucent Magnetic Ruler & Protractor overlay (`0° / 30° / 45° / 60° / 90°` snap).
 * Pointer input uses incremental `positionChange()` deltas rotated into overlay screen space by
 * `cur.angleRad` so translation and rotation updates never fight parent/child `LayoutCoordinates`.
 */
@Composable
fun MagneticRulerOverlay(
    state: MagneticRulerState,
    onStateChange: (MagneticRulerState) -> Unit,
    onClose: () -> Unit,
    isOledMode: Boolean,
    modifier: Modifier = Modifier
) {
    if (!state.isVisible) return

    val density = LocalDensity.current
    val latestState by rememberUpdatedState(state)
    val latestOnChange by rememberUpdatedState(onStateChange)
    var continuousAngleDeg by remember(state.isVisible) { mutableFloatStateOf(state.angleDeg) }

    val snapResult = MagneticRulerGeometry.snapAngle(state.angleDeg)
    val rulerWidthDp = with(density) { state.lengthPx.toDp() }
    val rulerHeightDp = with(density) { state.thicknessPx.toDp() }
    val topLeftXPx = state.centerXPx - state.lengthPx * 0.5f
    val topLeftYPx = state.centerYPx - state.thicknessPx * 0.5f

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .offset { IntOffset(topLeftXPx.roundToInt(), topLeftYPx.roundToInt()) }
                .size(width = rulerWidthDp, height = rulerHeightDp)
                .graphicsLayer {
                    transformOrigin = TransformOrigin.Center
                    rotationZ = state.angleDeg
                }
                .pointerInput(state.isVisible) {
                    awaitPointerEventScope {
                        while (true) {
                            val down = awaitFirstDown(requireUnconsumed = true)
                            down.consume()
                            var prevCount = 1
                            var workingState = latestState
                            continuousAngleDeg = workingState.angleDeg

                            while (true) {
                                val ev = awaitPointerEvent()
                                val pressed = ev.changes.filter { it.pressed }
                                if (pressed.isEmpty()) break

                                if (pressed.size == 1) {
                                    if (prevCount == 1) {
                                        val dLocal = pressed[0].positionChange()
                                        if (dLocal.x != 0f || dLocal.y != 0f) {
                                            val rad = workingState.angleRad
                                            val c = cos(rad)
                                            val s = sin(rad)
                                            val dx = dLocal.x * c - dLocal.y * s
                                            val dy = dLocal.x * s + dLocal.y * c
                                            workingState = workingState.copy(
                                                centerXPx = workingState.centerXPx + dx,
                                                centerYPx = workingState.centerYPx + dy
                                            )
                                            latestOnChange(workingState)
                                        }
                                    }
                                    prevCount = 1
                                    pressed[0].consume()
                                } else {
                                    val p0 = pressed[0]
                                    val p1 = pressed[1]
                                    if (prevCount >= 2) {
                                        val d0 = p0.positionChange()
                                        val d1 = p1.positionChange()
                                        val dLocal = Offset((d0.x + d1.x) * 0.5f, (d0.y + d1.y) * 0.5f)
                                        val rad = workingState.angleRad
                                        val c = cos(rad)
                                        val s = sin(rad)
                                        val dx = dLocal.x * c - dLocal.y * s
                                        val dy = dLocal.x * s + dLocal.y * c

                                        val prevPairAngle = atan2(
                                            p1.previousPosition.y - p0.previousPosition.y,
                                            p1.previousPosition.x - p0.previousPosition.x
                                        ) * (180f / PI.toFloat())
                                        val curPairAngle = atan2(
                                            p1.position.y - p0.position.y,
                                            p1.position.x - p0.position.x
                                        ) * (180f / PI.toFloat())
                                        var dAngle = curPairAngle - prevPairAngle
                                        if (dAngle > 180f) dAngle -= 360f
                                        if (dAngle < -180f) dAngle += 360f
                                        continuousAngleDeg = MagneticRulerGeometry.normalizeAngleDeg(
                                            continuousAngleDeg + dAngle
                                        )
                                        val snapped = MagneticRulerGeometry.snapAngle(continuousAngleDeg)
                                        workingState = workingState.copy(
                                            centerXPx = workingState.centerXPx + dx,
                                            centerYPx = workingState.centerYPx + dy,
                                            angleDeg = snapped.angleDeg
                                        )
                                        latestOnChange(workingState)
                                    }
                                    prevCount = pressed.size
                                    pressed.forEach { it.consume() }
                                }
                            }
                        }
                    }
                }
                .testTag("magnetic_ruler_overlay")
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val bodyColor = if (isOledMode) Color(0xCC1E293B) else Color(0xCCE0F2FE)
                val borderColor = if (snapResult.isMagneticallySnapped) {
                    Color(0xFF0284C7)
                } else {
                    Color(0xFF64748B)
                }
                drawRect(
                    color = bodyColor,
                    topLeft = Offset.Zero,
                    size = Size(size.width, size.height)
                )
                drawRect(
                    color = borderColor,
                    topLeft = Offset.Zero,
                    size = Size(size.width, size.height),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f)
                )
                val tickColor = if (isOledMode) Color(0xFFE2E8F0) else Color(0xFF0F172A)
                var x = 14f
                var idx = 0
                while (x < size.width - 14f) {
                    val tickLen = if (idx % 5 == 0) 22f else 12f
                    drawLine(
                        color = tickColor,
                        start = Offset(x, 0f),
                        end = Offset(x, tickLen),
                        strokeWidth = if (idx % 5 == 0) 2.2f else 1.2f
                    )
                    drawLine(
                        color = tickColor,
                        start = Offset(x, size.height),
                        end = Offset(x, size.height - tickLen),
                        strokeWidth = if (idx % 5 == 0) 2.2f else 1.2f
                    )
                    x += 20f
                    idx++
                }
            }

            // Center protractor angle badge + close button (plain Row so M3 Surface never swallows pointer events)
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f))
                    .border(
                        1.dp,
                        if (snapResult.isMagneticallySnapped) Color(0xFF0284C7) else Color(0xFF94A3B8),
                        RoundedCornerShape(10.dp)
                    )
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = MagneticRulerGeometry.formatDisplayAngle(state.angleDeg),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (snapResult.isMagneticallySnapped) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp))
                        .clickable(onClick = onClose)
                        .testTag("ruler_close_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Vonalzó elrejtése",
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            // Right-end 1-finger / stylus rotation knob using local tangential delta
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 14.dp)
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.96f))
                    .border(1.5.dp, MaterialTheme.colorScheme.primary, CircleShape)
                    .pointerInput(state.isVisible) {
                        awaitPointerEventScope {
                            while (true) {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                down.consume()
                                var workingState = latestState
                                continuousAngleDeg = workingState.angleDeg
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val ch = ev.changes.firstOrNull { it.id == down.id }
                                        ?: ev.changes.firstOrNull()
                                        ?: break
                                    if (!ch.pressed) {
                                        ch.consume()
                                        break
                                    }
                                    val deltaLocal = ch.positionChange()
                                    ch.consume()
                                    if (deltaLocal.y != 0f) {
                                        val halfLen = (workingState.lengthPx * 0.5f - 28f).coerceAtLeast(80f)
                                        val deltaDeg = atan2(deltaLocal.y, halfLen) * (180f / PI.toFloat())
                                        continuousAngleDeg = MagneticRulerGeometry.normalizeAngleDeg(
                                            continuousAngleDeg + deltaDeg
                                        )
                                        val snapped = MagneticRulerGeometry.snapAngle(continuousAngleDeg)
                                        workingState = workingState.copy(angleDeg = snapped.angleDeg)
                                        latestOnChange(workingState)
                                    }
                                }
                            }
                        }
                    }
                    .testTag("ruler_rotate_handle"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.RotateRight,
                    contentDescription = "Vonalzó forgatása",
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
