package org.tabulis.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

fun newHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(60, TimeUnit.SECONDS)
    .writeTimeout(120, TimeUnit.SECONDS)
    .build()

sealed class ApiException(message: String) : Exception(message) {
    /** No answer: no network, DNS, refused, timeout, or a 5xx from a proxy in front. */
    class Offline : ApiException("offline")

    /** Token unknown, expired or revoked. */
    class Unauthorized : ApiException("unauthorized")

    /** The token's user lacks the "Access System API" permission. */
    class NoApiPermission : ApiException("no_api_permission")

    class Forbidden(message: String) : ApiException(message)

    class NotFound : ApiException("not_found")

    class RateLimited(val retryAfter: Int) : ApiException("rate_limited")

    /** The address answers, but not like a BookStack API. */
    class NotBookStack : ApiException("not_bookstack")

    class Failed(val status: Int, message: String) : ApiException(message)
}

suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = cont.resumeWithException(e)
        override fun onResponse(call: Call, response: Response) = cont.resume(response) { _, _, _ -> response.close() }
    })
}

/** Turns what a user types ("wiki.example.org", ".../login/") into the BookStack base URL. */
fun normalizeServer(input: String): String? {
    var s = input.trim().trimEnd('/')
    if (s.isEmpty()) return null
    if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) s = "https://$s"
    val url = s.toHttpUrlOrNull() ?: return null
    val segments = url.pathSegments.filter { it.isNotEmpty() }.toMutableList()
    val cut = segments.indexOfFirst { it in setOf("login", "api", "books", "shelves", "search", "link", "my-account", "settings") }
    if (cut >= 0) while (segments.size > cut) segments.removeAt(segments.size - 1)
    val base = url.newBuilder().query(null).fragment(null).encodedPath("/" + segments.joinToString("/")).build()
    return base.toString().trimEnd('/')
}

class BookStackApi(val baseUrl: String, private val tokenId: String, private val tokenSecret: String, private val http: OkHttpClient) {
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val pace = Mutex()
    private var lastPaced = 0L

    suspend fun system(): SystemInfo? = try {
        get("system", SystemInfo.serializer())
    } catch (e: ApiException.NotFound) {
        null
    }

    /** Any cheap authenticated call; for checking a new token. */
    suspend fun check() {
        get("books?count=1", ListAnswer.serializer(BookItem.serializer()))
    }

    suspend fun shelves(paced: Boolean = false) = all("shelves", ShelfItem.serializer(), paced)
    suspend fun books(paced: Boolean = false) = all("books", BookItem.serializer(), paced)
    suspend fun chapters(paced: Boolean = false) = all("chapters", ChapterItem.serializer(), paced)
    suspend fun pages(paced: Boolean = false) = all("pages", PageItem.serializer(), paced)

    suspend fun shelf(id: Long, paced: Boolean = false): ShelfRead = get("shelves/$id", ShelfRead.serializer(), paced)
    suspend fun book(id: Long): BookRead = get("books/$id", BookRead.serializer())
    suspend fun chapter(id: Long): ChapterRead = get("chapters/$id", ChapterRead.serializer())
    suspend fun page(id: Long, paced: Boolean = false): PageRead = get("pages/$id", PageRead.serializer(), paced)

    suspend fun search(query: String, page: Int, count: Int = 40): ListAnswer<SearchHit> =
        get("search?" + query("query" to query, "page" to page.toString(), "count" to count.toString()), ListAnswer.serializer(SearchHit.serializer()))

    /** BookStack's search within one book; the answer has the same shape as [search]. */
    suspend fun searchBook(bookId: Long, query: String, page: Int, count: Int = 40): ListAnswer<SearchHit> =
        get("search/book/$bookId?" + query("query" to query, "page" to page.toString(), "count" to count.toString()), ListAnswer.serializer(SearchHit.serializer()))

    /** Items of [type] ("pages", "chapters", ...) named [name] under the given parent filters, newest first. */
    suspend fun findByName(type: String, name: String, vararg filters: Pair<String, Long>): List<CreatedItem> {
        val q = buildList {
            add("filter[name]" to name)
            filters.forEach { (k, v) -> add("filter[$k]" to v.toString()) }
            add("sort" to "-created_at")
            add("count" to "20")
        }
        return get("$type?" + query(*q.toTypedArray()), ListAnswer.serializer(CreatedItem.serializer())).data
    }

    suspend fun attachments(pageId: Long): List<AttachmentItem> =
        get("attachments?count=500&filter[uploaded_to]=$pageId", ListAnswer.serializer(AttachmentItem.serializer())).data

    suspend fun attachment(id: Long): AttachmentRead = get("attachments/$id", AttachmentRead.serializer())

    /** BookStack's own export of a page: pdf, markdown, plaintext or html. */
    suspend fun export(pageId: Long, format: String): ByteArray = withContext(Dispatchers.IO) {
        val response = try {
            http.newCall(request("pages/$pageId/export/$format").get().build()).await()
        } catch (e: IOException) {
            throw ApiException.Offline()
        }
        response.use { r ->
            when {
                r.isSuccessful -> r.body.bytes()
                r.code == 401 -> throw ApiException.Unauthorized()
                r.code == 403 -> throw ApiException.Forbidden("")
                r.code == 404 -> throw ApiException.NotFound()
                r.code >= 500 -> throw ApiException.Offline()
                else -> throw ApiException.Failed(r.code, "")
            }
        }
    }

    suspend fun createPage(body: JsonObject): PageRead = send("POST", "pages", body, PageRead.serializer())
    suspend fun updatePage(id: Long, body: JsonObject): PageRead = send("PUT", "pages/$id", body, PageRead.serializer())
    suspend fun deletePage(id: Long) = delete("pages/$id")

    suspend fun createChapter(body: JsonObject): ChapterRead = send("POST", "chapters", body, ChapterRead.serializer())
    suspend fun updateChapter(id: Long, body: JsonObject): ChapterRead = send("PUT", "chapters/$id", body, ChapterRead.serializer())
    suspend fun deleteChapter(id: Long) = delete("chapters/$id")

    suspend fun createBook(body: JsonObject): BookRead = send("POST", "books", body, BookRead.serializer())
    suspend fun updateBook(id: Long, body: JsonObject): BookRead = send("PUT", "books/$id", body, BookRead.serializer())
    suspend fun deleteBook(id: Long) = delete("books/$id")

    suspend fun createShelf(body: JsonObject): ShelfRead = send("POST", "shelves", body, ShelfRead.serializer())
    suspend fun updateShelf(id: Long, body: JsonObject): ShelfRead = send("PUT", "shelves/$id", body, ShelfRead.serializer())
    suspend fun deleteShelf(id: Long) = delete("shelves/$id")

    suspend fun createComment(pageId: Long, html: String, replyTo: Long?): CommentDto = send(
        "POST", "comments",
        buildJsonObject {
            put("page_id", JsonPrimitive(pageId))
            put("html", JsonPrimitive(html))
            put("reply_to", replyTo?.let { JsonPrimitive(it) } ?: JsonNull)
        },
        CommentDto.serializer(),
    )

    suspend fun uploadImage(pageId: Long, name: String, mime: String, bytes: ByteArray): ImageDto {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("type", "gallery")
            .addFormDataPart("uploaded_to", pageId.toString())
            .addFormDataPart("name", name)
            .addFormDataPart("image", name, bytes.toRequestBody(mime.toMediaType()))
            .build()
        return decode(execute(request("image-gallery").post(body)), ImageDto.serializer())
    }

    suspend fun uploadAttachment(pageId: Long, name: String, mime: String, bytes: ByteArray): AttachmentItem {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("name", name)
            .addFormDataPart("uploaded_to", pageId.toString())
            .addFormDataPart("file", name, bytes.toRequestBody(mime.toMediaType()))
            .build()
        return decode(execute(request("attachments").post(body)), AttachmentItem.serializer())
    }

    suspend fun addLinkAttachment(pageId: Long, name: String, link: String): AttachmentItem = send(
        "POST", "attachments",
        buildJsonObject {
            put("name", JsonPrimitive(name))
            put("uploaded_to", JsonPrimitive(pageId))
            put("link", JsonPrimitive(link))
        },
        AttachmentItem.serializer(),
    )

    /**
     * An image from the page HTML. Public uploads come straight from the URL; with secure storage
     * the web route wants a session, so the API's image data endpoint is the second try.
     */
    suspend fun imageBytes(url: String, paced: Boolean = false): Pair<ByteArray, String>? = withContext(Dispatchers.IO) {
        val target = url.toHttpUrlOrNull() ?: return@withContext null
        direct(target)?.let { return@withContext it }
        if (!sameServer(target)) return@withContext null
        // The API way counts against the rate limit like any other call.
        if (paced) pace.withLock {
            val wait = lastPaced + PACE_MS - System.currentTimeMillis()
            if (wait > 0) delay(wait)
            lastPaced = System.currentTimeMillis()
        }
        try {
            http.newCall(request("image-gallery/url/data?" + query("url" to url)).get().build()).await().use { r ->
                val type = r.header("Content-Type").orEmpty()
                if (r.code == 429) throw ApiException.RateLimited(r.header("Retry-After")?.toIntOrNull() ?: 60)
                if (r.isSuccessful && type.startsWith("image/")) r.body.bytes() to type else null
            }
        } catch (e: IOException) {
            throw ApiException.Offline()
        }
    }

    private suspend fun direct(url: HttpUrl): Pair<ByteArray, String>? = try {
        http.newCall(Request.Builder().url(url).build()).await().use { r ->
            val type = r.header("Content-Type").orEmpty()
            if (r.isSuccessful && type.startsWith("image/")) r.body.bytes() to type else null
        }
    } catch (e: IOException) {
        if (sameServer(url)) throw ApiException.Offline() else null
    }

    fun sameServer(url: HttpUrl): Boolean {
        val base = baseUrl.toHttpUrlOrNull() ?: return false
        return url.host.equals(base.host, true) && url.port == base.port
    }

    private suspend fun <T> all(path: String, item: KSerializer<T>, paced: Boolean): List<T> {
        val out = ArrayList<T>()
        var offset = 0
        while (true) {
            val answer = get("$path?count=500&offset=$offset&sort=+id", ListAnswer.serializer(item), paced)
            out += answer.data
            offset += answer.data.size
            if (answer.data.isEmpty() || offset >= answer.total) return out
        }
    }

    private suspend fun <T> get(path: String, serializer: KSerializer<T>, paced: Boolean = false): T =
        decode(execute(request(path).get(), paced), serializer)

    private suspend fun <T> send(method: String, path: String, body: JsonObject, serializer: KSerializer<T>): T =
        decode(execute(request(path).method(method, body.toString().toRequestBody(jsonType))), serializer)

    private suspend fun delete(path: String) {
        execute(request(path).delete())
    }

    private fun request(path: String): Request.Builder {
        val url = "$baseUrl/api/$path".toHttpUrlOrNull() ?: throw ApiException.NotBookStack()
        return Request.Builder().url(url)
            .header("Authorization", "Token $tokenId:$tokenSecret")
            .header("Accept", "application/json")
    }

    private fun <T> decode(text: String, serializer: KSerializer<T>): T = try {
        AppJson.decodeFromString(serializer, text.ifEmpty { "{}" })
    } catch (e: IllegalArgumentException) {
        throw ApiException.NotBookStack()
    }

    /**
     * BookStack allows 180 API calls a minute by default; background work keeps to about two a
     * second so the user's own taps never hit the limit. A 429 waits and tries again.
     */
    private suspend fun execute(builder: Request.Builder, paced: Boolean = false): String {
        var attempt = 0
        while (true) {
            if (paced) pace.withLock {
                val wait = lastPaced + PACE_MS - System.currentTimeMillis()
                if (wait > 0) delay(wait)
                lastPaced = System.currentTimeMillis()
            }
            try {
                return executeOnce(builder.build())
            } catch (e: ApiException.RateLimited) {
                if (!paced || attempt++ >= 5) throw e
                delay(e.retryAfter.coerceIn(1, 90) * 1000L)
            }
        }
    }

    private suspend fun executeOnce(request: Request): String = withContext(Dispatchers.IO) {
        val response = try {
            http.newCall(request).await()
        } catch (e: IOException) {
            throw ApiException.Offline()
        }
        response.use { r ->
            val text = try {
                r.body.string()
            } catch (e: IOException) {
                throw ApiException.Offline()
            }
            val message = runCatching { AppJson.decodeFromString(ErrorAnswer.serializer(), text).error?.message }.getOrNull().orEmpty()
            when {
                r.isSuccessful -> {
                    if (r.header("Content-Type")?.contains("json") != true && text.isNotEmpty()) throw ApiException.NotBookStack()
                    text
                }
                r.code == 401 -> throw ApiException.Unauthorized()
                r.code == 403 && message.contains("API", ignoreCase = true) -> throw ApiException.NoApiPermission()
                r.code == 403 -> throw ApiException.Forbidden(message)
                r.code == 404 && message.isEmpty() && !text.trimStart().startsWith("{") -> throw ApiException.NotBookStack()
                r.code == 404 -> throw ApiException.NotFound()
                r.code == 429 -> throw ApiException.RateLimited(r.header("Retry-After")?.toIntOrNull() ?: 60)
                r.code in 500..599 || r.code == 408 -> throw ApiException.Offline()
                else -> throw ApiException.Failed(r.code, message)
            }
        }
    }

    private fun query(vararg pairs: Pair<String, String>): String {
        val b = HttpUrl.Builder().scheme("https").host("x")
        pairs.forEach { (k, v) -> b.addQueryParameter(k, v) }
        return b.build().encodedQuery.orEmpty()
    }

    companion object {
        private const val PACE_MS = 450L

        fun tagsJson(tags: List<TagDto>): JsonArray = JsonArray(tags.map { buildJsonObject { put("name", JsonPrimitive(it.name)); put("value", JsonPrimitive(it.value)) } })
    }
}

/** For building request bodies: only fields that are set. */
fun body(vararg fields: Pair<String, Any?>): JsonObject = JsonObject(
    fields.mapNotNull { (k, v) ->
        val e: JsonElement = when (v) {
            null -> return@mapNotNull null
            is JsonElement -> v
            is String -> JsonPrimitive(v)
            is Number -> JsonPrimitive(v)
            is Boolean -> JsonPrimitive(v)
            else -> JsonPrimitive(v.toString())
        }
        k to e
    }.toMap(),
)

