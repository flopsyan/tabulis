package org.tabulis.logic

/** The Markdown toolbar as pure text edits, like BookStack's markdown editor actions. */
object MdEdit {
    data class Edit(val text: String, val start: Int, val end: Int)

    /** `**bold**` around the selection, or around a placeholder that stays selected. */
    fun wrap(e: Edit, before: String, after: String, placeholder: String): Edit {
        val sel = e.text.substring(e.start, e.end)
        // Already wrapped: unwrap.
        if (e.start >= before.length && e.end + after.length <= e.text.length &&
            e.text.substring(e.start - before.length, e.start) == before && e.text.substring(e.end, e.end + after.length) == after
        ) {
            val t = e.text.substring(0, e.start - before.length) + sel + e.text.substring(e.end + after.length)
            return Edit(t, e.start - before.length, e.end - before.length)
        }
        val inner = sel.ifEmpty { placeholder }
        val t = e.text.substring(0, e.start) + before + inner + after + e.text.substring(e.end)
        return Edit(t, e.start + before.length, e.start + before.length + inner.length)
    }

    private fun lineStart(text: String, i: Int) = text.lastIndexOf('\n', (i - 1).coerceAtLeast(-1)).let { if (i == 0) 0 else it + 1 }
    private fun lineEnd(text: String, i: Int) = text.indexOf('\n', i).let { if (it < 0) text.length else it }

    /** Toggles [prefix] ("- ", "1. ", "> ") on every line the selection touches. */
    fun linePrefix(e: Edit, prefix: String): Edit {
        val ls = lineStart(e.text, e.start)
        val le = lineEnd(e.text, e.end)
        val lines = e.text.substring(ls, le).split("\n")
        val numbered = prefix == "1. "
        val all = lines.all { if (numbered) Regex("""^\d+\. """).containsMatchIn(it) else it.startsWith(prefix) }
        val out = lines.mapIndexed { i, l ->
            when {
                all && numbered -> l.replaceFirst(Regex("""^\d+\. """), "")
                all -> l.removePrefix(prefix)
                numbered -> "${i + 1}. " + l
                else -> prefix + l
            }
        }.joinToString("\n")
        val t = e.text.substring(0, ls) + out + e.text.substring(le)
        val delta = out.length - (le - ls)
        return Edit(t, if (lines.size == 1) (e.start + delta).coerceIn(ls, ls + out.length) else ls, if (lines.size == 1) (e.end + delta).coerceIn(ls, ls + out.length) else ls + out.length)
    }

    /** No heading, then ##, ###, ####, and back: BookStack's large, medium, small and tiny header. */
    fun cycleHeading(e: Edit): Edit {
        val ls = lineStart(e.text, e.start)
        val le = lineEnd(e.text, e.start)
        val line = e.text.substring(ls, le)
        val level = Regex("""^(#{1,6}) """).find(line)?.groupValues?.get(1)?.length ?: 0
        val body = line.replaceFirst(Regex("""^#{1,6} """), "")
        val next = when (level) {
            0 -> "## "
            2 -> "### "
            3 -> "#### "
            else -> ""
        }
        val newLine = next + body
        val t = e.text.substring(0, ls) + newLine + e.text.substring(le)
        val caret = (ls + newLine.length).coerceAtMost(t.length)
        return Edit(t, caret, caret)
    }

    /** A block on its own lines (code block, table, rule), with a blank line before and after. */
    fun block(e: Edit, block: String, selectFrom: Int = -1, selectTo: Int = -1): Edit {
        val before = e.text.substring(0, e.start)
        val after = e.text.substring(e.end)
        val pre = when {
            before.isEmpty() || before.endsWith("\n\n") -> ""
            before.endsWith("\n") -> "\n"
            else -> "\n\n"
        }
        val post = when {
            after.startsWith("\n\n") -> ""
            after.startsWith("\n") -> "\n"
            after.isEmpty() -> "\n"
            else -> "\n\n"
        }
        val t = before + pre + block + post + after
        val base = before.length + pre.length
        return if (selectFrom >= 0) Edit(t, base + selectFrom, base + selectTo) else Edit(t, base + block.length, base + block.length)
    }

    fun codeBlock(e: Edit): Edit {
        val sel = e.text.substring(e.start, e.end)
        val block = "```\n$sel\n```"
        return block(e, block, 4, 4 + sel.length)
    }

    fun table(e: Edit, header1: String, header2: String): Edit =
        block(e, "| $header1 | $header2 |\n|---|---|\n|  |  |", 2, 2 + header1.length)

    private val calloutTypes = listOf("info", "success", "warning", "danger")

    /** Wraps the paragraph in BookStack's callout; each tap moves on to the next type, then removes it. */
    fun cycleCallout(e: Edit): Edit {
        val ls = paragraphStart(e.text, e.start)
        val le = paragraphEnd(e.text, e.end)
        val para = e.text.substring(ls, le)
        val m = Regex("""^<p class="callout (\w+)">([\s\S]*)</p>$""").find(para)
        val replacement = if (m == null) {
            "<p class=\"callout info\">$para</p>"
        } else {
            val i = calloutTypes.indexOf(m.groupValues[1])
            if (i < 0 || i == calloutTypes.size - 1) m.groupValues[2] else "<p class=\"callout ${calloutTypes[i + 1]}\">${m.groupValues[2]}</p>"
        }
        val t = e.text.substring(0, ls) + replacement + e.text.substring(le)
        val caret = ls + replacement.length - if (replacement.endsWith("</p>")) 4 else 0
        return Edit(t, caret, caret)
    }

    private fun paragraphStart(text: String, i: Int): Int {
        val idx = text.lastIndexOf("\n\n", (i - 1).coerceAtLeast(0))
        return if (idx < 0 || i == 0) 0 else idx + 2
    }

    private fun paragraphEnd(text: String, i: Int): Int {
        val idx = text.indexOf("\n\n", i)
        return if (idx < 0) text.length else idx
    }

    fun insert(e: Edit, s: String): Edit {
        val t = e.text.substring(0, e.start) + s + e.text.substring(e.end)
        return Edit(t, e.start + s.length, e.start + s.length)
    }
}
