package hu.bdev.stylusnote.core.math

import hu.bdev.stylusnote.domain.model.GeometricShapeType
import hu.bdev.stylusnote.domain.model.PageObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Geometric barrier segment input for [RegionFillEngine] (handwritten strokes, vector shapes,
 * and table grid borders).
 */
data class FillBarrierPolyline(
    val points: List<DocPoint>,
    val strokeWidthPt: Float = 2.0f,
    val isClosed: Boolean = false
)

sealed interface RegionFillOutcome {
    data class Filled(
        val outerContour: List<DocPoint>,
        val holeContours: List<List<DocPoint>>,
        val bounds: DocRect,
        val closedGapPt: Float
    ) : RegionFillOutcome

    data object NoEnclosingBoundary : RegionFillOutcome
}

/**
 * Pure-Kotlin smart gap-closing flood-fill & vector contour extraction engine.
 *
 * Designed so both strictly closed contours and imperfectly closed hand-drawn shapes (e.g. a square
 * with a `10..40 pt` open corner) fill cleanly, while small interior enclosed letter loops (`'o'`,
 * `'a'`, `'e'`, `'8'`) and handwritten text islands inside the filled shape are absorbed so text
 * background remains uniform and legible.
 */
object RegionFillEngine {

    private const val MAX_GRID_DIM: Int = 460
    private const val MIN_FILL_AREA_PT2: Float = 20f
    private const val MIN_PRESERVED_HOLE_AREA_PT2: Float = 260f
    private const val MIN_HOLE_RATIO_OF_OUTER: Float = 0.08f
    private const val RDP_SIMPLIFY_EPSILON_PT: Float = 1.1f

    private data class EndpointSample(
        val polyIdx: Int,
        val isStart: Boolean,
        val pt: DocPoint
    )

    private data class GridEdge(
        val x0: Int,
        val y0: Int,
        val x1: Int,
        val y1: Int,
        var visited: Boolean = false
    )

    private data class PassConfig(
        val bridgeMaxPt: Float,
        val dilateRadiusCells: Int
    )

    private val progressivePasses = listOf(
        PassConfig(bridgeMaxPt = 0f, dilateRadiusCells = 0),
        PassConfig(bridgeMaxPt = 18f, dilateRadiusCells = 0),
        PassConfig(bridgeMaxPt = 34f, dilateRadiusCells = 0),
        PassConfig(bridgeMaxPt = 34f, dilateRadiusCells = 3),
        PassConfig(bridgeMaxPt = 48f, dilateRadiusCells = 6)
    )

    /**
     * Converts layer-2b/5 [PageObject] boundaries (tables & geometric shapes) into polyline barriers.
     */
    fun buildBarriersFromPageObjects(objects: Collection<PageObject>): List<FillBarrierPolyline> {
        if (objects.isEmpty()) return emptyList()
        val out = ArrayList<FillBarrierPolyline>()
        for (obj in objects) {
            when (obj) {
                is PageObject.TableObject -> {
                    val colXs = obj.colBoundaryXPts()
                    val rowYs = obj.rowBoundaryYPts()
                    val w = obj.borderStrokeWidthPt.coerceAtLeast(1.6f)
                    val topY = rowYs.first()
                    val bottomY = rowYs.last()
                    val leftX = colXs.first()
                    val rightX = colXs.last()
                    for (x in colXs) {
                        out.add(FillBarrierPolyline(listOf(DocPoint(x, topY), DocPoint(x, bottomY)), w, isClosed = false))
                    }
                    for (y in rowYs) {
                        out.add(FillBarrierPolyline(listOf(DocPoint(leftX, y), DocPoint(rightX, y)), w, isClosed = false))
                    }
                }
                is PageObject.GeometricShapeObject -> {
                    val poly = buildGeometricShapeBarrier(obj)
                    if (poly != null) out.add(poly)
                }
                else -> Unit
            }
        }
        return out
    }

    private fun buildGeometricShapeBarrier(obj: PageObject.GeometricShapeObject): FillBarrierPolyline? {
        val b = obj.bounds
        val l = b.leftPt
        val t = b.topPt
        val r = b.rightPt
        val bt = b.bottomPt
        val cx = b.centerXPt
        val cy = b.centerYPt
        val w = b.widthPt
        val h = b.heightPt
        val rawPts: List<DocPoint> = when (obj.shapeType) {
            GeometricShapeType.LINE,
            GeometricShapeType.ARROW,
            GeometricShapeType.DOUBLE_ARROW -> {
                return FillBarrierPolyline(
                    points = rotatePoints(listOf(DocPoint(l, cy), DocPoint(r, cy)), cx, cy, obj.rotationRadians),
                    strokeWidthPt = obj.strokeWidthPt.coerceAtLeast(1.8f),
                    isClosed = false
                )
            }
            GeometricShapeType.RECTANGLE,
            GeometricShapeType.ROUNDED_RECTANGLE -> listOf(
                DocPoint(l, t), DocPoint(r, t), DocPoint(r, bt), DocPoint(l, bt), DocPoint(l, t)
            )
            GeometricShapeType.CIRCLE,
            GeometricShapeType.ELLIPSE -> {
                val rx = w * 0.5f
                val ry = h * 0.5f
                List(49) { idx ->
                    val ang = (2.0 * PI * (idx % 48) / 48.0).toFloat()
                    DocPoint(cx + rx * cos(ang), cy + ry * sin(ang))
                }
            }
            GeometricShapeType.TRIANGLE -> listOf(
                DocPoint(cx, t), DocPoint(r, bt), DocPoint(l, bt), DocPoint(cx, t)
            )
            GeometricShapeType.RIGHT_TRIANGLE -> listOf(
                DocPoint(l, t), DocPoint(r, bt), DocPoint(l, bt), DocPoint(l, t)
            )
            GeometricShapeType.DIAMOND -> listOf(
                DocPoint(cx, t), DocPoint(r, cy), DocPoint(cx, bt), DocPoint(l, cy), DocPoint(cx, t)
            )
            GeometricShapeType.PARALLELOGRAM -> {
                val skew = w * 0.22f
                listOf(DocPoint(l + skew, t), DocPoint(r, t), DocPoint(r - skew, bt), DocPoint(l, bt), DocPoint(l + skew, t))
            }
            GeometricShapeType.TRAPEZOID -> {
                val inset = w * 0.2f
                listOf(DocPoint(l + inset, t), DocPoint(r - inset, t), DocPoint(r, bt), DocPoint(l, bt), DocPoint(l + inset, t))
            }
            GeometricShapeType.PENTAGON,
            GeometricShapeType.HEXAGON,
            GeometricShapeType.OCTAGON -> {
                val sides = when (obj.shapeType) {
                    GeometricShapeType.PENTAGON -> 5
                    GeometricShapeType.HEXAGON -> 6
                    else -> 8
                }
                val rx = w * 0.5f
                val ry = h * 0.5f
                val startAng = (-PI * 0.5).toFloat()
                List(sides + 1) { idx ->
                    val ang = startAng + (2.0 * PI * (idx % sides) / sides).toFloat()
                    DocPoint(cx + rx * cos(ang), cy + ry * sin(ang))
                }
            }
            else -> listOf(DocPoint(l, t), DocPoint(r, t), DocPoint(r, bt), DocPoint(l, bt), DocPoint(l, t))
        }
        return FillBarrierPolyline(
            points = rotatePoints(rawPts, cx, cy, obj.rotationRadians),
            strokeWidthPt = obj.strokeWidthPt.coerceAtLeast(1.8f),
            isClosed = true
        )
    }

    private fun rotatePoints(
        pts: List<DocPoint>,
        cx: Float,
        cy: Float,
        rotRad: Float
    ): List<DocPoint> {
        if (abs(rotRad) < 1e-5f) return pts
        val c = cos(rotRad)
        val s = sin(rotRad)
        return pts.map { p ->
            val dx = p.xPt - cx
            val dy = p.yPt - cy
            DocPoint(cx + dx * c - dy * s, cy + dx * s + dy * c)
        }
    }

    /**
     * Attempts to fill the enclosed (or near-closed) boundary surrounding [tapPt] inside
     * [searchWindow].
     */
    fun computeFillRegion(
        tapPt: DocPoint,
        barriers: List<FillBarrierPolyline>,
        searchWindow: DocRect,
        maxAreaPt2: Float = (searchWindow.widthPt * searchWindow.heightPt * 0.72f).coerceAtLeast(400f),
        requestedStepPt: Float = 2.0f
    ): RegionFillOutcome {
        if (barriers.isEmpty()) return RegionFillOutcome.NoEnclosingBoundary
        if (!searchWindow.contains(tapPt.xPt, tapPt.yPt)) return RegionFillOutcome.NoEnclosingBoundary

        val padWindow = searchWindow.inflate(8f)
        val rawCols = ceil(padWindow.widthPt / requestedStepPt).toInt() + 2
        val rawRows = ceil(padWindow.heightPt / requestedStepPt).toInt() + 2
        val scaleUp = max(rawCols.toFloat() / MAX_GRID_DIM, rawRows.toFloat() / MAX_GRID_DIM)
        val stepPt = if (scaleUp > 1f) requestedStepPt * scaleUp else requestedStepPt

        val cols = (ceil(padWindow.widthPt / stepPt).toInt() + 2).coerceIn(16, MAX_GRID_DIM + 4)
        val rows = (ceil(padWindow.heightPt / stepPt).toInt() + 2).coerceIn(16, MAX_GRID_DIM + 4)
        val originX = padWindow.leftPt - stepPt
        val originY = padWindow.topPt - stepPt
        val totalCells = cols * rows

        val baseWall = BooleanArray(totalCells)
        val polyLengths = FloatArray(barriers.size)
        for (i in 0 until barriers.size) {
            val b = barriers[i]
            polyLengths[i] = rasterizePolyline(
                poly = b,
                grid = baseWall,
                cols = cols,
                rows = rows,
                originX = originX,
                originY = originY,
                stepPt = stepPt,
                forceSingleCellWidth = false
            )
        }

        val tapCol = ((tapPt.xPt - originX) / stepPt).roundToInt().coerceIn(1, cols - 2)
        val tapRow = ((tapPt.yPt - originY) / stepPt).roundToInt().coerceIn(1, rows - 2)
        val seedCell = findNearbyOpenSeedCell(tapCol, tapRow, baseWall, cols, rows, maxRadiusCells = 6)
            ?: return RegionFillOutcome.NoEnclosingBoundary

        // Gather open polyline endpoints for straight gap bridging (e.g. unclosed corners).
        val endpoints = ArrayList<EndpointSample>()
        for (i in 0 until barriers.size) {
            val b = barriers[i]
            if (b.isClosed || b.points.size < 2) continue
            val first = b.points.first()
            val last = b.points.last()
            val endDist = hypot(last.xPt - first.xPt, last.yPt - first.yPt)
            if (endDist <= 2.5f) continue // Already virtually closed.
            endpoints.add(EndpointSample(i, true, first))
            endpoints.add(EndpointSample(i, false, last))
        }

        val bfsQueue = IntArray(totalCells)
        val workWall = BooleanArray(totalCells)
        val filled = BooleanArray(totalCells)

        var chosenPass: PassConfig? = null
        var filledCellCount = 0

        for (pass in progressivePasses) {
            System.arraycopy(baseWall, 0, workWall, 0, totalCells)
            if (pass.bridgeMaxPt > 0f && endpoints.isNotEmpty()) {
                applyEndpointAndSegmentBridges(
                    endpoints = endpoints,
                    barriers = barriers,
                    polyLengths = polyLengths,
                    bridgeMaxPt = pass.bridgeMaxPt,
                    workWall = workWall,
                    cols = cols,
                    rows = rows,
                    originX = originX,
                    originY = originY,
                    stepPt = stepPt
                )
            }
            if (pass.dilateRadiusCells > 0) {
                dilateWallsInPlace(workWall, cols, rows, pass.dilateRadiusCells)
            }

            // Force 1-cell open border perimeter so any boundary leak immediately touches edge.
            clearPerimeter(workWall, cols, rows)

            filled.fill(false)
            val bfsResult = runBoundedFloodFill(
                seedIdx = seedCell,
                wall = workWall,
                filled = filled,
                queue = bfsQueue,
                cols = cols,
                rows = rows
            )
            if (bfsResult < 0) continue // Leaked to outer border.

            var expandedCount = bfsResult
            if (pass.dilateRadiusCells > 0) {
                // Expand back outward up to original/bridged un-dilated walls so fill reaches real strokes.
                val unDilatedWall = if (pass.bridgeMaxPt > 0f) {
                    BooleanArray(totalCells).also { bridgeOnly ->
                        System.arraycopy(baseWall, 0, bridgeOnly, 0, totalCells)
                        applyEndpointAndSegmentBridges(
                            endpoints = endpoints,
                            barriers = barriers,
                            polyLengths = polyLengths,
                            bridgeMaxPt = pass.bridgeMaxPt,
                            workWall = bridgeOnly,
                            cols = cols,
                            rows = rows,
                            originX = originX,
                            originY = originY,
                            stepPt = stepPt
                        )
                        clearPerimeter(bridgeOnly, cols, rows)
                    }
                } else {
                    baseWall
                }
                expandedCount = expandFilledBackToWalls(
                    filled = filled,
                    initialCount = bfsResult,
                    unDilatedWall = unDilatedWall,
                    queue = bfsQueue,
                    cols = cols,
                    rows = rows,
                    maxSteps = pass.dilateRadiusCells + 1
                )
                if (expandedCount < 0) continue
            }

            val areaPt2 = expandedCount * stepPt * stepPt
            if (areaPt2 >= MIN_FILL_AREA_PT2 && areaPt2 <= maxAreaPt2) {
                chosenPass = pass
                filledCellCount = expandedCount
                break
            }
        }

        val successPass = chosenPass ?: return RegionFillOutcome.NoEnclosingBoundary

        // 1. Absorb interior text islands & small enclosed letter loops ('o', 'a', 'e', '8') so
        // handwritten words inside a colored box remain cleanly underscored without white halos.
        absorbTextAndSmallInteriorHoles(
            filled = filled,
            baseWall = baseWall,
            outerCellCount = filledCellCount,
            queue = bfsQueue,
            cols = cols,
            rows = rows,
            stepPt = stepPt
        )

        // 2. Tuck edges 1 cell (~1.5 pt) under the enclosing boundary stroke to remove seam gaps.
        tuckRegionOneCellIntoBoundaryWalls(filled, baseWall, cols, rows)

        // Ensure border ring stays strictly unfilled so every boundary loop is guaranteed closed.
        clearPerimeter(filled, cols, rows)

        // 3. Extract closed outer + large interior hole vector contours.
        val rawLoops = traceGridRegionContours(filled, cols, rows, originX, originY, stepPt)
        if (rawLoops.isEmpty()) return RegionFillOutcome.NoEnclosingBoundary

        var largestIdx = 0
        var largestAbsArea = 0f
        for (i in 0 until rawLoops.size) {
            val absArea = abs(signedPolygonArea(rawLoops[i]))
            if (absArea > largestAbsArea) {
                largestAbsArea = absArea
                largestIdx = i
            }
        }

        val outerRaw = smoothAndSimplifyClosedLoop(rawLoops[largestIdx])
        if (outerRaw.size < 3) return RegionFillOutcome.NoEnclosingBoundary
        val outerBounds = PageObject.FillRegionObject.computeBoundsFromContour(outerRaw)
            ?: return RegionFillOutcome.NoEnclosingBoundary

        val holes = ArrayList<List<DocPoint>>()
        for (i in 0 until rawLoops.size) {
            if (i == largestIdx) continue
            val simplified = smoothAndSimplifyClosedLoop(rawLoops[i])
            if (simplified.size >= 3 && abs(signedPolygonArea(simplified)) >= MIN_PRESERVED_HOLE_AREA_PT2 * 0.5f) {
                holes.add(simplified)
            }
        }

        return RegionFillOutcome.Filled(
            outerContour = outerRaw,
            holeContours = holes,
            bounds = outerBounds,
            closedGapPt = successPass.bridgeMaxPt
        )
    }

    private fun findNearbyOpenSeedCell(
        tapCol: Int,
        tapRow: Int,
        wall: BooleanArray,
        cols: Int,
        rows: Int,
        maxRadiusCells: Int
    ): Int? {
        val centerIdx = tapRow * cols + tapCol
        if (!wall[centerIdx]) return centerIdx
        for (radius in 1..maxRadiusCells) {
            val rMin = (tapRow - radius).coerceIn(1, rows - 2)
            val rMax = (tapRow + radius).coerceIn(1, rows - 2)
            val cMin = (tapCol - radius).coerceIn(1, cols - 2)
            val cMax = (tapCol + radius).coerceIn(1, cols - 2)
            for (y in rMin..rMax) {
                for (x in cMin..cMax) {
                    val idx = y * cols + x
                    if (!wall[idx]) return idx
                }
            }
        }
        return null
    }

    private fun applyEndpointAndSegmentBridges(
        endpoints: List<EndpointSample>,
        barriers: List<FillBarrierPolyline>,
        polyLengths: FloatArray,
        bridgeMaxPt: Float,
        workWall: BooleanArray,
        cols: Int,
        rows: Int,
        originX: Float,
        originY: Float,
        stepPt: Float
    ) {
        val minSamePolyLoopLen = bridgeMaxPt * 2.4f
        for (i in 0 until endpoints.size) {
            val a = endpoints[i]
            var bestTarget: DocPoint? = null
            var bestDist = bridgeMaxPt

            // 1. Prefer bridging to another open endpoint within bridgeMaxPt.
            for (j in 0 until endpoints.size) {
                if (i == j) continue
                val b = endpoints[j]
                if (a.polyIdx == b.polyIdx && polyLengths[a.polyIdx] < minSamePolyLoopLen) {
                    continue
                }
                val d = hypot(b.pt.xPt - a.pt.xPt, b.pt.yPt - a.pt.yPt)
                if (d < bestDist && d > 0.5f) {
                    bestDist = d
                    bestTarget = b.pt
                }
            }

            // 2. Also allow bridging from an open endpoint onto an existing line segment ("T-junction").
            if (bestTarget == null) {
                for (bIdx in 0 until barriers.size) {
                    val barrier = barriers[bIdx]
                    val pts = barrier.points
                    for (k in 0 until pts.size - 1) {
                        if (bIdx == a.polyIdx) {
                            val idxDist = if (a.isStart) k else (pts.size - 2 - k)
                            if (idxDist < 4) continue
                        }
                        val proj = closestPointOnSegment(a.pt, pts[k], pts[k + 1])
                        val d = hypot(proj.xPt - a.pt.xPt, proj.yPt - a.pt.yPt)
                        if (d < bestDist && d > 0.5f) {
                            bestDist = d
                            bestTarget = proj
                        }
                    }
                }
            }

            if (bestTarget != null) {
                stampSegment(
                    p0 = a.pt,
                    p1 = bestTarget,
                    radiusCells = 1,
                    grid = workWall,
                    cols = cols,
                    rows = rows,
                    originX = originX,
                    originY = originY,
                    stepPt = stepPt
                )
            }
        }
    }

    private fun closestPointOnSegment(p: DocPoint, a: DocPoint, b: DocPoint): DocPoint {
        val vx = b.xPt - a.xPt
        val vy = b.yPt - a.yPt
        val lenSq = vx * vx + vy * vy
        if (lenSq <= 1e-6f) return a
        val t = (((p.xPt - a.xPt) * vx + (p.yPt - a.yPt) * vy) / lenSq).coerceIn(0f, 1f)
        return DocPoint(a.xPt + t * vx, a.yPt + t * vy)
    }

    private fun rasterizePolyline(
        poly: FillBarrierPolyline,
        grid: BooleanArray,
        cols: Int,
        rows: Int,
        originX: Float,
        originY: Float,
        stepPt: Float,
        forceSingleCellWidth: Boolean
    ): Float {
        val pts = poly.points
        if (pts.isEmpty()) return 0f
        val radiusCells = if (forceSingleCellWidth) {
            0
        } else {
            ((poly.strokeWidthPt * 0.5f) / stepPt).roundToInt().coerceIn(0, 2)
        }
        if (pts.size == 1) {
            val gx = ((pts[0].xPt - originX) / stepPt).roundToInt()
            val gy = ((pts[0].yPt - originY) / stepPt).roundToInt()
            stampDisc(gx, gy, radiusCells, grid, cols, rows)
            return 0f
        }
        var totalLen = 0f
        for (i in 0 until pts.size - 1) {
            val a = pts[i]
            val b = pts[i + 1]
            totalLen += hypot(b.xPt - a.xPt, b.yPt - a.yPt)
            stampSegment(a, b, radiusCells, grid, cols, rows, originX, originY, stepPt)
        }
        return totalLen
    }

    private fun stampSegment(
        p0: DocPoint,
        p1: DocPoint,
        radiusCells: Int,
        grid: BooleanArray,
        cols: Int,
        rows: Int,
        originX: Float,
        originY: Float,
        stepPt: Float
    ) {
        val x0 = (p0.xPt - originX) / stepPt
        val y0 = (p0.yPt - originY) / stepPt
        val x1 = (p1.xPt - originX) / stepPt
        val y1 = (p1.yPt - originY) / stepPt
        val dx = x1 - x0
        val dy = y1 - y0
        val steps = ceil(max(abs(dx), abs(dy)).toDouble()).toInt().coerceAtLeast(1)
        for (s in 0..steps) {
            val t = s.toFloat() / steps.toFloat()
            val gx = (x0 + dx * t).roundToInt()
            val gy = (y0 + dy * t).roundToInt()
            stampDisc(gx, gy, radiusCells, grid, cols, rows)
        }
    }

    private fun stampDisc(
        cx: Int,
        cy: Int,
        radiusCells: Int,
        grid: BooleanArray,
        cols: Int,
        rows: Int
    ) {
        if (radiusCells <= 0) {
            if (cx in 1 until cols - 1 && cy in 1 until rows - 1) {
                grid[cy * cols + cx] = true
            }
            return
        }
        val rSq = radiusCells * radiusCells + 1
        val yStart = (cy - radiusCells).coerceAtLeast(1)
        val yEnd = (cy + radiusCells).coerceAtMost(rows - 2)
        val xStart = (cx - radiusCells).coerceAtLeast(1)
        val xEnd = (cx + radiusCells).coerceAtMost(cols - 2)
        for (y in yStart..yEnd) {
            val dy = y - cy
            val rowOff = y * cols
            for (x in xStart..xEnd) {
                val dx = x - cx
                if (dx * dx + dy * dy <= rSq) {
                    grid[rowOff + x] = true
                }
            }
        }
    }

    private fun dilateWallsInPlace(
        wall: BooleanArray,
        cols: Int,
        rows: Int,
        radiusCells: Int
    ) {
        if (radiusCells <= 0) return
        val src = wall.copyOf()
        for (step in 0 until radiusCells) {
            System.arraycopy(wall, 0, src, 0, wall.size)
            for (y in 1 until rows - 1) {
                val rowOff = y * cols
                for (x in 1 until cols - 1) {
                    val idx = rowOff + x
                    if (src[idx]) {
                        wall[idx - 1] = true
                        wall[idx + 1] = true
                        wall[idx - cols] = true
                        wall[idx + cols] = true
                    }
                }
            }
        }
    }

    private fun clearPerimeter(grid: BooleanArray, cols: Int, rows: Int) {
        for (x in 0 until cols) {
            grid[x] = false
            grid[(rows - 1) * cols + x] = false
        }
        for (y in 0 until rows) {
            grid[y * cols] = false
            grid[y * cols + cols - 1] = false
        }
    }

    private fun runBoundedFloodFill(
        seedIdx: Int,
        wall: BooleanArray,
        filled: BooleanArray,
        queue: IntArray,
        cols: Int,
        rows: Int
    ): Int {
        if (wall[seedIdx]) return -1
        var head = 0
        var tail = 0
        filled[seedIdx] = true
        queue[tail++] = seedIdx

        while (head < tail) {
            val cur = queue[head++]
            val x = cur % cols
            val y = cur / cols
            if (x == 0 || x == cols - 1 || y == 0 || y == rows - 1) {
                return -1
            }

            val left = cur - 1
            if (!wall[left] && !filled[left]) {
                filled[left] = true
                queue[tail++] = left
            }
            val right = cur + 1
            if (!wall[right] && !filled[right]) {
                filled[right] = true
                queue[tail++] = right
            }
            val up = cur - cols
            if (!wall[up] && !filled[up]) {
                filled[up] = true
                queue[tail++] = up
            }
            val down = cur + cols
            if (!wall[down] && !filled[down]) {
                filled[down] = true
                queue[tail++] = down
            }
        }
        return tail
    }

    private fun expandFilledBackToWalls(
        filled: BooleanArray,
        initialCount: Int,
        unDilatedWall: BooleanArray,
        queue: IntArray,
        cols: Int,
        rows: Int,
        maxSteps: Int
    ): Int {
        var totalFilled = initialCount
        var head = 0
        var tail = 0
        for (idx in filled.indices) {
            if (filled[idx]) {
                queue[tail++] = idx
            }
        }
        for (step in 0 until maxSteps) {
            val levelEnd = tail
            if (head >= levelEnd) break
            while (head < levelEnd) {
                val cur = queue[head++]
                val x = cur % cols
                val y = cur / cols
                val neighbors = intArrayOf(cur - 1, cur + 1, cur - cols, cur + cols)
                for (n in neighbors) {
                    val nx = n % cols
                    val ny = n / cols
                    if (nx <= 0 || nx >= cols - 1 || ny <= 0 || ny >= rows - 1) {
                        if (!unDilatedWall[n]) return -1
                        continue
                    }
                    if (!unDilatedWall[n] && !filled[n]) {
                        filled[n] = true
                        totalFilled++
                        queue[tail++] = n
                    }
                }
            }
        }
        return totalFilled
    }

    private fun absorbTextAndSmallInteriorHoles(
        filled: BooleanArray,
        baseWall: BooleanArray,
        outerCellCount: Int,
        queue: IntArray,
        cols: Int,
        rows: Int,
        stepPt: Float
    ) {
        val total = cols * rows
        val visited = BooleanArray(total)
        val componentCells = IntArray(total)
        val cellArea = stepPt * stepPt
        val outerArea = outerCellCount * cellArea

        // BFS from (0, 0) marks the true outside exterior component.
        var head = 0
        var tail = 0
        visited[0] = true
        queue[tail++] = 0
        while (head < tail) {
            val cur = queue[head++]
            val x = cur % cols
            val y = cur / cols
            if (x > 0 && !visited[cur - 1] && !filled[cur - 1]) {
                visited[cur - 1] = true; queue[tail++] = cur - 1
            }
            if (x < cols - 1 && !visited[cur + 1] && !filled[cur + 1]) {
                visited[cur + 1] = true; queue[tail++] = cur + 1
            }
            if (y > 0 && !visited[cur - cols] && !filled[cur - cols]) {
                visited[cur - cols] = true; queue[tail++] = cur - cols
            }
            if (y < rows - 1 && !visited[cur + cols] && !filled[cur + cols]) {
                visited[cur + cols] = true; queue[tail++] = cur + cols
            }
        }

        // Remaining unvisited !filled components are strictly interior islands/holes.
        for (start in 0 until total) {
            if (visited[start] || filled[start]) continue
            var compHead = 0
            var compTail = 0
            var wallCells = 0
            visited[start] = true
            componentCells[compTail++] = start
            if (baseWall[start]) wallCells++

            while (compHead < compTail) {
                val cur = componentCells[compHead++]
                val x = cur % cols
                val y = cur / cols
                val candidates = intArrayOf(
                    if (x > 0) cur - 1 else -1,
                    if (x < cols - 1) cur + 1 else -1,
                    if (y > 0) cur - cols else -1,
                    if (y < rows - 1) cur + cols else -1
                )
                for (n in candidates) {
                    if (n >= 0 && !visited[n] && !filled[n]) {
                        visited[n] = true
                        componentCells[compTail++] = n
                        if (baseWall[n]) wallCells++
                    }
                }
            }

            val compArea = compTail * cellArea
            val isTextOrTinyHole = compArea < MIN_PRESERVED_HOLE_AREA_PT2 ||
                compArea < outerArea * MIN_HOLE_RATIO_OF_OUTER ||
                (wallCells.toFloat() / compTail.toFloat()) > 0.45f
            if (isTextOrTinyHole) {
                for (k in 0 until compTail) {
                    filled[componentCells[k]] = true
                }
            }
        }
    }

    private fun tuckRegionOneCellIntoBoundaryWalls(
        filled: BooleanArray,
        baseWall: BooleanArray,
        cols: Int,
        rows: Int
    ) {
        val toTuck = ArrayList<Int>()
        for (y in 1 until rows - 1) {
            val rowOff = y * cols
            for (x in 1 until cols - 1) {
                val idx = rowOff + x
                if (filled[idx] || !baseWall[idx]) continue
                if (filled[idx - 1] || filled[idx + 1] || filled[idx - cols] || filled[idx + cols]) {
                    toTuck.add(idx)
                }
            }
        }
        for (i in 0 until toTuck.size) {
            filled[toTuck[i]] = true
        }
    }

    /**
     * Directed boundary edge-follower extracting closed orthogonal grid loops without
     * self-intersections.
     */
    private fun traceGridRegionContours(
        filled: BooleanArray,
        cols: Int,
        rows: Int,
        originX: Float,
        originY: Float,
        stepPt: Float
    ): List<List<DocPoint>> {
        val edges = ArrayList<GridEdge>(512)
        val vertexStride = cols + 1
        val outByVertex = HashMap<Long, MutableList<GridEdge>>(512)

        fun vKey(vx: Int, vy: Int): Long = vy.toLong() * vertexStride + vx.toLong()
        fun addEdge(x0: Int, y0: Int, x1: Int, y1: Int) {
            val e = GridEdge(x0, y0, x1, y1)
            edges.add(e)
            outByVertex.getOrPut(vKey(x0, y0)) { ArrayList(2) }.add(e)
        }

        for (y in 1 until rows - 1) {
            for (x in 1 until cols - 1) {
                if (!filled[y * cols + x]) continue
                if (!filled[(y - 1) * cols + x]) addEdge(x, y, x + 1, y)
                if (!filled[y * cols + (x + 1)]) addEdge(x + 1, y, x + 1, y + 1)
                if (!filled[(y + 1) * cols + x]) addEdge(x + 1, y + 1, x, y + 1)
                if (!filled[y * cols + (x - 1)]) addEdge(x, y + 1, x, y)
            }
        }

        val loops = ArrayList<List<DocPoint>>()
        for (i in 0 until edges.size) {
            val start = edges[i]
            if (start.visited) continue

            val rawVerts = ArrayList<Pair<Int, Int>>()
            var cur = start
            var safety = 0
            while (!cur.visited && safety < edges.size + 4) {
                cur.visited = true
                rawVerts.add(cur.x0 to cur.y0)
                val candidates = outByVertex[vKey(cur.x1, cur.y1)] ?: break
                var nextEdge: GridEdge? = null
                if (candidates.size == 1) {
                    val only = candidates[0]
                    if (!only.visited) nextEdge = only
                } else {
                    // Saddle vertex with 2 outgoing edges: prefer right-turn to keep loops disjoint.
                    val inDx = cur.x1 - cur.x0
                    val inDy = cur.y1 - cur.y0
                    var bestScore = Int.MIN_VALUE
                    for (cand in candidates) {
                        if (cand.visited) continue
                        val outDx = cand.x1 - cand.x0
                        val outDy = cand.y1 - cand.y0
                        val cross = inDx * outDy - inDy * outDx
                        val dot = inDx * outDx + inDy * outDy
                        val turnScore = when {
                            cross > 0 -> 3 // right turn in Y-down space
                            dot > 0 -> 2   // straight
                            else -> 1      // left turn
                        }
                        if (turnScore > bestScore) {
                            bestScore = turnScore
                            nextEdge = cand
                        }
                    }
                }
                cur = nextEdge ?: break
                safety++
            }
            if (rawVerts.size >= 4) {
                val docPts = rawVerts.map { (vx, vy) ->
                    DocPoint(originX + vx * stepPt, originY + vy * stepPt)
                }
                loops.add(docPts)
            }
        }
        return loops
    }

    private fun smoothAndSimplifyClosedLoop(loop: List<DocPoint>): List<DocPoint> {
        if (loop.size < 4) return loop
        val smoothed = ArrayList<DocPoint>(loop.size)
        for (i in 0 until loop.size) {
            val prev = loop[(i - 1 + loop.size) % loop.size]
            val curr = loop[i]
            val next = loop[(i + 1) % loop.size]
            smoothed.add(
                DocPoint(
                    xPt = prev.xPt * 0.25f + curr.xPt * 0.5f + next.xPt * 0.25f,
                    yPt = prev.yPt * 0.25f + curr.yPt * 0.5f + next.yPt * 0.25f
                )
            )
        }
        return simplifyClosedPolygonRdp(smoothed, RDP_SIMPLIFY_EPSILON_PT)
    }

    private fun simplifyClosedPolygonRdp(pts: List<DocPoint>, epsilon: Float): List<DocPoint> {
        if (pts.size <= 6) return pts
        val splitIdx = pts.size / 2
        val half1 = rdpOpen(pts.subList(0, splitIdx + 1), epsilon)
        val half2 = rdpOpen(pts.subList(splitIdx, pts.size) + pts.first(), epsilon)
        val combined = ArrayList<DocPoint>(half1.size + half2.size)
        combined.addAll(half1.dropLast(1))
        combined.addAll(half2.dropLast(1))
        return if (combined.size >= 3) combined else pts
    }

    private fun rdpOpen(pts: List<DocPoint>, epsilon: Float): List<DocPoint> {
        if (pts.size <= 2) return pts
        val first = pts.first()
        val last = pts.last()
        var maxDist = 0f
        var maxIdx = 0
        for (i in 1 until pts.lastIndex) {
            val d = pointToSegmentDistance(pts[i], first, last)
            if (d > maxDist) {
                maxDist = d
                maxIdx = i
            }
        }
        if (maxDist <= epsilon) {
            return listOf(first, last)
        }
        val left = rdpOpen(pts.subList(0, maxIdx + 1), epsilon)
        val right = rdpOpen(pts.subList(maxIdx, pts.size), epsilon)
        return left.dropLast(1) + right
    }

    private fun pointToSegmentDistance(p: DocPoint, a: DocPoint, b: DocPoint): Float {
        val vx = b.xPt - a.xPt
        val vy = b.yPt - a.yPt
        val lenSq = vx * vx + vy * vy
        if (lenSq <= 1e-6f) return hypot(p.xPt - a.xPt, p.yPt - a.yPt)
        val t = (((p.xPt - a.xPt) * vx + (p.yPt - a.yPt) * vy) / lenSq).coerceIn(0f, 1f)
        return hypot(p.xPt - (a.xPt + t * vx), p.yPt - (a.yPt + t * vy))
    }

    fun signedPolygonArea(pts: List<DocPoint>): Float {
        if (pts.size < 3) return 0f
        var sum = 0f
        for (i in 0 until pts.size) {
            val a = pts[i]
            val b = pts[(i + 1) % pts.size]
            sum += (a.xPt * b.yPt - b.xPt * a.yPt)
        }
        return sum * 0.5f
    }

    fun containsPointInFillRegion(
        pt: DocPoint,
        outerContour: List<DocPoint>,
        holeContours: List<List<DocPoint>>
    ): Boolean {
        if (!SpatialIndex.isPointInPolygon(pt, outerContour)) return false
        for (i in 0 until holeContours.size) {
            if (SpatialIndex.isPointInPolygon(pt, holeContours[i])) return false
        }
        return true
    }
}
