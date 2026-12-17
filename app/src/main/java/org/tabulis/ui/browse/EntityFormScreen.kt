package org.tabulis.ui.browse

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.tabulis.R
import org.tabulis.i18n.LocalStrings
import org.tabulis.logic.Html
import org.tabulis.ui.BookRoute
import org.tabulis.ui.ChapterRoute
import org.tabulis.ui.EntityFormRoute
import org.tabulis.ui.LocalNav
import org.tabulis.ui.Screen
import org.tabulis.ui.ShelfRoute
import org.tabulis.ui.components.BsCard
import org.tabulis.ui.components.BsIcon
import org.tabulis.ui.components.Field
import org.tabulis.ui.components.PrimaryButton
import org.tabulis.ui.components.TextBtn
import org.tabulis.ui.rememberWiki
import org.tabulis.ui.theme.LocalBs

/** Create or edit a shelf, book or chapter: name, description, and for a shelf its books. */
@Composable
fun EntityFormScreen(route: EntityFormRoute) {
    val nav = LocalNav.current
    val s = LocalStrings.current
    val bs = LocalBs.current
    val scope = rememberCoroutineScope()
    val wiki = nav.wiki
    val editing = route.id != 0L
    var name by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    val selected = remember { mutableStateListOf<Long>() }
    var loaded by remember { mutableStateOf(!editing) }
    var originalDescription by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val allBooks = rememberWiki { books() }

    LaunchedEffect(route) {
        if (!editing) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            when (route.type) {
                "bookshelf" -> wiki.shelf(route.id)?.let { name = it.name; description = it.descriptionHtml?.let(Html::plainText) ?: it.description }
                    .also { selected.clear(); selected.addAll(wiki.booksOnShelf(route.id).map { it.id }) }
                "book" -> wiki.book(route.id)?.let { name = it.name; description = it.descriptionHtml?.let(Html::plainText) ?: it.description }
                "chapter" -> wiki.chapter(route.id)?.let { name = it.name; description = it.descriptionHtml?.let(Html::plainText) ?: it.description }
            }
        }
        originalDescription = description
        loaded = true
    }

    val title = when (route.type) {
        "bookshelf" -> if (editing) s["entities.shelves_edit"] else s["entities.shelves_create"]
        "book" -> if (editing) s["entities.books_edit"] else s["entities.books_create"]
        else -> if (editing) s["entities.chapters_edit"] else s["entities.chapters_create"]
    }

    fun save() {
        val n = name.trim()
        if (n.isEmpty() || saving) return
        saving = true
        scope.launch {
            // Unchanged: send nothing, so a formatted description on the server stays as it is.
            val d = description.trim().takeIf { !editing || it != originalDescription.trim() }
            when (route.type) {
                "bookshelf" -> if (editing) {
                    wiki.updateShelf(route.id, n, d, selected.toList()); nav.back()
                } else nav.replace(ShelfRoute(wiki.createShelf(n, d.orEmpty(), selected.toList())))
                "book" -> if (editing) {
                    wiki.updateBook(route.id, n, d); nav.back()
                } else nav.replace(BookRoute(wiki.createBook(n, d.orEmpty())))
                else -> if (editing) {
                    wiki.updateChapter(route.id, n, d); nav.back()
                } else nav.replace(ChapterRoute(wiki.createChapter(route.parentId, n, d.orEmpty())))
            }
        }
    }

    Screen(title = title) {
        if (!loaded) return@Screen
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding().padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BsCard(Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Field(name, { name = it }, s["common.name"], keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
                    Field(description, { description = it }, s["common.description"], singleLine = false, minLines = 4, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
                    if (route.type == "bookshelf") {
                        Text(s["entities.shelves_add_books"], color = bs.heading, fontSize = 14.sp)
                        Column {
                            allBooks.orEmpty().forEach { b ->
                                val on = b.id in selected
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .toggleable(on, role = Role.Checkbox) { if (it) selected.add(b.id) else selected.remove(b.id) }
                                        .padding(horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(on)
                                    Spacer(Modifier.size(12.dp))
                                    BsIcon(R.drawable.bs_book, bs.book, size = 18.dp)
                                    Spacer(Modifier.size(8.dp))
                                    Text(b.name, color = bs.heading, fontSize = 15.sp)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                        TextBtn(s["common.cancel"]) { nav.back() }
                        PrimaryButton(s["common.save"], enabled = name.isNotBlank() && !saving) { save() }
                    }
                }
            }
        }
    }
}

/** BookStack's checkbox: a 18 dp box that fills with the primary colour. */
@Composable
fun Checkbox(checked: Boolean) {
    val bs = LocalBs.current
    Box(
        Modifier
            .size(20.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(if (checked) bs.accent else bs.input)
            .border(2.dp, if (checked) bs.accent else bs.muted, RoundedCornerShape(3.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) BsIcon(R.drawable.bs_check, bs.onAccent, size = 16.dp)
    }
}
