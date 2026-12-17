package org.tabulis.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A change made in the app, waiting to reach the server. Ids below zero belong to things created
 * offline; [Db]'s aliases table maps them to the server's ids once the create went through.
 */
@Serializable
sealed class Op {
    @Serializable
    @SerialName("create_page")
    data class CreatePage(val tempId: Long, val bookId: Long, val chapterId: Long?, val name: String, val markdown: String? = null, val html: String? = null, val tags: List<TagDto> = emptyList()) : Op()

    /** [baseRev] and the base content are what the edit started from, for the conflict check. */
    @Serializable
    @SerialName("update_page")
    data class UpdatePage(
        val id: Long,
        /** Null when unchanged, so an edit never reverts a rename or tag change made on the web meanwhile. */
        val name: String? = null,
        val markdown: String? = null,
        val html: String? = null,
        val tags: List<TagDto>? = null,
        val baseRev: Int,
        val baseMarkdown: String? = null,
        val baseHtml: String? = null,
    ) : Op()

    @Serializable
    @SerialName("move_page")
    data class MovePage(val id: Long, val bookId: Long, val chapterId: Long?) : Op()

    @Serializable
    @SerialName("delete_page")
    data class DeletePage(val id: Long) : Op()

    @Serializable
    @SerialName("create_chapter")
    data class CreateChapter(val tempId: Long, val bookId: Long, val name: String, val description: String = "") : Op()

    @Serializable
    @SerialName("update_chapter")
    data class UpdateChapter(val id: Long, val name: String, val description: String) : Op()

    @Serializable
    @SerialName("delete_chapter")
    data class DeleteChapter(val id: Long) : Op()

    @Serializable
    @SerialName("create_book")
    data class CreateBook(val tempId: Long, val name: String, val description: String = "") : Op()

    @Serializable
    @SerialName("update_book")
    data class UpdateBook(val id: Long, val name: String, val description: String) : Op()

    @Serializable
    @SerialName("delete_book")
    data class DeleteBook(val id: Long) : Op()

    @Serializable
    @SerialName("create_shelf")
    data class CreateShelf(val tempId: Long, val name: String, val description: String = "", val books: List<Long> = emptyList()) : Op()

    @Serializable
    @SerialName("update_shelf")
    data class UpdateShelf(val id: Long, val name: String, val description: String, val books: List<Long>) : Op()

    @Serializable
    @SerialName("delete_shelf")
    data class DeleteShelf(val id: Long) : Op()

    @Serializable
    @SerialName("add_comment")
    data class AddComment(val pageId: Long, val html: String, val replyTo: Long? = null) : Op()
}

data class Queued(val rowId: Long, val op: Op)
