package hu.bdev.stylusnote.core.ai

import hu.bdev.stylusnote.core.math.DocPoint
import hu.bdev.stylusnote.core.math.DocRect
import hu.bdev.stylusnote.core.math.RecognizedShapeType
import hu.bdev.stylusnote.core.math.ShapeMeta
import hu.bdev.stylusnote.core.math.ShapeRecognizer
import hu.bdev.stylusnote.domain.model.PersistedStrokeRecord
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Planned structured text block produced by whole-page Vision AI before de-overlapping reflow
 * and font normalization are committed atomically to [CanvasStateHolder].
 */
data class FormattedTextLayoutBlock(
    val bounds: DocRect,
    val text: String,
    val blockRole: String,
    val canonicalColorArgb: Int,
    val sourceStrokeIds: List<String>,
    val originalStrokes: List<PersistedStrokeRecord>,
    val fontSizePt: Float = 0f
)

/**
 * Pure-Kotlin geometry and coordinate-mapping helpers shared between AI page/lasso formatting
 * passes and JVM unit tests.
 */
object HandwritingFormatGeometry {

    fun parseRecognizedShapeType(raw: String): RecognizedShapeType? = when (raw.trim().lowercase()) {
        "line" -> RecognizedShapeType.LINE
        "arrow" -> RecognizedShapeType.ARROW
        "circle" -> RecognizedShapeType.CIRCLE
        "ellipse", "oval" -> RecognizedShapeType.ELLIPSE
        "triangle" -> RecognizedShapeType.TRIANGLE
        "rectangle", "rect", "square", "box" -> RecognizedShapeType.RECTANGLE
        else -> null
    }

    fun normalizedYxPointToDoc(yNormalized0To1000: Float, xNormalized0To1000: Float, frame: DocRect): DocPoint {
        val xFrac = xNormalized0To1000.coerceIn(0f, 1000f) / 1000f
        val yFrac = yNormalized0To1000.coerceIn(0f, 1000f) / 1000f
        return DocPoint(
            xPt = frame.leftPt + xFrac * frame.widthPt,
            yPt = frame.topPt + yFrac * frame.heightPt
        )
    }

    /**
     * Returns `true` when [stroke] belongs to a recognized linear element (`LINE` / `ARROW`)
     * running from [segmentStart] to [segmentEnd], avoiding swallowing nearby text labels inside
     * the diagonal bounding rectangle.
     */
    fun doesStrokeMatchLinearSegment(
        stroke: PersistedStrokeRecord,
        segmentStart: DocPoint,
        segmentEnd: DocPoint
    ): Boolean {
        val segLen = hypot(segmentEnd.xPt - segmentStart.xPt, segmentEnd.yPt - segmentStart.yPt)
        if (segLen < 6f) {
            return stroke.bounds.inflate(14f).contains(segmentStart.xPt, segmentStart.yPt)
        }
        val maxCenterDist = max(24f, min(38f, segLen * 0.22f))
        val cx = stroke.bounds.centerXPt
        val cy = stroke.bounds.centerYPt
        val centerDist = pointToSegmentDistance(cx, cy, segmentStart, segmentEnd)
        if (centerDist > maxCenterDist) return false

        val samples = stroke.samples
        if (samples.isEmpty()) return true
        // At least half the stroke's points should track reasonably near the arrow/line segment.
        val sampleMaxDist = max(28f, min(46f, segLen * 0.28f))
        var nearCount = 0
        for (i in samples.indices) {
            val pt = samples[i]
            if (pointToSegmentDistance(pt.xPt, pt.yPt, segmentStart, segmentEnd) <= sampleMaxDist) {
                nearCount++
            }
        }
        return nearCount * 2 >= samples.size
    }

    fun pointToSegmentDistance(px: Float, py: Float, a: DocPoint, b: DocPoint): Float {
        val abx = b.xPt - a.xPt
        val aby = b.yPt - a.yPt
        val lenSq = abx * abx + aby * aby
        if (lenSq <= 1e-6f) return hypot(px - a.xPt, py - a.yPt)
        val t = (((px - a.xPt) * abx + (py - a.yPt) * aby) / lenSq).coerceIn(0f, 1f)
        val projX = a.xPt + t * abx
        val projY = a.yPt + t * aby
        return hypot(px - projX, py - projY)
    }

    fun buildShapeMetaForElement(
        shapeType: RecognizedShapeType,
        strokes: List<PersistedStrokeRecord>,
        bounds: DocRect,
        aiStartPt: DocPoint? = null,
        aiEndPt: DocPoint? = null
    ): ShapeMeta {
        if (shapeType == RecognizedShapeType.LINE || shapeType == RecognizedShapeType.ARROW) {
            val (tailPt, tipPt) = resolveExactLinearEndpoints(
                strokes = strokes,
                bounds = bounds,
                aiStartPt = aiStartPt,
                aiEndPt = aiEndPt
            )
            return ShapeMeta(
                shapeType = shapeType,
                controlPoints = listOf(tailPt, tipPt),
                rotationRadians = atan2(tipPt.yPt - tailPt.yPt, tipPt.xPt - tailPt.xPt)
            )
        }
        return buildShapeMetaForBounds(shapeType, bounds)
    }

    /**
     * Resolves exact `(start/tail, end/tip)` points for a `LINE` or `ARROW`, combining the
     * AI-detected orientation (`aiStartPt -> aiEndPt`) with projection onto the actual hand-drawn
     * ink samples so arrows keep both their original placement and their true direction/angle.
     */
    fun resolveExactLinearEndpoints(
        strokes: List<PersistedStrokeRecord>,
        bounds: DocRect,
        aiStartPt: DocPoint? = null,
        aiEndPt: DocPoint? = null
    ): Pair<DocPoint, DocPoint> {
        if (aiStartPt != null && aiEndPt != null) {
            val dx = aiEndPt.xPt - aiStartPt.xPt
            val dy = aiEndPt.yPt - aiStartPt.yPt
            val segLen = hypot(dx, dy)
            if (segLen >= 6f) {
                val ux = dx / segLen
                val uy = dy / segLen
                val allPoints = collectSamplePoints(strokes)
                if (allPoints.size >= 2) {
                    val maxPerpDist = max(36f, min(64f, segLen * 0.35f))
                    var minProj = Float.POSITIVE_INFINITY
                    var maxProj = Float.NEGATIVE_INFINITY
                    var tailCandidate: DocPoint? = null
                    var tipCandidate: DocPoint? = null
                    for (pt in allPoints) {
                        val perp = pointToSegmentDistance(pt.xPt, pt.yPt, aiStartPt, aiEndPt)
                        if (perp > maxPerpDist) continue
                        val proj = (pt.xPt - aiStartPt.xPt) * ux + (pt.yPt - aiStartPt.yPt) * uy
                        if (proj < minProj) {
                            minProj = proj
                            tailCandidate = pt
                        }
                        if (proj > maxProj) {
                            maxProj = proj
                            tipCandidate = pt
                        }
                    }
                    if (tailCandidate != null && tipCandidate != null &&
                        hypot(tipCandidate.xPt - tailCandidate.xPt, tipCandidate.yPt - tailCandidate.yPt) >= 6f
                    ) {
                        return tailCandidate to tipCandidate
                    }
                }
                return aiStartPt to aiEndPt
            }
        }

        // Local geometric recognition fallback when Gemini omits startPoint/endPoint.
        if (strokes.size == 1) {
            val local = ShapeRecognizer.recognize(
                samples = strokes.first().samples,
                requireHoldAtEnd = false,
                minConfidence = 0.65f
            )
            if (local != null &&
                (local.shapeMeta.shapeType == RecognizedShapeType.ARROW ||
                    local.shapeMeta.shapeType == RecognizedShapeType.LINE) &&
                local.shapeMeta.controlPoints.size >= 2
            ) {
                return local.shapeMeta.controlPoints[0] to local.shapeMeta.controlPoints[1]
            }
        }

        val longestSamples = strokes.maxByOrNull { it.samples.size }?.samples.orEmpty()
        if (longestSamples.size >= 2) {
            val start = longestSamples.first()
            val startPt = DocPoint(start.xPt, start.yPt)
            var farthest = longestSamples.last()
            var maxDist = hypot(farthest.xPt - start.xPt, farthest.yPt - start.yPt)
            for (pt in longestSamples) {
                val d = hypot(pt.xPt - start.xPt, pt.yPt - start.yPt)
                if (d > maxDist) {
                    maxDist = d
                    farthest = pt
                }
            }
            if (maxDist >= 6f) {
                return startPt to DocPoint(farthest.xPt, farthest.yPt)
            }
        }

        val cx = bounds.centerXPt
        val cy = bounds.centerYPt
        return if (bounds.widthPt >= bounds.heightPt * 0.6f) {
            DocPoint(bounds.leftPt, cy) to DocPoint(bounds.rightPt, cy)
        } else {
            DocPoint(cx, bounds.topPt) to DocPoint(cx, bounds.bottomPt)
        }
    }

    fun buildShapeMetaForBounds(shapeType: RecognizedShapeType, bounds: DocRect): ShapeMeta {
        val cx = bounds.centerXPt
        val cy = bounds.centerYPt
        val pts: List<DocPoint> = when (shapeType) {
            RecognizedShapeType.LINE, RecognizedShapeType.ARROW -> {
                if (bounds.widthPt >= bounds.heightPt * 0.6f) {
                    listOf(DocPoint(bounds.leftPt, cy), DocPoint(bounds.rightPt, cy))
                } else {
                    listOf(DocPoint(cx, bounds.topPt), DocPoint(cx, bounds.bottomPt))
                }
            }
            RecognizedShapeType.CIRCLE -> {
                val r = (min(bounds.widthPt, bounds.heightPt) * 0.5f).coerceAtLeast(10f)
                listOf(DocPoint(cx, cy), DocPoint(cx + r, cy))
            }
            RecognizedShapeType.ELLIPSE -> listOf(
                DocPoint(cx, cy),
                DocPoint(bounds.rightPt, cy),
                DocPoint(cx, bounds.bottomPt)
            )
            RecognizedShapeType.TRIANGLE -> listOf(
                DocPoint(cx, bounds.topPt),
                DocPoint(bounds.rightPt, bounds.bottomPt),
                DocPoint(bounds.leftPt, bounds.bottomPt)
            )
            RecognizedShapeType.RECTANGLE -> listOf(
                DocPoint(bounds.leftPt, bounds.topPt),
                DocPoint(bounds.rightPt, bounds.topPt),
                DocPoint(bounds.rightPt, bounds.bottomPt),
                DocPoint(bounds.leftPt, bounds.bottomPt)
            )
        }
        return ShapeMeta(shapeType = shapeType, controlPoints = pts)
    }

    private fun collectSamplePoints(strokes: List<PersistedStrokeRecord>): List<DocPoint> {
        val out = ArrayList<DocPoint>()
        for (s in strokes) {
            if (s.samples.isNotEmpty()) {
                for (sample in s.samples) {
                    out.add(DocPoint(sample.xPt, sample.yPt))
                }
            } else {
                out.add(DocPoint(s.bounds.leftPt, s.bounds.topPt))
                out.add(DocPoint(s.bounds.rightPt, s.bounds.bottomPt))
            }
        }
        return out
    }

    /**
     * Strips inline `**bold**` Markdown pairs for plain-text consumers such as PDF export or search
     * while leaving all actual words and symbols intact.
     */
    fun stripInlineBoldMarkers(text: String): String {
        if (!text.contains("**")) return text
        return INLINE_BOLD_REGEX.replace(text) { match -> match.groupValues[1] }
    }

    private val INLINE_BOLD_REGEX = Regex("""\*\*(.+?)\*\*""")

    /**
     * Pure-Kotlin conservative word-wrapping height estimator (used in JVM unit tests and as fallback
     * when Android `StaticLayout` is unavailable), accounting for `# ` title (`1.32x`), `## `
     * subheading (`1.16x`), paragraph spacing, and word-boundary line wrapping.
     */
    fun estimateRichTextHeightPt(
        text: String,
        widthPt: Float,
        baseFontSizePt: Float
    ): Float {
        val safeWidth = max(48f, widthPt - 10f)
        val lines = text.lines()
        var totalHeight = 0f
        for (idx in lines.indices) {
            val rawLine = lines[idx]
            if (rawLine.isBlank()) {
                totalHeight += baseFontSizePt * 0.68f
                continue
            }
            val (lineScale, widthFactor, visibleText) = when {
                rawLine.startsWith("# ") -> Triple(1.32f, 0.62f, stripInlineBoldMarkers(rawLine.drop(2)))
                rawLine.startsWith("## ") -> Triple(1.16f, 0.58f, stripInlineBoldMarkers(rawLine.drop(3)))
                else -> Triple(1.0f, 0.54f, stripInlineBoldMarkers(rawLine))
            }
            val lineFontPt = baseFontSizePt * lineScale
            val lineHeightPt = lineFontPt * 1.40f
            val avgCharWidth = lineFontPt * widthFactor
            val maxChars = max(8, (safeWidth / avgCharWidth).toInt())

            var wrappedLines = 1
            var col = 0
            val words = visibleText.trim().split(WHITESPACE_REGEX)
            for (word in words) {
                if (word.isEmpty()) continue
                val wordLen = word.length
                if (col == 0) {
                    if (wordLen > maxChars) {
                        val extra = ceil((wordLen - maxChars).toFloat() / maxChars.toFloat()).toInt()
                        wrappedLines += extra
                        col = wordLen % maxChars
                        if (col == 0) col = maxChars
                    } else {
                        col = wordLen
                    }
                } else if (col + 1 + wordLen <= maxChars) {
                    col += 1 + wordLen
                } else {
                    wrappedLines++
                    if (wordLen > maxChars) {
                        val extra = ceil((wordLen - maxChars).toFloat() / maxChars.toFloat()).toInt()
                        wrappedLines += extra
                        col = wordLen % maxChars
                        if (col == 0) col = maxChars
                    } else {
                        col = wordLen
                    }
                }
            }
            totalHeight += wrappedLines * lineHeightPt
        }
        return totalHeight + 14f
    }

    private val WHITESPACE_REGEX = Regex("""\s+""")

    /**
     * Structural whole-page layout engine replacing fragmented micro-boxes with cohesive, aesthetic
     * document-flow blocks strictly bounded within `[marginPt .. pageWidthPt - marginPt]` ×
     * `[marginPt .. pageHeightPt - marginPt]`.
     *
     * - Merges sequential text blocks not separated by wide diagrams/formulas into a single clean
     *   flowing document block with consistent margins, paragraph gaps, and single-tier base font
     *   sizing (eliminating double heading magnification).
     * - Prevents inter-block overlap and automatically fits dense pages inside page height by
     *   shifting upward cleanly and stepping down `fontSizePt` (`14.5f -> 9.5f`) when needed so
     *   text never spills between pages.
     */
    fun consolidateTextBlocksIntoDocumentFlow(
        blocks: List<FormattedTextLayoutBlock>,
        obstacles: List<DocRect> = emptyList(),
        pageWidthPt: Float = 595f,
        pageHeightPt: Float = 842f,
        marginPt: Float = 36f,
        verticalGapPt: Float = 12f,
        measureTextHeightPt: ((text: String, widthPt: Float, baseFontSizePt: Float) -> Float)? = null
    ): List<FormattedTextLayoutBlock> {
        if (blocks.isEmpty()) return emptyList()

        val safeMargin = marginPt.coerceIn(16f, min(pageWidthPt, pageHeightPt) * 0.2f)
        val safePageLeft = safeMargin
        val safePageRight = max(safePageLeft + 120f, pageWidthPt - safeMargin)
        val safePageTop = safeMargin
        val safePageBottom = max(safePageTop + 80f, pageHeightPt - safeMargin)

        val sorted = blocks.sortedWith(
            compareBy<FormattedTextLayoutBlock> { it.bounds.topPt }.thenBy { it.bounds.leftPt }
        )

        val measurer: (String, Float, Float) -> Float = measureTextHeightPt ?: { txt, w, pt ->
            estimateRichTextHeightPt(txt, w, pt)
        }

        // Partition sorted blocks into vertical document sections only when a wide obstacle sits in between.
        val wideVerticalObstacles = obstacles
            .filter { it.widthPt >= pageWidthPt * 0.25f || it.heightPt >= 40f }
            .sortedBy { it.topPt }

        val sections = ArrayList<MutableList<FormattedTextLayoutBlock>>()
        var currentSection = ArrayList<FormattedTextLayoutBlock>()
        for (block in sorted) {
            if (currentSection.isNotEmpty()) {
                val prev = currentSection.last()
                val prevMidY = (prev.bounds.topPt + prev.bounds.bottomPt) * 0.5f
                val blockMidY = (block.bounds.topPt + block.bounds.bottomPt) * 0.5f
                val separatedByObstacle = wideVerticalObstacles.any { obs ->
                    val obsMidY = (obs.topPt + obs.bottomPt) * 0.5f
                    val centeredOrWide = obs.widthPt > (safePageRight - safePageLeft) * 0.28f ||
                        (obs.leftPt < safePageRight - 80f && obs.rightPt > safePageLeft + 80f)
                    obsMidY > prevMidY &&
                        obsMidY < blockMidY &&
                        obs.bottomPt <= block.bounds.topPt + 16f &&
                        obs.topPt >= prev.bounds.bottomPt - 16f &&
                        centeredOrWide
                }
                if (separatedByObstacle) {
                    sections.add(currentSection)
                    currentSection = ArrayList()
                }
            }
            currentSection.add(block)
        }
        if (currentSection.isNotEmpty()) {
            sections.add(currentSection)
        }

        // Build one cohesive FormattedTextLayoutBlock per section, preserving all source strokes for 1-click Undo.
        data class DraftSection(
            val topOriginPt: Float,
            val leftPt: Float,
            val rightPt: Float,
            val text: String,
            val canonicalColorArgb: Int,
            val sourceStrokeIds: List<String>,
            val originalStrokes: List<PersistedStrokeRecord>
        )

        val drafts = sections.mapNotNull { group ->
            val sb = StringBuilder()
            val mergedIds = LinkedHashSet<String>()
            val mergedStrokes = ArrayList<PersistedStrokeRecord>()
            var minLeft = Float.POSITIVE_INFINITY
            var minTop = Float.POSITIVE_INFINITY
            var maxBottom = Float.NEGATIVE_INFINITY
            var prevWasSingleListBlock = false

            for (item in group) {
                val role = item.blockRole.trim().lowercase()
                val normalizedText = enforceRoleFormattingPrefix(
                    normalizeInlineArrowsAndBullets(item.text),
                    role
                )
                if (normalizedText.isBlank()) continue
                val isListBlock = role == "list" || role == "bullet_list" || role == "numbered_list" ||
                    normalizedText.startsWith("• ")
                if (sb.isNotEmpty()) {
                    if (prevWasSingleListBlock && isListBlock) {
                        sb.append('\n')
                    } else {
                        sb.append("\n\n")
                    }
                }
                sb.append(normalizedText)
                prevWasSingleListBlock = isListBlock
                mergedIds.addAll(item.sourceStrokeIds)
                mergedStrokes.addAll(item.originalStrokes)
                minLeft = min(minLeft, item.bounds.leftPt)
                minTop = min(minTop, item.bounds.topPt)
                maxBottom = max(maxBottom, item.bounds.bottomPt)
            }
            val mergedText = sb.toString().trim()
            if (mergedText.isEmpty()) return@mapNotNull null

            val sectionLeft = if (minLeft.isFinite()) {
                minLeft.coerceIn(safePageLeft, max(safePageLeft, safePageRight - 200f))
            } else {
                safePageLeft
            }
            val snappedLeft = if (sectionLeft - safePageLeft <= 44f) safePageLeft else sectionLeft

            // Respect side-by-side obstacles sharing the same vertical span without cramping full-page flow
            var sectionRight = safePageRight
            for (obs in obstacles) {
                val verticalOverlap = min(maxBottom, obs.bottomPt) - max(minTop, obs.topPt)
                if (verticalOverlap > 12f && obs.leftPt > snappedLeft + 140f) {
                    sectionRight = min(sectionRight, obs.leftPt - 14f)
                }
            }
            val resolvedRight = sectionRight.coerceIn(snappedLeft + 140f, safePageRight)
            val resolvedTop = (if (minTop.isFinite()) minTop else safePageTop)
                .coerceIn(safePageTop, max(safePageTop, safePageBottom - 36f))

            DraftSection(
                topOriginPt = resolvedTop,
                leftPt = snappedLeft,
                rightPt = resolvedRight,
                text = mergedText,
                canonicalColorArgb = group.first().canonicalColorArgb,
                sourceStrokeIds = mergedIds.toList(),
                originalStrokes = mergedStrokes
            )
        }
        if (drafts.isEmpty()) return emptyList()

        // Try base body font sizes from aesthetic 14.5pt down to compact 9.5pt until entire page fits inside safePageBottom.
        val fontCandidates = floatArrayOf(14.5f, 13.5f, 12.5f, 11.5f, 10.5f, 9.5f)
        var bestResult: List<FormattedTextLayoutBlock>? = null

        for (candidateFontPt in fontCandidates) {
            val placed = ArrayList<FormattedTextLayoutBlock>(drafts.size)
            for (draft in drafts) {
                val widthPt = (draft.rightPt - draft.leftPt).coerceAtLeast(120f)
                val measuredHeight = measurer(draft.text, widthPt, candidateFontPt).coerceAtLeast(24f)
                var top = draft.topOriginPt.coerceAtLeast(safePageTop)

                // Push past any previous section
                placed.lastOrNull()?.let { prev ->
                    val minAllowedTop = prev.bounds.bottomPt + verticalGapPt
                    if (top < minAllowedTop) top = minAllowedTop
                }

                // Push past any overlapping wide obstacle that precedes this section
                for (obs in obstacles) {
                    val horizontalOverlap = min(obs.rightPt, draft.rightPt) - max(obs.leftPt, draft.leftPt)
                    if (horizontalOverlap > 24f && top < obs.bottomPt + verticalGapPt && top + measuredHeight > obs.topPt) {
                        if (obs.topPt >= top + 28f) {
                            // Obstacle sits below start: leave as-is unless colliding heavily
                        } else {
                            top = max(top, obs.bottomPt + verticalGapPt)
                        }
                    }
                }

                placed.add(
                    FormattedTextLayoutBlock(
                        bounds = DocRect(
                            leftPt = draft.leftPt,
                            topPt = top,
                            rightPt = draft.rightPt,
                            bottomPt = top + measuredHeight
                        ),
                        text = draft.text,
                        blockRole = "document",
                        canonicalColorArgb = draft.canonicalColorArgb,
                        sourceStrokeIds = draft.sourceStrokeIds,
                        originalStrokes = draft.originalStrokes,
                        fontSizePt = candidateFontPt
                    )
                )
            }

            // If overflowed page bottom, compactly pull blocks upward toward safePageTop
            val overflowPt = (placed.last().bounds.bottomPt - safePageBottom).coerceAtLeast(0f)
            if (overflowPt > 0f && obstacles.isEmpty()) {
                val maxPossiblePull = (placed.first().bounds.topPt - safePageTop).coerceAtLeast(0f)
                val actualPull = min(overflowPt, maxPossiblePull)
                if (actualPull > 0f) {
                    for (i in placed.indices) {
                        val b = placed[i].bounds
                        placed[i] = placed[i].copy(
                            bounds = DocRect(b.leftPt, b.topPt - actualPull, b.rightPt, b.bottomPt - actualPull)
                        )
                    }
                }
            }

            bestResult = placed
            if (placed.last().bounds.bottomPt <= safePageBottom + 0.5f) {
                break
            }
        }

        // Final hard invariant clamp so no block can ever leak beyond page bounds or between pages.
        val finalPlaced = bestResult ?: return emptyList()
        return finalPlaced.map { block ->
            val clampedTop = block.bounds.topPt.coerceIn(safePageTop, max(safePageTop, safePageBottom - 24f))
            val clampedBottom = block.bounds.bottomPt.coerceIn(clampedTop + 20f, safePageBottom)
            val clampedLeft = block.bounds.leftPt.coerceIn(safePageLeft, max(safePageLeft, safePageRight - 64f))
            val clampedRight = block.bounds.rightPt.coerceIn(clampedLeft + 64f, safePageRight)
            block.copy(
                bounds = DocRect(
                    leftPt = clampedLeft,
                    topPt = clampedTop,
                    rightPt = clampedRight,
                    bottomPt = clampedBottom
                )
            )
        }
    }

    /**
     * Clamps an arbitrary [DocRect] (e.g. formula or snapped geometric shape) strictly inside the
     * target page bounds so no AI-generated object spills into inter-page gaps.
     */
    fun clampRectWithinPage(
        rect: DocRect,
        pageWidthPt: Float,
        pageHeightPt: Float,
        marginPt: Float = 20f
    ): DocRect {
        val safeMargin = marginPt.coerceIn(8f, min(pageWidthPt, pageHeightPt) * 0.15f)
        val maxW = (pageWidthPt - 2f * safeMargin).coerceAtLeast(16f)
        val maxH = (pageHeightPt - 2f * safeMargin).coerceAtLeast(16f)
        val w = rect.widthPt.coerceIn(8f, maxW)
        val h = rect.heightPt.coerceIn(8f, maxH)
        val left = rect.leftPt.coerceIn(safeMargin, pageWidthPt - safeMargin - w)
        val top = rect.topPt.coerceIn(safeMargin, pageHeightPt - safeMargin - h)
        return DocRect(leftPt = left, topPt = top, rightPt = left + w, bottomPt = top + h)
    }

    /**
     * Attaches tiny leftover unconsumed ink strokes (e.g. detached Hungarian diacritics, `i`/`j`
     * dots, punctuation, or short crossbars <= 28 pt) within [maxDistancePt] of any recognized
     * text block into that text block's `sourceStrokeIds` and `originalStrokes` so stray marks
     * do not linger underneath clean formatted text (while single-click AI Undo restores all ink).
     */
    fun attachOrphanStrokesToTextBlocks(
        textBlocks: List<FormattedTextLayoutBlock>,
        allStrokes: List<PersistedStrokeRecord>,
        alreadyConsumedIds: MutableSet<String>,
        maxOrphanExtentPt: Float = 28f,
        maxDistancePt: Float = 22f
    ): List<FormattedTextLayoutBlock> {
        if (textBlocks.isEmpty()) return textBlocks
        val candidates = allStrokes.filter { s ->
            !alreadyConsumedIds.contains(s.id) &&
                s.bounds.widthPt <= maxOrphanExtentPt &&
                s.bounds.heightPt <= maxOrphanExtentPt
        }
        if (candidates.isEmpty()) return textBlocks

        val extraIdsPerBlock = Array(textBlocks.size) { ArrayList<String>() }
        val extraStrokesPerBlock = Array(textBlocks.size) { ArrayList<PersistedStrokeRecord>() }
        for (orphan in candidates) {
            val ox = orphan.bounds.centerXPt
            val oy = orphan.bounds.centerYPt
            var bestIdx = -1
            var bestDist = Float.POSITIVE_INFINITY
            for (idx in textBlocks.indices) {
                val b = textBlocks[idx].bounds
                val dx = when {
                    ox < b.leftPt -> b.leftPt - ox
                    ox > b.rightPt -> ox - b.rightPt
                    else -> 0f
                }
                val dy = when {
                    oy < b.topPt -> b.topPt - oy
                    oy > b.bottomPt -> oy - b.bottomPt
                    else -> 0f
                }
                val d = hypot(dx, dy)
                if (d <= maxDistancePt && d < bestDist) {
                    bestDist = d
                    bestIdx = idx
                }
            }
            if (bestIdx >= 0) {
                alreadyConsumedIds.add(orphan.id)
                extraIdsPerBlock[bestIdx].add(orphan.id)
                extraStrokesPerBlock[bestIdx].add(orphan)
            }
        }

        return textBlocks.mapIndexed { idx, block ->
            val extraIds = extraIdsPerBlock[idx]
            if (extraIds.isEmpty()) {
                block
            } else {
                block.copy(
                    sourceStrokeIds = block.sourceStrokeIds + extraIds,
                    originalStrokes = block.originalStrokes + extraStrokesPerBlock[idx]
                )
            }
        }
    }

    /**
     * Normalizes typographic hierarchy across text blocks, snaps nearby blocks onto clean column
     * left margins, widens cramped handwriting boxes up to [contentFrameRightPt] (stopping before
     * any side-by-side column), and pushes down vertically colliding blocks in the same column.
     */
    fun resolveNonOverlappingTextBlocks(
        blocks: List<FormattedTextLayoutBlock>,
        verticalGapPt: Float = 10f,
        contentFrameRightPt: Float? = null
    ): List<FormattedTextLayoutBlock> {
        if (blocks.isEmpty()) return emptyList()

        // 1. Estimate median body font size across non-heading/non-title blocks for visual consistency
        val bodyEstimates = ArrayList<Float>(blocks.size)
        for (b in blocks) {
            val role = b.blockRole.trim().lowercase()
            if (role != "heading" && role != "title") {
                val lines = b.text.lines().size.coerceAtLeast(1)
                val est = (b.bounds.heightPt / lines) * 0.66f
                bodyEstimates.add(est.coerceIn(13f, 20f))
            }
        }
        val medianBodyPt = if (bodyEstimates.isNotEmpty()) {
            val sorted = bodyEstimates.sorted()
            sorted[sorted.size / 2]
        } else {
            15f
        }
        val bodyFontPt = medianBodyPt.coerceIn(13f, 18f)
        val headingFontPt = (bodyFontPt * 1.18f).coerceIn(16f, 23f)
        val titleFontPt = (bodyFontPt * 1.34f).coerceIn(19f, 28f)

        // 2. Cluster blocks into shared left-margin columns (tolerating ~44pt handwriting wobble)
        val sortedByTop = blocks.sortedWith(compareBy<FormattedTextLayoutBlock> { it.bounds.topPt }.thenBy { it.bounds.leftPt })
        val columnLeftAnchors = ArrayList<Float>()
        val blockColumnIndices = IntArray(sortedByTop.size)
        for (i in sortedByTop.indices) {
            val rawLeft = sortedByTop[i].bounds.leftPt
            var bestCol = -1
            var bestDiff = Float.POSITIVE_INFINITY
            for (c in columnLeftAnchors.indices) {
                val diff = abs(rawLeft - columnLeftAnchors[c])
                if (diff <= 44f && diff < bestDiff) {
                    bestDiff = diff
                    bestCol = c
                }
            }
            if (bestCol < 0) {
                bestCol = columnLeftAnchors.size
                columnLeftAnchors.add(rawLeft)
            } else {
                // Keep column anchor aligned to the leftmost block edge in that column
                columnLeftAnchors[bestCol] = min(columnLeftAnchors[bestCol], rawLeft)
            }
            blockColumnIndices[i] = bestCol
        }

        val normalized = sortedByTop.mapIndexed { idx, b ->
            val role = b.blockRole.trim().lowercase()
            val cleanBase = normalizeInlineArrowsAndBullets(b.text)
            val cleanText = enforceRoleFormattingPrefix(cleanBase, role)
            val resolvedFontPt = when (role) {
                "title" -> titleFontPt
                "heading" -> headingFontPt
                else -> bodyFontPt
            }

            val baseColLeft = columnLeftAnchors[blockColumnIndices[idx]]
            val isListRole = role == "list" || role == "bullet_list" || role == "numbered_list"
            val snappedLeft = if (isListRole && b.bounds.leftPt - baseColLeft > 12f) {
                baseColLeft + 14f
            } else {
                baseColLeft
            }

            // Compute safe maximum right edge without intruding into another side-by-side column
            var columnMaxRight = max(b.bounds.rightPt, contentFrameRightPt ?: b.bounds.rightPt)
            for (otherIdx in sortedByTop.indices) {
                if (otherIdx == idx) continue
                val other = sortedByTop[otherIdx]
                val verticalOverlap = min(b.bounds.bottomPt, other.bounds.bottomPt) -
                    max(b.bounds.topPt, other.bounds.topPt)
                if (verticalOverlap > 6f && other.bounds.leftPt > snappedLeft + 48f) {
                    columnMaxRight = min(columnMaxRight, other.bounds.leftPt - 14f)
                }
            }

            val minComfortableWidth = max(b.bounds.rightPt - snappedLeft, 160f)
            val targetRight = max(b.bounds.rightPt, min(columnMaxRight, max(snappedLeft + minComfortableWidth, columnMaxRight)))
            val effectiveWidth = (targetRight - snappedLeft).coerceAtLeast(112f)

            val charWidthApprox = resolvedFontPt * 0.53f
            val charsPerLine = max(14, (effectiveWidth / charWidthApprox).toInt())
            var totalWrappedLines = 0
            for (line in cleanText.lines()) {
                val len = max(1, line.length)
                totalWrappedLines += ceil(len.toFloat() / charsPerLine.toFloat()).toInt().coerceAtLeast(1)
            }
            val lineHeightPt = resolvedFontPt * 1.38f
            val estimatedHeightPt = max(
                b.bounds.heightPt * 0.85f,
                totalWrappedLines * lineHeightPt + 8f
            )
            val adjustedBounds = DocRect(
                leftPt = snappedLeft,
                topPt = b.bounds.topPt,
                rightPt = snappedLeft + effectiveWidth,
                bottomPt = b.bounds.topPt + estimatedHeightPt
            )
            b.copy(
                bounds = adjustedBounds,
                text = cleanText,
                fontSizePt = resolvedFontPt
            )
        }

        // 3. Push down lower blocks when they share horizontal column territory and collide vertically
        val placed = ArrayList<FormattedTextLayoutBlock>(normalized.size)
        for (cur in normalized) {
            var candidate = cur
            for (prev in placed) {
                val overlapX = min(prev.bounds.rightPt, candidate.bounds.rightPt) -
                    max(prev.bounds.leftPt, candidate.bounds.leftPt)
                val minWidth = min(prev.bounds.widthPt, candidate.bounds.widthPt).coerceAtLeast(1f)
                if (overlapX > minWidth * 0.25f) {
                    val minAllowedTop = prev.bounds.bottomPt + verticalGapPt
                    if (candidate.bounds.topPt < minAllowedTop) {
                        val shiftY = minAllowedTop - candidate.bounds.topPt
                        candidate = candidate.copy(
                            bounds = DocRect(
                                leftPt = candidate.bounds.leftPt,
                                topPt = candidate.bounds.topPt + shiftY,
                                rightPt = candidate.bounds.rightPt,
                                bottomPt = candidate.bounds.bottomPt + shiftY
                            )
                        )
                    }
                }
            }
            placed.add(candidate)
        }
        return placed
    }

    private fun enforceRoleFormattingPrefix(text: String, role: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return trimmed
        return when (role) {
            "title" -> if (trimmed.startsWith("# ") || trimmed.startsWith("## ")) trimmed else "# $trimmed"
            "heading" -> if (trimmed.startsWith("# ") || trimmed.startsWith("## ")) trimmed else "## $trimmed"
            else -> trimmed
        }
    }

    /**
     * Converts common ASCII arrows (`->`, `=>`, `<->`) and leading markdown bullets (`- `, `* `)
     * into crisp Unicode symbols while preserving `# ` heading prefixes for renderer styling.
     */
    fun normalizeInlineArrowsAndBullets(rawText: String): String {
        return rawText.lines().joinToString("\n") { rawLine ->
            val trimmed = rawLine.trimEnd()
            val arrowNormalized = trimmed
                .replace("<->", "↔")
                .replace("-->", "→")
                .replace("->", "→")
                .replace("=>", "⇒")
                .replace("<-", "←")
            val trimmedStart = arrowNormalized.trimStart()
            when {
                trimmedStart.startsWith("- ") -> "• " + trimmedStart.drop(2)
                trimmedStart.startsWith("* ") -> "• " + trimmedStart.drop(2)
                else -> arrowNormalized
            }
        }.trim()
    }
}
