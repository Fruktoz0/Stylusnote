package hu.bdev.stylusnote.ui.canvas

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.util.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Functions
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.ink.brush.InputToolType
import androidx.ink.strokes.Stroke as InkStroke
import hu.bdev.stylusnote.core.ai.FormattedTextLayoutBlock
import hu.bdev.stylusnote.core.ai.FunctionEvaluator
import hu.bdev.stylusnote.core.ai.FunctionParseException
import hu.bdev.stylusnote.core.ai.GeminiClient
import hu.bdev.stylusnote.core.ai.HandwritingFormatGeometry
import hu.bdev.stylusnote.core.ai.LiveMathSuggestionEngine
import hu.bdev.stylusnote.core.ai.UserInitiatedAiTrigger
import hu.bdev.stylusnote.core.code.CodeLanguage
import hu.bdev.stylusnote.core.hardware.StylusPointSample
import hu.bdev.stylusnote.core.hardware.toStrokeInputBatch
import hu.bdev.stylusnote.core.math.CanvasTransformMatrix
import hu.bdev.stylusnote.core.math.ColorLuminanceInverter
import hu.bdev.stylusnote.core.math.DocPoint
import hu.bdev.stylusnote.core.math.DocRect
import hu.bdev.stylusnote.core.math.ScreenPoint
import hu.bdev.stylusnote.core.math.GeometricShapeRenderer
import hu.bdev.stylusnote.core.math.RecognizedShapeType
import hu.bdev.stylusnote.core.math.ShapeMeta
import hu.bdev.stylusnote.core.math.ShapeRecognizer
import hu.bdev.stylusnote.data.export.StrokeOutlineExtractor
import hu.bdev.stylusnote.data.local.StrokeBinarySerializer
import hu.bdev.stylusnote.data.local.StrokeJournal
import hu.bdev.stylusnote.domain.model.AffineTransform2D
import hu.bdev.stylusnote.domain.model.BrushConfig
import hu.bdev.stylusnote.domain.model.ClozeTapePattern
import hu.bdev.stylusnote.domain.model.ObjectAttachmentGeometry
import hu.bdev.stylusnote.domain.model.OcrLanguageTag
import hu.bdev.stylusnote.domain.model.PageObject
import hu.bdev.stylusnote.domain.model.PersistedStrokeRecord
import hu.bdev.stylusnote.domain.model.StrokeLayerType
import hu.bdev.stylusnote.domain.repository.CanvasStateHolder
import hu.bdev.stylusnote.ui.theme.HandwritingFontFamily
import hu.bdev.stylusnote.ui.theme.LocalStylusSurfacePalette
import org.json.JSONObject
import ru.noties.jlatexmath.JLatexMathDrawable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Structural + optional native `jlatexmath-android` syntax validator for Gemini LaTeX outputs
 * (Section 2 & 6). Malformed formulas fail safely without replacing handwriting strokes.
 */
object LatexSyntaxValidator {

    data class ValidationOutcome(
        val isValid: Boolean,
        val normalizedLatex: String,
        val errorMessageHu: String? = null
    )

    fun validate(rawLatex: String, context: Context? = null): ValidationOutcome {
        val normalized = stripMathDelimiters(rawLatex)
        if (normalized.isEmpty()) {
            return ValidationOutcome(false, "", "Üres LaTeX kimenet érkezett.")
        }
        val structuralError = validateStructuralSyntax(normalized)
        if (structuralError != null) {
            return ValidationOutcome(false, normalized, structuralError)
        }
        if (context != null) {
            try {
                // Verify directly against native JLaTeXMath parser (WebView forbidden per Section 1).
                JLatexMathDrawable.builder(normalized)
                    .textSize(36f)
                    .color(AndroidColor.BLACK)
                    .build()
            } catch (t: Throwable) {
                return ValidationOutcome(
                    isValid = false,
                    normalizedLatex = normalized,
                    errorMessageHu = "Hibás LaTeX szintaxis: ${t.message ?: "nem renderelhető képlet"}"
                )
            }
        }
        return ValidationOutcome(isValid = true, normalizedLatex = normalized)
    }

    internal fun stripMathDelimiters(raw: String): String {
        var s = GeminiClient.stripMarkdownCodeFences(raw).trim()
        if (s.startsWith("$$") && s.endsWith("$$") && s.length >= 4) {
            s = s.substring(2, s.length - 2).trim()
        } else if (s.startsWith("$") && s.endsWith("$") && s.length >= 2) {
            s = s.substring(1, s.length - 1).trim()
        } else if (s.startsWith("\\(") && s.endsWith("\\)") && s.length >= 4) {
            s = s.substring(2, s.length - 2).trim()
        } else if (s.startsWith("\\[") && s.endsWith("\\]") && s.length >= 4) {
            s = s.substring(2, s.length - 2).trim()
        }
        return s
    }

    private fun validateStructuralSyntax(latex: String): String? {
        var braceBalance = 0
        var i = 0
        while (i < latex.length) {
            val ch = latex[i]
            if (ch == '\\') {
                if (i == latex.lastIndex) {
                    return "Befejezetlen LaTeX escape '\\' a képlet végén."
                }
                i += 2
                continue
            }
            if (ch == '{') {
                braceBalance++
            } else if (ch == '}') {
                braceBalance--
                if (braceBalance < 0) {
                    return "Páratlan '}' kapcsos zárójel a LaTeX képletben."
                }
            }
            i++
        }
        if (braceBalance != 0) {
            return "Lezáratlan '{' kapcsos zárójel a LaTeX képletben."
        }

        // Verify matching \begin{...} / \end{...} environments
        val envStack = ArrayDeque<String>()
        for (match in ENV_REGEX.findAll(latex)) {
            val kind = match.groupValues[1]
            val envName = match.groupValues[2]
            if (kind == "begin") {
                envStack.addLast(envName)
            } else {
                val top = envStack.removeLastOrNull()
                if (top != envName) {
                    return "Eltérő LaTeX környezet: '\\end{$envName}'."
                }
            }
        }
        if (envStack.isNotEmpty()) {
            return "Lezáratlan '\\begin{${envStack.last()}}' környezet."
        }

        // Verify common two-argument commands like \frac{...}{...} have both groups
        var fracSearchIdx = 0
        while (true) {
            val idx = latex.indexOf("\\frac", fracSearchIdx)
            if (idx < 0) break
            val afterCmd = idx + 5
            if (afterCmd < latex.length && latex[afterCmd].isLetter()) {
                fracSearchIdx = afterCmd
                continue
            }
            val endFirst = consumeBraceGroup(latex, afterCmd)
                ?: return "Hiányos '\\frac' számláló a LaTeX képletben."
            consumeBraceGroup(latex, endFirst)
                ?: return "Hiányos '\\frac' nevező a LaTeX képletben."
            fracSearchIdx = endFirst
        }

        return null
    }

    private fun consumeBraceGroup(src: String, startIndex: Int): Int? {
        var pos = startIndex
        while (pos < src.length && src[pos].isWhitespace()) pos++
        if (pos >= src.length) return null
        if (src[pos] != '{') return null
        var depth = 0
        while (pos < src.length) {
            val ch = src[pos]
            if (ch == '\\') {
                pos += 2
                continue
            }
            if (ch == '{') depth++
            else if (ch == '}') {
                depth--
                if (depth == 0) return pos + 1
            }
            pos++
        }
        return null
    }

    private val ENV_REGEX = Regex("""\\(begin|end)\{([a-zA-Z*]+)\}""")
}

sealed interface LatexConversionResult {
    data class Success(
        val latexObject: PageObject.LatexObject,
        val modelIdUsed: String,
        val modelSwitchedNoticeHu: String?
    ) : LatexConversionResult

    data class InvalidLatexError(val messageHu: String) : LatexConversionResult
}

sealed interface LassoAutoFormatResult {
    data class Success(
        val noticeHu: String,
        val createdObjectId: String? = null
    ) : LassoAutoFormatResult

    data class Failure(val messageHu: String) : LassoAutoFormatResult
}

data class PageFormatSummary(
    val formattedTextCount: Int,
    val formattedFormulaCount: Int,
    val formattedShapeCount: Int,
    val modelIdUsed: String? = null
)

/**
 * Orchestrates Lasso -> canonical light-mode Bitmap -> Gemini JSON -> native JLaTeXMath validation ->
 * atomic [CanvasAction.CompositeAction] stroke replacement and step-by-step derivation cards
 * (Section 6).
 */
object HandwritingToLatexConverter {

    /**
     * Always renders strokes onto a pure white background with their canonical light-mode colors
     * (never OLED-inverted) before submission to Gemini (Section 6).
     */
    fun renderStrokesToCanonicalLightBitmap(
        strokes: List<PersistedStrokeRecord>,
        targetLongEdgePx: Int = GeminiClient.DEFAULT_INLINE_IMAGE_LONG_EDGE_PX
    ): Bitmap {
        require(strokes.isNotEmpty()) { "Legalább egy vonás szükséges a bitmap előállításához." }

        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (s in strokes) {
            val pad = s.sizePt
            minX = min(minX, s.bounds.leftPt - pad)
            minY = min(minY, s.bounds.topPt - pad)
            maxX = max(maxX, s.bounds.rightPt + pad)
            maxY = max(maxY, s.bounds.bottomPt + pad)
        }

        val docW = (maxX - minX).coerceAtLeast(24f) + 24f
        val docH = (maxY - minY).coerceAtLeast(24f) + 24f
        val originX = minX - 12f
        val originY = minY - 12f

        val longDoc = max(docW, docH)
        val clampedLongPx = targetLongEdgePx.coerceIn(
            GeminiClient.MIN_INLINE_IMAGE_LONG_EDGE_PX,
            GeminiClient.MAX_INLINE_IMAGE_LONG_EDGE_PX
        )
        val scale = clampedLongPx.toFloat() / longDoc
        val bmpW = (docW * scale).roundToInt().coerceIn(64, clampedLongPx)
        val bmpH = (docH * scale).roundToInt().coerceIn(64, clampedLongPx)

        val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(bitmap)
        canvas.drawColor(AndroidColor.WHITE)

        canvas.save()
        canvas.scale(scale, scale)
        canvas.translate(-originX, -originY)

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }

        for (record in strokes.sortedBy { it.zOrder }) {
            val effectiveStrokePt = if (record.layer == StrokeLayerType.HIGHLIGHTER) {
                record.sizePt
            } else {
                max(record.sizePt, 2.2f)
            }
            val loops = StrokeOutlineExtractor.buildAnalyticalStrokeOutlineLoops(
                samples = record.samples,
                baseSizePt = effectiveStrokePt,
                toolType = record.brushConfig.toolType
            )
            val path = StrokeOutlineExtractor.loopsToAndroidPath(loops)
            if (path.isEmpty) continue
            // Render in canonical light ink color with high contrast for reliable math OCR.
            fillPaint.color = canonicalDarkExportInk(record.canonicalColorArgb)
            canvas.drawPath(path, fillPaint)
        }
        canvas.restore()
        return bitmap
    }

    suspend fun convertLassoToLatex(
        selectedStrokes: List<PersistedStrokeRecord>,
        geminiClient: GeminiClient,
        canvasStateHolder: CanvasStateHolder,
        context: Context? = null,
        journalSink: StrokeJournal? = null
    ): LatexConversionResult {
        if (selectedStrokes.isEmpty()) {
            return LatexConversionResult.InvalidLatexError("Nincs kijelölt kézírási vonás.")
        }

        val bitmap = renderStrokesToCanonicalLightBitmap(selectedStrokes)
        val pngBytes = try {
            GeminiClient.prepareInlinePngBytes(bitmap)
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }

        val response = geminiClient.generateContent(
            trigger = UserInitiatedAiTrigger.LASSO_TO_LATEX,
            promptText = "Alakítsd át a képen látható kézzel írt matematikai kifejezést pontos, szabványos LaTeX kóddá " +
                "(tört: \\frac{a}{b}, hatvány: x^{n}, index: a_{i}, gyök: \\sqrt{x}, integrál: \\int_{a}^{b}, szumma: \\sum_{i=1}^{n}, " +
                "görög betűk, egyenlőtlenségek, egyenletrendszer/mátrix). Kizárólag érvényes JSON objektumot adj vissza egyetlen \"latex\" szöveges mezővel, " +
                "a képen ténylegesen látható matematikai tartalommal.",
            inlinePngImages = listOf(pngBytes),
            responseMimeType = "application/json",
            responseSchemaJson = LATEX_RESPONSE_SCHEMA,
            systemInstruction = "Precíz matematikai kézírás-LaTeX konvertáló vagy. Csak azt írd le, ami a képen ténylegesen szerepel; " +
                "soha ne találj ki példaképletet. Mindig egyetlen {\"latex\": \"...\"} JSON objektummal válaszolj."
        )

        val extracted = GeminiClient.extractJsonStringField(response.text, "latex")
            ?: GeminiClient.stripMarkdownCodeFences(response.text)

        val validation = LatexSyntaxValidator.validate(extracted, context)
        if (!validation.isValid) {
            return LatexConversionResult.InvalidLatexError(
                validation.errorMessageHu ?: "Érvénytelen LaTeX kimenet; a kézírás érintetlen maradt."
            )
        }

        val bounds = mergeStrokeDocRects(selectedStrokes)
        val latexObj = PageObject.LatexObject(
            id = java.util.UUID.randomUUID().toString(),
            zOrder = canvasStateHolder.allocateObjectZOrder(),
            bounds = bounds,
            latexSource = validation.normalizedLatex,
            fontSizePt = (bounds.heightPt * 0.65f).coerceIn(14f, 42f),
            canonicalColorArgb = selectedStrokes.first().canonicalColorArgb,
            sourceStrokeIds = selectedStrokes.map { it.id },
            originalStrokes = selectedStrokes
        )

        val strokeIds = selectedStrokes.map { it.id }
        canvasStateHolder.replaceStrokesWithPageObject(strokeIds, latexObj)
        journalSink?.appendRemoveStrokes(strokeIds)
        journalSink?.appendAddObject(latexObj)

        return LatexConversionResult.Success(
            latexObject = latexObj,
            modelIdUsed = response.modelIdUsed,
            modelSwitchedNoticeHu = response.modelSwitchedNoticeHu
        )
    }

    suspend fun generateStepByStepDerivationCard(
        latexObject: PageObject.LatexObject,
        geminiClient: GeminiClient,
        canvasStateHolder: CanvasStateHolder,
        journalSink: StrokeJournal? = null
    ): Result<PageObject.DerivationCardObject> = runCatching {
        val response = geminiClient.generateContent(
            trigger = UserInitiatedAiTrigger.STEP_BY_STEP_DERIVATION,
            promptText = "Vezesd le vagy oldd meg lépésről lépésre magyarul a következő LaTeX kifejezést: ${latexObject.latexSource}. " +
                "Adj vissza JSON-t \"title\" és \"steps\" (Markdown + rövid LaTeX lépések) mezőkkel.",
            responseMimeType = "application/json",
            responseSchemaJson = DERIVATION_RESPONSE_SCHEMA,
            systemInstruction = "Precíz magyar matematika tanár vagy. Rövid, áttekinthető levezetési lépéseket adj."
        )

        val title = GeminiClient.extractJsonStringField(response.text, "title")
            ?: "Lépésről lépésre levezetés"
        val steps = GeminiClient.extractJsonStringField(response.text, "steps")
            ?: GeminiClient.stripMarkdownCodeFences(response.text)

        val cardBounds = DocRect(
            leftPt = latexObject.bounds.leftPt,
            topPt = latexObject.bounds.bottomPt + 14f,
            rightPt = max(latexObject.bounds.rightPt + 120f, latexObject.bounds.leftPt + 260f),
            bottomPt = latexObject.bounds.bottomPt + 170f
        )

        val card = PageObject.DerivationCardObject(
            id = java.util.UUID.randomUUID().toString(),
            zOrder = canvasStateHolder.allocateObjectZOrder(),
            bounds = cardBounds,
            title = title,
            stepsMarkdownLatex = steps,
            relatedLatexObjectId = latexObject.id
        )
        canvasStateHolder.addPageObject(card)
        journalSink?.appendAddObject(card)
        card
    }

    private fun canonicalDarkExportInk(colorArgb: Int): Int {
        // Ensure near-white colors remain crisp dark ink on white PNG background.
        val r = (colorArgb ushr 16) and 0xFF
        val g = (colorArgb ushr 8) and 0xFF
        val b = colorArgb and 0xFF
        val brightness = (r * 299 + g * 587 + b * 114) / 1000
        return if (brightness > 215) 0xFF14171C.toInt() else ((0xFF shl 24) or (colorArgb and 0x00FFFFFF))
    }

    private fun mergeStrokeDocRects(strokes: List<PersistedStrokeRecord>): DocRect {
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (s in strokes) {
            minX = min(minX, s.bounds.leftPt)
            minY = min(minY, s.bounds.topPt)
            maxX = max(maxX, s.bounds.rightPt)
            maxY = max(maxY, s.bounds.bottomPt)
        }
        return DocRect(
            leftPt = minX - 6f,
            topPt = minY - 6f,
            rightPt = max(maxX + 6f, minX + 48f),
            bottomPt = max(maxY + 6f, minY + 32f)
        )
    }

    private const val LATEX_RESPONSE_SCHEMA =
        """{"type":"object","properties":{"latex":{"type":"string"}},"required":["latex"]}"""
    private const val DERIVATION_RESPONSE_SCHEMA =
        """{"type":"object","properties":{"title":{"type":"string"},"steps":{"type":"string"}},"required":["title","steps"]}"""
    private const val LASSO_AUTO_FORMAT_SCHEMA =
        """{"type":"object","properties":{"kind":{"type":"string","enum":["formula","text","shape","scribble"]},"latex":{"type":"string"},"text":{"type":"string"},"shapeType":{"type":"string","enum":["line","rectangle","circle","ellipse","triangle","arrow"]},"startPoint":{"type":"array","items":{"type":"number"}},"endPoint":{"type":"array","items":{"type":"number"}}},"required":["kind"]}"""
    private const val PAGE_FORMAT_SCHEMA =
        """{"type":"object","properties":{"elements":{"type":"array","items":{"type":"object","properties":{"kind":{"type":"string","enum":["text","formula","shape","scribble"]},"blockRole":{"type":"string","enum":["title","heading","paragraph","bullet_list","numbered_list"]},"box":{"type":"array","items":{"type":"number"}},"text":{"type":"string"},"latex":{"type":"string"},"shapeType":{"type":"string","enum":["line","rectangle","circle","ellipse","triangle","arrow"]},"startPoint":{"type":"array","items":{"type":"number"}},"endPoint":{"type":"array","items":{"type":"number"}}},"required":["kind","box"]}}},"required":["elements"]}"""

    private const val LASSO_FAST_EDGE_PX = 896
    private const val STRUCTURED_PAGE_FORMAT_EDGE_PX = 1600

    /**
     * Quickly classifies and formats the active Lasso stroke selection:
     * 1) Runs <10 ms local geometric recognition via [ShapeRecognizer] on single strokes first;
     * 2) Falls back to a compact 768 px Gemini Flash JSON classification producing a
     *    [PageObject.LatexObject], a handwriting-styled [PageObject.FormattedTextObject], or a
     *    snapped vector shape.
     */
    suspend fun autoFormatLassoSelection(
        selectedStrokes: List<PersistedStrokeRecord>,
        geminiClient: GeminiClient,
        canvasStateHolder: CanvasStateHolder,
        context: Context? = null,
        journalSink: StrokeJournal? = null
    ): LassoAutoFormatResult {
        if (selectedStrokes.isEmpty()) {
            return LassoAutoFormatResult.Failure("Nincs kijelölt vonás.")
        }

        // Fast local path (<10 ms) when a single freehand stroke is already a clean geometric primitive.
        if (selectedStrokes.size == 1) {
            val single = selectedStrokes.first()
            val localShape = ShapeRecognizer.recognize(
                samples = single.samples,
                requireHoldAtEnd = false,
                minConfidence = 0.74f
            )
            if (localShape != null) {
                val snappedRecord = buildSnappedStrokeRecord(
                    templateRecord = single,
                    shapeMeta = localShape.shapeMeta,
                    snappedSamples = localShape.snappedSamples
                )
                val (snappedEntry, _) = StrokeBinarySerializer.toIndexedDryStroke(snappedRecord)
                canvasStateHolder.replaceStrokesWithSnappedShape(
                    strokeIds = listOf(single.id),
                    snappedStroke = snappedEntry.stroke,
                    shapeMeta = localShape.shapeMeta
                )
                journalSink?.appendRemoveStrokes(listOf(single.id))
                journalSink?.appendAddStrokes(listOf(snappedRecord))
                return LassoAutoFormatResult.Success(
                    noticeHu = "Alakzat kiegyenesítve (${localShape.shapeMeta.shapeType.displayName})."
                )
            }
        }

        val frame = computeStrokeCanvasFrame(selectedStrokes)
        val bitmap = renderStrokesToCanonicalLightBitmap(
            strokes = selectedStrokes,
            targetLongEdgePx = LASSO_FAST_EDGE_PX
        )
        val pngBytes = try {
            GeminiClient.prepareInlinePngBytes(bitmap, targetLongEdgePx = LASSO_FAST_EDGE_PX)
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }

        val response = runCatching {
            geminiClient.generateContent(
                trigger = UserInitiatedAiTrigger.LASSO_AUTO_FORMAT,
                promptText = "Osztályozd a képen látható kijelölést (`formula`, `text`, `shape` vagy `scribble`), " +
                    "majd add vissza a tisztázott eredményt JSON-ban. " +
                    "Firkákat, krikszkrakszokat vagy áthúzott vonalakat ne alakíts át — ezeknél adj vissza `kind: \"scribble\"` értéket! " +
                    "Ha egy szó láthatóan félbehagyott vagy levágott végű, a szövegkörnyezet alapján értelmesen egészítsd ki. " +
                    "Ha `formula`: töltsd ki a `latex` mezőt pontos LaTeX-szel (határolók nélkül). " +
                    "Ha `text`: töltsd ki a `text` mezőt pontos magyar/angol szöveggel sortöréseket megőrizve. " +
                    "Ha `shape`: válassz `shapeType`-ot (`line`, `rectangle`, `circle`, `ellipse`, `triangle`, `arrow`), " +
                    "és `line`/`arrow` esetén feltétlenül add meg a `startPoint` ([y, x] kezdőpont / nyíl farka) és `endPoint` ([y, x] végpont / nyíl hegye) tömböket 0..1000 skálán!",
                inlinePngImages = listOf(pngBytes),
                responseMimeType = "application/json",
                responseSchemaJson = LASSO_AUTO_FORMAT_SCHEMA,
                systemInstruction = "Villámgyors jegyzet-digitalizáló asszisztens vagy. Mindig rövid, pontos JSON objektummal válaszolj.",
                temperature = 0.1f
            )
        }.getOrElse { err ->
            return LassoAutoFormatResult.Failure(err.message ?: "Sikertelen AI felismerés.")
        }

        val bounds = mergeStrokeDocRects(selectedStrokes)
        val strokeIds = selectedStrokes.map { it.id }
        val canonicalColor = selectedStrokes.first().canonicalColorArgb
        val json = runCatching { JSONObject(GeminiClient.stripMarkdownCodeFences(response.text)) }
            .getOrNull()
            ?: return LassoAutoFormatResult.Failure("Érvénytelen AI válaszformátum.")

        val kind = json.optString("kind").trim().lowercase()
        val latexRaw = json.optString("latex").trim()
        val textRaw = json.optString("text").trim()
        val shapeRaw = json.optString("shapeType").trim()

        return when (kind) {
            "scribble", "ignore" -> {
                LassoAutoFormatResult.Failure("Csak firka vagy áthúzás látható — érintetlenül hagyva.")
            }

            "shape" -> {
                val shapeType = HandwritingFormatGeometry.parseRecognizedShapeType(shapeRaw)
                    ?: RecognizedShapeType.RECTANGLE
                val aiStartPt = extractNormalizedDocPoint(json, "startPoint", frame)
                val aiEndPt = extractNormalizedDocPoint(json, "endPoint", frame)
                val meta = HandwritingFormatGeometry.buildShapeMetaForElement(
                    shapeType = shapeType,
                    strokes = selectedStrokes,
                    bounds = bounds,
                    aiStartPt = aiStartPt,
                    aiEndPt = aiEndPt
                )
                val tpl = selectedStrokes.first().samples.firstOrNull() ?: defaultTemplateSample(bounds)
                val snappedSamples = meta.generateSamples(tpl)
                val snappedRecord = buildSnappedStrokeRecord(selectedStrokes.first(), meta, snappedSamples)
                val (snappedEntry, _) = StrokeBinarySerializer.toIndexedDryStroke(snappedRecord)
                canvasStateHolder.replaceStrokesWithSnappedShape(
                    strokeIds = strokeIds,
                    snappedStroke = snappedEntry.stroke,
                    shapeMeta = meta
                )
                journalSink?.appendRemoveStrokes(strokeIds)
                journalSink?.appendAddStrokes(listOf(snappedRecord))
                LassoAutoFormatResult.Success("Alakzat formázva (${shapeType.displayName}).")
            }

            "formula", "latex" -> {
                val validation = LatexSyntaxValidator.validate(latexRaw, context)
                if (validation.isValid) {
                    val latexObj = PageObject.LatexObject(
                        id = java.util.UUID.randomUUID().toString(),
                        zOrder = canvasStateHolder.allocateObjectZOrder(),
                        bounds = bounds,
                        latexSource = validation.normalizedLatex,
                        fontSizePt = (bounds.heightPt * 0.65f).coerceIn(14f, 42f),
                        canonicalColorArgb = canonicalColor,
                        sourceStrokeIds = strokeIds,
                        originalStrokes = selectedStrokes
                    )
                    canvasStateHolder.replaceStrokesWithPageObject(strokeIds, latexObj)
                    journalSink?.appendRemoveStrokes(strokeIds)
                    journalSink?.appendAddObject(latexObj)
                    LassoAutoFormatResult.Success("Képlet LaTeX formátumra alakítva.", latexObj.id)
                } else {
                    val fallbackText = textRaw.ifBlank { latexRaw }
                    if (fallbackText.isBlank()) {
                        return LassoAutoFormatResult.Failure(
                            validation.errorMessageHu ?: "Nem sikerült felismerni a kijelölést."
                        )
                    }
                    val textObj = buildFormattedTextObject(
                        bounds = bounds,
                        text = fallbackText,
                        zOrder = canvasStateHolder.allocateObjectZOrder(),
                        canonicalColorArgb = canonicalColor,
                        sourceStrokeIds = strokeIds,
                        originalStrokes = selectedStrokes
                    )
                    canvasStateHolder.replaceStrokesWithPageObject(strokeIds, textObj)
                    journalSink?.appendRemoveStrokes(strokeIds)
                    journalSink?.appendAddObject(textObj)
                    LassoAutoFormatResult.Success("Szöveg rendezett kézírásos stílusra alakítva.", textObj.id)
                }
            }

            else -> {
                val cleanedText = textRaw.ifBlank { latexRaw }
                if (cleanedText.isBlank()) {
                    return LassoAutoFormatResult.Failure("Nem található felismerhető szöveg a kijelölésben.")
                }
                val textObj = buildFormattedTextObject(
                    bounds = bounds,
                    text = cleanedText,
                    zOrder = canvasStateHolder.allocateObjectZOrder(),
                    canonicalColorArgb = canonicalColor,
                    sourceStrokeIds = strokeIds,
                    originalStrokes = selectedStrokes
                )
                canvasStateHolder.replaceStrokesWithPageObject(strokeIds, textObj)
                journalSink?.appendRemoveStrokes(strokeIds)
                journalSink?.appendAddObject(textObj)
                LassoAutoFormatResult.Success("Szöveg rendezett kézírásos stílusra alakítva.", textObj.id)
            }
        }
    }

    /**
     * Formats all elements on a page using Vision AI (`formatText = true` converts handwritten prose
     * to [PageObject.FormattedTextObject], math to [PageObject.LatexObject], and diagrams/lines to
     * crisp vector shapes; `formatText = false` preserves handwritten prose and only formats formulas
     * and geometric figures).
     *
     * Pass [canvasStateHolder] when mutating the currently displayed page, or omit it to mutate a
     * closed workbook page directly through [journalSink].
     */
    suspend fun formatPageStrokesStructured(
        pageStrokes: List<PersistedStrokeRecord>,
        formatText: Boolean,
        geminiClient: GeminiClient,
        canvasStateHolder: CanvasStateHolder? = null,
        journalSink: StrokeJournal? = null,
        context: Context? = null,
        startingZOrder: Long = 1_000_000L,
        ocrLanguage: OcrLanguageTag = OcrLanguageTag.HUNGARIAN,
        pageWidthPt: Float = 595f,
        pageHeightPt: Float = 842f
    ): Result<PageFormatSummary> = runCatching {
        if (pageStrokes.isEmpty()) {
            return@runCatching PageFormatSummary(0, 0, 0)
        }
        executeStructuredFormattingPass(
            targetStrokes = pageStrokes,
            formatText = formatText,
            textOnlyOcr = false,
            ocrLanguage = ocrLanguage,
            geminiClient = geminiClient,
            canvasStateHolder = canvasStateHolder,
            journalSink = journalSink,
            context = context,
            startingZOrder = startingZOrder,
            pageWidthPt = pageWidthPt,
            pageHeightPt = pageHeightPt
        )
    }

    /**
     * Incremental whole-notebook OCR pass: converts only handwritten ink strokes that have NOT
     * yet been turned into [PageObject.FormattedTextObject] or [PageObject.LatexObject], respecting
     * the workbook's configured [ocrLanguage]. Already formatted blocks remain untouched.
     */
    suspend fun formatUnformattedStrokesInPage(
        pageStrokes: List<PersistedStrokeRecord>,
        existingObjects: List<PageObject>,
        ocrLanguage: OcrLanguageTag,
        geminiClient: GeminiClient,
        canvasStateHolder: CanvasStateHolder? = null,
        journalSink: StrokeJournal? = null,
        startingZOrder: Long = 1_000_000L,
        pageWidthPt: Float = 595f,
        pageHeightPt: Float = 842f
    ): Result<PageFormatSummary> = runCatching {
        val formattedObjects = existingObjects.filter {
            it is PageObject.FormattedTextObject || it is PageObject.LatexObject
        }
        val excludedStrokeIds = HashSet<String>()
        val excludedRects = ArrayList<DocRect>(formattedObjects.size)
        for (obj in formattedObjects) {
            excludedRects.add(obj.bounds.inflate(8f))
            when (obj) {
                is PageObject.FormattedTextObject -> excludedStrokeIds.addAll(obj.sourceStrokeIds)
                is PageObject.LatexObject -> excludedStrokeIds.addAll(obj.sourceStrokeIds)
                else -> Unit
            }
        }
        val unformattedStrokes = pageStrokes.filter { stroke ->
            stroke.layer != StrokeLayerType.HIGHLIGHTER &&
                !excludedStrokeIds.contains(stroke.id) &&
                excludedRects.none { rect ->
                    rect.contains(
                        (stroke.bounds.leftPt + stroke.bounds.rightPt) * 0.5f,
                        (stroke.bounds.topPt + stroke.bounds.bottomPt) * 0.5f
                    )
                }
        }
        if (unformattedStrokes.isEmpty()) {
            return@runCatching PageFormatSummary(0, 0, 0)
        }
        executeStructuredFormattingPass(
            targetStrokes = unformattedStrokes,
            formatText = true,
            textOnlyOcr = true,
            ocrLanguage = ocrLanguage,
            geminiClient = geminiClient,
            canvasStateHolder = canvasStateHolder,
            journalSink = journalSink,
            context = null,
            startingZOrder = startingZOrder,
            pageWidthPt = pageWidthPt,
            pageHeightPt = pageHeightPt
        )
    }

    /**
     * Read-only BYOK OCR pass used exclusively when the user taps manual AI deep-indexing in the
     * in-notebook search bar: returns `(recognizedText, docBounds)` pairs without altering strokes.
     */
    suspend fun recognizeHandwritingBoxesForSearch(
        strokes: List<PersistedStrokeRecord>,
        ocrLanguage: OcrLanguageTag,
        geminiClient: GeminiClient
    ): List<Pair<String, DocRect>> {
        if (strokes.isEmpty()) return emptyList()
        val frame = computeStrokeCanvasFrame(strokes)
        val bitmap = renderStrokesToCanonicalLightBitmap(
            strokes = strokes,
            targetLongEdgePx = GeminiClient.PAGE_FORMAT_IMAGE_EDGE_PX
        )
        val pngBytes = try {
            GeminiClient.prepareInlinePngBytes(bitmap, targetLongEdgePx = GeminiClient.PAGE_FORMAT_IMAGE_EDGE_PX)
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
        val response = geminiClient.generateContent(
            trigger = UserInitiatedAiTrigger.HANDWRITING_TO_MARKDOWN,
            promptText = "Keresőindexeléshez olvasd ki az oldalon látható ÖSSZES kézzel írott szövegsort " +
                "${ocrLanguage.displayName} (${ocrLanguage.bcp47Tag}) nyelven (`kind: \"text\"`). " +
                "Adj vissza minden sorhoz `box` [yMin, xMin, yMax, xMax] 0..1000 koordinátát és `text` szöveget. " +
                "Firkákat hagyj ki (`scribble`), a félbehagyott szavakat értelmesen egészítsd ki.",
            inlinePngImages = listOf(pngBytes),
            responseMimeType = "application/json",
            responseSchemaJson = PAGE_FORMAT_SCHEMA,
            systemInstruction = "Gyors, precíz OCR keresőindexelő vagy. Tömör JSON-t adj vissza.",
            temperature = 0.1f
        )
        val root = JSONObject(GeminiClient.stripMarkdownCodeFences(response.text))
        val array = root.optJSONArray("elements") ?: return emptyList()
        val results = ArrayList<Pair<String, DocRect>>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val kind = item.optString("kind").trim().lowercase()
            if (kind == "scribble" || kind == "ignore") continue
            val text = (item.optString("text").ifBlank { item.optString("latex") }).trim()
            if (text.isEmpty()) continue
            val boxArr = item.optJSONArray("box") ?: continue
            if (boxArr.length() < 4) continue
            val yMin = boxArr.optDouble(0, 0.0).toFloat().coerceIn(0f, 1000f) / 1000f
            val xMin = boxArr.optDouble(1, 0.0).toFloat().coerceIn(0f, 1000f) / 1000f
            val yMax = boxArr.optDouble(2, 1000.0).toFloat().coerceIn(0f, 1000f) / 1000f
            val xMax = boxArr.optDouble(3, 1000.0).toFloat().coerceIn(0f, 1000f) / 1000f
            val rect = DocRect(
                leftPt = frame.leftPt + min(xMin, xMax) * frame.widthPt,
                topPt = frame.topPt + min(yMin, yMax) * frame.heightPt,
                rightPt = max(frame.leftPt + min(xMin, xMax) * frame.widthPt + 8f, frame.leftPt + max(xMin, xMax) * frame.widthPt),
                bottomPt = max(frame.topPt + min(yMin, yMax) * frame.heightPt + 8f, frame.topPt + max(yMin, yMax) * frame.heightPt)
            )
            results.add(text to rect)
        }
        return results
    }

    private suspend fun executeStructuredFormattingPass(
        targetStrokes: List<PersistedStrokeRecord>,
        formatText: Boolean,
        textOnlyOcr: Boolean,
        ocrLanguage: OcrLanguageTag,
        geminiClient: GeminiClient,
        canvasStateHolder: CanvasStateHolder?,
        journalSink: StrokeJournal?,
        context: Context?,
        startingZOrder: Long,
        pageWidthPt: Float = 595f,
        pageHeightPt: Float = 842f
    ): PageFormatSummary {
        val frame = computeStrokeCanvasFrame(targetStrokes)
        val edgePx = maxOf(GeminiClient.PAGE_FORMAT_IMAGE_EDGE_PX, STRUCTURED_PAGE_FORMAT_EDGE_PX)
        val bitmap = renderStrokesToCanonicalLightBitmap(
            strokes = targetStrokes,
            targetLongEdgePx = edgePx
        )
        val pngBytes = try {
            GeminiClient.prepareInlinePngBytes(bitmap, targetLongEdgePx = edgePx)
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }

        val modeInstruction = when {
            textOnlyOcr ->
                "Az oldalon látható kézzel írott szövegeket írd át pontosan ${ocrLanguage.displayName} (${ocrLanguage.bcp47Tag}) nyelven, " +
                    "kizárólag `text` elemekként, szigorú fentről lefelé, balról jobbra haladó olvasási sorrendben! " +
                    "A folyamatos prózai részeket vond össze összefüggő bekezdésekbe (`\\n\\n` elválasztással), a felsorolásokat `• ` vagy `1. ` formátumban add meg, " +
                    "és a rajzolt ábrákat/kereteket hagyd figyelmen kívül! "
            formatText ->
                "KÖTELEZŐ DOKUMENTUM-SZERKESZTÉSI SZABÁLYOK — értelmezd az EGÉSZ oldalt egységes, esztétikus dokumentumként (${ocrLanguage.displayName} / ${ocrLanguage.bcp47Tag} nyelven): " +
                    "1) EGYSÉGES SZÖVEGFOLYAM: Ha a lapon nincsenek önálló ábrák/képletek, lehetőleg EGYETLEN (vagy legfeljebb kevés logikai) koherens `text` elemet adj vissza fentről lefelé olvasási sorrendben, benne jól tagolt Markdown struktúrával (`\\n\\n` a bekezdések között, mondaton belüli önkényes sortörés NÉLKÜL). Csak akkor bontsd több `text` elemre, ha egy önálló `formula` vagy `shape` ábra kettéválasztja a lapot! " +
                    "2) ESZTÉTIKUS STRUKTÚRA: Használj `# Főcím` jelölést a lap címéhez (`blockRole: \"title\"`), `## Alcím` jelölést a szekciókhoz (`\"heading\"`), `• ` pontokat listákhoz (`\"bullet_list\"`), `1. ` / `2. ` sorszámot számozott listákhoz (`\"numbered_list\"`), `**félkövér**` kiemelést a legfontosabb fogalmakra/definíciókra, és `→`, `⇒`, `↔` jeleket a gondolatmeneten belüli nyilakra. " +
                    "3) PONTOS MAGYAR HELYESÍRÁS: A szövegösszefüggésből pontosan pótold a magyar ékezeteket (`á, é, í, ó, ö, ő, ú, ü, ű`) és javítsd a kézírásos elírásokat; a firkákat (`scribble`) hagyd ki! " +
                    "4) KÉPLETEK ÉS ÁBRÁK: Csak önálló matematikai képleteket adj vissza `formula` (LaTeX), és csak önálló geometriai ábrákat/diagram-nyilakat/kereteket `shape` elemként! "
            else ->
                "Az oldalon kizárólag a `formula` (matematikai képletek LaTeX-ben) és `shape` (ábrák, nyilak, téglalapok, körök, háromszögek, vonalak) elemeket add vissza; " +
                    "a sima kézírott folyószöveget hagyd figyelmen kívül! "
        }

        val commonPrecisionRules =
            "Firkákat, átfirkált/kihúzott vonásokat, véletlen krikszkrakszokat hagyd ki (jelöld `scribble`-ként — SOHA ne találj ki helyettük hamis szavakat vagy alakzatokat). " +
                "Minden elemhez add meg a pontos, egymással nem átfedő `box` [yMin, xMin, yMax, xMax] határoló dobozát 0..1000 skálán a képhez képest, továbbá a `text`, `blockRole`, `latex` vagy `shapeType` mezőt. " +
                "Minden `shape` típusú `line` vagy `arrow` esetén KÖTELEZŐEN add meg a `startPoint` [y, x] (vonal eleje / nyíl tolla vége) és `endPoint` [y, x] (vonal vége / nyíl hegyének csúcsa) pontos végpontokat 0..1000 skálán, megőrizve a pontos pozíciót, dőlésszöget és irányt!"

        val response = geminiClient.generateContent(
            trigger = UserInitiatedAiTrigger.HANDWRITING_TO_MARKDOWN,
            promptText = modeInstruction + commonPrecisionRules,
            inlinePngImages = listOf(pngBytes),
            responseMimeType = "application/json",
            responseSchemaJson = PAGE_FORMAT_SCHEMA,
            systemInstruction = "Szakértő dokumentum-szerkesztő és precíz magyar/angol kézírás-felismerő vagy. Egységes, tiszta tipográfiai szerkezetet építs szigorú olvasási sorrendben, és pontos JSON kimenetet adj.",
            temperature = 0.05f,
            thinkingBudget = 1024
        )

        val root = JSONObject(GeminiClient.stripMarkdownCodeFences(response.text))
        val array = root.optJSONArray("elements")
            ?: return PageFormatSummary(0, 0, 0, response.modelIdUsed)

        val consumedStrokeIds = LinkedHashSet<String>()
        val plannedRemovedIds = LinkedHashSet<String>()
        val plannedTextBlocks = ArrayList<FormattedTextLayoutBlock>()
        val plannedFormulaObjects = ArrayList<PageObject>()
        val plannedSnappedShapes = ArrayList<Pair<IndexedDryStroke, ShapeMeta>>()
        val plannedJournalRecords = ArrayList<PersistedStrokeRecord>()
        var nextZ = startingZOrder
        var formulaCount = 0
        var shapeCount = 0

        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val kind = item.optString("kind").trim().lowercase()
            if (kind == "scribble" || kind == "ignore") continue
            if (textOnlyOcr && kind != "text") continue
            if (!formatText && kind == "text") continue

            val boxArr = item.optJSONArray("box") ?: continue
            if (boxArr.length() < 4) continue
            val yMin = boxArr.optDouble(0, 0.0).toFloat().coerceIn(0f, 1000f) / 1000f
            val xMin = boxArr.optDouble(1, 0.0).toFloat().coerceIn(0f, 1000f) / 1000f
            val yMax = boxArr.optDouble(2, 1000.0).toFloat().coerceIn(0f, 1000f) / 1000f
            val xMax = boxArr.optDouble(3, 1000.0).toFloat().coerceIn(0f, 1000f) / 1000f
            val rawLeft = frame.leftPt + min(xMin, xMax) * frame.widthPt
            val rawTop = frame.topPt + min(yMin, yMax) * frame.heightPt
            val rawRight = frame.leftPt + max(xMin, xMax) * frame.widthPt
            val rawBottom = frame.topPt + max(yMin, yMax) * frame.heightPt
            val rawBox = DocRect(
                leftPt = rawLeft,
                topPt = rawTop,
                rightPt = max(rawLeft + 6f, rawRight),
                bottomPt = max(rawTop + 6f, rawBottom)
            )

            val aiShapeType = if (kind == "shape") {
                HandwritingFormatGeometry.parseRecognizedShapeType(item.optString("shapeType"))
                    ?: RecognizedShapeType.RECTANGLE
            } else {
                null
            }
            val aiStartPt = if (kind == "shape") extractNormalizedDocPoint(item, "startPoint", frame) else null
            val aiEndPt = if (kind == "shape") extractNormalizedDocPoint(item, "endPoint", frame) else null

            val matchBox = rawBox.inflate(18f)
            val linearMatches = if (
                (aiShapeType == RecognizedShapeType.LINE || aiShapeType == RecognizedShapeType.ARROW) &&
                aiStartPt != null &&
                aiEndPt != null
            ) {
                targetStrokes.filter { s ->
                    !consumedStrokeIds.contains(s.id) &&
                        HandwritingFormatGeometry.doesStrokeMatchLinearSegment(s, aiStartPt, aiEndPt)
                }
            } else {
                emptyList()
            }
            val matchedStrokes = linearMatches.ifEmpty {
                targetStrokes.filter { s ->
                    !consumedStrokeIds.contains(s.id) &&
                        matchBox.contains(s.bounds.centerXPt, s.bounds.centerYPt)
                }
            }
            if (matchedStrokes.isEmpty() && array.length() > 1) continue

            val activeGroupStrokes = matchedStrokes.ifEmpty {
                targetStrokes.filter { !consumedStrokeIds.contains(it.id) }
            }
            if (activeGroupStrokes.isEmpty()) continue
            val targetIds = activeGroupStrokes.map { it.id }
            val tightBounds = mergeStrokeDocRects(activeGroupStrokes)
            val canonicalColor = activeGroupStrokes.first().canonicalColorArgb

            when (kind) {
                "shape" -> {
                    val shapeType = aiShapeType ?: RecognizedShapeType.RECTANGLE
                    val meta = HandwritingFormatGeometry.buildShapeMetaForElement(
                        shapeType = shapeType,
                        strokes = activeGroupStrokes,
                        bounds = tightBounds,
                        aiStartPt = aiStartPt,
                        aiEndPt = aiEndPt
                    )
                    val tpl = activeGroupStrokes.first().samples.firstOrNull() ?: defaultTemplateSample(tightBounds)
                    val snappedSamples = meta.generateSamples(tpl)
                    val snappedRecord = buildSnappedStrokeRecord(activeGroupStrokes.first(), meta, snappedSamples)
                    val (snappedEntry, _) = StrokeBinarySerializer.toIndexedDryStroke(snappedRecord)
                    plannedRemovedIds.addAll(targetIds)
                    plannedSnappedShapes.add(snappedEntry to meta)
                    plannedJournalRecords.add(snappedRecord)
                    consumedStrokeIds.addAll(targetIds)
                    shapeCount++
                }

                "formula", "latex" -> {
                    val rawLatex = item.optString("latex").trim()
                    val validation = LatexSyntaxValidator.validate(rawLatex, context)
                    if (validation.isValid) {
                        val zOrder = canvasStateHolder?.allocateObjectZOrder() ?: (++nextZ)
                        val clampedBounds = HandwritingFormatGeometry.clampRectWithinPage(
                            rect = tightBounds,
                            pageWidthPt = pageWidthPt,
                            pageHeightPt = pageHeightPt,
                            marginPt = 24f
                        )
                        val obj = PageObject.LatexObject(
                            id = java.util.UUID.randomUUID().toString(),
                            zOrder = zOrder,
                            bounds = clampedBounds,
                            latexSource = validation.normalizedLatex,
                            fontSizePt = (clampedBounds.heightPt * 0.65f).coerceIn(14f, 42f),
                            canonicalColorArgb = canonicalColor,
                            sourceStrokeIds = targetIds,
                            originalStrokes = activeGroupStrokes
                        )
                        plannedRemovedIds.addAll(targetIds)
                        plannedFormulaObjects.add(obj)
                        consumedStrokeIds.addAll(targetIds)
                        formulaCount++
                    }
                }

                "text" -> if (formatText) {
                    val textVal = item.optString("text").trim()
                    if (textVal.isNotEmpty()) {
                        val blockRole = item.optString("blockRole").trim().lowercase()
                        plannedTextBlocks.add(
                            FormattedTextLayoutBlock(
                                bounds = HandwritingFormatGeometry.clampRectWithinPage(
                                    rect = tightBounds,
                                    pageWidthPt = pageWidthPt,
                                    pageHeightPt = pageHeightPt,
                                    marginPt = 24f
                                ),
                                text = textVal,
                                blockRole = blockRole,
                                canonicalColorArgb = canonicalColor,
                                sourceStrokeIds = targetIds,
                                originalStrokes = activeGroupStrokes
                            )
                        )
                        plannedRemovedIds.addAll(targetIds)
                        consumedStrokeIds.addAll(targetIds)
                    }
                }
            }
        }

        val blocksAfterOrphans = if (
            formatText &&
            !textOnlyOcr &&
            plannedFormulaObjects.isEmpty() &&
            plannedSnappedShapes.isEmpty() &&
            plannedTextBlocks.isNotEmpty()
        ) {
            // Pure-prose page: sweep any leftover unconsumed non-highlighter ink marks into the unified
            // document's Undo archive so no stray dots or partial letters linger beneath clean text.
            val leftoverStrokes = targetStrokes.filter { s ->
                s.layer != StrokeLayerType.HIGHLIGHTER && !consumedStrokeIds.contains(s.id)
            }
            if (leftoverStrokes.isNotEmpty()) {
                val extraIds = leftoverStrokes.map { it.id }
                consumedStrokeIds.addAll(extraIds)
                val first = plannedTextBlocks.first()
                listOf(
                    first.copy(
                        sourceStrokeIds = first.sourceStrokeIds + extraIds,
                        originalStrokes = first.originalStrokes + leftoverStrokes
                    )
                ) + plannedTextBlocks.drop(1)
            } else {
                plannedTextBlocks
            }
        } else {
            HandwritingFormatGeometry.attachOrphanStrokesToTextBlocks(
                textBlocks = plannedTextBlocks,
                allStrokes = targetStrokes,
                alreadyConsumedIds = consumedStrokeIds
            )
        }
        blocksAfterOrphans.forEach { block -> plannedRemovedIds.addAll(block.sourceStrokeIds) }

        val obstacleRects = ArrayList<DocRect>(plannedFormulaObjects.size + plannedSnappedShapes.size).apply {
            plannedFormulaObjects.forEach { add(it.bounds) }
            plannedSnappedShapes.forEach { (entry, _) -> add(entry.bounds) }
        }
        val resolvedTextBlocks = HandwritingFormatGeometry.consolidateTextBlocksIntoDocumentFlow(
            blocks = blocksAfterOrphans,
            obstacles = obstacleRects,
            pageWidthPt = pageWidthPt,
            pageHeightPt = pageHeightPt,
            marginPt = 36f,
            verticalGapPt = 12f,
            measureTextHeightPt = ::measureFormattedDocumentHeightPt
        )
        val allPlannedObjects = ArrayList<PageObject>(resolvedTextBlocks.size + plannedFormulaObjects.size).apply {
            addAll(plannedFormulaObjects)
            for (b in resolvedTextBlocks) {
                val zOrder = canvasStateHolder?.allocateObjectZOrder() ?: (++nextZ)
                add(
                    PageObject.FormattedTextObject(
                        id = java.util.UUID.randomUUID().toString(),
                        zOrder = zOrder,
                        bounds = b.bounds,
                        text = b.text,
                        fontSizePt = b.fontSizePt.coerceIn(11f, 56f),
                        canonicalColorArgb = b.canonicalColorArgb,
                        sourceStrokeIds = b.sourceStrokeIds,
                        originalStrokes = b.originalStrokes
                    )
                )
            }
        }

        val removedList = plannedRemovedIds.toList()
        if (canvasStateHolder != null) {
            val batchAction = canvasStateHolder.applyAiFormattingBatch(
                removedStrokeIds = removedList,
                addedObjects = allPlannedObjects,
                addedSnappedStrokes = plannedSnappedShapes
            )
            if (batchAction != null) {
                journalSink?.onCanvasActionApplied(batchAction)
            }
        } else if (journalSink != null) {
            if (removedList.isNotEmpty()) {
                journalSink.appendRemoveStrokes(removedList)
            }
            for (obj in allPlannedObjects) {
                journalSink.appendAddObject(obj)
            }
            if (plannedJournalRecords.isNotEmpty()) {
                journalSink.appendAddStrokes(plannedJournalRecords)
            }
        }

        return PageFormatSummary(
            formattedTextCount = resolvedTextBlocks.size,
            formattedFormulaCount = formulaCount,
            formattedShapeCount = shapeCount,
            modelIdUsed = response.modelIdUsed
        )
    }

    private fun computeStrokeCanvasFrame(strokes: List<PersistedStrokeRecord>): DocRect {
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (s in strokes) {
            val pad = s.sizePt
            minX = min(minX, s.bounds.leftPt - pad)
            minY = min(minY, s.bounds.topPt - pad)
            maxX = max(maxX, s.bounds.rightPt + pad)
            maxY = max(maxY, s.bounds.bottomPt + pad)
        }
        val docW = (maxX - minX).coerceAtLeast(24f) + 24f
        val docH = (maxY - minY).coerceAtLeast(24f) + 24f
        val originX = minX - 12f
        val originY = minY - 12f
        return DocRect(originX, originY, originX + docW, originY + docH)
    }

    private fun measureFormattedDocumentHeightPt(
        text: String,
        widthPt: Float,
        baseFontSizePt: Float
    ): Float = runCatching {
        val safeWidth = max(48f, widthPt - 10f).roundToInt()
        val ssb = SpannableStringBuilder()
        val normalized = HandwritingFormatGeometry.normalizeInlineArrowsAndBullets(text)
        val lines = normalized.lines()
        lines.forEachIndexed { idx, rawLine ->
            if (idx > 0) ssb.append('\n')
            val start = ssb.length
            when {
                rawLine.startsWith("## ") -> {
                    val body = HandwritingFormatGeometry.stripInlineBoldMarkers(rawLine.drop(3))
                    ssb.append(body)
                    ssb.setSpan(RelativeSizeSpan(1.16f), start, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    ssb.setSpan(StyleSpan(Typeface.BOLD), start, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                rawLine.startsWith("# ") -> {
                    val body = HandwritingFormatGeometry.stripInlineBoldMarkers(rawLine.drop(2))
                    ssb.append(body)
                    ssb.setSpan(RelativeSizeSpan(1.32f), start, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    ssb.setSpan(StyleSpan(Typeface.BOLD), start, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                else -> ssb.append(HandwritingFormatGeometry.stripInlineBoldMarkers(rawLine))
            }
        }
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.SANS_SERIF
            textSize = baseFontSizePt.coerceIn(9f, 48f)
        }
        val layout = StaticLayout.Builder
            .obtain(ssb, 0, ssb.length, paint, safeWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.38f)
            .setIncludePad(false)
            .build()
        layout.height.toFloat() + 14f
    }.getOrElse {
        HandwritingFormatGeometry.estimateRichTextHeightPt(text, widthPt, baseFontSizePt)
    }

    private fun buildFormattedTextObject(
        bounds: DocRect,
        text: String,
        zOrder: Long,
        canonicalColorArgb: Int,
        sourceStrokeIds: List<String>,
        originalStrokes: List<PersistedStrokeRecord> = emptyList()
    ): PageObject.FormattedTextObject {
        val lines = text.lines().size.coerceAtLeast(1)
        val rawLineHeightPt = bounds.heightPt / lines
        val estimatedPt = (rawLineHeightPt * 0.72f).coerceIn(11f, 56f)
        return PageObject.FormattedTextObject(
            id = java.util.UUID.randomUUID().toString(),
            zOrder = zOrder,
            bounds = bounds,
            text = text,
            fontSizePt = estimatedPt,
            canonicalColorArgb = canonicalColorArgb,
            sourceStrokeIds = sourceStrokeIds,
            originalStrokes = originalStrokes
        )
    }

    private fun extractNormalizedDocPoint(
        item: JSONObject,
        fieldName: String,
        frame: DocRect
    ): DocPoint? {
        val arr = item.optJSONArray(fieldName) ?: return null
        if (arr.length() < 2) return null
        val yNorm = arr.optDouble(0, Double.NaN).toFloat()
        val xNorm = arr.optDouble(1, Double.NaN).toFloat()
        if (!yNorm.isFinite() || !xNorm.isFinite()) return null
        return HandwritingFormatGeometry.normalizedYxPointToDoc(
            yNormalized0To1000 = yNorm,
            xNormalized0To1000 = xNorm,
            frame = frame
        )
    }

    private fun parseRecognizedShapeType(raw: String): RecognizedShapeType? =
        HandwritingFormatGeometry.parseRecognizedShapeType(raw)

    private fun buildShapeMetaForBounds(shapeType: RecognizedShapeType, bounds: DocRect): ShapeMeta =
        HandwritingFormatGeometry.buildShapeMetaForBounds(shapeType, bounds)

    private fun defaultTemplateSample(bounds: DocRect) = StylusPointSample(
        xPt = bounds.leftPt,
        yPt = bounds.topPt,
        elapsedTimeMillis = 0L,
        pressure = 0.6f,
        tiltRadians = 0f,
        orientationRadians = 0f,
        isEraserTool = false
    )

    private fun buildSnappedStrokeRecord(
        templateRecord: PersistedStrokeRecord,
        shapeMeta: ShapeMeta,
        snappedSamples: List<StylusPointSample>
    ): PersistedStrokeRecord {
        val newId = java.util.UUID.randomUUID().toString()
        val inkInputs = runCatching {
            snappedSamples.toStrokeInputBatch(InputToolType.STYLUS)
        }.getOrNull()
        val encodedInputs = inkInputs?.let { batch ->
            runCatching {
                val inkStroke = InkStroke(
                    brush = templateRecord.brushConfig.toInkBrush(templateRecord.canonicalColorArgb),
                    inputs = batch
                )
                StrokeBinarySerializer.fromIndexedDryStroke(
                    entry = IndexedDryStroke(
                        id = newId,
                        stroke = inkStroke,
                        bounds = mergeSamplesBounds(snappedSamples),
                        zIndex = templateRecord.zOrder,
                        isHighlighter = templateRecord.layer == hu.bdev.stylusnote.domain.model.StrokeLayerType.HIGHLIGHTER
                    ),
                    brushConfig = templateRecord.brushConfig,
                    shapeMeta = shapeMeta
                )
            }.getOrNull()
        }
        return encodedInputs ?: templateRecord.copy(
            id = newId,
            inkEncodedInputs = null,
            samples = snappedSamples,
            bounds = mergeSamplesBounds(snappedSamples),
            shapeMeta = shapeMeta
        )
    }

    private fun mergeSamplesBounds(samples: List<StylusPointSample>): DocRect {
        if (samples.isEmpty()) return DocRect(0f, 0f, 24f, 24f)
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (s in samples) {
            minX = min(minX, s.xPt)
            minY = min(minY, s.yPt)
            maxX = max(maxX, s.xPt)
            maxY = max(maxY, s.yPt)
        }
        return DocRect(minX, minY, max(maxX, minX + 4f), max(maxY, minY + 4f))
    }
}

/**
 * Interactive Layer-5 compose overlay rendering [PageObject.LatexObject],
 * [PageObject.DerivationCardObject], and [PageObject.FunctionPlotObject] elements synced 1:1 with
 * [transformMatrix] (Section 3 & 6).
 */
@Composable
fun PageObjectsOverlayLayer(
    pageObjects: List<PageObject>,
    transformMatrix: CanvasTransformMatrix,
    isOledMode: Boolean,
    selectedObjectId: String?,
    onSelectObject: (String?) -> Unit,
    onUpdateObject: (PageObject) -> Unit,
    onDeleteObject: (String) -> Unit,
    onRequestStepByStep: (PageObject.LatexObject) -> Unit,
    onRestoreOriginalStrokes: (PageObject) -> Unit = {},
    pageId: String? = null,
    liveObjectInteractionController: LiveObjectInteractionController? = null,
    onCommitObjectInteraction: ((beforeObject: PageObject, afterObject: PageObject, attachedAffine: AffineTransform2D) -> Unit)? = null,
    lassoPreviewObjectIds: Set<String> = emptySet(),
    lassoPreviewDeltaXPt: Float = 0f,
    lassoPreviewDeltaYPt: Float = 0f,
    lassoPreviewRotationRadians: Float = 0f,
    lassoPreviewRotationCenter: DocPoint? = null,
    viewportTransformTick: Long = 0L,
    pageOriginXPt: Float = 0f,
    pageOriginYPt: Float = 0f,
    revealedClozeTapeIds: Set<String> = emptySet(),
    onToggleRevealClozeTape: (String) -> Unit = {},
    onEditCodeBlock: (PageObject.CodeBlockObject) -> Unit = {},
    onEditLatex: (PageObject.LatexObject) -> Unit = {},
    onPlotLatexFunction: (PageObject.LatexObject) -> Unit = {},
    onNavigateToTocPage: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    // Reading viewportTransformTick forces Compose to track pan/zoom changes on the paper so objects stick 1:1.
    viewportTransformTick
    val snapshot = transformMatrix.snapshot()
    val scale = snapshot.scale.coerceAtLeast(0.1f)
    val currentScale by rememberUpdatedState(scale)
    var overlayCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var containerSizePx by remember { mutableStateOf(IntSize.Zero) }
    var activeDragPreview by remember(pageId) { mutableStateOf<LiveObjectInteractionPreview?>(null) }

    DisposableEffect(pageId, selectedObjectId, liveObjectInteractionController) {
        onDispose {
            val active = activeDragPreview
            if (active != null && (selectedObjectId == null || active.objectId == selectedObjectId)) {
                activeDragPreview = null
                if (liveObjectInteractionController?.activePreview?.objectId == active.objectId) {
                    liveObjectInteractionController.updatePreview(null)
                }
            }
        }
    }

    fun updateInteractivePreview(baseline: PageObject, updated: PageObject, attachedAffine: AffineTransform2D) {
        if (onCommitObjectInteraction != null) {
            val preview = LiveObjectInteractionPreview(
                pageId = pageId,
                objectId = updated.id,
                beforeObject = baseline,
                previewObject = updated,
                attachedAffine = attachedAffine
            )
            activeDragPreview = preview
            liveObjectInteractionController?.updatePreview(preview)
        } else {
            onUpdateObject(updated)
        }
    }

    fun commitInteractivePreview(targetObjectId: String) {
        val pending = activeDragPreview
        activeDragPreview = null
        liveObjectInteractionController?.updatePreview(null)
        if (pending != null &&
            pending.objectId == targetObjectId &&
            pending.previewObject != pending.beforeObject
        ) {
            onCommitObjectInteraction?.invoke(
                pending.beforeObject,
                pending.previewObject,
                pending.attachedAffine
            )
        }
    }

    fun cancelInteractivePreview() {
        activeDragPreview = null
        liveObjectInteractionController?.updatePreview(null)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { containerSizePx = it }
            .onGloballyPositioned { overlayCoords = it }
    ) {
        val liveLassoAffine = remember(
            lassoPreviewDeltaXPt,
            lassoPreviewDeltaYPt,
            lassoPreviewRotationRadians,
            lassoPreviewRotationCenter
        ) {
            when {
                abs(lassoPreviewRotationRadians) > 1e-4f && lassoPreviewRotationCenter != null ->
                    AffineTransform2D.rotationAround(
                        lassoPreviewRotationRadians,
                        lassoPreviewRotationCenter.xPt,
                        lassoPreviewRotationCenter.yPt
                    )
                abs(lassoPreviewDeltaXPt) > 1e-4f || abs(lassoPreviewDeltaYPt) > 1e-4f ->
                    AffineTransform2D.translation(lassoPreviewDeltaXPt, lassoPreviewDeltaYPt)
                else -> null
            }
        }

        val orderedObjects = remember(pageObjects) {
            pageObjects.sortedBy { if (it is PageObject.ClozeTapeObject) 1 else 0 }
        }
        for (rawObj in orderedObjects) {
            if (
                rawObj is PageObject.PdfPageRefObject ||
                rawObj is PageObject.TableObject ||
                rawObj is PageObject.InkCalloutObject
            ) continue
            val lassoObj = if (liveLassoAffine != null && rawObj.id in lassoPreviewObjectIds) {
                rawObj.transform(liveLassoAffine)
            } else {
                rawObj
            }
            val obj = activeDragPreview?.takeIf { it.objectId == lassoObj.id }?.previewObject ?: lassoObj

            val screenTopLeft = transformMatrix.docToScreen(
                obj.bounds.leftPt + pageOriginXPt,
                obj.bounds.topPt + pageOriginYPt
            )
            val minW = if (obj is PageObject.ClozeTapeObject) 18f else 36f
            val minH = if (obj is PageObject.ClozeTapeObject) 10f else 28f
            val widthPx = (obj.bounds.widthPt * scale).coerceAtLeast(minW)
            val heightPx = (obj.bounds.heightPt * scale).coerceAtLeast(minH)
            val isSelected = (obj.id == selectedObjectId)

            val density = LocalDensity.current
            val widthDp = with(density) { widthPx.toDp() }
            val heightDp = with(density) { heightPx.toDp() }
            val latestObj by rememberUpdatedState(obj)

            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = screenTopLeft.xPx.roundToInt(),
                            y = screenTopLeft.yPx.roundToInt()
                        )
                    }
                    .size(width = widthDp, height = heightDp)
                    // Unselected objects pass all stylus/touch input directly through to the canvas below;
                    // objects only accept drag gestures while explicitly selected (post-insert or via Lasso).
                    .then(
                        if (isSelected) {
                            Modifier.pointerInput(pageId, obj.id) {
                                var dragBaseline: PageObject? = null
                                var totalDxPt = 0f
                                var totalDyPt = 0f
                                detectDragGestures(
                                    onDragStart = {
                                        dragBaseline = latestObj
                                        totalDxPt = 0f
                                        totalDyPt = 0f
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        val baseline = dragBaseline ?: latestObj.also { dragBaseline = it }
                                        totalDxPt += dragAmount.x / currentScale
                                        totalDyPt += dragAmount.y / currentScale
                                        val affine = AffineTransform2D.translation(totalDxPt, totalDyPt)
                                        updateInteractivePreview(
                                            baseline = baseline,
                                            updated = baseline.transform(affine),
                                            attachedAffine = affine
                                        )
                                    },
                                    onDragEnd = {
                                        dragBaseline = null
                                        commitInteractivePreview(obj.id)
                                    },
                                    onDragCancel = {
                                        dragBaseline = null
                                        cancelInteractivePreview()
                                    }
                                )
                            }
                        } else {
                            Modifier
                        }
                    )
            ) {
                when (obj) {
                    is PageObject.LatexObject -> LatexOverlayNode(
                        latexObject = obj,
                        scale = scale,
                        isOledMode = isOledMode,
                        isSelected = isSelected,
                        onUpdateObject = onUpdateObject,
                        onDelete = { onDeleteObject(obj.id) },
                        onRequestStepByStep = { onRequestStepByStep(obj) }
                    )

                    is PageObject.DerivationCardObject -> DerivationCardNode(
                        card = obj,
                        isOledMode = isOledMode,
                        isSelected = isSelected,
                        onToggleCollapse = {
                            onUpdateObject(obj.copy(isCollapsed = !obj.isCollapsed))
                        },
                        onDelete = { onDeleteObject(obj.id) }
                    )

                    is PageObject.FunctionPlotObject -> FunctionPlotNode(
                        plot = obj,
                        isOledMode = isOledMode,
                        isSelected = isSelected,
                        onDelete = { onDeleteObject(obj.id) }
                    )

                    is PageObject.PdfPageRefObject -> Unit

                    is PageObject.FormattedTextObject -> FormattedTextOverlayNode(
                        textObject = obj,
                        scale = scale,
                        isOledMode = isOledMode,
                        isSelected = isSelected
                    )

                    is PageObject.GeometricShapeObject -> GeometricShapeOverlayNode(
                        shapeObject = obj,
                        scale = scale,
                        isOledMode = isOledMode,
                        isSelected = isSelected
                    )

                    is PageObject.ImageObject -> ImageOverlayNode(
                        imageObject = obj,
                        isSelected = isSelected
                    )

                    is PageObject.CodeBlockObject -> CodeBlockOverlayNode(
                        codeBlock = obj,
                        isSelected = isSelected
                    )

                    is PageObject.ClozeTapeObject -> ClozeTapeOverlayNode(
                        clozeTape = obj,
                        isOledMode = isOledMode,
                        isSelected = isSelected,
                        isRevealed = obj.id in revealedClozeTapeIds
                    )

                    is PageObject.TableObject -> Unit

                    is PageObject.InkCalloutObject -> Unit

                    is PageObject.FillRegionObject -> Unit

                    is PageObject.TocCardObject -> TocCardOverlayNode(
                        tocCard = obj,
                        isSelected = isSelected,
                        onNavigateToPage = onNavigateToTocPage
                    )
                }
            }

            val boxRotationRadians = when (obj) {
                is PageObject.GeometricShapeObject -> obj.rotationRadians
                is PageObject.ImageObject -> obj.rotationRadians
                is PageObject.CodeBlockObject -> obj.rotationRadians
                is PageObject.ClozeTapeObject -> obj.rotationRadians
                else -> null
            }
            if (isSelected && boxRotationRadians != null) {
                var handleBaselineObj by remember(obj.id) { mutableStateOf<PageObject?>(null) }
                RotatableBoxInteractiveHandles(
                    objectId = obj.id,
                    bounds = obj.bounds,
                    rotationRadians = boxRotationRadians,
                    transformMatrix = transformMatrix,
                    pageOriginXPt = pageOriginXPt,
                    pageOriginYPt = pageOriginYPt,
                    widthPx = widthPx,
                    heightPx = heightPx,
                    minWidthPt = if (obj is PageObject.ClozeTapeObject) 18f else 24f,
                    minHeightPt = if (obj is PageObject.ClozeTapeObject) 10f else 24f,
                    overlayCoordsProvider = { overlayCoords },
                    onInteractionStart = {
                        handleBaselineObj = latestObj
                    },
                    onResizeBounds = { newBounds ->
                        val baseline = handleBaselineObj ?: latestObj.also { handleBaselineObj = it }
                        val updated = when (val cur = latestObj) {
                            is PageObject.GeometricShapeObject -> cur.copy(bounds = newBounds)
                            is PageObject.ImageObject -> cur.copy(bounds = newBounds)
                            is PageObject.CodeBlockObject -> cur.copy(bounds = newBounds)
                            is PageObject.ClozeTapeObject -> cur.copy(bounds = newBounds)
                            else -> cur
                        }
                        val affine = ObjectAttachmentGeometry.computeObjectInteractionAffine(baseline, updated)
                        updateInteractivePreview(baseline = baseline, updated = updated, attachedAffine = affine)
                    },
                    onRotateRadians = { newAngle ->
                        val baseline = handleBaselineObj ?: latestObj.also { handleBaselineObj = it }
                        val updated = when (val cur = latestObj) {
                            is PageObject.GeometricShapeObject -> cur.copy(rotationRadians = newAngle)
                            is PageObject.ImageObject -> cur.copy(rotationRadians = newAngle)
                            is PageObject.CodeBlockObject -> cur.copy(rotationRadians = newAngle)
                            is PageObject.ClozeTapeObject -> cur.copy(rotationRadians = newAngle)
                            else -> cur
                        }
                        val affine = ObjectAttachmentGeometry.computeObjectInteractionAffine(baseline, updated)
                        updateInteractivePreview(baseline = baseline, updated = updated, attachedAffine = affine)
                    },
                    onInteractionEnd = {
                        handleBaselineObj = null
                        commitInteractivePreview(obj.id)
                    },
                    onInteractionCancel = {
                        handleBaselineObj = null
                        cancelInteractivePreview()
                    }
                )
            }

            if (
                isSelected &&
                (obj is PageObject.LatexObject ||
                    obj is PageObject.FormattedTextObject ||
                    obj is PageObject.GeometricShapeObject ||
                    obj is PageObject.ImageObject ||
                    obj is PageObject.CodeBlockObject ||
                    obj is PageObject.ClozeTapeObject)
            ) {
                FloatingObjectActionPill(
                    obj = obj,
                    screenTopLeft = screenTopLeft,
                    heightPx = heightPx,
                    containerWidthPx = containerSizePx.width,
                    containerHeightPx = containerSizePx.height,
                    isClozeRevealed = obj is PageObject.ClozeTapeObject && obj.id in revealedClozeTapeIds,
                    onToggleRevealCloze = { onToggleRevealClozeTape(obj.id) },
                    onEditCodeBlock = {
                        if (obj is PageObject.CodeBlockObject) onEditCodeBlock(obj)
                    },
                    onEditLatex = {
                        if (obj is PageObject.LatexObject) onEditLatex(obj)
                    },
                    onPlotLatexFunction = {
                        if (obj is PageObject.LatexObject) onPlotLatexFunction(obj)
                    },
                    onUpdateObject = onUpdateObject,
                    onTransformObject = { beforeObj, afterObj ->
                        if (onCommitObjectInteraction != null) {
                            val affine = ObjectAttachmentGeometry.computeObjectInteractionAffine(beforeObj, afterObj)
                            onCommitObjectInteraction(beforeObj, afterObj, affine)
                        } else {
                            onUpdateObject(afterObj)
                        }
                    },
                    onDeleteObject = { onDeleteObject(obj.id) },
                    onRestoreOriginalStrokes = { onRestoreOriginalStrokes(obj) },
                    onDeselect = { onSelectObject(null) },
                    onRequestStepByStep = onRequestStepByStep
                )
            }
        }
    }
}

@Composable
private fun TocCardOverlayNode(
    tocCard: PageObject.TocCardObject,
    isSelected: Boolean,
    onNavigateToPage: (String) -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxSize()
            .border(
                width = if (isSelected) 2.dp else 1.dp,
                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(12.dp)
            )
            .testTag("toc_card_${tocCard.id}"),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = tocCard.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            HorizontalDivider()
            if (tocCard.entries.isEmpty()) {
                Text(
                    text = "Nincs elnevezett oldal vagy könyvjelző ebben a füzetben.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                for (entry in tocCard.entries) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                            .clickable { onNavigateToPage(entry.targetPageId) }
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                            .testTag("toc_entry_${entry.targetPageId}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(Color(entry.colorArgb))
                            )
                            Text(
                                text = if (entry.isBookmark) "★ ${entry.label}" else entry.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (entry.isBookmark) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = "${entry.displayPageNumber}. oldal",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

/**
 * Pure-Kotlin viewport clamping & above/below flip calculation for [FloatingObjectActionPill],
 * guaranteeing the floating action bar never clips past screen boundaries.
 */
internal fun computeClampedActionPillOffsetPx(
    anchorLeftPx: Float,
    anchorTopPx: Float,
    anchorHeightPx: Float,
    pillWidthPx: Int,
    pillHeightPx: Int,
    viewportWidthPx: Int,
    viewportHeightPx: Int,
    marginPx: Int = 12,
    gapPx: Int = 8
): IntOffset {
    val resolvedW = pillWidthPx.coerceAtLeast(1)
    val resolvedH = pillHeightPx.coerceAtLeast(1)
    val maxX = if (viewportWidthPx > 0) {
        (viewportWidthPx - resolvedW - marginPx).coerceAtLeast(marginPx)
    } else {
        Int.MAX_VALUE
    }
    val clampedX = anchorLeftPx.roundToInt().coerceIn(marginPx, maxX)

    val belowY = (anchorTopPx + anchorHeightPx + gapPx).roundToInt()
    val aboveY = (anchorTopPx - resolvedH - gapPx).roundToInt()
    val clampedY = if (viewportHeightPx > 0) {
        val maxY = (viewportHeightPx - resolvedH - marginPx).coerceAtLeast(marginPx)
        when {
            belowY + resolvedH <= viewportHeightPx - marginPx -> belowY.coerceAtLeast(marginPx)
            aboveY >= marginPx -> aboveY.coerceAtMost(maxY)
            else -> belowY.coerceIn(marginPx, maxY)
        }
    } else {
        belowY.coerceAtLeast(marginPx)
    }
    return IntOffset(x = clampedX, y = clampedY)
}

/**
 * Pure-Kotlin cursor-aware LaTeX snippet inserter replacing any active selection and moving
 * the caret [cursorBackOffset] chars before the snippet end for brace body editing.
 */
internal fun insertLatexSnippetAtCursor(
    current: TextFieldValue,
    snippet: String,
    cursorBackOffset: Int = 0
): TextFieldValue {
    val text = current.text
    val start = current.selection.min.coerceIn(0, text.length)
    val end = current.selection.max.coerceIn(start, text.length)
    val needLeadingSpace = start > 0 &&
        !text[start - 1].isWhitespace() &&
        text[start - 1] != '{' &&
        text[start - 1] != '(' &&
        text[start - 1] != '^' &&
        text[start - 1] != '_' &&
        !snippet.startsWith("^") &&
        !snippet.startsWith("_")
    val prefixSpace = if (needLeadingSpace) " " else ""
    val before = text.substring(0, start)
    val after = text.substring(end)
    val updatedText = before + prefixSpace + snippet + after
    val endCursor = before.length + prefixSpace.length + snippet.length
    val targetCursor = (endCursor - cursorBackOffset.coerceAtLeast(0))
        .coerceIn(before.length + prefixSpace.length, updatedText.length)
    return TextFieldValue(
        text = updatedText,
        selection = TextRange(targetCursor)
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FloatingObjectActionPill(
    obj: PageObject,
    screenTopLeft: ScreenPoint,
    heightPx: Float,
    containerWidthPx: Int = 0,
    containerHeightPx: Int = 0,
    isClozeRevealed: Boolean = false,
    onToggleRevealCloze: () -> Unit = {},
    onEditCodeBlock: () -> Unit = {},
    onEditLatex: () -> Unit = {},
    onPlotLatexFunction: () -> Unit = {},
    onUpdateObject: (PageObject) -> Unit,
    onTransformObject: (beforeObject: PageObject, afterObject: PageObject) -> Unit,
    onDeleteObject: () -> Unit,
    onRestoreOriginalStrokes: () -> Unit,
    onDeselect: () -> Unit,
    onRequestStepByStep: (PageObject.LatexObject) -> Unit
) {
    val canRestoreOriginal =
        (obj is PageObject.LatexObject && obj.originalStrokes.isNotEmpty()) ||
            (obj is PageObject.FormattedTextObject && obj.originalStrokes.isNotEmpty())
    val density = LocalDensity.current
    var pillSizePx by remember { mutableStateOf(IntSize.Zero) }
    val pillButtonPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
    val maxPillWidthDp = if (containerWidthPx > 0) {
        with(density) { (containerWidthPx - 24).coerceAtLeast(180).toDp() }
    } else {
        560.dp
    }
    Surface(
        modifier = Modifier
            .widthIn(max = maxPillWidthDp)
            .onSizeChanged { pillSizePx = it }
            .offset {
                computeClampedActionPillOffsetPx(
                    anchorLeftPx = screenTopLeft.xPx,
                    anchorTopPx = screenTopLeft.yPx,
                    anchorHeightPx = heightPx,
                    pillWidthPx = pillSizePx.width.takeIf { it > 0 } ?: 320,
                    pillHeightPx = pillSizePx.height.takeIf { it > 0 } ?: 56,
                    viewportWidthPx = containerWidthPx,
                    viewportHeightPx = containerHeightPx
                )
            }
            .testTag("floating_object_action_pill"),
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 6.dp,
        shadowElevation = 8.dp
    ) {
        FlowRow(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (canRestoreOriginal) {
                TextButton(
                    onClick = onRestoreOriginalStrokes,
                    contentPadding = pillButtonPadding
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Undo,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Eredeti")
                }
            }

            if (obj is PageObject.LatexObject) {
                TextButton(
                    onClick = onEditLatex,
                    contentPadding = pillButtonPadding,
                    modifier = Modifier.testTag("latex_pill_edit_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Szerkesztés")
                }
                val plottableExpr = remember(obj.latexSource) {
                    LiveMathSuggestionEngine.extractPlotExpressionFromLatex(obj.latexSource)
                }
                if (plottableExpr != null) {
                    TextButton(
                        onClick = onPlotLatexFunction,
                        contentPadding = pillButtonPadding
                    ) {
                        Icon(
                            imageVector = Icons.Default.ShowChart,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Grafikon")
                    }
                }
                TextButton(
                    onClick = { onRequestStepByStep(obj) },
                    contentPadding = pillButtonPadding
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Levezetés")
                }
            }

            if (obj is PageObject.CodeBlockObject) {
                TextButton(onClick = onEditCodeBlock) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Szerkesztés (${obj.language.badge})")
                }
            }

            if (obj is PageObject.ClozeTapeObject) {
                TextButton(onClick = onToggleRevealCloze) {
                    Icon(
                        imageVector = if (isClozeRevealed) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (isClozeRevealed) "Visszazárás" else "Felfedés")
                }
                ClozeTapePattern.entries.forEach { pattern ->
                    val selectedPattern = pattern == obj.patternStyle
                    Surface(
                        onClick = { onUpdateObject(obj.copy(patternStyle = pattern)) },
                        shape = RoundedCornerShape(8.dp),
                        color = if (selectedPattern) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                        }
                    ) {
                        Text(
                            text = pattern.displayNameHu,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selectedPattern) FontWeight.Bold else FontWeight.Medium,
                            color = if (selectedPattern) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            if (obj is PageObject.GeometricShapeObject) {
                TextButton(
                    onClick = { onUpdateObject(obj.copy(hasFill = !obj.hasFill)) }
                ) {
                    Text(if (obj.hasFill) "Kitöltés: Be" else "Kitöltés: Ki")
                }
            }

            if (
                obj is PageObject.LatexObject ||
                obj is PageObject.FormattedTextObject ||
                obj is PageObject.GeometricShapeObject ||
                obj is PageObject.ClozeTapeObject
            ) {
                val currentColor = when (obj) {
                    is PageObject.LatexObject -> obj.canonicalColorArgb
                    is PageObject.FormattedTextObject -> obj.canonicalColorArgb
                    is PageObject.GeometricShapeObject -> obj.canonicalStrokeColorArgb
                    is PageObject.ClozeTapeObject -> obj.canonicalColorArgb
                    else -> BrushConfig.DEFAULT_INK_COLOR_ARGB
                }
                LATEX_COLOR_SWATCHES.forEach { swatchArgb ->
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(Color(swatchArgb))
                            .border(
                                width = if (currentColor == swatchArgb) 2.dp else 1.dp,
                                color = MaterialTheme.colorScheme.outline,
                                shape = CircleShape
                            )
                            .clickable {
                                when (obj) {
                                    is PageObject.LatexObject -> onUpdateObject(obj.copy(canonicalColorArgb = swatchArgb))
                                    is PageObject.FormattedTextObject -> onUpdateObject(obj.copy(canonicalColorArgb = swatchArgb))
                                    is PageObject.GeometricShapeObject -> onUpdateObject(
                                        obj.copy(
                                            canonicalStrokeColorArgb = swatchArgb,
                                            canonicalFillColorArgb = (swatchArgb and 0x00FFFFFF) or 0x28000000
                                        )
                                    )
                                    is PageObject.ClozeTapeObject -> onUpdateObject(obj.copy(canonicalColorArgb = swatchArgb))
                                    else -> Unit
                                }
                            }
                    )
                }
            }

            IconButton(
                onClick = {
                    when (obj) {
                        is PageObject.LatexObject -> {
                            val cx = (obj.bounds.leftPt + obj.bounds.rightPt) * 0.5f
                            val cy = (obj.bounds.topPt + obj.bounds.bottomPt) * 0.5f
                            onTransformObject(obj, obj.transform(AffineTransform2D.scalingAround(1.15f, 1.15f, cx, cy)))
                        }
                        is PageObject.FormattedTextObject -> {
                            onUpdateObject(obj.copy(fontSizePt = (obj.fontSizePt + 2f).coerceAtMost(72f)))
                        }
                        is PageObject.CodeBlockObject -> {
                            onUpdateObject(obj.copy(fontSizePt = (obj.fontSizePt + 1.5f).coerceAtMost(22f)))
                        }
                        is PageObject.GeometricShapeObject,
                        is PageObject.ImageObject,
                        is PageObject.ClozeTapeObject -> {
                            val cx = obj.bounds.centerXPt
                            val cy = obj.bounds.centerYPt
                            onTransformObject(obj, obj.transform(AffineTransform2D.scalingAround(1.15f, 1.15f, cx, cy)))
                        }
                        else -> Unit
                    }
                },
                modifier = Modifier.size(28.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = "Nagyítás", modifier = Modifier.size(16.dp))
            }

            IconButton(
                onClick = {
                    when (obj) {
                        is PageObject.LatexObject -> {
                            val cx = (obj.bounds.leftPt + obj.bounds.rightPt) * 0.5f
                            val cy = (obj.bounds.topPt + obj.bounds.bottomPt) * 0.5f
                            onTransformObject(obj, obj.transform(AffineTransform2D.scalingAround(0.87f, 0.87f, cx, cy)))
                        }
                        is PageObject.FormattedTextObject -> {
                            onUpdateObject(obj.copy(fontSizePt = (obj.fontSizePt - 2f).coerceAtLeast(10f)))
                        }
                        is PageObject.CodeBlockObject -> {
                            onUpdateObject(obj.copy(fontSizePt = (obj.fontSizePt - 1.5f).coerceAtLeast(8f)))
                        }
                        is PageObject.GeometricShapeObject,
                        is PageObject.ImageObject,
                        is PageObject.ClozeTapeObject -> {
                            val cx = obj.bounds.centerXPt
                            val cy = obj.bounds.centerYPt
                            onTransformObject(obj, obj.transform(AffineTransform2D.scalingAround(0.87f, 0.87f, cx, cy)))
                        }
                        else -> Unit
                    }
                },
                modifier = Modifier.size(28.dp)
            ) {
                Icon(Icons.Default.Remove, contentDescription = "Kicsinyítés", modifier = Modifier.size(16.dp))
            }

            if (
                obj is PageObject.GeometricShapeObject ||
                obj is PageObject.ImageObject ||
                obj is PageObject.CodeBlockObject ||
                obj is PageObject.ClozeTapeObject
            ) {
                IconButton(
                    onClick = {
                        val stepRad = (15.0 * PI / 180.0).toFloat()
                        val updated = when (obj) {
                            is PageObject.GeometricShapeObject -> obj.copy(rotationRadians = obj.rotationRadians + stepRad)
                            is PageObject.ImageObject -> obj.copy(rotationRadians = obj.rotationRadians + stepRad)
                            is PageObject.CodeBlockObject -> obj.copy(rotationRadians = obj.rotationRadians + stepRad)
                            is PageObject.ClozeTapeObject -> obj.copy(rotationRadians = obj.rotationRadians + stepRad)
                            else -> obj
                        }
                        onTransformObject(obj, updated)
                    },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = "Forgatás +15°", modifier = Modifier.size(16.dp))
                }
            }

            IconButton(onClick = onDeleteObject, modifier = Modifier.size(28.dp)) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = "Törlés",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(16.dp)
                )
            }

            IconButton(onClick = onDeselect, modifier = Modifier.size(28.dp)) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = "Kijelölés levétele",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LatexOverlayNode(
    latexObject: PageObject.LatexObject,
    scale: Float,
    isOledMode: Boolean,
    isSelected: Boolean,
    onUpdateObject: (PageObject.LatexObject) -> Unit,
    onDelete: () -> Unit,
    onRequestStepByStep: () -> Unit
) {
    LocalContext.current
    val effectiveColorArgb = remember(latexObject.canonicalColorArgb, isOledMode) {
        if (isOledMode) {
            ColorLuminanceInverter.invertArgbLuminance(latexObject.canonicalColorArgb)
        } else {
            latexObject.canonicalColorArgb
        }
    }

    val drawable = remember(latexObject.latexSource, latexObject.fontSizePt, scale, effectiveColorArgb) {
        runCatching {
            JLatexMathDrawable.builder(latexObject.latexSource)
                .textSize((latexObject.fontSizePt * scale).coerceIn(10f, 180f))
                .color(effectiveColorArgb)
                .padding(4)
                .build()
        }.getOrNull()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (isSelected) {
                    Modifier.border(
                        1.5.dp,
                        MaterialTheme.colorScheme.primary,
                        RoundedCornerShape(8.dp)
                    )
                } else {
                    Modifier
                }
            )
            .padding(2.dp)
            .graphicsLayer {
                if (abs(latexObject.rotationRadians) > 1e-4f) {
                    rotationZ = (latexObject.rotationRadians * 180.0 / PI).toFloat()
                }
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.CenterStart
        ) {
            if (drawable != null) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawable.setBounds(0, 0, size.width.roundToInt(), size.height.roundToInt())
                    drawable.draw(drawContext.canvas.nativeCanvas)
                }
            } else {
                Text(
                    text = latexObject.latexSource,
                    color = Color(effectiveColorArgb),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        if (isSelected) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                tonalElevation = 4.dp,
                shadowElevation = 6.dp
            ) {
                FlowRow(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TextButton(onClick = onRequestStepByStep) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Levezetés")
                    }
                    // Color swatches (canonical light colors)
                    LATEX_COLOR_SWATCHES.forEach { swatchArgb ->
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(Color(swatchArgb))
                                .border(
                                    width = if (latexObject.canonicalColorArgb == swatchArgb) 2.dp else 1.dp,
                                    color = MaterialTheme.colorScheme.outline,
                                    shape = CircleShape
                                )
                                .clickable {
                                    onUpdateObject(latexObject.copy(canonicalColorArgb = swatchArgb))
                                }
                        )
                    }
                    IconButton(
                        onClick = {
                            val centerX = (latexObject.bounds.leftPt + latexObject.bounds.rightPt) * 0.5f
                            val centerY = (latexObject.bounds.topPt + latexObject.bounds.bottomPt) * 0.5f
                            onUpdateObject(
                                latexObject.transform(
                                    AffineTransform2D.scalingAround(1.15f, 1.15f, centerX, centerY)
                                ) as PageObject.LatexObject
                            )
                        },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Nagyítás", modifier = Modifier.size(16.dp))
                    }
                    IconButton(
                        onClick = {
                            val centerX = (latexObject.bounds.leftPt + latexObject.bounds.rightPt) * 0.5f
                            val centerY = (latexObject.bounds.topPt + latexObject.bounds.bottomPt) * 0.5f
                            onUpdateObject(
                                latexObject.transform(
                                    AffineTransform2D.scalingAround(0.87f, 0.87f, centerX, centerY)
                                ) as PageObject.LatexObject
                            )
                        },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(Icons.Default.Remove, contentDescription = "Kicsinyítés", modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Képlet törlése",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DerivationCardNode(
    card: PageObject.DerivationCardObject,
    isOledMode: Boolean,
    isSelected: Boolean,
    onToggleCollapse: () -> Unit,
    onDelete: () -> Unit
) {
    val bgColor = if (isOledMode) Color(0xFF161B22) else Color(0xFFF6F8FA)
    val fgColor = if (isOledMode) Color(0xFFE6EDF3) else Color(0xFF1F2328)
    val borderColor = if (isSelected) MaterialTheme.colorScheme.primary else Color(0xFF8B949E)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor, RoundedCornerShape(12.dp))
            .border(1.2.dp, borderColor, RoundedCornerShape(12.dp))
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = card.title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = fgColor,
                    modifier = Modifier.weight(1f)
                )
                if (isSelected) {
                    IconButton(onClick = onToggleCollapse, modifier = Modifier.size(24.dp)) {
                        Icon(
                            imageVector = if (card.isCollapsed) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                            contentDescription = null,
                            tint = fgColor
                        )
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(24.dp)) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Levezetés törlése",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
            if (!card.isCollapsed) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = card.stepsMarkdownLatex,
                    style = MaterialTheme.typography.bodySmall,
                    color = fgColor.copy(alpha = 0.9f)
                )
            }
        }
    }
}

@Composable
fun FunctionPlotNode(
    plot: PageObject.FunctionPlotObject,
    isOledMode: Boolean,
    isSelected: Boolean,
    onDelete: () -> Unit
) {
    val curveColor = remember(plot.canonicalColorArgb, isOledMode) {
        val argb = if (isOledMode) {
            ColorLuminanceInverter.invertArgbLuminance(plot.canonicalColorArgb)
        } else {
            plot.canonicalColorArgb
        }
        Color(argb)
    }
    val axisColor = if (isOledMode) Color(0xFFB0BAC5) else Color(0xFF4B5563)
    val gridColor = axisColor.copy(alpha = 0.22f)
    val cardBg = if (isOledMode) Color(0xFF0E1117).copy(alpha = 0.85f) else Color.White.copy(alpha = 0.92f)
    val borderColor = if (isSelected) MaterialTheme.colorScheme.primary else axisColor.copy(alpha = 0.55f)

    val segments = remember(
        plot.expression,
        plot.domainMinX,
        plot.domainMaxX,
        plot.rangeMinY,
        plot.rangeMaxY
    ) {
        runCatching {
            val compiled = FunctionEvaluator.compile(plot.expression)
            FunctionEvaluator.sampleFunctionSegments(
                compiled = compiled,
                domainMinX = plot.domainMinX.toDouble(),
                domainMaxX = plot.domainMaxX.toDouble(),
                rangeMinY = plot.rangeMinY.toDouble(),
                rangeMaxY = plot.rangeMaxY.toDouble()
            )
        }.getOrDefault(emptyList())
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(cardBg, RoundedCornerShape(10.dp))
            .border(if (isSelected) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(10.dp))
            .clip(RoundedCornerShape(10.dp))
            .clipToBounds()
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val xSpan = (plot.domainMaxX - plot.domainMinX).coerceAtLeast(1e-3f)
            val ySpan = (plot.rangeMaxY - plot.rangeMinY).coerceAtLeast(1e-3f)

            if (plot.showGrid) {
                val divisions = 8
                for (k in 1 until divisions) {
                    val gx = size.width * (k.toFloat() / divisions)
                    val gy = size.height * (k.toFloat() / divisions)
                    drawLine(gridColor, Offset(gx, 0f), Offset(gx, size.height), strokeWidth = 1f)
                    drawLine(gridColor, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1f)
                }
            }

            if (plot.domainMinX <= 0f && plot.domainMaxX >= 0f) {
                val xZero = ((0f - plot.domainMinX) / xSpan) * size.width
                drawLine(axisColor, Offset(xZero, 0f), Offset(xZero, size.height), strokeWidth = 1.8f)
            }
            if (plot.rangeMinY <= 0f && plot.rangeMaxY >= 0f) {
                val yZero = size.height - ((0f - plot.rangeMinY) / ySpan) * size.height
                drawLine(axisColor, Offset(0f, yZero), Offset(size.width, yZero), strokeWidth = 1.8f)
            }

            val composePath = Path()
            for (seg in segments) {
                if (seg.points.size < 2) continue
                for ((idx, pt) in seg.points.withIndex()) {
                    val sx = (((pt.x.toFloat() - plot.domainMinX) / xSpan) * size.width)
                    val sy = size.height - (((pt.y.toFloat() - plot.rangeMinY) / ySpan) * size.height)
                    if (idx == 0) composePath.moveTo(sx, sy) else composePath.lineTo(sx, sy)
                }
            }
            drawPath(
                path = composePath,
                color = curveColor,
                style = Stroke(
                    width = 3f,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "f(x) = ${plot.expression}",
                style = MaterialTheme.typography.labelSmall,
                color = curveColor
            )
        }

        if (isSelected) {
            IconButton(
                onClick = onDelete,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Grafikon törlése",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

private val LATEX_COLOR_SWATCHES = listOf(
    BrushConfig.DEFAULT_INK_COLOR_ARGB,
    0xFF1D4ED8.toInt(),
    0xFF047857.toInt(),
    0xFFB91C1C.toInt()
)

@Composable
private fun FormattedTextOverlayNode(
    textObject: PageObject.FormattedTextObject,
    scale: Float,
    isOledMode: Boolean,
    isSelected: Boolean
) {
    val effectiveColorArgb = remember(textObject.canonicalColorArgb, isOledMode) {
        if (isOledMode) {
            ColorLuminanceInverter.invertArgbLuminance(textObject.canonicalColorArgb)
        } else {
            textObject.canonicalColorArgb
        }
    }
    val density = LocalDensity.current
    val scaledFontSp = with(density) {
        (textObject.fontSizePt * scale).coerceAtLeast(8f).toSp()
    }
    val accentColor = MaterialTheme.colorScheme.primary
    val baseTextColor = Color(effectiveColorArgb)
    val styledText = remember(textObject.text, scaledFontSp, accentColor, baseTextColor) {
        val normalized = HandwritingFormatGeometry.normalizeInlineArrowsAndBullets(textObject.text)
        buildAnnotatedString {
            val lines = normalized.lines()
            lines.forEachIndexed { idx, line ->
                if (idx > 0) append("\n")
                val trimmedStart = line.trimStart()
                when {
                    trimmedStart.startsWith("## ") -> {
                        val content = HandwritingFormatGeometry.stripInlineBoldMarkers(trimmedStart.drop(3))
                        withStyle(
                            SpanStyle(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = scaledFontSp * 1.16f,
                                color = baseTextColor
                            )
                        ) {
                            append(content)
                        }
                    }
                    trimmedStart.startsWith("# ") -> {
                        val content = HandwritingFormatGeometry.stripInlineBoldMarkers(trimmedStart.drop(2))
                        withStyle(
                            SpanStyle(
                                fontWeight = FontWeight.Bold,
                                fontSize = scaledFontSp * 1.32f,
                                color = accentColor
                            )
                        ) {
                            append(content)
                        }
                    }
                    trimmedStart.startsWith("• ") -> {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = accentColor)) {
                            append("  • ")
                        }
                        appendStyledInlineSegments(trimmedStart.drop(2), accentColor)
                    }
                    else -> {
                        val numbered = NUMBERED_LIST_PREFIX_REGEX.matchEntire(trimmedStart)
                        if (numbered != null) {
                            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = accentColor)) {
                                append("  ${numbered.groupValues[1]} ")
                            }
                            appendStyledInlineSegments(numbered.groupValues[2], accentColor)
                        } else {
                            appendStyledInlineSegments(line, accentColor)
                        }
                    }
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .then(
                if (isSelected) {
                    Modifier.border(
                        1.5.dp,
                        MaterialTheme.colorScheme.primary,
                        RoundedCornerShape(8.dp)
                    )
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 4.dp, vertical = 3.dp)
            .graphicsLayer {
                if (abs(textObject.rotationRadians) > 1e-4f) {
                    rotationZ = (textObject.rotationRadians * 180.0 / PI).toFloat()
                }
            },
        contentAlignment = Alignment.TopStart
    ) {
        Text(
            text = styledText,
            color = baseTextColor,
            fontFamily = FontFamily.SansSerif,
            fontSize = scaledFontSp,
            lineHeight = scaledFontSp * 1.38f
        )
    }
}

private val NUMBERED_LIST_PREFIX_REGEX = Regex("""^(\d+\.)\s+(.*)$""")
private val INLINE_BOLD_AND_ARROW_REGEX = Regex("""(\*\*[^*]+?\*\*|→|⇒|↔)""")

private fun androidx.compose.ui.text.AnnotatedString.Builder.appendStyledInlineSegments(
    raw: String,
    accentColor: Color
) {
    var cursor = 0
    for (match in INLINE_BOLD_AND_ARROW_REGEX.findAll(raw)) {
        if (match.range.first > cursor) {
            append(raw.substring(cursor, match.range.first))
        }
        val token = match.value
        if (token.startsWith("**") && token.endsWith("**") && token.length >= 4) {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                append(token.substring(2, token.length - 2))
            }
        } else {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = accentColor)) {
                append(token)
            }
        }
        cursor = match.range.last + 1
    }
    if (cursor < raw.length) {
        append(raw.substring(cursor))
    }
}

@Composable
private fun GeometricShapeOverlayNode(
    shapeObject: PageObject.GeometricShapeObject,
    scale: Float,
    isOledMode: Boolean,
    isSelected: Boolean
) {
    val effectiveStrokeArgb = remember(shapeObject.canonicalStrokeColorArgb, isOledMode) {
        if (isOledMode) {
            ColorLuminanceInverter.invertArgbLuminance(shapeObject.canonicalStrokeColorArgb)
        } else {
            shapeObject.canonicalStrokeColorArgb
        }
    }
    val effectiveFillArgb = remember(shapeObject.canonicalFillColorArgb, isOledMode, effectiveStrokeArgb) {
        if (isOledMode) {
            (effectiveStrokeArgb and 0x00FFFFFF) or 0x2E000000
        } else {
            shapeObject.canonicalFillColorArgb
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = (shapeObject.strokeWidthPt * scale).coerceIn(1.2f, 24f)
            GeometricShapeRenderer.drawShape(
                canvas = drawContext.canvas.nativeCanvas,
                shapeType = shapeObject.shapeType,
                bounds = android.graphics.RectF(0f, 0f, size.width, size.height),
                strokeWidthPx = strokePx,
                strokeColorArgb = effectiveStrokeArgb,
                hasFill = shapeObject.hasFill,
                fillColorArgb = effectiveFillArgb,
                rotationRadians = shapeObject.rotationRadians
            )
            if (isSelected) {
                val cx = size.width * 0.5f
                val cy = size.height * 0.5f
                val angleDeg = (shapeObject.rotationRadians * 180.0 / PI).toFloat()
                rotate(degrees = angleDeg, pivot = Offset(cx, cy)) {
                    drawRect(
                        color = Color(0xFF1A56DB),
                        style = Stroke(
                            width = 1.6.dp.toPx(),
                            pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(
                                floatArrayOf(10f, 8f),
                                0f
                            )
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun ImageOverlayNode(
    imageObject: PageObject.ImageObject,
    isSelected: Boolean
) {
    // Actual image bitmap renders in DryCanvasView beneath ink (Layer 2b); this Compose layer only
    // hosts the selection dashed outline, corner resize/rotate handles, and touch hit target.
    if (!isSelected) return
    val angleDeg = (imageObject.rotationRadians * 180.0 / PI).toFloat()
    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { rotationZ = angleDeg }
    ) {
        drawRect(
            color = Color(0xFF1A56DB),
            style = Stroke(
                width = 1.6.dp.toPx(),
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(
                    floatArrayOf(10f, 8f),
                    0f
                )
            )
        )
    }
}

@Composable
private fun RotatableBoxInteractiveHandles(
    objectId: String,
    bounds: DocRect,
    rotationRadians: Float,
    transformMatrix: CanvasTransformMatrix,
    pageOriginXPt: Float,
    pageOriginYPt: Float,
    widthPx: Float,
    heightPx: Float,
    minWidthPt: Float = 24f,
    minHeightPt: Float = 24f,
    overlayCoordsProvider: () -> LayoutCoordinates?,
    onResizeBounds: (DocRect) -> Unit,
    onRotateRadians: (Float) -> Unit,
    onInteractionStart: () -> Unit = {},
    onInteractionEnd: () -> Unit = {},
    onInteractionCancel: () -> Unit = {}
) {
    val latestBounds by rememberUpdatedState(bounds)
    val latestRotation by rememberUpdatedState(rotationRadians)
    val density = LocalDensity.current
    val handleBoxPx = with(density) { 28.dp.toPx() }
    val halfHandlePx = handleBoxPx * 0.5f
    val stemGapPx = with(density) { 28.dp.toPx() }

    val centerScreen = transformMatrix.docToScreen(
        bounds.centerXPt + pageOriginXPt,
        bounds.centerYPt + pageOriginYPt
    )
    val c = cos(rotationRadians)
    val s = sin(rotationRadians)

    fun rotatedOffset(lx: Float, ly: Float): Offset = Offset(
        x = centerScreen.xPx + lx * c - ly * s,
        y = centerScreen.yPx + lx * s + ly * c
    )

    val halfW = widthPx * 0.5f
    val halfH = heightPx * 0.5f

    // 4 corner resize handles
    val corners = listOf(
        -1f to -1f,
        +1f to -1f,
        +1f to +1f,
        -1f to +1f
    )
    corners.forEach { (sx, sy) ->
        val cornerCenter = rotatedOffset(sx * halfW, sy * halfH)
        var handleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
        Box(
            modifier = Modifier
                .offset {
                    IntOffset(
                        x = (cornerCenter.x - halfHandlePx).roundToInt(),
                        y = (cornerCenter.y - halfHandlePx).roundToInt()
                    )
                }
                .size(28.dp)
                .onGloballyPositioned { handleCoords = it }
                .pointerInput(objectId, sx, sy) {
                    detectDragGestures(
                        onDragStart = { onInteractionStart() },
                        onDragEnd = { onInteractionEnd() },
                        onDragCancel = { onInteractionCancel() },
                        onDrag = { change, _ ->
                            change.consume()
                        val oCoords = overlayCoordsProvider() ?: return@detectDragGestures
                        val hCoords = handleCoords ?: return@detectDragGestures
                        val overlayPt = oCoords.localPositionOf(hCoords, change.position)
                        val curBounds = latestBounds
                        val rot = latestRotation
                        val cosR = cos(rot)
                        val sinR = sin(rot)
                        // Pin opposite corner in document space so resizing feels anchored
                        val oppLocalX = -sx * curBounds.widthPt * 0.5f
                        val oppLocalY = -sy * curBounds.heightPt * 0.5f
                        val oppDocX = curBounds.centerXPt + oppLocalX * cosR - oppLocalY * sinR
                        val oppDocY = curBounds.centerYPt + oppLocalX * sinR + oppLocalY * cosR

                        val rawFingerDoc = transformMatrix.screenToDoc(overlayPt.x, overlayPt.y)
                        val fingerDoc = DocPoint(
                            rawFingerDoc.xPt - pageOriginXPt,
                            rawFingerDoc.yPt - pageOriginYPt
                        )
                        val vx = fingerDoc.xPt - oppDocX
                        val vy = fingerDoc.yPt - oppDocY
                        val newW = ((vx * cosR + vy * sinR) * sx).coerceAtLeast(minWidthPt)
                        val newH = ((-vx * sinR + vy * cosR) * sy).coerceAtLeast(minHeightPt)
                        val cLocalX = sx * newW * 0.5f
                        val cLocalY = sy * newH * 0.5f
                        val newCx = oppDocX + cLocalX * cosR - cLocalY * sinR
                        val newCy = oppDocY + cLocalX * sinR + cLocalY * cosR

                        onResizeBounds(
                            DocRect(
                                leftPt = newCx - newW * 0.5f,
                                topPt = newCy - newH * 0.5f,
                                rightPt = newCx + newW * 0.5f,
                                bottomPt = newCy + newH * 0.5f
                            )
                        )
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .border(2.dp, Color(0xFF1A56DB), CircleShape)
            )
        }
    }

    // Top-center free-rotation knob + connecting stem
    val topMid = rotatedOffset(0f, -halfH)
    val rotKnobCenter = rotatedOffset(0f, -halfH - stemGapPx)
    Canvas(modifier = Modifier.fillMaxSize()) {
        drawLine(
            color = Color(0xFF1A56DB),
            start = topMid,
            end = rotKnobCenter,
            strokeWidth = 1.6.dp.toPx()
        )
    }
    var rotHandleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Box(
        modifier = Modifier
            .offset {
                IntOffset(
                    x = (rotKnobCenter.x - halfHandlePx).roundToInt(),
                    y = (rotKnobCenter.y - halfHandlePx).roundToInt()
                )
            }
            .size(30.dp)
            .clip(CircleShape)
            .background(Color.White)
            .border(1.8.dp, Color(0xFF1A56DB), CircleShape)
            .onGloballyPositioned { rotHandleCoords = it }
            .pointerInput(objectId) {
                detectDragGestures(
                    onDragStart = { onInteractionStart() },
                    onDragEnd = { onInteractionEnd() },
                    onDragCancel = { onInteractionCancel() },
                    onDrag = { change, _ ->
                        change.consume()
                    val oCoords = overlayCoordsProvider() ?: return@detectDragGestures
                    val hCoords = rotHandleCoords ?: return@detectDragGestures
                    val overlayPt = oCoords.localPositionOf(hCoords, change.position)
                    val curBounds = latestBounds
                    val curCenter = transformMatrix.docToScreen(
                        curBounds.centerXPt + pageOriginXPt,
                        curBounds.centerYPt + pageOriginYPt
                    )
                    val angle = atan2(
                        overlayPt.y - curCenter.yPx,
                        overlayPt.x - curCenter.xPx
                    ) + (PI.toFloat() * 0.5f)
                    onRotateRadians(angle)
                }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.RotateRight,
            contentDescription = "Objektum forgatása",
            tint = Color(0xFF1A56DB),
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun CodeBlockOverlayNode(
    codeBlock: PageObject.CodeBlockObject,
    isSelected: Boolean
) {
    // Code block content renders beneath ink in DryCanvasView (Layer 2b) so strokes drawn
    // on top or arrows beside lines remain layered cleanly above. Only the dashed selection
    // outline renders in Layer 5 while actively selected.
    if (!isSelected) return
    val angleDeg = (codeBlock.rotationRadians * 180.0 / PI).toFloat()
    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { rotationZ = angleDeg }
    ) {
        drawRect(
            color = Color(0xFF1A56DB),
            style = Stroke(
                width = 1.8.dp.toPx(),
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(
                    floatArrayOf(10f, 8f),
                    0f
                )
            )
        )
    }
}

@Composable
private fun ClozeTapeOverlayNode(
    clozeTape: PageObject.ClozeTapeObject,
    isOledMode: Boolean,
    isSelected: Boolean,
    isRevealed: Boolean
) {
    val tapeAlpha by animateFloatAsState(
        targetValue = if (isRevealed) 0.28f else 1.0f,
        animationSpec = tween(durationMillis = 160),
        label = "clozeTapeRevealAlpha"
    )
    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = if (isRevealed) tapeAlpha else 1f }
    ) {
        drawIntoCanvas { canvas ->
            ClozeTapeCanvasRenderer.drawClozeTape(
                canvas = canvas.nativeCanvas,
                bounds = DocRect(0f, 0f, size.width, size.height),
                canonicalColorArgb = clozeTape.canonicalColorArgb,
                patternStyle = clozeTape.patternStyle,
                rotationRadians = clozeTape.rotationRadians,
                label = clozeTape.label,
                isOledMode = isOledMode,
                isRevealed = isRevealed
            )
        }
        if (isSelected) {
            val angleDeg = (clozeTape.rotationRadians * 180.0 / PI).toFloat()
            rotate(degrees = angleDeg, pivot = Offset(size.width * 0.5f, size.height * 0.5f)) {
                drawRect(
                    color = Color(0xFF1A56DB),
                    style = Stroke(
                        width = 1.6.dp.toPx(),
                        pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(
                            floatArrayOf(8f, 6f),
                            0f
                        )
                    )
                )
            }
        }
    }
}

/**
 * Modal editor for [PageObject.CodeBlockObject] zones with language switcher (`SQL | Python | JS/TS | C#`),
 * monospace text area, line numbers toggle, live syntax-highlighted preview, and Rule-11 ESC +
 * backdrop dismissal. On save, `bottomPt` expands downward only if needed so annotations outside
 * the block do not shift.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CodeBlockEditorDialog(
    initialBlock: PageObject.CodeBlockObject,
    isOledMode: Boolean,
    onDismiss: () -> Unit,
    onSave: (PageObject.CodeBlockObject) -> Unit
) {
    var language by remember(initialBlock.id) { mutableStateOf(initialBlock.language) }
    var title by remember(initialBlock.id) { mutableStateOf(initialBlock.title) }
    var codeText by remember(initialBlock.id) { mutableStateOf(initialBlock.codeText) }
    var fontSizePt by remember(initialBlock.id) { mutableStateOf(initialBlock.fontSizePt.coerceIn(8f, 22f)) }
    var showLineNumbers by remember(initialBlock.id) { mutableStateOf(initialBlock.showLineNumbers) }
    val focusRequester = remember { FocusRequester() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val windowInfo = LocalWindowInfo.current
        LaunchedEffect(windowInfo.isWindowFocused) {
            if (windowInfo.isWindowFocused) {
                runCatching { focusRequester.requestFocus() }
            }
        }
        LaunchedEffect(Unit) {
            runCatching { focusRequester.requestFocus() }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onPreviewKeyEvent { keyEvent ->
                    if (keyEvent.type == KeyEventType.KeyDown && keyEvent.key == Key.Escape) {
                        onDismiss()
                        true
                    } else {
                        false
                    }
                }
                .focusRequester(focusRequester)
                .focusable(),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.42f))
                    .testTag("code_editor_backdrop")
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )
            Surface(
                modifier = Modifier
                    .widthIn(min = 360.dp, max = 640.dp)
                    .heightIn(max = 680.dp)
                    .padding(16.dp)
                    .pointerInput(Unit) { detectTapGestures { } },
                shape = RoundedCornerShape(22.dp),
                tonalElevation = 8.dp,
                shadowElevation = 14.dp,
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Beágyazott kódblokk szerkesztése",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Bezárás")
                        }
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CodeLanguage.entries.forEach { lang ->
                            val selected = lang == language
                            Surface(
                                onClick = { language = lang },
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                                border = if (selected) {
                                    BorderStroke(1.25.dp, MaterialTheme.colorScheme.primary)
                                } else null,
                                modifier = Modifier.testTag("code_lang_${lang.name}")
                            ) {
                                Text(
                                    text = lang.displayName,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            label = { Text("Címke (opcionális)") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            IconButton(
                                onClick = { fontSizePt = (fontSizePt - 1f).coerceAtLeast(8f) },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(Icons.Default.Remove, contentDescription = "Betűméret -", modifier = Modifier.size(16.dp))
                            }
                            Text(
                                text = "${fontSizePt.roundToInt()}pt",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            IconButton(
                                onClick = { fontSizePt = (fontSizePt + 1f).coerceAtMost(22f) },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "Betűméret +", modifier = Modifier.size(16.dp))
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Sorszámok megjelenítése",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Switch(
                            checked = showLineNumbers,
                            onCheckedChange = { showLineNumbers = it }
                        )
                    }

                    OutlinedTextField(
                        value = codeText,
                        onValueChange = { codeText = it },
                        label = { Text("Forráskód (monospace)") },
                        textStyle = LocalTextStyle.current.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        ),
                        minLines = 5,
                        maxLines = 12,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("code_editor_input")
                    )

                    val previewBlock = remember(initialBlock.id, language, title, codeText, fontSizePt, showLineNumbers) {
                        initialBlock.copy(
                            bounds = DocRect(0f, 0f, 340f, 120f),
                            language = language,
                            title = title,
                            codeText = codeText,
                            fontSizePt = fontSizePt,
                            showLineNumbers = showLineNumbers,
                            rotationRadians = 0f
                        )
                    }
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(128.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .testTag("code_editor_preview")
                    ) {
                        drawIntoCanvas { canvas ->
                            val sx = size.width / 340f
                            val sy = size.height / 120f
                            canvas.nativeCanvas.save()
                            canvas.nativeCanvas.scale(sx, sy)
                            CodeBlockCanvasRenderer.drawCodeBlock(
                                canvas = canvas.nativeCanvas,
                                obj = previewBlock,
                                isOledMode = isOledMode
                            )
                            canvas.nativeCanvas.restore()
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onDismiss) {
                            Text("Mégse")
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                val lineCount = codeText.lines().size.coerceAtLeast(3)
                                val headerPt = (fontSizePt * 1.85f).coerceIn(16f, 26f)
                                val minNeededH = headerPt + 12f + lineCount * (fontSizePt * 1.42f) + 6f
                                val nextBounds = initialBlock.bounds.copy(
                                    bottomPt = initialBlock.bounds.topPt +
                                        maxOf(initialBlock.bounds.heightPt, minNeededH.coerceAtMost(420f))
                                )
                                onSave(
                                    initialBlock.copy(
                                        bounds = nextBounds,
                                        language = language,
                                        title = title.trim(),
                                        codeText = codeText,
                                        fontSizePt = fontSizePt,
                                        showLineNumbers = showLineNumbers
                                    )
                                )
                            },
                            modifier = Modifier.testTag("code_editor_save")
                        ) {
                            Text("Mentés")
                        }
                    }
                }
            }
        }
    }
}

/**
 * Editable LaTeX block modal with live `JLatexMathDrawable` rendering, quick symbol/template chips,
 * optional 1-tap `Grafikon` launch when extractable via [FunctionEvaluator], and Rule-11 ESC +
 * backdrop dismissal.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LatexEditDialog(
    initialObject: PageObject.LatexObject,
    isOledMode: Boolean,
    onDismiss: () -> Unit,
    onSave: (PageObject.LatexObject) -> Unit,
    onPlotFunction: (PageObject.LatexObject) -> Unit = {}
) {
    val context = LocalContext.current
    var latexDraftField by remember(initialObject.id) {
        mutableStateOf(
            TextFieldValue(
                text = initialObject.latexSource,
                selection = TextRange(initialObject.latexSource.length)
            )
        )
    }
    val latexDraft = latexDraftField.text
    var fontSizePt by remember(initialObject.id) { mutableStateOf(initialObject.fontSizePt.coerceIn(12f, 48f)) }
    var selectedColorArgb by remember(initialObject.id) { mutableIntStateOf(initialObject.canonicalColorArgb) }
    var activePaletteTab by remember(initialObject.id) { mutableIntStateOf(0) }
    val focusRequester = remember { FocusRequester() }

    val validation = remember(latexDraft) {
        LatexSyntaxValidator.validate(latexDraft, context)
    }
    val renderColorArgb = remember(selectedColorArgb, isOledMode) {
        if (isOledMode) {
            ColorLuminanceInverter.invertArgbLuminance(selectedColorArgb)
        } else {
            selectedColorArgb
        }
    }
    val previewDrawable = remember(validation.normalizedLatex, validation.isValid, fontSizePt, renderColorArgb) {
        if (!validation.isValid) null
        else runCatching {
            JLatexMathDrawable.builder(validation.normalizedLatex)
                .textSize((fontSizePt * 1.4f).coerceIn(18f, 64f))
                .color(renderColorArgb)
                .padding(8)
                .build()
        }.getOrNull()
    }
    val plotCandidate = remember(latexDraft) {
        LiveMathSuggestionEngine.extractPlotExpressionFromLatex(latexDraft)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val windowInfo = LocalWindowInfo.current
        LaunchedEffect(windowInfo.isWindowFocused) {
            if (windowInfo.isWindowFocused) {
                runCatching { focusRequester.requestFocus() }
            }
        }
        LaunchedEffect(Unit) {
            runCatching { focusRequester.requestFocus() }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onPreviewKeyEvent { keyEvent ->
                    if (keyEvent.type == KeyEventType.KeyDown && keyEvent.key == Key.Escape) {
                        onDismiss()
                        true
                    } else {
                        false
                    }
                }
                .focusRequester(focusRequester)
                .focusable(),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.42f))
                    .testTag("latex_editor_backdrop")
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )
            Surface(
                modifier = Modifier
                    .widthIn(min = 360.dp, max = 600.dp)
                    .heightIn(max = 650.dp)
                    .padding(16.dp)
                    .pointerInput(Unit) { detectTapGestures { } },
                shape = RoundedCornerShape(22.dp),
                tonalElevation = 8.dp,
                shadowElevation = 14.dp,
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Functions,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "LaTeX képlet szerkesztése",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Bezárás")
                        }
                    }

                    // Live preview box
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isOledMode) Color(0xFF0E131D) else Color(0xFFF8FAFC),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 104.dp, max = 148.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (previewDrawable != null) {
                                Canvas(
                                    modifier = Modifier
                                        .size(
                                            width = previewDrawable.intrinsicWidth.coerceAtLeast(48).dp.coerceAtMost(500.dp),
                                            height = previewDrawable.intrinsicHeight.coerceAtLeast(32).dp.coerceAtMost(120.dp)
                                        )
                                ) {
                                    drawIntoCanvas { canvas ->
                                        val dw = previewDrawable.intrinsicWidth.coerceAtLeast(1)
                                        val dh = previewDrawable.intrinsicHeight.coerceAtLeast(1)
                                        val fitScale = minOf(size.width / dw, size.height / dh, 1.8f)
                                        canvas.nativeCanvas.save()
                                        canvas.nativeCanvas.translate(
                                            (size.width - dw * fitScale) * 0.5f,
                                            (size.height - dh * fitScale) * 0.5f
                                        )
                                        canvas.nativeCanvas.scale(fitScale, fitScale)
                                        previewDrawable.setBounds(0, 0, dw, dh)
                                        previewDrawable.draw(canvas.nativeCanvas)
                                        canvas.nativeCanvas.restore()
                                    }
                                }
                            } else {
                                Text(
                                    text = validation.errorMessageHu ?: "Írj be érvényes LaTeX kifejezést",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = latexDraftField,
                        onValueChange = { latexDraftField = it },
                        label = { Text("LaTeX forrás") },
                        textStyle = LocalTextStyle.current.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 14.sp
                        ),
                        isError = !validation.isValid,
                        minLines = 2,
                        maxLines = 6,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("latex_editor_input")
                    )

                    val paletteCategories = listOf(
                        "Törtek / Gyök" to listOf(
                            Triple("Tört", "\\frac{}{}", 3),
                            Triple("Gyök", "\\sqrt{}", 1),
                            Triple("n-gyök", "\\sqrt[]{}", 1),
                            Triple("xⁿ", "^{}", 1),
                            Triple("xᵢ", "_{}", 1),
                            Triple("( )", "\\left(  \\right)", 8)
                        ),
                        "Analízis" to listOf(
                            Triple("∫", "\\int_{a}^{b}  \\, dx", 6),
                            Triple("Σ", "\\sum_{i=1}^{n}", 0),
                            Triple("Π", "\\prod_{i=1}^{n}", 0),
                            Triple("lim", "\\lim_{x \\to 0}", 0),
                            Triple("d/dx", "\\frac{d}{dx}", 0),
                            Triple("∂/∂x", "\\frac{\\partial}{\\partial x}", 0)
                        ),
                        "Görög" to listOf(
                            Triple("α", "\\alpha", 0),
                            Triple("β", "\\beta", 0),
                            Triple("γ", "\\gamma", 0),
                            Triple("δ", "\\delta", 0),
                            Triple("θ", "\\theta", 0),
                            Triple("λ", "\\lambda", 0),
                            Triple("μ", "\\mu", 0),
                            Triple("π", "\\pi", 0),
                            Triple("σ", "\\sigma", 0),
                            Triple("φ", "\\phi", 0),
                            Triple("ω", "\\omega", 0),
                            Triple("Δ", "\\Delta", 0)
                        ),
                        "Relációk" to listOf(
                            Triple("=", "=", 0),
                            Triple("≠", "\\ne", 0),
                            Triple("≈", "\\approx", 0),
                            Triple("≤", "\\le", 0),
                            Triple("≥", "\\ge", 0),
                            Triple("±", "\\pm", 0),
                            Triple("·", "\\cdot", 0),
                            Triple("→", "\\to", 0),
                            Triple("∞", "\\infty", 0),
                            Triple("∈", "\\in", 0)
                        )
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        paletteCategories.forEachIndexed { idx, (tabLabel, _) ->
                            val selected = activePaletteTab == idx
                            Surface(
                                onClick = { activePaletteTab = idx },
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                                }
                            ) {
                                Text(
                                    text = tabLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                    val activeChips = paletteCategories.getOrElse(activePaletteTab) { paletteCategories.first() }.second
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        activeChips.forEach { (label, snippet, cursorBackOffset) ->
                            Surface(
                                onClick = {
                                    latexDraftField = insertLatexSnippetAtCursor(
                                        current = latexDraftField,
                                        snippet = snippet,
                                        cursorBackOffset = cursorBackOffset
                                    )
                                },
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.testTag("latex_snippet_$label")
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("Méret:", style = MaterialTheme.typography.labelLarge)
                            IconButton(
                                onClick = { fontSizePt = (fontSizePt - 2f).coerceAtLeast(12f) },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(Icons.Default.Remove, contentDescription = "Kisebb", modifier = Modifier.size(16.dp))
                            }
                            Text(
                                text = "${fontSizePt.roundToInt()} pt",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            IconButton(
                                onClick = { fontSizePt = (fontSizePt + 2f).coerceAtMost(48f) },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "Nagyobb", modifier = Modifier.size(16.dp))
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            LATEX_COLOR_SWATCHES.forEach { swatchArgb ->
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(Color(swatchArgb))
                                        .border(
                                            width = if (selectedColorArgb == swatchArgb) 2.dp else 1.dp,
                                            color = MaterialTheme.colorScheme.outline,
                                            shape = CircleShape
                                        )
                                        .clickable { selectedColorArgb = swatchArgb }
                                )
                            }
                        }

                        if (plotCandidate != null) {
                            OutlinedButton(
                                onClick = {
                                    if (validation.isValid) {
                                        onPlotFunction(
                                            initialObject.copy(
                                                latexSource = validation.normalizedLatex,
                                                fontSizePt = fontSizePt,
                                                canonicalColorArgb = selectedColorArgb
                                            )
                                        )
                                    }
                                },
                                enabled = validation.isValid
                            ) {
                                Icon(Icons.Default.ShowChart, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Grafikon")
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onDismiss) {
                            Text("Mégse")
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                val nextObj = initialObject.copy(
                                    latexSource = validation.normalizedLatex,
                                    fontSizePt = fontSizePt,
                                    canonicalColorArgb = selectedColorArgb
                                )
                                onSave(nextObj)
                            },
                            enabled = validation.isValid,
                            modifier = Modifier.testTag("latex_editor_save")
                        ) {
                            Text("Mentés")
                        }
                    }
                }
            }
        }
    }
}

/**
 * Interactive pre-placement draft for a table grid (`N × M`). Users freely move and corner-resize
 * the grid before clicking `"Lehelyezés"`, at which point it locks into a static Layer-2b
 * [PageObject.TableObject] so stylus strokes can be drawn cleanly inside cells.
 */
data class PendingTableDraft(
    val pageId: String,
    val bounds: DocRect,
    val rows: Int,
    val columns: Int,
    val borderStrokeWidthPt: Float,
    val canonicalBorderColorArgb: Int,
    val hasHeaderRow: Boolean
)

private enum class TableCornerHandle { NW, NE, SW, SE }

@Composable
fun PendingTableDraftOverlay(
    draft: PendingTableDraft,
    pageOriginXPt: Float,
    pageOriginYPt: Float,
    pageWidthPt: Float,
    pageHeightPt: Float,
    transformMatrix: CanvasTransformMatrix,
    isOledMode: Boolean,
    onUpdateBounds: (DocRect) -> Unit,
    onConfirmPlacement: (PendingTableDraft) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalStylusSurfacePalette.current
    val focusRequester = remember { FocusRequester() }
    val scale = transformMatrix.scale.coerceAtLeast(0.05f)
    val currentDraft by rememberUpdatedState(draft)
    val currentScale by rememberUpdatedState(scale)

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    val minWidthPt = (draft.columns * 24f).coerceAtMost(pageWidthPt * 0.85f).coerceAtLeast(48f)
    val minHeightPt = (draft.rows * 16f).coerceAtMost(pageHeightPt * 0.85f).coerceAtLeast(36f)
    val marginPt = 8f

    val topLeftPx = transformMatrix.docToScreen(
        draft.bounds.leftPt + pageOriginXPt,
        draft.bounds.topPt + pageOriginYPt
    )
    val widthPx = (draft.bounds.widthPt * scale).coerceAtLeast(32f)
    val heightPx = (draft.bounds.heightPt * scale).coerceAtLeast(24f)
    val density = LocalDensity.current
    val widthDp = with(density) { widthPx.toDp() }
    val heightDp = with(density) { heightPx.toDp() }
    val handleSizeDp = 22.dp
    val handleRadiusPx = with(density) { handleSizeDp.toPx() * 0.5f }
    var containerHeightPx by remember { mutableIntStateOf(0) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { containerHeightPx = it.height }
            .background(Color.Black.copy(alpha = 0.05f))
            .pointerInput(Unit) { detectTapGestures { } }
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                    onCancel()
                    true
                } else {
                    false
                }
            }
            .focusRequester(focusRequester)
            .focusable()
            .testTag("pending_table_draft_overlay")
    ) {
        // Live draggable vector preview frame
        Box(
            modifier = Modifier
                .offset {
                    IntOffset(
                        x = topLeftPx.xPx.roundToInt(),
                        y = topLeftPx.yPx.roundToInt()
                    )
                }
                .size(width = widthDp, height = heightDp)
                .border(1.8.dp, Color(0xFF2563EB), RoundedCornerShape(2.dp))
                .background(Color(0xFF2563EB).copy(alpha = 0.04f))
                .pointerInput(draft.pageId, draft.rows, draft.columns) {
                    var startBounds: DocRect? = null
                    var totalDxPt = 0f
                    var totalDyPt = 0f
                    detectDragGestures(
                        onDragStart = {
                            startBounds = currentDraft.bounds
                            totalDxPt = 0f
                            totalDyPt = 0f
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val base = startBounds ?: currentDraft.bounds.also { startBounds = it }
                            val invS = 1f / currentScale.coerceAtLeast(0.05f)
                            totalDxPt += dragAmount.x * invS
                            totalDyPt += dragAmount.y * invS
                            val w = base.widthPt
                            val h = base.heightPt
                            val maxLeft = (pageWidthPt - w - marginPt).coerceAtLeast(marginPt)
                            val maxTop = (pageHeightPt - h - marginPt).coerceAtLeast(marginPt)
                            val nextLeft = (base.leftPt + totalDxPt).coerceIn(marginPt, maxLeft)
                            val nextTop = (base.topPt + totalDyPt).coerceIn(marginPt, maxTop)
                            onUpdateBounds(
                                DocRect(
                                    leftPt = nextLeft,
                                    topPt = nextTop,
                                    rightPt = nextLeft + w,
                                    bottomPt = nextTop + h
                                )
                            )
                        },
                        onDragEnd = { startBounds = null },
                        onDragCancel = { startBounds = null }
                    )
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val live = currentDraft
                drawIntoCanvas { composeCanvas ->
                    val nativeCanvas = composeCanvas.nativeCanvas
                    nativeCanvas.save()
                    nativeCanvas.scale(scale, scale)
                    TableCanvasRenderer.drawTable(
                        canvas = nativeCanvas,
                        bounds = DocRect(0f, 0f, live.bounds.widthPt, live.bounds.heightPt),
                        rows = live.rows,
                        columns = live.columns,
                        borderStrokeWidthPt = live.borderStrokeWidthPt,
                        canonicalBorderColorArgb = live.canonicalBorderColorArgb,
                        hasHeaderRow = live.hasHeaderRow,
                        isOledMode = isOledMode
                    )
                    nativeCanvas.restore()
                }
            }
        }

        // 4 corner resize handles
        for (corner in TableCornerHandle.entries) {
            val cornerX = when (corner) {
                TableCornerHandle.NW, TableCornerHandle.SW -> topLeftPx.xPx
                TableCornerHandle.NE, TableCornerHandle.SE -> topLeftPx.xPx + widthPx
            }
            val cornerY = when (corner) {
                TableCornerHandle.NW, TableCornerHandle.NE -> topLeftPx.yPx
                TableCornerHandle.SW, TableCornerHandle.SE -> topLeftPx.yPx + heightPx
            }
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = (cornerX - handleRadiusPx).roundToInt(),
                            y = (cornerY - handleRadiusPx).roundToInt()
                        )
                    }
                    .size(handleSizeDp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .border(2.dp, Color(0xFF2563EB), CircleShape)
                    .testTag("pending_table_handle_${corner.name}")
                    .pointerInput(draft.pageId, corner) {
                        var startBounds: DocRect? = null
                        var totalDxPt = 0f
                        var totalDyPt = 0f
                        detectDragGestures(
                            onDragStart = {
                                startBounds = currentDraft.bounds
                                totalDxPt = 0f
                                totalDyPt = 0f
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                val base = startBounds ?: currentDraft.bounds.also { startBounds = it }
                                val invS = 1f / currentScale.coerceAtLeast(0.05f)
                                totalDxPt += dragAmount.x * invS
                                totalDyPt += dragAmount.y * invS

                                val left = when (corner) {
                                    TableCornerHandle.NW, TableCornerHandle.SW ->
                                        (base.leftPt + totalDxPt).coerceIn(marginPt, base.rightPt - minWidthPt)
                                    TableCornerHandle.NE, TableCornerHandle.SE -> base.leftPt
                                }
                                val right = when (corner) {
                                    TableCornerHandle.NE, TableCornerHandle.SE ->
                                        (base.rightPt + totalDxPt).coerceIn(base.leftPt + minWidthPt, pageWidthPt - marginPt)
                                    TableCornerHandle.NW, TableCornerHandle.SW -> base.rightPt
                                }
                                val top = when (corner) {
                                    TableCornerHandle.NW, TableCornerHandle.NE ->
                                        (base.topPt + totalDyPt).coerceIn(marginPt, base.bottomPt - minHeightPt)
                                    TableCornerHandle.SW, TableCornerHandle.SE -> base.topPt
                                }
                                val bottom = when (corner) {
                                    TableCornerHandle.SW, TableCornerHandle.SE ->
                                        (base.bottomPt + totalDyPt).coerceIn(base.topPt + minHeightPt, pageHeightPt - marginPt)
                                    TableCornerHandle.NW, TableCornerHandle.NE -> base.bottomPt
                                }
                                onUpdateBounds(
                                    DocRect(
                                        leftPt = left,
                                        topPt = top,
                                        rightPt = right,
                                        bottomPt = bottom
                                    )
                                )
                            },
                            onDragEnd = { startBounds = null },
                            onDragCancel = { startBounds = null }
                        )
                    }
            )
        }

        // Confirmation bar below preview (falls back above if near bottom edge)
        val rawBelowY = topLeftPx.yPx + heightPx + 14f
        val barOffsetY = if (containerHeightPx > 0 && rawBelowY + 62f > containerHeightPx && topLeftPx.yPx > 72f) {
            (topLeftPx.yPx - 64f).roundToInt()
        } else {
            rawBelowY.roundToInt()
        }
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
            tonalElevation = 6.dp,
            shadowElevation = 10.dp,
            border = BorderStroke(1.dp, palette.pageBorder),
            modifier = Modifier
                .offset {
                    IntOffset(
                        x = topLeftPx.xPx.roundToInt().coerceAtLeast(16),
                        y = barOffsetY.coerceAtLeast(16)
                    )
                }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "${draft.rows} × ${draft.columns}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                TextButton(
                    onClick = onCancel,
                    modifier = Modifier.testTag("pending_table_cancel")
                ) {
                    Text("Mégse")
                }
                Button(
                    onClick = { onConfirmPlacement(currentDraft) },
                    modifier = Modifier.testTag("pending_table_place")
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Lehelyezés")
                }
            }
        }
    }
}




