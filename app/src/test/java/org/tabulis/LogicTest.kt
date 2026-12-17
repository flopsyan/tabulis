package org.tabulis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.tabulis.data.ServerColors
import org.tabulis.data.ServerTheme
import org.tabulis.data.normalizeServer
import org.tabulis.i18n.Strings
import org.tabulis.logic.MdEdit
import org.tabulis.logic.Merge
import java.util.Locale

class LogicTest {
    @Test
    fun mergeTakesChangesFromBothSides() {
        val base = "a\nb\nc\nd"
        val ours = "a\nB\nc\nd"
        val theirs = "a\nb\nc\nd\ne"
        assertEquals("a\nB\nc\nd\ne", Merge.merge(base, ours, theirs))
    }

    @Test
    fun mergeRefusesOverlappingEdits() {
        assertNull(Merge.merge("a\nb\nc", "a\nX\nc", "a\nY\nc"))
    }

    @Test
    fun mergeKeepsIdenticalEdits() {
        assertEquals("a\nX\nc", Merge.merge("a\nb\nc", "a\nX\nc", "a\nX\nc"))
    }

    @Test
    fun mergeWithUnchangedSide() {
        assertEquals("a\nX", Merge.merge("a\nb", "a\nb", "a\nX"))
        assertEquals("a\nX", Merge.merge("a\nb", "a\nX", "a\nb"))
    }

    @Test
    fun wrapAndUnwrap() {
        val wrapped = MdEdit.wrap(MdEdit.Edit("hello world", 6, 11), "**", "**", "bold")
        assertEquals("hello **world**", wrapped.text)
        assertEquals(8, wrapped.start)
        val unwrapped = MdEdit.wrap(wrapped, "**", "**", "bold")
        assertEquals("hello world", unwrapped.text)
    }

    @Test
    fun wrapEmptySelectionUsesPlaceholder() {
        val e = MdEdit.wrap(MdEdit.Edit("x ", 2, 2), "*", "*", "italic")
        assertEquals("x *italic*", e.text)
        assertEquals("italic", e.text.substring(e.start, e.end))
    }

    @Test
    fun linePrefixTogglesEveryLine() {
        val listed = MdEdit.linePrefix(MdEdit.Edit("one\ntwo", 0, 7), "- ")
        assertEquals("- one\n- two", listed.text)
        assertEquals("one\ntwo", MdEdit.linePrefix(MdEdit.Edit(listed.text, 0, listed.text.length), "- ").text)
        assertEquals("1. one\n2. two", MdEdit.linePrefix(MdEdit.Edit("one\ntwo", 0, 7), "1. ").text)
    }

    @Test
    fun headingCycles() {
        var e = MdEdit.Edit("Title", 2, 2)
        e = MdEdit.cycleHeading(e); assertEquals("## Title", e.text)
        e = MdEdit.cycleHeading(e); assertEquals("### Title", e.text)
        e = MdEdit.cycleHeading(e); assertEquals("#### Title", e.text)
        e = MdEdit.cycleHeading(e); assertEquals("Title", e.text)
    }

    @Test
    fun calloutCyclesThroughTypes() {
        var e = MdEdit.Edit("Note", 0, 0)
        e = MdEdit.cycleCallout(e); assertEquals("<p class=\"callout info\">Note</p>", e.text)
        e = MdEdit.cycleCallout(e); assertEquals("<p class=\"callout success\">Note</p>", e.text)
        e = MdEdit.cycleCallout(e); e = MdEdit.cycleCallout(e)
        assertEquals("<p class=\"callout danger\">Note</p>", e.text)
        assertEquals("Note", MdEdit.cycleCallout(e).text)
    }

    @Test
    fun blockGetsBlankLinesAround() {
        assertEquals("a\n\n---\n\nb", MdEdit.block(MdEdit.Edit("ab", 1, 1), "---").text)
    }

    @Test
    fun themeFromLoginPage() {
        val html = """<style>
            :root { --color-primary: #7b1fa2; --color-primary-light: rgba(123,31,162,0.15); --color-link: #7b1fa2; --color-book: #2e7d32; }
            :root.dark-mode { --color-primary: #195785; --color-book: rgba(56, 159, 96, 1); }
        </style>"""
        val c = ServerTheme.parse(html)!!
        assertEquals(0xFF7B1FA2, c.light.primary)
        assertEquals(0xFF2E7D32, c.light.book)
        assertEquals(ServerColors.DEFAULT_LIGHT.shelf, c.light.shelf)
        assertEquals(0xFF389F60, c.dark.book)
        assertNull(ServerTheme.parse("<html>Keycloak</html>"))
    }

    @Test
    fun colourFormats() {
        assertEquals(0xFFAABBCC, ServerTheme.parseColor("#abc"))
        assertEquals(0x80112233, ServerTheme.parseColor("#11223380"))
        assertEquals(0xFF010203, ServerTheme.parseColor("rgb(1, 2, 3)"))
    }

    @Test
    fun serverAddressIsNormalised() {
        assertEquals("https://wiki.example.org", normalizeServer("wiki.example.org/"))
        assertEquals("https://wiki.example.org", normalizeServer("https://wiki.example.org/login"))
        assertEquals("https://example.org/wiki", normalizeServer("https://example.org/wiki/books/linux/page/x"))
        assertEquals("http://192.168.1.5:6875", normalizeServer("http://192.168.1.5:6875"))
        assertNull(normalizeServer("  "))
    }

    @Test
    fun pluralAndPlaceholders() {
        val s = Strings("en", mapOf("x" to ":count page|:count pages", "y" to "{0} none|[1,*] :count items"), emptyMap())
        assertEquals("1 page", s.count("x", 1))
        assertEquals("3 pages", s.count("x", 3))
        assertEquals("5 items", s.count("y", 5))
    }

    @Test
    fun systemLanguageMapsToBookStackCodes() {
        assertEquals("pt_BR", Strings.systemCode(Locale.forLanguageTag("pt-BR")))
        assertEquals("pt", Strings.systemCode(Locale.forLanguageTag("pt-PT")))
        assertEquals("zh_TW", Strings.systemCode(Locale.forLanguageTag("zh-Hant-HK")))
        assertEquals("zh_CN", Strings.systemCode(Locale.forLanguageTag("zh-CN")))
        assertEquals("nb", Strings.systemCode(Locale.forLanguageTag("no")))
        assertEquals("de", Strings.systemCode(Locale.GERMANY))
        assertEquals("ku", Strings.systemCode(Locale.forLanguageTag("ckb")))
        assertEquals("en", Strings.systemCode(Locale.forLanguageTag("sw")))
    }
}
