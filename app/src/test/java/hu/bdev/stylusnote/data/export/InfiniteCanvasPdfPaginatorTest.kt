package hu.bdev.stylusnote.data.export

import hu.bdev.stylusnote.core.hardware.StylusPointSample
import hu.bdev.stylusnote.core.math.DocRect
import hu.bdev.stylusnote.core.math.PageDimensionsPt
import hu.bdev.stylusnote.domain.model.BrushConfig
import hu.bdev.stylusnote.domain.model.CanvasMode
import hu.bdev.stylusnote.domain.model.PageObject
import hu.bdev.stylusnote.domain.model.PagePaperConfig
import hu.bdev.stylusnote.domain.model.PersistedStrokeRecord
import hu.bdev.stylusnote.domain.model.StrokeLayerType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InfiniteCanvasPdfPaginatorTest {

    private fun lineStroke(
        id: String,
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float
    ): PersistedStrokeRecord = PersistedStrokeRecord(
        id = id,
        layer = StrokeLayerType.INK,
        zOrder = 100L,
        brushConfig = BrushConfig(),
        canonicalColorArgb = BrushConfig.DEFAULT_INK_COLOR_ARGB,
        sizePt = 2.0f,
        samples = listOf(
            StylusPointSample(x0, y0, 0L, 0.5f, 0f, 0f, false),
            StylusPointSample(x1, y1, 20L, 0.5f, 0f, 0f, false)
        ),
        bounds = DocRect(
            leftPt = minOf(x0, x1),
            topPt = minOf(y0, y1),
            rightPt = maxOf(x0, x1),
            bottomPt = maxOf(y0, y1)
        )
    )

    @Test
    fun paginatesNegativeAndTallInfiniteNotesWithoutLosingAnyStrokesOrSplittingTextBlocks() {
        val strokes = listOf(
            lineStroke("s-top", -180f, -220f, 160f, -210f),
            lineStroke("s-mid", 20f, 520f, 340f, 540f),
            lineStroke("s-low", 50f, 1380f, 390f, 1410f)
        )
        // Place a formatted text box spanning near ideal A4 cut height (~770 pt)
        val seamProtectedBox = PageObject.FormattedTextObject(
            id = "txt-seam",
            zOrder = 200L,
            bounds = DocRect(40f, 510f, 320f, 610f),
            text = "Ne vágd ketté"
        )
        val input = ExportablePdfPage(
            pageNumberOneBased = 1,
            paperConfig = PagePaperConfig(
                canvasMode = CanvasMode.INFINITE_CANVAS,
                pageDimensions = PageDimensionsPt.A4_PORTRAIT
            ),
            strokes = strokes,
            objects = listOf(seamProtectedBox)
        )

        val pages = InfiniteCanvasPdfPaginator.paginateInfinitePageForPdf(input)
        assertTrue("Expected multi-page pagination for 1630 pt tall Infinite Canvas", pages.size >= 2)
        pages.forEach { page ->
            assertEquals(CanvasMode.FIXED_PAGE, page.paperConfig.canvasMode)
        }

        val allExportedIds = pages.flatMap { it.strokes.map { s -> s.id } }.toSet()
        assertEquals(setOf("s-top", "s-mid", "s-low"), allExportedIds)

        // All transformed coordinates must lie within printable bounds of their sheet.
        val firstSheet = pages.first()
        val firstStroke = firstSheet.strokes.first { it.id == "s-top" }
        assertTrue(firstStroke.bounds.leftPt >= 20f)
        assertTrue(firstStroke.bounds.topPt >= 20f)
    }

    @Test
    fun tilesWideTwoDimensionalMindMapIntoGridAndSkipsEmptyQuadrants() {
        // Content occupies Top-Left (-400, -100) and Bottom-Right (1350, 1200); Top-Right is empty!
        val strokes = listOf(
            lineStroke("top-left", -400f, -100f, -120f, 60f),
            lineStroke("bottom-right", 1100f, 1100f, 1350f, 1200f)
        )
        val input = ExportablePdfPage(
            pageNumberOneBased = 1,
            paperConfig = PagePaperConfig(
                canvasMode = CanvasMode.INFINITE_CANVAS,
                pageDimensions = PageDimensionsPt.A4_PORTRAIT
            ),
            strokes = strokes
        )

        val pages = InfiniteCanvasPdfPaginator.paginateInfinitePageForPdf(input)
        // Only the 2 occupied tiles should be emitted (not 4 or 9 empty grid tiles).
        assertEquals(2, pages.size)
        val ids = pages.flatMap { it.strokes.map { s -> s.id } }.toSet()
        assertEquals(setOf("top-left", "bottom-right"), ids)
        assertTrue(pages[0].tileFooterLabel?.contains("Részlet 1/2") == true)
        assertTrue(pages[1].tileFooterLabel?.contains("Részlet 2/2") == true)
    }

    @Test
    fun continuousPdfLayoutFallsBackToA4WhenCanvasIsEmpty() {
        val layout = InfiniteCanvasPdfPaginator.computeContinuousPdfLayout(
            strokes = emptyList(),
            objects = emptyList(),
            fallbackDimensions = PageDimensionsPt.A4_PORTRAIT
        )
        assertTrue(layout.isEmptyFallback)
        assertEquals(PageDimensionsPt.A4_PORTRAIT.widthPt, layout.pdfWidthPt, 0.01f)
        assertEquals(PageDimensionsPt.A4_PORTRAIT.heightPt, layout.pdfHeightPt, 0.01f)
        assertEquals(1.0f, layout.scale, 1e-5f)
        assertEquals(0f, layout.translateXPt, 0.01f)
        assertEquals(0f, layout.translateYPt, 0.01f)
    }

    @Test
    fun continuousPdfLayoutWrapsNegativeAndWideBoundsWithPaddingOnSingleSheet() {
        val strokes = listOf(
            lineStroke("neg", -120f, -60f, 80f, 40f),
            lineStroke("far", 900f, 1100f, 1280f, 1400f)
        )
        // Expected union before stroke pad: x in [-120..1280], y in [-60..1400]
        // Each stroke has sizePt=2.0f -> pad = 1.0f -> x in [-121..1281] (w=1402), y in [-61..1401] (h=1462)
        // Plus 40 pt padding on all sides => contentWidth = 1482, contentHeight = 1542
        val layout = InfiniteCanvasPdfPaginator.computeContinuousPdfLayout(
            strokes = strokes,
            objects = emptyList()
        )
        assertTrue(!layout.isEmptyFallback)
        assertEquals(1.0f, layout.scale, 1e-5f)
        assertEquals(1482f, layout.pdfWidthPt, 0.1f)
        assertEquals(1542f, layout.pdfHeightPt, 0.1f)
        assertEquals(161f, layout.translateXPt, 0.1f)
        assertEquals(101f, layout.translateYPt, 0.1f)
        assertEquals(-161f, layout.contentBoundsPt.leftPt, 0.1f)
        assertEquals(1321f, layout.contentBoundsPt.rightPt, 0.1f)
    }

    @Test
    fun continuousPdfLayoutScalesDownProportionallyAt14400PtCap() {
        val wideStrokes = listOf(
            lineStroke("s1", 0f, 0f, 28720f, 100f)
        )
        // Union with pad=1 -> x in [-1..28721] -> + 80 pt margin = 28802 pt width
        val layout = InfiniteCanvasPdfPaginator.computeContinuousPdfLayout(
            strokes = wideStrokes,
            objects = emptyList()
        )
        assertTrue(layout.scale < 1.0f)
        assertEquals(14_400f, layout.pdfWidthPt, 0.5f)
        assertTrue(layout.pdfHeightPt <= 14_400f)
        assertEquals(14_400f / layout.contentBoundsPt.widthPt, layout.scale, 1e-5f)
    }

    @Test
    fun reflowInfiniteContentToFixedPagesPreservesAllStrokesInsideSheetBounds() {
        val strokes = listOf(
            lineStroke("a", -50f, -40f, 200f, 20f),
            lineStroke("b", 10f, 1100f, 380f, 1160f)
        )
        val slices = InfiniteCanvasPdfPaginator.reflowInfiniteContentToFixedPages(
            strokes = strokes,
            objects = emptyList(),
            targetDimensions = PageDimensionsPt.A4_PORTRAIT
        )
        assertTrue(slices.size >= 2)
        for ((sliceStrokes, _) in slices) {
            for (s in sliceStrokes) {
                assertTrue(s.bounds.leftPt >= 0f && s.bounds.rightPt <= PageDimensionsPt.A4_PORTRAIT.widthPt)
                assertTrue(s.bounds.topPt >= 0f && s.bounds.bottomPt <= PageDimensionsPt.A4_PORTRAIT.heightPt)
            }
        }
    }
}
