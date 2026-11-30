package hu.bdev.stylusnote.core.toc

import hu.bdev.stylusnote.core.math.DocRect
import hu.bdev.stylusnote.domain.model.PageObject
import java.util.UUID

/**
 * Pure-Kotlin generator building clickable [PageObject.TocCardObject] entries from notebook pages
 * (`PageEntity.title`) and bookmarks (`BookmarkEntity`) sorted by display page order.
 */
object NotebookTocGenerator {

    data class TocSourcePage(
        val pageId: String,
        val pageIndexInNotebook: Int,
        val title: String?
    )

    data class TocSourceBookmark(
        val pageId: String,
        val label: String,
        val colorArgb: Int
    )

    /**
     * Collects TOC rows ordered by page index. On a given page, non-blank page titles appear
     * before bookmarks on that page; unnamed pages without bookmarks are omitted to keep the TOC concise.
     */
    fun buildEntries(
        pages: List<TocSourcePage>,
        bookmarks: List<TocSourceBookmark>,
        excludedPageId: String? = null
    ): List<PageObject.TocEntry> {
        val sortedPages = pages
            .filter { it.pageId != excludedPageId }
            .sortedBy { it.pageIndexInNotebook }
        val pageNumberById = HashMap<String, Int>(sortedPages.size)
        for ((idx, page) in sortedPages.withIndex()) {
            // If TOC lives on page 0, real content pages display as 1-based physical order (pageIndex + 1).
            pageNumberById[page.pageId] = page.pageIndexInNotebook + 1
        }
        val bookmarksByPageId = bookmarks.groupBy { it.pageId }
        val result = ArrayList<PageObject.TocEntry>(sortedPages.size + bookmarks.size)
        for (page in sortedPages) {
            val pageNum = pageNumberById[page.pageId] ?: (page.pageIndexInNotebook + 1)
            val cleanTitle = page.title?.trim().orEmpty()
            if (cleanTitle.isNotEmpty()) {
                result.add(
                    PageObject.TocEntry(
                        label = cleanTitle,
                        targetPageId = page.pageId,
                        displayPageNumber = pageNum,
                        isBookmark = false,
                        colorArgb = 0xFF1E293B.toInt()
                    )
                )
            }
            val pageBookmarks = bookmarksByPageId[page.pageId].orEmpty()
            for (bm in pageBookmarks) {
                val bmLabel = bm.label.trim().ifEmpty { "$pageNum. oldal könyvjelző" }
                result.add(
                    PageObject.TocEntry(
                        label = bmLabel,
                        targetPageId = page.pageId,
                        displayPageNumber = pageNum,
                        isBookmark = true,
                        colorArgb = bm.colorArgb
                    )
                )
            }
        }
        return result
    }

    /**
     * Creates a fresh [PageObject.TocCardObject] or refreshes an existing one on the TOC cover page
     * while preserving its ID and z-order to avoid duplicate cards.
     */
    fun createOrRefreshTocCard(
        existingObjects: List<PageObject>,
        entries: List<PageObject.TocEntry>,
        pageWidthPt: Float = 595f,
        pageHeightPt: Float = 842f,
        title: String = "Tartalomjegyzék"
    ): PageObject.TocCardObject {
        val existing = existingObjects.filterIsInstance<PageObject.TocCardObject>().firstOrNull()
        val desiredHeight = (74f + entries.size.coerceAtLeast(1) * 30f + 24f)
            .coerceIn(180f, (pageHeightPt - 96f).coerceAtLeast(220f))
        val bounds = existing?.bounds?.let { prev ->
            prev.copy(bottomPt = (prev.topPt + desiredHeight).coerceAtMost(pageHeightPt - 36f))
        } ?: DocRect(
            leftPt = 42f,
            topPt = 48f,
            rightPt = (pageWidthPt - 42f).coerceAtLeast(260f),
            bottomPt = (48f + desiredHeight).coerceAtMost(pageHeightPt - 36f)
        )
        return existing?.copy(
            bounds = bounds,
            title = title,
            entries = entries
        ) ?: PageObject.TocCardObject(
            id = "toc_${UUID.randomUUID()}",
            zOrder = (existingObjects.maxOfOrNull { it.zOrder } ?: 0L) + 1L,
            bounds = bounds,
            title = title,
            entries = entries
        )
    }
}
