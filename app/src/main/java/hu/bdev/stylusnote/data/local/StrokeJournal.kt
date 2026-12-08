package hu.bdev.stylusnote.data.local

import hu.bdev.stylusnote.core.math.ShapeMeta
import hu.bdev.stylusnote.domain.model.AffineTransform2D
import hu.bdev.stylusnote.domain.model.BrushConfig
import hu.bdev.stylusnote.domain.model.BrushToolType
import hu.bdev.stylusnote.domain.model.CanvasAction
import hu.bdev.stylusnote.domain.model.PageObject
import hu.bdev.stylusnote.domain.model.PersistedStrokeRecord
import hu.bdev.stylusnote.ui.canvas.IndexedDryStroke
import hu.bdev.stylusnote.ui.canvas.JournalCommitSink
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.abs
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

data class PageLoadRecoveryResult(
    val strokes: List<PersistedStrokeRecord>,
    val objects: List<PageObject>,
    val isReadOnly: Boolean,
    val sourceFormatVersion: Int,
    val discardedCorruptRecords: Int,
    val skippedUnknownRecords: Int,
    val usedBrushFallback: Boolean,
    val hadUncompactedJournal: Boolean
)

data class StartupRecoverySummary(
    val scannedPageCount: Int,
    val recoveredPageIds: List<String>,
    val totalDiscardedCorruptRecords: Int,
    val readOnlyPageIds: List<String>
)

/**
 * Crash-safe binary persistence engine for a single page directory (`pages/<pageId>/`),
 * managing `page.snote` (atomic compacted snapshot) and `page.journal` (append-only WAL)
 * per Section 9.1 – 9.4.
 *
 * All disk writes run sequentially through a single-threaded dispatcher ([writerDispatcher]) under
 * [ioMutex] with batched `FileChannel.force(false)` within `<= 1_000 ms`, immediate [flushAndSync]
 * on lifecycle pauses (`onPause`/`onStop`), and atomic compaction (`page.snote.tmp` ->
 * `ATOMIC_MOVE` -> truncated journal).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StrokeJournal(
    val pageDirectory: File,
    private val compactionThresholdRecords: Int = DEFAULT_COMPACTION_THRESHOLD_RECORDS,
    private val compactionThresholdBytes: Long = DEFAULT_COMPACTION_THRESHOLD_BYTES,
    private val fsyncDebounceMs: Long = DEFAULT_FSYNC_INTERVAL_MS,
    private val writerDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
    private val activeBrushConfigProvider: () -> BrushConfig = { BrushConfig() },
    private val shapeMetaProvider: (String) -> ShapeMeta? = { null },
    private val onMutationCommitted: () -> Unit = {}
) : JournalCommitSink {

    val snapshotFile: File get() = File(pageDirectory, SNAPSHOT_FILE_NAME)
    val snapshotTempFile: File get() = File(pageDirectory, SNAPSHOT_TEMP_FILE_NAME)
    val journalFile: File get() = File(pageDirectory, JOURNAL_FILE_NAME)

    private val ioMutex = directoryMutexFor(pageDirectory)
    private val scope = CoroutineScope(SupervisorJob() + writerDispatcher)
    private val pendingJobsLock = Any()
    private val pendingMutationJobs = LinkedHashSet<Job>()
    private var pendingFsyncJob: Job? = null
    @Volatile
    private var hasRecoveredFromDisk: Boolean = false
    @Volatile
    private var openedGeneration: Long = 0L

    private val liveStrokes = LinkedHashMap<String, PersistedStrokeRecord>()
    private val liveObjects = LinkedHashMap<String, PageObject>()
    private val removedCacheLock = Any()
    private val removedStrokeCache = object : LinkedHashMap<String, PersistedStrokeRecord>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PersistedStrokeRecord>?): Boolean =
            size > MAX_REMOVED_STROKE_CACHE
    }

    private var journalChannel: FileChannel? = null
    private var journalRecordCount: Int = 0
    private var journalUnsynced: Boolean = false

    @Volatile
    var isReadOnly: Boolean = false
        private set

    @Volatile
    var sourceFormatVersion: Int = PageFileFormat.CURRENT_FORMAT_VERSION
        private set

    @Volatile
    var hasLocalMutationsSinceOpen: Boolean = false
        private set

    fun consumeLocalMutationsFlag(): Boolean {
        val had = hasLocalMutationsSinceOpen
        hasLocalMutationsSinceOpen = false
        return had
    }

    /**
     * Loads `page.snote` (if present), applies [FormatMigrator], replays valid `page.journal`
     * records, and silently drops any truncated or CRC-failed tail record caused by a crash.
     */
    suspend fun openAndRecover(): PageLoadRecoveryResult = withContext(writerDispatcher) {
        ioMutex.withLock {
            closeChannelLocked()
            liveStrokes.clear()
            liveObjects.clear()
            journalRecordCount = 0
            journalUnsynced = false
            isReadOnly = false
            sourceFormatVersion = PageFileFormat.CURRENT_FORMAT_VERSION
            hasRecoveredFromDisk = true
            openedGeneration = directoryGenerationCounter(pageDirectory).incrementAndGet()

            pageDirectory.mkdirs()

            var discardedCorrupt = 0
            var skippedUnknown = 0
            var usedFallback = false
            var hadUncompactedJournal = false

            if (snapshotFile.exists() && snapshotFile.length() > 0L) {
                val snapResult = BufferedInputStream(FileInputStream(snapshotFile)).use { input ->
                    PageFileFormat.readAllValidFrames(input, stopOnCorruptTail = true)
                }
                sourceFormatVersion = snapResult.header.formatVersion
                discardedCorrupt += snapResult.discardedCorruptRecords
                skippedUnknown += snapResult.skippedUnknownRecords

                val inspection = FormatMigrator.inspectHeader(snapResult.header)
                if (inspection is FormatInspectionResult.ReadOnlyHigherVersion) {
                    isReadOnly = true
                }

                val frames = FormatMigrator.migrateFramesIfNeeded(
                    header = snapResult.header,
                    frames = snapResult.frames
                )
                for (frame in frames) {
                    if (applyFrameToMemoryLocked(frame)) {
                        usedFallback = true
                    }
                }
            }

            if (journalFile.exists() && journalFile.length() > 0L) {
                val journalResult = BufferedInputStream(FileInputStream(journalFile)).use { input ->
                    PageFileFormat.readAllValidFrames(input, stopOnCorruptTail = true)
                }
                if (journalResult.header.formatVersion > sourceFormatVersion) {
                    sourceFormatVersion = journalResult.header.formatVersion
                }
                val jInspection = FormatMigrator.inspectHeader(journalResult.header)
                if (jInspection is FormatInspectionResult.ReadOnlyHigherVersion) {
                    isReadOnly = true
                }
                discardedCorrupt += journalResult.discardedCorruptRecords
                skippedUnknown += journalResult.skippedUnknownRecords

                if (journalResult.frames.isNotEmpty() || journalResult.discardedCorruptRecords > 0) {
                    hadUncompactedJournal = true
                }

                val frames = FormatMigrator.migrateFramesIfNeeded(
                    header = journalResult.header,
                    frames = journalResult.frames
                )
                for (frame in frames) {
                    if (applyFrameToMemoryLocked(frame)) {
                        usedFallback = true
                    }
                }
                journalRecordCount = frames.size

                // Trim any corrupt tail from the live journal when safe to mutate.
                if (!isReadOnly && journalResult.discardedCorruptRecords > 0) {
                    rewriteJournalHeaderAndFramesLocked(frames)
                }
            } else if (!isReadOnly) {
                ensureJournalOpenLocked()
            }

            if (!isReadOnly && journalChannel == null) {
                ensureJournalOpenLocked()
            }

            PageLoadRecoveryResult(
                strokes = liveStrokes.values.toList(),
                objects = liveObjects.values.toList(),
                isReadOnly = isReadOnly,
                sourceFormatVersion = sourceFormatVersion,
                discardedCorruptRecords = discardedCorrupt,
                skippedUnknownRecords = skippedUnknown,
                usedBrushFallback = usedFallback || liveStrokes.values.any { it.usedFallbackBrush },
                hadUncompactedJournal = hadUncompactedJournal
            )
        }
    }

    private fun launchTrackedMutation(block: suspend () -> Unit) {
        lateinit var job: Job
        synchronized(pendingJobsLock) {
            job = scope.launch { block() }
            pendingMutationJobs.add(job)
        }
        job.invokeOnCompletion {
            synchronized(pendingJobsLock) {
                pendingMutationJobs.remove(job)
            }
        }
    }

    private fun rememberRemovedStroke(record: PersistedStrokeRecord) {
        synchronized(removedCacheLock) {
            removedStrokeCache[record.id] = record
        }
    }

    private fun lookupRememberedStroke(entry: IndexedDryStroke): PersistedStrokeRecord? {
        val cached = synchronized(removedCacheLock) { removedStrokeCache[entry.id] } ?: return null
        val sameColorRgb = (cached.canonicalColorArgb and 0x00FFFFFF) ==
            (entry.stroke.brush.colorIntArgb and 0x00FFFFFF)
        val sameBounds = abs(cached.bounds.leftPt - entry.bounds.leftPt) <= 0.5f &&
            abs(cached.bounds.topPt - entry.bounds.topPt) <= 0.5f &&
            abs(cached.bounds.rightPt - entry.bounds.rightPt) <= 0.5f &&
            abs(cached.bounds.bottomPt - entry.bounds.bottomPt) <= 0.5f
        return if (sameColorRgb && sameBounds) cached else null
    }

    private fun buildPersistedRecordsForAction(
        entries: List<IndexedDryStroke>,
        preferCachedSnapshot: Boolean = true
    ): List<PersistedStrokeRecord> {
        if (entries.isEmpty()) return emptyList()
        val activeBrush = activeBrushConfigProvider()
        return entries.map { entry ->
            if (preferCachedSnapshot) {
                lookupRememberedStroke(entry)?.let { cached -> return@map cached }
            }
            val strokeColorArgb = entry.stroke.brush.colorIntArgb
            val canonicalRgb = if (strokeColorArgb != 0) {
                (0xFF shl 24) or (strokeColorArgb and 0x00FFFFFF)
            } else {
                activeBrush.colorArgb
            }
            val toolType = when {
                entry.isHighlighter -> BrushToolType.HIGHLIGHTER
                activeBrush.toolType == BrushToolType.HIGHLIGHTER -> BrushToolType.FOUNTAIN_PEN
                else -> activeBrush.toolType
            }
            val inferredBrush = activeBrush.copy(
                toolType = toolType,
                sizePt = entry.stroke.brush.size,
                colorArgb = canonicalRgb
            )
            StrokeBinarySerializer.fromIndexedDryStroke(
                entry = entry,
                brushConfig = inferredBrush,
                shapeMeta = shapeMetaProvider(entry.id)
            )
        }
    }

    /**
     * [JournalCommitSink] entrypoint invoked directly by `StylusDrawingSurface` when wet ink strokes
     * complete `wet -> dry` handoff on `ACTION_UP`. Captures immutable references on the caller
     * thread and runs point extraction + JNI protobuf/gzip serialization on [writerDispatcher].
     */
    override fun onStrokesCommitted(strokes: List<IndexedDryStroke>) {
        if (strokes.isEmpty()) return
        val activeBrush = activeBrushConfigProvider()
        val entriesWithMeta = strokes.map { entry -> entry to shapeMetaProvider(entry.id) }
        launchTrackedMutation {
            val persisted = entriesWithMeta.map { (entry, shapeMeta) ->
                StrokeBinarySerializer.fromIndexedDryStroke(
                    entry = entry,
                    brushConfig = activeBrush,
                    shapeMeta = shapeMeta
                )
            }
            appendAddStrokes(persisted)
        }
    }

    override fun onStrokesTransformed(strokeIds: List<String>, affine: AffineTransform2D) {
        if (strokeIds.isEmpty()) return
        launchTrackedMutation {
            appendTransformStrokes(strokeIds, affine)
        }
    }

    override fun onStrokesRecolored(strokeIds: List<String>, canonicalColorArgb: Int) {
        if (strokeIds.isEmpty()) return
        launchTrackedMutation {
            appendRecolorStrokes(strokeIds, canonicalColorArgb)
        }
    }

    override fun onStrokesDeleted(strokeIds: List<String>) {
        if (strokeIds.isEmpty()) return
        launchTrackedMutation {
            appendRemoveStrokes(strokeIds)
        }
    }

    override fun onObjectsAdded(objects: List<PageObject>) {
        if (objects.isEmpty()) return
        launchTrackedMutation {
            objects.forEach { appendAddObject(it) }
        }
    }

    override fun onObjectsUpdated(objects: List<PageObject>) {
        if (objects.isEmpty()) return
        launchTrackedMutation {
            objects.forEach { appendUpdateObject(it) }
        }
    }

    override fun onObjectsDeleted(objectIds: List<String>) {
        if (objectIds.isEmpty()) return
        launchTrackedMutation {
            objectIds.forEach { appendRemoveObject(it) }
        }
    }

    override fun onCanvasActionApplied(action: CanvasAction) {
        enqueueCanvasActionForward(action)
    }

    /**
     * Asynchronously mirrors an Undo (`applyInverse`) delta from [CanvasStateHolder] onto disk
     * sequentially on [writerDispatcher], guaranteed to complete before [closeBlocking] compacts.
     */
    fun enqueueCanvasActionInverse(action: CanvasAction) {
        launchTrackedMutation {
            applyCanvasActionInverse(action)
        }
    }

    /**
     * Asynchronously mirrors a Redo (`applyForward`) delta from [CanvasStateHolder] onto disk
     * sequentially on [writerDispatcher], guaranteed to complete before [closeBlocking] compacts.
     */
    fun enqueueCanvasActionForward(action: CanvasAction) {
        launchTrackedMutation {
            applyCanvasActionForward(action)
        }
    }

    suspend fun applyCanvasActionForward(action: CanvasAction) {
        when (action) {
            is CanvasAction.AddedStrokes -> {
                appendAddStrokes(buildPersistedRecordsForAction(action.strokes))
            }
            is CanvasAction.RemovedStrokes -> {
                appendRemoveStrokes(action.strokes.map { it.id })
            }
            is CanvasAction.TransformedStrokes -> {
                appendTransformStrokes(action.strokeIds, action.transform)
            }
            is CanvasAction.RecoloredStrokes -> {
                appendRecolorEntries(action.afterStrokes)
            }
            is CanvasAction.CompositeAction -> {
                for (i in 0 until action.actions.size) {
                    applyCanvasActionForward(action.actions[i])
                }
            }
            is CanvasAction.AddedObject -> appendAddObject(action.pageObject)
            is CanvasAction.RemovedObject -> appendRemoveObject(action.pageObject.id)
            is CanvasAction.UpdatedObject -> appendUpdateObject(action.afterObject)
        }
    }

    suspend fun applyCanvasActionInverse(action: CanvasAction) {
        when (action) {
            is CanvasAction.AddedStrokes -> {
                appendRemoveStrokes(action.strokes.map { it.id })
            }
            is CanvasAction.RemovedStrokes -> {
                appendAddStrokes(buildPersistedRecordsForAction(action.strokes))
            }
            is CanvasAction.TransformedStrokes -> {
                val invTransform = action.transform.invert()
                val allPresentInJournal = ioMutex.withLock {
                    action.strokeIds.all { liveStrokes.containsKey(it) }
                }
                if (invTransform != null && allPresentInJournal) {
                    appendTransformStrokes(action.strokeIds, invTransform)
                } else {
                    appendRemoveStrokes(action.strokeIds)
                    appendAddStrokes(
                        buildPersistedRecordsForAction(
                            entries = action.beforeStrokes,
                            preferCachedSnapshot = false
                        )
                    )
                }
            }
            is CanvasAction.RecoloredStrokes -> {
                appendRecolorEntries(action.beforeStrokes)
            }
            is CanvasAction.CompositeAction -> {
                for (i in action.actions.size - 1 downTo 0) {
                    applyCanvasActionInverse(action.actions[i])
                }
            }
            is CanvasAction.AddedObject -> appendRemoveObject(action.pageObject.id)
            is CanvasAction.RemovedObject -> appendAddObject(action.pageObject)
            is CanvasAction.UpdatedObject -> appendUpdateObject(action.beforeObject)
        }
    }

    private suspend fun appendRecolorEntries(entries: List<IndexedDryStroke>) {
        if (entries.isEmpty()) return
        val groupedIdsByColor = LinkedHashMap<Int, MutableList<String>>()
        for (entry in entries) {
            val rgb = entry.stroke.brush.colorIntArgb and 0x00FFFFFF
            val canonical = (0xFF shl 24) or rgb
            groupedIdsByColor.getOrPut(canonical) { ArrayList() }.add(entry.id)
        }
        for ((color, ids) in groupedIdsByColor) {
            appendRecolorStrokes(ids, color)
        }
    }

    suspend fun appendAddStrokes(records: List<PersistedStrokeRecord>) {
        if (records.isEmpty()) return
        val encodedFrames = records.map { rec ->
            rec to PageFileFormat.encodeFrameBytes(
                type = SnotRecordType.ADD_STROKE,
                payload = StrokeBinarySerializer.encodeStrokeRecord(rec)
            )
        }
        appendEncodedBatch(encodedFrames.map { it.second }) {
            for ((rec, _) in encodedFrames) {
                liveStrokes[rec.id] = rec
            }
        }
    }

    suspend fun appendRemoveStrokes(strokeIds: List<String>) {
        if (strokeIds.isEmpty()) return
        val frames = strokeIds.map { id ->
            PageFileFormat.encodeFrameBytes(
                type = SnotRecordType.REMOVE_STROKE,
                payload = StrokeBinarySerializer.encodeIdPayload(id)
            )
        }
        appendEncodedBatch(frames) {
            for (id in strokeIds) {
                liveStrokes.remove(id)?.let(::rememberRemovedStroke)
            }
        }
    }

    suspend fun appendTransformStrokes(strokeIds: List<String>, affine: AffineTransform2D) {
        if (strokeIds.isEmpty()) return
        val frames = strokeIds.map { id ->
            PageFileFormat.encodeFrameBytes(
                type = SnotRecordType.TRANSFORM_STROKE,
                payload = StrokeBinarySerializer.encodeTransformDelta(id, affine)
            )
        }
        appendEncodedBatch(frames) {
            for (id in strokeIds) {
                liveStrokes[id]?.let { existing ->
                    liveStrokes[id] = existing.withTransform(affine)
                }
            }
        }
    }

    suspend fun appendRecolorStrokes(strokeIds: List<String>, canonicalColorArgb: Int) {
        if (strokeIds.isEmpty()) return
        val frames = strokeIds.map { id ->
            PageFileFormat.encodeFrameBytes(
                type = SnotRecordType.RECOLOR_STROKE,
                payload = StrokeBinarySerializer.encodeRecolorDelta(id, canonicalColorArgb)
            )
        }
        appendEncodedBatch(frames) {
            for (id in strokeIds) {
                liveStrokes[id]?.let { existing ->
                    liveStrokes[id] = existing.copy(
                        canonicalColorArgb = canonicalColorArgb,
                        brushConfig = existing.brushConfig.copy(colorArgb = canonicalColorArgb)
                    )
                }
            }
        }
    }

    suspend fun appendAddObject(obj: PageObject) {
        val frame = PageFileFormat.encodeFrameBytes(
            type = SnotRecordType.ADD_OBJECT,
            payload = StrokeBinarySerializer.encodePageObject(obj)
        )
        appendEncodedBatch(listOf(frame)) {
            liveObjects[obj.id] = obj
        }
    }

    suspend fun appendUpdateObject(obj: PageObject) {
        val frame = PageFileFormat.encodeFrameBytes(
            type = SnotRecordType.UPDATE_OBJECT,
            payload = StrokeBinarySerializer.encodePageObject(obj)
        )
        appendEncodedBatch(listOf(frame)) {
            liveObjects[obj.id] = obj
        }
    }

    suspend fun appendRemoveObject(objectId: String) {
        val frame = PageFileFormat.encodeFrameBytes(
            type = SnotRecordType.REMOVE_OBJECT,
            payload = StrokeBinarySerializer.encodeIdPayload(objectId)
        )
        appendEncodedBatch(listOf(frame)) {
            liveObjects.remove(objectId)
        }
    }

    /**
     * Forces an immediate `fsync` of all appended journal bytes (called in `onPause` / `onStop`).
     */
    suspend fun flushAndSync() = withContext(writerDispatcher) {
        ioMutex.withLock {
            pendingFsyncJob?.cancel()
            pendingFsyncJob = null
            if (!isReadOnly && journalUnsynced) {
                journalChannel?.force(false)
                journalUnsynced = false
            }
        }
    }

    /**
     * Atomically writes the full live stroke + object state into `page.snote.tmp`, fsyncs it,
     * replaces `page.snote` via `ATOMIC_MOVE` (Section 9.3), and truncates `page.journal`.
     */
    suspend fun compactNow() = withContext(writerDispatcher) {
        ioMutex.withLock {
            compactLocked()
        }
    }

    private fun snapshotPendingMutationJobs(): List<Job> = synchronized(pendingJobsLock) {
        pendingMutationJobs.toList()
    }

    /**
     * Synchronous lifecycle helper suitable for Activity `onPause` / `onStop` and cleanup hooks.
     * Drains all in-flight mutation jobs before forcing an immediate fsync.
     */
    fun flushAndSyncBlocking() {
        runBlocking {
            for (job in snapshotPendingMutationJobs()) {
                job.join()
            }
            flushAndSync()
        }
    }

    suspend fun close(compactBeforeClose: Boolean = false) {
        for (job in snapshotPendingMutationJobs()) {
            job.join()
        }
        withContext(writerDispatcher) {
            ioMutex.withLock {
                pendingFsyncJob?.cancel()
                pendingFsyncJob = null
                if (!isReadOnly) {
                    val isCurrentOwner = hasRecoveredFromDisk &&
                        openedGeneration == directoryGenerationCounter(pageDirectory).get()
                    if (compactBeforeClose && journalRecordCount > 0 && isCurrentOwner) {
                        compactLocked()
                    } else if (journalUnsynced) {
                        journalChannel?.force(false)
                        journalUnsynced = false
                    }
                }
                closeChannelLocked()
            }
        }
        scope.cancel()
    }

    fun closeBlocking(compactBeforeClose: Boolean = false) {
        runBlocking {
            close(compactBeforeClose = compactBeforeClose)
        }
    }

    private suspend fun appendEncodedBatch(
        frames: List<ByteArray>,
        updateMemory: () -> Unit
    ) = withContext(writerDispatcher) {
        ioMutex.withLock {
            if (isReadOnly) {
                throw ReadOnlyPageFormatException(sourceFormatVersion)
            }
            pageDirectory.mkdirs()
            val channel = ensureJournalOpenLocked()

            updateMemory()
            val totalSize = frames.sumOf { it.size }
            val buffer = ByteBuffer.allocate(totalSize)
            for (frame in frames) {
                buffer.put(frame)
            }
            buffer.flip()
            while (buffer.hasRemaining()) {
                channel.write(buffer)
            }

            journalRecordCount += frames.size
            journalUnsynced = true

            if (!hasRecoveredFromDisk &&
                !snapshotFile.exists() &&
                (!journalFile.exists() || journalFile.length() <= 32L)
            ) {
                hasRecoveredFromDisk = true
                openedGeneration = directoryGenerationCounter(pageDirectory).incrementAndGet()
            }
            val currentFileBytes = channel.size()
            val canAutoCompact = hasRecoveredFromDisk &&
                openedGeneration == directoryGenerationCounter(pageDirectory).get()
            if (canAutoCompact && (
                journalRecordCount >= compactionThresholdRecords ||
                    currentFileBytes >= compactionThresholdBytes
                )
            ) {
                compactLocked()
            } else {
                scheduleDebouncedFsyncLocked()
            }
            hasLocalMutationsSinceOpen = true
        }
        onMutationCommitted()
    }

    private fun scheduleDebouncedFsyncLocked() {
        if (fsyncDebounceMs <= 0L) {
            journalChannel?.force(false)
            journalUnsynced = false
            return
        }
        if (pendingFsyncJob?.isActive == true) {
            return
        }
        pendingFsyncJob = scope.launch {
            delay(fsyncDebounceMs.coerceAtMost(MAX_FSYNC_INTERVAL_MS))
            ioMutex.withLock {
                if (!isReadOnly && journalUnsynced) {
                    journalChannel?.force(false)
                    journalUnsynced = false
                }
            }
        }
    }

    private fun compactLocked() {
        if (isReadOnly) {
            throw ReadOnlyPageFormatException(sourceFormatVersion)
        }
        pendingFsyncJob?.cancel()
        pendingFsyncJob = null

        pageDirectory.mkdirs()
        if (snapshotTempFile.exists()) {
            snapshotTempFile.delete()
        }

        FileOutputStream(snapshotTempFile).use { fos ->
            PageFileFormat.writeHeader(
                output = fos,
                header = SnotFileHeader(
                    formatVersion = PageFileFormat.CURRENT_FORMAT_VERSION,
                    minReaderVersion = PageFileFormat.MIN_READER_VERSION,
                    inkVersion = PageFileFormat.INK_VERSION_STRING,
                    flags = PageFileFormat.FLAG_SNAPSHOT
                )
            )
            for (stroke in liveStrokes.values) {
                PageFileFormat.writeFrame(
                    output = fos,
                    type = SnotRecordType.STROKE_SNAPSHOT,
                    payload = StrokeBinarySerializer.encodeStrokeRecord(stroke)
                )
            }
            for (obj in liveObjects.values) {
                PageFileFormat.writeFrame(
                    output = fos,
                    type = SnotRecordType.OBJECT_SNAPSHOT,
                    payload = StrokeBinarySerializer.encodePageObject(obj)
                )
            }
            fos.flush()
            fos.channel.force(true)
        }

        val tmpPath = snapshotTempFile.toPath()
        val targetPath = snapshotFile.toPath()
        try {
            Files.move(
                tmpPath,
                targetPath,
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(
                tmpPath,
                targetPath,
                StandardCopyOption.REPLACE_EXISTING
            )
        }

        closeChannelLocked()
        writeFreshEmptyJournalLocked()
        journalRecordCount = 0
        journalUnsynced = false
        sourceFormatVersion = PageFileFormat.CURRENT_FORMAT_VERSION
    }

    private fun ensureJournalOpenLocked(): FileChannel {
        journalChannel?.let { existing ->
            if (existing.isOpen) return existing
        }

        val needsHeader = !journalFile.exists() || journalFile.length() == 0L
        val channel = FileChannel.open(
            journalFile.toPath(),
            StandardOpenOption.CREATE,
            StandardOpenOption.WRITE,
            StandardOpenOption.APPEND
        )
        if (needsHeader) {
            val headerBytes = encodeJournalHeaderBytes()
            channel.write(ByteBuffer.wrap(headerBytes))
            channel.force(true)
        }
        journalChannel = channel
        return channel
    }

    private fun writeFreshEmptyJournalLocked() {
        val headerBytes = encodeJournalHeaderBytes()
        FileOutputStream(journalFile, false).use { fos ->
            fos.write(headerBytes)
            fos.flush()
            fos.channel.force(true)
        }
        ensureJournalOpenLocked()
    }

    private fun rewriteJournalHeaderAndFramesLocked(frames: List<SnotFrame>) {
        closeChannelLocked()
        FileOutputStream(journalFile, false).use { fos ->
            fos.write(encodeJournalHeaderBytes())
            for (frame in frames) {
                fos.write(PageFileFormat.encodeFrameBytes(frame.rawTypeCode, frame.payload))
            }
            fos.flush()
            fos.channel.force(true)
        }
        ensureJournalOpenLocked()
    }

    private fun encodeJournalHeaderBytes(): ByteArray {
        val baos = ByteArrayOutputStream(32)
        PageFileFormat.writeHeader(
            output = baos,
            header = SnotFileHeader(
                formatVersion = PageFileFormat.CURRENT_FORMAT_VERSION,
                minReaderVersion = PageFileFormat.MIN_READER_VERSION,
                inkVersion = PageFileFormat.INK_VERSION_STRING,
                flags = PageFileFormat.FLAG_JOURNAL
            )
        )
        return baos.toByteArray()
    }

    private fun closeChannelLocked() {
        try {
            journalChannel?.close()
        } catch (_: Throwable) {
            // Best-effort close on file handle cleanup.
        } finally {
            journalChannel = null
        }
    }

    /**
     * Applies one decoded frame to [liveStrokes] / [liveObjects]; returns `true` if a stroke fell
     * back to a default brush.
     */
    private fun applyFrameToMemoryLocked(frame: SnotFrame): Boolean {
        val recordType = frame.knownType ?: return false
        return when (recordType) {
            SnotRecordType.STROKE_SNAPSHOT,
            SnotRecordType.ADD_STROKE -> {
                val rec = StrokeBinarySerializer.decodeStrokeRecord(frame.payload)
                liveStrokes[rec.id] = rec
                rec.usedFallbackBrush
            }
            SnotRecordType.REMOVE_STROKE -> {
                val id = StrokeBinarySerializer.decodeIdPayload(frame.payload)
                liveStrokes.remove(id)?.let(::rememberRemovedStroke)
                false
            }
            SnotRecordType.TRANSFORM_STROKE -> {
                val (id, affine) = StrokeBinarySerializer.decodeTransformDelta(frame.payload)
                liveStrokes[id]?.let { existing ->
                    liveStrokes[id] = existing.withTransform(affine)
                }
                false
            }
            SnotRecordType.RECOLOR_STROKE -> {
                val (id, color) = StrokeBinarySerializer.decodeRecolorDelta(frame.payload)
                liveStrokes[id]?.let { existing ->
                    liveStrokes[id] = existing.copy(
                        canonicalColorArgb = color,
                        brushConfig = existing.brushConfig.copy(colorArgb = color)
                    )
                }
                false
            }
            SnotRecordType.OBJECT_SNAPSHOT,
            SnotRecordType.ADD_OBJECT,
            SnotRecordType.UPDATE_OBJECT -> {
                val obj = StrokeBinarySerializer.decodePageObject(frame.payload)
                liveObjects[obj.id] = obj
                false
            }
            SnotRecordType.REMOVE_OBJECT -> {
                val id = StrokeBinarySerializer.decodeIdPayload(frame.payload)
                liveObjects.remove(id)
                false
            }
        }
    }

    /**
     * Atomically replaces the journaled snapshot for this page with [strokes] and [objects]
     * (used when reflowing an Infinite Canvas note onto fixed sheets without losing content).
     */
    suspend fun replaceSnapshotContent(
        strokes: List<PersistedStrokeRecord>,
        objects: List<PageObject>
    ) = withContext(writerDispatcher) {
        ioMutex.withLock {
            if (isReadOnly) {
                throw ReadOnlyPageFormatException(sourceFormatVersion)
            }
            liveStrokes.clear()
            for (rec in strokes) {
                liveStrokes[rec.id] = rec
            }
            liveObjects.clear()
            for (obj in objects) {
                liveObjects[obj.id] = obj
            }
            hasRecoveredFromDisk = true
            openedGeneration = directoryGenerationCounter(pageDirectory).incrementAndGet()
            compactLocked()
            hasLocalMutationsSinceOpen = true
        }
        onMutationCommitted()
    }

    companion object {
        const val SNAPSHOT_FILE_NAME: String = "page.snote"
        const val SNAPSHOT_TEMP_FILE_NAME: String = "page.snote.tmp"
        const val JOURNAL_FILE_NAME: String = "page.journal"

        const val DEFAULT_COMPACTION_THRESHOLD_RECORDS: Int = 500
        const val DEFAULT_COMPACTION_THRESHOLD_BYTES: Long = 2L * 1024L * 1024L
        const val DEFAULT_FSYNC_INTERVAL_MS: Long = 900L
        const val MAX_FSYNC_INTERVAL_MS: Long = 1_000L
        private const val MAX_REMOVED_STROKE_CACHE: Int = 1_024

        private val directoryMutexes =
            java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()
        private val directoryGenerations =
            java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()

        private fun directoryKey(dir: File): String =
            runCatching { dir.canonicalPath }.getOrElse { dir.absolutePath }

        internal fun directoryMutexFor(dir: File): kotlinx.coroutines.sync.Mutex =
            directoryMutexes.computeIfAbsent(directoryKey(dir)) { kotlinx.coroutines.sync.Mutex() }

        private fun directoryGenerationCounter(dir: File): java.util.concurrent.atomic.AtomicLong =
            directoryGenerations.computeIfAbsent(directoryKey(dir)) {
                java.util.concurrent.atomic.AtomicLong(0L)
            }

        /**
         * Scans all `pages/<pageId>/` subdirectories on application startup (Section 9.3),
         * detecting journals with uncompacted records or corrupt crash tails, recovering them, and
         * atomically compacting snapshots for writable pages.
         */
        suspend fun recoverAllPagesOnStartup(
            pagesRootDir: File,
            compactRecoveredPages: Boolean = true
        ): StartupRecoverySummary {
            if (!pagesRootDir.exists() || !pagesRootDir.isDirectory) {
                return StartupRecoverySummary(
                    scannedPageCount = 0,
                    recoveredPageIds = emptyList(),
                    totalDiscardedCorruptRecords = 0,
                    readOnlyPageIds = emptyList()
                )
            }

            val pageDirs = pagesRootDir.listFiles { file -> file.isDirectory }
                ?.sortedBy { it.name }
                ?: emptyList()

            val recoveredIds = ArrayList<String>()
            val readOnlyIds = ArrayList<String>()
            var totalDiscarded = 0

            for (dir in pageDirs) {
                val journal = File(dir, JOURNAL_FILE_NAME)
                val snapshot = File(dir, SNAPSHOT_FILE_NAME)
                val hasJournal = journal.exists() && journal.length() > 0L
                val hasSnapshot = snapshot.exists() && snapshot.length() > 0L
                if (!hasJournal && !hasSnapshot) continue

                val needsRecoveryInspection = hasJournal && (
                    !hasSnapshot || journal.length() > 32L || journal.lastModified() >= snapshot.lastModified()
                    )
                if (!needsRecoveryInspection) continue

                val pageJournal = StrokeJournal(pageDirectory = dir)
                try {
                    val result = pageJournal.openAndRecover()
                    totalDiscarded += result.discardedCorruptRecords
                    if (result.isReadOnly) {
                        readOnlyIds.add(dir.name)
                    } else if (result.hadUncompactedJournal) {
                        recoveredIds.add(dir.name)
                        if (compactRecoveredPages) {
                            pageJournal.compactNow()
                        }
                    }
                } finally {
                    pageJournal.closeBlocking(compactBeforeClose = false)
                }
            }

            return StartupRecoverySummary(
                scannedPageCount = pageDirs.size,
                recoveredPageIds = recoveredIds,
                totalDiscardedCorruptRecords = totalDiscarded,
                readOnlyPageIds = readOnlyIds
            )
        }
    }
}

