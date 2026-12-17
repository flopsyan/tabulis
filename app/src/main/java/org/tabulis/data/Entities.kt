package org.tabulis.data

import kotlinx.serialization.builtins.ListSerializer

/** What the screens show; read from [Db], never straight from the API. */
data class Shelf(val id: Long, val name: String, val description: String, val descriptionHtml: String?, val cover: String?, val tags: List<TagDto>)

data class Book(val id: Long, val name: String, val slug: String, val description: String, val descriptionHtml: String?, val cover: String?, val tags: List<TagDto>, val updatedAt: String)

data class Chapter(val id: Long, val bookId: Long, val name: String, val slug: String, val description: String, val descriptionHtml: String?, val tags: List<TagDto>)

data class PageSummary(
    val id: Long,
    val bookId: Long,
    val chapterId: Long?,
    val name: String,
    val slug: String,
    val updatedAt: String,
    val local: Boolean,
    val template: Boolean,
)

data class Page(
    val id: Long,
    val bookId: Long,
    val chapterId: Long?,
    val name: String,
    val slug: String,
    val editor: String,
    val revisionCount: Int,
    val updatedAt: String,
    val html: String?,
    val rawHtml: String?,
    val markdown: String?,
    val tags: List<TagDto>,
    val comments: CommentTree?,
    val createdBy: String?,
    val updatedBy: String?,
    val local: Boolean,
) {
    val hasContent get() = html != null
    val isMarkdown get() = editor == "markdown"
}

/** A book's contents in BookStack's order: chapters and loose pages share one priority list. */
sealed interface BookItemNode {
    data class ChapterNode(val chapter: Chapter, val pages: List<PageSummary>) : BookItemNode
    data class PageNode(val page: PageSummary) : BookItemNode
}

data class SearchResult(
    val type: String,
    val id: Long,
    val name: String,
    val previewHtml: String,
    val bookName: String?,
    val chapterName: String?,
    val tags: List<TagDto>,
)

private val tagList = ListSerializer(TagDto.serializer())

fun tagsFrom(json: String?): List<TagDto> = json?.let { runCatching { AppJson.decodeFromString(tagList, it) }.getOrNull() } ?: emptyList()

fun tagsTo(tags: List<TagDto>): String = AppJson.encodeToString(tagList, tags)
