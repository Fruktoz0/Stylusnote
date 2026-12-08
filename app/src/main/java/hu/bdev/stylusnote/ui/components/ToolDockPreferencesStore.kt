package hu.bdev.stylusnote.ui.components

import android.content.Context
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntOffset
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import hu.bdev.stylusnote.domain.model.BrushConfig
import hu.bdev.stylusnote.domain.model.BrushToolType
import hu.bdev.stylusnote.domain.model.PageObject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

private val Context.toolDockDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "stylusnote_tool_dock_prefs"
)

/**
 * How the Focus Pen Pro / stylus barrel button triggers [RadialPieMenuOverlay].
 * Short tap always retains Pen ↔ Eraser toggle unless [OFF] makes even `DOWN` immediate.
 */
enum class StylusPieMenuTriggerMode(val labelHu: String) {
    LONG_PRESS("Hosszú nyomás"),
    DOUBLE_PRESS("Dupla nyomás"),
    OFF("Kikapcsolva")
}

/**
 * App-wide persisted state of [FloatingToolDock] shared uniformly across every notebook:
 * normalized viewport position, collapsed 3-button mode vs full bar, vertical orientation,
 * left pull-tab Y fraction, and per-tool independent brush/eraser configurations.
 */
data class ToolDockPrefs(
    val xFraction: Float = 0.62f,
    val yFraction: Float = 0.02f,
    val isCollapsed: Boolean = false,
    val isVertical: Boolean = false,
    val leftTabYFraction: Float = 0.5f,
    val perToolConfigsRaw: String = "",
    val highlighterAutoSize: Boolean = true,
    val topToolbarAutoHide: Boolean = false,
    val pieMenuTriggerMode: StylusPieMenuTriggerMode = StylusPieMenuTriggerMode.LONG_PRESS,
    val cellAutoFitEnabled: Boolean = true,
    val hoverPeekEnabled: Boolean = true,
    val rightTabYFraction: Float = 0.5f,
    val scratchpadTabVisible: Boolean = true,
    val calloutBadgeStyle: PageObject.CalloutBadgeStyle = PageObject.CalloutBadgeStyle.BUBBLE,
    val calloutBadgeSizePt: Float = PageObject.InkCalloutObject.DEFAULT_BADGE_SIZE_PT
)

class ToolDockPreferencesStore(private val context: Context) {

    val prefsFlow: Flow<ToolDockPrefs> = context.toolDockDataStore.data.map { prefs ->
        ToolDockPrefs(
            xFraction = (prefs[KEY_X_FRACTION] ?: 0.62f).coerceIn(0f, 1f),
            yFraction = (prefs[KEY_Y_FRACTION] ?: 0.02f).coerceIn(0f, 1f),
            isCollapsed = prefs[KEY_IS_COLLAPSED] ?: false,
            isVertical = prefs[KEY_IS_VERTICAL] ?: false,
            leftTabYFraction = (prefs[KEY_LEFT_TAB_Y_FRACTION] ?: 0.5f).coerceIn(0.08f, 0.92f),
            perToolConfigsRaw = prefs[KEY_PER_TOOL_CONFIGS] ?: "",
            highlighterAutoSize = prefs[KEY_HIGHLIGHTER_AUTO_SIZE] ?: true,
            topToolbarAutoHide = prefs[KEY_TOP_TOOLBAR_AUTO_HIDE] ?: false,
            pieMenuTriggerMode = prefs[KEY_PIE_MENU_TRIGGER_MODE]
                ?.let { raw -> StylusPieMenuTriggerMode.entries.firstOrNull { it.name == raw } }
                ?: StylusPieMenuTriggerMode.LONG_PRESS,
            cellAutoFitEnabled = prefs[KEY_CELL_AUTO_FIT_ENABLED] ?: true,
            hoverPeekEnabled = prefs[KEY_HOVER_PEEK_ENABLED] ?: true,
            rightTabYFraction = (prefs[KEY_RIGHT_TAB_Y_FRACTION] ?: 0.5f).coerceIn(0.08f, 0.92f),
            scratchpadTabVisible = prefs[KEY_SCRATCHPAD_TAB_VISIBLE] ?: true,
            calloutBadgeStyle = prefs[KEY_CALLOUT_BADGE_STYLE]
                ?.let { raw -> PageObject.CalloutBadgeStyle.entries.firstOrNull { it.name == raw } }
                ?: PageObject.CalloutBadgeStyle.BUBBLE,
            calloutBadgeSizePt = (prefs[KEY_CALLOUT_BADGE_SIZE_PT]
                ?: PageObject.InkCalloutObject.DEFAULT_BADGE_SIZE_PT).coerceIn(18f, 34f)
        )
    }

    suspend fun savePrefs(next: ToolDockPrefs) {
        context.toolDockDataStore.edit { prefs ->
            prefs[KEY_X_FRACTION] = next.xFraction.coerceIn(0f, 1f)
            prefs[KEY_Y_FRACTION] = next.yFraction.coerceIn(0f, 1f)
            prefs[KEY_IS_COLLAPSED] = next.isCollapsed
            prefs[KEY_IS_VERTICAL] = next.isVertical
            prefs[KEY_LEFT_TAB_Y_FRACTION] = next.leftTabYFraction.coerceIn(0.08f, 0.92f)
            if (next.perToolConfigsRaw.isNotEmpty()) {
                prefs[KEY_PER_TOOL_CONFIGS] = next.perToolConfigsRaw
            }
            prefs[KEY_HIGHLIGHTER_AUTO_SIZE] = next.highlighterAutoSize
            prefs[KEY_TOP_TOOLBAR_AUTO_HIDE] = next.topToolbarAutoHide
            prefs[KEY_PIE_MENU_TRIGGER_MODE] = next.pieMenuTriggerMode.name
            prefs[KEY_CELL_AUTO_FIT_ENABLED] = next.cellAutoFitEnabled
            prefs[KEY_HOVER_PEEK_ENABLED] = next.hoverPeekEnabled
            prefs[KEY_RIGHT_TAB_Y_FRACTION] = next.rightTabYFraction.coerceIn(0.08f, 0.92f)
            prefs[KEY_SCRATCHPAD_TAB_VISIBLE] = next.scratchpadTabVisible
            prefs[KEY_CALLOUT_BADGE_STYLE] = next.calloutBadgeStyle.name
            prefs[KEY_CALLOUT_BADGE_SIZE_PT] = next.calloutBadgeSizePt.coerceIn(18f, 34f)
        }
    }

    suspend fun saveCalloutBadgeConfig(
        style: PageObject.CalloutBadgeStyle,
        sizePt: Float
    ) {
        context.toolDockDataStore.edit { prefs ->
            prefs[KEY_CALLOUT_BADGE_STYLE] = style.name
            prefs[KEY_CALLOUT_BADGE_SIZE_PT] = sizePt.coerceIn(18f, 34f)
        }
    }

    suspend fun saveRightTabYFraction(fraction: Float) {
        context.toolDockDataStore.edit { prefs ->
            prefs[KEY_RIGHT_TAB_Y_FRACTION] = fraction.coerceIn(0.08f, 0.92f)
        }
    }

    suspend fun saveScratchpadTabVisible(visible: Boolean) {
        context.toolDockDataStore.edit { prefs ->
            prefs[KEY_SCRATCHPAD_TAB_VISIBLE] = visible
        }
    }

    suspend fun saveHoverPeekEnabled(enabled: Boolean) {
        context.toolDockDataStore.edit { prefs ->
            prefs[KEY_HOVER_PEEK_ENABLED] = enabled
        }
    }

    suspend fun saveCellAutoFitEnabled(enabled: Boolean) {
        context.toolDockDataStore.edit { prefs ->
            prefs[KEY_CELL_AUTO_FIT_ENABLED] = enabled
        }
    }

    suspend fun savePieMenuTriggerMode(mode: StylusPieMenuTriggerMode) {
        context.toolDockDataStore.edit { prefs ->
            prefs[KEY_PIE_MENU_TRIGGER_MODE] = mode.name
        }
    }

    suspend fun saveLeftTabYFraction(fraction: Float) {
        context.toolDockDataStore.edit { prefs ->
            prefs[KEY_LEFT_TAB_Y_FRACTION] = fraction.coerceIn(0.08f, 0.92f)
        }
    }

    suspend fun saveHighlighterAutoSize(enabled: Boolean) {
        context.toolDockDataStore.edit { prefs ->
            prefs[KEY_HIGHLIGHTER_AUTO_SIZE] = enabled
        }
    }

    suspend fun saveTopToolbarAutoHide(enabled: Boolean) {
        context.toolDockDataStore.edit { prefs ->
            prefs[KEY_TOP_TOOLBAR_AUTO_HIDE] = enabled
        }
    }

    suspend fun savePerToolConfigs(map: Map<BrushToolType, BrushConfig>) {
        val encoded = encodePerToolConfigs(map)
        context.toolDockDataStore.edit { prefs ->
            prefs[KEY_PER_TOOL_CONFIGS] = encoded
        }
    }

    companion object {
        private val KEY_X_FRACTION = floatPreferencesKey("dock_x_fraction")
        private val KEY_Y_FRACTION = floatPreferencesKey("dock_y_fraction")
        private val KEY_IS_COLLAPSED = booleanPreferencesKey("dock_is_collapsed")
        private val KEY_IS_VERTICAL = booleanPreferencesKey("dock_is_vertical")
        private val KEY_LEFT_TAB_Y_FRACTION = floatPreferencesKey("left_tab_y_fraction")
        private val KEY_PER_TOOL_CONFIGS = stringPreferencesKey("per_tool_configs_v1")
        private val KEY_HIGHLIGHTER_AUTO_SIZE = booleanPreferencesKey("highlighter_auto_size_v1")
        private val KEY_TOP_TOOLBAR_AUTO_HIDE = booleanPreferencesKey("top_toolbar_auto_hide_v1")
        private val KEY_PIE_MENU_TRIGGER_MODE = stringPreferencesKey("pie_menu_trigger_mode_v1")
        private val KEY_CELL_AUTO_FIT_ENABLED = booleanPreferencesKey("cell_auto_fit_enabled_v1")
        private val KEY_HOVER_PEEK_ENABLED = booleanPreferencesKey("hover_peek_enabled_v1")
        private val KEY_RIGHT_TAB_Y_FRACTION = floatPreferencesKey("right_tab_y_fraction_v1")
        private val KEY_SCRATCHPAD_TAB_VISIBLE = booleanPreferencesKey("scratchpad_tab_visible_v1")
        private val KEY_CALLOUT_BADGE_STYLE = stringPreferencesKey("callout_badge_style_v1")
        private val KEY_CALLOUT_BADGE_SIZE_PT = floatPreferencesKey("callout_badge_size_pt_v1")

        fun defaultToolConfig(toolType: BrushToolType): BrushConfig = when (toolType) {
            BrushToolType.FOUNTAIN_PEN -> BrushConfig(
                toolType = BrushToolType.FOUNTAIN_PEN,
                sizePt = 2.0f,
                colorArgb = BrushConfig.DEFAULT_INK_COLOR_ARGB,
                opacity = 1.0f,
                stabilizationPercent = BrushConfig.DEFAULT_STABILIZATION_PERCENT
            )
            BrushToolType.HIGHLIGHTER -> BrushConfig(
                toolType = BrushToolType.HIGHLIGHTER,
                sizePt = BrushConfig.computeRecommendedHighlighterSizePt(2.0f),
                colorArgb = BrushConfig.DEFAULT_HIGHLIGHTER_COLOR_ARGB,
                opacity = BrushConfig.HIGHLIGHTER_OPACITY,
                stabilizationPercent = 40f
            )
            BrushToolType.CLOZE_TAPE -> BrushConfig(
                toolType = BrushToolType.CLOZE_TAPE,
                sizePt = BrushConfig.DEFAULT_CLOZE_TAPE_SIZE_PT,
                colorArgb = BrushConfig.DEFAULT_CLOZE_TAPE_COLOR_ARGB,
                opacity = 1.0f,
                stabilizationPercent = 0f
            )
            BrushToolType.FILL_BUCKET -> BrushConfig(
                toolType = BrushToolType.FILL_BUCKET,
                sizePt = 2.0f,
                colorArgb = BrushConfig.DEFAULT_FILL_COLOR_ARGB,
                opacity = BrushConfig.DEFAULT_FILL_OPACITY,
                stabilizationPercent = 0f
            )
            BrushToolType.PRECISION_ERASER -> BrushConfig(
                toolType = BrushToolType.PRECISION_ERASER,
                eraserRadiusDp = 18f
            )
            BrushToolType.VECTOR_ERASER -> BrushConfig(
                toolType = BrushToolType.VECTOR_ERASER,
                eraserRadiusDp = 24f
            )
            BrushToolType.LASSO -> BrushConfig(toolType = BrushToolType.LASSO)
            BrushToolType.BALLPOINT_PEN,
            BrushToolType.PENCIL -> BrushConfig(
                toolType = BrushToolType.FOUNTAIN_PEN,
                sizePt = 2.0f
            )
        }

        fun defaultPerToolConfigsMap(): Map<BrushToolType, BrushConfig> = linkedMapOf(
            BrushToolType.FOUNTAIN_PEN to defaultToolConfig(BrushToolType.FOUNTAIN_PEN),
            BrushToolType.HIGHLIGHTER to defaultToolConfig(BrushToolType.HIGHLIGHTER),
            BrushToolType.FILL_BUCKET to defaultToolConfig(BrushToolType.FILL_BUCKET),
            BrushToolType.CLOZE_TAPE to defaultToolConfig(BrushToolType.CLOZE_TAPE),
            BrushToolType.PRECISION_ERASER to defaultToolConfig(BrushToolType.PRECISION_ERASER),
            BrushToolType.VECTOR_ERASER to defaultToolConfig(BrushToolType.VECTOR_ERASER),
            BrushToolType.LASSO to defaultToolConfig(BrushToolType.LASSO)
        )

        fun encodePerToolConfigs(map: Map<BrushToolType, BrushConfig>): String {
            return map.values.joinToString(";") { cfg ->
                BrushPresetStore.encodePreset(cfg)
            }
        }

        fun decodePerToolConfigs(raw: String): Map<BrushToolType, BrushConfig> {
            val result = defaultPerToolConfigsMap().toMutableMap()
            if (raw.isBlank()) return result
            raw.split(";").forEach { token ->
                val decoded = BrushPresetStore.decodePreset(token)
                if (decoded != null) {
                    result[decoded.toolType] = decoded
                }
            }
            return result
        }
    }
}

/**
 * Clamps a floating dock origin inside the viewport bounds and automatically displaces it out of
 * [avoidRectPx] (e.g. the top-left [CanvasTopToolbar]) so opening a notebook never covers header
 * navigation or zoom controls.
 */
fun clampDockOriginPx(
    desiredLeftPx: Float,
    desiredTopPx: Float,
    dockWidthPx: Int,
    dockHeightPx: Int,
    viewportWidthPx: Int,
    viewportHeightPx: Int,
    avoidRectPx: Rect,
    marginPx: Float = 10f
): IntOffset {
    if (viewportWidthPx <= 0 || viewportHeightPx <= 0) {
        return IntOffset(marginPx.roundToInt(), marginPx.roundToInt())
    }
    val w = dockWidthPx.coerceAtLeast(1)
    val h = dockHeightPx.coerceAtLeast(1)
    val maxLeft = (viewportWidthPx - w - marginPx).coerceAtLeast(marginPx)
    val maxTop = (viewportHeightPx - h - marginPx).coerceAtLeast(marginPx)

    var x = desiredLeftPx.coerceIn(marginPx, maxLeft)
    var y = desiredTopPx.coerceIn(marginPx, maxTop)

    if (avoidRectPx.width > 0f && avoidRectPx.height > 0f) {
        val pad = 8f
        val paddedAvoid = Rect(
            left = avoidRectPx.left - pad,
            top = avoidRectPx.top - pad,
            right = avoidRectPx.right + pad,
            bottom = avoidRectPx.bottom + pad
        )
        val dockRect = Rect(x, y, x + w, y + h)
        if (dockRect.overlaps(paddedAvoid)) {
            val rightCandidateX = (avoidRectPx.right + pad).coerceIn(marginPx, maxLeft)
            val fitsRight = rightCandidateX >= avoidRectPx.right + pad - 1f
            if (fitsRight && !Rect(rightCandidateX, y, rightCandidateX + w, y + h).overlaps(paddedAvoid)) {
                x = rightCandidateX
            } else {
                val belowCandidateY = (avoidRectPx.bottom + pad).coerceIn(marginPx, maxTop)
                y = belowCandidateY
            }
        }
    }

    return IntOffset(x.roundToInt(), y.roundToInt())
}
