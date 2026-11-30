package hu.bdev.stylusnote.ui.canvas

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import hu.bdev.stylusnote.core.math.HoverPeekTarget
import hu.bdev.stylusnote.domain.model.PersistedStrokeRecord
import kotlinx.coroutines.delay

/**
 * Floating "Varázslencse" (Focus Pen Pro Hover Peek) preview bubble.
 * Appears smoothly after a `180 ms` dwell over a collapsed [InkCalloutObject],
 * masked [ClozeTapeObject], or miniature [ImageObject], and disappears immediately when hovering stops.
 */
@Composable
fun HoverPeekBubbleOverlay(
    enabled: Boolean,
    isHovering: Boolean,
    target: HoverPeekTarget?,
    hoverScreenXPx: Float,
    hoverScreenYPx: Float,
    containerSizePx: IntSize,
    isOledMode: Boolean,
    clozeUnderlyingStrokesProvider: (HoverPeekTarget.ClozePeek) -> List<PersistedStrokeRecord>,
    modifier: Modifier = Modifier
) {
    if (!enabled || !isHovering || target == null) return

    var dwellSatisfied by remember { mutableStateOf(false) }
    LaunchedEffect(target.objectId) {
        dwellSatisfied = false
        delay(180L)
        dwellSatisfied = true
    }
    if (!dwellSatisfied) return

    var bubbleSizePx by remember { mutableStateOf(IntSize.Zero) }

    Box(modifier = modifier.fillMaxSize()) {
        Surface(
            modifier = Modifier
                .size(width = 280.dp, height = 210.dp)
                .onSizeChanged { bubbleSizePx = it }
                .offset {
                    computeClampedActionPillOffsetPx(
                        anchorLeftPx = hoverScreenXPx - (bubbleSizePx.width.takeIf { it > 0 } ?: 280) * 0.5f,
                        anchorTopPx = hoverScreenYPx - 24f,
                        anchorHeightPx = 32f,
                        pillWidthPx = bubbleSizePx.width.takeIf { it > 0 } ?: 280,
                        pillHeightPx = bubbleSizePx.height.takeIf { it > 0 } ?: 210,
                        viewportWidthPx = containerSizePx.width,
                        viewportHeightPx = containerSizePx.height,
                        marginPx = 16,
                        gapPx = 18
                    )
                }
                .testTag("hover_peek_bubble"),
            shape = RoundedCornerShape(16.dp),
            tonalElevation = 10.dp,
            shadowElevation = 12.dp,
            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
            color = if (isOledMode) Color(0xFF0F172A) else MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(10.dp)) {
                val headerLabel = when (target) {
                    is HoverPeekTarget.CalloutPeek -> target.callout.title
                    is HoverPeekTarget.ClozePeek -> target.clozeTape.label.ifBlank { "Kitakart tartalom" }
                    is HoverPeekTarget.ImagePeek -> "Kép előnézet"
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = headerLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    Text(
                        text = "Varázslencse",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(
                            if (isOledMode) Color(0xFF090D16) else Color(0xFFF8FAFC),
                            RoundedCornerShape(10.dp)
                        )
                ) {
                    when (target) {
                        is HoverPeekTarget.CalloutPeek -> {
                            MiniInkDrawingCanvas(
                                strokes = target.callout.strokes,
                                onStrokesChanged = {},
                                logicalWidthPt = target.callout.expandedWidthPt,
                                logicalHeightPt = target.callout.expandedHeightPt,
                                activeColorArgb = target.callout.badgeColorArgb,
                                isOledMode = isOledMode,
                                readOnly = true
                            )
                        }
                        is HoverPeekTarget.ClozePeek -> {
                            val strokes = remember(target.objectId) {
                                clozeUnderlyingStrokesProvider(target)
                            }
                            if (strokes.isEmpty()) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = target.clozeTape.label.ifBlank { "Rejtett zóna (üres)" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            } else {
                                val minX = target.clozeTape.bounds.leftPt
                                val minY = target.clozeTape.bounds.topPt
                                val normStrokes = remember(strokes, minX, minY) {
                                    strokes.map { s ->
                                        s.copy(
                                            samples = s.samples.map { pt ->
                                                pt.copy(xPt = pt.xPt - minX, yPt = pt.yPt - minY)
                                            }
                                        )
                                    }
                                }
                                MiniInkDrawingCanvas(
                                    strokes = normStrokes,
                                    onStrokesChanged = {},
                                    logicalWidthPt = target.clozeTape.bounds.widthPt.coerceAtLeast(40f),
                                    logicalHeightPt = target.clozeTape.bounds.heightPt.coerceAtLeast(24f),
                                    activeColorArgb = 0xFF1E293B.toInt(),
                                    isOledMode = isOledMode,
                                    readOnly = true
                                )
                            }
                        }
                        is HoverPeekTarget.ImagePeek -> {
                            val appFilesDir = LocalContext.current.filesDir
                            val relPath = target.image.imageAssetRelativePath
                            val bmp by produceState<Bitmap?>(
                                initialValue = CanvasImageBitmapStore.getCached(appFilesDir, relPath),
                                key1 = relPath
                            ) {
                                value = CanvasImageBitmapStore.getOrDecodeBitmap(appFilesDir, relPath, 800)
                            }
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp!!.asImageBitmap(),
                                    contentDescription = "Ábra előnézet",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize().padding(6.dp)
                                )
                            } else {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "Kép betöltése…",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
