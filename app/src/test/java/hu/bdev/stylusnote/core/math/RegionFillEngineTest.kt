package hu.bdev.stylusnote.core.math

import hu.bdev.stylusnote.domain.model.GeometricShapeType
import hu.bdev.stylusnote.domain.model.PageObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class RegionFillEngineTest {

    private val sheetWindow = DocRect(0f, 0f, 595f, 842f)

    @Test
    fun fillsClosedHandDrawnRectangleTightly() {
        val box = FillBarrierPolyline(
            points = listOf(
                DocPoint(80f, 100f),
                DocPoint(280f, 100f),
                DocPoint(280f, 220f),
                DocPoint(80f, 220f),
                DocPoint(80f, 100f)
            ),
            strokeWidthPt = 2.0f,
            isClosed = true
        )

        val outcome = RegionFillEngine.computeFillRegion(
            tapPt = DocPoint(180f, 160f),
            barriers = listOf(box),
            searchWindow = sheetWindow
        )

        assertTrue(outcome is RegionFillOutcome.Filled)
        val filled = outcome as RegionFillOutcome.Filled
        assertTrue(filled.outerContour.size >= 4)
        assertTrue(filled.holeContours.isEmpty())
        assertEquals(0f, filled.closedGapPt, 0.1f)
        assertTrue(filled.bounds.leftPt in 74f..86f)
        assertTrue(filled.bounds.rightPt in 274f..286f)
        assertTrue(filled.bounds.topPt in 94f..106f)
        assertTrue(filled.bounds.bottomPt in 214f..226f)
    }

    @Test
    fun bridgesUnclosedSquareCornerGapAndFillsWithoutLeaking() {
        // Hand-drawn square missing a 26 pt corner gap at the top-left!
        val unclosedSquare = FillBarrierPolyline(
            points = listOf(
                DocPoint(126f, 100f),
                DocPoint(300f, 100f),
                DocPoint(300f, 260f),
                DocPoint(100f, 260f),
                DocPoint(100f, 106f)
            ),
            strokeWidthPt = 2.2f,
            isClosed = false
        )

        val outcome = RegionFillEngine.computeFillRegion(
            tapPt = DocPoint(200f, 180f),
            barriers = listOf(unclosedSquare),
            searchWindow = sheetWindow
        )

        assertTrue("Expected unclosed square with 26 pt corner gap to fill cleanly", outcome is RegionFillOutcome.Filled)
        val filled = outcome as RegionFillOutcome.Filled
        assertTrue(filled.closedGapPt > 0f)
        assertTrue("Fill must not leak across sheet: ${filled.bounds}", filled.bounds.rightPt <= 312f)
        assertTrue("Fill must stay inside left wall: ${filled.bounds}", filled.bounds.leftPt >= 92f)
    }

    @Test
    fun absorbsSmallLetterLoopsAndTextIslandsSoWritingStaysCleanlyBacked() {
        val outerBox = FillBarrierPolyline(
            points = listOf(
                DocPoint(100f, 100f),
                DocPoint(360f, 100f),
                DocPoint(360f, 240f),
                DocPoint(100f, 240f),
                DocPoint(100f, 100f)
            ),
            strokeWidthPt = 2.0f,
            isClosed = true
        )
        // Small closed handwritten letter 'o' (~16x16 pt = ~200 pt2 < MIN_PRESERVED_HOLE_AREA_PT2)
        val letterO = FillBarrierPolyline(
            points = List(17) { idx ->
                val ang = (2.0 * PI * (idx % 16) / 16.0).toFloat()
                DocPoint(180f + 7f * cos(ang), 170f + 7f * sin(ang))
            },
            strokeWidthPt = 2.0f,
            isClosed = false
        )
        // Open handwritten word strokes nearby
        val wordStroke = FillBarrierPolyline(
            points = listOf(
                DocPoint(205f, 162f),
                DocPoint(218f, 178f),
                DocPoint(230f, 162f),
                DocPoint(242f, 178f)
            ),
            strokeWidthPt = 2.0f,
            isClosed = false
        )

        val outcome = RegionFillEngine.computeFillRegion(
            tapPt = DocPoint(130f, 130f),
            barriers = listOf(outerBox, letterO, wordStroke),
            searchWindow = sheetWindow
        )

        assertTrue(outcome is RegionFillOutcome.Filled)
        val filled = outcome as RegionFillOutcome.Filled
        assertTrue(
            "Small enclosed letter loops inside a filled box should be absorbed, got holes=${filled.holeContours}",
            filled.holeContours.isEmpty()
        )
    }

    @Test
    fun preservesLargeNestedInnerBoxAsTrueHoleForRingFill() {
        val outerBox = FillBarrierPolyline(
            points = listOf(
                DocPoint(60f, 60f),
                DocPoint(360f, 60f),
                DocPoint(360f, 360f),
                DocPoint(60f, 360f),
                DocPoint(60f, 60f)
            ),
            strokeWidthPt = 2.5f,
            isClosed = true
        )
        // Large empty inner square (~120x120 = 14,400 pt2) should stay unfilled!
        val innerBox = FillBarrierPolyline(
            points = listOf(
                DocPoint(150f, 150f),
                DocPoint(270f, 150f),
                DocPoint(270f, 270f),
                DocPoint(150f, 270f),
                DocPoint(150f, 150f)
            ),
            strokeWidthPt = 2.5f,
            isClosed = true
        )

        val outcome = RegionFillEngine.computeFillRegion(
            tapPt = DocPoint(95f, 95f),
            barriers = listOf(outerBox, innerBox),
            searchWindow = sheetWindow
        )

        assertTrue(outcome is RegionFillOutcome.Filled)
        val filled = outcome as RegionFillOutcome.Filled
        assertEquals(1, filled.holeContours.size)
        assertFalse(
            RegionFillEngine.containsPointInFillRegion(
                pt = DocPoint(210f, 210f),
                outerContour = filled.outerContour,
                holeContours = filled.holeContours
            )
        )
    }

    @Test
    fun unenclosedSingleLineReturnsNoEnclosingBoundary() {
        val openLine = FillBarrierPolyline(
            points = listOf(DocPoint(100f, 200f), DocPoint(320f, 200f)),
            strokeWidthPt = 2.0f,
            isClosed = false
        )

        val outcome = RegionFillEngine.computeFillRegion(
            tapPt = DocPoint(210f, 240f),
            barriers = listOf(openLine),
            searchWindow = sheetWindow
        )

        assertEquals(RegionFillOutcome.NoEnclosingBoundary, outcome)
    }

    @Test
    fun fillsIndividualCellInsideTableObjectBarrier() {
        val table = PageObject.TableObject(
            id = "tbl-1",
            zOrder = 10L,
            bounds = DocRect(80f, 80f, 380f, 260f),
            rows = 3,
            columns = 3
        )
        val barriers = RegionFillEngine.buildBarriersFromPageObjects(listOf(table))
        val cell1Center = table.cellBounds(row = 1, col = 1)
        val outcome = RegionFillEngine.computeFillRegion(
            tapPt = DocPoint(cell1Center.centerXPt, cell1Center.centerYPt),
            barriers = barriers,
            searchWindow = sheetWindow
        )

        assertTrue(outcome is RegionFillOutcome.Filled)
        val filled = outcome as RegionFillOutcome.Filled
        assertTrue(abs(filled.bounds.widthPt - cell1Center.widthPt) < 12f)
        assertTrue(abs(filled.bounds.heightPt - cell1Center.heightPt) < 12f)
    }

    @Test
    fun fillsRotatedGeometricShapeBarrier() {
        val diamond = PageObject.GeometricShapeObject(
            id = "shape-d",
            zOrder = 20L,
            bounds = DocRect(120f, 120f, 280f, 240f),
            shapeType = GeometricShapeType.DIAMOND
        )
        val barriers = RegionFillEngine.buildBarriersFromPageObjects(listOf(diamond))
        val outcome = RegionFillEngine.computeFillRegion(
            tapPt = DocPoint(200f, 180f),
            barriers = barriers,
            searchWindow = sheetWindow
        )
        assertTrue(outcome is RegionFillOutcome.Filled)
    }
}
