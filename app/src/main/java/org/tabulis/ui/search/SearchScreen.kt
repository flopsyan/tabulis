package org.tabulis.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jsoup.parser.Parser
import org.tabulis.data.ApiException
import org.tabulis.data.SearchResult
import org.tabulis.i18n.LocalStrings
import org.tabulis.ui.BookRoute
import org.tabulis.ui.ChapterRoute
import org.tabulis.ui.LocalNav
import org.tabulis.ui.PageRoute
import org.tabulis.ui.Screen
import org.tabulis.ui.ShelfRoute
import org.tabulis.ui.browse.CardRow
import org.tabulis.ui.components.BsIcon
import org.tabulis.ui.components.EmptyText
import org.tabulis.ui.components.Field
import org.tabulis.ui.components.Spinner
import org.tabulis.ui.components.entityIcon
import org.tabulis.ui.theme.LocalBs

/** BookStack's search when the server answers (its syntax works too), the offline copy when not. */
@Composable
fun SearchScreen(initial: String, bookId: Long) {
    val nav = LocalNav.current
    val s = LocalStrings.current
    val bs = LocalBs.current
    val wiki = nav.wiki
    var query by rememberSaveable { mutableStateOf(initial) }
    var results by remember { mutableStateOf<List<SearchResult>?>(null) }
    var offline by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val bookName = remember(bookId) { if (bookId > 0) wiki.bookName(bookId) else null }

    LaunchedEffect(query) {
        val q = query.trim()
        if (q.isEmpty()) {
            results = null
            return@LaunchedEffect
        }
        delay(300)
        busy = true
        val local = withContext(Dispatchers.IO) { wiki.searchLocal(q).filter { bookId <= 0 || it.type != "bookshelf" } }
        results = if (bookId > 0) local.filter { it.type != "book" } else local
        try {
            val answer = if (bookId > 0) wiki.api.searchBook(bookId, q, 1) else wiki.api.search(q, 1)
            results = answer.data.map { h ->
                SearchResult(h.type, h.id, h.name, h.preview?.content.orEmpty(), h.book?.name, h.chapter?.name, h.tags)
            }
            offline = false
        } catch (e: ApiException) {
            // The offline results stay, and say so.
            offline = true
        }
        busy = false
    }
    LaunchedEffect(Unit) { if (initial.isEmpty()) runCatching { focus.requestFocus() } }

    Screen(title = s["common.search"], subtitle = bookName) {
        LazyColumn {
            item {
                Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                    Field(
                        query, { query = it }, "",
                        Modifier.widthIn(max = 840.dp).fillMaxWidth().focusRequester(focus),
                        placeholder = if (bookName != null) s["entities.books_search_this"] else s["common.search"],
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                        trailing = { if (busy) Spinner(Modifier.padding(end = 10.dp), size = 20.dp) },
                    )
                }
            }
            val list = results
            if (list != null) {
                if (offline && query.isNotBlank()) item { Text(s["app.offline_search"], Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = bs.muted, fontSize = 13.sp) }
                if (list.isEmpty() && !busy) item { EmptyText(s["entities.search_no_pages"]) }
                itemsIndexed(list, key = { _, r -> r.type + r.id }) { i, r ->
                    CardRow(i, list.size) {
                        ResultRow(r) {
                            when (r.type) {
                                "page" -> nav.go(PageRoute(r.id))
                                "chapter" -> nav.go(ChapterRoute(r.id))
                                "book" -> nav.go(BookRoute(r.id))
                                "bookshelf" -> nav.go(ShelfRoute(r.id))
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(48.dp)) }
        }
    }
}

@Composable
private fun ResultRow(r: SearchResult, onClick: () -> Unit) {
    val bs = LocalBs.current
    val color = bs.entity(r.type)
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp),
    ) {
        BsIcon(entityIcon(r.type), color, Modifier.padding(top = 2.dp), size = 22.dp)
        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
            Text(r.name, color = color, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            val where = listOfNotNull(r.bookName, r.chapterName).joinToString(" / ")
            if (where.isNotBlank()) Text(where, color = bs.muted, fontSize = 13.sp)
            if (r.previewHtml.isNotBlank()) Text(highlighted(r.previewHtml, bs.heading), color = bs.text, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 3)
        }
    }
}

/** BookStack's preview marks hits with <strong>; everything else is plain text. */
fun highlighted(html: String, strong: Color): AnnotatedString = buildAnnotatedString {
    var rest = html.replace("\n", " ")
    while (rest.isNotEmpty()) {
        val open = rest.indexOf("<strong>")
        if (open < 0) {
            append(plain(rest))
            break
        }
        append(plain(rest.substring(0, open)))
        val close = rest.indexOf("</strong>", open).let { if (it < 0) rest.length else it }
        pushStyle(SpanStyle(fontWeight = FontWeight.Bold, color = strong))
        append(plain(rest.substring(open + 8, close)))
        pop()
        rest = if (close + 9 <= rest.length) rest.substring(close + 9) else ""
    }
}

private fun plain(s: String) = Parser.unescapeEntities(s.replace(Regex("<[^>]+>"), ""), false)
