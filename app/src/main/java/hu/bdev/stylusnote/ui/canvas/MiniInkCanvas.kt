package hu.bdev.stylusnote.ui.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import hu.bdev.stylusnote.core.hardware.StylusPointSample
import hu.bdev.stylusnote.core.math.ColorLuminanceInverter
import hu.bdev.stylusnote.core.math.DocRect
import hu.bdev.stylusnote.domain.model.BrushConfig
import hu.bdev.stylusnote.domain.model.BrushToolType
import hu.bdev.stylusnote.domain.model.PersistedStrokeRecord
import hu.bdev.stylusnote.domain.model.StrokeLayerType
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Shared lightweight handwritten ink canvas + renderer backing both [InkCalloutOverlay]
 * (collapsible margin callout notes) and [ScratchpadDrawerOverlay] (pull-out scratchpad).
 * Stores strokes directly as [PersistedStrokeRecord] in `0..logicalWidthPt × 0..logicalHeightPt`
 * document space so they can be persisted or transferred directly onto main pages without loss.
 */
@Composable
fun MiniInkDrawingCanvas(
    strokes: List<PersistedStrokeRecord>,
    onStrokesChanged: (List<PersistedStrokeRecord>) -> Unit,
    logicalWidthPt: Float,
    logicalHeightPt: Float,
    activeColorArgb: Int,
    strokeSizePt: Float = 1.8f,
    isEraserMode: Boolean = false,
    isOledMode: Boolean = false,
    allowTouchDrawing: Boolean = true,
    readOnly: Boolean = false,
    modifier: Modifier = Modifier
) {
    val latestStrokes by rememberUpdatedState(strokes)
    val latestOnChanged by rememberUpdatedState(onStrokesChanged)
    val latestColor by rememberUpdatedState(activeColorArgb)
    val latestSize by rememberUpdatedState(strokeSizePt)
    val latestEraser by rememberUpdatedState(isEraserMode)
    val livePoints = remember { mutableStateListOf<StylusPointSample>() }
    var isActiveStylusOrTouch by remember { mutableStateOf(false) }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .then(
                if (readOnly) {
                    Modifier
                } else {
                    Modifier.pointerInput(logicalWidthPt, logicalHeightPt, allowTouchDrawing) {
                        awaitPointerEventScope {
                            while (true) {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val isStylus = down.type == PointerType.Stylus || down.type == PointerType.Eraser
                                if (!allowTouchDrawing && !isStylus) continue
                                val wPx = size.width.toFloat().coerceAtLeast(1f)
                                val hPx = size.height.toFloat().coerceAtLeast(1f)
                                val scaleX = logicalWidthPt / wPx
                                val scaleY = logicalHeightPt / hPx
                                val startEpochMs = down.uptimeMillis
                                down.consume()

                                fun toPt(pos: Offset, tMs: Long, pressure: Float): StylusPointSample =
                                    StylusPointSample(
                                        xPt = (pos.x * scaleX).coerceIn(0f, logicalWidthPt),
                                        yPt = (pos.y * scaleY).coerceIn(0f, logicalHeightPt),
                                        elapsedTimeMillis = (tMs - startEpochMs).coerceAtLeast(0L),
                                        pressure = pressure.coerceIn(0.05f, 1f),
                                        tiltRadians = 0f,
                                        orientationRadians = 0f,
                                        isEraserTool = down.type == PointerType.Eraser
                                    )

                                if (latestEraser || down.type == PointerType.Eraser) {
                                    fun eraseAt(pt: StylusPointSample) {
                                        val radiusPt = 14f
                                        val remaining = latestStrokes.filterNot { rec ->
                                            strokeHitsCircle(rec, pt.xPt, pt.yPt, radiusPt)
                                        }
                                        if (remaining.size != latestStrokes.size) {
                                            latestOnChanged(remaining)
                                        }
                                    }
                                    eraseAt(toPt(down.position, down.uptimeMillis, down.pressure))
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: ev.changes.firstOrNull() ?: break
                                        if (!ch.pressed) {
                                            ch.consume()
                                            break
                                        }
                                        ch.consume()
                                        eraseAt(toPt(ch.position, ch.uptimeMillis, ch.pressure))
                                    }
                                    continue
                                }

                                isActiveStylusOrTouch = true
                                livePoints.clear()
                                livePoints.add(toPt(down.position, down.uptimeMillis, down.pressure))
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: ev.changes.firstOrNull() ?: break
                                    if (!ch.pressed) {
                                        ch.consume()
                                        break
                                    }
                                    ch.consume()
                                    livePoints.add(toPt(ch.position, ch.uptimeMillis, ch.pressure))
                                }
                                if (livePoints.isNotEmpty()) {
                                    val pts = livePoints.toList()
                                    val minX = pts.minOf { it.xPt }
                                    val maxX = pts.maxOf { it.xPt }
                                    val minY = pts.minOf { it.yPt }
                                    val maxY = pts.maxOf { it.yPt }
                                    val record = PersistedStrokeRecord(
                                        id = "mini_${UUID.randomUUID()}",
                                        layer = StrokeLayerType.INK,
                                        zOrder = (latestStrokes.maxOfOrNull { it.zOrder } ?: 0L) + 1L,
                                        brushConfig = BrushConfig(
                                            toolType = BrushToolType.FOUNTAIN_PEN,
                                            sizePt = latestSize,
                                            colorArgb = latestColor
                                        ),
                                        canonicalColorArgb = latestColor,
                                        sizePt = latestSize,
                                        samples = pts,
                                        bounds = DocRect(minX, minY, max(minX + 1f, maxX), max(minY + 1f, maxY))
                                    )
                                    latestOnChanged(latestStrokes + record)
                                }
                                livePoints.clear()
                                isActiveStylusOrTouch = false
                            }
                        }
                    }
                }
            )
    ) {
        val sx = size.width / logicalWidthPt.coerceAtLeast(1f)
        val sy = size.height / logicalHeightPt.coerceAtLeast(1f)
        // Draw subtle ruled guide lines inside note surface
        val guideColor = if (isOledMode) Color(0xFF283142) else Color(0xFFE2E8F0)
        val stepPx = 22f * sy
        if (stepPx >= 10f) {
            var y = stepPx
            while (y < size.height - 6f) {
                drawLine(guideColor, Offset(12f, y), Offset(size.width - 12f, y), strokeWidth = 1f)
                y += stepPx
            }
        }
        for (stroke in strokes) {
            drawSamplePolyline(
                samples = stroke.samples,
                canonicalColorArgb = stroke.canonicalColorArgb,
                sizePt = stroke.sizePt,
                sx = sx,
                sy = sy,
                isOledMode = isOledMode
            )
        }
        if (isActiveStylusOrTouch && livePoints.isNotEmpty()) {
            drawSamplePolyline(
                samples = livePoints,
                canonicalColorArgb = activeColorArgb,
                sizePt = strokeSizePt,
                sx = sx,
                sy = sy,
                isOledMode = isOledMode
            )
        }
    }
}

private fun DrawScope.drawSamplePolyline(
    samples: List<StylusPointSample>,
    canonicalColorArgb: Int,
    sizePt: Float,
    sx: Float,
    sy: Float,
    isOledMode: Boolean
) {
    if (samples.isEmpty()) return
    val displayColor = Color(
        if (isOledMode) ColorLuminanceInverter.invertArgbLuminance(canonicalColorArgb)
        else canonicalColorArgb
    )
    val strokePx = (sizePt * ((sx + sy) * 0.5f)).coerceAtLeast(1.5f)
    if (samples.size == 1) {
        drawCircle(
            color = displayColor,
            radius = strokePx * 0.6f,
            center = Offset(samples[0].xPt * sx, samples[0].yPt * sy)
        )
        return
    }
    val path = Path()
    path.moveTo(samples[0].xPt * sx, samples[0].yPt * sy)
    for (i in 1 until samples.size) {
        val prev = samples[i - 1]
        val cur = samples[i]
        val midX = (prev.xPt + cur.xPt) * 0.5f * sx
        val midY = (prev.yPt + cur.yPt) * 0.5f * sy
        path.quadraticBezierTo(prev.xPt * sx, prev.yPt * sy, midX, midY)
    }
    val last = samples.last()
    path.lineTo(last.xPt * sx, last.yPt * sy)
    drawPath(
        path = path,
        color = displayColor,
        style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

private fun strokeHitsCircle(
    record: PersistedStrokeRecord,
    cxPt: Float,
    cyPt: Float,
    radiusPt: Float
): Boolean {
    if (cxPt < record.bounds.leftPt - radiusPt ||
        cxPt > record.bounds.rightPt + radiusPt ||
        cyPt < record.bounds.topPt - radiusPt ||
        cyPt > record.bounds.bottomPt + radiusPt
    ) {
        return false
    }
    val rSq = radiusPt * radiusPt
    for (pt in record.samples) {
        val dx = pt.xPt - cxPt
        val dy = pt.yPt - cyPt
        if (dx * dx + dy * dy <= rSq) return true
    }
    return false
}
