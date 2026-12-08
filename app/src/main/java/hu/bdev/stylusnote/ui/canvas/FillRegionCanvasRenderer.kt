package hu.bdev.stylusnote.ui.canvas

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import hu.bdev.stylusnote.core.math.ColorLuminanceInverter
import hu.bdev.stylusnote.domain.model.BrushConfig
import hu.bdev.stylusnote.domain.model.PageObject
import kotlin.math.roundToInt

/**
 * Software vector renderer for Layer-2b [PageObject.FillRegionObject] shapes, shared by both
 * [StylusDrawingSurface] (`DryCanvasView`) and [hu.bdev.stylusnote.data.export.CanvasPageVectorRenderer].
 *
 * Uses `EVEN_ODD` fill rules so genuine nested rings render cleanly, adapts colors for OLED dark
 * backgrounds, and keeps alpha bounded so handwritten notes over filled areas stay crisp.
 */
object FillRegionCanvasRenderer {

    private val threadPaint = ThreadLocal.withInitial {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
    }
    private val threadPath = ThreadLocal.withInitial { Path() }

    fun drawFillRegion(
        canvas: Canvas,
        obj: PageObject.FillRegionObject,
        isOledMode: Boolean
    ) {
        if (obj.outerContour.size < 3) return
        val pathScratch = threadPath.get()!!
        val fillPaint = threadPaint.get()!!
        pathScratch.reset()
        pathScratch.fillType = Path.FillType.EVEN_ODD

        pathScratch.moveTo(obj.outerContour[0].xPt, obj.outerContour[0].yPt)
        for (i in 1 until obj.outerContour.size) {
            pathScratch.lineTo(obj.outerContour[i].xPt, obj.outerContour[i].yPt)
        }
        pathScratch.close()

        for (h in 0 until obj.holeContours.size) {
            val hole = obj.holeContours[h]
            if (hole.size < 3) continue
            pathScratch.moveTo(hole[0].xPt, hole[0].yPt)
            for (i in 1 until hole.size) {
                pathScratch.lineTo(hole[i].xPt, hole[i].yPt)
            }
            pathScratch.close()
        }

        val clampedAlpha = obj.opacity.coerceIn(BrushConfig.MIN_FILL_OPACITY, BrushConfig.MAX_FILL_OPACITY)
        val resolvedRgb = if (isOledMode) {
            ColorLuminanceInverter.invertArgbLuminance((0xFF shl 24) or (obj.canonicalColorArgb and 0x00FFFFFF))
        } else {
            obj.canonicalColorArgb
        }
        val effectiveAlpha = if (isOledMode) (clampedAlpha * 0.85f).coerceIn(0.10f, 0.50f) else clampedAlpha
        val alphaByte = (effectiveAlpha * 255f).roundToInt().coerceIn(24, 200)
        fillPaint.color = (alphaByte shl 24) or (resolvedRgb and 0x00FFFFFF)
        canvas.drawPath(pathScratch, fillPaint)
    }
}
