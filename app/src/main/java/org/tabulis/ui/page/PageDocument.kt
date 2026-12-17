package org.tabulis.ui.page

import android.content.Context
import org.tabulis.data.AttachmentItem
import org.tabulis.data.CommentNode
import org.tabulis.data.Page
import org.tabulis.data.PageSummary
import org.tabulis.data.Palette
import org.tabulis.data.userName
import org.tabulis.i18n.Strings
import org.tabulis.logic.Html
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** The HTML document the reader shows: BookStack's page styles, the content, and what sits around it on the web. */
object PageDocument {
    private var css: String? = null

    private fun css(context: Context): String = css ?: run {
        val a = context.assets
        (a.open("page/bookstack.css").bufferedReader().use { it.readText() } + "\n" + a.open("page/tabulis.css").bufferedReader().use { it.readText() }).also { css = it }
    }

    fun build(
        context: Context,
        page: Page,
        palette: Palette,
        onPrimary: Long,
        dark: Boolean,
        s: Strings,
        attachments: List<AttachmentItem>,
        neighbours: Pair<PageSummary?, PageSummary?>,
    ): String {
        val vars = ":root{--color-primary:${hex(palette.primary)};--color-link:${hex(palette.link)};--color-page:${hex(palette.page)};" +
            "--color-chapter:${hex(palette.chapter)};--color-book:${hex(palette.book)};--color-bookshelf:${hex(palette.shelf)};--tb-on-primary:${hex(onPrimary)}}"
        val b = StringBuilder()
        b.append("<!DOCTYPE html><html class=\"").append(if (dark) "dark-mode" else "").append("\" dir=\"").append(if (s.rtl) "rtl" else "ltr").append("\"><head>")
        b.append("<meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
        b.append("<style>").append(css(context)).append(vars).append("</style></head><body>")

        b.append("<main class=\"tb-card\">")
        if (page.local) b.append("<div class=\"tb-pending\">").append(esc(s["app.not_synced_yet"])).append("</div>")
        if (page.tags.isNotEmpty()) {
            b.append("<div class=\"tb-tags\">")
            for (t in page.tags) {
                b.append("<span class=\"tb-tag\"><span>").append(esc(t.name)).append("</span>")
                if (t.value.isNotBlank()) b.append("<span class=\"tb-tag-value\">").append(esc(t.value)).append("</span>")
                b.append("</span>")
            }
            b.append("</div>")
        }
        b.append("<h1 class=\"tb-title\" dir=\"auto\">").append(esc(page.name)).append("</h1>")
        b.append("<div class=\"page-content\" dir=\"auto\">").append(Html.forReader(page.html.orEmpty())).append("</div></main>")

        if (attachments.isNotEmpty()) {
            b.append("<section class=\"tb-card\"><h2 class=\"tb-section-title\">").append(esc(s["entities.pages_attachments"])).append("</h2><ul class=\"tb-list\">")
            for (a in attachments) {
                b.append("<li><a href=\"tabulis://attachment/").append(a.id).append("\">").append(esc(a.name))
                if (a.extension.isNotBlank() && !a.name.endsWith(".${a.extension}", true)) b.append(" <small>.").append(esc(a.extension)).append("</small>")
                b.append("</a></li>")
            }
            b.append("</ul></section>")
        }

        val (prev, next) = neighbours
        if (prev != null || next != null) {
            b.append("<nav class=\"tb-prevnext\">")
            if (prev != null) b.append("<a href=\"tabulis://page/").append(prev.id).append("\"><small>").append(esc(s["common.previous"])).append("</small>").append(esc(prev.name)).append("</a>")
            else b.append("<span style=\"flex:1\"></span>")
            if (next != null) b.append("<a class=\"tb-next\" href=\"tabulis://page/").append(next.id).append("\"><small>").append(esc(s["common.next"])).append("</small>").append(esc(next.name)).append("</a>")
            else b.append("<span style=\"flex:1\"></span>")
            b.append("</nav>")
        }

        val updated = date(page.updatedAt, s)
        if (updated != null) {
            b.append("<div class=\"tb-meta\">")
            b.append(esc(if (page.updatedBy != null) s.f("entities.meta_updated_name", "timeLength" to updated, "user" to page.updatedBy) else s.f("entities.meta_updated", "timeLength" to updated)))
            if (page.revisionCount > 0) b.append("<br>").append(esc(s.f("entities.meta_revision", "revisionCount" to page.revisionCount)))
            b.append("</div>")
        }

        val comments = page.comments
        if (comments != null && !page.local && page.id > 0) {
            b.append("<section class=\"tb-card\"><h2 class=\"tb-section-title\">").append(esc(s["entities.comments"])).append("</h2>")
            if (comments.active.isEmpty()) b.append("<p class=\"tb-meta\" style=\"padding:0\">").append(esc(s["entities.comment_none"])).append("</p>")
            for (node in comments.active) comment(b, node, s, 0)
            b.append("<a class=\"tb-button\" href=\"tabulis://comment\">").append(esc(s["entities.comment_add"])).append("</a></section>")
        }
        b.append("</body></html>")
        return b.toString()
    }

    /** The editor's preview: the same styles around rendered Markdown. */
    fun preview(context: Context, html: String, palette: Palette, onPrimary: Long, dark: Boolean, s: Strings): String =
        "<!DOCTYPE html><html class=\"${if (dark) "dark-mode" else ""}\" dir=\"${if (s.rtl) "rtl" else "ltr"}\"><head><meta charset=\"utf-8\">" +
            "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><style>${css(context)}" +
            ":root{--color-primary:${hex(palette.primary)};--color-link:${hex(palette.link)};--tb-on-primary:${hex(onPrimary)}}" +
            "body{padding:0;background:transparent}html,html.dark-mode,html.dark-mode body{background:transparent}</style></head>" +
            "<body><div class=\"page-content\" dir=\"auto\" style=\"padding:12px 16px\">${Html.forReader(html)}</div></body></html>"

    /** The rich text editor: the page styles, the content as an editable block, editor.js. */
    fun editor(context: Context, html: String, palette: Palette, onPrimary: Long, dark: Boolean, s: Strings): String {
        val js = context.assets.open("editor/editor.js").bufferedReader().use { it.readText() }
        return "<!DOCTYPE html><html class=\"${if (dark) "dark-mode" else ""}\" dir=\"${if (s.rtl) "rtl" else "ltr"}\"><head><meta charset=\"utf-8\">" +
            "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><style>${css(context)}" +
            ":root{--color-primary:${hex(palette.primary)};--color-link:${hex(palette.link)};--tb-on-primary:${hex(onPrimary)}}" +
            "body{padding:0;background:transparent}html,html.dark-mode,html.dark-mode body{background:transparent}" +
            "#editor{outline:none;min-height:70vh;padding:12px 16px 48px;caret-color:var(--color-primary)}</style></head>" +
            "<body><div id=\"editor\" class=\"page-content\" dir=\"auto\" contenteditable=\"true\">${html.ifBlank { "<p><br></p>" }}</div><script>$js</script></body></html>"
    }

    private fun comment(b: StringBuilder, node: CommentNode, s: Strings, depth: Int) {
        val c = node.comment
        b.append("<div class=\"tb-comment").append(if (depth > 0) " tb-reply" else "").append("\"><div class=\"tb-comment-head\"><strong>")
            .append(esc(c.createdBy.userName() ?: s["common.deleted_user"])).append("</strong> ").append(esc(date(c.createdAt, s).orEmpty())).append("</div>")
        b.append("<div dir=\"auto\">").append(Html.forReader(c.html)).append("</div>")
        b.append("<a class=\"tb-small-link\" href=\"tabulis://reply/").append(c.localId).append("\" aria-label=\"").append(esc(s["common.reply"] + ": " + (c.createdBy.userName() ?: ""))).append("\">").append(esc(s["common.reply"])).append("</a>")
        b.append("</div>")
        for (child in node.children) comment(b, child, s, depth + 1)
    }

    fun date(iso: String, s: Strings): String? = runCatching {
        val locale = Locale.forLanguageTag(s.code.replace('_', '-').replace("-informal", ""))
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale).format(Instant.parse(iso).atZone(ZoneId.systemDefault()))
    }.getOrNull()

    private fun hex(argb: Long) = "#%06x".format(argb and 0xFFFFFF)

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
