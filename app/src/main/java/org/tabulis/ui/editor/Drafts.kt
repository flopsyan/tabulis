package org.tabulis.ui.editor

import android.content.Context
import kotlinx.serialization.Serializable
import org.tabulis.data.AppJson
import org.tabulis.data.TagDto
import java.io.File

/** An unsaved edit on disk, so a killed app or a dead battery costs nothing. Images live next to it. */
@Serializable
data class Draft(val name: String, val text: String, val tags: List<TagDto>, val images: Map<String, String> = emptyMap())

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

    fun delete(key: String) {
        load(key)?.images?.keys?.forEach { File(imageDir, it).delete() }
        file(key).delete()
    }
}
