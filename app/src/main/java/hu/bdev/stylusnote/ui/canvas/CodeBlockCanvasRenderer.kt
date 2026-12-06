package hu.bdev.stylusnote.ui.canvas

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import hu.bdev.stylusnote.core.code.CodeSyntaxHighlighter
import hu.bdev.stylusnote.core.math.ColorLuminanceInverter
import hu.bdev.stylusnote.core.math.DocRect
import hu.bdev.stylusnote.domain.model.ClozeTapePattern
import hu.bdev.stylusnote.domain.model.PageObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

/**
 * Renders [PageObject.CodeBlockObject] zones directly onto an Android [Canvas] in document
 * coordinates (`PDF pt`). Runs in Layer 2b (under ink) without text reflow on resize so external
 * handwritten arrows and annotations stay anchored to the exact lines they point at.
 */
object CodeBlockCanvasRenderer {

    fun drawCodeBlock(
        canvas: Canvas,
        obj: PageObject.CodeBlockObject,
        isOledMode: Boolean
    ) {
        val rect = RectF(obj.bounds.leftPt, obj.bounds.topPt, obj.bounds.rightPt, obj.bounds.bottomPt)
        if (rect.width() < 12f || rect.height() < 12f) return

        val cornerRadius = 6f
        val saveCount = canvas.save()
        try {
            val deg = (obj.rotationRadians * 180.0 / PI).toFloat()
            if (abs(deg) > 0.01f) {
                canvas.rotate(deg, rect.centerX(), rect.centerY())
            }

            val clipPath = Path().apply {
                addRoundRect(rect, cornerRadius, cornerRadius, Path.Direction.CW)
            }
            canvas.clipPath(clipPath)

            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = CodeSyntaxHighlighter.cardBackgroundArgb(isOledMode)
            }
            canvas.drawRoundRect(rect, cornerRadius, cornerRadius, bgPaint)

            val headerHeight = (obj.fontSizePt * 1.85f).coerceIn(16f, minOf(26f, rect.height() * 0.45f))
            val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = CodeSyntaxHighlighter.cardHeaderArgb(isOledMode)
            }
            canvas.drawRect(rect.left, rect.top, rect.right, rect.top + headerHeight, headerPaint)

            // Header divider line
            val borderColor = CodeSyntaxHighlighter.cardBorderArgb(isOledMode)
            val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 0.7f
                color = borderColor
            }
            canvas.drawLine(rect.left, rect.top + headerHeight, rect.right, rect.top + headerHeight, linePaint)

            // Language pill badge in header
            val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = Typeface.MONOSPACE
                isFakeBoldText = true
                textSize = (headerHeight * 0.50f).coerceIn(6.5f, 10.5f)
                color = CodeSyntaxHighlighter.badgeTextArgb(isOledMode)
            }
            val badgeLabel = obj.language.badge
            val badgeTextW = badgeTextPaint.measureText(badgeLabel)
            val badgePadX = 5f
            val badgeH = headerHeight * 0.68f
            val badgeTop = rect.top + (headerHeight - badgeH) * 0.5f
            val badgeRect = RectF(
                rect.left + 6f,
                badgeTop,
                rect.left + 6f + badgeTextW + badgePadX * 2f,
                badgeTop + badgeH
            )
            val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = CodeSyntaxHighlighter.badgeBackgroundArgb(isOledMode)
            }
            canvas.drawRoundRect(badgeRect, 3.5f, 3.5f, badgeBgPaint)
            val badgeBaseline = badgeRect.centerY() - (badgeTextPaint.descent() + badgeTextPaint.ascent()) * 0.5f
            canvas.drawText(badgeLabel, badgeRect.left + badgePadX, badgeBaseline, badgeTextPaint)

            // Optional title next to badge
            val cleanTitle = obj.title.trim()
            if (cleanTitle.isNotEmpty() && badgeRect.right + 16f < rect.right - 6f) {
                val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    textSize = (headerHeight * 0.50f).coerceIn(7f, 10.5f)
                    color = if (isOledMode) 0xFFCBD5E1.toInt() else 0xFF334155.toInt()
                }
                val titleX = badgeRect.right + 7f
                val maxTitleW = (rect.right - 8f - titleX).coerceAtLeast(0f)
                val renderedTitle = truncateWithEllipsis(cleanTitle, titlePaint, maxTitleW)
                if (renderedTitle.isNotEmpty()) {
                    val titleBaseline = rect.top + headerHeight * 0.5f - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
                    canvas.drawText(renderedTitle, titleX, titleBaseline, titlePaint)
                }
            }

            // Code body (monospace, no wrapping/reflow so external annotations remain fixed)
            val bodyTop = rect.top + headerHeight + 5f
            val bodyBottom = rect.bottom - 5f
            if (bodyBottom > bodyTop + 4f) {
                canvas.save()
                canvas.clipRect(rect.left + 2f, bodyTop - 2f, rect.right - 3f, bodyBottom + 2f)

                val fontSize = obj.fontSizePt.coerceIn(7.5f, 22f)
                val codePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = Typeface.MONOSPACE
                    textSize = fontSize
                }
                val lineHeight = fontSize * 1.42f
                val tokenizedLines = CodeSyntaxHighlighter.tokenizeDocument(
                    code = obj.codeText.ifEmpty { defaultPlaceholderFor(obj.language) },
                    language = obj.language
                )

                val gutterDigits = max(2, tokenizedLines.size.toString().length)
                val charW = codePaint.measureText("0")
                val gutterWidth = if (obj.showLineNumbers) gutterDigits * charW + 10f else 0f
                val codeStartX = rect.left + 7f + gutterWidth

                if (obj.showLineNumbers && gutterWidth > 0f && rect.left + 7f + gutterWidth < rect.right) {
                    val gutterRulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = 0.55f
                        color = borderColor
                    }
                    val ruleX = rect.left + 5f + gutterWidth - 3f
                    canvas.drawLine(ruleX, bodyTop - 2f, ruleX, bodyBottom, gutterRulePaint)
                }

                val gutterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = Typeface.MONOSPACE
                    textSize = fontSize * 0.88f
                    textAlign = Paint.Align.RIGHT
                    color = CodeSyntaxHighlighter.gutterTextArgb(isOledMode)
                }

                val maxVisibleLines = ceil(((bodyBottom - bodyTop) / lineHeight).toDouble()).toInt().coerceAtLeast(1)
                val maxDrawCount = minOf(tokenizedLines.size, maxVisibleLines + 1)

                var baselineY = bodyTop - codePaint.ascent()
                for (lineIdx in 0 until maxDrawCount) {
                    if (baselineY - codePaint.descent() > bodyBottom + lineHeight) break
                    if (obj.showLineNumbers) {
                        val numX = rect.left + 5f + gutterWidth - 6f
                        canvas.drawText((lineIdx + 1).toString(), numX, baselineY, gutterPaint)
                    }
                    var cursorX = codeStartX
                    val tokens = tokenizedLines[lineIdx]
                    for (tIdx in 0 until tokens.size) {
                        if (cursorX >= rect.right - 3f) break
                        val token = tokens[tIdx]
                        if (token.text.isEmpty()) continue
                        codePaint.color = CodeSyntaxHighlighter.tokenColorArgb(token.type, isOledMode)
                        val expanded = token.text.replace("\t", "    ")
                        canvas.drawText(expanded, cursorX, baselineY, codePaint)
                        cursorX += codePaint.measureText(expanded)
                    }
                    baselineY += lineHeight
                }
                canvas.restore()
            }

            // Crisp outer border on top
            val outerBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 0.9f
                color = borderColor
            }
            canvas.drawRoundRect(rect, cornerRadius, cornerRadius, outerBorderPaint)
        } finally {
            canvas.restoreToCount(saveCount)
        }
    }

    private fun truncateWithEllipsis(text: String, paint: Paint, maxWidth: Float): String {
        if (maxWidth <= 4f) return ""
        if (paint.measureText(text) <= maxWidth) return text
        val ellipsis = "…"
        var low = 0
        var high = text.length
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (paint.measureText(text.substring(0, mid) + ellipsis) <= maxWidth) {
                low = mid
            } else {
                high = mid - 1
            }
        }
        return if (low <= 0) "" else text.substring(0, low) + ellipsis
    }

    private fun defaultPlaceholderFor(language: hu.bdev.stylusnote.core.code.CodeLanguage): String =
        when (language) {
            hu.bdev.stylusnote.core.code.CodeLanguage.SQL -> "-- Üres SQL blokk"
            hu.bdev.stylusnote.core.code.CodeLanguage.PYTHON -> "# Üres Python blokk"
            hu.bdev.stylusnote.core.code.CodeLanguage.JS_TS -> "// Üres JS/TS blokk"
            hu.bdev.stylusnote.core.code.CodeLanguage.CSHARP -> "// Üres C# blokk"
        }
}

/**
 * Shared renderer for [PageObject.ClozeTapeObject] (Layer 5b masking tape), used across
 * live Compose overlay cards, drag previews, PDF exports, and page thumbnails.
 */
object ClozeTapeCanvasRenderer {

    fun drawClozeTape(
        canvas: Canvas,
        bounds: DocRect,
        canonicalColorArgb: Int,
        patternStyle: ClozeTapePattern,
        rotationRadians: Float,
        label: String,
        isOledMode: Boolean,
        isRevealed: Boolean = false
    ) {
        val rect = RectF(bounds.leftPt, bounds.topPt, bounds.rightPt, bounds.bottomPt)
        if (rect.width() < 4f || rect.height() < 4f) return

        val displayBase = if (isOledMode) {
            ColorLuminanceInverter.invertArgbLuminance(canonicalColorArgb)
        } else {
            canonicalColorArgb
        }
        val radius = minOf(4f, rect.height() * 0.22f)
        val saveCount = canvas.save()
        try {
            val deg = (rotationRadians * 180.0 / PI).toFloat()
            if (abs(deg) > 0.01f) {
                canvas.rotate(deg, rect.centerX(), rect.centerY())
            }

            if (isRevealed) {
                // Faint translucent outline + peel hint so masked content underneath stays clear.
                val revealedFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    color = displayBase
                    alpha = 26
                }
                canvas.drawRoundRect(rect, radius, radius, revealedFill)

                val dashedBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 1.1f
                    color = darkenArgb(displayBase, 0.35f)
                    alpha = 185
                    pathEffect = android.graphics.DashPathEffect(floatArrayOf(4f, 3f), 0f)
                }
                canvas.drawRoundRect(rect, radius, radius, dashedBorder)
                return
            }

            val clipPath = Path().apply {
                addRoundRect(rect, radius, radius, Path.Direction.CW)
            }
            canvas.clipPath(clipPath)

            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = displayBase
                alpha = 248
            }
            canvas.drawRoundRect(rect, radius, radius, fillPaint)

            val accentArgb = if (isColorDark(displayBase)) {
                Color.argb(72, 255, 255, 255)
            } else {
                Color.argb(46, 15, 23, 42)
            }

            when (patternStyle) {
                ClozeTapePattern.SOLID -> Unit
                ClozeTapePattern.DIAGONAL_STRIPES -> {
                    val stripePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = max(1.6f, rect.height() * 0.14f).coerceAtMost(4.5f)
                        color = accentArgb
                    }
                    val spacing = max(7f, rect.height() * 0.45f).coerceAtMost(14f)
                    val h = rect.height()
                    var x = rect.left - h
                    while (x < rect.right + h) {
                        canvas.drawLine(x, rect.bottom, x + h, rect.top, stripePaint)
                        x += spacing
                    }
                }
                ClozeTapePattern.DOTS -> {
                    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.FILL
                        color = accentArgb
                    }
                    val step = max(6f, rect.height() * 0.42f).coerceAtMost(11f)
                    val dotR = max(0.8f, step * 0.14f).coerceAtMost(1.8f)
                    var row = 0
                    var y = rect.top + step * 0.5f
                    while (y < rect.bottom - 1f) {
                        val xOffset = if (row % 2 == 1) step * 0.5f else 0f
                        var x = rect.left + step * 0.4f + xOffset
                        while (x < rect.right - 1f) {
                            canvas.drawCircle(x, y, dotR, dotPaint)
                            x += step
                        }
                        y += step
                        row++
                    }
                }
            }

            if (label.isNotBlank() && rect.width() > 28f && rect.height() >= 10f) {
                val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    textSize = (rect.height() * 0.48f).coerceIn(6.5f, 11f)
                    color = if (isColorDark(displayBase)) 0xFFF8FAFC.toInt() else 0xFF1E293B.toInt()
                    textAlign = Paint.Align.CENTER
                }
                val baseline = rect.centerY() - (labelPaint.descent() + labelPaint.ascent()) * 0.5f
                canvas.drawText(label.trim(), rect.centerX(), baseline, labelPaint)
            }

            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 0.85f
                color = darkenArgb(displayBase, 0.25f)
            }
            canvas.drawRoundRect(rect, radius, radius, borderPaint)
        } finally {
            canvas.restoreToCount(saveCount)
        }
    }

    private fun isColorDark(argb: Int): Boolean {
        val r = Color.red(argb) / 255f
        val g = Color.green(argb) / 255f
        val b = Color.blue(argb) / 255f
        val lum = 0.2126f * r + 0.7152f * g + 0.0722f * b
        return lum < 0.45f
    }

    private fun darkenArgb(argb: Int, factor: Float): Int {
        val a = Color.alpha(argb)
        val r = (Color.red(argb) * (1f - factor)).toInt().coerceIn(0, 255)
        val g = (Color.green(argb) * (1f - factor)).toInt().coerceIn(0, 255)
        val b = (Color.blue(argb) * (1f - factor)).toInt().coerceIn(0, 255)
        return Color.argb(a, r, g, b)
    }
}

/**
 * Shared vector grid renderer for [PageObject.TableObject] (Layer 2b, under ink) and the
 * pre-placement [PendingTableDraftOverlay] preview.
 */
object TableCanvasRenderer {

    fun drawTable(
        canvas: Canvas,
        obj: PageObject.TableObject,
        isOledMode: Boolean
    ) {
        drawTable(
            canvas = canvas,
            bounds = obj.bounds,
            rows = obj.rows,
            columns = obj.columns,
            borderStrokeWidthPt = obj.borderStrokeWidthPt,
            canonicalBorderColorArgb = obj.canonicalBorderColorArgb,
            hasHeaderRow = obj.hasHeaderRow,
            isOledMode = isOledMode,
            rowHeightsPt = obj.rowHeightsPt,
            colWidthsPt = obj.colWidthsPt
        )
    }

    fun drawTable(
        canvas: Canvas,
        bounds: DocRect,
        rows: Int,
        columns: Int,
        borderStrokeWidthPt: Float,
        canonicalBorderColorArgb: Int,
        hasHeaderRow: Boolean,
        isOledMode: Boolean,
        rowHeightsPt: List<Float> = emptyList(),
        colWidthsPt: List<Float> = emptyList()
    ) {
        val safeRows = rows.coerceIn(PageObject.TableObject.MIN_ROWS, PageObject.TableObject.MAX_ROWS)
        val safeCols = columns.coerceIn(PageObject.TableObject.MIN_COLS, PageObject.TableObject.MAX_COLS)
        val rect = RectF(bounds.leftPt, bounds.topPt, bounds.rightPt, bounds.bottomPt)
        if (rect.width() < 4f || rect.height() < 4f) return

        val displayColor = if (isOledMode) {
            ColorLuminanceInverter.invertArgbLuminance(canonicalBorderColorArgb)
        } else {
            canonicalBorderColorArgb
        }
        val strokePt = borderStrokeWidthPt.coerceIn(0.4f, 6f)
        val rowBoundariesY = resolveBoundaryCoords(rect.top, rect.bottom, safeRows, rowHeightsPt)
        val colBoundariesX = resolveBoundaryCoords(rect.left, rect.right, safeCols, colWidthsPt)

        // Optional header-row tint rendered cleanly beneath ink
        if (hasHeaderRow && safeRows >= 2) {
            val headerTint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = displayColor
                alpha = if (isOledMode) 36 else 22
            }
            canvas.drawRect(rect.left, rect.top, rect.right, rowBoundariesY[1], headerTint)
        }

        val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (strokePt * 0.85f).coerceAtLeast(0.4f)
            color = displayColor
            alpha = 205
        }
        val headerDividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (strokePt * 1.2f).coerceIn(0.6f, 6f)
            color = displayColor
        }

        // Horizontal interior dividers
        for (r in 1 until safeRows) {
            val y = rowBoundariesY[r]
            val paint = if (hasHeaderRow && safeRows >= 2 && r == 1) headerDividerPaint else innerPaint
            canvas.drawLine(rect.left, y, rect.right, y, paint)
        }

        // Vertical interior dividers
        for (c in 1 until safeCols) {
            val x = colBoundariesX[c]
            canvas.drawLine(x, rect.top, x, rect.bottom, innerPaint)
        }

        // Crisp outer frame
        val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = strokePt
            strokeJoin = Paint.Join.MITER
            strokeCap = Paint.Cap.SQUARE
            color = displayColor
        }
        canvas.drawRect(rect, outerPaint)
    }

    private fun resolveBoundaryCoords(
        startCoord: Float,
        endCoord: Float,
        count: Int,
        rawSizesPt: List<Float>
    ): FloatArray {
        val total = endCoord - startCoord
        val coords = FloatArray(count + 1)
        coords[0] = startCoord
        if (rawSizesPt.size == count && rawSizesPt.all { it > 1f }) {
            val rawSum = rawSizesPt.sum().coerceAtLeast(1f)
            val norm = total / rawSum
            var acc = startCoord
            for (i in 0 until count) {
                acc += rawSizesPt[i] * norm
                coords[i + 1] = if (i == count - 1) endCoord else acc
            }
        } else {
            val step = total / count.toFloat()
            for (i in 1..count) {
                coords[i] = if (i == count) endCoord else startCoord + i * step
            }
        }
        return coords
    }
}

/**
 * Shared native Android [Canvas] renderer for collapsed [PageObject.InkCalloutObject] margin badges
 * (and optional inline stroke thumbnail preview), used by both PDF vector export and page thumbnails.
 */
object InkCalloutCanvasRenderer {
    fun drawBadge(
        canvas: Canvas,
        obj: PageObject.InkCalloutObject,
        isOledMode: Boolean
    ) {
        val rect = RectF(obj.bounds.leftPt, obj.bounds.topPt, obj.bounds.rightPt, obj.bounds.bottomPt)
        if (rect.width() < 8f || rect.height() < 8f) return

        // Keep saturated badge colors vivid in both Light and OLED modes; map dark/gray legacy badges to amber.
        val vibrantBase = PageObject.InkCalloutObject.resolveVibrantBadgeColor(obj.badgeColorArgb)
        val topHighlightColor = lightenArgb(vibrantBase, 0.30f)
        val rimDarkColor = darkenArgb(vibrantBase, 0.24f)

        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = if (isOledMode) 0x66000000 else 0x260F172A
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                rect.left,
                rect.top,
                rect.right,
                rect.bottom,
                topHighlightColor,
                vibrantBase,
                Shader.TileMode.CLAMP
            )
        }
        val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = 0x55FFFFFF
        }
        val outerBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.25f
            color = if (isOledMode) 0xFFF8FAFC.toInt() else rimDarkColor
            alpha = if (isOledMode) 235 else 175
        }
        val innerWhiteRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 0.85f
            color = 0x99FFFFFF.toInt()
        }
        val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (minOf(rect.width(), rect.height()) * 0.095f).coerceIn(1.2f, 2.2f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = 0xFFFFFFFF.toInt()
        }
        val glyphFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = 0xFFFFFFFF.toInt()
        }

        val cx = rect.centerX()
        val cy = rect.centerY()
        val s = minOf(rect.width(), rect.height())
        val shadowOffset = (s * 0.07f).coerceIn(0.9f, 2.0f)

        when (obj.badgeStyle) {
            PageObject.CalloutBadgeStyle.BUBBLE -> {
                val r = (s * 0.30f).coerceIn(4f, 8.5f)
                val body = RectF(rect.left + 0.6f, rect.top + 0.6f, rect.right - 0.6f, rect.bottom - s * 0.14f)
                val bubblePath = Path().apply {
                    addRoundRect(body, r, r, Path.Direction.CW)
                    val tailX = body.left + body.width() * 0.28f
                    moveTo(tailX, body.bottom - 1.2f)
                    lineTo(tailX - s * 0.13f, rect.bottom - 0.5f)
                    lineTo(tailX + s * 0.19f, body.bottom - 1.2f)
                    close()
                }
                canvas.save()
                canvas.translate(0f, shadowOffset)
                canvas.drawPath(bubblePath, shadowPaint)
                canvas.restore()

                canvas.drawPath(bubblePath, fillPaint)
                val sheenRect = RectF(
                    body.left + body.width() * 0.12f,
                    body.top + body.height() * 0.09f,
                    body.right - body.width() * 0.12f,
                    body.top + body.height() * 0.36f
                )
                canvas.drawRoundRect(sheenRect, r * 0.6f, r * 0.6f, glossPaint)
                canvas.drawRoundRect(body, r, r, innerWhiteRingPaint)
                canvas.drawPath(bubblePath, outerBorderPaint)

                val padX = body.width() * 0.24f
                val y1 = body.top + body.height() * 0.40f
                val y2 = body.top + body.height() * 0.65f
                canvas.drawLine(body.left + padX, y1, body.right - padX, y1, glyphPaint)
                canvas.drawLine(body.left + padX, y2, body.right - padX * 1.35f, y2, glyphPaint)
            }
            PageObject.CalloutBadgeStyle.PIN -> {
                val rad = s * 0.44f
                canvas.drawCircle(cx, cy + shadowOffset, rad, shadowPaint)
                canvas.drawCircle(cx, cy, rad, fillPaint)
                canvas.drawCircle(cx, cy - rad * 0.32f, rad * 0.55f, glossPaint)
                canvas.drawCircle(cx, cy, (rad - 0.9f).coerceAtLeast(1f), innerWhiteRingPaint)
                canvas.drawCircle(cx, cy, rad, outerBorderPaint)
                val headR = s * 0.16f
                canvas.drawCircle(cx, cy - s * 0.08f, headR, glyphFill)
                canvas.drawLine(cx, cy + s * 0.04f, cx, cy + s * 0.27f, glyphPaint)
            }
            PageObject.CalloutBadgeStyle.BOOKMARK -> {
                val insetX = rect.width() * 0.13f
                val insetY = rect.height() * 0.07f
                val l = rect.left + insetX
                val r = rect.right - insetX
                val t = rect.top + insetY
                val b = rect.bottom - insetY
                val ribbon = Path().apply {
                    moveTo(l, t)
                    lineTo(r, t)
                    lineTo(r, b)
                    lineTo(cx, b - s * 0.24f)
                    lineTo(l, b)
                    close()
                }
                canvas.save()
                canvas.translate(0f, shadowOffset)
                canvas.drawPath(ribbon, shadowPaint)
                canvas.restore()
                canvas.drawPath(ribbon, fillPaint)
                canvas.drawPath(ribbon, outerBorderPaint)
                val innerPad = (r - l) * 0.23f
                canvas.drawLine(l + innerPad, t + (b - t) * 0.32f, r - innerPad, t + (b - t) * 0.32f, glyphPaint)
                canvas.drawLine(l + innerPad, t + (b - t) * 0.52f, r - innerPad * 1.3f, t + (b - t) * 0.52f, glyphPaint)
            }
            PageObject.CalloutBadgeStyle.STAR -> {
                val rad = s * 0.44f
                canvas.drawCircle(cx, cy + shadowOffset, rad, shadowPaint)
                canvas.drawCircle(cx, cy, rad, fillPaint)
                canvas.drawCircle(cx, cy - rad * 0.32f, rad * 0.55f, glossPaint)
                canvas.drawCircle(cx, cy, (rad - 0.9f).coerceAtLeast(1f), innerWhiteRingPaint)
                canvas.drawCircle(cx, cy, rad, outerBorderPaint)
                val starPath = Path()
                val outerR = s * 0.26f
                val innerR = outerR * 0.45f
                for (i in 0 until 10) {
                    val angle = (-PI / 2.0 + i * PI / 5.0)
                    val radius = if (i % 2 == 0) outerR else innerR
                    val px = cx + (radius * kotlin.math.cos(angle)).toFloat()
                    val py = cy + (radius * kotlin.math.sin(angle)).toFloat()
                    if (i == 0) starPath.moveTo(px, py) else starPath.lineTo(px, py)
                }
                starPath.close()
                canvas.drawPath(starPath, glyphFill)
            }
        }

        // Cheerful emerald badge dot in top-right corner when note contains handwritten ink strokes
        if (obj.strokes.isNotEmpty()) {
            val dotR = (s * 0.13f).coerceIn(2.2f, 3.8f)
            val dotX = rect.right - dotR * 1.05f
            val dotY = rect.top + dotR * 1.05f
            val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = 0xFFFFFFFF.toInt()
            }
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = 0xFF10B981.toInt()
            }
            canvas.drawCircle(dotX, dotY, dotR + 0.9f, ringPaint)
            canvas.drawCircle(dotX, dotY, dotR, dotPaint)
        }
    }

    private fun lightenArgb(argb: Int, factor: Float): Int {
        val a = Color.alpha(argb)
        val r = (Color.red(argb) + (255 - Color.red(argb)) * factor).toInt().coerceIn(0, 255)
        val g = (Color.green(argb) + (255 - Color.green(argb)) * factor).toInt().coerceIn(0, 255)
        val b = (Color.blue(argb) + (255 - Color.blue(argb)) * factor).toInt().coerceIn(0, 255)
        return Color.argb(a, r, g, b)
    }

    private fun darkenArgb(argb: Int, factor: Float): Int {
        val a = Color.alpha(argb)
        val r = (Color.red(argb) * (1f - factor)).toInt().coerceIn(0, 255)
        val g = (Color.green(argb) * (1f - factor)).toInt().coerceIn(0, 255)
        val b = (Color.blue(argb) * (1f - factor)).toInt().coerceIn(0, 255)
        return Color.argb(a, r, g, b)
    }
}
