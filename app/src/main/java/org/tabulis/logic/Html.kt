package org.tabulis.logic

import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.ext.task.list.items.TaskListItemsExtension
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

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

    /**
     * Page HTML for the reader. BookStack filters scripts when it renders, but the API hands out
     * what was stored, so anything that runs code goes here.
     */
    fun forReader(html: String): String {
        val doc = Jsoup.parseBodyFragment(html)
        doc.select("script, object, embed, base, meta, link, form, applet").remove()
        for (el in doc.getAllElements()) {
            for (attr in el.attributes().asList()) {
                val key = attr.key.lowercase()
                val value = attr.value.trim().lowercase()
                if (key.startsWith("on")) el.removeAttr(attr.key)
                else if ((key == "href" || key == "src" || key == "action" || key == "formaction") && value.startsWith("javascript:")) el.removeAttr(attr.key)
            }
        }
        doc.select("iframe").forEach { f ->
            val src = f.attr("src")
            if (!src.startsWith("https://") && !src.startsWith("http://")) f.remove() else f.attr("sandbox", "allow-scripts allow-same-origin allow-popups")
        }
        doc.select("input").forEach { it.attr("disabled", "disabled") }
        return doc.body().html()
    }

    /** Page HTML for the rich text editor: nothing that runs code, everything else as stored. */
    fun forEditor(html: String): String {
        val doc = Jsoup.parseBodyFragment(html)
        doc.select("script").remove()
        for (el in doc.getAllElements()) {
            for (attr in el.attributes().asList()) {
                if (attr.key.lowercase().startsWith("on") || attr.value.trim().lowercase().startsWith("javascript:")) el.removeAttr(attr.key)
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
}
