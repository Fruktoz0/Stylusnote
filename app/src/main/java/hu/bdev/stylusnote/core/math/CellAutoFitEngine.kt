package hu.bdev.stylusnote.core.math

import android.graphics.Bitmap
import android.graphics.Color
import hu.bdev.stylusnote.domain.model.AffineTransform2D
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Computed affine adjustment for fitting handwritten strokes inside an enclosing PDF form box or
 * table cell while preserving multi-line relative stroke layout.
 */
data class CellAutoFitResult(
    val affine: AffineTransform2D,
    val scaleFactor: Float,
    val needsTransform: Boolean
)

/**
 * Pure-Kotlin uniform auto-fit geometry engine for cell-constrained handwriting (multi-line stacked
 * numbers, expressions, or short labels).
 */
object CellAutoFitEngine {

    /**
     * Computes an aspect-preserving affine transform mapping [contentBounds] inside [cellBounds]
     * with [paddingPt] margin on all sides. If the content already fits inside the padded cell
     * (within `0.5 pt` tolerance), returns [AffineTransform2D.IDENTITY] and `needsTransform = false`.
     */
    fun computeAutoFitAffine(
        contentBounds: DocRect,
        cellBounds: DocRect,
        paddingPt: Float = 3f,
        minScale: Float = 0.22f
    ): CellAutoFitResult {
        val padX = paddingPt.coerceAtLeast(0f).coerceAtMost(cellBounds.widthPt * 0.15f)
        val padY = paddingPt.coerceAtLeast(0f).coerceAtMost(cellBounds.heightPt * 0.15f)
        val inner = DocRect(
            leftPt = cellBounds.leftPt + padX,
            topPt = cellBounds.topPt + padY,
            rightPt = (cellBounds.rightPt - padX).coerceAtLeast(cellBounds.leftPt + padX + 1f),
            bottomPt = (cellBounds.bottomPt - padY).coerceAtLeast(cellBounds.topPt + padY + 1f)
        )

        val fitsAlready = contentBounds.leftPt >= inner.leftPt - 0.5f &&
            contentBounds.rightPt <= inner.rightPt + 0.5f &&
            contentBounds.topPt >= inner.topPt - 0.5f &&
            contentBounds.bottomPt <= inner.bottomPt + 0.5f
        if (fitsAlready) {
            return CellAutoFitResult(AffineTransform2D.IDENTITY, 1f, needsTransform = false)
        }

        val srcW = contentBounds.widthPt.coerceAtLeast(1f)
        val srcH = contentBounds.heightPt.coerceAtLeast(1f)
        val scale = min(1f, min(inner.widthPt / srcW, inner.heightPt / srcH))
            .coerceIn(minScale.coerceIn(0.05f, 1f), 1f)

        val scaledW = srcW * scale
        val scaledH = srcH * scale

        val targetLeft = if (scaledW >= inner.widthPt) {
            inner.centerXPt - scaledW * 0.5f
        } else {
            contentBounds.leftPt.coerceIn(inner.leftPt, inner.rightPt - scaledW)
        }
        val targetTop = if (scaledH >= inner.heightPt) {
            inner.centerYPt - scaledH * 0.5f
        } else {
            contentBounds.topPt.coerceIn(inner.topPt, inner.bottomPt - scaledH)
        }

        val tx = targetLeft - scale * contentBounds.leftPt
        val ty = targetTop - scale * contentBounds.topPt
        val affine = AffineTransform2D(
            scaleX = scale,
            scaleY = scale,
            translateXPt = tx,
            translateYPt = ty
        )
        return CellAutoFitResult(
            affine = affine,
            scaleFactor = scale,
            needsTransform = true
        )
    }
}

/**
 * Offline grid/box cell detector for imported PDF bitmaps.
 *
 * Traces outward from the stylus start coordinate to find continuous horizontal and vertical
 * grid/border walls, validates 4-sided enclosure so stray underlines or text glyphs are rejected,
 * and maps the enclosing pixel rectangle back into document PDF points.
 */
object PdfCellGeometryDetector {

    fun detectEnclosingCellInBitmap(
        bitmap: Bitmap,
        docWidthPt: Float,
        docHeightPt: Float,
        startXPt: Float,
        startYPt: Float
    ): DocRect? {
        if (bitmap.isRecycled || bitmap.width < 32 || bitmap.height < 24) return null
        if (docWidthPt <= 0f || docHeightPt <= 0f) return null

        val startXPx = ((startXPt / docWidthPt) * bitmap.width).roundToInt()
            .coerceIn(1, bitmap.width - 2)
        val startYPx = ((startYPt / docHeightPt) * bitmap.height).roundToInt()
            .coerceIn(1, bitmap.height - 2)

        val roiHalfW = min(bitmap.width, max(120, (bitmap.width * 0.72f).roundToInt()))
        val roiHalfH = min(bitmap.height, max(80, (bitmap.height * 0.45f).roundToInt()))
        val roiLeft = (startXPx - roiHalfW).coerceAtLeast(0)
        val roiTop = (startYPx - roiHalfH).coerceAtLeast(0)
        val roiRight = (startXPx + roiHalfW).coerceAtMost(bitmap.width - 1)
        val roiBottom = (startYPx + roiHalfH).coerceAtMost(bitmap.height - 1)
        val roiW = roiRight - roiLeft + 1
        val roiH = roiBottom - roiTop + 1
        if (roiW < 24 || roiH < 14) return null

        val pixels = IntArray(roiW * roiH)
        bitmap.getPixels(pixels, 0, roiW, roiLeft, roiTop, roiW, roiH)

        val localCell = detectEnclosingCellPx(
            widthPx = roiW,
            heightPx = roiH,
            isDark = { x, y ->
                val c = pixels[y * roiW + x]
                val lum = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
                Color.alpha(c) >= 96 && lum < 195
            },
            startXPx = startXPx - roiLeft,
            startYPx = startYPx - roiTop,
            minCellWidthPx = max(18, (bitmap.width * 0.025f).roundToInt()),
            minCellHeightPx = max(12, (bitmap.height * 0.014f).roundToInt()),
            maxCellWidthPx = (bitmap.width * 0.78f).roundToInt(),
            maxCellHeightPx = (bitmap.height * 0.50f).roundToInt()
        ) ?: return null

        val pxToDocX = docWidthPt / bitmap.width.toFloat()
        val pxToDocY = docHeightPt / bitmap.height.toFloat()
        return DocRect(
            leftPt = (roiLeft + localCell[0]) * pxToDocX,
            topPt = (roiTop + localCell[1]) * pxToDocY,
            rightPt = (roiLeft + localCell[2]) * pxToDocX,
            bottomPt = (roiTop + localCell[3]) * pxToDocY
        )
    }

    /**
     * Pure-Kotlin enclosing rectangle detector testable on synthetic bitmaps without Android UI.
     * Returns `[leftPx, topPx, rightPx, bottomPx]` or `null` when no closed cell surrounds
     * `([startXPx], [startYPx])`.
     */
    fun detectEnclosingCellPx(
        widthPx: Int,
        heightPx: Int,
        isDark: (x: Int, y: Int) -> Boolean,
        startXPx: Int,
        startYPx: Int,
        minCellWidthPx: Int = 20,
        minCellHeightPx: Int = 14,
        maxCellWidthPx: Int = (widthPx * 0.78f).roundToInt(),
        maxCellHeightPx: Int = (heightPx * 0.50f).roundToInt()
    ): IntArray? {
        if (widthPx < minCellWidthPx || heightPx < minCellHeightPx) return null
        if (startXPx !in 1 until widthPx - 1 || startYPx !in 1 until heightPx - 1) return null

        val minWallSpanY = max(10, minCellHeightPx / 2)
        val minWallSpanX = max(14, minCellWidthPx / 2)

        val leftX = findVerticalWall(
            widthPx = widthPx,
            heightPx = heightPx,
            isDark = isDark,
            startX = startXPx - 1,
            step = -1,
            anchorY = startYPx,
            minContinuousSpan = minWallSpanY,
            maxSearchDist = maxCellWidthPx
        ) ?: return null

        val rightX = findVerticalWall(
            widthPx = widthPx,
            heightPx = heightPx,
            isDark = isDark,
            startX = startXPx + 1,
            step = 1,
            anchorY = startYPx,
            minContinuousSpan = minWallSpanY,
            maxSearchDist = maxCellWidthPx - (startXPx - leftX)
        ) ?: return null

        val cellW = rightX - leftX
        if (cellW < minCellWidthPx || cellW > maxCellWidthPx) return null

        val topY = findHorizontalWall(
            widthPx = widthPx,
            heightPx = heightPx,
            isDark = isDark,
            startY = startYPx - 1,
            step = -1,
            leftX = leftX,
            rightX = rightX,
            minContinuousSpan = min(minWallSpanX, cellW),
            maxSearchDist = maxCellHeightPx
        ) ?: return null

        val bottomY = findHorizontalWall(
            widthPx = widthPx,
            heightPx = heightPx,
            isDark = isDark,
            startY = startYPx + 1,
            step = 1,
            leftX = leftX,
            rightX = rightX,
            minContinuousSpan = min(minWallSpanX, cellW),
            maxSearchDist = maxCellHeightPx - (startYPx - topY)
        ) ?: return null

        val cellH = bottomY - topY
        if (cellH < minCellHeightPx || cellH > maxCellHeightPx) return null

        // Verify substantial border continuity along all 4 sides of the candidate rectangle
        // so open lines or printed prose lines never falsely trigger auto-fit.
        val topCov = horizontalWallCoverage(widthPx, heightPx, isDark, leftX, rightX, topY)
        val bottomCov = horizontalWallCoverage(widthPx, heightPx, isDark, leftX, rightX, bottomY)
        val leftCov = verticalWallCoverage(widthPx, heightPx, isDark, leftX, topY, bottomY)
        val rightCov = verticalWallCoverage(widthPx, heightPx, isDark, rightX, topY, bottomY)

        if (minOf(topCov, bottomCov, leftCov, rightCov) < 0.45f) return null

        return intArrayOf(leftX, topY, rightX, bottomY)
    }

    private fun findVerticalWall(
        widthPx: Int,
        heightPx: Int,
        isDark: (Int, Int) -> Boolean,
        startX: Int,
        step: Int,
        anchorY: Int,
        minContinuousSpan: Int,
        maxSearchDist: Int
    ): Int? {
        var x = startX
        var steps = 0
        while (x in 0 until widthPx && steps <= maxSearchDist) {
            if (isDark(x, anchorY)) {
                var up = anchorY
                while (up > 0 && hasDarkInHorizontalBand(widthPx, isDark, x, up - 1)) up--
                var down = anchorY
                while (down < heightPx - 1 && hasDarkInHorizontalBand(widthPx, isDark, x, down + 1)) down++
                if (down - up + 1 >= minContinuousSpan) {
                    return x
                }
            }
            x += step
            steps++
        }
        return null
    }

    private fun findHorizontalWall(
        widthPx: Int,
        heightPx: Int,
        isDark: (Int, Int) -> Boolean,
        startY: Int,
        step: Int,
        leftX: Int,
        rightX: Int,
        minContinuousSpan: Int,
        maxSearchDist: Int
    ): Int? {
        val midX = ((leftX + rightX) / 2).coerceIn(0, widthPx - 1)
        val quarterX = (leftX + (rightX - leftX) / 4).coerceIn(0, widthPx - 1)
        val threeQuarterX = (leftX + ((rightX - leftX) * 3) / 4).coerceIn(0, widthPx - 1)
        var y = startY
        var steps = 0
        while (y in 0 until heightPx && steps <= maxSearchDist) {
            val probeHit = isDark(midX, y) || isDark(quarterX, y) || isDark(threeQuarterX, y)
            if (probeHit) {
                val cov = horizontalWallCoverage(widthPx, heightPx, isDark, leftX, rightX, y)
                if (cov >= 0.55f && ((rightX - leftX) * cov).roundToInt() >= minContinuousSpan) {
                    return y
                }
            }
            y += step
            steps++
        }
        return null
    }

    private fun hasDarkInHorizontalBand(
        widthPx: Int,
        isDark: (Int, Int) -> Boolean,
        cx: Int,
        y: Int
    ): Boolean {
        for (dx in -1..1) {
            val x = cx + dx
            if (x in 0 until widthPx && isDark(x, y)) return true
        }
        return false
    }

    private fun horizontalWallCoverage(
        widthPx: Int,
        heightPx: Int,
        isDark: (Int, Int) -> Boolean,
        leftX: Int,
        rightX: Int,
        y: Int
    ): Float {
        val x0 = max(0, leftX)
        val x1 = min(widthPx - 1, rightX)
        val total = (x1 - x0 + 1).coerceAtLeast(1)
        var hits = 0
        for (x in x0..x1) {
            var any = false
            for (dy in -1..1) {
                val py = y + dy
                if (py in 0 until heightPx && isDark(x, py)) {
                    any = true
                    break
                }
            }
            if (any) hits++
        }
        return hits.toFloat() / total.toFloat()
    }

    private fun verticalWallCoverage(
        widthPx: Int,
        heightPx: Int,
        isDark: (Int, Int) -> Boolean,
        x: Int,
        topY: Int,
        bottomY: Int
    ): Float {
        val y0 = max(0, topY)
        val y1 = min(heightPx - 1, bottomY)
        val total = (y1 - y0 + 1).coerceAtLeast(1)
        var hits = 0
        for (y in y0..y1) {
            var any = false
            for (dx in -1..1) {
                val px = x + dx
                if (px in 0 until widthPx && isDark(px, y)) {
                    any = true
                    break
                }
            }
            if (any) hits++
        }
        return hits.toFloat() / total.toFloat()
    }
}
