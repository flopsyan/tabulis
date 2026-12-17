package org.tabulis.logic

import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.ext.task.list.items.TaskListItemsExtension
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.safety.Safelist

object Html {
    private val extensions = listOf(TablesExtension.create(), StrikethroughExtension.create(), TaskListItemsExtension.create())
    private val parser = Parser.builder().extensions(extensions).build()
    // BookStack's Markdown allows HTML (callouts are <p class="callout">), so the preview does too.
    private val renderer = HtmlRenderer.builder().extensions(extensions).build()

    /** The local stand-in for BookStack's own rendering until the server answers with its HTML. */
    fun markdown(md: String): String = renderer.render(parser.parse(md))

    fun plainText(html: String): String = Jsoup.parse(html).text()

    /** Absolute image URLs in page HTML, for the offline copy. */
    fun imageUrls(html: String, baseUrl: String): List<String> =
        Jsoup.parse(html, "$baseUrl/").select("img[src]").map { it.absUrl("src") }.filter { it.startsWith("http") }.distinct()

    /** What a wiki page may contain in the reader; anything else (scripts, handlers, odd URL schemes) is dropped. */
    private val readerSafelist: Safelist = Safelist.relaxed()
        .addTags("details", "summary", "hr", "s", "del", "ins", "mark", "figure", "figcaption", "section", "iframe", "video", "audio", "source", "input", "label", "abbr", "kbd", "samp", "var")
        .addAttributes(":all", "class", "id", "style", "dir", "lang", "title", "align")
        .addAttributes("a", "target", "rel", "name", "data-mention-user-id")
        .addAttributes("div", "drawio-diagram")
        .addAttributes("img", "loading")
        .addAttributes("iframe", "src", "width", "height", "allow", "allowfullscreen", "frameborder")
        .addAttributes("video", "src", "controls", "poster", "width", "height")
        .addAttributes("audio", "src", "controls")
        .addAttributes("source", "src", "type")
        .addAttributes("input", "type", "checked", "disabled")
        .addAttributes("details", "open")
        .addProtocols("img", "src", "http", "https", "data", "tabulis-image")
        .addProtocols("iframe", "src", "http", "https")
        .addProtocols("video", "src", "http", "https")
        .addProtocols("audio", "src", "http", "https")
        .addProtocols("source", "src", "http", "https")
        .preserveRelativeLinks(true)

    /**
     * Page HTML for the reader. BookStack filters scripts when it renders, but the API hands out
     * what was stored, so it goes through an allow list here.
     */
    fun forReader(html: String, baseUri: String = "https://wiki.invalid/"): String {
        val clean = Jsoup.clean(html, baseUri, readerSafelist, Document.OutputSettings().prettyPrint(false))
        val doc = Jsoup.parseBodyFragment(clean)
        doc.select("iframe").forEach { it.attr("sandbox", "allow-scripts allow-same-origin allow-popups") }
        doc.select("input").forEach { it.attr("disabled", "disabled") }
        doc.outputSettings().prettyPrint(false)
        return doc.body().html()
    }

    /** Page HTML for the rich text editor: nothing that runs code, everything else as stored. */
    fun forEditor(html: String): String {
        val doc = Jsoup.parseBodyFragment(html)
        doc.select("script, base").remove()
        for (el in doc.getAllElements()) {
            for (attr in el.attributes().asList()) {
                // srcdoc would run its own document next to the editor's bridge.
                val key = attr.key.lowercase()
                if (key.startsWith("on") || key == "srcdoc" || attr.value.trim().lowercase().replace(Regex("\\s"), "").startsWith("javascript:")) el.removeAttr(attr.key)
            }
        }
        doc.outputSettings().prettyPrint(false)
        return doc.body().html()
    }

    /** The page's headings for the contents sheet: id, level, text. */
    fun headings(html: String): List<Triple<String, Int, String>> =
        Jsoup.parseBodyFragment(html).select("h1[id], h2[id], h3[id], h4[id], h5[id], h6[id]").map {
            Triple(it.id(), it.tagName().substring(1).toInt(), it.text())
        }.filter { it.third.isNotBlank() }

    fun parse(html: String): Document = Jsoup.parseBodyFragment(html)

    /** One top-level block per line, so the line merge sees blocks even where the editor put none apart. */
    fun blockLines(html: String): String {
        val doc = Jsoup.parseBodyFragment(html)
        doc.outputSettings().prettyPrint(false)
        return doc.body().childNodes()
            .filter { !(it is org.jsoup.nodes.TextNode && it.isBlank) }
            .joinToString("\n") { it.outerHtml() }
    }
}
