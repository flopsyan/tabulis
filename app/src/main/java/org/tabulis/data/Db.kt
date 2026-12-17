package org.tabulis.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper

/** One database per account: the server's tree, page content for offline use, and the outbox. */
class Db(context: Context, accountId: String) : SQLiteOpenHelper(context, "wiki_$accountId.db", null, 2) {
    override fun onConfigure(db: SQLiteDatabase) {
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE shelves(id INTEGER PRIMARY KEY, name TEXT NOT NULL, slug TEXT, description TEXT, description_html TEXT, updated_at TEXT, cover TEXT, tags TEXT, detail_at TEXT)")
        db.execSQL("CREATE TABLE shelf_books(shelf_id INTEGER NOT NULL, book_id INTEGER NOT NULL, pos INTEGER NOT NULL, PRIMARY KEY(shelf_id, book_id))")
        db.execSQL("CREATE TABLE books(id INTEGER PRIMARY KEY, name TEXT NOT NULL, slug TEXT, description TEXT, description_html TEXT, updated_at TEXT, cover TEXT, tags TEXT)")
        db.execSQL("CREATE TABLE chapters(id INTEGER PRIMARY KEY, book_id INTEGER NOT NULL, name TEXT NOT NULL, slug TEXT, description TEXT, description_html TEXT, priority INTEGER, updated_at TEXT, tags TEXT)")
        db.execSQL(
            "CREATE TABLE pages(id INTEGER PRIMARY KEY, book_id INTEGER NOT NULL, chapter_id INTEGER, name TEXT NOT NULL, slug TEXT, priority INTEGER, " +
                "template INTEGER DEFAULT 0, editor TEXT, revision_count INTEGER, updated_at TEXT, " +
                // The content and the revision it belongs to; html is what BookStack renders, raw_html keeps includes.
                "html TEXT, raw_html TEXT, markdown TEXT, tags TEXT, comments TEXT, created_by TEXT, updated_by TEXT, content_rev INTEGER, content_at TEXT, " +
                // local = 1: an edit waits in the outbox, so a sync must not overwrite the content.
                "local INTEGER DEFAULT 0, images_rev INTEGER)",
        )
        db.execSQL("CREATE INDEX pages_book ON pages(book_id, chapter_id)")
        db.execSQL("CREATE INDEX chapters_book ON chapters(book_id)")
        try {
            db.execSQL("CREATE VIRTUAL TABLE page_fts USING fts4(name, body, tokenize=unicode61)")
        } catch (e: SQLiteException) {
            db.execSQL("CREATE VIRTUAL TABLE page_fts USING fts4(name, body)")
        }
        db.execSQL("CREATE TABLE outbox(id INTEGER PRIMARY KEY AUTOINCREMENT, op TEXT NOT NULL, created_at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE aliases(temp_id INTEGER PRIMARY KEY, real_id INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE images(url TEXT PRIMARY KEY, file TEXT NOT NULL, mime TEXT NOT NULL)")
        db.execSQL("CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // 2: the revision whose pictures are stored, so a sync skips pages already done.
        if (oldVersion < 2) db.execSQL("ALTER TABLE pages ADD COLUMN images_rev INTEGER")
    }

    fun meta(key: String): String? = readableDatabase.rawQuery("SELECT value FROM meta WHERE key = ?", arrayOf(key)).use { if (it.moveToFirst()) it.getString(0) else null }

    fun setMeta(key: String, value: String?) {
        writableDatabase.insertWithOnConflict("meta", null, ContentValues().apply { put("key", key); put("value", value) }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun <T> query(sql: String, vararg args: Any?, map: (Cursor) -> T): List<T> =
        readableDatabase.rawQuery(sql, args.map { it?.toString() }.toTypedArray()).use { c ->
            buildList { while (c.moveToNext()) add(map(c)) }
        }

    inline fun <T> tx(block: SQLiteDatabase.() -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val r = db.block()
            db.setTransactionSuccessful()
            return r
        } finally {
            db.endTransaction()
        }
    }
}

fun Cursor.str(name: String): String? = getColumnIndex(name).let { if (it < 0 || isNull(it)) null else getString(it) }
fun Cursor.long(name: String): Long? = getColumnIndex(name).let { if (it < 0 || isNull(it)) null else getLong(it) }
fun Cursor.int(name: String): Int = getColumnIndex(name).let { if (it < 0 || isNull(it)) 0 else getInt(it) }
