package hu.bdev.stylusnote.core.hardware

import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import androidx.ink.brush.InputToolType
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.StrokeInput
import androidx.input.motionprediction.MotionEventPredictor
import hu.bdev.stylusnote.core.math.CanvasTransformMatrix
import hu.bdev.stylusnote.core.math.DocPoint
import hu.bdev.stylusnote.core.math.FingerVelocityTracker
import hu.bdev.stylusnote.core.math.OneEuroFilter
import hu.bdev.stylusnote.core.math.ScrollFlingState
import hu.bdev.stylusnote.core.math.TransformSnapshot
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow

/**
 * Hardware-independent pressure response curves (Section 4).
 * Computes `p' = clamp(p, 0, 1)^gamma` without assuming any fixed hardware step count.
 */
enum class PressureCurve(
    val gamma: Float,
    val displayName: String
) {
    SOFT(gamma = 0.7f, displayName = "Lágy"),
    LINEAR(gamma = 1.0f, displayName = "Lineáris"),
    HARD(gamma = 1.5f, displayName = "Kemény");

    fun apply(rawPressure: Float): Float = applyPressureCurve(rawPressure, gamma)
}

/**
 * Applies `p' = clamp(p, 0f, 1f)^gamma`, safeguarding against NaN/Infinity values.
 */
fun applyPressureCurve(rawPressure: Float, gamma: Float): Float {
    if (!rawPressure.isFinite() || !gamma.isFinite()) return 0f
    val clamped = rawPressure.coerceIn(0f, 1f)
    if (gamma == 1.0f) return clamped
    return clamped.toDouble().pow(gamma.toDouble()).toFloat().coerceIn(0f, 1f)
}

/**
 * Hover cursor telemetry emitted for [HoverCursorOverlay].
 */
data class HoverCursorState(
    val isVisible: Boolean = false,
    val isHovering: Boolean = false,
    val screenXPx: Float = 0f,
    val screenYPx: Float = 0f,
    val docXPt: Float = 0f,
    val docYPt: Float = 0f,
    val tiltRadians: Float = 0f,
    val orientationRadians: Float = 0f,
    val isEraserTool: Boolean = false
)

/**
 * Document-space stylus sample ready for conversion into Jetpack Ink [StrokeInput] batches.
 */
data class StylusPointSample(
    val xPt: Float,
    val yPt: Float,
    val elapsedTimeMillis: Long,
    val pressure: Float,
    val tiltRadians: Float,
    val orientationRadians: Float,
    val isEraserTool: Boolean,
    val isRulerSnapped: Boolean = false
)

/**
 * Generates strictly monotonic, uniformly spaced [StylusPointSample] points along a straight
 * magnetic-ruler segment from [startPt] to [endPt], guaranteeing >= 2 distinct timestamps even
 * for minimal taps so Jetpack Ink renders cleanly without native tessellation crashes.
 */
fun buildRulerLineSamples(
    startPt: DocPoint,
    endPt: DocPoint,
    stepPt: Float = 6f,
    durationMs: Long = 160L,
    pressure: Float = 0.65f,
    tiltRadians: Float = 0f,
    orientationRadians: Float = 0f
): List<StylusPointSample> {
    val safeStartX = if (startPt.xPt.isFinite()) startPt.xPt else 0f
    val safeStartY = if (startPt.yPt.isFinite()) startPt.yPt else 0f
    var safeEndX = if (endPt.xPt.isFinite()) endPt.xPt else safeStartX
    var safeEndY = if (endPt.yPt.isFinite()) endPt.yPt else safeStartY
    val dx = safeEndX - safeStartX
    val dy = safeEndY - safeStartY
    val lengthPt = hypot(dx, dy)
    if (lengthPt < 0.25f) {
        safeEndX = safeStartX + 0.35f
        safeEndY = safeStartY
    }
    val effectiveLen = hypot(safeEndX - safeStartX, safeEndY - safeStartY)
    val segments = kotlin.math.ceil((effectiveLen / stepPt.coerceAtLeast(1f)).toDouble())
        .toInt()
        .coerceIn(1, 64)
    val safePressure = if (pressure.isFinite()) pressure.coerceIn(0.15f, 1f) else 0.65f
    val maxTilt = (PI * 0.5).toFloat()
    val safeTilt = if (tiltRadians.isFinite()) tiltRadians.coerceIn(0f, maxTilt) else 0f
    val twoPi = (PI * 2.0).toFloat()
    val rawOrient = if (orientationRadians.isFinite()) orientationRadians else 0f
    val wrappedOrient = ((rawOrient % twoPi) + twoPi) % twoPi
    val safeOrient = if (wrappedOrient >= twoPi) 0f else wrappedOrient
    val totalMs = durationMs.coerceAtLeast(segments.toLong() * 2L)

    val out = ArrayList<StylusPointSample>(segments + 1)
    var lastTimeMs = -1L
    for (i in 0..segments) {
        val t = i.toFloat() / segments.toFloat()
        val x = safeStartX + (safeEndX - safeStartX) * t
        val y = safeStartY + (safeEndY - safeStartY) * t
        val rawTime = ((totalMs * i) / segments)
        val safeTime = if (rawTime <= lastTimeMs) lastTimeMs + 2L else rawTime
        lastTimeMs = safeTime
        out.add(
            StylusPointSample(
                xPt = x,
                yPt = y,
                elapsedTimeMillis = safeTime,
                pressure = safePressure,
                tiltRadians = safeTilt,
                orientationRadians = safeOrient,
                isEraserTool = false,
                isRulerSnapped = true
            )
        )
    }
    return out
}

/**
 * Raw screen-space sample extracted from a `MotionEvent` or predicted `MotionEvent`.
 */
data class RawScreenSample(
    val xPx: Float,
    val yPx: Float,
    val eventTimeMs: Long,
    val eventTimeNanos: Long,
    val pressure: Float,
    val tiltRadians: Float,
    val orientationRadians: Float
)

internal fun computeShiftedStrokeInputPoint(
    xPt: Float,
    yPt: Float,
    offsetXPt: Float,
    offsetYPt: Float
): Pair<Float, Float>? {
    val shiftedX = xPt + offsetXPt
    val shiftedY = yPt + offsetYPt
    return if (shiftedX.isFinite() && shiftedY.isFinite()) shiftedX to shiftedY else null
}

/**
 * Pure-Kotlin batch sample sanitizer enforcing strictly monotonic `elapsedTimeMillis` (>=
 * [minElapsedTimeMillis]) and dropping stationary duplicate points (e.g. clamped magnetic ruler
 * endpoints) before passing samples into native Ink's `MutableStrokeInputBatch`.
 */
fun sanitizeBatchStrokeSamples(
    samples: List<StylusPointSample>,
    offsetXPt: Float = 0f,
    offsetYPt: Float = 0f,
    minElapsedTimeMillis: Long = 0L
): List<StylusPointSample> {
    if (samples.isEmpty()) return emptyList()
    val out = ArrayList<StylusPointSample>(samples.size)
    var lastElapsedMs = minElapsedTimeMillis.coerceAtLeast(0L)
    var prevX = Float.NaN
    var prevY = Float.NaN
    var hasPrevPoint = false
    val maxTilt = (PI * 0.5).toFloat()
    val twoPi = (PI * 2.0).toFloat()

    for (i in 0 until samples.size) {
        val sample = samples[i]
        val (shiftedX, shiftedY) = computeShiftedStrokeInputPoint(
            xPt = sample.xPt,
            yPt = sample.yPt,
            offsetXPt = offsetXPt,
            offsetYPt = offsetYPt
        ) ?: continue
        val rawElapsed = sample.elapsedTimeMillis.coerceAtLeast(minElapsedTimeMillis).coerceAtLeast(0L)
        if (hasPrevPoint && shiftedX == prevX && shiftedY == prevY && rawElapsed <= lastElapsedMs) {
            continue
        }
        val safeElapsed = maxOf(lastElapsedMs, rawElapsed)
        lastElapsedMs = safeElapsed
        prevX = shiftedX
        prevY = shiftedY
        hasPrevPoint = true

        val safePressure = if (sample.pressure.isFinite()) sample.pressure.coerceIn(0f, 1f) else 0f
        val safeTilt = if (sample.tiltRadians.isFinite()) sample.tiltRadians.coerceIn(0f, maxTilt) else 0f
        val rawOrient = if (sample.orientationRadians.isFinite()) sample.orientationRadians else 0f
        val wrappedOrientation = ((rawOrient % twoPi) + twoPi) % twoPi
        val safeOrientation = if (wrappedOrientation >= twoPi) 0f else wrappedOrientation

        out.add(
            sample.copy(
                xPt = shiftedX,
                yPt = shiftedY,
                elapsedTimeMillis = safeElapsed,
                pressure = safePressure,
                tiltRadians = safeTilt,
                orientationRadians = safeOrientation
            )
        )
    }
    return out
}

/**
 * Converts a sequence of [StylusPointSample] points into a [MutableStrokeInputBatch],
 * enforcing Ink's monotonic time, tilt `[0, PI/2]`, and orientation `[0, 2*PI)` invariants.
 */
fun List<StylusPointSample>.toStrokeInputBatch(
    toolType: InputToolType = InputToolType.STYLUS,
    offsetXPt: Float = 0f,
    offsetYPt: Float = 0f,
    minElapsedTimeMillis: Long = 0L
): MutableStrokeInputBatch {
    val batch = MutableStrokeInputBatch()
    val sanitized = sanitizeBatchStrokeSamples(
        samples = this,
        offsetXPt = offsetXPt,
        offsetYPt = offsetYPt,
        minElapsedTimeMillis = minElapsedTimeMillis
    )
    if (sanitized.isEmpty()) return batch

    val reusableInput = StrokeInput()
    for (i in 0 until sanitized.size) {
        val sample = sanitized[i]
        reusableInput.update(
            x = sample.xPt,
            y = sample.yPt,
            elapsedTimeMillis = sample.elapsedTimeMillis,
            toolType = toolType,
            pressure = sample.pressure,
            tiltRadians = sample.tiltRadians,
            orientationRadians = sample.orientationRadians
        )
        batch.add(reusableInput)
    }
    return batch
}

/**
 * Normalized action codes decoupled from `android.view.MotionEvent` for JVM testability.
 */
enum class StylusAction {
    DOWN,
    POINTER_DOWN,
    MOVE,
    UP,
    POINTER_UP,
    CANCEL,
    HOVER_ENTER,
    HOVER_MOVE,
    HOVER_EXIT,
    OTHER
}

/**
 * Single pointer sample inside a [StylusMotionFrame].
 */
data class StylusPointerSnapshot(
    val pointerId: Int,
    val toolType: Int,
    val xPx: Float,
    val yPx: Float,
    val pressure: Float,
    val tiltRadians: Float,
    val orientationRadians: Float,
    val touchMajorPx: Float = 0f
)

/**
 * Complete pointer frame dispatched to [StylusInputRouter].
 */
data class StylusMotionFrame<TEvent>(
    val action: StylusAction,
    val actionIndex: Int,
    val flags: Int,
    val buttonState: Int,
    val eventTimeMs: Long,
    val eventTimeNanos: Long,
    val pointers: List<StylusPointerSnapshot>,
    val historyForActivePointer: List<RawScreenSample> = emptyList(),
    val deviceMeta: StylusInputDeviceMeta? = null,
    val rawEvent: TEvent? = null
)

/**
 * Bridge over [MotionEventPredictor] guaranteeing raw recording, sample extraction,
 * and mandatory `finally { recycle() }` cleanup.
 */
interface MotionPredictorBridge<TEvent> {
    fun record(event: TEvent)
    fun predict(): TEvent?
    fun extractPredictedSamples(predictedEvent: TEvent, pointerId: Int): List<RawScreenSample>
    fun recycle(predictedEvent: TEvent)
}

/**
 * Android View implementation of [MotionPredictorBridge] backed by Jetpack
 * `androidx.input:input-motionprediction`.
 */
class AndroidMotionEventPredictorBridge(
    view: View
) : MotionPredictorBridge<MotionEvent> {

    private val predictor: MotionEventPredictor = MotionEventPredictor.newInstance(view)

    override fun record(event: MotionEvent) {
        predictor.record(event)
    }

    override fun predict(): MotionEvent? = predictor.predict()

    override fun extractPredictedSamples(
        predictedEvent: MotionEvent,
        pointerId: Int
    ): List<RawScreenSample> {
        val pointerIdx = predictedEvent.findPointerIndex(pointerId)
        if (pointerIdx < 0) return emptyList()

        val historySize = predictedEvent.historySize
        val samples = ArrayList<RawScreenSample>(historySize + 1)
        for (h in 0 until historySize) {
            val eventMs = predictedEvent.getHistoricalEventTime(h)
            samples.add(
                RawScreenSample(
                    xPx = predictedEvent.getHistoricalX(pointerIdx, h),
                    yPx = predictedEvent.getHistoricalY(pointerIdx, h),
                    eventTimeMs = eventMs,
                    eventTimeNanos = eventMs * 1_000_000L,
                    pressure = predictedEvent.getHistoricalPressure(pointerIdx, h),
                    tiltRadians = predictedEvent.getHistoricalAxisValue(
                        MotionEvent.AXIS_TILT,
                        pointerIdx,
                        h
                    ),
                    orientationRadians = predictedEvent.getHistoricalAxisValue(
                        MotionEvent.AXIS_ORIENTATION,
                        pointerIdx,
                        h
                    )
                )
            )
        }

        val currentMs = predictedEvent.eventTime
        samples.add(
            RawScreenSample(
                xPx = predictedEvent.getX(pointerIdx),
                yPx = predictedEvent.getY(pointerIdx),
                eventTimeMs = currentMs,
                eventTimeNanos = currentMs * 1_000_000L,
                pressure = predictedEvent.getPressure(pointerIdx),
                tiltRadians = predictedEvent.getAxisValue(MotionEvent.AXIS_TILT, pointerIdx),
                orientationRadians = predictedEvent.getAxisValue(
                    MotionEvent.AXIS_ORIENTATION,
                    pointerIdx
                )
            )
        )
        return samples
    }

    override fun recycle(predictedEvent: MotionEvent) {
        predictedEvent.recycle()
    }
}

/**
 * Downstream sink receiving either zero-latency raw `MotionEvent` calls (0% stabilization)
 * or One-Euro filtered document-space batches (>0% stabilization).
 */
interface WetStrokeSink<TEvent> {
    fun onStartRawStroke(event: TEvent, pointerId: Int, isEraserTool: Boolean)
    fun onAddToRawStroke(realEvent: TEvent, predictedEvent: TEvent?, pointerId: Int)
    fun onFinishRawStroke(event: TEvent, pointerId: Int)

    fun onStartBatchStroke(firstSample: StylusPointSample, toolType: InputToolType)
    fun onAddBatchToStroke(
        realSamples: List<StylusPointSample>,
        predictedSamples: List<StylusPointSample>,
        toolType: InputToolType
    )
    fun onFinishBatchStroke(finalSamples: List<StylusPointSample>, toolType: InputToolType)

    fun onCancelActiveStroke()
}

/**
 * Central hardware input router for Xiaomi Pad 8 + Xiaomi Focus Pen Pro (Section 4).
 *
 * Responsibilities:
 * 1. Strict palm rejection (`TOOL_TYPE_STYLUS` / `TOOL_TYPE_ERASER` only; optional finger mode).
 * 2. Immediate `cancelStroke` on `ACTION_CANCEL` or `FLAG_CANCELED`.
 * 3. Two ink pipelines:
 *    - `stabilization == 0%`: raw `MotionEvent` + prediction directly to `InProgressStrokesView`.
 *    - `stabilization > 0%`: iterates `0 until historySize`, filters real coordinates via
 *      [OneEuroFilter], and keeps predicted samples unfiltered to avoid overshoot hooks.
 * 4. Always records raw events into `MotionEventPredictor` BEFORE filtering and always recycles
 *    predicted events inside a `finally` block.
 * 5. Two-finger pan/zoom navigation locked out whenever a stylus stroke is active.
 * 6. Hover cursor tracking and Focus Pen Pro primary button toggle (`KEYCODE_STYLUS_BUTTON_PRIMARY`
 *    and `BUTTON_STYLUS_PRIMARY`).
 */
class StylusInputRouter<TEvent>(
    private val transformMatrix: CanvasTransformMatrix,
    private val oneEuroFilter: OneEuroFilter,
    private val wetStrokeSink: WetStrokeSink<TEvent>,
    internal val predictorBridge: MotionPredictorBridge<TEvent>? = null,
    private val onTransformChanged: () -> Unit = {},
    private val onHoverStateChanged: (HoverCursorState) -> Unit = {},
    private val onTogglePenEraser: () -> Unit = {},
    private val onCanvasTouchStart: () -> Unit = {},
    private val onNavigationGestureEnd: () -> Unit = {},
    private val onSingleFingerTap: (xPx: Float, yPx: Float) -> Unit = { _, _ -> },
    private val onVerticalFling: ((velocityYPxPerSec: Float) -> Boolean)? = null,
    private val onCancelFling: () -> Unit = {}
) {
    companion object {
        const val POST_STYLUS_PALM_GRACE_WINDOW_MS = 850L
        const val ONE_FINGER_VERTICAL_TOUCH_SLOP_PX = 22f
        const val MAX_FINGER_CONTACT_MAJOR_PX = 95f
        const val TOOL_TYPE_PALM_COMPAT = 5
    }

    var allowFingerDrawing: Boolean = false
    var pressureCurve: PressureCurve = PressureCurve.LINEAR
    var rulerSnapScreenPoint: ((xPx: Float, yPx: Float) -> Pair<Float, Float>?)? = null

    internal var activeStrokePointerId: Int? = null
    private var activeStrokeStartTimeMs: Long = 0L
    private var activeStrokeIsStylus: Boolean = false
    private var activeStrokeToolType: InputToolType = InputToolType.STYLUS
    private var activeStrokeSnappedToRuler: Boolean = false

    private var singleFingerPanActive: Boolean = false
    private var singleFingerMoved: Boolean = false
    private var singleFingerPanUnlocked: Boolean = false
    private var singleFingerAccumulatedDxPx: Float = 0f
    private var singleFingerAccumulatedDyPx: Float = 0f
    private var prevSinglePointerId: Int = -1
    private var prevSingleXPx: Float = 0f
    private var prevSingleYPx: Float = 0f
    private var singleFingerDownXPx: Float = 0f
    private var singleFingerDownYPx: Float = 0f
    private var singleFingerDownTimeMs: Long = Long.MIN_VALUE
    private var singleFingerMaxDistPx: Float = 0f
    private var fingerNavStartSnapshot: TransformSnapshot? = null
    private var fingerNavStartTimeMs: Long = Long.MIN_VALUE
    private var stylusSeenInGesture: Boolean = false
    private var lastStylusActivityTimeMs: Long = Long.MIN_VALUE
    private var isStylusHovering: Boolean = false
    private var palmRejectedInCurrentTouchGesture: Boolean = false

    private var twoFingerNavActive: Boolean = false
    private var prevNavPointerId0: Int = -1
    private var prevNavPointerId1: Int = -1
    private var prevNavSpanPx: Float = 0f
    private var prevNavCentroidXPx: Float = 0f
    private var prevNavCentroidYPx: Float = 0f

    private val fingerVelocityTracker = FingerVelocityTracker()
    private var lastObservedStylusButtonMask: Int = 0

    val isStylusStrokeActive: Boolean
        get() = activeStrokePointerId != null && activeStrokeIsStylus

    val isStrokeActive: Boolean
        get() = activeStrokePointerId != null

    fun setStabilizationPercent(percent: Float) {
        oneEuroFilter.setStabilizationPercent(percent)
    }

    internal val isStabilizationBypassed: Boolean
        get() = oneEuroFilter.isBypassed

    internal fun needsDeviceMetaForButtonState(buttonState: Int): Boolean =
        buttonState != lastObservedStylusButtonMask

    /**
     * Zero-allocation hot path for active `ACTION_MOVE` strokes when stabilization is 0% (`isBypassed`),
     * button state has not changed, and no cancellation flag is present.
     */
    internal fun tryProcessActiveRawMove(
        rawEvent: TEvent,
        actionMasked: Int,
        flags: Int,
        buttonState: Int,
        eventTimeMs: Long,
        hasActivePointer: Boolean
    ): Boolean {
        if (actionMasked != MotionEvent.ACTION_MOVE) return false
        if ((flags and MotionEvent.FLAG_CANCELED) != 0) return false
        val pointerId = activeStrokePointerId ?: return false
        if (!oneEuroFilter.isBypassed) return false
        if (buttonState != lastObservedStylusButtonMask) return false
        if (!hasActivePointer) return false

        if (activeStrokeIsStylus) {
            lastStylusActivityTimeMs = eventTimeMs
            isStylusHovering = false
        }
        val predictedEvent = predictorBridge?.predict()
        try {
            wetStrokeSink.onAddToRawStroke(
                realEvent = rawEvent,
                predictedEvent = predictedEvent,
                pointerId = pointerId
            )
        } finally {
            if (predictedEvent != null) {
                predictorBridge?.recycle(predictedEvent)
            }
        }
        return true
    }

    /**
     * Handles standard Android stylus button keys (`KEYCODE_STYLUS_BUTTON_PRIMARY/SECONDARY/TERTIARY/TAIL`)
     * and Focus Pen Pro HID button presses without reacting to key repeats.
     */
    fun onKeyDown(
        keyCode: Int,
        repeatCount: Int = 0,
        deviceMeta: StylusInputDeviceMeta? = null
    ): Boolean {
        val isStylusToggleKey = StylusHardwareShortcutDetector.shouldToggleEraserForKeyDown(
            keyCode = keyCode,
            repeatCount = 0,
            deviceMeta = deviceMeta
        )
        if (!isStylusToggleKey) return false
        if (repeatCount == 0) {
            onTogglePenEraser()
        }
        return true
    }

    fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean =
        onKeyDown(
            keyCode = keyCode,
            repeatCount = event?.repeatCount ?: 0,
            deviceMeta = event?.device?.toStylusDeviceMeta(event.source)
        )

    fun processGenericMotionButtonEvent(
        actionMasked: Int,
        actionButton: Int,
        buttonState: Int,
        deviceMeta: StylusInputDeviceMeta? = null
    ): Boolean {
        if (actionMasked == MotionEvent.ACTION_BUTTON_PRESS) {
            if (StylusHardwareShortcutDetector.shouldToggleEraserForActionButtonPress(actionButton, deviceMeta)) {
                lastObservedStylusButtonMask = buttonState
                StylusShortcutDebugBus.recordMotionButtonEvent(actionButton, deviceMeta, matchedToggle = true)
                onTogglePenEraser()
                return true
            }
        } else if (actionMasked == MotionEvent.ACTION_BUTTON_RELEASE) {
            lastObservedStylusButtonMask = buttonState
        }
        return false
    }

    /**
     * Processes a touch or stylus [StylusMotionFrame].
     * Returns `true` if the frame was consumed by drawing, cancellation, or two-finger navigation.
     */
    fun processTouchFrame(frame: StylusMotionFrame<TEvent>): Boolean {
        detectPrimaryStylusButtonEdge(frame.buttonState, frame.deviceMeta)

        val hasFlagCanceled = (frame.flags and MotionEvent.FLAG_CANCELED) != 0
        val isFullCancel = frame.action == StylusAction.CANCEL ||
            (hasFlagCanceled && frame.action != StylusAction.POINTER_UP)
        if (isFullCancel) {
            val hadState = activeStrokePointerId != null || twoFingerNavActive || singleFingerMoved
            cancelAllActiveGestures()
            return hadState
        }
        if (frame.action == StylusAction.POINTER_UP && hasFlagCanceled) {
            val canceledPointer = frame.pointers.getOrNull(frame.actionIndex)
            if (canceledPointer?.pointerId == activeStrokePointerId) {
                cancelAllActiveGestures()
                return true
            }
            // OS rejected only a palm/unintentional pointer; roll back any partial palm shift while keeping an active stylus stroke alive.
            palmRejectedInCurrentTouchGesture = true
            resetFingerNavigationState(rollbackAppliedTransform = true)
            return activeStrokePointerId != null
        }

        if (frame.action == StylusAction.DOWN) {
            onCancelFling()
            onCanvasTouchStart()
        }

        // Track any active stylus/eraser pointer so subsequent palm touches are suppressed during hand lift.
        val hasStylusInFrame = frame.pointers.any {
            it.toolType == MotionEvent.TOOL_TYPE_STYLUS ||
                it.toolType == MotionEvent.TOOL_TYPE_ERASER
        }
        if (hasStylusInFrame) {
            lastStylusActivityTimeMs = frame.eventTimeMs
            isStylusHovering = false
            stylusSeenInGesture = true
        }

        // Check if a stylus/eraser pointer is initiating a new stroke (even mid-pan).
        if (frame.action == StylusAction.DOWN || frame.action == StylusAction.POINTER_DOWN) {
            val actionPointer = frame.pointers.getOrNull(frame.actionIndex)
            if (actionPointer != null && isAcceptedDrawingPointer(actionPointer, frame.pointers.size)) {
                val isStylusOrEraser = actionPointer.toolType == MotionEvent.TOOL_TYPE_STYLUS ||
                    actionPointer.toolType == MotionEvent.TOOL_TYPE_ERASER

                // Roll back any in-progress 1-finger or simultaneous-palm shift when stylus hits the glass,
                // while preserving an already-completed 2-finger pinch/zoom across a fresh ACTION_DOWN.
                if (isStylusOrEraser) {
                    val isOngoingPalmTakeover = frame.action == StylusAction.POINTER_DOWN ||
                        singleFingerPanActive ||
                        singleFingerPanUnlocked
                    resetFingerNavigationState(rollbackAppliedTransform = isOngoingPalmTakeover)
                    palmRejectedInCurrentTouchGesture = true
                    if (activeStrokePointerId != null && !activeStrokeIsStylus) {
                        cancelActiveStrokeOnly()
                    }
                }

                // If no stroke is currently active, begin a new one.
                if (activeStrokePointerId == null) {
                    startStrokeForPointer(frame, actionPointer, isStylusOrEraser)
                    return true
                }
            } else if (activeStrokePointerId != null && !activeStrokeIsStylus &&
                frame.action == StylusAction.POINTER_DOWN &&
                frame.pointers.count { it.toolType == MotionEvent.TOOL_TYPE_FINGER } >= 2
            ) {
                // Cancel single-finger stroke if user places a second finger to pinch-zoom.
                cancelActiveStrokeOnly()
            } else if (actionPointer != null) {
                // Lock out 1-finger/2-finger pan for this touch sequence if any palm or post-stylus grace contact arrives.
                if (actionPointer.toolType == TOOL_TYPE_PALM_COMPAT ||
                    actionPointer.touchMajorPx > MAX_FINGER_CONTACT_MAJOR_PX ||
                    (frame.action == StylusAction.DOWN && isWithinPalmGraceWindow(frame.eventTimeMs))
                ) {
                    palmRejectedInCurrentTouchGesture = true
                    resetFingerNavigationState(rollbackAppliedTransform = true)
                }
            }
        }

        // Route updates for the active stroke.
        val currentStrokePointerId = activeStrokePointerId
        if (currentStrokePointerId != null) {
            val activePointer = frame.pointers.firstOrNull { it.pointerId == currentStrokePointerId }
            return when (frame.action) {
                StylusAction.MOVE -> {
                    if (activePointer != null) {
                        addMoveToStroke(frame, activePointer)
                    }
                    true
                }
                StylusAction.UP -> {
                    finishStrokeForPointer(frame, activePointer)
                    if (activeStrokeIsStylus || hasStylusInFrame) {
                        lastStylusActivityTimeMs = frame.eventTimeMs
                    }
                    stylusSeenInGesture = false
                    palmRejectedInCurrentTouchGesture = false
                    resetFingerNavigationState()
                    true
                }
                StylusAction.POINTER_UP -> {
                    val liftedPointer = frame.pointers.getOrNull(frame.actionIndex)
                    if (liftedPointer?.pointerId == currentStrokePointerId) {
                        if (activeStrokeIsStylus) {
                            lastStylusActivityTimeMs = frame.eventTimeMs
                        }
                        finishStrokeForPointer(frame, liftedPointer)
                    }
                    true
                }
                else -> true
            }
        }

        // Ignore all finger gestures while a stylus stroke is active; otherwise allow vertical 1-finger scroll / 2-finger pinch.
        return handleTwoFingerNavigation(frame)
    }

    /**
     * Processes hover events (`ACTION_HOVER_ENTER`, `ACTION_HOVER_MOVE`, `ACTION_HOVER_EXIT`)
     * to track stylus proximity for palm rejection and Focus Pen Pro hover button presses.
     * Hover cursor rendering is intentionally kept hidden (`isVisible = false`).
     */
    fun processHoverFrame(frame: StylusMotionFrame<TEvent>): Boolean {
        detectPrimaryStylusButtonEdge(frame.buttonState, frame.deviceMeta)

        if (frame.action == StylusAction.HOVER_EXIT) {
            isStylusHovering = false
            lastStylusActivityTimeMs = frame.eventTimeMs
            onHoverStateChanged(HoverCursorState(isVisible = false, isHovering = false))
            return true
        }

        if (frame.action != StylusAction.HOVER_ENTER && frame.action != StylusAction.HOVER_MOVE) {
            return false
        }

        val pointer = frame.pointers.firstOrNull {
            it.toolType == MotionEvent.TOOL_TYPE_STYLUS ||
                it.toolType == MotionEvent.TOOL_TYPE_ERASER
        } ?: return false

        isStylusHovering = true
        lastStylusActivityTimeMs = frame.eventTimeMs
        val docPt = transformMatrix.screenToDoc(pointer.xPx, pointer.yPx)
        onHoverStateChanged(
            HoverCursorState(
                isVisible = false,
                isHovering = true,
                screenXPx = pointer.xPx,
                screenYPx = pointer.yPx,
                docXPt = docPt.xPt,
                docYPt = docPt.yPt,
                tiltRadians = pointer.tiltRadians,
                orientationRadians = pointer.orientationRadians,
                isEraserTool = pointer.toolType == MotionEvent.TOOL_TYPE_ERASER
            )
        )
        return true
    }

    private fun startStrokeForPointer(
        frame: StylusMotionFrame<TEvent>,
        pointer: StylusPointerSnapshot,
        isStylusOrEraser: Boolean
    ) {
        activeStrokePointerId = pointer.pointerId
        activeStrokeStartTimeMs = frame.eventTimeMs
        activeStrokeIsStylus = isStylusOrEraser
        activeStrokeToolType = when (pointer.toolType) {
            MotionEvent.TOOL_TYPE_STYLUS, MotionEvent.TOOL_TYPE_ERASER -> InputToolType.STYLUS
            else -> InputToolType.TOUCH
        }

        oneEuroFilter.reset()
        onHoverStateChanged(HoverCursorState(isVisible = false, isHovering = false))

        val isEraser = pointer.toolType == MotionEvent.TOOL_TYPE_ERASER
        activeStrokeSnappedToRuler = !isEraser &&
            rulerSnapScreenPoint?.invoke(pointer.xPx, pointer.yPx) != null
        if (oneEuroFilter.isBypassed && !activeStrokeSnappedToRuler && frame.rawEvent != null) {
            wetStrokeSink.onStartRawStroke(frame.rawEvent, pointer.pointerId, isEraser)
        } else {
            val sample = toFilteredDocSample(
                xPx = pointer.xPx,
                yPx = pointer.yPx,
                eventTimeMs = frame.eventTimeMs,
                eventTimeNanos = frame.eventTimeNanos,
                rawPressure = pointer.pressure,
                tiltRadians = pointer.tiltRadians,
                orientationRadians = pointer.orientationRadians,
                isEraser = isEraser,
                applyFilter = !activeStrokeSnappedToRuler
            )
            wetStrokeSink.onStartBatchStroke(sample, activeStrokeToolType)
        }
    }

    private fun addMoveToStroke(
        frame: StylusMotionFrame<TEvent>,
        activePointer: StylusPointerSnapshot
    ) {
        val predictedEvent = predictorBridge?.predict()
        try {
            if (oneEuroFilter.isBypassed && !activeStrokeSnappedToRuler && frame.rawEvent != null) {
                wetStrokeSink.onAddToRawStroke(
                    realEvent = frame.rawEvent,
                    predictedEvent = predictedEvent,
                    pointerId = activePointer.pointerId
                )
            } else {
                val isEraser = activePointer.toolType == MotionEvent.TOOL_TYPE_ERASER
                val realSamples = ArrayList<StylusPointSample>(frame.historyForActivePointer.size + 1)
                for (i in 0 until frame.historyForActivePointer.size) {
                    val h = frame.historyForActivePointer[i]
                    realSamples.add(
                        toFilteredDocSample(
                            xPx = h.xPx,
                            yPx = h.yPx,
                            eventTimeMs = h.eventTimeMs,
                            eventTimeNanos = h.eventTimeNanos,
                            rawPressure = h.pressure,
                            tiltRadians = h.tiltRadians,
                            orientationRadians = h.orientationRadians,
                            isEraser = isEraser,
                            applyFilter = !activeStrokeSnappedToRuler
                        )
                    )
                }
                realSamples.add(
                    toFilteredDocSample(
                        xPx = activePointer.xPx,
                        yPx = activePointer.yPx,
                        eventTimeMs = frame.eventTimeMs,
                        eventTimeNanos = frame.eventTimeNanos,
                        rawPressure = activePointer.pressure,
                        tiltRadians = activePointer.tiltRadians,
                        orientationRadians = activePointer.orientationRadians,
                        isEraser = isEraser,
                        applyFilter = !activeStrokeSnappedToRuler
                    )
                )

                // Predicted points MUST bypass OneEuroFilter to avoid phase-lag overshoot hooks,
                // and must be skipped when snapping along the magnetic ruler edge to prevent
                // duplicate or non-monotonic prediction inputs. Anchor prediction displacement to
                // the filtered tip so stabilized strokes never show a spatial jump to the predicted head.
                val rawPredicted = if (!activeStrokeSnappedToRuler && predictedEvent != null) {
                    predictorBridge?.extractPredictedSamples(predictedEvent, activePointer.pointerId)
                        ?: emptyList()
                } else {
                    emptyList()
                }
                val predictedSamples = if (rawPredicted.isEmpty()) {
                    emptyList()
                } else {
                    val rawCurrentDoc = transformMatrix.screenToDoc(activePointer.xPx, activePointer.yPx)
                    val filteredTip = realSamples.last()
                    val lagOffsetX = filteredTip.xPt - rawCurrentDoc.xPt
                    val lagOffsetY = filteredTip.yPt - rawCurrentDoc.yPt
                    ArrayList<StylusPointSample>(rawPredicted.size).apply {
                        for (i in 0 until rawPredicted.size) {
                            val p = rawPredicted[i]
                            if (p.eventTimeMs <= frame.eventTimeMs) continue
                            val sample = toFilteredDocSample(
                                xPx = p.xPx,
                                yPx = p.yPx,
                                eventTimeMs = p.eventTimeMs,
                                eventTimeNanos = p.eventTimeNanos,
                                rawPressure = p.pressure,
                                tiltRadians = p.tiltRadians,
                                orientationRadians = p.orientationRadians,
                                isEraser = isEraser,
                                applyFilter = false
                            )
                            add(
                                sample.copy(
                                    xPt = sample.xPt + lagOffsetX,
                                    yPt = sample.yPt + lagOffsetY
                                )
                            )
                        }
                    }
                }

                wetStrokeSink.onAddBatchToStroke(
                    realSamples = realSamples,
                    predictedSamples = predictedSamples,
                    toolType = activeStrokeToolType
                )
            }
        } finally {
            if (predictedEvent != null) {
                predictorBridge?.recycle(predictedEvent)
            }
        }
    }

    private fun finishStrokeForPointer(
        frame: StylusMotionFrame<TEvent>,
        pointer: StylusPointerSnapshot?
    ) {
        val pointerId = activeStrokePointerId ?: return
        val toolType = activeStrokeToolType
        val wasBypassed = oneEuroFilter.isBypassed && !activeStrokeSnappedToRuler

        try {
            if (wasBypassed && frame.rawEvent != null) {
                wetStrokeSink.onFinishRawStroke(frame.rawEvent, pointerId)
            } else {
                val finalSamples = if (pointer != null) {
                    val isEraser = pointer.toolType == MotionEvent.TOOL_TYPE_ERASER
                    val out = ArrayList<StylusPointSample>(frame.historyForActivePointer.size + 1)
                    for (i in 0 until frame.historyForActivePointer.size) {
                        val h = frame.historyForActivePointer[i]
                        out.add(
                            toFilteredDocSample(
                                xPx = h.xPx,
                                yPx = h.yPx,
                                eventTimeMs = h.eventTimeMs,
                                eventTimeNanos = h.eventTimeNanos,
                                rawPressure = h.pressure,
                                tiltRadians = h.tiltRadians,
                                orientationRadians = h.orientationRadians,
                                isEraser = isEraser,
                                applyFilter = !activeStrokeSnappedToRuler
                            )
                        )
                    }
                    out.add(
                        toFilteredDocSample(
                            xPx = pointer.xPx,
                            yPx = pointer.yPx,
                            eventTimeMs = frame.eventTimeMs,
                            eventTimeNanos = frame.eventTimeNanos,
                            rawPressure = pointer.pressure,
                            tiltRadians = pointer.tiltRadians,
                            orientationRadians = pointer.orientationRadians,
                            isEraser = isEraser,
                            applyFilter = !activeStrokeSnappedToRuler
                        )
                    )
                    out
                } else {
                    emptyList()
                }
                wetStrokeSink.onFinishBatchStroke(finalSamples, toolType)
            }
        } finally {
            activeStrokePointerId = null
            activeStrokeIsStylus = false
            activeStrokeSnappedToRuler = false
            oneEuroFilter.reset()
        }
    }

    private fun toFilteredDocSample(
        xPx: Float,
        yPx: Float,
        eventTimeMs: Long,
        eventTimeNanos: Long,
        rawPressure: Float,
        tiltRadians: Float,
        orientationRadians: Float,
        isEraser: Boolean,
        applyFilter: Boolean
    ): StylusPointSample {
        val snappedCoords = if (activeStrokeSnappedToRuler && !isEraser) {
            rulerSnapScreenPoint?.invoke(xPx, yPx)
        } else {
            null
        }
        val effectiveXPx = snappedCoords?.first ?: xPx
        val effectiveYPx = snappedCoords?.second ?: yPx
        val docPt = transformMatrix.screenToDoc(effectiveXPx, effectiveYPx)
        val finalPt = if (applyFilter) {
            val filtered = oneEuroFilter.filterNanos(docPt.xPt, docPt.yPt, eventTimeNanos)
            filtered
        } else {
            null
        }
        val xPt = finalPt?.x ?: docPt.xPt
        val yPt = finalPt?.y ?: docPt.yPt

        return StylusPointSample(
            xPt = xPt,
            yPt = yPt,
            elapsedTimeMillis = (eventTimeMs - activeStrokeStartTimeMs).coerceAtLeast(0L),
            pressure = pressureCurve.apply(rawPressure),
            tiltRadians = tiltRadians,
            orientationRadians = orientationRadians,
            isEraserTool = isEraser,
            isRulerSnapped = snappedCoords != null
        )
    }

    private fun handleTwoFingerNavigation(frame: StylusMotionFrame<TEvent>): Boolean {
        if (isStylusStrokeActive) {
            resetFingerNavigationState(rollbackAppliedTransform = false)
            return false
        }

        val hasSystemPalmTool = frame.pointers.any { it.toolType == TOOL_TYPE_PALM_COMPAT }
        if (hasSystemPalmTool) {
            palmRejectedInCurrentTouchGesture = true
            resetFingerNavigationState(rollbackAppliedTransform = true)
            return false
        }

        // Exclude lifted pointer on POINTER_UP/UP and ignore active stylus/eraser/palm tools.
        val activeFingers = frame.pointers.filterIndexed { index, pointer ->
            val isLifting = (frame.action == StylusAction.UP || frame.action == StylusAction.POINTER_UP) &&
                index == frame.actionIndex
            val isStylusOrEraser = pointer.toolType == MotionEvent.TOOL_TYPE_STYLUS ||
                pointer.toolType == MotionEvent.TOOL_TYPE_ERASER ||
                pointer.toolType == TOOL_TYPE_PALM_COMPAT
            !isLifting && !isStylusOrEraser
        }

        if (activeFingers.isEmpty()) {
            val isSingleFingerTap = frame.action == StylusAction.UP &&
                singleFingerPanActive &&
                !twoFingerNavActive &&
                !singleFingerMoved &&
                !stylusSeenInGesture &&
                !palmRejectedInCurrentTouchGesture &&
                singleFingerMaxDistPx < 16f &&
                singleFingerDownTimeMs != Long.MIN_VALUE &&
                (frame.eventTimeMs - singleFingerDownTimeMs) in 0L..340L
            val tapX = singleFingerDownXPx
            val tapY = singleFingerDownYPx
            val canFling = frame.action == StylusAction.UP &&
                singleFingerPanUnlocked &&
                !twoFingerNavActive &&
                !stylusSeenInGesture &&
                !palmRejectedInCurrentTouchGesture
            val releaseVelocityY = if (canFling) {
                fingerVelocityTracker.computeVelocityYPxPerSec(frame.eventTimeMs)
            } else {
                0f
            }
            val wasNavigating = twoFingerNavActive || singleFingerMoved
            resetFingerNavigationState(rollbackAppliedTransform = false)
            if (frame.action == StylusAction.UP || frame.action == StylusAction.CANCEL) {
                stylusSeenInGesture = false
                palmRejectedInCurrentTouchGesture = false
            }
            val startedFling = canFling &&
                abs(releaseVelocityY) >= ScrollFlingState.MIN_FLING_VELOCITY_PX_PER_S &&
                (onVerticalFling?.invoke(releaseVelocityY) == true)
            if (wasNavigating && !startedFling) {
                onNavigationGestureEnd()
            }
            if (isSingleFingerTap) {
                onSingleFingerTap(tapX, tapY)
                return true
            }
            return wasNavigating || startedFling
        }

        val hasOversizedPalm = activeFingers.any { it.touchMajorPx > MAX_FINGER_CONTACT_MAJOR_PX }
        if (hasOversizedPalm) {
            palmRejectedInCurrentTouchGesture = true
            resetFingerNavigationState(rollbackAppliedTransform = true)
            return false
        }

        if (stylusSeenInGesture ||
            palmRejectedInCurrentTouchGesture ||
            (!twoFingerNavActive && isWithinPalmGraceWindow(frame.eventTimeMs))
        ) {
            palmRejectedInCurrentTouchGesture = true
            resetFingerNavigationState(rollbackAppliedTransform = true)
            return false
        }

        if (activeFingers.size == 1) {
            val f = activeFingers[0]
            if (twoFingerNavActive) {
                // Seamless downgrade from 2-finger pinch to 1-finger vertical pan without coordinate jumps.
                twoFingerNavActive = false
                prevNavPointerId0 = -1
                prevNavPointerId1 = -1
                singleFingerPanActive = true
                singleFingerMoved = true
                singleFingerPanUnlocked = true
                singleFingerAccumulatedDxPx = 0f
                singleFingerAccumulatedDyPx = 0f
                prevSinglePointerId = f.pointerId
                prevSingleXPx = f.xPx
                prevSingleYPx = f.yPx
                fingerVelocityTracker.reset()
                fingerVelocityTracker.addSample(f.yPx, frame.eventTimeMs)
                return true
            }
            if (allowFingerDrawing) {
                palmRejectedInCurrentTouchGesture = true
                resetFingerNavigationState(rollbackAppliedTransform = false)
                return false
            }
            if (!singleFingerPanActive || prevSinglePointerId != f.pointerId) {
                if (fingerNavStartSnapshot == null) {
                    fingerNavStartSnapshot = transformMatrix.snapshot()
                    fingerNavStartTimeMs = frame.eventTimeMs
                }
                singleFingerPanActive = true
                singleFingerMoved = false
                singleFingerPanUnlocked = false
                singleFingerAccumulatedDxPx = 0f
                singleFingerAccumulatedDyPx = 0f
                prevSinglePointerId = f.pointerId
                prevSingleXPx = f.xPx
                prevSingleYPx = f.yPx
                singleFingerDownXPx = f.xPx
                singleFingerDownYPx = f.yPx
                singleFingerDownTimeMs = frame.eventTimeMs
                singleFingerMaxDistPx = 0f
                fingerVelocityTracker.reset()
                fingerVelocityTracker.addSample(f.yPx, frame.eventTimeMs)
                return false
            }
            fingerVelocityTracker.addSample(f.yPx, frame.eventTimeMs)
            val distFromDown = hypot(
                (f.xPx - singleFingerDownXPx).toDouble(),
                (f.yPx - singleFingerDownYPx).toDouble()
            ).toFloat()
            singleFingerMaxDistPx = max(singleFingerMaxDistPx, distFromDown)
            val dx = f.xPx - prevSingleXPx
            val dy = f.yPx - prevSingleYPx
            prevSingleXPx = f.xPx
            prevSingleYPx = f.yPx

            if (!singleFingerPanUnlocked) {
                singleFingerAccumulatedDxPx += dx
                singleFingerAccumulatedDyPx += dy
                val absAccX = abs(singleFingerAccumulatedDxPx)
                val absAccY = abs(singleFingerAccumulatedDyPx)
                if (absAccY >= ONE_FINGER_VERTICAL_TOUCH_SLOP_PX && absAccY > absAccX * 1.15f) {
                    singleFingerPanUnlocked = true
                    singleFingerMoved = true
                    // Lock 1-finger scrolling strictly to vertical movement (dx = 0f).
                    transformMatrix.panBy(0f, singleFingerAccumulatedDyPx)
                    onTransformChanged()
                }
                return singleFingerMoved
            }

            if (dy != 0f) {
                singleFingerMoved = true
                // Lock 1-finger scrolling strictly to vertical movement (dx = 0f).
                transformMatrix.panBy(0f, dy)
                onTransformChanged()
            }
            return singleFingerMoved
        }

        singleFingerPanActive = false
        singleFingerPanUnlocked = false
        singleFingerAccumulatedDxPx = 0f
        singleFingerAccumulatedDyPx = 0f
        prevSinglePointerId = -1

        val p0 = activeFingers[0]
        val p1 = activeFingers[1]
        val centroidX = (p0.xPx + p1.xPx) * 0.5f
        val centroidY = (p0.yPx + p1.yPx) * 0.5f
        val span = hypot((p1.xPx - p0.xPx).toDouble(), (p1.yPx - p0.yPx).toDouble()).toFloat()

        val samePointerPair = twoFingerNavActive &&
            prevNavPointerId0 == p0.pointerId &&
            prevNavPointerId1 == p1.pointerId

        if (samePointerPair && prevNavSpanPx > 1f && span > 1f) {
            val zoomFactor = span / prevNavSpanPx
            val panDx = centroidX - prevNavCentroidXPx
            val panDy = centroidY - prevNavCentroidYPx
            // Anchor scaling at the previous centroid so the doc point stays locked under the fingers after applying panDx/panDy.
            transformMatrix.zoomAroundScreenPoint(
                focalXPx = prevNavCentroidXPx,
                focalYPx = prevNavCentroidYPx,
                zoomFactor = zoomFactor,
                panDeltaXPx = panDx,
                panDeltaYPx = panDy
            )
            onTransformChanged()
        }

        if (fingerNavStartSnapshot == null) {
            fingerNavStartSnapshot = transformMatrix.snapshot()
            fingerNavStartTimeMs = frame.eventTimeMs
        }
        prevNavPointerId0 = p0.pointerId
        prevNavPointerId1 = p1.pointerId
        prevNavSpanPx = span
        prevNavCentroidXPx = centroidX
        prevNavCentroidYPx = centroidY
        twoFingerNavActive = true
        return true
    }

    private fun isWithinPalmGraceWindow(eventTimeMs: Long): Boolean {
        if (isStylusHovering) return true
        val last = lastStylusActivityTimeMs
        if (last == Long.MIN_VALUE || eventTimeMs < last) return false
        return (eventTimeMs - last) < POST_STYLUS_PALM_GRACE_WINDOW_MS
    }

    private fun resetFingerNavigationState(rollbackAppliedTransform: Boolean = false) {
        val snapshot = fingerNavStartSnapshot
        val hadAppliedMovement = singleFingerMoved || twoFingerNavActive
        if (rollbackAppliedTransform && hadAppliedMovement && snapshot != null &&
            transformMatrix.version != snapshot.version
        ) {
            transformMatrix.setTransform(snapshot.scale, snapshot.panXPx, snapshot.panYPx)
            onTransformChanged()
        }
        fingerNavStartSnapshot = null
        fingerNavStartTimeMs = Long.MIN_VALUE
        singleFingerPanActive = false
        singleFingerMoved = false
        singleFingerPanUnlocked = false
        singleFingerAccumulatedDxPx = 0f
        singleFingerAccumulatedDyPx = 0f
        prevSinglePointerId = -1
        singleFingerDownXPx = 0f
        singleFingerDownYPx = 0f
        singleFingerDownTimeMs = Long.MIN_VALUE
        singleFingerMaxDistPx = 0f
        twoFingerNavActive = false
        prevNavPointerId0 = -1
        prevNavPointerId1 = -1
        fingerVelocityTracker.reset()
    }

    private fun isAcceptedDrawingPointer(
        pointer: StylusPointerSnapshot,
        totalPointerCount: Int
    ): Boolean = when (pointer.toolType) {
        MotionEvent.TOOL_TYPE_STYLUS,
        MotionEvent.TOOL_TYPE_ERASER -> true
        MotionEvent.TOOL_TYPE_FINGER -> allowFingerDrawing && totalPointerCount == 1
        else -> false
    }

    internal fun hasAcceptedToolForPrediction(event: MotionEvent): Boolean {
        for (i in 0 until event.pointerCount) {
            val tool = event.getToolType(i)
            if (tool == MotionEvent.TOOL_TYPE_STYLUS ||
                tool == MotionEvent.TOOL_TYPE_ERASER ||
                (allowFingerDrawing && tool == MotionEvent.TOOL_TYPE_FINGER && event.pointerCount == 1)
            ) {
                return true
            }
        }
        return false
    }

    private fun detectPrimaryStylusButtonEdge(
        buttonState: Int,
        deviceMeta: StylusInputDeviceMeta? = null
    ) {
        if (StylusHardwareShortcutDetector.hasNewlyPressedButton(
                previousButtonState = lastObservedStylusButtonMask,
                currentButtonState = buttonState,
                deviceMeta = deviceMeta
            )
        ) {
            StylusShortcutDebugBus.recordMotionButtonEvent(buttonState, deviceMeta, matchedToggle = true)
            onTogglePenEraser()
        }
        lastObservedStylusButtonMask = buttonState
    }

    private fun cancelActiveStrokeOnly() {
        if (activeStrokePointerId != null) {
            wetStrokeSink.onCancelActiveStroke()
            activeStrokePointerId = null
            activeStrokeIsStylus = false
            activeStrokeSnappedToRuler = false
            oneEuroFilter.reset()
        }
    }

    private fun cancelAllActiveGestures() {
        cancelActiveStrokeOnly()
        resetFingerNavigationState(rollbackAppliedTransform = true)
        stylusSeenInGesture = false
        palmRejectedInCurrentTouchGesture = false
    }
}

private fun MotionEvent.toStylusMotionFrame(
    trackedPointerId: Int?,
    includeHistory: Boolean = true,
    includeDeviceMeta: Boolean = true
): StylusMotionFrame<MotionEvent> {
    val mappedAction = when (actionMasked) {
        MotionEvent.ACTION_DOWN -> StylusAction.DOWN
        MotionEvent.ACTION_POINTER_DOWN -> StylusAction.POINTER_DOWN
        MotionEvent.ACTION_MOVE -> StylusAction.MOVE
        MotionEvent.ACTION_UP -> StylusAction.UP
        MotionEvent.ACTION_POINTER_UP -> StylusAction.POINTER_UP
        MotionEvent.ACTION_CANCEL -> StylusAction.CANCEL
        MotionEvent.ACTION_HOVER_ENTER -> StylusAction.HOVER_ENTER
        MotionEvent.ACTION_HOVER_MOVE -> StylusAction.HOVER_MOVE
        MotionEvent.ACTION_HOVER_EXIT -> StylusAction.HOVER_EXIT
        else -> StylusAction.OTHER
    }

    val pointers = ArrayList<StylusPointerSnapshot>(pointerCount)
    for (i in 0 until pointerCount) {
        val toolType = getToolType(i)
        val isStylusPointer =
            toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER
        val touchMajor = getTouchMajor(i).let { major ->
            if (major > 0f) major else getToolMajor(i)
        }
        pointers.add(
            StylusPointerSnapshot(
                pointerId = getPointerId(i),
                toolType = toolType,
                xPx = getX(i),
                yPx = getY(i),
                pressure = getPressure(i),
                tiltRadians = if (isStylusPointer) getAxisValue(MotionEvent.AXIS_TILT, i) else 0f,
                orientationRadians = if (isStylusPointer) {
                    getAxisValue(MotionEvent.AXIS_ORIENTATION, i)
                } else {
                    0f
                },
                touchMajorPx = touchMajor
            )
        )
    }

    val historySamples = if (includeHistory && trackedPointerId != null && historySize > 0) {
        val idx = findPointerIndex(trackedPointerId)
        if (idx >= 0) {
            ArrayList<RawScreenSample>(historySize).apply {
                for (h in 0 until historySize) {
                    val hTimeMs = getHistoricalEventTime(h)
                    add(
                        RawScreenSample(
                            xPx = getHistoricalX(idx, h),
                            yPx = getHistoricalY(idx, h),
                            eventTimeMs = hTimeMs,
                            eventTimeNanos = hTimeMs * 1_000_000L,
                            pressure = getHistoricalPressure(idx, h),
                            tiltRadians = getHistoricalAxisValue(MotionEvent.AXIS_TILT, idx, h),
                            orientationRadians = getHistoricalAxisValue(
                                MotionEvent.AXIS_ORIENTATION,
                                idx,
                                h
                            )
                        )
                    )
                }
            }
        } else {
            emptyList()
        }
    } else {
        emptyList()
    }

    return StylusMotionFrame(
        action = mappedAction,
        actionIndex = actionIndex,
        flags = flags,
        buttonState = buttonState,
        eventTimeMs = eventTime,
        eventTimeNanos = eventTime * 1_000_000L,
        pointers = pointers,
        historyForActivePointer = historySamples,
        deviceMeta = if (includeDeviceMeta) device.toStylusDeviceMeta(source) else null,
        rawEvent = this
    )
}

/**
 * Type-safe Android `MotionEvent` entry points for [StylusInputRouter]<[MotionEvent]>.
 */
fun StylusInputRouter<MotionEvent>.onTouchEvent(event: MotionEvent): Boolean {
    // Record raw MotionEvent BEFORE any filtering or fast path when it involves a drawing pointer.
    val hasAcceptedTool = hasAcceptedToolForPrediction(event)
    if (hasAcceptedTool &&
        event.actionMasked != MotionEvent.ACTION_CANCEL &&
        ((event.flags and MotionEvent.FLAG_CANCELED) == 0 ||
            event.actionMasked == MotionEvent.ACTION_POINTER_UP)
    ) {
        predictorBridge?.record(event)
    }
    val activePtrId = activeStrokePointerId
    if (activePtrId != null &&
        tryProcessActiveRawMove(
            rawEvent = event,
            actionMasked = event.actionMasked,
            flags = event.flags,
            buttonState = event.buttonState,
            eventTimeMs = event.eventTime,
            hasActivePointer = event.findPointerIndex(activePtrId) >= 0
        )
    ) {
        return true
    }
    val frame = event.toStylusMotionFrame(
        trackedPointerId = activePtrId,
        includeHistory = !isStabilizationBypassed,
        includeDeviceMeta = needsDeviceMetaForButtonState(event.buttonState)
    )
    return processTouchFrame(frame)
}

fun StylusInputRouter<MotionEvent>.onHoverEvent(event: MotionEvent): Boolean {
    val frame = event.toStylusMotionFrame(
        trackedPointerId = null,
        includeHistory = false,
        includeDeviceMeta = needsDeviceMetaForButtonState(event.buttonState)
    )
    return processHoverFrame(frame)
}

fun StylusInputRouter<MotionEvent>.onGenericMotionEvent(event: MotionEvent): Boolean =
    processGenericMotionButtonEvent(
        actionMasked = event.actionMasked,
        actionButton = event.actionButton,
        buttonState = event.buttonState,
        deviceMeta = event.device.toStylusDeviceMeta(event.source)
    )
