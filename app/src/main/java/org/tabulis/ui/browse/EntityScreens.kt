package org.tabulis.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.tabulis.LocalApp
import org.tabulis.R
import org.tabulis.data.BookItemNode
import org.tabulis.data.TagDto
import org.tabulis.i18n.LocalStrings
import org.tabulis.logic.Html
import org.tabulis.ui.BookRoute
import org.tabulis.ui.ChapterRoute
import org.tabulis.ui.EditorRoute
import org.tabulis.ui.EntityFormRoute
import org.tabulis.ui.LocalNav
import org.tabulis.ui.PageRoute
import org.tabulis.ui.Screen
import org.tabulis.ui.SearchRoute
import org.tabulis.ui.components.BsIcon
import org.tabulis.ui.components.ConfirmDialog
import org.tabulis.ui.components.EmptyText
import org.tabulis.ui.components.EntityRow
import org.tabulis.ui.components.IconBtn
import org.tabulis.ui.components.Sheet
import org.tabulis.ui.components.SheetRow
import org.tabulis.ui.components.TagChips
import org.tabulis.ui.rememberWiki
import org.tabulis.ui.theme.LocalBs

/** Name, description and tags on top of a shelf, book or chapter, like BookStack's content card. */
private fun LazyListScope.header(type: String, name: String, description: String, tags: List<TagDto>) {
    item(key = "header") {
        val bs = LocalBs.current
        Box(Modifier.fillMaxWidth().padding(top = 12.dp), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.padding(horizontal = 12.dp).widthIn(max = 840.dp).fillMaxWidth().clip(RoundedCornerShape(4.dp)).background(bs.card).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BsIcon(org.tabulis.ui.components.entityIcon(type), bs.entity(type), size = 26.dp)
                    Spacer(Modifier.padding(start = 10.dp))
                    Text(name, color = bs.heading, fontSize = 24.sp, lineHeight = 30.sp, modifier = Modifier.semantics { heading() })
                }
                if (description.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(description, color = bs.text, fontSize = 15.sp, lineHeight = 22.sp)
                }
                if (tags.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    TagChips(tags)
                }
            }
        }
    }
    item { Spacer(Modifier.height(12.dp)) }
}

private fun descriptionOf(html: String?, plain: String): String = html?.takeIf { it.isNotBlank() }?.let(Html::plainText) ?: plain

@Composable
private fun MoreSheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Sheet(onDismiss) { content() }
}

@Composable
fun ShelfScreen(id: Long) {
    val nav = LocalNav.current
    val s = LocalStrings.current
    val bs = LocalBs.current
    val scope = rememberCoroutineScope()
    val shelf = rememberWiki(id) { shelf(current(id)) }
    val books = rememberWiki(id) { booksOnShelf(current(id)) }
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    Screen(
        title = shelf?.name ?: s["entities.shelf"],
        actions = { IconBtn(R.drawable.bs_more, s["common.more"], bs.onPrimary) { menu = true } },
    ) {
        val sh = shelf ?: return@Screen
        Refreshable {
            LazyColumn {
                header("bookshelf", sh.name, descriptionOf(sh.descriptionHtml, sh.description), sh.tags)
                val list = books.orEmpty()
                if (list.isEmpty()) item { EmptyText(s["entities.shelves_empty_contents"]) }
                itemsIndexed(list, key = { _, it -> it.id }) { i, b ->
                    CardRow(i, list.size) { EntityRow("book", b.name, b.description) { nav.go(BookRoute(b.id)) } }
                }
                item { Spacer(Modifier.height(96.dp)) }
            }
        }
    }
    if (menu) MoreSheet({ menu = false }) {
        SheetRow(R.drawable.bs_edit, s["entities.shelves_edit"]) { menu = false; nav.go(EntityFormRoute("bookshelf", id)) }
        SheetRow(R.drawable.bs_delete, s["entities.shelves_delete"], color = bs.negative) { menu = false; confirmDelete = true }
    }
    if (confirmDelete) ConfirmDialog(
        s["entities.shelves_delete"], s["common.delete"], text = s["entities.shelves_delete_confirmation"],
        onConfirm = { scope.launch { nav.wiki.deleteShelf(nav.wiki.current(id)); nav.back() } },
        onDismiss = { confirmDelete = false },
    )
}

@Composable
fun BookScreen(id: Long) {
    val nav = LocalNav.current
    val s = LocalStrings.current
    val bs = LocalBs.current
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val book = rememberWiki(id) { book(current(id)) }
    val contents = rememberWiki(id) { bookContents(current(id)) }
    // Survives going into a chapter and back.
    val openIds = rememberSaveable { mutableStateOf(longArrayOf()) }
    val open = remember { mutableStateMapOf<Long, Boolean>().apply { openIds.value.forEach { put(it, true) } } }
    androidx.compose.runtime.SideEffect { openIds.value = open.filterValues { it }.keys.toLongArray() }
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(id) { nav.wiki.refreshBook(nav.wiki.current(id)) }
    Screen(
        title = book?.name ?: s["entities.book"],
        actions = {
            IconBtn(R.drawable.bs_search, s["common.search"], bs.onPrimary) { nav.go(SearchRoute(bookId = nav.wiki.current(id))) }
            IconBtn(R.drawable.bs_more, s["common.more"], bs.onPrimary) { menu = true }
        },
        fab = s["entities.pages_new"] to { nav.go(EditorRoute(bookId = nav.wiki.current(id), wysiwyg = app.settings.newPageEditor.value == "wysiwyg")) },
    ) {
        val b = book ?: return@Screen
        Refreshable {
            LazyColumn {
                header("book", b.name, descriptionOf(b.descriptionHtml, b.description), b.tags)
                val list = contents.orEmpty()
                if (list.isEmpty()) item { EmptyText(s["entities.books_empty_contents"]) }
                bookContents(list, open)
                item { Spacer(Modifier.height(96.dp)) }
            }
        }
    }
    if (menu) MoreSheet({ menu = false }) {
        SheetRow(R.drawable.bs_page, s["entities.pages_new"], iconColor = bs.page) { menu = false; nav.go(EditorRoute(bookId = nav.wiki.current(id), wysiwyg = app.settings.newPageEditor.value == "wysiwyg")) }
        SheetRow(R.drawable.bs_chapter, s["entities.chapters_new"], iconColor = bs.chapter) { menu = false; nav.go(EntityFormRoute("chapter", parentId = nav.wiki.current(id))) }
        SheetRow(R.drawable.bs_edit, s["entities.books_edit"]) { menu = false; nav.go(EntityFormRoute("book", nav.wiki.current(id))) }
        SheetRow(R.drawable.bs_delete, s["entities.books_delete"], color = bs.negative) { menu = false; confirmDelete = true }
    }
    if (confirmDelete) ConfirmDialog(
        s["entities.books_delete"], s["common.delete"], text = s["entities.books_delete_confirmation"],
        onConfirm = { scope.launch { nav.wiki.deleteBook(nav.wiki.current(id)); nav.back() } },
        onDismiss = { confirmDelete = false },
    )
}

/** Chapters fold out to their pages in place, as on BookStack's book page. */
private fun LazyListScope.bookContents(list: List<BookItemNode>, open: SnapshotStateMap<Long, Boolean>) {
    itemsIndexed(list, key = { _, n -> if (n is BookItemNode.ChapterNode) "c${n.chapter.id}" else "p${(n as BookItemNode.PageNode).page.id}" }) { i, node ->
        val nav = LocalNav.current
        val s = LocalStrings.current
        val bs = LocalBs.current
        CardRow(i, list.size) {
            when (node) {
                is BookItemNode.PageNode -> EntityRow("page", node.page.name, pending = node.page.local) { nav.go(PageRoute(node.page.id)) }
                is BookItemNode.ChapterNode -> Column {
                    EntityRow("chapter", node.chapter.name, node.chapter.description) { nav.go(ChapterRoute(node.chapter.id)) }
                    if (node.pages.isNotEmpty()) {
                        val expanded = open[node.chapter.id] == true
                        val toggle = { open[node.chapter.id] = !expanded }
                        Row(
                            Modifier
                                .padding(start = 44.dp, bottom = 4.dp)
                                .offset(y = (-6).dp)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .clickable(role = Role.Button, onClick = toggle)
                                .semantics {
                                    if (expanded) collapse { toggle(); true } else expand { toggle(); true }
                                }
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BsIcon(if (expanded) R.drawable.bs_caret_down else R.drawable.bs_caret_right, bs.muted, size = 18.dp)
                            Text(s.count("app.page_count", node.pages.size), color = bs.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                        if (expanded) node.pages.forEach { p ->
                            Box(Modifier.padding(start = 36.dp)) {
                                EntityRow("page", p.name, pending = p.local) { nav.go(PageRoute(p.id)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ChapterScreen(id: Long) {
    val nav = LocalNav.current
    val s = LocalStrings.current
    val bs = LocalBs.current
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val chapter = rememberWiki(id) { chapter(current(id)) }
    val bookName = rememberWiki(id) { chapter(current(id))?.let { bookName(it.bookId) } }
    val pages = rememberWiki(id) { chapterPages(current(id)) }
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(id) { nav.wiki.refreshChapter(nav.wiki.current(id)) }
    Screen(
        title = chapter?.name ?: s["entities.chapter"],
        subtitle = bookName,
        actions = { IconBtn(R.drawable.bs_more, s["common.more"], bs.onPrimary) { menu = true } },
        fab = s["entities.pages_new"] to {
            chapter?.let { nav.go(EditorRoute(bookId = it.bookId, chapterId = it.id, wysiwyg = app.settings.newPageEditor.value == "wysiwyg")) }
        },
    ) {
        val c = chapter ?: return@Screen
        Refreshable {
            LazyColumn {
                header("chapter", c.name, descriptionOf(c.descriptionHtml, c.description), c.tags)
                val list = pages.orEmpty()
                if (list.isEmpty()) item { EmptyText(s["entities.chapters_empty"]) }
                itemsIndexed(list, key = { _, it -> it.id }) { i, p ->
                    CardRow(i, list.size) { EntityRow("page", p.name, pending = p.local) { nav.go(PageRoute(p.id)) } }
                }
                item { Spacer(Modifier.height(96.dp)) }
            }
        }
    }
    if (menu) MoreSheet({ menu = false }) {
        SheetRow(R.drawable.bs_book, s["entities.books_navigation"], iconColor = bs.book) { menu = false; chapter?.let { nav.go(BookRoute(it.bookId)) } }
        SheetRow(R.drawable.bs_edit, s["entities.chapters_edit"]) { menu = false; nav.go(EntityFormRoute("chapter", nav.wiki.current(id))) }
        SheetRow(R.drawable.bs_delete, s["entities.chapters_delete"], color = bs.negative) { menu = false; confirmDelete = true }
    }
    if (confirmDelete) ConfirmDialog(
        s["entities.chapters_delete"], s["common.delete"], text = s["entities.chapters_delete_confirm"],
        onConfirm = { scope.launch { nav.wiki.deleteChapter(nav.wiki.current(id)); nav.back() } },
        onDismiss = { confirmDelete = false },
    )
}
