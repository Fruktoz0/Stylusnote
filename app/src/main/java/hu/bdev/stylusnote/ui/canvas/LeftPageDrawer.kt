package hu.bdev.stylusnote.ui.canvas

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import hu.bdev.stylusnote.core.math.CanvasTransformMatrix
import hu.bdev.stylusnote.core.math.DocPoint
import hu.bdev.stylusnote.core.math.DocRect
import hu.bdev.stylusnote.data.local.PageEntity
import hu.bdev.stylusnote.domain.model.PageObject
import hu.bdev.stylusnote.domain.repository.CanvasStateHolder
import hu.bdev.stylusnote.ui.theme.LocalStylusSurfacePalette
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure-Kotlin geometry calculations for the Infinite Canvas live 2D minimap and quick-jump actions.
 */
object InfiniteCanvasMinimapGeometry {

    fun computeContentBounds(
        strokeBounds: List<DocRect>,
        objectBounds: List<DocRect>
    ): DocRect? {
        var left = Float.POSITIVE_INFINITY
        var top = Float.POSITIVE_INFINITY
        var right = Float.NEGATIVE_INFINITY
        var bottom = Float.NEGATIVE_INFINITY
        var hasAny = false
        for (b in strokeBounds) {
            left = min(left, b.leftPt)
            top = min(top, b.topPt)
            right = max(right, b.rightPt)
            bottom = max(bottom, b.bottomPt)
            hasAny = true
        }
        for (b in objectBounds) {
            left = min(left, b.leftPt)
            top = min(top, b.topPt)
            right = max(right, b.rightPt)
            bottom = max(bottom, b.bottomPt)
            hasAny = true
        }
        if (!hasAny) return null
        return DocRect(
            leftPt = left,
            topPt = top,
            rightPt = max(left + 8f, right),
            bottomPt = max(top + 8f, bottom)
        )
    }

    fun computeWorldBounds(
        strokeBounds: List<DocRect>,
        objectBounds: List<DocRect>,
        viewportDocRect: DocRect?,
        baseWidthPt: Float = 800f,
        baseHeightPt: Float = 1000f
    ): DocRect {
        val content = computeContentBounds(strokeBounds, objectBounds)
        var left = 0f
        var top = 0f
        var right = baseWidthPt
        var bottom = baseHeightPt
        if (content != null) {
            left = min(left, content.leftPt)
            top = min(top, content.topPt)
            right = max(right, content.rightPt)
            bottom = max(bottom, content.bottomPt)
        }
        if (viewportDocRect != null) {
            left = min(left, viewportDocRect.leftPt)
            top = min(top, viewportDocRect.topPt)
            right = max(right, viewportDocRect.rightPt)
            bottom = max(bottom, viewportDocRect.bottomPt)
        }
        val padX = max(60f, (right - left) * 0.12f)
        val padY = max(60f, (bottom - top) * 0.12f)
        return DocRect(
            leftPt = left - padX,
            topPt = top - padY,
            rightPt = right + padX,
            bottomPt = bottom + padY
        )
    }

    data class MinimapViewportMapping(
        val offsetX: Float,
        val offsetY: Float,
        val scale: Float,
        val worldBounds: DocRect
    )

    fun computeMapping(
        mapWidthPx: Float,
        mapHeightPx: Float,
        worldBounds: DocRect,
        padPx: Float = 12f
    ): MinimapViewportMapping {
        val availW = (mapWidthPx - 2f * padPx).coerceAtLeast(16f)
        val availH = (mapHeightPx - 2f * padPx).coerceAtLeast(16f)
        val worldW = worldBounds.widthPt.coerceAtLeast(1f)
        val worldH = worldBounds.heightPt.coerceAtLeast(1f)
        val mapScale = min(availW / worldW, availH / worldH)
        val drawnW = worldW * mapScale
        val drawnH = worldH * mapScale
        val ox = (mapWidthPx - drawnW) * 0.5f - worldBounds.leftPt * mapScale
        val oy = (mapHeightPx - drawnH) * 0.5f - worldBounds.topPt * mapScale
        return MinimapViewportMapping(ox, oy, mapScale, worldBounds)
    }

    fun minimapPxToDocPoint(
        touchXPx: Float,
        touchYPx: Float,
        mapWidthPx: Float,
        mapHeightPx: Float,
        worldBounds: DocRect,
        padPx: Float = 12f
    ): DocPoint {
        val m = computeMapping(mapWidthPx, mapHeightPx, worldBounds, padPx)
        val xPt = ((touchXPx - m.offsetX) / m.scale).coerceIn(worldBounds.leftPt, worldBounds.rightPt)
        val yPt = ((touchYPx - m.offsetY) / m.scale).coerceIn(worldBounds.topPt, worldBounds.bottomPt)
        return DocPoint(xPt, yPt)
    }

    fun computePanToCenterDocPoint(
        targetDocPt: DocPoint,
        scale: Float,
        viewportWidthPx: Int,
        viewportHeightPx: Int
    ): Pair<Float, Float> {
        val safeScale = scale.coerceAtLeast(0.1f)
        val panX = viewportWidthPx * 0.5f - targetDocPt.xPt * safeScale
        val panY = viewportHeightPx * 0.5f - targetDocPt.yPt * safeScale
        return panX to panY
    }

    fun computeFitAllTransform(
        contentBounds: DocRect,
        viewportWidthPx: Int,
        viewportHeightPx: Int,
        minScale: Float = CanvasTransformMatrix.MIN_SCALE,
        maxScale: Float = 2.0f,
        padPx: Float = 48f
    ): Triple<Float, Float, Float> {
        val availW = (viewportWidthPx - 2f * padPx).coerceAtLeast(64f)
        val availH = (viewportHeightPx - 2f * padPx).coerceAtLeast(64f)
        val cw = contentBounds.widthPt.coerceAtLeast(40f)
        val ch = contentBounds.heightPt.coerceAtLeast(40f)
        val targetScale = min(availW / cw, availH / ch).coerceIn(minScale, maxScale)
        val (panX, panY) = computePanToCenterDocPoint(
            targetDocPt = DocPoint(contentBounds.centerXPt, contentBounds.centerYPt),
            scale = targetScale,
            viewportWidthPx = viewportWidthPx,
            viewportHeightPx = viewportHeightPx
        )
        return Triple(targetScale, panX, panY)
    }
}

/**
 * Pure helper computing which page should become active if [deletedPageId] is removed from [orderedPages].
 * Returns `null` if deletion is disallowed (`orderedPages.size <= 1`) or if the active page remains unchanged.
 */
fun resolveNextActivePageAfterDelete(
    orderedPages: List<PageEntity>,
    deletedPageId: String,
    currentActivePageId: String
): PageEntity? {
    if (orderedPages.size <= 1) return null
    val deleteIndex = orderedPages.indexOfFirst { it.id == deletedPageId }
    if (deleteIndex < 0) return null
    val remaining = orderedPages.filter { it.id != deletedPageId }
    if (remaining.isEmpty()) return null
    return if (currentActivePageId == deletedPageId) {
        remaining.getOrNull(deleteIndex) ?: remaining.last()
    } else {
        remaining.firstOrNull { it.id == currentActivePageId } ?: remaining.first()
    }
}

/**
 * Compact left-edge pull handle shown when the active notebook uses [CanvasMode.FIXED_PAGE].
 * Freely draggable vertically along the left viewport border while preserving tap-to-open.
 */
@Composable
fun LeftPagePullTab(
    currentPageIndexOneBased: Int,
    totalPages: Int,
    yFraction: Float = 0.5f,
    viewportHeightPx: Int = 0,
    isInfiniteCanvas: Boolean = false,
    onUpdateYFraction: (Float) -> Unit = {},
    onOpenDrawer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val surfacePalette = LocalStylusSurfacePalette.current
    val isDarkSurface = surfacePalette.isOledDeepBlack ||
        MaterialTheme.colorScheme.surface.luminanceCompat() < 0.35f
    var tabHeightPx by remember { mutableIntStateOf(0) }
    var isDragging by remember { mutableStateOf(false) }
    var dragDeltaY by remember { mutableFloatStateOf(0f) }

    val edgeMarginPx = 64f
    val maxOffsetPx = (viewportHeightPx - tabHeightPx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
    val availRangePx = (maxOffsetPx - edgeMarginPx).coerceAtLeast(1f)
    val desiredOffsetY = if (viewportHeightPx > 0) {
        (edgeMarginPx + yFraction.coerceIn(0f, 1f) * availRangePx + if (isDragging) dragDeltaY else 0f)
            .coerceIn(edgeMarginPx, maxOffsetPx)
    } else {
        edgeMarginPx
    }

    Surface(
        onClick = { if (!isDragging) onOpenDrawer() },
        modifier = modifier
            .then(
                if (viewportHeightPx > 0) {
                    Modifier.offset { IntOffset(0, desiredOffsetY.roundToInt()) }
                } else {
                    Modifier
                }
            )
            .onSizeChanged { tabHeightPx = it.height }
            .pointerInput(yFraction, viewportHeightPx, tabHeightPx) {
                detectVerticalDragGestures(
                    onDragStart = {
                        isDragging = true
                        dragDeltaY = 0f
                    },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        dragDeltaY += dragAmount
                    },
                    onDragCancel = {
                        isDragging = false
                        dragDeltaY = 0f
                    },
                    onDragEnd = {
                        val droppedY = (edgeMarginPx + yFraction.coerceIn(0f, 1f) * availRangePx + dragDeltaY)
                            .coerceIn(edgeMarginPx, maxOffsetPx)
                        val nextFraction = ((droppedY - edgeMarginPx) / availRangePx).coerceIn(0.08f, 0.92f)
                        isDragging = false
                        dragDeltaY = 0f
                        onUpdateYFraction(nextFraction)
                    }
                )
            }
            .testTag("left_page_pull_tab"),
        shape = RoundedCornerShape(topEnd = 14.dp, bottomEnd = 14.dp),
        color = if (isDarkSurface) {
            surfacePalette.groupedCardBackground.copy(alpha = 0.96f)
        } else {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
        },
        tonalElevation = if (isDragging) 8.dp else 4.dp,
        shadowElevation = if (isDragging) 10.dp else 4.dp,
        border = BorderStroke(
            width = if (isDragging) 1.5.dp else 1.dp,
            color = when {
                isDragging -> MaterialTheme.colorScheme.primary
                isDarkSurface -> MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
                else -> MaterialTheme.colorScheme.outlineVariant
            }
        )
    ) {
        Column(
            modifier = Modifier.padding(start = 6.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = if (isInfiniteCanvas) {
                    "Végtelen vászon térkép megnyitása"
                } else {
                    "Oldalak panel megnyitása"
                },
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = if (isInfiniteCanvas) "∞" else "$currentPageIndexOneBased/$totalPages",
                style = if (isInfiniteCanvas) {
                    MaterialTheme.typography.titleSmall
                } else {
                    MaterialTheme.typography.labelSmall
                },
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

private fun Color.luminanceCompat(): Float =
    0.2126f * red + 0.7152f * green + 0.0722f * blue

/**
 * Narrow left slide-out page switcher, long-press drag-and-drop page reorderer, and "+ Add page"
 * drawer for fixed-page notebooks. Closes cleanly via both ESC key press and scrim backdrop click.
 */
@Composable
fun LeftPageDrawerOverlay(
    pages: List<PageEntity>,
    activePageId: String,
    onSelectPage: (String) -> Unit,
    onAddNewPage: () -> Unit,
    onReorderPages: (List<String>) -> Unit = {},
    onRenamePage: (pageId: String, newTitle: String?) -> Unit = { _, _ -> },
    onDeletePage: ((pageId: String) -> Unit)? = null,
    thumbnailRenderer: PageThumbnailRenderer? = null,
    pageThumbnailVersionProvider: (pageId: String) -> Long = { 0L },
    livePageSnapshotProvider: ((pageId: String) -> PageThumbnailSourceSnapshot?)? = null,
    onGenerateToc: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val surfacePalette = LocalStylusSurfacePalette.current
    val focusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()
    var localPages by remember(pages) { mutableStateOf(pages) }
    var previousPageCount by remember { mutableIntStateOf(pages.size) }
    var draggedPageId by remember { mutableStateOf<String?>(null) }
    var dragDeltaYPx by remember { mutableFloatStateOf(0f) }
    var cardHeightPx by remember { mutableIntStateOf(160) }
    var renamingPage by remember { mutableStateOf<PageEntity?>(null) }
    var renamingPageIndexOneBased by remember { mutableIntStateOf(1) }
    var renameDraft by remember { mutableStateOf("") }
    var pendingDeletePage by remember { mutableStateOf<Pair<PageEntity, Int>?>(null) }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }
    LaunchedEffect(pages) {
        if (draggedPageId == null) {
            localPages = pages
        }
        if (pages.size > previousPageCount && pages.isNotEmpty()) {
            listState.animateScrollToItem(pages.lastIndex)
        }
        previousPageCount = pages.size
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.28f))
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type == KeyEventType.KeyDown && keyEvent.key == Key.Escape) {
                    when {
                        pendingDeletePage != null -> pendingDeletePage = null
                        renamingPage != null -> renamingPage = null
                        else -> onDismiss()
                    }
                    true
                } else {
                    false
                }
            }
            .focusRequester(focusRequester)
            .focusable()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.CenterStart
    ) {
        Surface(
            modifier = Modifier
                .width(236.dp)
                .fillMaxHeight()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {},
            shape = RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp),
            color = surfacePalette.sidebarBackground,
            tonalElevation = 8.dp,
            shadowElevation = 12.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Oldalak (${localPages.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        if (localPages.size > 1) {
                            Text(
                                text = "Húzd hosszan az átrendezéshez",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Bezárás",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("left_page_drawer_list"),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(localPages, key = { _, p -> p.id }) { index, page ->
                        val isActive = page.id == activePageId
                        val isDragged = draggedPageId == page.id
                        val swapStepPx = (cardHeightPx.coerceAtLeast(100) + 18).toFloat()
                        Surface(
                            onClick = {
                                if (draggedPageId == null) {
                                    onSelectPage(page.id)
                                    onDismiss()
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = if (isDragged) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                            } else if (isActive) {
                                surfacePalette.activePillBackground
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            border = BorderStroke(
                                width = if (isDragged || isActive) 1.75.dp else 1.dp,
                                color = if (isDragged || isActive) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                }
                            ),
                            shadowElevation = if (isDragged) 10.dp else 0.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .zIndex(if (isDragged) 1f else 0f)
                                .onSizeChanged { if (it.height > 40) cardHeightPx = it.height }
                                .graphicsLayer {
                                    if (isDragged) {
                                        translationY = dragDeltaYPx
                                        scaleX = 1.03f
                                        scaleY = 1.03f
                                    }
                                }
                                .pointerInput(page.id, localPages.size) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            draggedPageId = page.id
                                            dragDeltaYPx = 0f
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            dragDeltaYPx += dragAmount.y
                                            val currentIdx = localPages.indexOfFirst { it.id == page.id }
                                            if (currentIdx >= 0) {
                                                if (dragDeltaYPx > swapStepPx * 0.55f && currentIdx < localPages.lastIndex) {
                                                    val mutable = localPages.toMutableList()
                                                    val item = mutable.removeAt(currentIdx)
                                                    mutable.add(currentIdx + 1, item)
                                                    localPages = mutable
                                                    dragDeltaYPx -= swapStepPx
                                                } else if (dragDeltaYPx < -swapStepPx * 0.55f && currentIdx > 0) {
                                                    val mutable = localPages.toMutableList()
                                                    val item = mutable.removeAt(currentIdx)
                                                    mutable.add(currentIdx - 1, item)
                                                    localPages = mutable
                                                    dragDeltaYPx += swapStepPx
                                                }
                                            }
                                        },
                                        onDragCancel = {
                                            draggedPageId = null
                                            dragDeltaYPx = 0f
                                            localPages = pages
                                        },
                                        onDragEnd = {
                                            val finalOrder = localPages.map { it.id }
                                            draggedPageId = null
                                            dragDeltaYPx = 0f
                                            if (finalOrder != pages.map { it.id }) {
                                                onReorderPages(finalOrder)
                                            }
                                        }
                                    )
                                }
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val customTitle = page.title?.trim()?.takeIf { it.isNotEmpty() }
                                val labelText = if (customTitle != null) {
                                    "${index + 1}. $customTitle"
                                } else {
                                    "${index + 1}. oldal"
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = labelText,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = if (isActive) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = {
                                            renamingPage = page
                                            renamingPageIndexOneBased = index + 1
                                            renameDraft = page.title.orEmpty()
                                        },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Edit,
                                            contentDescription = "Oldal átnevezése",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                    if (onDeletePage != null && localPages.size > 1) {
                                        IconButton(
                                            onClick = { pendingDeletePage = page to (index + 1) },
                                            modifier = Modifier
                                                .size(24.dp)
                                                .testTag("delete_page_btn_${page.id}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Delete,
                                                contentDescription = "Oldal törlése",
                                                tint = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                    Icon(
                                        imageVector = Icons.Filled.DragIndicator,
                                        contentDescription = "Sorrend mozgatása",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                val thumbVersion = if (thumbnailRenderer != null) {
                                    maxOf(
                                        thumbnailRenderer.versionFor(page.id),
                                        pageThumbnailVersionProvider(page.id)
                                    )
                                } else {
                                    0L
                                }
                                val thumbBitmap by produceState<Bitmap?>(
                                    initialValue = thumbnailRenderer?.getCached(
                                        page = page,
                                        isOledMode = surfacePalette.isOledDeepBlack,
                                        versionToken = thumbVersion
                                    ),
                                    key1 = thumbnailRenderer,
                                    key2 = page.id,
                                    key3 = Triple(
                                        thumbVersion,
                                        page.updatedAtEpochMs,
                                        surfacePalette.isOledDeepBlack
                                    )
                                ) {
                                    if (thumbnailRenderer == null) {
                                        value = null
                                        return@produceState
                                    }
                                    value = thumbnailRenderer.getOrRenderThumbnail(
                                        page = page,
                                        palette = surfacePalette,
                                        versionToken = thumbVersion,
                                        liveSnapshot = livePageSnapshotProvider?.invoke(page.id)
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(0.72f)
                                        .aspectRatio(0.71f)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(
                                            color = surfacePalette.pagePaperBackground,
                                            shape = RoundedCornerShape(6.dp)
                                        )
                                        .border(
                                            width = 0.75.dp,
                                            color = surfacePalette.pageBorder,
                                            shape = RoundedCornerShape(6.dp)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val bmp = thumbBitmap
                                    if (bmp != null && !bmp.isRecycled) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = labelText,
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else if (page.pdfAssetId != null) {
                                        Icon(
                                            imageVector = Icons.Filled.PictureAsPdf,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                                            modifier = Modifier.size(22.dp)
                                        )
                                    } else {
                                        Text(
                                            text = page.templateType.displayName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (onGenerateToc != null) {
                    FilledTonalButton(
                        onClick = {
                            onGenerateToc()
                            onDismiss()
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("generate_toc_button")
                    ) {
                        Text("Tartalomjegyzék generálása", maxLines = 1)
                    }
                }

                Button(
                    onClick = onAddNewPage,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Új oldal hozzáadása")
                }
            }
        }

        val pendingRename = renamingPage
        if (pendingRename != null) {
            val dialogFocusRequester = remember { FocusRequester() }
            LaunchedEffect(pendingRename.id) {
                dialogFocusRequester.requestFocus()
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.42f))
                    .onPreviewKeyEvent { keyEvent ->
                        if (keyEvent.type == KeyEventType.KeyDown && keyEvent.key == Key.Escape) {
                            renamingPage = null
                            true
                        } else {
                            false
                        }
                    }
                    .focusRequester(dialogFocusRequester)
                    .focusable()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { renamingPage = null }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier
                        .width(340.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {},
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 8.dp,
                    shadowElevation = 16.dp
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "${renamingPageIndexOneBased}. oldal elnevezése",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        OutlinedTextField(
                            value = renameDraft,
                            onValueChange = { renameDraft = it.take(64) },
                            singleLine = true,
                            label = { Text("Oldal neve (üresen hagyva sorszám)") },
                            placeholder = { Text("${renamingPageIndexOneBased}. oldal") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(onClick = { renamingPage = null }) {
                                Text("Mégse")
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    val cleaned = renameDraft.trim().takeIf { it.isNotEmpty() }
                                    onRenamePage(pendingRename.id, cleaned)
                                    localPages = localPages.map {
                                        if (it.id == pendingRename.id) it.copy(title = cleaned) else it
                                    }
                                    renamingPage = null
                                }
                            ) {
                                Text("Mentés")
                            }
                        }
                    }
                }
            }
        }

        val pendingDelete = pendingDeletePage
        if (pendingDelete != null && onDeletePage != null) {
            val (deleteEntity, deleteIdxOneBased) = pendingDelete
            val deleteTitle = deleteEntity.title?.trim()?.takeIf { it.isNotEmpty() }
                ?: "$deleteIdxOneBased. oldal"
            val deleteFocusRequester = remember { FocusRequester() }
            LaunchedEffect(deleteEntity.id) {
                deleteFocusRequester.requestFocus()
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.42f))
                    .onPreviewKeyEvent { keyEvent ->
                        if (keyEvent.type == KeyEventType.KeyDown && keyEvent.key == Key.Escape) {
                            pendingDeletePage = null
                            true
                        } else {
                            false
                        }
                    }
                    .focusRequester(deleteFocusRequester)
                    .focusable()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { pendingDeletePage = null }
                    )
                    .testTag("delete_page_confirm_backdrop"),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier
                        .width(340.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {},
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 8.dp,
                    shadowElevation = 16.dp
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Oldal törlése",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Biztosan törlöd a(z) „$deleteTitle” oldalt? Az oldalon lévő jegyzetek és beszúrt objektumok véglegesen törlődnek.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(onClick = { pendingDeletePage = null }) {
                                Text("Mégse")
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    pendingDeletePage = null
                                    localPages = localPages.filter { it.id != deleteEntity.id }
                                    onDeletePage(deleteEntity.id)
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError
                                ),
                                modifier = Modifier.testTag("confirm_delete_page_btn")
                            ) {
                                Text("Törlés")
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Left slide-out live 2D minimap & quick-jump navigator for [CanvasMode.INFINITE] notebooks.
 * Shows all strokes, objects, origin `(0, 0)`, latest ink location, and current viewport frame,
 * supports tap & drag navigation anywhere on the canvas, and closes via ESC or backdrop click.
 */
@Composable
fun InfiniteCanvasMinimapDrawerOverlay(
    canvasStateHolder: CanvasStateHolder,
    transformMatrix: CanvasTransformMatrix,
    viewportSize: IntSize,
    viewportTransformTick: Long,
    onNavigateToDocPoint: (DocPoint) -> Unit,
    onJumpToStart: () -> Unit,
    onJumpToLatest: () -> Unit,
    onFitAllContent: () -> Unit,
    onDismiss: () -> Unit
) {
    val surfacePalette = LocalStylusSurfacePalette.current
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    val allStrokes = remember(canvasStateHolder) { canvasStateHolder.allStrokesSorted() }
    val allObjects = remember(canvasStateHolder) { canvasStateHolder.allPageObjects() }
    val hasContent = allStrokes.isNotEmpty() || allObjects.isNotEmpty()
    val latestStrokeBounds = remember(allStrokes) {
        allStrokes.maxByOrNull { it.zIndex }?.bounds
    }

    // Decimate stroke vertices once on drawer open for smooth 60fps minimap rendering
    val decimatedPolylines = remember(allStrokes, surfacePalette.isOledDeepBlack) {
        allStrokes.mapNotNull { entry ->
            val pts = CanvasStateHolder.extractStylusPoints(entry.stroke)
            if (pts.isEmpty()) return@mapNotNull null
            val step = max(1, pts.size / 16)
            val sampled = ArrayList<DocPoint>(min(pts.size, 18))
            var idx = 0
            while (idx < pts.size) {
                sampled.add(DocPoint(pts[idx].xPt, pts[idx].yPt))
                idx += step
            }
            val lastPt = pts.last()
            val tail = DocPoint(lastPt.xPt, lastPt.yPt)
            if (sampled.lastOrNull() != tail) {
                sampled.add(tail)
            }
            sampled to Color(entry.stroke.brush.colorIntArgb)
        }
    }

    // Recompute live viewport & world bounds when pan/zoom changes
    viewportTransformTick
    val currentViewportDocRect = remember(viewportTransformTick, viewportSize) {
        if (viewportSize.width > 0 && viewportSize.height > 0) {
            transformMatrix.screenRectToDocRect(
                0f,
                0f,
                viewportSize.width.toFloat(),
                viewportSize.height.toFloat()
            )
        } else {
            null
        }
    }
    // World bounds are frozen to content + the viewport captured when the drawer opened.
    // Including the *live* viewport made the map rescale on every pan, so the frame appeared
    // stuck in place and the drag gesture restarted (pointerInput was keyed on worldBounds).
    val openingViewportDocRect = remember { currentViewportDocRect }
    val worldBounds = remember(allStrokes, allObjects) {
        InfiniteCanvasMinimapGeometry.computeWorldBounds(
            strokeBounds = allStrokes.map { it.bounds },
            objectBounds = allObjects.map { it.bounds },
            viewportDocRect = openingViewportDocRect
        )
    }

    var minimapCanvasSize by remember { mutableStateOf(IntSize.Zero) }
    val primaryColor = MaterialTheme.colorScheme.primary
    val borderColor = MaterialTheme.colorScheme.outlineVariant
    val isDarkSurface = surfacePalette.isOledDeepBlack ||
        MaterialTheme.colorScheme.surface.luminanceCompat() < 0.35f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(50f)
            .background(Color.Black.copy(alpha = 0.28f))
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type == KeyEventType.KeyDown && keyEvent.key == Key.Escape) {
                    onDismiss()
                    true
                } else {
                    false
                }
            }
            .focusRequester(focusRequester)
            .focusable()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .testTag("infinite_minimap_backdrop")
    ) {
        Surface(
            modifier = Modifier
                .width(280.dp)
                .fillMaxHeight()
                .align(Alignment.CenterStart)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {}
                .testTag("infinite_minimap_panel"),
            shape = RoundedCornerShape(topEnd = 18.dp, bottomEnd = 18.dp),
            color = surfacePalette.sidebarBackground,
            tonalElevation = 8.dp,
            shadowElevation = 14.dp,
            border = BorderStroke(
                width = 1.dp,
                color = if (isDarkSurface) {
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                }
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Végtelen vászon térkép",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${allStrokes.size} vonás · ${allObjects.size} objektum",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Bezárás",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Text(
                    text = "Koppints vagy húzz a térképen az ugráshoz:",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, borderColor, RoundedCornerShape(12.dp)),
                    shape = RoundedCornerShape(12.dp),
                    color = surfacePalette.pagePaperBackground
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clipToBounds()
                            .onSizeChanged { minimapCanvasSize = it }
                            .pointerInput(worldBounds, minimapCanvasSize) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    down.consume()
                                    val w = size.width.toFloat()
                                    val h = size.height.toFloat()
                                    if (w > 0f && h > 0f) {
                                        val firstDoc = InfiniteCanvasMinimapGeometry.minimapPxToDocPoint(
                                            touchXPx = down.position.x,
                                            touchYPx = down.position.y,
                                            mapWidthPx = w,
                                            mapHeightPx = h,
                                            worldBounds = worldBounds
                                        )
                                        onNavigateToDocPoint(firstDoc)
                                    }
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val ch = ev.changes.firstOrNull { it.id == down.id }
                                            ?: ev.changes.firstOrNull()
                                            ?: break
                                        if (!ch.pressed) {
                                            ch.consume()
                                            break
                                        }
                                        if (w > 0f && h > 0f) {
                                            val nextDoc = InfiniteCanvasMinimapGeometry.minimapPxToDocPoint(
                                                touchXPx = ch.position.x,
                                                touchYPx = ch.position.y,
                                                mapWidthPx = w,
                                                mapHeightPx = h,
                                                worldBounds = worldBounds
                                            )
                                            onNavigateToDocPoint(nextDoc)
                                        }
                                        ch.consume()
                                    }
                                }
                            }
                            .testTag("infinite_minimap_canvas")
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val mapping = InfiniteCanvasMinimapGeometry.computeMapping(
                                mapWidthPx = size.width,
                                mapHeightPx = size.height,
                                worldBounds = worldBounds
                            )
                            fun toPxX(docX: Float) = docX * mapping.scale + mapping.offsetX
                            fun toPxY(docY: Float) = docY * mapping.scale + mapping.offsetY

                            // Subtle origin marker (0, 0) & start sheet area hint
                            val ox = toPxX(0f)
                            val oy = toPxY(0f)
                            val originColor = if (isDarkSurface) {
                                Color(0xFF64748B).copy(alpha = 0.55f)
                            } else {
                                Color(0xFF94A3B8).copy(alpha = 0.55f)
                            }
                            drawLine(
                                color = originColor,
                                start = Offset(ox - 8f, oy),
                                end = Offset(ox + 8f, oy),
                                strokeWidth = 1.2f
                            )
                            drawLine(
                                color = originColor,
                                start = Offset(ox, oy - 8f),
                                end = Offset(ox, oy + 8f),
                                strokeWidth = 1.2f
                            )

                            // Objects on infinite canvas
                            for (obj in allObjects) {
                                val b = obj.bounds
                                val objColor = when (obj) {
                                    is PageObject.LatexObject -> Color(0xFF8B5CF6)
                                    is PageObject.TableObject -> Color(0xFF0EA5E9)
                                    is PageObject.CodeBlockObject -> Color(0xFF10B981)
                                    is PageObject.InkCalloutObject -> Color(0xFFF59E0B)
                                    else -> primaryColor
                                }
                                drawRect(
                                    color = objColor.copy(alpha = 0.18f),
                                    topLeft = Offset(toPxX(b.leftPt), toPxY(b.topPt)),
                                    size = Size(
                                        max(3f, b.widthPt * mapping.scale),
                                        max(3f, b.heightPt * mapping.scale)
                                    )
                                )
                                drawRect(
                                    color = objColor.copy(alpha = 0.72f),
                                    topLeft = Offset(toPxX(b.leftPt), toPxY(b.topPt)),
                                    size = Size(
                                        max(3f, b.widthPt * mapping.scale),
                                        max(3f, b.heightPt * mapping.scale)
                                    ),
                                    style = Stroke(width = 1f)
                                )
                            }

                            // Ink strokes overview
                            for ((poly, inkColor) in decimatedPolylines) {
                                val drawColor = if (isDarkSurface) {
                                    Color(0xFFE2E8F0)
                                } else {
                                    inkColor
                                }
                                if (poly.size == 1) {
                                    drawCircle(
                                        color = drawColor,
                                        radius = 1.4f,
                                        center = Offset(toPxX(poly[0].xPt), toPxY(poly[0].yPt))
                                    )
                                } else {
                                    val path = Path().apply {
                                        moveTo(toPxX(poly[0].xPt), toPxY(poly[0].yPt))
                                        for (i in 1 until poly.size) {
                                            lineTo(toPxX(poly[i].xPt), toPxY(poly[i].yPt))
                                        }
                                    }
                                    drawPath(
                                        path = path,
                                        color = drawColor.copy(alpha = 0.85f),
                                        style = Stroke(
                                            width = max(1.2f, 1.8f),
                                            cap = StrokeCap.Round,
                                            join = StrokeJoin.Round
                                        )
                                    )
                                }
                            }

                            // Latest ink dot indicator so the user sees where they last stopped writing
                            if (latestStrokeBounds != null) {
                                val lx = toPxX(latestStrokeBounds.centerXPt)
                                val ly = toPxY(latestStrokeBounds.centerYPt)
                                drawCircle(
                                    color = Color(0xFFF59E0B).copy(alpha = 0.35f),
                                    radius = 9f,
                                    center = Offset(lx, ly)
                                )
                                drawCircle(
                                    color = Color(0xFFF59E0B),
                                    radius = 4f,
                                    center = Offset(lx, ly)
                                )
                            }

                            // Live camera viewport frame
                            if (currentViewportDocRect != null) {
                                // Clamp to the map so the frame stays visible even when the camera
                                // wanders past the frozen world bounds.
                                val rawW = (currentViewportDocRect.widthPt * mapping.scale).coerceAtLeast(10f)
                                val rawH = (currentViewportDocRect.heightPt * mapping.scale).coerceAtLeast(10f)
                                val vw = rawW.coerceAtMost(size.width)
                                val vh = rawH.coerceAtMost(size.height)
                                val vx = toPxX(currentViewportDocRect.leftPt)
                                    .coerceIn(0f, (size.width - vw).coerceAtLeast(0f))
                                val vy = toPxY(currentViewportDocRect.topPt)
                                    .coerceIn(0f, (size.height - vh).coerceAtLeast(0f))
                                drawRect(
                                    color = primaryColor.copy(alpha = 0.14f),
                                    topLeft = Offset(vx, vy),
                                    size = Size(vw, vh)
                                )
                                drawRect(
                                    color = primaryColor,
                                    topLeft = Offset(vx, vy),
                                    size = Size(vw, vh),
                                    style = Stroke(width = 2.dp.toPx())
                                )
                            }
                        }
                    }
                }

                // Quick navigation bar: Start / Latest Stroke / Fit All Content
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilledTonalButton(
                        onClick = onJumpToStart,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .testTag("infinite_jump_start_btn")
                    ) {
                        Text(
                            text = "Elejére",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    FilledTonalButton(
                        onClick = onJumpToLatest,
                        enabled = hasContent,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .testTag("infinite_jump_latest_btn")
                    ) {
                        Text(
                            text = "Utolsó",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    FilledTonalButton(
                        onClick = onFitAllContent,
                        enabled = hasContent,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .testTag("infinite_fit_all_btn")
                    ) {
                        Text(
                            text = "Összes",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}
