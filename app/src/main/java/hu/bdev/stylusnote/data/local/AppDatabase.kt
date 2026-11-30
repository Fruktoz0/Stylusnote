package hu.bdev.stylusnote.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Upsert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import hu.bdev.stylusnote.domain.model.CanvasMode
import hu.bdev.stylusnote.domain.model.CoverLabelLayout
import hu.bdev.stylusnote.domain.model.CoverTexture
import hu.bdev.stylusnote.domain.model.CoverTypography
import hu.bdev.stylusnote.domain.model.NotebookCover
import hu.bdev.stylusnote.domain.model.OcrLanguageTag
import hu.bdev.stylusnote.domain.model.PageSizePreset
import hu.bdev.stylusnote.domain.model.PaperTemplateType
import kotlinx.coroutines.flow.Flow
import java.text.Normalizer
import java.util.Locale

/**
 * Accent folding and safe SQLite FTS4 query builder for Hungarian (`áéíóöőúüű`) and Latin text.
 *
 * SQLite's built-in `unicode61` (`remove_diacritics=1`) is paired with an explicitly NFD-folded
 * [PageTextFtsEntity.asciiFoldedText] column so searches for `tukorfuro` match `tükörfúrógép`
 * reliably across Android 10+ devices, including Hungarian double-acute `ő`/`ű`.
 */
object AccentNormalizer {
    private val COMBINING_MARKS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val NON_ALNUM_WHITESPACE_REGEX = Regex("[^\\p{L}\\p{Nd}\\s]+")
    private val WHITESPACE_REGEX = Regex("\\s+")

    fun foldToAscii(input: String): String {
        if (input.isBlank()) return ""
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        val stripped = COMBINING_MARKS_REGEX.replace(decomposed, "")
        return stripped.lowercase(Locale.ROOT).trim()
    }

    /**
     * Converts free-form user input into a sanitized FTS4 prefix `MATCH` expression, or returns an
     * empty string if no searchable token remains.
     */
    fun buildFts4MatchQuery(rawUserQuery: String): String {
        val folded = foldToAscii(rawUserQuery)
        val sanitized = NON_ALNUM_WHITESPACE_REGEX.replace(folded, " ").trim()
        if (sanitized.isEmpty()) return ""
        return sanitized
            .split(WHITESPACE_REGEX)
            .filter { it.isNotEmpty() }
            .joinToString(separator = " ") { token -> "$token*" }
    }
}

@Entity(
    tableName = "folders",
    foreignKeys = [
        ForeignKey(
            entity = FolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["parentId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("parentId")]
)
data class FolderEntity(
    @PrimaryKey val id: String,
    val parentId: String? = null,
    val name: String,
    val accentColorArgb: Int = 0xFF3F51B5.toInt(),
    val sortOrder: Int = 0,
    val drivePdfFolderId: String? = null,
    val drivePdfFolderName: String? = null,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

@Entity(
    tableName = "notebooks",
    foreignKeys = [
        ForeignKey(
            entity = FolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["folderId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("folderId"), Index("updatedAtEpochMs")]
)
data class NotebookEntity(
    @PrimaryKey val id: String,
    val folderId: String? = null,
    val title: String,
    @Embedded(prefix = "cover_")
    val cover: NotebookCover = NotebookCover(),
    val defaultCanvasMode: CanvasMode = CanvasMode.FIXED_PAGE,
    val defaultPageSizePreset: PageSizePreset = PageSizePreset.A4_PORTRAIT,
    val defaultTemplateType: PaperTemplateType = PaperTemplateType.GRID_5MM,
    val ocrLanguage: OcrLanguageTag = OcrLanguageTag.HUNGARIAN,
    val isFavorite: Boolean = false,
    val lastOpenedPageId: String? = null,
    val lastViewportPageId: String? = null,
    val lastViewportCenterXPt: Float? = null,
    val lastViewportCenterYPt: Float? = null,
    val lastViewportZoomFactor: Float? = null,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

@Entity(
    tableName = "chapters",
    foreignKeys = [
        ForeignKey(
            entity = NotebookEntity::class,
            parentColumns = ["id"],
            childColumns = ["notebookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("notebookId")]
)
data class ChapterEntity(
    @PrimaryKey val id: String,
    val notebookId: String,
    val title: String,
    val sortOrder: Int = 0,
    val createdAtEpochMs: Long
)

/**
 * Page metadata row linking hierarchical organization in Room with per-page binary stroke files
 * (`pages/<pageId>/page.snote` and `page.journal` — strokes themselves never enter SQLite).
 */
@Entity(
    tableName = "pages",
    foreignKeys = [
        ForeignKey(
            entity = NotebookEntity::class,
            parentColumns = ["id"],
            childColumns = ["notebookId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = ChapterEntity::class,
            parentColumns = ["id"],
            childColumns = ["chapterId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index("notebookId"), Index("chapterId")]
)
data class PageEntity(
    @PrimaryKey val id: String,
    val notebookId: String,
    val chapterId: String? = null,
    val pageIndexInNotebook: Int,
    val title: String? = null,
    val canvasMode: CanvasMode = CanvasMode.FIXED_PAGE,
    val pageSizePreset: PageSizePreset = PageSizePreset.A4_PORTRAIT,
    val templateType: PaperTemplateType = PaperTemplateType.GRID_5MM,
    val pdfAssetId: String? = null,
    val pdfPageIndex: Int? = null,
    val invertPdfInOledMode: Boolean = true,
    val snapshotRelativePath: String = defaultSnapshotPath(id),
    val journalRelativePath: String = defaultJournalPath(id),
    val needsOcrSync: Boolean = false,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
) {
    companion object {
        fun defaultSnapshotPath(pageId: String): String =
            "pages/$pageId/${StrokeJournal.SNAPSHOT_FILE_NAME}"

        fun defaultJournalPath(pageId: String): String =
            "pages/$pageId/${StrokeJournal.JOURNAL_FILE_NAME}"
    }
}

@Entity(tableName = "tags")
data class TagEntity(
    @PrimaryKey val id: String,
    val name: String,
    val colorArgb: Int
)

@Entity(
    tableName = "notebook_tag_cross_ref",
    primaryKeys = ["notebookId", "tagId"],
    foreignKeys = [
        ForeignKey(
            entity = NotebookEntity::class,
            parentColumns = ["id"],
            childColumns = ["notebookId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = TagEntity::class,
            parentColumns = ["id"],
            childColumns = ["tagId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("notebookId"), Index("tagId")]
)
data class NotebookTagCrossRef(
    val notebookId: String,
    val tagId: String
)

@Entity(
    tableName = "bookmarks",
    foreignKeys = [
        ForeignKey(
            entity = NotebookEntity::class,
            parentColumns = ["id"],
            childColumns = ["notebookId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = PageEntity::class,
            parentColumns = ["id"],
            childColumns = ["pageId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("notebookId"), Index("pageId")]
)
data class BookmarkEntity(
    @PrimaryKey val id: String,
    val notebookId: String,
    val pageId: String,
    val label: String,
    val colorArgb: Int = 0xFFFF7043.toInt(),
    val createdAtEpochMs: Long
)

/**
 * Full-text OCR search table using SQLite `@Fts4` (`unicode61`) per Section 2 & 7.
 *
 * `remove_diacritics=1` preserves compatibility down to API 29 (`minSdk = 29`) while
 * [asciiFoldedText] guarantees accent-insensitive matching for Hungarian `ő`/`ű` as well.
 */
@Entity(tableName = "page_text_fts")
@Fts4(
    tokenizer = FtsOptions.TOKENIZER_UNICODE61,
    tokenizerArgs = ["remove_diacritics=1"]
)
data class PageTextFtsEntity(
    val pageId: String,
    val notebookId: String,
    val rawText: String,
    val asciiFoldedText: String
)

/**
 * Tombstone tracking intentional deletions of folders, notebooks, chapters, pages, tags,
 * tag links, and bookmarks so cloud sync never resurrects deleted items across devices.
 */
@Entity(tableName = "sync_tombstones")
data class SyncTombstoneEntity(
    @PrimaryKey val compositeKey: String,
    val entityType: String,
    val entityId: String,
    val deletedAtEpochMs: Long
) {
    companion object {
        const val TYPE_FOLDER: String = "folder"
        const val TYPE_NOTEBOOK: String = "notebook"
        const val TYPE_CHAPTER: String = "chapter"
        const val TYPE_PAGE: String = "page"
        const val TYPE_TAG: String = "tag"
        const val TYPE_TAG_LINK: String = "tag_link"
        const val TYPE_BOOKMARK: String = "bookmark"

        fun key(entityType: String, entityId: String): String = "$entityType:$entityId"

        fun tagLinkId(notebookId: String, tagId: String): String = "$notebookId|$tagId"
    }
}

/**
 * Per-asset SHA-256 sync ledger used by incremental cloud backup so unchanged pages, PDFs,
 * and covers are skipped cleanly without re-uploading untouched blobs.
 */
@Entity(tableName = "cloud_synced_assets")
data class CloudSyncedAssetEntity(
    @PrimaryKey val assetPath: String,
    val contentHashSha256: String,
    val remoteFileId: String? = null,
    val lastSyncedEpochMs: Long
)

/**
 * Tracks readable PDF exports synced automatically in the background into each category's linked
 * Google Drive folder so updates patch/rename the existing Drive file instead of duplicating it.
 */
@Entity(
    tableName = "category_pdf_sync_records",
    indices = [Index("folderId")]
)
data class CategoryPdfSyncRecordEntity(
    @PrimaryKey val notebookId: String,
    val folderId: String,
    val driveFolderId: String,
    val remoteDriveFileId: String,
    val remoteFileName: String,
    val lastExportedUpdatedAtMs: Long,
    val lastSyncedEpochMs: Long
)

/**
 * Queues linked Google Drive category folders for trashing when the user deletes a category while
 * offline or during immediate background cleanup.
 */
@Entity(tableName = "pending_drive_folder_deletions")
data class PendingDriveFolderDeletionEntity(
    @PrimaryKey val driveFolderId: String,
    val folderName: String,
    val queuedAtEpochMs: Long
)

data class PageSearchHit(
    val pageId: String,
    val notebookId: String,
    val rawText: String
)

class StylusNoteDatabaseConverters {
    @TypeConverter
    fun fromCanvasMode(value: CanvasMode): String = value.name

    @TypeConverter
    fun toCanvasMode(name: String): CanvasMode =
        CanvasMode.entries.firstOrNull { it.name == name } ?: CanvasMode.FIXED_PAGE

    @TypeConverter
    fun fromPageSizePreset(value: PageSizePreset): String = value.name

    @TypeConverter
    fun toPageSizePreset(name: String): PageSizePreset =
        PageSizePreset.entries.firstOrNull { it.name == name } ?: PageSizePreset.A4_PORTRAIT

    @TypeConverter
    fun fromPaperTemplateType(value: PaperTemplateType): String = value.name

    @TypeConverter
    fun toPaperTemplateType(name: String): PaperTemplateType =
        PaperTemplateType.entries.firstOrNull { it.name == name } ?: PaperTemplateType.GRID_5MM

    @TypeConverter
    fun fromCoverTexture(value: CoverTexture): String = value.name

    @TypeConverter
    fun toCoverTexture(name: String): CoverTexture =
        CoverTexture.entries.firstOrNull { it.name == name } ?: CoverTexture.MATTE_MINIMAL

    @TypeConverter
    fun fromCoverLabelLayout(value: CoverLabelLayout): String = value.name

    @TypeConverter
    fun toCoverLabelLayout(name: String): CoverLabelLayout =
        CoverLabelLayout.entries.firstOrNull { it.name == name } ?: CoverLabelLayout.CLASSIC_BAND

    @TypeConverter
    fun fromCoverTypography(value: CoverTypography): String = value.name

    @TypeConverter
    fun toCoverTypography(name: String): CoverTypography =
        CoverTypography.entries.firstOrNull { it.name == name } ?: CoverTypography.SANS_SERIF

    @TypeConverter
    fun fromOcrLanguageTag(value: OcrLanguageTag): String = value.name

    @TypeConverter
    fun toOcrLanguageTag(name: String): OcrLanguageTag =
        OcrLanguageTag.entries.firstOrNull { it.name == name } ?: OcrLanguageTag.HUNGARIAN
}

@Dao
interface FolderDao {
    @Query("SELECT * FROM folders WHERE parentId IS :parentId ORDER BY sortOrder ASC, name ASC")
    fun observeChildren(parentId: String?): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders ORDER BY sortOrder ASC, name ASC")
    fun observeAllFolders(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders WHERE id = :folderId LIMIT 1")
    suspend fun getFolderById(folderId: String): FolderEntity?

    @Query("SELECT * FROM folders WHERE drivePdfFolderId IS NOT NULL AND drivePdfFolderId != ''")
    suspend fun getFoldersWithDrivePdfMapping(): List<FolderEntity>

    @Query(
        """
        UPDATE folders
        SET drivePdfFolderId = :drivePdfFolderId,
            drivePdfFolderName = :drivePdfFolderName,
            updatedAtEpochMs = :updatedAtEpochMs
        WHERE id = :folderId
        """
    )
    suspend fun updateFolderDrivePdfMapping(
        folderId: String,
        drivePdfFolderId: String?,
        drivePdfFolderName: String?,
        updatedAtEpochMs: Long
    )

    @Upsert
    suspend fun upsertFolder(folder: FolderEntity)

    @Query("DELETE FROM folders WHERE id = :folderId")
    suspend fun deleteFolderById(folderId: String)
}

@Dao
interface NotebookDao {
    @Query("SELECT * FROM notebooks WHERE folderId IS :folderId ORDER BY updatedAtEpochMs DESC")
    fun observeNotebooksInFolder(folderId: String?): Flow<List<NotebookEntity>>

    @Query("SELECT * FROM notebooks ORDER BY updatedAtEpochMs DESC")
    fun observeAllNotebooks(): Flow<List<NotebookEntity>>

    @Query("SELECT * FROM notebooks WHERE id = :notebookId LIMIT 1")
    suspend fun getNotebookById(notebookId: String): NotebookEntity?

    @Upsert
    suspend fun upsertNotebook(notebook: NotebookEntity)

    @Update
    suspend fun updateNotebook(notebook: NotebookEntity)

    @Query("UPDATE notebooks SET lastOpenedPageId = :lastOpenedPageId WHERE id = :notebookId")
    suspend fun updateLastOpenedPageId(notebookId: String, lastOpenedPageId: String?)

    @Query(
        """
        UPDATE notebooks
        SET lastOpenedPageId = :lastOpenedPageId,
            lastViewportPageId = :viewportPageId,
            lastViewportCenterXPt = :centerXPt,
            lastViewportCenterYPt = :centerYPt,
            lastViewportZoomFactor = :zoomFactor
        WHERE id = :notebookId
        """
    )
    suspend fun updateNotebookViewportState(
        notebookId: String,
        lastOpenedPageId: String?,
        viewportPageId: String?,
        centerXPt: Float?,
        centerYPt: Float?,
        zoomFactor: Float?
    )

    @Query("DELETE FROM notebooks WHERE id = :notebookId")
    suspend fun deleteNotebookById(notebookId: String)
}

@Dao
interface ChapterDao {
    @Query("SELECT * FROM chapters WHERE notebookId = :notebookId ORDER BY sortOrder ASC")
    fun observeChapters(notebookId: String): Flow<List<ChapterEntity>>

    @Upsert
    suspend fun upsertChapter(chapter: ChapterEntity)

    @Query("DELETE FROM chapters WHERE id = :chapterId")
    suspend fun deleteChapterById(chapterId: String)
}

@Dao
interface PageDao {
    @Query("SELECT * FROM pages WHERE notebookId = :notebookId ORDER BY pageIndexInNotebook ASC")
    fun observePagesForNotebook(notebookId: String): Flow<List<PageEntity>>

    @Query("SELECT * FROM pages WHERE notebookId = :notebookId ORDER BY pageIndexInNotebook ASC")
    suspend fun getPagesForNotebook(notebookId: String): List<PageEntity>

    @Query("SELECT * FROM pages WHERE id = :pageId LIMIT 1")
    suspend fun getPageById(pageId: String): PageEntity?

    @Query("SELECT * FROM pages WHERE needsOcrSync = 1 ORDER BY updatedAtEpochMs ASC")
    suspend fun getPagesNeedingOcr(): List<PageEntity>

    @Query("SELECT DISTINCT notebookId FROM pages WHERE pdfAssetId IS NOT NULL")
    fun observePdfNotebookIds(): Flow<List<String>>

    @Upsert
    suspend fun upsertPage(page: PageEntity)

    @Query("UPDATE pages SET title = :title, updatedAtEpochMs = :updatedAtMs WHERE id = :pageId")
    suspend fun renamePage(pageId: String, title: String?, updatedAtMs: Long)

    @Query("UPDATE pages SET updatedAtEpochMs = :updatedAtMs WHERE id = :pageId")
    suspend fun touchPageTimestamp(pageId: String, updatedAtMs: Long)

    @Transaction
    suspend fun reorderPagesInNotebook(
        notebookId: String,
        orderedPageIds: List<String>,
        updatedAtMs: Long
    ) {
        val currentPages = getPagesForNotebook(notebookId).associateBy { it.id }
        var nextIndex = 0
        val visited = HashSet<String>(orderedPageIds.size)
        for (pageId in orderedPageIds) {
            val page = currentPages[pageId] ?: continue
            if (visited.add(pageId)) {
                upsertPage(page.copy(pageIndexInNotebook = nextIndex, updatedAtEpochMs = updatedAtMs))
                nextIndex++
            }
        }
        for ((pageId, page) in currentPages) {
            if (!visited.contains(pageId)) {
                upsertPage(page.copy(pageIndexInNotebook = nextIndex, updatedAtEpochMs = updatedAtMs))
                nextIndex++
            }
        }
    }

    @Query("UPDATE pages SET needsOcrSync = :needsSync, updatedAtEpochMs = :updatedAtMs WHERE id = :pageId")
    suspend fun markOcrSyncState(pageId: String, needsSync: Boolean, updatedAtMs: Long)

    @Query("DELETE FROM pages WHERE id = :pageId")
    suspend fun deletePageById(pageId: String)
}

@Dao
interface TagDao {
    @Query("SELECT * FROM tags ORDER BY name ASC")
    fun observeAllTags(): Flow<List<TagEntity>>

    @Query(
        "SELECT tags.* FROM tags " +
            "INNER JOIN notebook_tag_cross_ref ON tags.id = notebook_tag_cross_ref.tagId " +
            "WHERE notebook_tag_cross_ref.notebookId = :notebookId " +
            "ORDER BY tags.name ASC"
    )
    fun observeTagsForNotebook(notebookId: String): Flow<List<TagEntity>>

    @Query("SELECT * FROM notebook_tag_cross_ref")
    fun observeAllNotebookTagLinks(): Flow<List<NotebookTagCrossRef>>

    @Upsert
    suspend fun upsertTag(tag: TagEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun attachTagToNotebook(crossRef: NotebookTagCrossRef)

    @Query("DELETE FROM notebook_tag_cross_ref WHERE notebookId = :notebookId AND tagId = :tagId")
    suspend fun detachTagFromNotebook(notebookId: String, tagId: String)

    @Query("DELETE FROM tags WHERE id = :tagId")
    suspend fun deleteTagById(tagId: String)
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks WHERE notebookId = :notebookId ORDER BY createdAtEpochMs DESC")
    fun observeBookmarksForNotebook(notebookId: String): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks WHERE notebookId = :notebookId ORDER BY createdAtEpochMs DESC")
    suspend fun getBookmarksForNotebook(notebookId: String): List<BookmarkEntity>

    @Query("SELECT * FROM bookmarks ORDER BY createdAtEpochMs DESC")
    fun observeAllBookmarks(): Flow<List<BookmarkEntity>>

    @Upsert
    suspend fun upsertBookmark(bookmark: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE id = :bookmarkId")
    suspend fun deleteBookmarkById(bookmarkId: String)
}

@Dao
interface PageTextSearchDao {
    @Insert
    suspend fun insertFtsRow(entry: PageTextFtsEntity)

    @Query("DELETE FROM page_text_fts WHERE pageId = :pageId")
    suspend fun deleteByPageId(pageId: String)

    @Transaction
    suspend fun replacePageOcrText(
        pageId: String,
        notebookId: String,
        recognizedText: String
    ) {
        deleteByPageId(pageId)
        val trimmed = recognizedText.trim()
        if (trimmed.isNotEmpty()) {
            insertFtsRow(
                PageTextFtsEntity(
                    pageId = pageId,
                    notebookId = notebookId,
                    rawText = trimmed,
                    asciiFoldedText = AccentNormalizer.foldToAscii(trimmed)
                )
            )
        }
    }

    @Query(
        "SELECT pageId, notebookId, rawText FROM page_text_fts " +
            "WHERE page_text_fts MATCH :ftsMatchQuery"
    )
    suspend fun searchRawMatch(ftsMatchQuery: String): List<PageSearchHit>

    @Query("SELECT rawText FROM page_text_fts WHERE notebookId = :notebookId")
    suspend fun getRecognizedTextsForNotebook(notebookId: String): List<String>

    @Query("SELECT pageId, notebookId, rawText FROM page_text_fts WHERE notebookId = :notebookId")
    suspend fun getPageEntriesForNotebook(notebookId: String): List<PageSearchHit>

    @Query("SELECT pageId, notebookId, rawText, asciiFoldedText FROM page_text_fts")
    suspend fun getAllFtsEntries(): List<PageTextFtsEntity>

    suspend fun searchAccentInsensitive(userQuery: String): List<PageSearchHit> {
        val matchExpr = AccentNormalizer.buildFts4MatchQuery(userQuery)
        if (matchExpr.isEmpty()) return emptyList()
        return searchRawMatch(matchExpr)
    }
}

@Dao
interface SyncMetadataDao {
    @Query("SELECT * FROM sync_tombstones ORDER BY deletedAtEpochMs DESC")
    suspend fun getAllTombstones(): List<SyncTombstoneEntity>

    @Upsert
    suspend fun upsertTombstone(tombstone: SyncTombstoneEntity)

    @Upsert
    suspend fun upsertTombstones(tombstones: List<SyncTombstoneEntity>)

    @Query("DELETE FROM sync_tombstones WHERE compositeKey = :compositeKey")
    suspend fun deleteTombstone(compositeKey: String)

    @Query("DELETE FROM sync_tombstones WHERE deletedAtEpochMs < :cutoffEpochMs")
    suspend fun pruneTombstonesBefore(cutoffEpochMs: Long)

    @Query("SELECT * FROM cloud_synced_assets")
    suspend fun getAllSyncedAssets(): List<CloudSyncedAssetEntity>

    @Query("SELECT * FROM cloud_synced_assets WHERE assetPath = :assetPath LIMIT 1")
    suspend fun getSyncedAsset(assetPath: String): CloudSyncedAssetEntity?

    @Upsert
    suspend fun upsertSyncedAsset(asset: CloudSyncedAssetEntity)

    @Query("DELETE FROM cloud_synced_assets WHERE assetPath = :assetPath")
    suspend fun deleteSyncedAsset(assetPath: String)

    @Query("DELETE FROM cloud_synced_assets")
    suspend fun clearAllSyncedAssets()
}

@Dao
interface CategoryPdfSyncDao {
    @Query("SELECT * FROM category_pdf_sync_records WHERE notebookId = :notebookId LIMIT 1")
    suspend fun getByNotebookId(notebookId: String): CategoryPdfSyncRecordEntity?

    @Query("SELECT * FROM category_pdf_sync_records")
    suspend fun getAll(): List<CategoryPdfSyncRecordEntity>

    @Upsert
    suspend fun upsert(record: CategoryPdfSyncRecordEntity)

    @Query("DELETE FROM category_pdf_sync_records WHERE notebookId = :notebookId")
    suspend fun deleteByNotebookId(notebookId: String)

    @Query("DELETE FROM category_pdf_sync_records WHERE folderId = :folderId")
    suspend fun deleteByFolderId(folderId: String)
}

@Dao
interface PendingDriveFolderDeletionDao {
    @Query("SELECT * FROM pending_drive_folder_deletions ORDER BY queuedAtEpochMs ASC")
    suspend fun getAll(): List<PendingDriveFolderDeletionEntity>

    @Upsert
    suspend fun upsert(item: PendingDriveFolderDeletionEntity)

    @Query("DELETE FROM pending_drive_folder_deletions WHERE driveFolderId = :driveFolderId")
    suspend fun deleteById(driveFolderId: String)
}

/**
 * Primary Room database for StylusNote hierarchy, metadata, covers, tags, bookmarks, and FTS4
 * OCR search (Section 2 & 8). Explicit migrations only (`fallbackToDestructiveMigration` forbidden).
 */
@Database(
    entities = [
        FolderEntity::class,
        NotebookEntity::class,
        ChapterEntity::class,
        PageEntity::class,
        TagEntity::class,
        NotebookTagCrossRef::class,
        BookmarkEntity::class,
        PageTextFtsEntity::class,
        SyncTombstoneEntity::class,
        CloudSyncedAssetEntity::class,
        CategoryPdfSyncRecordEntity::class,
        PendingDriveFolderDeletionEntity::class
    ],
    version = 5,
    exportSchema = true
)
@TypeConverters(StylusNoteDatabaseConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun folderDao(): FolderDao
    abstract fun notebookDao(): NotebookDao
    abstract fun chapterDao(): ChapterDao
    abstract fun pageDao(): PageDao
    abstract fun tagDao(): TagDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun pageTextSearchDao(): PageTextSearchDao
    abstract fun syncMetadataDao(): SyncMetadataDao
    abstract fun categoryPdfSyncDao(): CategoryPdfSyncDao
    abstract fun pendingDriveFolderDeletionDao(): PendingDriveFolderDeletionDao

    /**
     * Deletes an entity while atomically recording a [SyncTombstoneEntity] so cloud sync
     * propagates intentional deletions across devices without resurrecting old rows.
     */
    suspend fun deleteWithTombstone(
        entityType: String,
        entityId: String,
        deletedAtMs: Long = System.currentTimeMillis()
    ) {
        when (entityType) {
            SyncTombstoneEntity.TYPE_FOLDER -> folderDao().deleteFolderById(entityId)
            SyncTombstoneEntity.TYPE_NOTEBOOK -> notebookDao().deleteNotebookById(entityId)
            SyncTombstoneEntity.TYPE_CHAPTER -> chapterDao().deleteChapterById(entityId)
            SyncTombstoneEntity.TYPE_PAGE -> pageDao().deletePageById(entityId)
            SyncTombstoneEntity.TYPE_TAG -> tagDao().deleteTagById(entityId)
            SyncTombstoneEntity.TYPE_BOOKMARK -> bookmarkDao().deleteBookmarkById(entityId)
            SyncTombstoneEntity.TYPE_TAG_LINK -> {
                val sep = entityId.indexOf('|')
                if (sep > 0) {
                    tagDao().detachTagFromNotebook(
                        notebookId = entityId.substring(0, sep),
                        tagId = entityId.substring(sep + 1)
                    )
                }
            }
        }
        syncMetadataDao().upsertTombstone(
            SyncTombstoneEntity(
                compositeKey = SyncTombstoneEntity.key(entityType, entityId),
                entityType = entityType,
                entityId = entityId,
                deletedAtEpochMs = deletedAtMs
            )
        )
    }

    companion object {
        const val DATABASE_NAME: String = "stylusnote.db"

        /**
         * Adds optional per-page custom [PageEntity.title] without touching user rows.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE pages ADD COLUMN title TEXT")
            }
        }

        /**
         * Adds incremental cloud sync tables (`sync_tombstones`, `cloud_synced_assets`) for v3.
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sync_tombstones` (
                        `compositeKey` TEXT NOT NULL,
                        `entityType` TEXT NOT NULL,
                        `entityId` TEXT NOT NULL,
                        `deletedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`compositeKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cloud_synced_assets` (
                        `assetPath` TEXT NOT NULL,
                        `contentHashSha256` TEXT NOT NULL,
                        `remoteFileId` TEXT,
                        `lastSyncedEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`assetPath`)
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * Adds saved viewport center/zoom anchor columns onto `notebooks` for v4.
         */
        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE notebooks ADD COLUMN lastViewportPageId TEXT")
                db.execSQL("ALTER TABLE notebooks ADD COLUMN lastViewportCenterXPt REAL")
                db.execSQL("ALTER TABLE notebooks ADD COLUMN lastViewportCenterYPt REAL")
                db.execSQL("ALTER TABLE notebooks ADD COLUMN lastViewportZoomFactor REAL")
            }
        }

        /**
         * Adds category Google Drive PDF folder mappings + PDF export tracking & deletion queue for v5.
         */
        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE folders ADD COLUMN drivePdfFolderId TEXT")
                db.execSQL("ALTER TABLE folders ADD COLUMN drivePdfFolderName TEXT")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `category_pdf_sync_records` (
                        `notebookId` TEXT NOT NULL,
                        `folderId` TEXT NOT NULL,
                        `driveFolderId` TEXT NOT NULL,
                        `remoteDriveFileId` TEXT NOT NULL,
                        `remoteFileName` TEXT NOT NULL,
                        `lastExportedUpdatedAtMs` INTEGER NOT NULL,
                        `lastSyncedEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`notebookId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_category_pdf_sync_records_folderId` ON `category_pdf_sync_records` (`folderId`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pending_drive_folder_deletions` (
                        `driveFolderId` TEXT NOT NULL,
                        `folderName` TEXT NOT NULL,
                        `queuedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`driveFolderId`)
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * Explicit forward migration registry (`v1 -> v2 -> v3 -> v4 -> v5`). Destructive fallback is never enabled.
         */
        val ALL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)

        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DATABASE_NAME
                )
                    .addMigrations(*ALL_MIGRATIONS)
                    .build()
                    .also { instance = it }
            }
        }
    }
}

