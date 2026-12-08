package hu.bdev.stylusnote.ui.theme

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Custom StarNote-inspired icon set (IMG_2724 / IMG_2725 / IMG_2727):
 * - Consistent 24x24 viewport with rounded caps & joins.
 * - Toolbar icons carry multi-tone StarNote colors (rendered via `Color.Unspecified`);
 *   [StarFourPoint], [BallpointPen], [Pencil], and [OcrText] preserve SolidColor(Color.Black) for tinting.
 */
object StylusIcons {

    private val strokeBrush = SolidColor(Color.Black)
    private val inkOutlineBrush = SolidColor(Color(0xFF334155))
    private val inkDarkBrush = SolidColor(Color(0xFF1E293B))
    private val sleeveFillBrush = SolidColor(Color(0xFFF1F5F9))
    private val fountainCollarBrush = SolidColor(Color(0xFF3B82F6))
    private val highlighterBodyBrush = SolidColor(Color(0xFFFDE68A))
    private val highlighterTipBrush = SolidColor(Color(0xFFF59E0B))
    private val highlighterSwipeBrush = SolidColor(Color(0xFFFBBF24))
    private val eraserCoralBrush = SolidColor(Color(0xFFE25C5C))
    private val eraserRuleBrush = SolidColor(Color(0xFF64748B))
    private val vectorSweepBrush = SolidColor(Color(0xFF0EA5E9))
    private val lassoPrimaryBrush = SolidColor(Color(0xFF0EA5E9))
    private val lassoAccentBrush = SolidColor(Color(0xFF2563EB))

    private fun buildFountainPen(dark: Boolean): ImageVector {
        val outerOutline = SolidColor(if (dark) Color(0xFFCBD5E1) else Color(0xFF334155))
        return ImageVector.Builder(
            name = if (dark) "FountainPenDark" else "FountainPen",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            // Nib metallic body & outline
            path(
                fill = sleeveFillBrush,
                stroke = outerOutline,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(3.4f, 20.6f)
                lineTo(5.8f, 12.2f)
                lineTo(12.0f, 6.0f)
                lineTo(18.0f, 12.0f)
                lineTo(11.8f, 18.2f)
                close()
            }
            // Royal-blue StarNote collar & grip section
            path(
                fill = if (dark) SolidColor(Color(0xFF60A5FA)) else fountainCollarBrush,
                stroke = outerOutline,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(11.8f, 6.2f)
                lineTo(14.8f, 3.2f)
                lineTo(20.8f, 9.2f)
                lineTo(17.8f, 12.2f)
                close()
            }
            // Nib split slit (stays dark on bright metallic nib body)
            path(
                fill = null,
                stroke = inkDarkBrush,
                strokeLineWidth = 1.45f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(3.4f, 20.6f)
                lineTo(9.8f, 14.2f)
            }
            // Breather hole dot
            path(fill = inkDarkBrush) {
                moveTo(11.4f, 12.9f)
                arcTo(1.2f, 1.2f, 0f, true, true, 9.0f, 12.9f)
                arcTo(1.2f, 1.2f, 0f, true, true, 11.4f, 12.9f)
            }
        }.build()
    }

    val FountainPen: ImageVector by lazy { buildFountainPen(dark = false) }
    private val FountainPenDark: ImageVector by lazy { buildFountainPen(dark = true) }
    fun fountainPen(darkTheme: Boolean): ImageVector = if (darkTheme) FountainPenDark else FountainPen

    private fun buildBallpointPen(dark: Boolean): ImageVector {
        val inkStroke = SolidColor(if (dark) Color(0xFFE2E8F0) else Color.Black)
        return ImageVector.Builder(
            name = if (dark) "BallpointPenDark" else "BallpointPen",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = if (dark) SolidColor(Color(0xFF1E3A5F)) else null,
                stroke = inkStroke,
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(16.8f, 3.6f)
                lineTo(20.4f, 7.2f)
                lineTo(8.8f, 18.8f)
                lineTo(3.8f, 20.2f)
                lineTo(5.2f, 15.2f)
                close()
                moveTo(5.6f, 14.8f)
                lineTo(9.2f, 18.4f)
                moveTo(14.3f, 6.1f)
                lineTo(17.9f, 9.7f)
            }
        }.build()
    }

    val BallpointPen: ImageVector by lazy { buildBallpointPen(dark = false) }
    private val BallpointPenDark: ImageVector by lazy { buildBallpointPen(dark = true) }
    fun ballpointPen(darkTheme: Boolean): ImageVector = if (darkTheme) BallpointPenDark else BallpointPen

    private fun buildPencil(dark: Boolean): ImageVector {
        val inkStroke = SolidColor(if (dark) Color(0xFFE2E8F0) else Color.Black)
        return ImageVector.Builder(
            name = if (dark) "PencilDark" else "Pencil",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = if (dark) SolidColor(Color(0xFF3F2E12)) else null,
                stroke = inkStroke,
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(17.5f, 3.5f)
                lineTo(20.5f, 6.5f)
                lineTo(8.5f, 18.5f)
                lineTo(3.5f, 20.5f)
                lineTo(5.5f, 15.5f)
                close()
                moveTo(4.4f, 18.2f)
                lineTo(5.8f, 19.6f)
                moveTo(7.0f, 17.0f)
                lineTo(19.0f, 5.0f)
            }
        }.build()
    }

    val Pencil: ImageVector by lazy { buildPencil(dark = false) }
    private val PencilDark: ImageVector by lazy { buildPencil(dark = true) }
    fun pencil(darkTheme: Boolean): ImageVector = if (darkTheme) PencilDark else Pencil

    private fun buildHighlighter(dark: Boolean): ImageVector {
        val outerOutline = SolidColor(if (dark) Color(0xFFE2E8F0) else Color(0xFF334155))
        return ImageVector.Builder(
            name = if (dark) "HighlighterDark" else "Highlighter",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = null,
                stroke = highlighterSwipeBrush,
                strokeLineWidth = 2.4f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(3.6f, 20.6f)
                lineTo(15.2f, 20.6f)
            }
            path(
                fill = highlighterBodyBrush,
                stroke = outerOutline,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(14.8f, 3.2f)
                lineTo(20.8f, 9.2f)
                lineTo(11.4f, 18.6f)
                lineTo(5.4f, 12.6f)
                close()
            }
            path(
                fill = highlighterTipBrush,
                stroke = outerOutline,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(5.6f, 12.8f)
                lineTo(3.4f, 17.6f)
                lineTo(6.6f, 20.2f)
                lineTo(11.2f, 18.4f)
                close()
            }
        }.build()
    }

    val Highlighter: ImageVector by lazy { buildHighlighter(dark = false) }
    private val HighlighterDark: ImageVector by lazy { buildHighlighter(dark = true) }
    fun highlighter(darkTheme: Boolean): ImageVector = if (darkTheme) HighlighterDark else Highlighter

    private fun buildPrecisionEraser(dark: Boolean): ImageVector {
        val outerOutline = SolidColor(if (dark) Color(0xFFCBD5E1) else Color(0xFF334155))
        val baselineStroke = SolidColor(if (dark) Color(0xFF94A3B8) else Color(0xFF64748B))
        return ImageVector.Builder(
            name = if (dark) "PrecisionEraserDark" else "PrecisionEraser",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = sleeveFillBrush,
                stroke = outerOutline,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(4.0f, 13.8f)
                lineTo(8.9f, 8.9f)
                lineTo(15.0f, 15.0f)
                lineTo(10.5f, 19.5f)
                lineTo(5.6f, 19.5f)
                lineTo(4.0f, 17.9f)
                close()
            }
            path(
                fill = eraserCoralBrush,
                stroke = outerOutline,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(8.9f, 8.9f)
                lineTo(13.6f, 4.2f)
                lineTo(19.8f, 10.4f)
                lineTo(15.0f, 15.0f)
                close()
            }
            path(
                fill = null,
                stroke = baselineStroke,
                strokeLineWidth = 1.6f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(13.0f, 19.7f)
                lineTo(20.0f, 19.7f)
            }
        }.build()
    }

    /**
     * StarNote two-tone coral & white block eraser for precision pixel/split erasing.
     */
    val PrecisionEraser: ImageVector by lazy { buildPrecisionEraser(dark = false) }
    private val PrecisionEraserDark: ImageVector by lazy { buildPrecisionEraser(dark = true) }
    fun precisionEraser(darkTheme: Boolean): ImageVector = if (darkTheme) PrecisionEraserDark else PrecisionEraser

    private fun buildVectorEraser(dark: Boolean): ImageVector {
        val outerOutline = SolidColor(if (dark) Color(0xFFCBD5E1) else Color(0xFF334155))
        return ImageVector.Builder(
            name = if (dark) "VectorEraserDark" else "VectorEraser",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = sleeveFillBrush,
                stroke = outerOutline,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(3.8f, 12.6f)
                lineTo(8.3f, 8.1f)
                lineTo(14.2f, 14.0f)
                lineTo(10.2f, 18.0f)
                lineTo(5.4f, 18.0f)
                lineTo(3.8f, 16.4f)
                close()
            }
            path(
                fill = eraserCoralBrush,
                stroke = outerOutline,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(8.3f, 8.1f)
                lineTo(12.8f, 3.6f)
                lineTo(18.7f, 9.5f)
                lineTo(14.2f, 14.0f)
                close()
            }
            path(
                fill = null,
                stroke = if (dark) SolidColor(Color(0xFF38BDF8)) else vectorSweepBrush,
                strokeLineWidth = 1.85f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(4.0f, 20.6f)
                lineTo(8.0f, 20.6f)
                moveTo(11.0f, 20.6f)
                lineTo(15.0f, 20.6f)
                moveTo(18.0f, 20.6f)
                lineTo(20.4f, 20.6f)
            }
        }.build()
    }

    /**
     * Whole-stroke eraser: StarNote coral block eraser plus sky-blue dashed erased stroke cue.
     */
    val VectorEraser: ImageVector by lazy { buildVectorEraser(dark = false) }
    private val VectorEraserDark: ImageVector by lazy { buildVectorEraser(dark = true) }
    fun vectorEraser(darkTheme: Boolean): ImageVector = if (darkTheme) VectorEraserDark else VectorEraser

    private fun buildLasso(dark: Boolean): ImageVector {
        val loopStroke = SolidColor(if (dark) Color(0xFF38BDF8) else Color(0xFF0EA5E9))
        val tailStroke = SolidColor(if (dark) Color(0xFF93C5FD) else Color(0xFF2563EB))
        return ImageVector.Builder(
            name = if (dark) "LassoDark" else "Lasso",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = null,
                stroke = loopStroke,
                strokeLineWidth = 1.85f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(6.8f, 5.8f)
                quadTo(11.8f, 3.0f, 16.8f, 5.6f)
                moveTo(19.2f, 8.2f)
                quadTo(21.0f, 11.8f, 18.2f, 14.8f)
                moveTo(15.4f, 16.5f)
                quadTo(10.5f, 18.0f, 6.2f, 15.8f)
                moveTo(4.0f, 13.4f)
                quadTo(2.8f, 10.0f, 4.6f, 7.6f)
            }
            path(
                fill = null,
                stroke = tailStroke,
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(8.0f, 17.0f)
                quadTo(8.5f, 20.5f, 6.0f, 21.4f)
            }
            path(fill = tailStroke) {
                moveTo(9.4f, 16.7f)
                arcTo(1.5f, 1.5f, 0f, true, true, 6.4f, 16.7f)
                arcTo(1.5f, 1.5f, 0f, true, true, 9.4f, 16.7f)
            }
        }.build()
    }

    /**
     * True dashed freeform loop lasso in sky-blue/indigo matching StarNote IMG_2724.
     */
    val Lasso: ImageVector by lazy { buildLasso(dark = false) }
    private val LassoDark: ImageVector by lazy { buildLasso(dark = true) }
    fun lasso(darkTheme: Boolean): ImageVector = if (darkTheme) LassoDark else Lasso

    /**
     * Four-point sparkle/star emblem seen on StarNote notebook belly-bands (IMG_2726/IMG_2727).
     */
    val StarFourPoint: ImageVector by lazy {
        ImageVector.Builder(
            name = "StarFourPoint",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = strokeBrush,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(12f, 2f)
                quadTo(13.2f, 10.8f, 22f, 12f)
                quadTo(13.2f, 13.2f, 12f, 22f)
                quadTo(10.8f, 13.2f, 2f, 12f)
                quadTo(10.8f, 10.8f, 12f, 2f)
                close()
            }
        }.build()
    }

    /**
     * StarNote 2x2 multi-colored geometric shapes palette icon (circle, diamond, triangle, square).
     */
    val ShapesTool: ImageVector by lazy {
        ImageVector.Builder(
            name = "ShapesTool",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            // Top-left coral circle
            path(
                fill = SolidColor(Color(0xFFFEE2E2)),
                stroke = SolidColor(Color(0xFFEF4444)),
                strokeLineWidth = 1.55f
            ) {
                moveTo(10.8f, 7.4f)
                arcTo(3.4f, 3.4f, 0f, isMoreThanHalf = true, isPositiveArc = false, 4.0f, 7.4f)
                arcTo(3.4f, 3.4f, 0f, isMoreThanHalf = true, isPositiveArc = false, 10.8f, 7.4f)
                close()
            }
            // Top-right emerald diamond
            path(
                fill = SolidColor(Color(0xFFD1FAE5)),
                stroke = SolidColor(Color(0xFF10B981)),
                strokeLineWidth = 1.55f,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(16.6f, 3.8f)
                lineTo(20.2f, 7.4f)
                lineTo(16.6f, 11.0f)
                lineTo(13.0f, 7.4f)
                close()
            }
            // Bottom-left blue triangle
            path(
                fill = SolidColor(Color(0xFFDBEAFE)),
                stroke = SolidColor(Color(0xFF3B82F6)),
                strokeLineWidth = 1.55f,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(7.4f, 13.0f)
                lineTo(11.0f, 19.8f)
                lineTo(3.8f, 19.8f)
                close()
            }
            // Bottom-right amber square
            path(
                fill = SolidColor(Color(0xFFFEF3C7)),
                stroke = SolidColor(Color(0xFFF59E0B)),
                strokeLineWidth = 1.55f,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(13.4f, 13.4f)
                lineTo(19.8f, 13.4f)
                lineTo(19.8f, 19.8f)
                lineTo(13.4f, 19.8f)
                close()
            }
        }.build()
    }

    private fun buildInsertImage(dark: Boolean): ImageVector = ImageVector.Builder(
        name = if (dark) "InsertImageDark" else "InsertImage",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(if (dark) Color(0xFF1E293B) else Color(0xFFF8FAFC))
        ) {
            moveTo(3.5f, 4.5f)
            lineTo(20.5f, 4.5f)
            lineTo(20.5f, 19.5f)
            lineTo(3.5f, 19.5f)
            close()
        }
        path(fill = SolidColor(Color(0xFFFBBF24))) {
            moveTo(10.0f, 9.0f)
            arcTo(1.9f, 1.9f, 0f, isMoreThanHalf = true, isPositiveArc = false, 6.2f, 9.0f)
            arcTo(1.9f, 1.9f, 0f, isMoreThanHalf = true, isPositiveArc = false, 10.0f, 9.0f)
            close()
        }
        path(fill = SolidColor(Color(0xFF34D399))) {
            moveTo(10.2f, 19.0f)
            lineTo(15.6f, 11.2f)
            lineTo(20.2f, 19.0f)
            close()
        }
        path(fill = SolidColor(Color(0xFF14B8A6))) {
            moveTo(3.8f, 19.0f)
            lineTo(8.6f, 13.4f)
            lineTo(13.8f, 19.0f)
            close()
        }
        path(
            fill = null,
            stroke = SolidColor(if (dark) Color(0xFFCBD5E1) else Color(0xFF475569)),
            strokeLineWidth = 1.65f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(3.5f, 4.5f)
            lineTo(20.5f, 4.5f)
            lineTo(20.5f, 19.5f)
            lineTo(3.5f, 19.5f)
            close()
        }
    }.build()

    /**
     * StarNote colored gallery photo-insert icon (framed landscape with sun & mountains).
     */
    val InsertImage: ImageVector by lazy { buildInsertImage(dark = false) }
    private val InsertImageDark: ImageVector by lazy { buildInsertImage(dark = true) }
    fun insertImage(darkTheme: Boolean): ImageVector = if (darkTheme) InsertImageDark else InsertImage

    /**
     * Whole-notebook handwriting-to-text OCR icon (`A` + scan corner brackets).
     */
    val OcrText: ImageVector by lazy {
        ImageVector.Builder(
            name = "OcrText",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = null,
                stroke = strokeBrush,
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                // Corner viewfinder brackets
                moveTo(3.5f, 7.5f)
                lineTo(3.5f, 4f)
                lineTo(7f, 4f)
                moveTo(17f, 4f)
                lineTo(20.5f, 4f)
                lineTo(20.5f, 7.5f)
                moveTo(3.5f, 16.5f)
                lineTo(3.5f, 20f)
                lineTo(7f, 20f)
                moveTo(17f, 20f)
                lineTo(20.5f, 20f)
                lineTo(20.5f, 16.5f)
                // Central stylized 'A' glyph
                moveTo(8.5f, 16.5f)
                lineTo(12f, 7.5f)
                lineTo(15.5f, 16.5f)
                moveTo(9.7f, 13.6f)
                lineTo(14.3f, 13.6f)
            }
        }.build()
    }

    private fun buildClozeTape(dark: Boolean): ImageVector = ImageVector.Builder(
        name = if (dark) "ClozeTapeDark" else "ClozeTape",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(Color(0xFFFDE68A)),
            stroke = SolidColor(if (dark) Color(0xFFF59E0B) else Color(0xFFD97706)),
            strokeLineWidth = 1.5f,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(3.2f, 14.2f)
            lineTo(15.2f, 4.4f)
            lineTo(20.8f, 9.8f)
            lineTo(8.8f, 19.6f)
            close()
        }
        path(
            fill = null,
            stroke = SolidColor(Color(0xFFB45309)),
            strokeLineWidth = 1.4f,
            strokeLineCap = StrokeCap.Round
        ) {
            moveTo(7.4f, 10.8f)
            lineTo(11.6f, 16.4f)
            moveTo(11.0f, 7.8f)
            lineTo(15.2f, 13.4f)
            moveTo(14.6f, 5.2f)
            lineTo(18.3f, 10.2f)
        }
        path(
            fill = null,
            stroke = SolidColor(if (dark) Color(0xFFE2E8F0) else Color.Black),
            strokeLineWidth = 1.6f,
            strokeLineCap = StrokeCap.Round
        ) {
            moveTo(13.5f, 19.5f)
            lineTo(20.5f, 19.5f)
        }
    }.build()

    /**
     * StarNote-styled Cloze / Masking tape icon (tilted diagonal-striped amber/teal tape band).
     */
    val ClozeTape: ImageVector by lazy { buildClozeTape(dark = false) }
    private val ClozeTapeDark: ImageVector by lazy { buildClozeTape(dark = true) }
    fun clozeTape(darkTheme: Boolean): ImageVector = if (darkTheme) ClozeTapeDark else ClozeTape

    private fun buildCodeBlock(dark: Boolean): ImageVector = ImageVector.Builder(
        name = if (dark) "CodeBlockDark" else "CodeBlock",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(if (dark) Color(0xFF1E293B) else Color(0xFFEFF6FF)),
            stroke = SolidColor(if (dark) Color(0xFF94A3B8) else Color(0xFF334155)),
            strokeLineWidth = 1.6f,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(3.5f, 4.5f)
            lineTo(20.5f, 4.5f)
            lineTo(20.5f, 19.5f)
            lineTo(3.5f, 19.5f)
            close()
        }
        path(
            fill = null,
            stroke = SolidColor(if (dark) Color(0xFFA78BFA) else Color(0xFF7C3AED)),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(9.0f, 9.0f)
            lineTo(6.2f, 12.0f)
            lineTo(9.0f, 15.0f)
        }
        path(
            fill = null,
            stroke = SolidColor(if (dark) Color(0xFF38BDF8) else Color(0xFF0284C7)),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round
        ) {
            moveTo(13.4f, 8.2f)
            lineTo(10.6f, 15.8f)
        }
        path(
            fill = null,
            stroke = SolidColor(if (dark) Color(0xFFA78BFA) else Color(0xFF7C3AED)),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(15.0f, 9.0f)
            lineTo(17.8f, 12.0f)
            lineTo(15.0f, 15.0f)
        }
    }.build()

    /**
     * Syntax-highlighted embedded code block icon (`</>` inside monospace rounded card).
     */
    val CodeBlock: ImageVector by lazy { buildCodeBlock(dark = false) }
    private val CodeBlockDark: ImageVector by lazy { buildCodeBlock(dark = true) }
    fun codeBlock(darkTheme: Boolean): ImageVector = if (darkTheme) CodeBlockDark else CodeBlock

    private fun buildTableGrid(dark: Boolean): ImageVector = ImageVector.Builder(
        name = if (dark) "TableGridDark" else "TableGrid",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(if (dark) Color(0xFF1E3A5F) else Color(0xFFDBEAFE)),
            stroke = null
        ) {
            moveTo(4.0f, 4.5f)
            lineTo(20.0f, 4.5f)
            lineTo(20.0f, 9.5f)
            lineTo(4.0f, 9.5f)
            close()
        }
        path(
            fill = null,
            stroke = SolidColor(if (dark) Color(0xFF60A5FA) else Color(0xFF2563EB)),
            strokeLineWidth = 1.7f,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(4.0f, 4.5f)
            lineTo(20.0f, 4.5f)
            lineTo(20.0f, 19.5f)
            lineTo(4.0f, 19.5f)
            close()
        }
        path(
            fill = null,
            stroke = SolidColor(if (dark) Color(0xFFCBD5E1) else Color(0xFF334155)),
            strokeLineWidth = 1.4f,
            strokeLineCap = StrokeCap.Round
        ) {
            moveTo(4.0f, 9.5f)
            lineTo(20.0f, 9.5f)
            moveTo(4.0f, 14.5f)
            lineTo(20.0f, 14.5f)
            moveTo(9.5f, 4.5f)
            lineTo(9.5f, 19.5f)
            moveTo(14.8f, 4.5f)
            lineTo(14.8f, 19.5f)
        }
    }.build()

    /**
     * Multi-tone N × M table grid icon with highlighted header band for inserting static tables.
     */
    val TableGrid: ImageVector by lazy { buildTableGrid(dark = false) }
    private val TableGridDark: ImageVector by lazy { buildTableGrid(dark = true) }
    fun tableGrid(darkTheme: Boolean): ImageVector = if (darkTheme) TableGridDark else TableGrid

    private fun buildFillBucket(dark: Boolean): ImageVector {
        val outlineColor = SolidColor(if (dark) Color(0xFFE2E8F0) else Color(0xFF1E293B))
        val bucketBodyBrush = Brush.linearGradient(
            colors = listOf(Color(0xFFE2E8F0), Color(0xFF94A3B8)),
            start = Offset(3f, 4f),
            end = Offset(16f, 17f)
        )
        val rimBrush = SolidColor(if (dark) Color(0xFF38BDF8) else Color(0xFF0284C7))
        val splashDropBrush = Brush.linearGradient(
            colors = listOf(Color(0xFF38BDF8), Color(0xFF6366F1), Color(0xFFEC4899)),
            start = Offset(15f, 11f),
            end = Offset(21f, 21f)
        )
        return ImageVector.Builder(
            name = if (dark) "FillBucketDark" else "FillBucket",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            // Paint handle arc
            path(
                fill = null,
                stroke = outlineColor,
                strokeLineWidth = 1.6f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(8.5f, 6.2f)
                curveTo(8.5f, 3.6f, 12.2f, 2.8f, 13.8f, 4.9f)
            }
            // Tilted bucket body
            path(
                fill = bucketBodyBrush,
                stroke = outlineColor,
                strokeLineWidth = 1.55f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(4.0f, 11.4f)
                lineTo(10.6f, 4.8f)
                lineTo(17.5f, 11.7f)
                lineTo(10.9f, 18.3f)
                curveTo(10.0f, 19.2f, 8.6f, 19.2f, 7.7f, 18.3f)
                lineTo(4.0f, 14.6f)
                curveTo(3.1f, 13.7f, 3.1f, 12.3f, 4.0f, 11.4f)
                close()
            }
            // Vibrant paint pool inside tilted mouth
            path(
                fill = rimBrush,
                stroke = null
            ) {
                moveTo(10.2f, 6.2f)
                lineTo(16.2f, 12.2f)
                lineTo(14.5f, 13.9f)
                lineTo(8.5f, 7.9f)
                close()
            }
            // Colorful paint droplet pouring from lip
            path(
                fill = splashDropBrush,
                stroke = outlineColor,
                strokeLineWidth = 1.35f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(18.5f, 13.2f)
                curveTo(19.9f, 15.2f, 20.8f, 16.5f, 20.8f, 18.0f)
                curveTo(20.8f, 19.4f, 19.7f, 20.5f, 18.5f, 20.5f)
                curveTo(17.3f, 20.5f, 16.2f, 19.4f, 16.2f, 18.0f)
                curveTo(16.2f, 16.5f, 17.1f, 15.2f, 18.5f, 13.2f)
                close()
            }
        }.build()
    }

    /**
     * Multi-tone tilted paint bucket + colorful droplet icon for smart region coloring (`FILL_BUCKET`).
     */
    val FillBucket: ImageVector by lazy { buildFillBucket(dark = false) }
    private val FillBucketDark: ImageVector by lazy { buildFillBucket(dark = true) }
    fun fillBucket(darkTheme: Boolean): ImageVector = if (darkTheme) FillBucketDark else FillBucket
}
