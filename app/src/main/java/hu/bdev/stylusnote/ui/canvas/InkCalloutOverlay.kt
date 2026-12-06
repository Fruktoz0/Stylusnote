package hu.bdev.stylusnote.ui.canvas

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.withScale
import androidx.core.graphics.withTranslation
import hu.bdev.stylusnote.core.math.CanvasTransformMatrix
import hu.bdev.stylusnote.core.math.DocRect
import hu.bdev.stylusnote.domain.model.PageObject
import kotlin.math.hypot
import kotlin.math.roundToInt

data class CalloutOverlayItem(
    val pageId: String,
    val originXPt: Float,
    val originYPt: Float,
    val callout: PageObject.InkCalloutObject
)

/**
 * Renders interactive tap & drag targets for collapsed [PageObject.InkCalloutObject] margin badges
 * (including live dragged badge rendering across multi-page layouts) and, when one callout is
 * expanded, a floating multi-line handwritten ink editor card (closable via ESC or backdrop tap).
 */
@Composable
fun InkCalloutOverlay(
    callouts: List<PageObject.InkCalloutObject>,
    activeCalloutId: String?,
    pageOriginXPt: Float,
    pageOriginYPt: Float,
    transformMatrix: CanvasTransformMatrix,
    containerSizePx: IntSize,
    isOledMode: Boolean,
    onOpenCallout: (String) -> Unit,
    onCommitCallout: (before: PageObject.InkCalloutObject, after: PageObject.InkCalloutObject) -> Unit,
    onDeleteCallout: (String) -> Unit,
    onDismissEditor: () -> Unit,
    modifier: Modifier = Modifier,
    calloutItems: List<CalloutOverlayItem> = emptyList(),
    onDraggingCalloutChanged: (String?) -> Unit = {},
    onMoveCallout: ((sourcePageId: String, callout: PageObject.InkCalloutObject, deltaXPt: Float, deltaYPt: Float) -> Unit)? = null,
    onCommitCalloutInPage: ((pageId: String, before: PageObject.InkCalloutObject, after: PageObject.InkCalloutObject) -> Unit)? = null,
    onDeleteCalloutInPage: ((pageId: String, calloutId: String) -> Unit)? = null
) {
    val density = LocalDensity.current
    val resolvedItems = remember(calloutItems, callouts, pageOriginXPt, pageOriginYPt) {
        if (calloutItems.isNotEmpty()) {
            calloutItems
        } else {
            callouts.map { CalloutOverlayItem(pageId = "", originXPt = pageOriginXPt, originYPt = pageOriginYPt, callout = it) }
        }
    }
    val editingItem = resolvedItems.firstOrNull { it.callout.id == activeCalloutId }
    val latestOnDragChanged by rememberUpdatedState(onDraggingCalloutChanged)

    Box(modifier = modifier.fillMaxSize()) {
        for (item in resolvedItems) {
            val callout = item.callout
            val latestItem by rememberUpdatedState(item)
            val topLeft = transformMatrix.docToScreen(
                item.originXPt + callout.bounds.leftPt,
                item.originYPt + callout.bounds.topPt
            )
            val wDp = with(density) { (callout.bounds.widthPt * transformMatrix.scale).coerceAtLeast(20f).toDp() }
            val hDp = with(density) { (callout.bounds.heightPt * transformMatrix.scale).coerceAtLeast(20f).toDp() }
            var dragDeltaXPx by remember(callout.id, callout.bounds) { mutableFloatStateOf(0f) }
            var dragDeltaYPx by remember(callout.id, callout.bounds) { mutableFloatStateOf(0f) }
            var isDraggingBadge by remember(callout.id) { mutableStateOf(false) }

            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (topLeft.xPx + dragDeltaXPx).roundToInt(),
                            (topLeft.yPx + dragDeltaYPx).roundToInt()
                        )
                    }
                    .size(width = wDp, height = hDp)
                    .pointerInput(callout.id, transformMatrix.scale) {
                        val slop = viewConfiguration.touchSlop
                        awaitPointerEventScope {
                            while (true) {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                down.consume()
                                var totalDx = 0f
                                var totalDy = 0f
                                var movedPastSlop = false
                                var prevPos = down.position
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: ev.changes.firstOrNull() ?: break
                                    if (!ch.pressed) {
                                        ch.consume()
                                        break
                                    }
                                    val d = ch.position - prevPos
                                    prevPos = ch.position
                                    totalDx += d.x
                                    totalDy += d.y
                                    if (!movedPastSlop && hypot(totalDx.toDouble(), totalDy.toDouble()) > slop) {
                                        movedPastSlop = true
                                        isDraggingBadge = true
                                        latestOnDragChanged(latestItem.callout.id)
                                    }
                                    if (movedPastSlop) {
                                        dragDeltaXPx = totalDx
                                        dragDeltaYPx = totalDy
                                    }
                                    ch.consume()
                                }
                                if (movedPastSlop) {
                                    val curScale = transformMatrix.scale.coerceAtLeast(0.1f)
                                    val dxPt = totalDx / curScale
                                    val dyPt = totalDy / curScale
                                    val cur = latestItem
                                    dragDeltaXPx = 0f
                                    dragDeltaYPx = 0f
                                    isDraggingBadge = false
                                    latestOnDragChanged(null)
                                    if (onMoveCallout != null) {
                                        onMoveCallout(cur.pageId, cur.callout, dxPt, dyPt)
                                    } else {
                                        val nextBounds = DocRect(
                                            leftPt = cur.callout.bounds.leftPt + dxPt,
                                            topPt = cur.callout.bounds.topPt + dyPt,
                                            rightPt = cur.callout.bounds.rightPt + dxPt,
                                            bottomPt = cur.callout.bounds.bottomPt + dyPt
                                        )
                                        onCommitCallout(cur.callout, cur.callout.copy(bounds = nextBounds))
                                    }
                                } else {
                                    dragDeltaXPx = 0f
                                    dragDeltaYPx = 0f
                                    isDraggingBadge = false
                                    latestOnDragChanged(null)
                                    onOpenCallout(latestItem.callout.id)
                                }
                            }
                        }
                    }
                    .testTag("callout_badge_${callout.id}")
            ) {
                if (isDraggingBadge) {
                    val curScale = transformMatrix.scale.coerceAtLeast(0.1f)
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val nc = drawContext.canvas.nativeCanvas
                        nc.withScale(curScale, curScale) {
                            nc.withTranslation(-callout.bounds.leftPt, -callout.bounds.topPt) {
                                InkCalloutCanvasRenderer.drawBadge(
                                    canvas = nc,
                                    obj = callout,
                                    isOledMode = isOledMode
                                )
                            }
                        }
                    }
                }
            }
        }

        if (editingItem != null) {
            InkCalloutEditorDialogPanel(
                callout = editingItem.callout,
                isOledMode = isOledMode,
                onSaveAndClose = { updated ->
                    if (updated != editingItem.callout) {
                        if (onCommitCalloutInPage != null && editingItem.pageId.isNotEmpty()) {
                            onCommitCalloutInPage(editingItem.pageId, editingItem.callout, updated)
                        } else {
                            onCommitCallout(editingItem.callout, updated)
                        }
                    }
                    onDismissEditor()
                },
                onDelete = {
                    if (onDeleteCalloutInPage != null && editingItem.pageId.isNotEmpty()) {
                        onDeleteCalloutInPage(editingItem.pageId, editingItem.callout.id)
                    } else {
                        onDeleteCallout(editingItem.callout.id)
                    }
                    onDismissEditor()
                }
            )
        }
    }
}

@Composable
private fun InkCalloutEditorDialogPanel(
    callout: PageObject.InkCalloutObject,
    isOledMode: Boolean,
    onSaveAndClose: (PageObject.InkCalloutObject) -> Unit,
    onDelete: () -> Unit
) {
    var draftTitle by remember(callout.id) { mutableStateOf(callout.title) }
    var draftStrokes by remember(callout.id) { mutableStateOf(callout.strokes) }
    var activeInkColorArgb by remember(callout.id) {
        mutableIntStateOf(PageObject.InkCalloutObject.resolveVibrantBadgeColor(callout.badgeColorArgb))
    }
    var activeBadgeStyle by remember(callout.id) { mutableStateOf(callout.badgeStyle) }
    var isEraserMode by remember(callout.id) { mutableStateOf(false) }

    val buildUpdated = {
        callout.copy(
            title = draftTitle.trim().ifEmpty { "Megjegyzés" },
            badgeColorArgb = activeInkColorArgb,
            badgeStyle = activeBadgeStyle,
            strokes = draftStrokes
        )
    }

    val palette = listOf(
        0xFFF59E0B.toInt(),
        0xFF0EA5E9.toInt(),
        0xFF10B981.toInt(),
        0xFFF43F5E.toInt(),
        0xFF8B5CF6.toInt()
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.28f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onSaveAndClose(buildUpdated()) }
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && ev.key == Key.Escape) {
                    onSaveAndClose(buildUpdated())
                    true
                } else {
                    false
                }
            }
            .testTag("callout_editor_backdrop"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .size(width = 430.dp, height = 390.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {}
                .testTag("callout_editor_panel"),
            shape = RoundedCornerShape(18.dp),
            tonalElevation = 8.dp,
            shadowElevation = 12.dp,
            border = BorderStroke(1.5.dp, Color(activeInkColorArgb).copy(alpha = 0.45f)),
            color = if (isOledMode) Color(0xFF0F172A) else MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BasicTextField(
                        value = draftTitle,
                        onValueChange = { draftTitle = it.take(48) },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.weight(1f)
                    )
                    palette.forEach { swatchArgb ->
                        val selected = !isEraserMode && activeInkColorArgb == swatchArgb
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(Color(swatchArgb))
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface else Color.White.copy(alpha = 0.6f),
                                    shape = CircleShape
                                )
                                .clickable {
                                    isEraserMode = false
                                    activeInkColorArgb = swatchArgb
                                }
                        )
                    }
                    FilledTonalButton(
                        onClick = { isEraserMode = !isEraserMode },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Icon(
                            imageVector = if (isEraserMode) Icons.Filled.Edit else Icons.Filled.AutoFixHigh,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (isEraserMode) "Toll" else "Radír", style = MaterialTheme.typography.labelSmall)
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(30.dp)) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = "Megjegyzés törlése",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = { onSaveAndClose(buildUpdated()) },
                        modifier = Modifier.size(30.dp).testTag("callout_editor_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Bezárás (ESC)",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // Badge style selector row directly in callout editor
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PageObject.CalloutBadgeStyle.entries.forEach { styleOption ->
                        val selected = activeBadgeStyle == styleOption
                        Surface(
                            onClick = { activeBadgeStyle = styleOption },
                            shape = RoundedCornerShape(8.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            },
                            border = BorderStroke(
                                width = if (selected) 1.5.dp else 0.75.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = styleOption.labelHu,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                Surface(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = if (isOledMode) Color(0xFF090D16) else Color(0xFFFAFAFC),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                ) {
                    val noteInkArgb = if (activeInkColorArgb == 0xFFF59E0B.toInt() && !isOledMode) {
                        0xFFB45309.toInt()
                    } else {
                        activeInkColorArgb
                    }
                    MiniInkDrawingCanvas(
                        strokes = draftStrokes,
                        onStrokesChanged = { draftStrokes = it },
                        logicalWidthPt = callout.expandedWidthPt,
                        logicalHeightPt = callout.expandedHeightPt,
                        activeColorArgb = noteInkArgb,
                        strokeSizePt = 1.6f,
                        isEraserMode = isEraserMode,
                        isOledMode = isOledMode,
                        allowTouchDrawing = true
                    )
                }
            }
        }
    }
}
