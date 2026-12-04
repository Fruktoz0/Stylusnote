package hu.bdev.stylusnote

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.IntSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import hu.bdev.stylusnote.core.hardware.StylusPointSample
import hu.bdev.stylusnote.core.math.CanvasTransformMatrix
import hu.bdev.stylusnote.core.math.DocRect
import hu.bdev.stylusnote.core.math.MagneticRulerState
import hu.bdev.stylusnote.data.local.StrokeBinarySerializer
import hu.bdev.stylusnote.domain.model.BrushConfig
import hu.bdev.stylusnote.domain.model.BrushToolType
import hu.bdev.stylusnote.domain.model.PageObject
import hu.bdev.stylusnote.domain.model.PersistedStrokeRecord
import hu.bdev.stylusnote.domain.model.StrokeLayerType
import hu.bdev.stylusnote.domain.repository.CanvasStateHolder
import hu.bdev.stylusnote.ui.canvas.InkCalloutOverlay
import hu.bdev.stylusnote.ui.canvas.MagneticRulerOverlay
import hu.bdev.stylusnote.ui.canvas.PageObjectsOverlayLayer
import hu.bdev.stylusnote.ui.canvas.ScratchpadDrawerOverlay
import hu.bdev.stylusnote.ui.canvas.SelectedTableFormattingOverlay
import hu.bdev.stylusnote.core.ai.AiConsentState
import hu.bdev.stylusnote.ui.components.AiCopilotScope
import hu.bdev.stylusnote.ui.components.AiCopilotSheet
import hu.bdev.stylusnote.ui.components.BrushSettingsPopover
import hu.bdev.stylusnote.ui.theme.StylusNoteTheme
import androidx.compose.ui.test.swipeDown
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class XviiiPhaseValidationInstrumentedTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun brushPopoverExpandedStudioShowsAndTogglesHoverPeekSwitch() {
        var hoverPeekEnabled by mutableStateOf(true)
        composeRule.setContent {
            StylusNoteTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    BrushSettingsPopover(
                        currentConfig = BrushConfig(toolType = BrushToolType.FOUNTAIN_PEN, sizePt = 2f),
                        presets = emptyList(),
                        anchorBoundsPx = Rect(16f, 16f, 180f, 70f),
                        viewportSize = IntSize(1200, 900),
                        hoverPeekEnabled = hoverPeekEnabled,
                        onToggleHoverPeek = { hoverPeekEnabled = it },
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
        composeRule.onNodeWithTag("hover_peek_switch")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        assertEquals(false, hoverPeekEnabled)
    }

    @Test
    fun selectedTableFormattingOverlayAddsRowsColumnsAndSupportsUndo() {
        val holder = CanvasStateHolder()
        var switchedMoveId: String? = null
        val initialTable = PageObject.TableObject(
            id = "tbl_fmt",
            zOrder = 1L,
            bounds = DocRect(40f, 80f, 280f, 170f),
            rows = 3,
            columns = 2
        )
        holder.addPageObject(initialTable)
        val matrix = CanvasTransformMatrix().apply { setTransform(1.2f, 20f, 20f) }

        composeRule.setContent {
            StylusNoteTheme {
                var tableState by remember { mutableStateOf<PageObject.TableObject?>(initialTable) }
                Box(modifier = Modifier.fillMaxSize()) {
                    tableState?.let { t ->
                        SelectedTableFormattingOverlay(
                            table = t,
                            pageOriginXPt = 0f,
                            pageOriginYPt = 0f,
                            transformMatrix = matrix,
                            containerSizePx = IntSize(1200, 900),
                            onResizeDivider = { id, isCol, idx, newSize ->
                                tableState = holder.resizeTableDivider(id, isCol, idx, newSize)?.updatedTable
                            },
                            onMutateStructure = { id, mut ->
                                tableState = holder.mutateTableStructure(id, mut)?.updatedTable
                            },
                            onDeleteTable = { tableState = null },
                            onDismiss = {},
                            onSwitchToMoveMode = { switchedMoveId = it }
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("table_add_row_button").performClick()
        composeRule.onNodeWithTag("table_add_col_button").performClick()
        composeRule.waitForIdle()

        val mutated = holder.getPageObject("tbl_fmt") as PageObject.TableObject
        assertEquals(4, mutated.rows)
        assertEquals(3, mutated.columns)

        // Verify Android Ink stroke shifts atomically when column 0 expands +40pt
        val col1Ink = StrokeBinarySerializer.toIndexedDryStroke(
            PersistedStrokeRecord(
                id = "fmt_col1_s",
                layer = StrokeLayerType.INK,
                zOrder = 2L,
                brushConfig = BrushConfig(toolType = BrushToolType.FOUNTAIN_PEN, sizePt = 2f),
                canonicalColorArgb = BrushConfig.DEFAULT_INK_COLOR_ARGB,
                sizePt = 2f,
                samples = listOf(
                    StylusPointSample(195f, 110f, 0L, 0.5f, 0f, 0f, false),
                    StylusPointSample(220f, 125f, 10L, 0.5f, 0f, 0f, false)
                ),
                bounds = DocRect(195f, 110f, 220f, 125f),
                attachedObjectId = "tbl_fmt"
            )
        ).first
        holder.addCommittedStrokes(listOf(col1Ink))
        val beforeShiftLeft = holder.getStroke("fmt_col1_s")!!.bounds.leftPt
        // Col 0 starts at 120pt wide; expanding col 0 to 160pt shifts col 1 stroke +40pt
        val resized = holder.resizeTableDivider("tbl_fmt", isColumnDivider = true, dividerIndex = 0, newCellSizePt = 160f)
        assertNotNull(resized)
        assertEquals(beforeShiftLeft + 40f, holder.getStroke("fmt_col1_s")!!.bounds.leftPt, 0.5f)

        assertNotNull(holder.undoWithAction()) // undo resizeTableDivider
        assertEquals(beforeShiftLeft, holder.getStroke("fmt_col1_s")!!.bounds.leftPt, 0.5f)

        assertNotNull(holder.undoWithAction()) // undo addCommittedStrokes
        assertNotNull(holder.undoWithAction()) // undo ADD_COL
        val afterColUndo = holder.getPageObject("tbl_fmt") as PageObject.TableObject
        assertEquals(4, afterColUndo.rows)
        assertEquals(2, afterColUndo.columns)

        composeRule.onNodeWithTag("table_move_mode_button").performClick()
        composeRule.waitForIdle()
        assertEquals("tbl_fmt", switchedMoveId)
    }

    @Test
    fun aiCopilotSheetDisplaysHighContrastScopeAndBatchUndoAction() {
        var undoCalled = false
        composeRule.setContent {
            StylusNoteTheme {
                AiCopilotSheet(
                    notebookTitle = "Teszt füzet",
                    pageNumber = 1,
                    totalPageCount = 3,
                    consentState = AiConsentState(aiEnabled = true, consentAccepted = true),
                    onOpenConsentSettings = {},
                    onFormatWithAi = { _, _ -> Result.success("OK") },
                    onDismiss = {},
                    canUndoLastAiFormat = true,
                    onUndoLastAiFormat = {
                        undoCalled = true
                        Result.success("Visszavonva")
                    }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("ai_scope_${AiCopilotScope.ENTIRE_WORKBOOK.name}")
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithTag("ai_undo_last_format_button")
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        assertTrue(undoCalled)

        // Verify Android Ink strokes + AI objects batch undo/redo natively with libink.so
        val batchHolder = CanvasStateHolder()
        val s1 = StrokeBinarySerializer.toIndexedDryStroke(
            PersistedStrokeRecord(
                id = "ai_s1",
                layer = StrokeLayerType.INK,
                zOrder = 1L,
                brushConfig = BrushConfig(toolType = BrushToolType.FOUNTAIN_PEN, sizePt = 2f),
                canonicalColorArgb = BrushConfig.DEFAULT_INK_COLOR_ARGB,
                sizePt = 2f,
                samples = listOf(
                    StylusPointSample(20f, 20f, 0L, 0.5f, 0f, 0f, false),
                    StylusPointSample(60f, 20f, 10L, 0.5f, 0f, 0f, false)
                ),
                bounds = DocRect(20f, 20f, 60f, 20f)
            )
        ).first
        batchHolder.addCommittedStrokes(listOf(s1))
        val txtObj = PageObject.FormattedTextObject(
            id = "ai_txt",
            zOrder = 10L,
            bounds = DocRect(20f, 20f, 120f, 44f),
            text = "Teszt szöveg",
            sourceStrokeIds = listOf("ai_s1")
        )
        assertNotNull(
            batchHolder.applyAiFormattingBatch(
                removedStrokeIds = listOf("ai_s1"),
                addedObjects = listOf(txtObj),
                addedSnappedStrokes = emptyList()
            )
        )
        assertEquals(0, batchHolder.strokeCount)
        assertEquals(1, batchHolder.allPageObjects().size)
        batchHolder.undoWithAction()
        assertEquals(1, batchHolder.strokeCount)
        assertEquals(0, batchHolder.allPageObjects().size)
    }

    @Test
    fun inkCalloutOverlayOpensEditorOnBadgeClickAndClosesCleanly() {
        val callout = PageObject.InkCalloutObject(
            id = "c_test",
            zOrder = 2L,
            bounds = DocRect(80f, 80f, 124f, 116f),
            title = "Órai megjegyzés"
        )
        val matrix = CanvasTransformMatrix().apply { setTransform(1.5f, 0f, 0f) }
        var activeId by mutableStateOf<String?>(null)

        composeRule.setContent {
            StylusNoteTheme {
                InkCalloutOverlay(
                    callouts = listOf(callout),
                    activeCalloutId = activeId,
                    pageOriginXPt = 0f,
                    pageOriginYPt = 0f,
                    transformMatrix = matrix,
                    containerSizePx = IntSize(1200, 900),
                    isOledMode = false,
                    onOpenCallout = { activeId = it },
                    onCommitCallout = { _, _ -> },
                    onDeleteCallout = {},
                    onDismissEditor = { activeId = null }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("callout_badge_c_test").performClick()
        composeRule.waitForIdle()
        assertEquals("c_test", activeId)
        composeRule.onNodeWithTag("callout_editor_panel").assertIsDisplayed()

        composeRule.onNodeWithTag("callout_editor_close_button").performClick()
        composeRule.waitForIdle()
        assertNull(activeId)
    }

    @Test
    fun tocCardOverlayNavigatesToClickedBookmarkPageAndScratchpadTransfers() {
        val tocCard = PageObject.TocCardObject(
            id = "toc_ui",
            zOrder = 3L,
            bounds = DocRect(20f, 20f, 380f, 260f),
            entries = listOf(
                PageObject.TocEntry("Előadás 1", "p1", 2, isBookmark = false),
                PageObject.TocEntry("Fontos képlet", "p2", 4, isBookmark = true)
            )
        )
        val sampleStroke = PersistedStrokeRecord(
            id = "sp1",
            layer = StrokeLayerType.INK,
            zOrder = 1L,
            brushConfig = BrushConfig(toolType = BrushToolType.FOUNTAIN_PEN, sizePt = 2f),
            canonicalColorArgb = BrushConfig.DEFAULT_INK_COLOR_ARGB,
            sizePt = 2f,
            samples = listOf(
                StylusPointSample(40f, 40f, 0L, 0.5f, 0f, 0f, false),
                StylusPointSample(120f, 60f, 15L, 0.5f, 0f, 0f, false)
            ),
            bounds = DocRect(40f, 40f, 120f, 60f)
        )

        var jumpedPageId: String? = null
        var transferredCount = 0
        val matrix = CanvasTransformMatrix().apply { setTransform(2.5f, 0f, 0f) }

        composeRule.setContent {
            StylusNoteTheme {
                var drawerOpen by remember { mutableStateOf(false) }
                var scratchStrokes by remember { mutableStateOf(listOf(sampleStroke)) }
                Box(modifier = Modifier.fillMaxSize()) {
                    PageObjectsOverlayLayer(
                        pageObjects = listOf(tocCard),
                        transformMatrix = matrix,
                        isOledMode = false,
                        selectedObjectId = null,
                        onSelectObject = {},
                        onUpdateObject = {},
                        onDeleteObject = {},
                        onRequestStepByStep = {},
                        onNavigateToTocPage = { jumpedPageId = it }
                    )
                    ScratchpadDrawerOverlay(
                        isOpen = drawerOpen,
                        strokes = scratchStrokes,
                        isOledMode = false,
                        onStrokesChanged = { scratchStrokes = it },
                        onOpenChange = { drawerOpen = it },
                        onTransferToPage = { moved -> transferredCount = moved.size }
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("toc_entry_p2")
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        assertEquals("p2", jumpedPageId)

        composeRule.onNodeWithTag("scratchpad_pull_tab").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("scratchpad_drawer_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("scratchpad_transfer_button").performClick()
        composeRule.waitForIdle()
        assertEquals(1, transferredCount)
    }

    @Test
    fun magneticRulerSupportsOneFingerDragAndRotateHandle() {
        var rulerState by mutableStateOf(
            MagneticRulerState(
                isVisible = true,
                centerXPx = 600f,
                centerYPx = 420f,
                angleDeg = 0f,
                lengthPx = 920f,
                thicknessPx = 116f
            )
        )
        composeRule.setContent {
            StylusNoteTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    MagneticRulerOverlay(
                        state = rulerState,
                        onStateChange = { rulerState = it },
                        onClose = { rulerState = rulerState.copy(isVisible = false) },
                        isOledMode = false
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("magnetic_ruler_overlay").performTouchInput {
            swipeRight(startX = centerX - 80f, endX = centerX + 80f)
        }
        composeRule.waitForIdle()
        assertTrue(
            "Expected centerXPx > 640f, was ${rulerState.centerXPx}",
            rulerState.centerXPx > 640f
        )

        composeRule.onNodeWithTag("ruler_rotate_handle").performTouchInput {
            swipeDown(startY = centerY, endY = centerY + 220f)
        }
        composeRule.waitForIdle()
        assertTrue(
            "Expected |angleDeg| > 1f, was ${rulerState.angleDeg}",
            abs(rulerState.angleDeg) > 1f
        )
    }

    @Test
    fun inkCalloutBadgeMovesOnDragAndScratchpadTabTogglesAndMovesVertically() {
        var callout by mutableStateOf(
            PageObject.InkCalloutObject(
                id = "c_drag",
                zOrder = 1L,
                bounds = DocRect(80f, 80f, 120f, 114f)
            )
        )
        val matrix = CanvasTransformMatrix().apply { setTransform(2.0f, 0f, 0f) }
        var tabVisible by mutableStateOf(false)
        var tabYFraction by mutableStateOf(0.35f)

        composeRule.setContent {
            StylusNoteTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    InkCalloutOverlay(
                        callouts = listOf(callout),
                        activeCalloutId = null,
                        pageOriginXPt = 0f,
                        pageOriginYPt = 0f,
                        transformMatrix = matrix,
                        containerSizePx = IntSize(1200, 900),
                        isOledMode = false,
                        onOpenCallout = {},
                        onCommitCallout = { _, after -> callout = after },
                        onDeleteCallout = {},
                        onDismissEditor = {}
                    )
                    ScratchpadDrawerOverlay(
                        isOpen = false,
                        strokes = emptyList(),
                        isOledMode = false,
                        isTabVisible = tabVisible,
                        yFraction = tabYFraction,
                        viewportHeightPx = 900,
                        onUpdateYFraction = { tabYFraction = it },
                        onStrokesChanged = {},
                        onOpenChange = {},
                        onTransferToPage = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("scratchpad_pull_tab").assertDoesNotExist()
        composeRule.onNodeWithTag("callout_badge_c_drag").performTouchInput {
            swipeRight(startX = centerX, endX = centerX + 120f)
        }
        composeRule.waitForIdle()
        assertTrue(callout.bounds.leftPt > 110f)

        tabVisible = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("scratchpad_pull_tab")
            .assertIsDisplayed()
            .performTouchInput {
                swipeDown(startY = centerY, endY = centerY + 180f)
            }
        composeRule.waitForIdle()
        assertTrue(tabYFraction > 0.38f)
    }
}
