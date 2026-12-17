package org.tabulis.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

// BookStack adds fields between releases; that must never break a read.
val AppJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
    encodeDefaults = true
}

@Serializable
data class ListAnswer<T>(val data: List<T> = emptyList(), val total: Int = 0)

@Serializable
data class SystemInfo(
    val version: String = "",
    @SerialName("app_name") val appName: String = "",
    @SerialName("app_logo") val appLogo: String? = null,
    @SerialName("base_url") val baseUrl: String = "",
)

@Serializable
data class TagDto(val name: String = "", val value: String = "")

@Serializable
data class CoverDto(val url: String = "")

/** `created_by` and friends are an id in lists and an object in single reads. */
fun JsonElement?.userName(): String? = when (this) {
    is JsonObject -> (this["name"] as? JsonPrimitive)?.content
    else -> null
}

fun JsonElement?.userId(): Long? = when (this) {
    is JsonObject -> (this["id"] as? JsonPrimitive)?.longOrNull
    is JsonPrimitive -> longOrNull
    else -> null
}

@Serializable
data class ShelfItem(
    val id: Long,
    val name: String = "",
    val slug: String = "",
    val description: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    val cover: CoverDto? = null,
)

@Serializable
data class ShelfRead(
    val id: Long,
    val name: String = "",
    val slug: String = "",
    @SerialName("description_html") val descriptionHtml: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    val tags: List<TagDto> = emptyList(),
    val books: List<IdOnly> = emptyList(),
)

@Serializable
data class IdOnly(val id: Long)

@Serializable
data class BookItem(
    val id: Long,
    val name: String = "",
    val slug: String = "",
    val description: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    val cover: CoverDto? = null,
)

@Serializable
data class BookRead(
    val id: Long,
    val name: String = "",
    val slug: String = "",
    @SerialName("description_html") val descriptionHtml: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    val tags: List<TagDto> = emptyList(),
)

@Serializable
data class ChapterItem(
    val id: Long,
    @SerialName("book_id") val bookId: Long = 0,
    val name: String = "",
    val slug: String = "",
    val description: String = "",
    val priority: Int = 0,
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class ChapterRead(
    val id: Long,
    @SerialName("book_id") val bookId: Long = 0,
    val name: String = "",
    val slug: String = "",
    @SerialName("description_html") val descriptionHtml: String = "",
    val priority: Int = 0,
    @SerialName("updated_at") val updatedAt: String = "",
    val tags: List<TagDto> = emptyList(),
)

@Serializable
data class PageItem(
    val id: Long,
    @SerialName("book_id") val bookId: Long = 0,
    @SerialName("chapter_id") val chapterId: Long? = null,
    val name: String = "",
    val slug: String = "",
    val priority: Int = 0,
    val draft: Boolean = false,
    val template: Boolean = false,
    @SerialName("revision_count") val revisionCount: Int = 0,
    val editor: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class PageRead(
    val id: Long,
    @SerialName("book_id") val bookId: Long = 0,
    @SerialName("chapter_id") val chapterId: Long? = null,
    val name: String = "",
    val slug: String = "",
    val priority: Int = 0,
    val draft: Boolean = false,
    val template: Boolean = false,
    val html: String = "",
    @SerialName("raw_html") val rawHtml: String? = null,
    val markdown: String = "",
    @SerialName("revision_count") val revisionCount: Int = 0,
    val editor: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("created_by") val createdBy: JsonElement? = null,
    @SerialName("updated_by") val updatedBy: JsonElement? = null,
    val tags: List<TagDto> = emptyList(),
    val comments: CommentTree? = null,
)

@Serializable
data class CommentTree(val active: List<CommentNode> = emptyList(), val archived: List<CommentNode> = emptyList())

@Serializable
data class CommentNode(val comment: CommentDto, val depth: Int = 0, val children: List<CommentNode> = emptyList())

@Serializable
data class CommentDto(
    val id: Long,
    val html: String = "",
    @SerialName("local_id") val localId: Long = 0,
    @SerialName("parent_id") val parentId: Long? = null,
    @SerialName("created_by") val createdBy: JsonElement? = null,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("content_ref") val contentRef: String = "",
    val archived: Boolean = false,
)

@Serializable
data class SearchHit(
    val id: Long,
    val type: String = "",
    val name: String = "",
    @SerialName("book_id") val bookId: Long? = null,
    @SerialName("chapter_id") val chapterId: Long? = null,
    val book: NamedRef? = null,
    val chapter: NamedRef? = null,
    @SerialName("preview_html") val preview: Preview? = null,
    val tags: List<TagDto> = emptyList(),
)

@Serializable
data class NamedRef(val id: Long = 0, val name: String = "")

@Serializable
data class Preview(val name: String = "", val content: String = "")

@Serializable
data class ImageDto(
    val id: Long,
    val name: String = "",
    val url: String = "",
    val thumbs: Thumbs? = null,
)

@Serializable
data class Thumbs(val gallery: String? = null, val display: String? = null)

@Serializable
data class AttachmentItem(
    val id: Long,
    val name: String = "",
    val extension: String = "",
    @SerialName("uploaded_to") val uploadedTo: Long = 0,
    val external: Boolean = false,
    val order: Int = 0,
)

@Serializable
data class AttachmentRead(
    val id: Long,
    val name: String = "",
    val extension: String = "",
    val external: Boolean = false,
    /** A file's bytes as base64, or a link's URL. */
    val content: String = "",
)

/** Something just created, as a list answers it; for finding a create that went out but whose answer was lost. */
@Serializable
data class CreatedItem(val id: Long, val name: String = "", @SerialName("created_at") val createdAt: String = "")

@Serializable
data class CreatedId(val id: Long, val slug: String = "", @SerialName("updated_at") val updatedAt: String = "", @SerialName("revision_count") val revisionCount: Int = 0)

@Serializable
data class ErrorAnswer(val error: ErrorBody? = null)

@Serializable
data class ErrorBody(val message: String = "", val code: Int = 0)

@Serializable
data class Manifest(@SerialName("theme_color") val themeColor: String? = null, val name: String? = null)
