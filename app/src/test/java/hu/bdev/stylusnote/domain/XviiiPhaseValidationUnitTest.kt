package hu.bdev.stylusnote.domain

import hu.bdev.stylusnote.core.ai.FormattedTextLayoutBlock
import hu.bdev.stylusnote.core.ai.HandwritingFormatGeometry
import hu.bdev.stylusnote.core.hardware.StylusPointSample
import hu.bdev.stylusnote.core.hardware.buildRulerLineSamples
import hu.bdev.stylusnote.core.hardware.sanitizeBatchStrokeSamples
import hu.bdev.stylusnote.core.math.DocPoint
import hu.bdev.stylusnote.core.math.DocRect
import hu.bdev.stylusnote.ui.canvas.InfiniteCanvasMinimapGeometry
import hu.bdev.stylusnote.core.math.HoverPeekResolver
import hu.bdev.stylusnote.core.math.HoverPeekTarget
import hu.bdev.stylusnote.core.math.MagneticRulerGeometry
import hu.bdev.stylusnote.core.math.MagneticRulerState
import hu.bdev.stylusnote.core.toc.NotebookTocGenerator
import hu.bdev.stylusnote.data.local.StrokeBinarySerializer
import hu.bdev.stylusnote.domain.model.BrushConfig
import hu.bdev.stylusnote.domain.model.BrushToolType
import hu.bdev.stylusnote.domain.model.PageObject
import hu.bdev.stylusnote.domain.model.PersistedStrokeRecord
import hu.bdev.stylusnote.domain.model.StrokeLayerType
import hu.bdev.stylusnote.domain.repository.CanvasStateHolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XviiiPhaseValidationUnitTest {

    @Test
    fun tableObjectColWidthsAndBinaryRoundTripPreserveVariableGrid() {
        val original = PageObject.TableObject(
            id = "tbl_var_1",
            zOrder = 5L,
            bounds = DocRect(40f, 80f, 340f, 200f),
            rows = 3,
            columns = 3,
            hasHeaderRow = true,
            rowHeightsPt = listOf(32f, 44f, 44f),
            colWidthsPt = listOf(80f, 120f, 100f)
        )

        val (resizedCol, dx) = original.withColWidth(1, 160f)
        assertEquals(40f, dx, 0.05f)
        assertEquals(380f, resizedCol.bounds.rightPt, 0.05f)

        val appendedCol = resizedCol.withAppendedColumn()!!
        assertEquals(4, appendedCol.columns)
        val appendedRow = appendedCol.withAppendedRow()!!
        assertEquals(4, appendedRow.rows)

        val payload = StrokeBinarySerializer.encodePageObject(appendedRow)
        val decoded = StrokeBinarySerializer.decodePageObject(payload) as PageObject.TableObject
        assertEquals(appendedRow.rows, decoded.rows)
        assertEquals(appendedRow.columns, decoded.columns)
        assertEquals(appendedRow.resolvedRowHeightsPt().size, decoded.resolvedRowHeightsPt().size)
        assertEquals(appendedRow.resolvedColWidthsPt().size, decoded.resolvedColWidthsPt().size)
        assertEquals(160f, decoded.resolvedColWidthsPt()[1], 0.5f)
    }

    @Test
    fun inkCalloutAndTocCardBinaryRoundTripPreservesContent() {
        val stroke = PersistedStrokeRecord(
            id = "callout_s1",
            layer = StrokeLayerType.INK,
            zOrder = 1L,
            brushConfig = BrushConfig(toolType = BrushToolType.FOUNTAIN_PEN, sizePt = 1.6f),
            canonicalColorArgb = 0xFF2563EB.toInt(),
            sizePt = 1.6f,
            samples = listOf(
                StylusPointSample(12f, 14f, 0L, 0.5f, 0f, 0f, false),
                StylusPointSample(48f, 32f, 15L, 0.6f, 0f, 0f, false)
            ),
            bounds = DocRect(12f, 14f, 48f, 32f)
        )
        val callout = PageObject.InkCalloutObject(
            id = "callout_1",
            zOrder = 8L,
            bounds = DocRect(500f, 120f, 524f, 144f),
            title = "Bizonyítás",
            badgeColorArgb = 0xFF2563EB.toInt(),
            strokes = listOf(stroke),
            badgeStyle = PageObject.CalloutBadgeStyle.PIN
        )
        val decodedCallout = StrokeBinarySerializer.decodePageObject(
            StrokeBinarySerializer.encodePageObject(callout)
        ) as PageObject.InkCalloutObject
        assertEquals("Bizonyítás", decodedCallout.title)
        assertEquals(PageObject.CalloutBadgeStyle.PIN, decodedCallout.badgeStyle)
        assertEquals(1, decodedCallout.strokes.size)
        assertEquals(2, decodedCallout.strokes.first().samples.size)

        val toc = PageObject.TocCardObject(
            id = "toc_1",
            zOrder = 9L,
            bounds = DocRect(42f, 48f, 553f, 260f),
            title = "Tartalomjegyzék",
            entries = listOf(
                PageObject.TocEntry("Bevezetés", "p1", 2, isBookmark = false),
                PageObject.TocEntry("Fontos tétel", "p2", 3, isBookmark = true)
            )
        )
        val decodedToc = StrokeBinarySerializer.decodePageObject(
            StrokeBinarySerializer.encodePageObject(toc)
        ) as PageObject.TocCardObject
        assertEquals(2, decodedToc.entries.size)
        assertTrue(decodedToc.entries[1].isBookmark)
        assertEquals("p2", decodedToc.entries[1].targetPageId)
    }

    @Test
    fun hoverPeekResolverExcludesCalloutAndFindsMaskedClozeRespectingRevealedSet() {
        val callout = PageObject.InkCalloutObject(
            id = "c1",
            zOrder = 2L,
            bounds = DocRect(100f, 100f, 124f, 124f)
        )
        val cloze = PageObject.ClozeTapeObject(
            id = "cl1",
            zOrder = 5L,
            bounds = DocRect(200f, 200f, 320f, 230f),
            label = "Rejtett képlet"
        )
        val img = PageObject.ImageObject(
            id = "img1",
            zOrder = 1L,
            bounds = DocRect(200f, 190f, 340f, 310f),
            imageAssetRelativePath = "images/sample.png"
        )
        val list = listOf(callout, cloze, img)

        // Margin callout badges deliberately skip Hover Peek so hovering pen never obstructs them
        assertNull(HoverPeekResolver.resolveTargetAt(112f, 112f, list))

        val hitCloze = HoverPeekResolver.resolveTargetAt(240f, 215f, list, revealedClozeTapeIds = emptySet())
        assertTrue(hitCloze is HoverPeekTarget.ClozePeek)

        // When cloze is already revealed, underlying image peek is returned instead
        val hitAfterReveal = HoverPeekResolver.resolveTargetAt(240f, 215f, list, revealedClozeTapeIds = setOf("cl1"))
        assertTrue(hitAfterReveal is HoverPeekTarget.ImagePeek)

        assertNull(HoverPeekResolver.resolveTargetAt(10f, 10f, list))
    }

    @Test
    fun magneticRulerSnapsCanonicalAnglesAndProjectsPointsToEdge() {
        val snapped45 = MagneticRulerGeometry.snapAngle(43.5f)
        assertTrue(snapped45.isMagneticallySnapped)
        assertEquals(45f, snapped45.angleDeg, 0.01f)

        val free22 = MagneticRulerGeometry.snapAngle(22f)
        assertEquals(false, free22.isMagneticallySnapped)

        val ruler = MagneticRulerState(
            isVisible = true,
            centerXPx = 500f,
            centerYPx = 400f,
            angleDeg = 0f,
            lengthPx = 600f,
            thicknessPx = 80f
        )
        // Top edge sits at y = 360f; stylus point at (450f, 342f) is within 44f snap radius
        val snap = ruler.snapPointToRulerEdge(450f, 342f)
        assertNotNull(snap)
        assertEquals(450f, snap!!.snappedScreenXPx, 0.1f)
        assertEquals(360f, snap.snappedScreenYPx, 0.1f)
        assertTrue(snap.isTopEdge)

        // Point far away from ruler edges should not snap
        assertNull(ruler.snapPointToRulerEdge(450f, 150f))
    }

    @Test
    fun notebookTocGeneratorSortsTitlesAndBookmarksAndRefreshesIdempotently() {
        val entries = NotebookTocGenerator.buildEntries(
            pages = listOf(
                NotebookTocGenerator.TocSourcePage("p3", 3, "Integrálás"),
                NotebookTocGenerator.TocSourcePage("p1", 1, "Határérték"),
                NotebookTocGenerator.TocSourcePage("p2", 2, null)
            ),
            bookmarks = listOf(
                NotebookTocGenerator.TocSourceBookmark("p2", "Fontos példa", 0xFFDC2626.toInt())
            )
        )
        assertEquals(3, entries.size)
        assertEquals("Határérték", entries[0].label)
        assertEquals("Fontos példa", entries[1].label)
        assertEquals("Integrálás", entries[2].label)

        val firstCard = NotebookTocGenerator.createOrRefreshTocCard(emptyList(), entries)
        val refreshed = NotebookTocGenerator.createOrRefreshTocCard(listOf(firstCard), entries.take(1))
        assertEquals(firstCard.id, refreshed.id)
        assertEquals(firstCard.zOrder, refreshed.zOrder)
        assertEquals(1, refreshed.entries.size)
    }

    @Test
    fun tableDividerResizeAndStructureMutationSupportOneStepUndo() {
        val holder = CanvasStateHolder()
        val table = PageObject.TableObject(
            id = "t_resize",
            zOrder = 1L,
            bounds = DocRect(50f, 50f, 250f, 150f),
            rows = 2,
            columns = 2
        )
        holder.addPageObject(table)

        val res = holder.resizeTableDivider(
            tableId = table.id,
            isColumnDivider = true,
            dividerIndex = 0,
            newCellSizePt = 140f
        )
        assertNotNull(res)
        assertEquals(290f, res!!.updatedTable.bounds.rightPt, 0.5f)
        assertEquals(140f, res.updatedTable.resolvedColWidthsPt()[0], 0.5f)

        val addedCol = holder.mutateTableStructure(
            tableId = table.id,
            mutation = CanvasStateHolder.TableStructureMutation.ADD_COL
        )
        assertNotNull(addedCol)
        assertEquals(3, addedCol!!.updatedTable.columns)

        assertNotNull(holder.undoWithAction())
        assertEquals(2, (holder.getPageObject(table.id) as PageObject.TableObject).columns)

        assertNotNull(holder.undoWithAction())
        val reverted = holder.getPageObject(table.id) as PageObject.TableObject
        assertEquals(250f, reverted.bounds.rightPt, 0.5f)
    }

    @Test
    fun rulerDefaultDimensionsAreWideAndTallEnoughForComfort() {
        val defaultState = MagneticRulerState()
        assertTrue(defaultState.lengthPx >= 900f)
        assertTrue(defaultState.thicknessPx >= 110f)
    }

    @Test
    fun rulerBatchStrokeInputSanitizationDeduplicatesStationaryRulerEndpoints() {
        val clampedDuplicateSamples = listOf(
            StylusPointSample(100f, 200f, 10L, 0.5f, 0f, 0f, false),
            StylusPointSample(100f, 200f, 8L, 0.5f, 0f, 0f, false),
            StylusPointSample(180f, 200f, 14L, 0.6f, 0f, 0f, false),
            StylusPointSample(180f, 200f, 14L, 0.6f, 0f, 0f, false),
            StylusPointSample(240f, 200f, 22L, 0.6f, 0f, 0f, false)
        )
        val batch = sanitizeBatchStrokeSamples(
            samples = clampedDuplicateSamples,
            minElapsedTimeMillis = 12L
        )
        assertEquals(3, batch.size)
        assertEquals(12L, batch[0].elapsedTimeMillis)
        assertEquals(14L, batch[1].elapsedTimeMillis)
        assertEquals(22L, batch[2].elapsedTimeMillis)
    }

    @Test
    fun handwritingFormatGeometryReflowPreventsOverlappingBlocksAndNormalizesScale() {
        val blocks = listOf(
            FormattedTextLayoutBlock(
                bounds = DocRect(40f, 60f, 420f, 100f),
                text = "# Bevezetés",
                blockRole = "heading",
                canonicalColorArgb = 0xFF1E293B.toInt(),
                sourceStrokeIds = listOf("s1"),
                originalStrokes = emptyList()
            ),
            FormattedTextLayoutBlock(
                bounds = DocRect(40f, 75f, 420f, 125f),
                text = "- Első pont -> Következmény\n- Második pont => Megoldás",
                blockRole = "list",
                canonicalColorArgb = 0xFF1E293B.toInt(),
                sourceStrokeIds = listOf("s2", "s3"),
                originalStrokes = emptyList()
            )
        )
        val resolved = HandwritingFormatGeometry.resolveNonOverlappingTextBlocks(blocks)
        assertEquals(2, resolved.size)
        assertTrue(resolved[0].fontSizePt > resolved[1].fontSizePt)
        assertTrue(resolved[1].bounds.topPt >= resolved[0].bounds.bottomPt + 8f - 0.01f)
        assertTrue(resolved[1].text.contains("• Első pont → Következmény"))
        assertTrue(resolved[1].text.contains("⇒ Megoldás"))
    }

    @Test
    fun canvasStateHolderApplyAiFormattingBatchSupportsSingleStepUndoAndRedo() {
        val holder = CanvasStateHolder()
        val txt = PageObject.FormattedTextObject(
            id = "obj_txt",
            zOrder = 10L,
            bounds = DocRect(20f, 20f, 120f, 44f),
            text = "Szöveg",
            fontSizePt = 14f,
            sourceStrokeIds = listOf("ai_s1")
        )
        val ltx = PageObject.LatexObject(
            id = "obj_ltx",
            zOrder = 11L,
            bounds = DocRect(20f, 50f, 120f, 80f),
            latexSource = "x^2",
            sourceStrokeIds = listOf("ai_s2")
        )
        val batch = holder.applyAiFormattingBatch(
            removedStrokeIds = emptyList(),
            addedObjects = listOf(txt, ltx),
            addedSnappedStrokes = emptyList()
        )
        assertNotNull(batch)
        assertEquals(2, holder.allPageObjects().size)
        assertTrue(holder.peekUndoIsAiFormatBatch())

        // Single Undo removes both AI objects atomically
        val undoRes = holder.undoWithAction()
        assertNotNull(undoRes.action)
        assertEquals(0, holder.allPageObjects().size)

        // Single Redo restores both AI objects again
        val redoRes = holder.redoWithAction()
        assertNotNull(redoRes.action)
        assertEquals(2, holder.allPageObjects().size)
    }

    @Test
    fun calloutVibrantBadgeResolverReplacesBlackAndGrayWithCheerfulAmber() {
        val amber = PageObject.InkCalloutObject.CHEERFUL_AMBER_BADGE_ARGB
        assertEquals(amber, PageObject.InkCalloutObject.resolveVibrantBadgeColor(0xFF1E232A.toInt()))
        assertEquals(amber, PageObject.InkCalloutObject.resolveVibrantBadgeColor(0xFF334155.toInt()))
        assertEquals(amber, PageObject.InkCalloutObject.resolveVibrantBadgeColor(0xFF000000.toInt()))
        assertEquals(amber, PageObject.InkCalloutObject.resolveVibrantBadgeColor(0xFFFFFFFF.toInt()))

        val skyBlue = 0xFF0EA5E9.toInt()
        assertEquals(skyBlue, PageObject.InkCalloutObject.resolveVibrantBadgeColor(skyBlue))
        val emerald = 0xFF10B981.toInt()
        assertEquals(emerald, PageObject.InkCalloutObject.resolveVibrantBadgeColor(emerald))
    }

    @Test
    fun rulerStraightLineSampleBuilderGuaranteesMonotonicTimestampsAndNonZeroSpan() {
        val longSamples = buildRulerLineSamples(
            startPt = DocPoint(100f, 150f),
            endPt = DocPoint(340f, 150f)
        )
        assertTrue(longSamples.size >= 10)
        assertEquals(100f, longSamples.first().xPt, 0.01f)
        assertEquals(340f, longSamples.last().xPt, 0.01f)
        for (i in 1 until longSamples.size) {
            assertTrue(longSamples[i].elapsedTimeMillis > longSamples[i - 1].elapsedTimeMillis)
        }

        // Degenerate zero-length tap still yields >= 2 monotonic finite samples
        val tapSamples = buildRulerLineSamples(
            startPt = DocPoint(200f, 200f),
            endPt = DocPoint(200f, 200f)
        )
        assertTrue(tapSamples.size >= 2)
        assertTrue(tapSamples.last().elapsedTimeMillis > tapSamples.first().elapsedTimeMillis)
        assertTrue(tapSamples.last().xPt > tapSamples.first().xPt)
    }

    @Test
    fun infiniteCanvasMinimapGeometryMapsPointsAndFitsContentAccurately() {
        val strokeRect = DocRect(200f, 300f, 1200f, 1500f)
        val objRect = DocRect(-150f, 100f, 50f, 220f)
        val viewportRect = DocRect(0f, 0f, 600f, 800f)

        val contentBounds = InfiniteCanvasMinimapGeometry.computeContentBounds(
            strokeBounds = listOf(strokeRect),
            objectBounds = listOf(objRect)
        )!!
        assertEquals(-150f, contentBounds.leftPt, 0.01f)
        assertEquals(1200f, contentBounds.rightPt, 0.01f)
        assertEquals(100f, contentBounds.topPt, 0.01f)
        assertEquals(1500f, contentBounds.bottomPt, 0.01f)

        val worldBounds = InfiniteCanvasMinimapGeometry.computeWorldBounds(
            strokeBounds = listOf(strokeRect),
            objectBounds = listOf(objRect),
            viewportDocRect = viewportRect
        )
        assertTrue(worldBounds.leftPt < -150f)
        assertTrue(worldBounds.rightPt > 1200f)
        assertTrue(worldBounds.topPt < 0f)
        assertTrue(worldBounds.bottomPt > 1500f)

        // Round-trip minimap center back to world center
        val mappedCenter = InfiniteCanvasMinimapGeometry.minimapPxToDocPoint(
            touchXPx = 120f,
            touchYPx = 200f,
            mapWidthPx = 240f,
            mapHeightPx = 400f,
            worldBounds = worldBounds
        )
        assertEquals(worldBounds.centerXPt, mappedCenter.xPt, 0.5f)
        assertEquals(worldBounds.centerYPt, mappedCenter.yPt, 0.5f)

        // Verify computePanToCenterDocPoint centers targetPt in viewport
        val (panX, panY) = InfiniteCanvasMinimapGeometry.computePanToCenterDocPoint(
            targetDocPt = DocPoint(600f, 900f),
            scale = 1.5f,
            viewportWidthPx = 1200,
            viewportHeightPx = 800
        )
        assertEquals(600f, 600f * 1.5f + panX, 0.01f)
        assertEquals(400f, 900f * 1.5f + panY, 0.01f)

        // Verify computeFitAllTransform fits normal-sized content cleanly inside viewport with margin
        val normalBounds = DocRect(50f, 80f, 650f, 580f) // 600 x 500
        val (fitScale, fitPanX, fitPanY) = InfiniteCanvasMinimapGeometry.computeFitAllTransform(
            contentBounds = normalBounds,
            viewportWidthPx = 1200,
            viewportHeightPx = 800
        )
        assertTrue(normalBounds.leftPt * fitScale + fitPanX >= 40f)
        assertTrue(normalBounds.rightPt * fitScale + fitPanX <= 1200f - 40f)
        assertTrue(normalBounds.topPt * fitScale + fitPanY >= 40f)
        assertTrue(normalBounds.bottomPt * fitScale + fitPanY <= 800f - 40f)

        // Giant canvas spanning more than MIN_SCALE safely clamps at MIN_SCALE and stays centered
        val (clampedScale, clampedPanX, clampedPanY) = InfiniteCanvasMinimapGeometry.computeFitAllTransform(
            contentBounds = contentBounds,
            viewportWidthPx = 1200,
            viewportHeightPx = 800
        )
        assertEquals(0.65f, clampedScale, 0.01f)
        assertEquals(600f, contentBounds.centerXPt * clampedScale + clampedPanX, 0.5f)
        assertEquals(400f, contentBounds.centerYPt * clampedScale + clampedPanY, 0.5f)
    }
}
