package org.tabulis.ui.browse

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.tabulis.R
import org.tabulis.i18n.LocalStrings
import org.tabulis.ui.BookRoute
import org.tabulis.ui.EntityFormRoute
import org.tabulis.ui.LocalNav
import org.tabulis.ui.PageRoute
import org.tabulis.ui.Screen
import org.tabulis.ui.SearchRoute
import org.tabulis.ui.ShelfRoute
import org.tabulis.ui.components.EmptyText
import org.tabulis.ui.components.EntityRow
import org.tabulis.ui.components.IconBtn
import org.tabulis.ui.components.SectionTitle
import org.tabulis.ui.rememberWiki
import org.tabulis.ui.theme.LocalBs

/** Like BookStack's dashboard: recently updated pages, then all books. */
@Composable
fun HomeScreen() {
    val nav = LocalNav.current
    val s = LocalStrings.current
    val bs = LocalBs.current
    val status by nav.wiki.status.collectAsStateWithLifecycle()
    val books = rememberWiki { books() }
    val recent = rememberWiki { recentPages(6).map { it to bookName(it.bookId) } }
    val hasData = rememberWiki { hasData() }
    Screen(
        title = nav.wiki.account.name.ifBlank { "BookStack" },
        top = true,
        actions = { IconBtn(R.drawable.bs_search, s["common.search"], bs.onPrimary) { nav.go(SearchRoute()) } },
        fab = s["entities.books_create"] to { nav.go(EntityFormRoute("book")) },
    ) {
        if (books == null || hasData == false && status.running) {
            FirstLoad(if (status.total > 0) s.f("app.syncing_pages", "done" to status.done, "total" to status.total) else s["app.loading"])
            return@Screen
        }
        Refreshable {
            LazyColumn(Modifier) {
                if (!recent.isNullOrEmpty()) {
                    item { SectionTitle(s["entities.recently_updated_pages"]) }
                    itemsIndexed(recent, key = { _, it -> "r" + it.first.id }) { i, (p, book) ->
                        CardRow(i, recent.size) { EntityRow("page", p.name, meta = book, pending = p.local) { nav.go(PageRoute(p.id)) } }
                    }
                }
                item { SectionTitle(s["entities.books"]) }
                // Nothing stored yet and the first sync failed: that is not an empty wiki.
                if (books.isEmpty()) item { EmptyText(if (hasData == false) s["app.needs_connection"] else s["entities.books_empty"]) }
                itemsIndexed(books, key = { _, it -> "b" + it.id }) { i, b ->
                    CardRow(i, books.size) { EntityRow("book", b.name, b.description) { nav.go(BookRoute(b.id)) } }
                }
                item { Spacer(Modifier.height(96.dp)) }
            }
        }
    }
}

@Composable
fun ShelvesScreen() {
    val nav = LocalNav.current
    val s = LocalStrings.current
    val bs = LocalBs.current
    val shelves = rememberWiki { shelves() }
    Screen(
        title = s["entities.shelves"],
        top = true,
        actions = { IconBtn(R.drawable.bs_search, s["common.search"], bs.onPrimary) { nav.go(SearchRoute()) } },
        fab = s["entities.shelves_create"] to { nav.go(EntityFormRoute("bookshelf")) },
    ) {
        if (shelves == null) return@Screen
        Refreshable {
            LazyColumn {
                item { Spacer(Modifier.height(12.dp)) }
                if (shelves.isEmpty()) item { EmptyText(s["entities.shelves_empty"]) }
                itemsIndexed(shelves, key = { _, it -> it.id }) { i, sh ->
                    CardRow(i, shelves.size) { EntityRow("bookshelf", sh.name, sh.description) { nav.go(ShelfRoute(sh.id)) } }
                }
                item { Spacer(Modifier.height(96.dp)) }
            }
        }
    }
}
