package org.tabulis.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.security.MessageDigest

/** Page images on disk, so a page reads the same offline. Keyed by the URL in the page HTML. */
class ImageStore(private val dir: File, private val db: Db, private val api: BookStackApi) {
    fun cached(url: String): Pair<File, String>? {
        val row = db.query("SELECT file, mime FROM images WHERE url = ?", url) { it.getString(0) to it.getString(1) }.firstOrNull() ?: return null
        val file = File(dir, row.first)
        return if (file.exists()) file to row.second else null
    }

    /** From disk, else from the server (and then kept). Null when it is not an image or too big. */
    suspend fun get(url: String, paced: Boolean = false): Pair<File, String>? {
        cached(url)?.let { return it }
        val (bytes, mime) = api.imageBytes(url, paced) ?: return null
        if (bytes.size > MAX_BYTES) return null
        dir.mkdirs()
        val name = sha1(url)
        val file = File(dir, name)
        val tmp = File(dir, "$name.tmp")
        tmp.writeBytes(bytes)
        tmp.renameTo(file)
        db.writableDatabase.insertWithOnConflict(
            "images", null,
            ContentValues().apply { put("url", url); put("file", name); put("mime", mime.substringBefore(';').trim()) },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
        return file to mime
    }

    fun clear() {
        dir.deleteRecursively()
        db.writableDatabase.delete("images", null, null)
    }

    private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private companion object {
        const val MAX_BYTES = 20 * 1024 * 1024
    }
}
