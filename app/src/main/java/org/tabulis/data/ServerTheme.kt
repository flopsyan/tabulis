package org.tabulis.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** The colours an admin sets under Customization; ARGB. */
@Serializable
data class Palette(
    val primary: Long,
    val link: Long,
    val shelf: Long,
    val book: Long,
    val chapter: Long,
    val page: Long,
    val draft: Long,
)

@Serializable
data class ServerColors(
    val light: Palette = DEFAULT_LIGHT,
    val dark: Palette = DEFAULT_DARK,
) {
    companion object {
        // app/Config/setting-defaults.php
        val DEFAULT_LIGHT = Palette(0xFF206EA7, 0xFF206EA7, 0xFFA94747, 0xFF077B70, 0xFFAF4D0D, 0xFF206EA7, 0xFF7E50B1)
        val DEFAULT_DARK = Palette(0xFF195785, 0xFF429FE3, 0xFFFF5454, 0xFF389F60, 0xFFEE7A2D, 0xFF429FE3, 0xFFA66CE8)
    }
}

/**
 * The API does not expose the theme. Every web page, the login page included, carries it as CSS
 * variables in an inline style; when the login page is not BookStack's (auto login to an SSO), a
 * missing page is, and the public manifest still has the main colour.
 */
object ServerTheme {
    /** Null when the server did not answer at all, so stored colours survive a start without network. */
    suspend fun fetch(http: OkHttpClient, baseUrl: String): ServerColors? = withContext(Dispatchers.IO) {
        var answered = false
        for (path in listOf("/login", "/tabulis-theme-probe")) {
            val html = text(http, baseUrl + path) ?: continue
            answered = true
            parse(html)?.let { return@withContext it }
        }
        val manifestText = text(http, "$baseUrl/manifest.json")
        if (manifestText == null && !answered) return@withContext null
        val manifest = manifestText?.let { runCatching { AppJson.decodeFromString(Manifest.serializer(), it) }.getOrNull() }
        val primary = manifest?.themeColor?.let(::parseColor)
        if (primary != null) ServerColors(light = ServerColors.DEFAULT_LIGHT.copy(primary = primary)) else ServerColors()
    }

    private fun text(http: OkHttpClient, url: String): String? {
        val target = url.toHttpUrlOrNull() ?: return null
        return try {
            http.newCall(Request.Builder().url(target).build()).execute().use { r ->
                // A redirect to another host (Keycloak, Authentik, ...) is not BookStack's page.
                if (r.request.url.host != target.host) null else r.body.string()
            }
        } catch (e: IOException) {
            null
        }
    }

    fun parse(html: String): ServerColors? {
        val light = block(html, Regex(""":root\s*\{([^}]*--color-primary[^}]*)\}""")) ?: return null
        val dark = block(html, Regex(""":root\.dark-mode\s*\{([^}]*--color-primary[^}]*)\}"""))
        return ServerColors(palette(light, ServerColors.DEFAULT_LIGHT), dark?.let { palette(it, ServerColors.DEFAULT_DARK) } ?: ServerColors.DEFAULT_DARK)
    }

    private fun block(html: String, regex: Regex): Map<String, String>? {
        val body = regex.find(html)?.groupValues?.get(1) ?: return null
        return Regex("""--color-([a-z-]+)\s*:\s*([^;]+);""").findAll(body).associate { it.groupValues[1] to it.groupValues[2].trim() }
    }

    private fun palette(vars: Map<String, String>, fallback: Palette): Palette {
        fun c(name: String, default: Long) = vars[name]?.let(::parseColor) ?: default
        return Palette(
            primary = c("primary", fallback.primary),
            link = c("link", fallback.link),
            shelf = c("bookshelf", fallback.shelf),
            book = c("book", fallback.book),
            chapter = c("chapter", fallback.chapter),
            page = c("page", fallback.page),
            draft = c("page-draft", fallback.draft),
        )
    }

    /** `#rgb`, `#rrggbb`, `#rrggbbaa` or `rgb(a)(...)`. */
    fun parseColor(value: String): Long? {
        val v = value.trim().lowercase()
        if (v.startsWith("#")) {
            val hex = v.drop(1)
            return when (hex.length) {
                3 -> hex.map { "$it$it" }.joinToString("").toLongOrNull(16)?.let { 0xFF000000 or it }
                6 -> hex.toLongOrNull(16)?.let { 0xFF000000 or it }
                8 -> hex.toLongOrNull(16)?.let { ((it and 0xFF) shl 24) or (it shr 8) }
                else -> null
            }
        }
        val m = Regex("""rgba?\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*(?:,\s*([\d.]+)\s*)?\)""").find(v) ?: return null
        val (r, g, b) = m.destructured
        val a = m.groupValues[4].toDoubleOrNull()?.let { (it * 255).toInt().coerceIn(0, 255) } ?: 255
        return (a.toLong() shl 24) or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
    }
}
