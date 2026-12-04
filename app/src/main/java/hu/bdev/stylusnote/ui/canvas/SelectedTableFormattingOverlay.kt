package hu.bdev.stylusnote.ui.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.TableRows
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import hu.bdev.stylusnote.core.math.CanvasTransformMatrix
import hu.bdev.stylusnote.core.math.ScreenPoint
import hu.bdev.stylusnote.domain.model.PageObject
import hu.bdev.stylusnote.domain.repository.CanvasStateHolder
import kotlin.math.roundToInt

/**
 * Post-placement interactive formatting overlay for a selected [PageObject.TableObject]:
 * draws draggable row/column boundary handles + live dashed guide line and a viewport-clamped
 * action bar (`+ Sor`, `- Sor`, `+ Oszlop`, `- Oszlop`, `Fejléc`, `Törlés`, `Kész`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SelectedTableFormattingOverlay(
    table: PageObject.TableObject,
    pageOriginXPt: Float,
    pageOriginYPt: Float,
    transformMatrix: CanvasTransformMatrix,
    containerSizePx: IntSize,
    onResizeDivider: (tableId: String, isColumnDivider: Boolean, dividerIndex: Int, newSizePt: Float) -> Unit,
    onMutateStructure: (tableId: String, mutation: CanvasStateHolder.TableStructureMutation) -> Unit,
    onDeleteTable: (tableId: String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onSwitchToMoveMode: ((tableId: String) -> Unit)? = null
) {
    val density = LocalDensity.current
    val xsPt = remember(table) { table.colBoundaryXPts() }
    val ysPt = remember(table) { table.rowBoundaryYPts() }
    val colWidths = remember(table) { table.resolvedColWidthsPt() }
    val rowHeights = remember(table) { table.resolvedRowHeightsPt() }

    val topLeftPx = transformMatrix.docToScreen(
        pageOriginXPt + table.bounds.leftPt,
        pageOriginYPt + table.bounds.topPt
    )
    val bottomRightPx = transformMatrix.docToScreen(
        pageOriginXPt + table.bounds.rightPt,
        pageOriginYPt + table.bounds.bottomPt
    )

    var previewIsColumn by remember(table.id) { mutableStateOf<Boolean?>(null) }
    var previewCoordPx by remember(table.id) { mutableFloatStateOf(0f) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && ev.key == Key.Escape) {
                    onDismiss()
                    true
                } else {
                    false
                }
            }
    ) {
        // Dashed selection outline + active divider drag guide
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(
                color = Color(0xFF2563EB),
                topLeft = Offset(topLeftPx.xPx, topLeftPx.yPx),
                size = androidx.compose.ui.geometry.Size(
                    (bottomRightPx.xPx - topLeftPx.xPx).coerceAtLeast(2f),
                    (bottomRightPx.yPx - topLeftPx.yPx).coerceAtLeast(2f)
                ),
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = 2.5f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f)
                )
            )
            previewIsColumn?.let { isCol ->
                if (isCol) {
                    drawLine(
                        color = Color(0xFF0EA5E9),
                        start = Offset(previewCoordPx, topLeftPx.yPx - 10f),
                        end = Offset(previewCoordPx, bottomRightPx.yPx + 10f),
                        strokeWidth = 3f
                    )
                } else {
                    drawLine(
                        color = Color(0xFF0EA5E9),
                        start = Offset(topLeftPx.xPx - 10f, previewCoordPx),
                        end = Offset(bottomRightPx.xPx + 10f, previewCoordPx),
                        strokeWidth = 3f
                    )
                }
            }
        }

        val handleRadiusPx = with(density) { 10.dp.toPx() }
        // Column divider handles along top edge of each column boundary
        for (c in 0 until table.columns) {
            val boundaryXPt = xsPt[c + 1]
            val handleScreen = transformMatrix.docToScreen(
                pageOriginXPt + boundaryXPt,
                pageOriginYPt + table.bounds.topPt
            )
            var dragDeltaXPx by remember(table.id, c, table.bounds, colWidths) { mutableFloatStateOf(0f) }
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (handleScreen.xPx + dragDeltaXPx - handleRadiusPx).roundToInt(),
                            (handleScreen.yPx - handleRadiusPx).roundToInt()
                        )
                    }
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF2563EB))
                    .border(2.dp, Color.White, CircleShape)
                    .testTag("table_col_handle_$c")
                    .pointerInput(table.id, c, colWidths[c], transformMatrix.scale) {
                        detectDragGestures(
                            onDragStart = {
                                dragDeltaXPx = 0f
                                previewIsColumn = true
                                previewCoordPx = handleScreen.xPx
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                dragDeltaXPx += dragAmount.x
                                previewIsColumn = true
                                previewCoordPx = handleScreen.xPx + dragDeltaXPx
                            },
                            onDragEnd = {
                                val deltaPt = dragDeltaXPx / transformMatrix.scale.coerceAtLeast(0.1f)
                                val targetWidthPt = (colWidths[c] + deltaPt).coerceAtLeast(24f)
                                dragDeltaXPx = 0f
                                previewIsColumn = null
                                onResizeDivider(table.id, true, c, targetWidthPt)
                            },
                            onDragCancel = {
                                dragDeltaXPx = 0f
                                previewIsColumn = null
                            }
                        )
                    }
            )
        }

        // Row divider handles along left edge of each row boundary
        for (r in 0 until table.rows) {
            val boundaryYPt = ysPt[r + 1]
            val handleScreen = transformMatrix.docToScreen(
                pageOriginXPt + table.bounds.leftPt,
                pageOriginYPt + boundaryYPt
            )
            var dragDeltaYPx by remember(table.id, r, table.bounds, rowHeights) { mutableFloatStateOf(0f) }
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (handleScreen.xPx - handleRadiusPx).roundToInt(),
                            (handleScreen.yPx + dragDeltaYPx - handleRadiusPx).roundToInt()
                        )
                    }
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF0284C7))
                    .border(2.dp, Color.White, CircleShape)
                    .testTag("table_row_handle_$r")
                    .pointerInput(table.id, r, rowHeights[r], transformMatrix.scale) {
                        detectDragGestures(
                            onDragStart = {
                                dragDeltaYPx = 0f
                                previewIsColumn = false
                                previewCoordPx = handleScreen.yPx
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                dragDeltaYPx += dragAmount.y
                                previewIsColumn = false
                                previewCoordPx = handleScreen.yPx + dragDeltaYPx
                            },
                            onDragEnd = {
                                val deltaPt = dragDeltaYPx / transformMatrix.scale.coerceAtLeast(0.1f)
                                val targetHeightPt = (rowHeights[r] + deltaPt).coerceAtLeast(18f)
                                dragDeltaYPx = 0f
                                previewIsColumn = null
                                onResizeDivider(table.id, false, r, targetHeightPt)
                            },
                            onDragCancel = {
                                dragDeltaYPx = 0f
                                previewIsColumn = null
                            }
                        )
                    }
            )
        }

        // Viewport-clamped table structure pill
        var pillSizePx by remember { mutableStateOf(IntSize.Zero) }
        val tableHeightPx = (bottomRightPx.yPx - topLeftPx.yPx).coerceAtLeast(24f)
        val pillBtnPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
        Surface(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .onSizeChanged { pillSizePx = it }
                .offset {
                    computeClampedActionPillOffsetPx(
                        anchorLeftPx = topLeftPx.xPx,
                        anchorTopPx = topLeftPx.yPx,
                        anchorHeightPx = tableHeightPx,
                        pillWidthPx = pillSizePx.width.takeIf { it > 0 } ?: 380,
                        pillHeightPx = pillSizePx.height.takeIf { it > 0 } ?: 60,
                        viewportWidthPx = containerSizePx.width,
                        viewportHeightPx = containerSizePx.height
                    )
                }
                .testTag("table_formatting_action_pill"),
            shape = RoundedCornerShape(14.dp),
            tonalElevation = 6.dp,
            shadowElevation = 6.dp,
            color = MaterialTheme.colorScheme.surface
        ) {
            FlowRow(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FilledTonalButton(
                    onClick = { onMutateStructure(table.id, CanvasStateHolder.TableStructureMutation.ADD_ROW) },
                    enabled = table.rows < PageObject.TableObject.MAX_ROWS,
                    contentPadding = pillBtnPadding,
                    modifier = Modifier.testTag("table_add_row_button")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("Sor", style = MaterialTheme.typography.labelMedium)
                }
                FilledTonalButton(
                    onClick = { onMutateStructure(table.id, CanvasStateHolder.TableStructureMutation.REMOVE_ROW) },
                    enabled = table.rows > PageObject.TableObject.MIN_ROWS,
                    contentPadding = pillBtnPadding,
                    modifier = Modifier.testTag("table_remove_row_button")
                ) {
                    Icon(Icons.Filled.Remove, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("Sor", style = MaterialTheme.typography.labelMedium)
                }
                FilledTonalButton(
                    onClick = { onMutateStructure(table.id, CanvasStateHolder.TableStructureMutation.ADD_COL) },
                    enabled = table.columns < PageObject.TableObject.MAX_COLS,
                    contentPadding = pillBtnPadding,
                    modifier = Modifier.testTag("table_add_col_button")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("Oszlop", style = MaterialTheme.typography.labelMedium)
                }
                FilledTonalButton(
                    onClick = { onMutateStructure(table.id, CanvasStateHolder.TableStructureMutation.REMOVE_COL) },
                    enabled = table.columns > PageObject.TableObject.MIN_COLS,
                    contentPadding = pillBtnPadding,
                    modifier = Modifier.testTag("table_remove_col_button")
                ) {
                    Icon(Icons.Filled.Remove, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("Oszlop", style = MaterialTheme.typography.labelMedium)
                }
                FilledTonalButton(
                    onClick = { onMutateStructure(table.id, CanvasStateHolder.TableStructureMutation.TOGGLE_HEADER) },
                    contentPadding = pillBtnPadding,
                    modifier = Modifier.testTag("table_toggle_header_button")
                ) {
                    Icon(Icons.Filled.TableRows, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(3.dp))
                    Text(if (table.hasHeaderRow) "Fejléc ✓" else "Fejléc", style = MaterialTheme.typography.labelMedium)
                }
                if (onSwitchToMoveMode != null) {
                    FilledTonalButton(
                        onClick = { onSwitchToMoveMode(table.id) },
                        contentPadding = pillBtnPadding,
                        modifier = Modifier.testTag("table_move_mode_button")
                    ) {
                        Icon(Icons.Filled.OpenWith, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("Mozgatás", style = MaterialTheme.typography.labelMedium)
                    }
                }
                FilledTonalButton(
                    onClick = { onDeleteTable(table.id) },
                    colors = ButtonDefaults.filledTonalButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    contentPadding = pillBtnPadding,
                    modifier = Modifier.testTag("table_delete_button")
                ) {
                    Icon(Icons.Filled.DeleteOutline, contentDescription = "Táblázat törlése", modifier = Modifier.size(16.dp))
                }
                FilledTonalButton(
                    onClick = onDismiss,
                    contentPadding = pillBtnPadding,
                    modifier = Modifier.testTag("table_done_button")
                ) {
                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("Kész", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
