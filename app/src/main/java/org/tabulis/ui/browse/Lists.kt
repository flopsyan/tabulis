package org.tabulis.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.tabulis.ui.LocalNav
import org.tabulis.ui.components.Spinner
import org.tabulis.ui.theme.LocalBs

/** Rows of one card in a lazy list: rounded at the ends, hairlines between. */
fun Modifier.cardItem(index: Int, count: Int): Modifier {
    val top = if (index == 0) 4.dp else 0.dp
    val bottom = if (index == count - 1) 4.dp else 0.dp
    return this.padding(horizontal = 12.dp).widthIn(max = 840.dp).fillMaxWidth().clip(RoundedCornerShape(top, top, bottom, bottom))
}

@Composable
fun CardRow(index: Int, count: Int, dividerStart: Dp = 52.dp, content: @Composable () -> Unit) {
    val bs = LocalBs.current
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.cardItem(index, count).background(bs.card)) {
            if (index > 0) HorizontalDivider(Modifier.padding(start = dividerStart), color = bs.border.copy(alpha = .6f))
            content()
        }
    }
}

/** Pull down to sync; the spinner follows the wiki's sync. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Refreshable(content: @Composable BoxScope.() -> Unit) {
    val wiki = LocalNav.current.wiki
    val status by wiki.status.collectAsStateWithLifecycle()
    // Only a pull shows the spinner; background syncs have the banner.
    var pulled by remember { mutableStateOf(false) }
    LaunchedEffect(status.running) { if (!status.running) pulled = false }
    PullToRefreshBox(isRefreshing = pulled && status.running, onRefresh = { pulled = true; wiki.requestSync() }, modifier = Modifier.fillMaxSize(), content = content)
}

/** The first sync of a new server: nothing stored yet. */
@Composable
fun FirstLoad(text: String) {
    val bs = LocalBs.current
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
        Spinner()
        Text(text, Modifier.padding(top = 16.dp), color = bs.muted, fontSize = 15.sp)
    }
}

@Composable
fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}
