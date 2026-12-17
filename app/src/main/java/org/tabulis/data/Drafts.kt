package org.tabulis.data

import android.content.Context
import android.util.Base64
import kotlinx.serialization.Serializable
import java.io.File

/**
 * An unsaved edit on disk, so a killed app or a dead battery costs nothing. [baseRev] and the base
 * content are the version the edit started from, so a restored draft is still checked against it.
 */
@Serializable
data class Draft(
    val name: String,
    val text: String,
    val tags: List<TagDto>,
    val images: Map<String, String> = emptyMap(),
    val baseRev: Int = -1,
    val baseMarkdown: String? = null,
    val baseHtml: String? = null,
)

/**
 * Drafts and the pictures picked in the editor. A picture stays a file named by its key until the
 * change goes out; text refers to it as `tabulis-image:<key>`, so no database row carries the bytes.
 */
class Drafts(context: Context, accountId: String) {
    private val dir = File(context.filesDir, "drafts/$accountId")
    val imageDir = File(dir, "images")

    private fun file(key: String) = File(dir, "$key.json")

    fun load(key: String): Draft? = runCatching { AppJson.decodeFromString(Draft.serializer(), file(key).readText()) }.getOrNull()

    fun save(key: String, draft: Draft) {
        dir.mkdirs()
        val tmp = File(dir, "$key.tmp")
        tmp.writeText(AppJson.encodeToString(Draft.serializer(), draft))
        tmp.renameTo(file(key))
    }

    /** Drops the draft; its pictures stay when a saved change still refers to them. */
    fun delete(key: String, keepImages: Boolean = false) {
        if (!keepImages) load(key)?.images?.keys?.forEach { File(imageDir, it).delete() }
        file(key).delete()
    }

    fun deleteImages(keys: Collection<String>) = keys.forEach { File(imageDir, it).delete() }

    /** The text as the server gets it: picked pictures as data URIs, which BookStack stores as gallery images. */
    fun inline(text: String, images: Map<String, String>): String {
        var out = text
        for ((key, mime) in images) {
            val ref = IMAGE_SCHEME + key
            if (!out.contains(ref)) continue
            val f = File(imageDir, key)
            if (!f.exists()) continue
            out = out.replace(ref, "data:$mime;base64," + Base64.encodeToString(f.readBytes(), Base64.NO_WRAP))
        }
        return out
    }

    fun wipe() = dir.deleteRecursively()

    companion object {
        const val IMAGE_SCHEME = "tabulis-image:"
    }
}
