package hu.bdev.stylusnote.ui.canvas

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import hu.bdev.stylusnote.domain.model.PersistedStrokeRecord
import kotlin.math.roundToInt

/**
 * Right-edge pull-out temporary Scratchpad drawer (`Piszkozat` fiók).
 * Palm-safe: when closed, only the compact vertically-movable right-edge pill receives touch.
 * Can be toggled visible/hidden from `FloatingToolDock` (`dock_scratchpad_button`).
 */
@Composable
fun ScratchpadDrawerOverlay(
    isOpen: Boolean,
    strokes: List<PersistedStrokeRecord>,
    isOledMode: Boolean,
    onStrokesChanged: (List<PersistedStrokeRecord>) -> Unit,
    onOpenChange: (Boolean) -> Unit,
    onTransferToPage: (List<PersistedStrokeRecord>) -> Unit,
    isTabVisible: Boolean = true,
    yFraction: Float = 0.5f,
    viewportHeightPx: Int = 0,
    onUpdateYFraction: (Float) -> Unit = {},
    defaultPenColorArgb: Int = 0xFF1E293B.toInt(),
    defaultPenSizePt: Float = 2.0f,
    modifier: Modifier = Modifier
) {
    var activeColorArgb by remember { mutableIntStateOf(defaultPenColorArgb) }
    var isEraserMode by remember { mutableStateOf(false) }

    LaunchedEffect(defaultPenColorArgb) {
        activeColorArgb = defaultPenColorArgb
    }

    val logicalW = 360f
    val logicalH = 480f
    val palette = remember(defaultPenColorArgb) {
        buildList {
            add(defaultPenColorArgb)
            for (c in listOf(0xFF1E293B.toInt(), 0xFF2563EB.toInt(), 0xFFDC2626.toInt())) {
                if (c !in this) add(c)
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Right-edge compact pull tab (visible when enabled and drawer is closed; vertically draggable)
        if (isTabVisible && !isOpen) {
            var tabHeightPx by remember { mutableIntStateOf(0) }
            var isDraggingTab by remember { mutableStateOf(false) }
            var dragDeltaY by remember { mutableFloatStateOf(0f) }

            val edgeMarginPx = 64f
            val maxOffsetPx = (viewportHeightPx - tabHeightPx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
            val availRangePx = (maxOffsetPx - edgeMarginPx).coerceAtLeast(1f)
            val desiredOffsetY = if (viewportHeightPx > 0) {
                (edgeMarginPx + yFraction.coerceIn(0f, 1f) * availRangePx + if (isDraggingTab) dragDeltaY else 0f)
                    .coerceIn(edgeMarginPx, maxOffsetPx)
            } else {
                edgeMarginPx
            }

            Surface(
                onClick = { if (!isDraggingTab) onOpenChange(true) },
                modifier = Modifier
                    .align(if (viewportHeightPx > 0) Alignment.TopEnd else Alignment.CenterEnd)
                    .then(
                        if (viewportHeightPx > 0) {
                            Modifier.offset { IntOffset(0, desiredOffsetY.roundToInt()) }
                        } else {
                            Modifier
                        }
                    )
                    .padding(end = 2.dp)
                    .onSizeChanged { tabHeightPx = it.height }
                    .pointerInput(yFraction, viewportHeightPx, tabHeightPx) {
                        detectVerticalDragGestures(
                            onDragStart = {
                                isDraggingTab = true
                                dragDeltaY = 0f
                            },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                dragDeltaY += dragAmount
                            },
                            onDragCancel = {
                                isDraggingTab = false
                                dragDeltaY = 0f
                            },
                            onDragEnd = {
                                val droppedY = (edgeMarginPx + yFraction.coerceIn(0f, 1f) * availRangePx + dragDeltaY)
                                    .coerceIn(edgeMarginPx, maxOffsetPx)
                                val nextFraction = ((droppedY - edgeMarginPx) / availRangePx).coerceIn(0.08f, 0.92f)
                                isDraggingTab = false
                                dragDeltaY = 0f
                                onUpdateYFraction(nextFraction)
                            }
                        )
                    }
                    .testTag("scratchpad_pull_tab"),
                shape = RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp),
                tonalElevation = if (isDraggingTab) 8.dp else 4.dp,
                shadowElevation = if (isDraggingTab) 10.dp else 4.dp,
                border = BorderStroke(
                    width = if (isDraggingTab) 1.5.dp else 0.dp,
                    color = if (isDraggingTab) MaterialTheme.colorScheme.primary else Color.Transparent
                ),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.92f)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = "Piszkozat fiók megnyitása",
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    if (strokes.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }
            }
        }

        // Backdrop scrim + floating right drawer when open
        if (isOpen) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.22f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onOpenChange(false) }
                    .onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown && ev.key == Key.Escape) {
                            onOpenChange(false)
                            true
                        } else {
                            false
                        }
                    }
                    .testTag("scratchpad_drawer_backdrop")
            )
        }

        AnimatedVisibility(
            visible = isOpen,
            enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
            exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 12.dp, top = 54.dp, bottom = 20.dp)
        ) {
            Surface(
                modifier = Modifier
                    .width(380.dp)
                    .fillMaxHeight()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {}
                    .testTag("scratchpad_drawer_panel"),
                shape = RoundedCornerShape(18.dp),
                tonalElevation = 8.dp,
                shadowElevation = 12.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                color = if (isOledMode) Color(0xFF0F172A) else MaterialTheme.colorScheme.surface
            ) {
                Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Piszkozat",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Ideiglenes számolópapír",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            palette.forEach { swatchArgb ->
                                val selected = !isEraserMode && activeColorArgb == swatchArgb
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(Color(swatchArgb))
                                        .border(
                                            width = if (selected) 2.5.dp else 1.dp,
                                            color = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.5f),
                                            shape = CircleShape
                                        )
                                        .clickable {
                                            isEraserMode = false
                                            activeColorArgb = swatchArgb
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
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            IconButton(
                                onClick = { onOpenChange(false) },
                                modifier = Modifier.size(28.dp).testTag("scratchpad_close_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Bezárás (ESC)",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                    Surface(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = if (isOledMode) Color(0xFF090D16) else Color(0xFFFEFDF8),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    ) {
                        MiniInkDrawingCanvas(
                            strokes = strokes,
                            onStrokesChanged = onStrokesChanged,
                            logicalWidthPt = logicalW,
                            logicalHeightPt = logicalH,
                            activeColorArgb = activeColorArgb,
                            strokeSizePt = defaultPenSizePt.coerceIn(0.4f, 12f),
                            isEraserMode = isEraserMode,
                            isOledMode = isOledMode,
                            allowTouchDrawing = true
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { onStrokesChanged(emptyList()) },
                            enabled = strokes.isNotEmpty(),
                            modifier = Modifier.weight(1f).testTag("scratchpad_clear_button")
                        ) {
                            Icon(Icons.Filled.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Törlés", maxLines = 1)
                        }
                        FilledTonalButton(
                            onClick = {
                                if (strokes.isNotEmpty()) {
                                    onTransferToPage(strokes)
                                    onOpenChange(false)
                                }
                            },
                            enabled = strokes.isNotEmpty(),
                            modifier = Modifier.weight(1.3f).testTag("scratchpad_transfer_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.NoteAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Átemelés a lapra", maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
