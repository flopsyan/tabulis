package org.tabulis.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.tabulis.logic.Html
import org.tabulis.logic.Merge
import java.io.File
import java.time.Instant

sealed interface WikiEvent {
    /** Both sides changed the same lines; the phone's version became a new page with [name]. */
    data class ConflictCopy(val name: String) : WikiEvent

    /** The server refused the change to [name]; it was dropped. */
    data class Rejected(val name: String) : WikiEvent
}

data class SyncStatus(
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val offline: Boolean = false,
    /** Token rejected (401) or its user may not use the API (403). */
    val authProblem: String? = null,
    val lastSync: Long = 0,
    val pending: Int = 0,
    /** The server answered, but with an error (not a lost connection). */
    val error: Boolean = false,
)

/**
 * One account's wiki: everything the screens read comes from [db]; [sync] sends the outbox first
 * and then pulls what changed. Edits apply locally at once and wait in the outbox.
 */
class Wiki(
    private val context: Context,
    val account: Account,
    secret: String,
    http: OkHttpClient,
    private val settings: Settings,
    private val scope: CoroutineScope,
    private val conflictName: (String) -> String,
) {
    val api = BookStackApi(account.baseUrl, account.tokenId, secret, http)
    val db = Db(context, account.id)
    val images = ImageStore(File(context.noBackupFilesDir, "images/${account.id}"), db, api)

    private val _version = MutableStateFlow(0L)
    /** Bumped after every write to [db]; screens re-read on change. */
    val version: StateFlow<Long> = _version

    private val _status = MutableStateFlow(SyncStatus(lastSync = db.meta("last_sync")?.toLongOrNull() ?: 0, pending = queued().size))
    val status: StateFlow<SyncStatus> = _status

    private val _events = MutableSharedFlow<WikiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<WikiEvent> = _events

    /** Picked pictures and rescued edits live here. */
    val drafts = Drafts(context, account.id)

    /** Shows [e] now, or keeps it for the next time the wiki is on screen (background sync, other account). */
    private fun emit(e: WikiEvent) {
        if (_events.subscriptionCount.value > 0 && _events.tryEmit(e)) return
        val line = when (e) {
            is WikiEvent.ConflictCopy -> "c\t" + e.name
            is WikiEvent.Rejected -> "r\t" + e.name
        }
        db.setMeta("events", listOfNotNull(db.meta("events"), line).joinToString("\n"))
    }

    fun takeStoredEvents(): List<WikiEvent> {
        val raw = db.meta("events") ?: return emptyList()
        db.setMeta("events", null)
        return raw.split("\n").mapNotNull { l ->
            val (kind, name) = l.split("\t", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            if (kind == "c") WikiEvent.ConflictCopy(name) else WikiEvent.Rejected(name)
        }
    }

    private val outboxLock = Mutex()
    // The op on its way to the server; new edits must not fold into it.
    @Volatile private var sending = -1L
    private val syncLock = Mutex()
    @Volatile private var syncAgain = false

    private fun changed() {
        _version.update { it + 1 }
        _status.update { it.copy(pending = queued().size) }
    }

    // ---------------------------------------------------------------- reads

    fun shelves(): List<Shelf> = db.query("SELECT * FROM shelves ORDER BY name COLLATE NOCASE") { shelf(it) }

    fun shelf(id: Long): Shelf? = db.query("SELECT * FROM shelves WHERE id = ?", id) { shelf(it) }.firstOrNull()

    fun books(): List<Book> = db.query("SELECT * FROM books ORDER BY name COLLATE NOCASE") { book(it) }

    fun book(id: Long): Book? = db.query("SELECT * FROM books WHERE id = ?", id) { book(it) }.firstOrNull()

    fun booksOnShelf(shelfId: Long): List<Book> =
        db.query("SELECT b.* FROM shelf_books s JOIN books b ON b.id = s.book_id WHERE s.shelf_id = ? ORDER BY s.pos", shelfId) { book(it) }

    fun shelfIdsOf(bookId: Long): List<Long> = db.query("SELECT shelf_id FROM shelf_books WHERE book_id = ?", bookId) { it.getLong(0) }

    fun chapter(id: Long): Chapter? = db.query("SELECT * FROM chapters WHERE id = ?", id) { chapter(it) }.firstOrNull()

    fun chapters(bookId: Long): List<Chapter> = db.query("SELECT * FROM chapters WHERE book_id = ? ORDER BY priority, id", bookId) { chapter(it) }

    fun page(id: Long): Page? = db.query("SELECT * FROM pages WHERE id = ?", id) { c ->
        Page(
            id = c.getLong(c.getColumnIndexOrThrow("id")),
            bookId = c.long("book_id") ?: 0,
            chapterId = c.long("chapter_id"),
            name = c.str("name").orEmpty(),
            slug = c.str("slug").orEmpty(),
            editor = c.str("editor").orEmpty(),
            revisionCount = c.int("content_rev"),
            updatedAt = c.str("updated_at").orEmpty(),
            html = c.str("html"),
            rawHtml = c.str("raw_html"),
            markdown = c.str("markdown"),
            tags = tagsFrom(c.str("tags")),
            comments = c.str("comments")?.let { runCatching { AppJson.decodeFromString(CommentTree.serializer(), it) }.getOrNull() },
            createdBy = c.str("created_by"),
            updatedBy = c.str("updated_by"),
            local = c.int("local") == 1,
        )
    }.firstOrNull()

    fun chapterPages(chapterId: Long): List<PageSummary> =
        db.query("SELECT $SUMMARY FROM pages WHERE chapter_id = ? ORDER BY priority, id", chapterId) { summary(it) }

    fun bookContents(bookId: Long): List<BookItemNode> {
        val pages = db.query("SELECT $SUMMARY, priority FROM pages WHERE book_id = ? ORDER BY priority, id", bookId) { summary(it) to it.int("priority") }
        val byChapter = pages.filter { it.first.chapterId != null }.groupBy({ it.first.chapterId }, { it.first })
        val chapters = db.query("SELECT *, priority FROM chapters WHERE book_id = ?", bookId) { chapter(it) to it.int("priority") }
        val nodes = chapters.map { (ch, prio) -> Triple(prio, 0, BookItemNode.ChapterNode(ch, byChapter[ch.id].orEmpty()) as BookItemNode) } +
            pages.filter { it.first.chapterId == null || chapters.none { c -> c.first.id == it.first.chapterId } }
                .map { (p, prio) -> Triple(prio, 1, BookItemNode.PageNode(p) as BookItemNode) }
        return nodes.sortedWith(compareBy({ it.first }, { it.second })).map { it.third }
    }

    /** Pages in reading order through the book, for previous and next. */
    fun neighbours(pageId: Long): Pair<PageSummary?, PageSummary?> {
        val bookId = db.query("SELECT book_id FROM pages WHERE id = ?", pageId) { it.getLong(0) }.firstOrNull() ?: return null to null
        val order = bookContents(bookId).flatMap { node ->
            when (node) {
                is BookItemNode.ChapterNode -> node.pages
                is BookItemNode.PageNode -> listOf(node.page)
            }
        }
        val i = order.indexOfFirst { it.id == pageId }
        if (i < 0) return null to null
        return order.getOrNull(i - 1) to order.getOrNull(i + 1)
    }

    fun recentPages(limit: Int = 20): List<PageSummary> =
        db.query("SELECT $SUMMARY FROM pages WHERE template = 0 ORDER BY updated_at DESC LIMIT $limit") { summary(it) }

    fun bookIdBySlug(slug: String): Long? = db.query("SELECT id FROM books WHERE slug = ?", slug) { it.getLong(0) }.firstOrNull()
    fun shelfIdBySlug(slug: String): Long? = db.query("SELECT id FROM shelves WHERE slug = ?", slug) { it.getLong(0) }.firstOrNull()
    fun chapterIdBySlug(bookId: Long, slug: String): Long? = db.query("SELECT id FROM chapters WHERE book_id = ? AND slug = ?", bookId, slug) { it.getLong(0) }.firstOrNull()
    fun pageIdBySlug(bookId: Long, slug: String): Long? = db.query("SELECT id FROM pages WHERE book_id = ? AND slug = ?", bookId, slug) { it.getLong(0) }.firstOrNull()

    /** Offline search over the stored pages (name and text) and the names of everything else. */
    fun searchLocal(query: String): List<SearchResult> {
        val terms = query.split(Regex("\\s+")).map { it.replace("\"", "").trim() }.filter { it.isNotEmpty() }
        if (terms.isEmpty()) return emptyList()
        val match = terms.joinToString(" ") { "\"$it\"*" }
        val pages = runCatching {
            db.query(
                "SELECT p.id, p.name, p.book_id, p.chapter_id, p.tags, snippet(page_fts, '<strong>', '</strong>', '...', 1, 16) AS snip " +
                    "FROM page_fts JOIN pages p ON p.id = page_fts.docid WHERE page_fts MATCH ? LIMIT 100",
                match,
            ) { c ->
                SearchResult("page", c.getLong(0), c.getString(1), c.getString(5).orEmpty(), bookName(c.getLong(2)), c.long("chapter_id")?.let(::chapterName), tagsFrom(c.getString(4)))
            }
        }.getOrDefault(emptyList())
        val like = "%" + query.trim().replace("%", "") + "%"
        val chapters = db.query("SELECT id, name, book_id, description FROM chapters WHERE name LIKE ? LIMIT 30", like) { c ->
            SearchResult("chapter", c.getLong(0), c.getString(1), c.getString(3).orEmpty().take(160), bookName(c.getLong(2)), null, emptyList())
        }
        val books = db.query("SELECT id, name, description FROM books WHERE name LIKE ? LIMIT 30", like) { c ->
            SearchResult("book", c.getLong(0), c.getString(1), c.getString(2).orEmpty().take(160), null, null, emptyList())
        }
        val shelves = db.query("SELECT id, name, description FROM shelves WHERE name LIKE ? LIMIT 30", like) { c ->
            SearchResult("bookshelf", c.getLong(0), c.getString(1), c.getString(2).orEmpty().take(160), null, null, emptyList())
        }
        return shelves + books + chapters + pages
    }

    fun bookName(id: Long): String? = db.query("SELECT name FROM books WHERE id = ?", id) { it.getString(0) }.firstOrNull()
    fun chapterName(id: Long): String? = db.query("SELECT name FROM chapters WHERE id = ?", id) { it.getString(0) }.firstOrNull()

    fun hasData(): Boolean = db.meta("last_sync") != null || db.query("SELECT 1 FROM books LIMIT 1") { 1 }.isNotEmpty()

    // ---------------------------------------------------------------- sync

    /** One sync runs, at most one more waits behind it. */
    fun requestSync() {
        if (syncLock.isLocked) {
            syncAgain = true
            return
        }
        scope.launch { sync() }
    }

    suspend fun sync(): Boolean = withContext(Dispatchers.IO) {
        if (!syncLock.tryLock()) {
            syncAgain = true
            return@withContext true
        }
        var ok = false
        try {
            do {
                syncAgain = false
                _status.update { it.copy(running = true, done = 0, total = 0) }
                ok = push() && pull()
                if (ok) {
                    val now = System.currentTimeMillis()
                    db.setMeta("last_sync", now.toString())
                    _status.update { it.copy(offline = false, error = false, authProblem = null, lastSync = now) }
                }
            } while (syncAgain && ok)
        } finally {
            _status.update { it.copy(running = false) }
            syncLock.unlock()
        }
        // A request that came in between the loop's last check and the unlock.
        if (syncAgain && ok) requestSync()
        ok
    }

    private fun fail(e: ApiException): Boolean {
        if ((e is ApiException.Offline || e is ApiException.RateLimited) && queued().isNotEmpty()) SyncWorker.scheduleRetry(context)
        when (e) {
            is ApiException.Offline, is ApiException.RateLimited -> _status.update { it.copy(offline = e is ApiException.Offline, error = false) }
            is ApiException.Unauthorized -> _status.update { it.copy(authProblem = "unauthorized") }
            is ApiException.NoApiPermission -> _status.update { it.copy(authProblem = "no_api_permission") }
            else -> {
                if (queued().isNotEmpty()) SyncWorker.scheduleRetry(context)
                _status.update { it.copy(error = true, offline = false) }
            }
        }
        return false
    }

    private suspend fun pull(): Boolean {
        try {
            val shelves = api.shelves(paced = true)
            val books = api.books(paced = true)
            val chapters = api.chapters(paced = true)
            val pages = api.pages(paced = true).filter { !it.draft }
            db.tx {
                upsertList(this, "shelves", shelves.associate { it.id to ContentValues().apply { put("id", it.id); put("name", it.name); put("slug", it.slug); put("description", it.description); put("updated_at", it.updatedAt); put("cover", it.cover?.url) } })
                delete("shelf_books", "shelf_id > 0 AND shelf_id NOT IN (SELECT id FROM shelves)", null)
                upsertList(this, "books", books.associate { it.id to ContentValues().apply { put("id", it.id); put("name", it.name); put("slug", it.slug); put("description", it.description); put("updated_at", it.updatedAt); put("cover", it.cover?.url) } })
                upsertList(this, "chapters", chapters.associate { it.id to ContentValues().apply { put("id", it.id); put("book_id", it.bookId); put("name", it.name); put("slug", it.slug); put("description", it.description); put("priority", it.priority); put("updated_at", it.updatedAt) } })
                val byId = pages.associateBy { it.id }
                val localIds = HashSet(db.query("SELECT id FROM pages WHERE local = 1") { it.getLong(0) })
                for (p in pages) {
                    val v = ContentValues().apply {
                        put("id", p.id); put("book_id", p.bookId); put("chapter_id", p.chapterId); put("slug", p.slug); put("priority", p.priority)
                        put("template", if (p.template) 1 else 0); put("editor", p.editor); put("revision_count", p.revisionCount)
                        if (p.id !in localIds) { put("name", p.name); put("updated_at", p.updatedAt) }
                    }
                    if (update("pages", v, "id = ?", arrayOf(p.id.toString())) == 0) {
                        v.put("name", p.name); v.put("updated_at", p.updatedAt)
                        insert("pages", null, v)
                    }
                }
                val gone = db.query("SELECT id FROM pages WHERE id > 0 AND local = 0") { it.getLong(0) }.filter { it !in byId }
                for (id in gone) {
                    delete("pages", "id = ?", arrayOf(id.toString()))
                    delete("page_fts", "docid = ?", arrayOf(id.toString()))
                }
            }
            changed()

            val staleShelves = db.query("SELECT id FROM shelves WHERE id > 0 AND (detail_at IS NULL OR detail_at != updated_at)") { it.getLong(0) }
            for (id in staleShelves) {
                val s = try { api.shelf(id, paced = true) } catch (e: ApiException.NotFound) { continue }
                db.tx {
                    delete("shelf_books", "shelf_id = ?", arrayOf(id.toString()))
                    s.books.forEachIndexed { i, b -> insert("shelf_books", null, ContentValues().apply { put("shelf_id", id); put("book_id", b.id); put("pos", i) }) }
                    update("shelves", ContentValues().apply { put("description_html", s.descriptionHtml); put("tags", tagsTo(s.tags)); put("detail_at", s.updatedAt) }, "id = ?", arrayOf(id.toString()))
                }
            }
            if (staleShelves.isNotEmpty()) changed()

            val stale = db.query("SELECT id FROM pages WHERE id > 0 AND local = 0 AND (html IS NULL OR content_rev IS NULL OR content_rev != revision_count OR content_at != updated_at) ORDER BY updated_at DESC") { it.getLong(0) }
            _status.update { it.copy(done = 0, total = stale.size) }
            stale.forEachIndexed { i, id ->
                try {
                    storePage(api.page(id, paced = true))
                } catch (e: ApiException.NotFound) {
                    // Deleted between the list and now; the next sync drops it.
                }
                _status.update { it.copy(done = i + 1) }
                if (i % 10 == 9) {
                    changed()
                    // A first sync of a big wiki takes long; a save made meanwhile goes out now, not after it.
                    if (queued().isNotEmpty() && !push()) return false
                }
            }
            changed()
            if (settings.offlineImages.value) fetchImages()
            return true
        } catch (e: ApiException) {
            return fail(e)
        }
    }

    /** Pictures of pages whose current revision has not been through here yet; one page at a time. */
    private suspend fun fetchImages() {
        val ids = db.query("SELECT id FROM pages WHERE html IS NOT NULL AND id > 0 AND (images_rev IS NULL OR images_rev != content_rev)") { it.getLong(0) }
        for (id in ids) {
            val row = db.query("SELECT html, content_rev FROM pages WHERE id = ?", id) { it.getString(0) to it.getInt(1) }.firstOrNull() ?: continue
            for (url in Html.imageUrls(row.first, account.baseUrl)) {
                if (images.cached(url) != null) continue
                try {
                    images.get(url, paced = true)
                } catch (e: ApiException.Offline) {
                    return
                } catch (e: ApiException.RateLimited) {
                    return
                } catch (e: Exception) {
                    // One broken image must not stop the rest.
                }
            }
            db.writableDatabase.update("pages", ContentValues().apply { put("images_rev", row.second) }, "id = ?", arrayOf(id.toString()))
        }
    }

    private fun upsertList(db: SQLiteDatabase, table: String, rows: Map<Long, ContentValues>) {
        for ((id, v) in rows) {
            if (db.update(table, v, "id = ?", arrayOf(id.toString())) == 0) db.insert(table, null, v)
        }
        // Rows below zero were created offline and are not on the server yet.
        val gone = this.db.query("SELECT id FROM $table WHERE id > 0") { it.getLong(0) }.filter { it !in rows }
        for (id in gone) db.delete(table, "id = ?", arrayOf(id.toString()))
    }

    private fun storePage(p: PageRead) {
        db.tx {
            val v = ContentValues().apply {
                put("id", p.id); put("book_id", p.bookId); put("chapter_id", p.chapterId); put("name", p.name); put("slug", p.slug)
                put("priority", p.priority); put("template", if (p.template) 1 else 0); put("editor", p.editor)
                put("revision_count", p.revisionCount); put("updated_at", p.updatedAt)
                put("html", p.html); put("raw_html", p.rawHtml); put("markdown", p.markdown); put("tags", tagsTo(p.tags))
                put("comments", p.comments?.let { AppJson.encodeToString(CommentTree.serializer(), it) })
                put("created_by", p.createdBy.userName()); put("updated_by", p.updatedBy.userName())
                put("content_rev", p.revisionCount); put("content_at", p.updatedAt)
            }
            // An edit made while this was on its way wins; the outbox sends it next.
            if (update("pages", v, "id = ? AND local = 0", arrayOf(p.id.toString())) == 0) {
                val exists = rawQuery("SELECT 1 FROM pages WHERE id = ?", arrayOf(p.id.toString())).use { it.moveToFirst() }
                if (exists) return@tx
                insert("pages", null, v)
            }
            index(this, p.id, p.name, p.html, p.tags)
        }
    }

    private fun index(db: SQLiteDatabase, id: Long, name: String, html: String?, tags: List<TagDto>) {
        db.delete("page_fts", "docid = ?", arrayOf(id.toString()))
        val body = Html.plainText(html.orEmpty()) + " " + tags.joinToString(" ") { "${it.name} ${it.value}" }
        db.insert("page_fts", null, ContentValues().apply { put("docid", id); put("name", name); put("body", body) })
    }

    /** Fetches a page right away when it has no content yet (opened before the sync reached it). */
    suspend fun ensurePage(id: Long): Boolean = withContext(Dispatchers.IO) {
        if (id < 0 || page(id)?.hasContent == true) return@withContext true
        refreshPage(id)
    }

    /** The current version from the server, unless an edit waits for this page. */
    suspend fun refreshPage(id: Long): Boolean = withContext(Dispatchers.IO) {
        if (id < 0) return@withContext true
        try {
            storePage(api.page(id))
            changed()
            true
        } catch (e: ApiException.NotFound) {
            false
        } catch (e: ApiException) {
            fail(e)
        }
    }

    suspend fun refreshBook(id: Long) = withContext(Dispatchers.IO) {
        if (id < 0) return@withContext
        try {
            val b = api.book(id)
            db.writableDatabase.update("books", ContentValues().apply { put("description_html", b.descriptionHtml); put("tags", tagsTo(b.tags)) }, "id = ?", arrayOf(id.toString()))
            changed()
        } catch (e: ApiException) {
            // The stored copy stays; the screen shows it.
        }
    }

    suspend fun refreshChapter(id: Long) = withContext(Dispatchers.IO) {
        if (id < 0) return@withContext
        try {
            val c = api.chapter(id)
            db.writableDatabase.update("chapters", ContentValues().apply { put("description_html", c.descriptionHtml); put("tags", tagsTo(c.tags)) }, "id = ?", arrayOf(id.toString()))
            changed()
        } catch (e: ApiException) {
            // The stored copy stays.
        }
    }

    // ---------------------------------------------------------------- outbox

    private fun queued(): List<Queued> = db.query("SELECT id, op, created_at FROM outbox ORDER BY id") { c ->
        // A row this version cannot read is skipped rather than crashing every start.
        runCatching { Queued(c.getLong(0), AppJson.decodeFromString(Op.serializer(), c.getString(1)), c.getLong(2)) }.getOrNull()
    }.filterNotNull()

    private fun enqueue(op: Op) {
        db.writableDatabase.insert("outbox", null, ContentValues().apply { put("op", AppJson.encodeToString(Op.serializer(), op)); put("created_at", System.currentTimeMillis()) })
    }

    private fun replaceQueued(rowId: Long, op: Op) {
        db.writableDatabase.update("outbox", ContentValues().apply { put("op", AppJson.encodeToString(Op.serializer(), op)) }, "id = ?", arrayOf(rowId.toString()))
    }

    private fun dequeue(rowId: Long) {
        db.writableDatabase.delete("outbox", "id = ?", arrayOf(rowId.toString()))
    }

    private fun nextTempId(): Long {
        val next = (db.meta("temp_id")?.toLongOrNull() ?: 0) - 1
        db.setMeta("temp_id", next.toString())
        return next
    }

    private fun resolve(id: Long): Long? = if (id > 0) id else db.query("SELECT real_id FROM aliases WHERE temp_id = ?", id) { it.getLong(0) }.firstOrNull()

    /** A screen opened on something created offline keeps working after the server gave it an id. */
    fun current(id: Long): Long = if (id < 0) resolve(id) ?: id else id

    private fun now() = Instant.now().toString()

    /** Sends the outbox in order; stops at the first change that cannot go out yet. */
    private suspend fun push(): Boolean {
        while (true) {
            val q = outboxLock.withLock { queued().firstOrNull()?.also { sending = it.rowId } } ?: return true
            try {
                send(q.op, q.rowId, q.createdAt)
                outboxLock.withLock {
                    dequeue(q.rowId)
                    sending = -1
                    clearLocalFlags()
                }
                changed()
            } catch (e: ApiException) {
                if (transient(e)) {
                    sending = -1
                    return fail(e)
                }
                // A clear refusal: the change cannot go out as it is, but the user's text must not go with it.
                outboxLock.withLock {
                    rescue(q.op)
                    dequeue(q.rowId)
                    sending = -1
                    clearLocalFlags()
                }
                emit(WikiEvent.Rejected(nameOf(q.op)))
                changed()
            }
        }
    }

    /**
     * Worth trying again later: no answer, the limit, the token, an HTML page from a proxy or portal
     * instead of the API, or a server error. Everything else is the server saying no.
     */
    private fun transient(e: ApiException) = e is ApiException.Offline || e is ApiException.RateLimited || e is ApiException.Unauthorized ||
        e is ApiException.NoApiPermission || e is ApiException.NotBookStack || (e is ApiException.Failed && (e.status == 408 || e.status == 409 || e.status >= 500))

    /** A refused page edit or new page becomes a draft; the editor offers it again next time. */
    private fun rescue(op: Op) {
        when (op) {
            is Op.CreatePage -> {
                drafts.save("new_${op.bookId}_${op.chapterId ?: 0}", Draft(op.name, op.markdown ?: op.html.orEmpty(), op.tags, op.images))
                db.tx {
                    delete("pages", "id = ?", arrayOf(op.tempId.toString()))
                    delete("page_fts", "docid = ?", arrayOf(op.tempId.toString()))
                }
            }
            is Op.UpdatePage -> {
                val p = page(op.id)
                drafts.save(
                    "page_${resolve(op.id) ?: op.id}",
                    Draft(op.name ?: p?.name ?: op.fallbackName, op.markdown ?: op.html.orEmpty(), op.tags ?: p?.tags.orEmpty(), op.images, op.baseRev, op.baseMarkdown, op.baseHtml),
                )
            }
            else -> Unit
        }
    }

    /** Pictures of a change that went out, unless a waiting change still refers to them. */
    private fun releaseImages(keys: Set<String>) {
        if (keys.isEmpty()) return
        val still = queued().flatMap { q -> (q.op as? Op.CreatePage)?.images?.keys ?: (q.op as? Op.UpdatePage)?.images?.keys ?: emptySet() }.toSet()
        drafts.deleteImages(keys - still)
    }

    /**
     * A create whose answer got lost (timeout, the app killed) may exist already. Looks for one with
     * the same name under the same parent, made since the change was queued.
     */
    private suspend fun findCreated(type: String, name: String, since: Long, vararg parent: Pair<String, Long>): Long? {
        val from = Instant.ofEpochMilli(since - 60_000)
        return api.findByName(type, name, *parent).firstOrNull { runCatching { Instant.parse(it.createdAt) >= from }.getOrDefault(false) }?.id
    }

    private fun markAttempted(rowId: Long, op: Op) = replaceQueued(rowId, op)

    /** What a change was about, for the message when the server refuses it. */
    private fun nameOf(op: Op): String = when (op) {
        is Op.CreatePage -> op.name
        is Op.UpdatePage -> op.name ?: page(op.id)?.name
        is Op.MovePage -> page(op.id)?.name
        is Op.DeletePage -> null
        is Op.CreateChapter -> op.name
        is Op.UpdateChapter -> op.name
        is Op.DeleteChapter -> null
        is Op.CreateBook -> op.name
        is Op.UpdateBook -> op.name
        is Op.DeleteBook -> null
        is Op.CreateShelf -> op.name
        is Op.UpdateShelf -> op.name
        is Op.DeleteShelf -> null
        is Op.AddComment -> page(op.pageId)?.name
    }.orEmpty()

    /** A page keeps its local flag only while an op for it still waits. */
    private fun clearLocalFlags() {
        val waiting = queued().flatMap { q ->
            val id = when (val op = q.op) {
                is Op.CreatePage -> op.tempId
                is Op.UpdatePage -> op.id
                else -> return@flatMap emptyList()
            }
            listOfNotNull(id, resolve(id))
        }.toHashSet()
        val local = db.query("SELECT id FROM pages WHERE local = 1") { it.getLong(0) }
        for (id in local) if (id !in waiting) {
            db.writableDatabase.update("pages", ContentValues().apply { put("local", 0) }, "id = ?", arrayOf(id.toString()))
        }
    }

    private suspend fun send(op: Op, rowId: Long, queuedAt: Long) {
        when (op) {
            is Op.CreatePage -> {
                val chapter = op.chapterId?.let { resolve(it) ?: throw ApiException.Failed(0, "missing chapter") }
                val book = resolve(op.bookId) ?: throw ApiException.Failed(0, "missing book")
                val parent = if (chapter != null) "chapter_id" to chapter else "book_id" to book
                val existing = if (op.attempted) findCreated("pages", op.name, queuedAt, parent) else null
                if (!op.attempted) outboxLock.withLock { markAttempted(rowId, op.copy(attempted = true)) }
                val created = if (existing != null) api.page(existing) else api.createPage(
                    body(
                        parent,
                        "name" to op.name,
                        if (op.markdown != null) "markdown" to drafts.inline(op.markdown, op.images) else "html" to drafts.inline(op.html ?: "", op.images),
                        "tags" to BookStackApi.tagsJson(op.tags),
                    ),
                )
                remap("pages", op.tempId, created.id)
                outboxLock.withLock { settle(op.tempId, rowId, created) }
                releaseImages(op.images.keys)
            }
            is Op.UpdatePage -> sendUpdate(op, rowId)
            is Op.MovePage -> {
                val id = resolve(op.id) ?: return
                val chapter = op.chapterId?.let { resolve(it) }
                val book = resolve(op.bookId) ?: return
                val moved = api.updatePage(id, if (chapter != null) body("chapter_id" to chapter) else body("book_id" to book))
                storePage(moved)
            }
            is Op.DeletePage -> resolve(op.id)?.let { ignoreMissing { api.deletePage(it) } }
            is Op.CreateChapter -> {
                val book = resolve(op.bookId) ?: throw ApiException.Failed(0, "missing book")
                val existing = if (op.attempted) findCreated("chapters", op.name, queuedAt, "book_id" to book) else null
                if (!op.attempted) outboxLock.withLock { markAttempted(rowId, op.copy(attempted = true)) }
                val id = existing ?: api.createChapter(body("book_id" to book, "name" to op.name, "description" to op.description.ifEmpty { null })).id
                remap("chapters", op.tempId, id)
            }
            is Op.UpdateChapter -> resolve(op.id)?.let { api.updateChapter(it, body("name" to op.name, "description" to op.description)) }
            is Op.DeleteChapter -> resolve(op.id)?.let { ignoreMissing { api.deleteChapter(it) } }
            is Op.CreateBook -> {
                val existing = if (op.attempted) findCreated("books", op.name, queuedAt) else null
                if (!op.attempted) outboxLock.withLock { markAttempted(rowId, op.copy(attempted = true)) }
                val id = existing ?: api.createBook(body("name" to op.name, "description" to op.description.ifEmpty { null })).id
                remap("books", op.tempId, id)
            }
            is Op.UpdateBook -> resolve(op.id)?.let { api.updateBook(it, body("name" to op.name, "description" to op.description)) }
            is Op.DeleteBook -> resolve(op.id)?.let { ignoreMissing { api.deleteBook(it) } }
            is Op.CreateShelf -> {
                val existing = if (op.attempted) findCreated("shelves", op.name, queuedAt) else null
                if (!op.attempted) outboxLock.withLock { markAttempted(rowId, op.copy(attempted = true)) }
                val id = existing ?: api.createShelf(body("name" to op.name, "description" to op.description.ifEmpty { null }, "books" to idsJson(op.books))).id
                remap("shelves", op.tempId, id)
            }
            is Op.UpdateShelf -> resolve(op.id)?.let { api.updateShelf(it, body("name" to op.name, "description" to op.description, "books" to idsJson(op.books))) }
            is Op.DeleteShelf -> resolve(op.id)?.let { ignoreMissing { api.deleteShelf(it) } }
            is Op.AddComment -> {
                val page = resolve(op.pageId) ?: return
                api.createComment(page, op.html, op.replyTo)
                storePage(api.page(page))
            }
        }
    }

    private fun idsJson(ids: List<Long>) = kotlinx.serialization.json.JsonArray(ids.mapNotNull { resolve(it) }.map { kotlinx.serialization.json.JsonPrimitive(it) })

    private suspend fun ignoreMissing(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: ApiException.NotFound) {
            // Already gone on the server: that is what was asked for.
        }
    }

    private suspend fun sendUpdate(op: Op.UpdatePage, rowId: Long) {
        val id = resolve(op.id) ?: return
        val server = try {
            api.page(id)
        } catch (e: ApiException.NotFound) {
            // Deleted on the web meanwhile: the edit is the newer word, so it comes back as a new page.
            val local = page(op.id)
            val chapterId = (local?.chapterId ?: op.chapterId)?.let { resolve(it) }?.takeIf { it > 0 }
            val bookId = resolve(local?.bookId ?: op.bookId) ?: throw ApiException.Failed(0, "missing book")
            val created = api.createPage(
                body(
                    if (chapterId != null) "chapter_id" to chapterId else "book_id" to bookId,
                    "name" to (op.name ?: local?.name ?: op.fallbackName),
                    if (op.markdown != null) "markdown" to drafts.inline(op.markdown, op.images) else "html" to drafts.inline(op.html ?: "", op.images),
                ),
            )
            outboxLock.withLock {
                db.tx {
                    delete("pages", "id = ?", arrayOf(id.toString()))
                    delete("page_fts", "docid = ?", arrayOf(id.toString()))
                }
                storePage(created)
            }
            releaseImages(op.images.keys)
            return
        }
        var markdown = op.markdown
        var html = op.html
        if (server.revisionCount != op.baseRev) {
            val merged = when {
                markdown != null && op.baseMarkdown != null && server.editor == "markdown" -> Merge.merge(op.baseMarkdown, markdown, server.markdown)
                html != null && op.baseHtml != null && server.editor != "markdown" ->
                    Merge.merge(Html.blockLines(op.baseHtml), Html.blockLines(html), Html.blockLines(server.rawHtml ?: server.html))
                else -> null
            }
            if (merged == null) {
                val name = conflictName(op.name ?: server.name)
                val copy = api.createPage(
                    body(
                        if (server.chapterId != null) "chapter_id" to server.chapterId else "book_id" to server.bookId,
                        "name" to name,
                        if (markdown != null) "markdown" to drafts.inline(markdown, op.images) else "html" to drafts.inline(html ?: "", op.images),
                    ),
                )
                outboxLock.withLock {
                    forceStore(server)
                    storePage(copy)
                }
                releaseImages(op.images.keys)
                emit(WikiEvent.ConflictCopy(name))
                return
            }
            if (markdown != null) markdown = merged else html = merged
        }
        val saved = api.updatePage(
            id,
            body(
                "name" to op.name,
                if (markdown != null) "markdown" to drafts.inline(markdown, op.images) else "html" to html?.let { drafts.inline(it, op.images) },
                "tags" to op.tags?.let { BookStackApi.tagsJson(it) },
            ),
        )
        outboxLock.withLock { settle(op.id, rowId, saved) }
        releaseImages(op.images.keys)
    }

    /**
     * After a page went out: when the user typed on meanwhile, the next waiting update starts
     * from what the server just saved and the local text stays; otherwise the server's copy wins.
     */
    private fun settle(pageId: Long, rowId: Long, saved: PageRead) {
        val next = queued().firstOrNull { it.rowId != rowId && (it.op as? Op.UpdatePage)?.id.let { id -> id == pageId || id == saved.id } }
        if (next == null) {
            forceStore(saved)
            return
        }
        val u = next.op as Op.UpdatePage
        replaceQueued(next.rowId, u.copy(baseRev = saved.revisionCount, baseMarkdown = saved.markdown, baseHtml = saved.rawHtml ?: saved.html))
    }

    private fun forceStore(p: PageRead) {
        db.writableDatabase.update("pages", ContentValues().apply { put("local", 0) }, "id = ?", arrayOf(p.id.toString()))
        storePage(p)
    }

    /** After a create: the temp id becomes the server's in every table and waiting op. */
    private fun remap(table: String, temp: Long, real: Long) {
        db.tx {
            insertWithOnConflict("aliases", null, ContentValues().apply { put("temp_id", temp); put("real_id", real) }, SQLiteDatabase.CONFLICT_REPLACE)
            update(table, ContentValues().apply { put("id", real) }, "id = ?", arrayOf(temp.toString()))
            when (table) {
                "books" -> {
                    update("chapters", ContentValues().apply { put("book_id", real) }, "book_id = ?", arrayOf(temp.toString()))
                    update("pages", ContentValues().apply { put("book_id", real) }, "book_id = ?", arrayOf(temp.toString()))
                    update("shelf_books", ContentValues().apply { put("book_id", real) }, "book_id = ?", arrayOf(temp.toString()))
                }
                "chapters" -> update("pages", ContentValues().apply { put("chapter_id", real) }, "chapter_id = ?", arrayOf(temp.toString()))
                "shelves" -> update("shelf_books", ContentValues().apply { put("shelf_id", real) }, "shelf_id = ?", arrayOf(temp.toString()))
                "pages" -> {
                    val fts = rawQuery("SELECT name, body FROM page_fts WHERE docid = ?", arrayOf(temp.toString())).use { if (it.moveToFirst()) it.getString(0) to it.getString(1) else null }
                    delete("page_fts", "docid = ?", arrayOf(temp.toString()))
                    if (fts != null) insert("page_fts", null, ContentValues().apply { put("docid", real); put("name", fts.first); put("body", fts.second) })
                }
            }
        }
        changed()
    }

    // ---------------------------------------------------------------- writes

    /** Applies [local] to the database at once and queues [op]; then tries to send. */
    private suspend fun write(local: SQLiteDatabase.() -> Unit, op: Op?) {
        withContext(Dispatchers.IO) {
            outboxLock.withLock {
                db.tx(local)
                if (op != null) enqueue(op)
            }
            changed()
        }
        requestSync()
    }

    suspend fun createPage(bookId: Long, chapterId: Long?, name: String, markdown: String?, html: String?, tags: List<TagDto> = emptyList(), images: Map<String, String> = emptyMap()): Long {
        val temp = withContext(Dispatchers.IO) { nextTempId() }
        val rendered = markdown?.let(Html::markdown) ?: html.orEmpty()
        val priority = withContext(Dispatchers.IO) {
            if (chapterId != null) db.query("SELECT COALESCE(MAX(priority), 0) + 1 FROM pages WHERE chapter_id = ?", chapterId) { it.getInt(0) }.first()
            else db.query("SELECT COALESCE(MAX(priority), 0) + 1 FROM (SELECT priority FROM pages WHERE book_id = ? AND chapter_id IS NULL UNION ALL SELECT priority FROM chapters WHERE book_id = ?)", bookId, bookId) { it.getInt(0) }.first()
        }
        write({
            insert("pages", null, ContentValues().apply {
                put("id", temp); put("book_id", bookId); put("chapter_id", chapterId); put("name", name); put("slug", "")
                put("priority", priority); put("editor", if (markdown != null) "markdown" else "wysiwyg"); put("revision_count", 0); put("updated_at", now())
                put("html", rendered); put("raw_html", html ?: rendered); put("markdown", markdown); put("tags", tagsTo(tags)); put("content_rev", 0); put("local", 1)
            })
            index(this, temp, name, rendered, tags)
        }, Op.CreatePage(temp, bookId, chapterId, name, markdown, if (markdown == null) html else null, tags, images))
        return temp
    }

    /** Saves an edit; repeated saves of one page fold into one waiting update. */
    /** [base] is the page as the editor opened it; a sync while typing must not move the conflict check. */
    suspend fun updatePage(pageId: Long, name: String?, markdown: String?, html: String?, tags: List<TagDto>?, base: Page? = null, images: Map<String, String> = emptyMap()) = withContext(Dispatchers.IO) {
        val before = base ?: page(pageId) ?: return@withContext
        val rendered = markdown?.let(Html::markdown) ?: html
        outboxLock.withLock {
            db.tx {
                update("pages", ContentValues().apply {
                    if (name != null) put("name", name)
                    if (markdown != null) put("markdown", markdown)
                    if (rendered != null) { put("html", rendered); put("raw_html", html ?: rendered) }
                    if (tags != null) put("tags", tagsTo(tags))
                    put("updated_at", now()); put("local", 1)
                }, "id = ?", arrayOf(pageId.toString()))
                index(this, pageId, name ?: before.name, rendered ?: before.html, tags ?: before.tags)
            }
            val waiting = queued()
            val create = waiting.firstOrNull { (it.op as? Op.CreatePage)?.tempId == pageId }
            val update = waiting.lastOrNull { (it.op as? Op.UpdatePage)?.id == pageId }
            when {
                create != null && create.rowId != sending -> {
                    val c = create.op as Op.CreatePage
                    replaceQueued(create.rowId, c.copy(name = name ?: c.name, markdown = markdown ?: c.markdown, html = if (markdown == null) html ?: c.html else null, tags = tags ?: c.tags, images = c.images + images))
                }
                update != null && update.rowId == waiting.last().rowId && update.rowId != sending -> {
                    val u = update.op as Op.UpdatePage
                    replaceQueued(update.rowId, u.copy(name = name ?: u.name, markdown = markdown ?: u.markdown, html = html ?: u.html, tags = tags ?: u.tags, images = u.images + images))
                }
                else -> enqueue(
                    Op.UpdatePage(
                        id = pageId, name = name, markdown = markdown, html = html, tags = tags,
                        baseRev = before.revisionCount, baseMarkdown = before.markdown, baseHtml = before.rawHtml ?: before.html,
                        images = images, bookId = before.bookId, chapterId = before.chapterId, fallbackName = before.name,
                    ),
                )
            }
        }
        changed()
        requestSync()
    }

    suspend fun movePage(pageId: Long, bookId: Long, chapterId: Long?) = write({
        update("pages", ContentValues().apply { put("book_id", bookId); put("chapter_id", chapterId); put("priority", 9999) }, "id = ?", arrayOf(pageId.toString()))
    }, Op.MovePage(pageId, bookId, chapterId))

    suspend fun deletePage(pageId: Long) = withContext(Dispatchers.IO) {
        val dropped = dropUnsentCreate(pageId) { (it as? Op.CreatePage)?.tempId == pageId || (it as? Op.UpdatePage)?.id == pageId }
        write({
            delete("pages", "id = ?", arrayOf(pageId.toString()))
            delete("page_fts", "docid = ?", arrayOf(pageId.toString()))
        }, if (dropped) null else Op.DeletePage(pageId))
    }

    /** Deleting something that never reached the server just forgets it, with its waiting ops. */
    private suspend fun dropUnsentCreate(id: Long, related: (Op) -> Boolean): Boolean = outboxLock.withLock {
        val all = queued()
        all.filter { it.rowId != sending && related(it.op) }.forEach { dequeue(it.rowId) }
        // A create on its way may already exist on the server, so the delete still has to follow it.
        val inFlight = all.any { it.rowId == sending && related(it.op) }
        id < 0 && resolve(id) == null && !inFlight
    }

    suspend fun createChapter(bookId: Long, name: String, description: String): Long {
        val temp = withContext(Dispatchers.IO) { nextTempId() }
        val priority = withContext(Dispatchers.IO) {
            db.query("SELECT COALESCE(MAX(priority), 0) + 1 FROM (SELECT priority FROM pages WHERE book_id = ? UNION ALL SELECT priority FROM chapters WHERE book_id = ?)", bookId, bookId) { it.getInt(0) }.first()
        }
        write({
            insert("chapters", null, ContentValues().apply { put("id", temp); put("book_id", bookId); put("name", name); put("description", description); put("priority", priority); put("updated_at", now()) })
        }, Op.CreateChapter(temp, bookId, name, description))
        return temp
    }

    /** [description] null keeps the stored (possibly formatted) one. */
    suspend fun updateChapter(id: Long, name: String, description: String?) = write({
        update("chapters", ContentValues().apply { put("name", name); if (description != null) { put("description", description); putNull("description_html") } }, "id = ?", arrayOf(id.toString()))
    }, Op.UpdateChapter(id, name, description))

    suspend fun deleteChapter(id: Long) = withContext(Dispatchers.IO) {
        val pages = db.query("SELECT id FROM pages WHERE chapter_id = ?", id) { it.getLong(0) }
        val dropped = dropUnsentCreate(id) { op -> (op as? Op.CreateChapter)?.tempId == id || (op as? Op.CreatePage)?.chapterId == id || (op is Op.UpdatePage && op.id in pages) }
        write({
            delete("chapters", "id = ?", arrayOf(id.toString()))
            for (p in pages) {
                delete("pages", "id = ?", arrayOf(p.toString()))
                delete("page_fts", "docid = ?", arrayOf(p.toString()))
            }
        }, if (dropped) null else Op.DeleteChapter(id))
    }

    suspend fun createBook(name: String, description: String): Long {
        val temp = withContext(Dispatchers.IO) { nextTempId() }
        write({
            insert("books", null, ContentValues().apply { put("id", temp); put("name", name); put("slug", ""); put("description", description); put("updated_at", now()) })
        }, Op.CreateBook(temp, name, description))
        return temp
    }

    suspend fun updateBook(id: Long, name: String, description: String?) = write({
        update("books", ContentValues().apply { put("name", name); if (description != null) { put("description", description); putNull("description_html") } }, "id = ?", arrayOf(id.toString()))
    }, Op.UpdateBook(id, name, description))

    suspend fun deleteBook(id: Long) = withContext(Dispatchers.IO) {
        val pages = db.query("SELECT id FROM pages WHERE book_id = ?", id) { it.getLong(0) }
        val chapters = db.query("SELECT id FROM chapters WHERE book_id = ?", id) { it.getLong(0) }
        val dropped = dropUnsentCreate(id) { op ->
            (op as? Op.CreateBook)?.tempId == id || (op as? Op.CreatePage)?.bookId == id || (op as? Op.CreateChapter)?.bookId == id ||
                (op is Op.UpdatePage && op.id in pages) || (op is Op.UpdateChapter && op.id in chapters)
        }
        write({
            delete("books", "id = ?", arrayOf(id.toString()))
            delete("chapters", "book_id = ?", arrayOf(id.toString()))
            delete("shelf_books", "book_id = ?", arrayOf(id.toString()))
            for (p in pages) delete("page_fts", "docid = ?", arrayOf(p.toString()))
            delete("pages", "book_id = ?", arrayOf(id.toString()))
        }, if (dropped) null else Op.DeleteBook(id))
    }

    suspend fun createShelf(name: String, description: String, books: List<Long>): Long {
        val temp = withContext(Dispatchers.IO) { nextTempId() }
        write({
            insert("shelves", null, ContentValues().apply { put("id", temp); put("name", name); put("slug", ""); put("description", description); put("updated_at", now()) })
            books.forEachIndexed { i, b -> insert("shelf_books", null, ContentValues().apply { put("shelf_id", temp); put("book_id", b); put("pos", i) }) }
        }, Op.CreateShelf(temp, name, description, books))
        return temp
    }

    suspend fun updateShelf(id: Long, name: String, description: String?, books: List<Long>) = write({
        update("shelves", ContentValues().apply { put("name", name); if (description != null) { put("description", description); putNull("description_html") }; putNull("detail_at") }, "id = ?", arrayOf(id.toString()))
        delete("shelf_books", "shelf_id = ?", arrayOf(id.toString()))
        books.forEachIndexed { i, b -> insert("shelf_books", null, ContentValues().apply { put("shelf_id", id); put("book_id", b); put("pos", i) }) }
    }, Op.UpdateShelf(id, name, description, books))

    suspend fun deleteShelf(id: Long) = withContext(Dispatchers.IO) {
        val dropped = dropUnsentCreate(id) { (it as? Op.CreateShelf)?.tempId == id || (it as? Op.UpdateShelf)?.id == id }
        write({
            delete("shelves", "id = ?", arrayOf(id.toString()))
            delete("shelf_books", "shelf_id = ?", arrayOf(id.toString()))
        }, if (dropped) null else Op.DeleteShelf(id))
    }

    suspend fun addComment(pageId: Long, text: String, replyTo: Long?) {
        val html = text.trim().split(Regex("\n{2,}")).joinToString("") { para ->
            "<p>" + para.split("\n").joinToString("<br>") { escape(it) } + "</p>"
        }
        write({}, Op.AddComment(pageId, html, replyTo))
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    /** Drops this account's data on this device (logout). */
    fun wipe(context: Context) {
        images.clear()
        db.close()
        context.deleteDatabase("wiki_${account.id}.db")
        drafts.wipe()
        java.io.File(context.cacheDir, "attachments").deleteRecursively()
        java.io.File(context.cacheDir, "exports").deleteRecursively()
    }

    private fun shelf(c: android.database.Cursor) = Shelf(c.getLong(c.getColumnIndexOrThrow("id")), c.str("name").orEmpty(), c.str("description").orEmpty(), c.str("description_html"), c.str("cover"), tagsFrom(c.str("tags")))
    private fun book(c: android.database.Cursor) = Book(c.getLong(c.getColumnIndexOrThrow("id")), c.str("name").orEmpty(), c.str("slug").orEmpty(), c.str("description").orEmpty(), c.str("description_html"), c.str("cover"), tagsFrom(c.str("tags")), c.str("updated_at").orEmpty())
    private fun chapter(c: android.database.Cursor) = Chapter(c.getLong(c.getColumnIndexOrThrow("id")), c.long("book_id") ?: 0, c.str("name").orEmpty(), c.str("slug").orEmpty(), c.str("description").orEmpty(), c.str("description_html"), tagsFrom(c.str("tags")))
    private fun summary(c: android.database.Cursor) = PageSummary(
        c.getLong(c.getColumnIndexOrThrow("id")), c.long("book_id") ?: 0, c.long("chapter_id"), c.str("name").orEmpty(), c.str("slug").orEmpty(),
        c.str("updated_at").orEmpty(), c.int("local") == 1, c.int("template") == 1,
    )

    private companion object {
        const val SUMMARY = "id, book_id, chapter_id, name, slug, updated_at, local, template"
    }
}
