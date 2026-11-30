package hu.bdev.stylusnote.core.math

import hu.bdev.stylusnote.data.local.StrokeBinarySerializer
import hu.bdev.stylusnote.domain.model.BrushConfig
import hu.bdev.stylusnote.domain.model.PageObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CellAutoFitEngineTest {

    @Test
    fun computeAutoFitAffineLeavesContainedInkUntouchedAndFitsOverflowingMultiLineInkUniformly() {
        val cell = DocRect(leftPt = 100f, topPt = 200f, rightPt = 200f, bottomPt = 250f)

        // Already fits comfortably within 3 pt padding
        val inside = DocRect(leftPt = 110f, topPt = 210f, rightPt = 180f, bottomPt = 240f)
        val noOp = CellAutoFitEngine.computeAutoFitAffine(inside, cell)
        assertFalse(noOp.needsTransform)
        assertEquals(1f, noOp.scaleFactor, 0.001f)

        // Overflowing 2-line stacked numbers: "12345" on line 1, "+ 67890" stacked below it
        val line1 = DocRect(leftPt = 104f, topPt = 204f, rightPt = 264f, bottomPt = 236f)
        val line2 = DocRect(leftPt = 104f, topPt = 246f, rightPt = 264f, bottomPt = 284f)
        val stackedBounds = DocRect(104f, 204f, 264f, 284f) // 160x80 overflowing 100x50 cell

        val fit = CellAutoFitEngine.computeAutoFitAffine(stackedBounds, cell, paddingPt = 3f)
        assertTrue(fit.needsTransform)
        assertTrue(fit.scaleFactor < 0.65f)
        assertEquals(fit.affine.scaleX, fit.affine.scaleY, 0.0001f)

        val mappedStack = fit.affine.transformRect(stackedBounds)
        val mappedLine1 = fit.affine.transformRect(line1)
        val mappedLine2 = fit.affine.transformRect(line2)

        assertTrue(mappedStack.leftPt >= cell.leftPt + 2.9f)
        assertTrue(mappedStack.rightPt <= cell.rightPt - 2.9f)
        assertTrue(mappedStack.topPt >= cell.topPt + 2.9f)
        assertTrue(mappedStack.bottomPt <= cell.bottomPt - 2.9f)
        // Line 2 remains strictly below Line 1
        assertTrue(mappedLine2.topPt > mappedLine1.bottomPt)
    }

    @Test
    fun pdfCellGeometryDetectorFindsClosedGridCellDespiteInteriorNoiseAndRejectsOpenSpace() {
        val w = 320
        val h = 240
        val grid = Array(h) { BooleanArray(w) }

        // Draw a 2x2 table grid from (40,40) to (240,160) with center dividers at x=140, y=100
        for (x in 40..240) {
            grid[40][x] = true
            grid[100][x] = true
            grid[160][x] = true
        }
        for (y in 40..160) {
            grid[y][40] = true
            grid[y][140] = true
            grid[y][240] = true
        }
        // Add simulated short text glyph marks inside cell (1,0) around (150..165, 55..62)
        for (x in 152..158) grid[58][x] = true
        for (y in 54..61) grid[y][155] = true

        // Starting inside top-right cell (140..240, 40..100) must ignore short text dot and lock to cell
        val detected = PdfCellGeometryDetector.detectEnclosingCellPx(
            widthPx = w,
            heightPx = h,
            isDark = { x, y -> grid[y][x] },
            startXPx = 180,
            startYPx = 70
        )
        assertNotNull(detected)
        assertEquals(140, detected!![0])
        assertEquals(40, detected[1])
        assertEquals(240, detected[2])
        assertEquals(100, detected[3])

        // Open background outside the table -> returns null
        val outside = PdfCellGeometryDetector.detectEnclosingCellPx(
            widthPx = w,
            heightPx = h,
            isDark = { x, y -> grid[y][x] },
            startXPx = 15,
            startYPx = 200
        )
        assertNull(outside)
    }

    @Test
    fun tableObjectVariableRowHeightsRoundTripCleanlyInStrokeBinarySerializer() {
        val table = PageObject.TableObject(
            id = "tbl-var-rows",
            zOrder = 10L,
            bounds = DocRect(50f, 100f, 350f, 220f),
            rows = 3,
            columns = 2,
            hasHeaderRow = true
        )
        val initialRow1 = table.cellBounds(1, 0)
        assertEquals(40f, initialRow1.heightPt, 0.01f)
        assertEquals(1 to 1, table.findCellAt(250f, 160f))

        val (grown, deltaY) = table.withRowHeight(1, 90f)
        assertEquals(50f, deltaY, 0.01f)
        assertEquals(270f, grown.bounds.bottomPt, 0.01f)
        assertEquals(90f, grown.cellBounds(1, 0).heightPt, 0.01f)
        assertEquals(140f + 90f, grown.cellBounds(2, 0).topPt, 0.01f)

        val encoded = StrokeBinarySerializer.encodePageObject(grown)
        val decoded = StrokeBinarySerializer.decodePageObject(encoded) as PageObject.TableObject
        assertEquals(3, decoded.rowHeightsPt.size)
        assertEquals(90f, decoded.cellBounds(1, 0).heightPt, 0.05f)
        assertEquals(270f, decoded.bounds.bottomPt, 0.05f)
    }
}
