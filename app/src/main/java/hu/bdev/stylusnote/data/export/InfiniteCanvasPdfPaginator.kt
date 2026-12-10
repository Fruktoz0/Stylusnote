package hu.bdev.stylusnote.data.export

import hu.bdev.stylusnote.core.math.DocRect
import hu.bdev.stylusnote.core.math.PageDimensionsPt
import hu.bdev.stylusnote.domain.model.AffineTransform2D
import hu.bdev.stylusnote.domain.model.CanvasMode
import hu.bdev.stylusnote.domain.model.PageObject
import hu.bdev.stylusnote.domain.model.PersistedStrokeRecord
import java.util.UUID
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin seam-aware paginator for [CanvasMode.INFINITE_CANVAS] pages.
 *
 * Ensures that exporting an Infinite Canvas note to PDF or converting an Infinite Canvas page to
 * fixed pages never truncates content outside `(0..widthPt, 0..heightPt)` and avoids slicing
 * cleanly through handwritten lines or embedded objects by searching for the widest whitespace
 * seam near each page boundary.
 */
object InfiniteCanvasPdfPaginator {

    private const val DEFAULT_MARGIN_PT: Float = 28f
    private const val MIN_PRINT_WIDTH_PT: Float = 120f
    private const val MIN_PRINT_HEIGHT_PT: Float = 160f
    private const val SINGLE_COLUMN_FIT_MAX_RATIO: Float = 1.45f
    private const val FIT_END_TOLERANCE_RATIO: Float = 1.04f
    private const val SEAM_SEARCH_BACK_PT: Float = 140f
    private const val SEAM_SEARCH_FORWARD_PT: Float = 20f
    private const val FORCED_CUT_OVERLAP_PT: Float = 14f
    private const val TILE_FOOTER_RESERVE_PT: Float = 16f
    private const val MIN_SLICE_ADVANCE_RATIO: Float = 0.45f
    private const val STROKE_HISTOGRAM_WEIGHT: Int = 1
    private const val OBJECT_HISTOGRAM_WEIGHT: Int = 25

    const val CONTINUOUS_PDF_PADDING_PT: Float = 40f
    const val PDF_MAX_PAGE_DIMENSION_PT: Float = 14_400f

    /**
     * Exact single-page vector PDF layout for [CanvasMode.INFINITE_CANVAS] notes:
     * fits the union content bounds + padding on one vector sheet, scaling down proportionally
     * only if the sheet would exceed the PDF 200×200 in (`14 400 pt`) page dimension cap.
     */
    data class ContinuousPdfCanvasLayout(
        val contentBoundsPt: DocRect,
        val pdfWidthPt: Float,
        val pdfHeightPt: Float,
        val scale: Float,
        val translateXPt: Float,
        val translateYPt: Float,
        val isEmptyFallback: Boolean
    )

    fun computeContinuousPdfLayout(
        strokes: List<PersistedStrokeRecord>,
        objects: List<PageObject>,
        fallbackDimensions: PageDimensionsPt = PageDimensionsPt.A4_PORTRAIT,
        paddingPt: Float = CONTINUOUS_PDF_PADDING_PT,
        maxPageDimensionPt: Float = PDF_MAX_PAGE_DIMENSION_PT
    ): ContinuousPdfCanvasLayout {
        val bounds = computeContentBounds(strokes, objects)
        if (bounds == null) {
            val w = fallbackDimensions.widthPt.coerceIn(72f, maxPageDimensionPt)
            val h = fallbackDimensions.heightPt.coerceIn(72f, maxPageDimensionPt)
            return ContinuousPdfCanvasLayout(
                contentBoundsPt = DocRect(0f, 0f, w, h),
                pdfWidthPt = w,
                pdfHeightPt = h,
                scale = 1.0f,
                translateXPt = 0f,
                translateYPt = 0f,
                isEmptyFallback = true
            )
        }

        val paddedBounds = bounds.inflate(paddingPt)
        val contentWidth = paddedBounds.widthPt.coerceAtLeast(72f)
        val contentHeight = paddedBounds.heightPt.coerceAtLeast(72f)
        val maxDim = max(contentWidth, contentHeight)
        val scale = if (maxDim > maxPageDimensionPt) {
            maxPageDimensionPt / maxDim
        } else {
            1.0f
        }
        val pdfWidthPt = (contentWidth * scale).coerceIn(72f, maxPageDimensionPt)
        val pdfHeightPt = (contentHeight * scale).coerceIn(72f, maxPageDimensionPt)
        return ContinuousPdfCanvasLayout(
            contentBoundsPt = paddedBounds,
            pdfWidthPt = pdfWidthPt,
            pdfHeightPt = pdfHeightPt,
            scale = scale,
            translateXPt = -bounds.leftPt + paddingPt,
            translateYPt = -bounds.topPt + paddingPt,
            isEmptyFallback = false
        )
    }

    /**
     * Computes the exact union bounding box across all strokes and foreground objects (excluding
     * PDF background placeholders). Returns `null` if the page is completely empty.
     */
    fun computeContentBounds(
        strokes: List<PersistedStrokeRecord>,
        objects: List<PageObject>
    ): DocRect? {
        var minL = Float.POSITIVE_INFINITY
        var minT = Float.POSITIVE_INFINITY
        var maxR = Float.NEGATIVE_INFINITY
        var maxB = Float.NEGATIVE_INFINITY
        var hasAny = false

        for (i in 0 until strokes.size) {
            val s = strokes[i]
            val pad = max(s.sizePt * 0.5f, 1f)
            val b = s.bounds.inflate(pad)
            if (!b.leftPt.isFinite() || !b.topPt.isFinite() ||
                !b.rightPt.isFinite() || !b.bottomPt.isFinite()
            ) {
                continue
            }
            minL = min(minL, b.leftPt)
            minT = min(minT, b.topPt)
            maxR = max(maxR, b.rightPt)
            maxB = max(maxB, b.bottomPt)
            hasAny = true
        }

        for (i in 0 until objects.size) {
            val obj = objects[i]
            if (obj is PageObject.PdfPageRefObject) continue
            val b = obj.bounds
            if (!b.leftPt.isFinite() || !b.topPt.isFinite() ||
                !b.rightPt.isFinite() || !b.bottomPt.isFinite()
            ) {
                continue
            }
            minL = min(minL, b.leftPt)
            minT = min(minT, b.topPt)
            maxR = max(maxR, b.rightPt)
            maxB = max(maxB, b.bottomPt)
            hasAny = true
        }

        if (!hasAny) return null
        return DocRect(
            leftPt = minL,
            topPt = minT,
            rightPt = max(maxR, minL + 4f),
            bottomPt = max(maxB, minT + 4f)
        )
    }

    /**
     * Finds clean `[sliceStart, sliceEnd]` intervals along one axis by scanning `1 pt` density
     * bins around each nominal cut position and preferring wide zero-density whitespace gaps.
     */
    fun findSmartSeamCuts(
        rangeStart: Float,
        rangeEnd: Float,
        sliceSpan: Float,
        itemSpans: List<Pair<Float, Float>>,
        itemWeights: List<Int>
    ): List<Pair<Float, Float>> {
        val safeSpan = sliceSpan.coerceAtLeast(48f)
        if (!rangeStart.isFinite() || !rangeEnd.isFinite() || rangeEnd <= rangeStart) {
            return listOf(rangeStart to max(rangeEnd, rangeStart + 1f))
        }
        if (rangeEnd - rangeStart <= safeSpan * FIT_END_TOLERANCE_RATIO) {
            return listOf(rangeStart to rangeEnd)
        }

        val slices = ArrayList<Pair<Float, Float>>()
        var curStart = rangeStart
        while (curStart < rangeEnd - 0.5f) {
            val remaining = rangeEnd - curStart
            if (remaining <= safeSpan * FIT_END_TOLERANCE_RATIO) {
                slices.add(curStart to rangeEnd)
                break
            }

            val idealCut = curStart + safeSpan
            val minCut = max(curStart + safeSpan * MIN_SLICE_ADVANCE_RATIO, idealCut - SEAM_SEARCH_BACK_PT)
            val maxCut = min(rangeEnd - 6f, idealCut + SEAM_SEARCH_FORWARD_PT)
            if (maxCut <= minCut + 2f) {
                val hardEnd = min(rangeEnd, idealCut)
                slices.add(curStart to hardEnd)
                curStart = max(curStart + 24f, hardEnd)
                continue
            }

            val binStart = floor(minCut).toInt()
            val binEnd = ceil(maxCut).toInt()
            val binCount = (binEnd - binStart + 1).coerceAtLeast(1)
            val weights = IntArray(binCount)

            for (i in 0 until itemSpans.size) {
                val (s0, s1) = itemSpans[i]
                if (s1 < binStart || s0 > binEnd) continue
                val w = itemWeights.getOrElse(i) { 1 }.coerceAtLeast(1)
                val firstBin = max(0, floor(s0).toInt() - binStart)
                val lastBin = min(binCount - 1, ceil(s1).toInt() - binStart)
                for (b in firstBin..lastBin) {
                    weights[b] += w
                }
            }

            var bestZeroScore = Float.NEGATIVE_INFINITY
            var bestZeroMid = Float.NaN
            var idx = 0
            while (idx < binCount) {
                if (weights[idx] == 0) {
                    val runStart = idx
                    while (idx + 1 < binCount && weights[idx + 1] == 0) {
                        idx++
                    }
                    val runLen = (idx - runStart + 1).toFloat()
                    val runMid = binStart + runStart + (runLen - 1f) * 0.5f
                    val score = runLen - 0.12f * abs(runMid - idealCut)
                    if (score > bestZeroScore) {
                        bestZeroScore = score
                        bestZeroMid = runMid
                    }
                }
                idx++
            }

            if (bestZeroMid.isFinite()) {
                val cutPos = bestZeroMid.coerceIn(minCut, maxCut)
                slices.add(curStart to cutPos)
                curStart = cutPos
            } else {
                var bestMinCost = Float.POSITIVE_INFINITY
                var bestCutY = idealCut
                for (b in 0 until binCount) {
                    val pos = (binStart + b).toFloat()
                    val cost = weights[b] * 10f + 0.08f * abs(pos - idealCut)
                    if (cost < bestMinCost) {
                        bestMinCost = cost
                        bestCutY = pos
                    }
                }
                val cutPos = bestCutY.coerceIn(minCut, maxCut)
                slices.add(curStart to cutPos)
                curStart = max(curStart + 32f, cutPos - FORCED_CUT_OVERLAP_PT)
            }
        }
        return slices
    }

    /**
     * Expands an [ExportablePdfPage] into 1 or more aesthetically framed fixed PDF sheets when its
     * [PagePaperConfig.canvasMode] is [CanvasMode.INFINITE_CANVAS]. Fixed pages pass through unchanged.
     */
    fun paginateInfinitePageForPdf(
        page: ExportablePdfPage,
        marginPt: Float = DEFAULT_MARGIN_PT
    ): List<ExportablePdfPage> {
        if (page.paperConfig.canvasMode != CanvasMode.INFINITE_CANVAS) {
            return listOf(page)
        }

        val dims = page.paperConfig.pageDimensions
        val sheetW = dims.widthPt.coerceAtLeast(180f)
        val sheetH = dims.heightPt.coerceAtLeast(240f)
        val printW = (sheetW - marginPt * 2f).coerceAtLeast(MIN_PRINT_WIDTH_PT)
        val printH = (sheetH - marginPt * 2f).coerceAtLeast(MIN_PRINT_HEIGHT_PT)
        val fixedPaper = page.paperConfig.copy(canvasMode = CanvasMode.FIXED_PAGE)

        val content = computeContentBounds(page.strokes, page.objects)
            ?: return listOf(
                page.copy(
                    paperConfig = fixedPaper,
                    strokes = emptyList(),
                    objects = emptyList(),
                    liveInkStrokesById = emptyMap()
                )
            )

        val ySpans = ArrayList<Pair<Float, Float>>(page.strokes.size + page.objects.size)
        val yWeights = ArrayList<Int>(page.strokes.size + page.objects.size)
        val xSpans = ArrayList<Pair<Float, Float>>(page.strokes.size + page.objects.size)
        val xWeights = ArrayList<Int>(page.strokes.size + page.objects.size)

        for (i in 0 until page.strokes.size) {
            val b = page.strokes[i].bounds.inflate(max(page.strokes[i].sizePt * 0.5f, 1f))
            ySpans.add(b.topPt to b.bottomPt)
            yWeights.add(STROKE_HISTOGRAM_WEIGHT)
            xSpans.add(b.leftPt to b.rightPt)
            xWeights.add(STROKE_HISTOGRAM_WEIGHT)
        }
        for (i in 0 until page.objects.size) {
            val obj = page.objects[i]
            if (obj is PageObject.PdfPageRefObject) continue
            ySpans.add(obj.bounds.topPt to obj.bounds.bottomPt)
            yWeights.add(OBJECT_HISTOGRAM_WEIGHT)
            xSpans.add(obj.bounds.leftPt to obj.bounds.rightPt)
            xWeights.add(OBJECT_HISTOGRAM_WEIGHT)
        }

        val contentW = content.widthPt.coerceAtLeast(1f)
        val isSingleColumn = contentW <= printW * SINGLE_COLUMN_FIT_MAX_RATIO

        val outPages = ArrayList<ExportablePdfPage>()
        if (isSingleColumn) {
            val scale = min(1.0f, printW / contentW)
            val sliceDocH = printH / scale
            val yCuts = findSmartSeamCuts(
                rangeStart = content.topPt,
                rangeEnd = content.bottomPt,
                sliceSpan = sliceDocH,
                itemSpans = ySpans,
                itemWeights = yWeights
            )
            val tx = marginPt + (printW - contentW * scale) * 0.5f - content.leftPt * scale
            for ((idx, band) in yCuts.withIndex()) {
                val (yTop, yBottom) = band
                val queryRect = DocRect(
                    leftPt = content.leftPt - 4f,
                    topPt = yTop - 2f,
                    rightPt = content.rightPt + 4f,
                    bottomPt = yBottom + 2f
                )
                val sliceStrokes = page.strokes.filter { strokeIntersects(it, queryRect) }
                val sliceObjects = page.objects.filter { obj ->
                    obj !is PageObject.PdfPageRefObject && obj.bounds.intersects(queryRect)
                }
                if (sliceStrokes.isEmpty() && sliceObjects.isEmpty() && outPages.isNotEmpty()) {
                    continue
                }
                val ty = marginPt - yTop * scale
                val affine = AffineTransform2D(
                    scaleX = scale,
                    scaleY = scale,
                    translateXPt = tx,
                    translateYPt = ty
                )
                val mappedStrokes = sliceStrokes.map { it.withTransform(affine) }
                val mappedObjects = sliceObjects.map { it.transform(affine) }
                val clipRect = DocRect(
                    leftPt = (marginPt - 4f).coerceAtLeast(0f),
                    topPt = (marginPt - 2f).coerceAtLeast(0f),
                    rightPt = (sheetW - marginPt + 4f).coerceAtMost(sheetW),
                    bottomPt = (marginPt + (yBottom - yTop) * scale + 2f).coerceAtMost(sheetH)
                )
                outPages.add(
                    ExportablePdfPage(
                        pageNumberOneBased = page.pageNumberOneBased + outPages.size,
                        paperConfig = fixedPaper,
                        strokes = mappedStrokes,
                        objects = mappedObjects,
                        backgroundPdfAssetId = if (idx == 0) page.backgroundPdfAssetId else null,
                        backgroundPdfPageIndex = if (idx == 0) page.backgroundPdfPageIndex else null,
                        liveInkStrokesById = emptyMap(),
                        sliceClipRectPt = clipRect,
                        tileFooterLabel = null
                    )
                )
            }
        } else {
            val yCuts = findSmartSeamCuts(
                rangeStart = content.topPt,
                rangeEnd = content.bottomPt,
                sliceSpan = (printH - TILE_FOOTER_RESERVE_PT).coerceAtLeast(120f),
                itemSpans = ySpans,
                itemWeights = yWeights
            )
            val xCuts = findSmartSeamCuts(
                rangeStart = content.leftPt,
                rangeEnd = content.rightPt,
                sliceSpan = printW,
                itemSpans = xSpans,
                itemWeights = xWeights
            )
            val nonEmptyTiles = ArrayList<Triple<Int, Int, DocRect>>()
            for (r in 0 until yCuts.size) {
                val (yTop, yBottom) = yCuts[r]
                for (c in 0 until xCuts.size) {
                    val (xLeft, xRight) = xCuts[c]
                    val tileRect = DocRect(
                        leftPt = xLeft - 2f,
                        topPt = yTop - 2f,
                        rightPt = xRight + 2f,
                        bottomPt = yBottom + 2f
                    )
                    val hasAny = page.strokes.any { strokeIntersects(it, tileRect) } ||
                        page.objects.any { it !is PageObject.PdfPageRefObject && it.bounds.intersects(tileRect) }
                    if (hasAny) {
                        nonEmptyTiles.add(Triple(r, c, DocRect(xLeft, yTop, xRight, yBottom)))
                    }
                }
            }
            val totalTiles = nonEmptyTiles.size.coerceAtLeast(1)
            for ((tileIdx, entry) in nonEmptyTiles.withIndex()) {
                val (rowIdx, colIdx, tileDoc) = entry
                val queryRect = tileDoc.inflate(2f)
                val sliceStrokes = page.strokes.filter { strokeIntersects(it, queryRect) }
                val sliceObjects = page.objects.filter { obj ->
                    obj !is PageObject.PdfPageRefObject && obj.bounds.intersects(queryRect)
                }
                val tx = marginPt - tileDoc.leftPt
                val ty = marginPt - tileDoc.topPt
                val affine = AffineTransform2D.translation(tx, ty)
                val mappedStrokes = sliceStrokes.map { it.withTransform(affine) }
                val mappedObjects = sliceObjects.map { it.transform(affine) }
                val clipRect = DocRect(
                    leftPt = (marginPt - 2f).coerceAtLeast(0f),
                    topPt = (marginPt - 2f).coerceAtLeast(0f),
                    rightPt = (marginPt + tileDoc.widthPt + 2f).coerceAtMost(sheetW),
                    bottomPt = (marginPt + tileDoc.heightPt + 2f).coerceAtMost(sheetH - 12f)
                )
                val footer = if (totalTiles > 1) {
                    "Részlet ${tileIdx + 1}/$totalTiles (${rowIdx + 1}. sor, ${colIdx + 1}. oszlop)"
                } else {
                    null
                }
                outPages.add(
                    ExportablePdfPage(
                        pageNumberOneBased = page.pageNumberOneBased + outPages.size,
                        paperConfig = fixedPaper,
                        strokes = mappedStrokes,
                        objects = mappedObjects,
                        liveInkStrokesById = emptyMap(),
                        sliceClipRectPt = clipRect,
                        tileFooterLabel = footer
                    )
                )
            }
        }

        if (outPages.isEmpty()) {
            return listOf(
                page.copy(
                    paperConfig = fixedPaper,
                    strokes = emptyList(),
                    objects = emptyList(),
                    liveInkStrokesById = emptyMap()
                )
            )
        }
        return outPages
    }

    /**
     * Losslessly partitions Infinite Canvas strokes and objects into fixed `[0..widthPt, 0..heightPt]`
     * slices when the user converts a page from [CanvasMode.INFINITE_CANVAS] to [CanvasMode.FIXED_PAGE].
     */
    fun reflowInfiniteContentToFixedPages(
        strokes: List<PersistedStrokeRecord>,
        objects: List<PageObject>,
        targetDimensions: PageDimensionsPt,
        templateType: hu.bdev.stylusnote.domain.model.PaperTemplateType =
            hu.bdev.stylusnote.domain.model.PaperTemplateType.GRID_5MM,
        marginPt: Float = 24f
    ): List<Pair<List<PersistedStrokeRecord>, List<PageObject>>> {
        val content = computeContentBounds(strokes, objects)
            ?: return listOf(strokes to objects)

        val fitsDirectlyInSingleFixedSheet =
            content.leftPt >= 0f &&
                content.topPt >= 0f &&
                content.rightPt <= targetDimensions.widthPt &&
                content.bottomPt <= targetDimensions.heightPt
        if (fitsDirectlyInSingleFixedSheet) {
            return listOf(strokes to objects)
        }

        val dummyPage = ExportablePdfPage(
            pageNumberOneBased = 1,
            paperConfig = hu.bdev.stylusnote.domain.model.PagePaperConfig(
                canvasMode = CanvasMode.INFINITE_CANVAS,
                pageDimensions = targetDimensions,
                templateType = templateType
            ),
            strokes = strokes,
            objects = objects
        )
        val paginated = paginateInfinitePageForPdf(dummyPage, marginPt = marginPt)
        val seenStrokeIds = HashSet<String>(strokes.size)
        val seenObjectIds = HashSet<String>(objects.size)

        return paginated.map { slice ->
            val uniqueStrokes = slice.strokes.map { rec ->
                if (seenStrokeIds.add(rec.id)) rec else rec.copy(id = UUID.randomUUID().toString())
            }
            val uniqueObjects = slice.objects.map { obj ->
                if (seenObjectIds.add(obj.id)) {
                    obj
                } else {
                    obj.duplicateWith(
                        newId = UUID.randomUUID().toString(),
                        newZOrder = obj.zOrder,
                        affine = AffineTransform2D.IDENTITY
                    )
                }
            }
            uniqueStrokes to uniqueObjects
        }
    }

    private fun strokeIntersects(record: PersistedStrokeRecord, rect: DocRect): Boolean {
        val pad = max(record.sizePt * 0.5f, 1f)
        return record.bounds.inflate(pad).intersects(rect)
    }
}
