package org.tabulis.ui.page

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.tabulis.R
import org.tabulis.i18n.LocalStrings
import org.tabulis.ui.components.BsIcon
import org.tabulis.ui.components.Sheet
import org.tabulis.ui.rememberWiki
import org.tabulis.ui.theme.LocalBs

/** Every book with its chapters; the page's current place is marked. */
@Composable
fun MoveSheet(bookId: Long, chapterId: Long?, onDismiss: () -> Unit, onMove: (Long, Long?) -> Unit) {
    val s = LocalStrings.current
    val bs = LocalBs.current
    val targets = rememberWiki { books().map { it to chapters(it.id) } }
    Sheet(onDismiss) {
        org.tabulis.ui.components.SheetTitle(s["entities.pages_move"])
        Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
            targets.orEmpty().forEach { (book, chapters) ->
                Target(R.drawable.bs_book, bs.book, book.name, 0, book.id == bookId && chapterId == null) { onDismiss(); onMove(book.id, null) }
                chapters.forEach { c ->
                    Target(R.drawable.bs_chapter, bs.chapter, c.name, 1, c.id == chapterId) { onDismiss(); onMove(book.id, c.id) }
                }
            }
        }
    }
}

@Composable
private fun Target(icon: Int, color: androidx.compose.ui.graphics.Color, name: String, depth: Int, current: Boolean, onClick: () -> Unit) {
    val bs = LocalBs.current
    val label = LocalStrings.current[if (icon == R.drawable.bs_book) "entities.book" else "entities.chapter"]
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = !current, role = Role.Button, onClick = onClick).padding(start = (24 + depth * 24).dp, end = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        BsIcon(icon, color, size = 20.dp, label = label)
        Text(name, Modifier.weight(1f), color = if (current) bs.muted else color, fontSize = 15.sp)
        if (current) BsIcon(R.drawable.bs_check, bs.muted, size = 18.dp)
    }
}
