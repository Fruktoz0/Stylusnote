package hu.bdev.stylusnote

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.IntSize
import androidx.ink.brush.Brush
import androidx.ink.brush.InputToolType
import androidx.ink.strokes.Stroke
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import hu.bdev.stylusnote.core.hardware.StylusPointSample
import hu.bdev.stylusnote.core.hardware.toStrokeInputBatch
import hu.bdev.stylusnote.core.math.CellAutoFitEngine
import hu.bdev.stylusnote.core.math.DocRect
import hu.bdev.stylusnote.core.math.PdfCellGeometryDetector
import hu.bdev.stylusnote.domain.model.BrushConfig
import hu.bdev.stylusnote.domain.model.BrushToolType
import hu.bdev.stylusnote.domain.model.PageObject
import hu.bdev.stylusnote.domain.repository.CanvasStateHolder
import hu.bdev.stylusnote.ui.canvas.IndexedDryStroke
import hu.bdev.stylusnote.ui.canvas.computeStrokeDocBounds
import hu.bdev.stylusnote.ui.components.BrushSettingsPopover
import hu.bdev.stylusnote.ui.theme.StylusNoteTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class XviiPhaseValidationInstrumentedTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun buildInkStroke(
        id: String,
        samples: List<StylusPointSample>,
        attachedObjectId: String? = null
    ): IndexedDryStroke {
        val brush = Brush.createWithColorIntArgb(
            family = BrushConfig.resolveBrushFamily(BrushToolType.FOUNTAIN_PEN),
            colorIntArgb = BrushConfig.DEFAULT_INK_COLOR_ARGB,
            size = 2f,
            epsilon = BrushConfig.DEFAULT_BRUSH_EPSILON
        )
        val stroke = Stroke(
            brush = brush,
            inputs = samples.toStrokeInputBatch(InputToolType.STYLUS)
        )
        return IndexedDryStroke(
            id = id,
            stroke = stroke,
            bounds = computeStrokeDocBounds(stroke),
            zIndex = CanvasStateHolder.INK_Z_ORDER_BASE + 1L,
            isHighlighter = false,
            attachedObjectId = attachedObjectId
        )
    }

    @Test
    fun canvasStateHolderGrowsTableRowShiftsLowerStrokesFitsOverflowAndRevertsAtomically() {
        val holder = CanvasStateHolder()
        val table = PageObject.TableObject(
            id = "tbl-cell-grow",
            zOrder = 1L,
            bounds = DocRect(40f, 100f, 340f, 190f), // 3 rows * 30pt, 2 cols * 150pt
            rows = 3,
            columns = 2,
            hasHeaderRow = true
        )
        holder.addPageObject(table)

        // Row 1 cell (0) spans x=[40..190], y=[130..160].
        // Write 2 stacked strokes that both overflow vertically (50pt tall) and horizontally (x up to 250).
        val topLine = buildInkStroke(
            id = "s-row1-top",
            samples = listOf(
                StylusPointSample(48f, 134f, 0L, 0.7f, 0f, 0f, false),
                StylusPointSample(248f, 146f, 20L, 0.7f, 0f, 0f, false)
            ),
            attachedObjectId = table.id
        )
        val bottomLine = buildInkStroke(
            id = "s-row1-bottom",
            samples = listOf(
                StylusPointSample(48f, 166f, 40L, 0.7f, 0f, 0f, false),
                StylusPointSample(248f, 184f, 60L, 0.7f, 0f, 0f, false)
            ),
            attachedObjectId = table.id
        )
        // Row 2 existing stroke spans y=[168..180] — must be pushed down cleanly when row 1 grows.
        val lowerRowStroke = buildInkStroke(
            id = "s-row2-existing",
            samples = listOf(
                StylusPointSample(70f, 168f, 80L, 0.7f, 0f, 0f, false),
                StylusPointSample(120f, 180f, 100L, 0.7f, 0f, 0f, false)
            ),
            attachedObjectId = table.id
        )
        val initialRow2CenterY = lowerRowStroke.bounds.centerYPt

        holder.addCommittedStrokes(listOf(topLine, bottomLine, lowerRowStroke))

        val res = holder.applyCellAutoFitAndRowGrow(
            strokeIds = setOf("s-row1-top", "s-row1-bottom"),
            cellBounds = table.cellBounds(1, 0),
            targetTableId = table.id,
            targetTableRow = 1,
            targetTableCol = 0,
            maxPageBottomPt = 700f,
            paddingPt = 3f
        )
        assertNotNull(res)
        assertTrue(res!!.didGrowTableRow)
        val grownTable = holder.getPageObject(table.id) as PageObject.TableObject
        val newCell1 = grownTable.cellBounds(1, 0)
        assertTrue("Row 1 height should expand beyond 30pt", newCell1.heightPt > 35f)

        val fittedTop = holder.getStroke("s-row1-top")!!
        val fittedBottom = holder.getStroke("s-row1-bottom")!!
        val shiftedLower = holder.getStroke("s-row2-existing")!!

        // Fitted strokes stay cleanly within Row 1 cell and lower stroke moved downward cleanly.
        assertTrue(fittedTop.bounds.rightPt <= newCell1.rightPt - 2.5f)
        assertTrue(fittedBottom.bounds.rightPt <= newCell1.rightPt - 2.5f)
        assertTrue(fittedBottom.bounds.bottomPt <= newCell1.bottomPt - 2.5f)
        assertTrue(shiftedLower.bounds.centerYPt > initialRow2CenterY + 10f)

        // Single Undo reverts row growth, lower-row shift, AND fitted cell ink atomically.
        val undoOutcome = holder.undoWithAction()
        assertNotNull(undoOutcome.action)
        val revertedTable = holder.getPageObject(table.id) as PageObject.TableObject
        assertEquals(190f, revertedTable.bounds.bottomPt, 0.05f)
        assertEquals(initialRow2CenterY, holder.getStroke("s-row2-existing")!!.bounds.centerYPt, 0.2f)
        assertTrue(holder.getStroke("s-row1-top")!!.bounds.rightPt > 240f)
    }

    @Test
    fun pdfCellGeometryDetectorExtractsRealAndroidBitmapGridCellAndFitsMultiLineInk() {
        val docW = 595f
        val docH = 842f
        val bmp = Bitmap.createBitmap(595, 842, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        val gridPaint = Paint().apply {
            color = Color.BLACK
            strokeWidth = 2f
            style = Paint.Style.STROKE
        }
        // Closed form box at [100..220, 200..250]
        canvas.drawRect(100f, 200f, 220f, 250f, gridPaint)

        val detected = PdfCellGeometryDetector.detectEnclosingCellInBitmap(
            bitmap = bmp,
            docWidthPt = docW,
            docHeightPt = docH,
            startXPt = 135f,
            startYPt = 220f
        )
        assertNotNull(detected)
        assertEquals(100f, detected!!.leftPt, 3f)
        assertEquals(200f, detected.topPt, 3f)
        assertEquals(220f, detected.rightPt, 3f)
        assertEquals(250f, detected.bottomPt, 3f)

        val overflow = DocRect(105f, 205f, 305f, 290f)
        val fit = CellAutoFitEngine.computeAutoFitAffine(overflow, detected, paddingPt = 3f)
        assertTrue(fit.needsTransform)
        val mapped = fit.affine.transformRect(overflow)
        assertTrue(mapped.rightPt <= detected.rightPt - 2.5f)
        assertTrue(mapped.bottomPt <= detected.bottomPt - 2.5f)
        bmp.recycle()
    }

    @Test
    fun brushPopoverExpandedStudioShowsAndTogglesCellAutoFitSwitch() {
        var autoFitEnabled by mutableStateOf(true)
        composeRule.setContent {
            StylusNoteTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    BrushSettingsPopover(
                        currentConfig = BrushConfig(toolType = BrushToolType.FOUNTAIN_PEN, sizePt = 2f),
                        presets = emptyList(),
                        anchorBoundsPx = Rect(16f, 16f, 180f, 70f),
                        viewportSize = IntSize(1200, 900),
                        cellAutoFitEnabled = autoFitEnabled,
                        onToggleCellAutoFit = { autoFitEnabled = it },
                        onConfigChange = {},
                        onSavePresetSlot = { _, _ -> },
                        onApplyPreset = {},
                        onDismiss = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("brush_popover_resize_grip").performTouchInput {
            swipeRight(startX = centerX, endX = centerX + 260f)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cell_autofit_switch")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        assertFalse(autoFitEnabled)
    }
}
