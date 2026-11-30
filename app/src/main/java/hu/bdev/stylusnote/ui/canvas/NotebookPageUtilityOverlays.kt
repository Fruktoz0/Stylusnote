package hu.bdev.stylusnote.ui.canvas

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntSize
import hu.bdev.stylusnote.core.hardware.HoverCursorState
import hu.bdev.stylusnote.core.math.CanvasTransformMatrix
import hu.bdev.stylusnote.core.math.ContinuousPageLayout
import hu.bdev.stylusnote.core.math.DocPoint
import hu.bdev.stylusnote.core.math.DocRect
import hu.bdev.stylusnote.core.math.HoverPeekResolver
import hu.bdev.stylusnote.core.math.HoverPeekTarget
import hu.bdev.stylusnote.core.math.MagneticRulerState
import hu.bdev.stylusnote.core.math.OledStrokeRenderCache
import hu.bdev.stylusnote.core.math.PageDimensionsPt
import hu.bdev.stylusnote.core.toc.NotebookTocGenerator
import hu.bdev.stylusnote.data.export.CloudSyncScheduler
import hu.bdev.stylusnote.data.local.AppDatabase
import hu.bdev.stylusnote.data.local.PageEntity
import hu.bdev.stylusnote.data.local.StrokeBinarySerializer
import hu.bdev.stylusnote.data.local.StrokeJournal
import hu.bdev.stylusnote.domain.model.AffineTransform2D
import hu.bdev.stylusnote.domain.model.BrushConfig
import hu.bdev.stylusnote.domain.model.CanvasMode
import hu.bdev.stylusnote.domain.model.PageObject
import hu.bdev.stylusnote.domain.model.PagePaperConfig
import hu.bdev.stylusnote.domain.model.PersistedStrokeRecord
import hu.bdev.stylusnote.domain.repository.CanvasStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Narrow target page descriptor passed to [NotebookPageUtilityOverlays] so XVIII. Ütem utility
 * state stays completely decoupled from `BookshelfScreen.kt`'s `NotebookPagePane` locals.
 */
data class UtilityTargetPageContext(
    val pageId: String,
    val originXPt: Float,
    val originYPt: Float,
    val canvasStateHolder: CanvasStateHolder,
    val strokeJournal: StrokeJournal,
    val dryInkRasterCache: DryInkRasterCache,
    val oledStrokeCache: OledStrokeRenderCache,
    val isReadOnly: Boolean
)

/**
 * Bundled Compose UI state holder for XVIII. Ütem interactive overlays (ruler, hover peek,
 * collapsible callout editor, pull-out scratchpad drawer).
 */
@Stable
class NotebookUtilityUiState {
    var rulerState by mutableStateOf(MagneticRulerState())
    var hoverCursorState by mutableStateOf(HoverCursorState())
    var activeCalloutId by mutableStateOf<String?>(null)
    var isScratchpadOpen by mutableStateOf(false)
    var scratchpadStrokes by mutableStateOf<List<PersistedStrokeRecord>>(emptyList())

    fun toggleRulerCentered(viewportSize: IntSize) {
        if (rulerState.isVisible) {
            rulerState = rulerState.copy(isVisible = false)
        } else {
            val cx = if (viewportSize.width > 0) viewportSize.width * 0.5f else 640f
            val cy = if (viewportSize.height > 0) viewportSize.height * 0.5f else 440f
            val len = if (viewportSize.width > 0) (viewportSize.width * 0.76f).coerceIn(560f, 1180f) else 920f
            rulerState = MagneticRulerState(
                isVisible = true,
                centerXPx = cx,
                centerYPx = cy,
                angleDeg = 0f,
                lengthPx = len,
                thicknessPx = 116f
            )
        }
    }
}

data class TocGenerationResult(
    val tocPageId: String,
    val entryCount: Int,
    val createdNewCoverPage: Boolean
)

/**
 * Inserts a new collapsible [PageObject.InkCalloutObject] near the right/top margin or viewport
 * center on [binding] and returns its ID so the handwritten editor opens immediately.
 */
fun insertInkCalloutOnPage(
    binding: UtilityTargetPageContext,
    anchorLocalPt: DocPoint,
    badgeColorArgb: Int,
    coroutineScope: CoroutineScope,
    onMutated: (String) -> Unit
): String? {
    if (binding.isReadOnly) return null
    val w = PageObject.InkCalloutObject.DEFAULT_BADGE_WIDTH_PT
    val h = PageObject.InkCalloutObject.DEFAULT_BADGE_HEIGHT_PT
    val left = (anchorLocalPt.xPt - w * 0.5f).coerceAtLeast(16f)
    val top = (anchorLocalPt.yPt - h * 0.5f).coerceAtLeast(16f)
    val callout = PageObject.InkCalloutObject(
        id = "callout_${UUID.randomUUID()}",
        zOrder = binding.canvasStateHolder.allocateObjectZOrder(),
        bounds = DocRect(left, top, left + w, top + h),
        title = "Megjegyzés",
        badgeColorArgb = badgeColorArgb,
        createdAtEpochMs = System.currentTimeMillis()
    )
    binding.canvasStateHolder.addPageObject(callout)
    binding.dryInkRasterCache.invalidateDocRect(callout.bounds)
    coroutineScope.launch { binding.strokeJournal.appendAddObject(callout) }
    onMutated(binding.pageId)
    return callout.id
}

/**
 * Generates or refreshes the notebook's first-page clickable [PageObject.TocCardObject] built
 * from all named pages (`PageEntity.title`) and bookmarks (`BookmarkEntity`).
 */
suspend fun generateOrRefreshNotebookTocPage(
    context: Context,
    database: AppDatabase,
    notebookId: String,
    paperConfig: PagePaperConfig,
    continuousSessionManager: MultiPageSessionManager?,
    singlePageBindingProvider: () -> UtilityTargetPageContext?,
    resolveLoadedHolder: (String) -> Pair<CanvasStateHolder, StrokeJournal>?,
    activeBrushConfig: BrushConfig
): TocGenerationResult? = withContext(Dispatchers.IO) {
    if (continuousSessionManager != null) {
        continuousSessionManager.flushAllJournals()
    } else {
        singlePageBindingProvider()?.strokeJournal?.flushAndSync()
    }

    val nb = database.notebookDao().getNotebookById(notebookId) ?: return@withContext null
    val pages = database.pageDao().getPagesForNotebook(notebookId).sortedBy { it.pageIndexInNotebook }
    val bookmarks = database.bookmarkDao().getBookmarksForNotebook(notebookId)
    val firstPage = pages.firstOrNull()

    // Inspect whether page 0 already hosts a generated TocCardObject.
    var existingFirstObjects: List<PageObject> = emptyList()
    var hasExistingToc = false
    if (firstPage != null) {
        val loaded = resolveLoadedHolder(firstPage.id)
        if (loaded != null) {
            existingFirstObjects = loaded.first.allPageObjects()
        } else {
            val probeJournal = StrokeJournal(
                pageDirectory = File(context.filesDir, "pages/${firstPage.id}"),
                activeBrushConfigProvider = { activeBrushConfig }
            )
            val recovered = probeJournal.openAndRecover()
            existingFirstObjects = recovered.objects
            probeJournal.close(compactBeforeClose = false)
        }
        hasExistingToc = existingFirstObjects.any { it is PageObject.TocCardObject }
    }

    val tocSources = pages.map {
        NotebookTocGenerator.TocSourcePage(
            pageId = it.id,
            pageIndexInNotebook = if (hasExistingToc) it.pageIndexInNotebook else it.pageIndexInNotebook + 1,
            title = it.title
        )
    }
    val bookmarkSources = bookmarks.map {
        NotebookTocGenerator.TocSourceBookmark(
            pageId = it.pageId,
            label = it.label,
            colorArgb = it.colorArgb
        )
    }
    val excludedId = if (hasExistingToc) firstPage?.id else null
    val entries = NotebookTocGenerator.buildEntries(tocSources, bookmarkSources, excludedPageId = excludedId)
    val dims = firstPage?.pageSizePreset?.dimensionsPt ?: PageDimensionsPt.A4_PORTRAIT
    val tocCard = NotebookTocGenerator.createOrRefreshTocCard(
        existingObjects = existingFirstObjects,
        entries = entries,
        pageWidthPt = dims.widthPt,
        pageHeightPt = dims.heightPt
    )

    val now = System.currentTimeMillis()
    val targetTocPageId: String
    if (hasExistingToc && firstPage != null) {
        targetTocPageId = firstPage.id
        val loaded = resolveLoadedHolder(firstPage.id)
        if (loaded != null) {
            val existingCard = existingFirstObjects.filterIsInstance<PageObject.TocCardObject>().firstOrNull()
            if (existingCard != null) {
                loaded.first.updatePageObject(tocCard)
                loaded.second.appendUpdateObject(tocCard)
            } else {
                loaded.first.addPageObject(tocCard)
                loaded.second.appendAddObject(tocCard)
            }
        } else {
            val diskJournal = StrokeJournal(
                pageDirectory = File(context.filesDir, "pages/${firstPage.id}"),
                activeBrushConfigProvider = { activeBrushConfig }
            )
            diskJournal.openAndRecover()
            diskJournal.appendUpdateObject(tocCard)
            diskJournal.close(compactBeforeClose = true)
        }
        database.pageDao().touchPageTimestamp(firstPage.id, now)
    } else {
        targetTocPageId = UUID.randomUUID().toString()
        val tocPage = PageEntity(
            id = targetTocPageId,
            notebookId = notebookId,
            pageIndexInNotebook = 0,
            title = "Tartalomjegyzék",
            canvasMode = CanvasMode.FIXED_PAGE,
            pageSizePreset = firstPage?.pageSizePreset ?: nb.defaultPageSizePreset,
            templateType = paperConfig.templateType,
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )
        val diskJournal = StrokeJournal(
            pageDirectory = File(context.filesDir, "pages/$targetTocPageId"),
            activeBrushConfigProvider = { activeBrushConfig }
        )
        diskJournal.openAndRecover()
        diskJournal.appendAddObject(tocCard)
        diskJournal.close(compactBeforeClose = true)

        database.pageDao().upsertPage(tocPage)
        database.pageDao().reorderPagesInNotebook(
            notebookId = notebookId,
            orderedPageIds = listOf(targetTocPageId) + pages.map { it.id },
            updatedAtMs = now
        )
    }

    CloudSyncScheduler.notifyDatabaseMetadataChanged(context)
    CloudSyncScheduler.notifyLocalMutation(context)
    TocGenerationResult(
        tocPageId = targetTocPageId,
        entryCount = entries.size,
        createdNewCoverPage = !hasExistingToc
    )
}

/**
 * Combines all XVIII. Ütem interactive overlays cleanly outside `NotebookPagePane`:
 * - [SelectedTableFormattingOverlay] (row/col drag resize + add/remove row/col actions)
 * - [InkCalloutOverlay] (tap collapsed margin callout badges + multi-line ink editor)
 * - [HoverPeekBubbleOverlay] (Focus Pen Pro hover peek lens)
 * - [MagneticRulerOverlay] (2-finger movable/rotatable snapping ruler)
 * - [ScratchpadDrawerOverlay] (right-edge pull-out scratchpad with "Átemelés a lapra")
 */
@Composable
fun NotebookPageUtilityOverlays(
    utilityState: NotebookUtilityUiState,
    selectedObjectId: String?,
    selectedObjectPageId: String?,
    activePageId: String,
    continuousLayout: ContinuousPageLayout?,
    transformMatrix: CanvasTransformMatrix,
    viewportSize: IntSize,
    isOledMode: Boolean,
    hoverPeekEnabled: Boolean,
    isScratchpadTabVisible: Boolean = true,
    rightTabYFraction: Float = 0.5f,
    onUpdateRightTabYFraction: (Float) -> Unit = {},
    revealedClozeTapeIds: Set<String>,
    viewportTransformTick: Long,
    historyRevisionTick: Long,
    coroutineScope: CoroutineScope,
    resolveBindingForPage: (String) -> UtilityTargetPageContext?,
    resolveViewportTargetBinding: () -> UtilityTargetPageContext?,
    viewportCenterLocalPoint: (UtilityTargetPageContext) -> DocPoint,
    onSelectObject: (pageId: String?, objectId: String?) -> Unit,
    onMarkPageMutated: (pageId: String) -> Unit,
    onNoticeBanner: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    // Track transform and history ticks so overlays stay aligned during pan/zoom/undo.
    viewportTransformTick
    historyRevisionTick

    // 1. Post-placement TableObject formatting handles & structure bar
    if (selectedObjectId != null) {
        val tableBinding = resolveBindingForPage(selectedObjectPageId ?: activePageId)
        val tableObj = tableBinding?.canvasStateHolder?.getPageObject(selectedObjectId) as? PageObject.TableObject
        if (tableBinding != null && tableObj != null) {
            SelectedTableFormattingOverlay(
                table = tableObj,
                pageOriginXPt = tableBinding.originXPt,
                pageOriginYPt = tableBinding.originYPt,
                transformMatrix = transformMatrix,
                containerSizePx = viewportSize,
                onResizeDivider = { id, isCol, idx, newSizePt ->
                    if (!tableBinding.isReadOnly) {
                        val res = tableBinding.canvasStateHolder.resizeTableDivider(id, isCol, idx, newSizePt)
                        if (res != null) {
                            res.action?.let { act ->
                                coroutineScope.launch { tableBinding.strokeJournal.onCanvasActionApplied(act) }
                            }
                            tableBinding.dryInkRasterCache.invalidateDocRect(res.affectedBounds)
                            onMarkPageMutated(tableBinding.pageId)
                        }
                    }
                },
                onMutateStructure = { id, mutation ->
                    if (!tableBinding.isReadOnly) {
                        val res = tableBinding.canvasStateHolder.mutateTableStructure(id, mutation)
                        if (res != null) {
                            res.action?.let { act ->
                                coroutineScope.launch { tableBinding.strokeJournal.onCanvasActionApplied(act) }
                            }
                            tableBinding.dryInkRasterCache.invalidateDocRect(res.affectedBounds)
                            onMarkPageMutated(tableBinding.pageId)
                        }
                    }
                },
                onDeleteTable = { id ->
                    if (!tableBinding.isReadOnly) {
                        val delRes = tableBinding.canvasStateHolder.removePageObjectWithAttachedStrokes(id)
                        delRes.action?.let { act ->
                            for (sid in delRes.removedStrokeIds) {
                                tableBinding.oledStrokeCache.invalidate(sid)
                            }
                            delRes.affectedBounds?.let { tableBinding.dryInkRasterCache.invalidateDocRect(it) }
                            coroutineScope.launch { tableBinding.strokeJournal.onCanvasActionApplied(act) }
                        }
                        onSelectObject(null, null)
                        onMarkPageMutated(tableBinding.pageId)
                    }
                },
                onDismiss = { onSelectObject(null, null) },
                modifier = modifier
            )
        }
    }

    // 2. Collapsible InkCallout badge tap targets + active floating callout editor
    val calloutBinding = resolveViewportTargetBinding()
    if (calloutBinding != null) {
        val pageCallouts = calloutBinding.canvasStateHolder.allPageObjects()
            .filterIsInstance<PageObject.InkCalloutObject>()
        if (pageCallouts.isNotEmpty() || utilityState.activeCalloutId != null) {
            InkCalloutOverlay(
                callouts = pageCallouts,
                activeCalloutId = utilityState.activeCalloutId,
                pageOriginXPt = calloutBinding.originXPt,
                pageOriginYPt = calloutBinding.originYPt,
                transformMatrix = transformMatrix,
                containerSizePx = viewportSize,
                isOledMode = isOledMode,
                onOpenCallout = { id -> utilityState.activeCalloutId = id },
                onCommitCallout = { before, after ->
                    if (!calloutBinding.isReadOnly) {
                        val res = calloutBinding.canvasStateHolder.commitObjectInteractionWithAttachedStrokes(
                            beforeObject = before,
                            afterObject = after,
                            attachedTransform = AffineTransform2D.IDENTITY
                        )
                        if (res.action != null) {
                            coroutineScope.launch {
                                calloutBinding.strokeJournal.onCanvasActionApplied(res.action)
                            }
                        }
                        calloutBinding.dryInkRasterCache.invalidateDocRect(before.bounds)
                        calloutBinding.dryInkRasterCache.invalidateDocRect(after.bounds)
                        onMarkPageMutated(calloutBinding.pageId)
                    }
                },
                onDeleteCallout = { id ->
                    if (!calloutBinding.isReadOnly) {
                        val delRes = calloutBinding.canvasStateHolder.removePageObjectWithAttachedStrokes(id)
                        delRes.action?.let { act ->
                            coroutineScope.launch { calloutBinding.strokeJournal.onCanvasActionApplied(act) }
                        }
                        delRes.affectedBounds?.let { calloutBinding.dryInkRasterCache.invalidateDocRect(it) }
                        onMarkPageMutated(calloutBinding.pageId)
                    }
                },
                onDismissEditor = { utilityState.activeCalloutId = null },
                modifier = modifier
            )
        }
    }

    // 3. Focus Pen Pro Hover Peek ("Varázslencse")
    val hoverState = utilityState.hoverCursorState
    if (hoverPeekEnabled && hoverState.isHovering) {
        val hoverSlot = continuousLayout?.findSlotAtWorkspacePoint(hoverState.docXPt, hoverState.docYPt)
        val hoverBinding = if (hoverSlot != null) {
            resolveBindingForPage(hoverSlot.pageId)
        } else {
            resolveBindingForPage(activePageId)
        }
        val localX = hoverState.docXPt - (hoverBinding?.originXPt ?: 0f)
        val localY = hoverState.docYPt - (hoverBinding?.originYPt ?: 0f)
        val hoverTarget = hoverBinding?.let { b ->
            HoverPeekResolver.resolveTargetAt(
                docXPt = localX,
                docYPt = localY,
                pageObjects = b.canvasStateHolder.allPageObjects(),
                revealedClozeTapeIds = revealedClozeTapeIds
            )
        }
        HoverPeekBubbleOverlay(
            enabled = hoverPeekEnabled && utilityState.activeCalloutId == null,
            isHovering = hoverState.isHovering,
            target = hoverTarget,
            hoverScreenXPx = hoverState.screenXPx,
            hoverScreenYPx = hoverState.screenYPx,
            containerSizePx = viewportSize,
            isOledMode = isOledMode,
            clozeUnderlyingStrokesProvider = { clozePeek: HoverPeekTarget.ClozePeek ->
                val b = hoverBinding ?: return@HoverPeekBubbleOverlay emptyList()
                val rect = clozePeek.clozeTape.bounds
                val matchedEntries = b.canvasStateHolder.spatialIndex.queryRect(rect)
                matchedEntries.mapNotNull { spatialEntry ->
                    val entry = b.canvasStateHolder.getStroke(spatialEntry.id) ?: return@mapNotNull null
                    if (entry.isHighlighter) return@mapNotNull null
                    StrokeBinarySerializer.fromIndexedDryStroke(
                        entry = entry,
                        brushConfig = BrushConfig(
                            sizePt = entry.stroke.brush.size,
                            colorArgb = entry.stroke.brush.colorIntArgb
                        ),
                        shapeMeta = b.canvasStateHolder.getShapeMeta(spatialEntry.id)
                    )
                }
            },
            modifier = modifier
        )
    }

    // 4. Magnetic Ruler & Protractor Overlay
    MagneticRulerOverlay(
        state = utilityState.rulerState,
        onStateChange = { utilityState.rulerState = it },
        onClose = { utilityState.rulerState = utilityState.rulerState.copy(isVisible = false) },
        isOledMode = isOledMode,
        modifier = modifier
    )

    // 5. Pull-Out Scratchpad Drawer ("Piszkozat")
    ScratchpadDrawerOverlay(
        isOpen = utilityState.isScratchpadOpen,
        strokes = utilityState.scratchpadStrokes,
        isOledMode = isOledMode,
        isTabVisible = isScratchpadTabVisible,
        yFraction = rightTabYFraction,
        viewportHeightPx = viewportSize.height,
        onUpdateYFraction = onUpdateRightTabYFraction,
        onStrokesChanged = { utilityState.scratchpadStrokes = it },
        onOpenChange = { utilityState.isScratchpadOpen = it },
        onTransferToPage = { rawStrokes ->
            val targetBinding = resolveViewportTargetBinding()
            if (targetBinding != null && !targetBinding.isReadOnly && rawStrokes.isNotEmpty()) {
                val centerLocal = viewportCenterLocalPoint(targetBinding)
                val minX = rawStrokes.minOf { it.bounds.leftPt }
                val minY = rawStrokes.minOf { it.bounds.topPt }
                val maxX = rawStrokes.maxOf { it.bounds.rightPt }
                val maxY = rawStrokes.maxOf { it.bounds.bottomPt }
                val dx = centerLocal.xPt - (minX + maxX) * 0.5f
                val dy = centerLocal.yPt - (minY + maxY) * 0.5f
                val affine = AffineTransform2D.translation(dx, dy)

                val shiftedRecords = rawStrokes.map { rec ->
                    rec.withTransform(affine).copy(id = UUID.randomUUID().toString())
                }
                val indexedEntries = shiftedRecords.map { rec ->
                    StrokeBinarySerializer.toIndexedDryStroke(rec).first
                }
                targetBinding.canvasStateHolder.addCommittedStrokes(indexedEntries)
                shiftedRecords.forEach { targetBinding.dryInkRasterCache.invalidateDocRect(it.bounds) }
                coroutineScope.launch { targetBinding.strokeJournal.appendAddStrokes(shiftedRecords) }
                utilityState.scratchpadStrokes = emptyList()
                onMarkPageMutated(targetBinding.pageId)
                onNoticeBanner("Piszkozat átemelve a lapra (${shiftedRecords.size} vonás).")
            }
        },
        modifier = modifier
    )
}
