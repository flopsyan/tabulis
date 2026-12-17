package org.tabulis.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.tabulis.R
import org.tabulis.data.Wiki
import org.tabulis.i18n.LocalStrings
import org.tabulis.i18n.t
import org.tabulis.ui.components.Banner
import org.tabulis.ui.components.BsIcon
import org.tabulis.ui.components.TopBar
import org.tabulis.ui.theme.LocalBs

/** What every screen needs from the shell: the wiki, navigation, and the drawer. */
class Nav(
    val wiki: Wiki,
    val go: (Any) -> Unit,
    val back: () -> Unit,
    val openDrawer: () -> Unit,
    val replace: (Any) -> Unit,
    val reauth: () -> Unit,
)

val LocalNav = staticCompositionLocalOf<Nav> { error("No nav") }

/**
 * Re-reads [read] from the database whenever the wiki changes. Reads are local and quick;
 * they still go to IO so a big book never stalls a frame.
 */
@Composable
fun <T> rememberWiki(vararg keys: Any?, read: Wiki.() -> T): T? {
    val wiki = LocalNav.current.wiki
    val version by wiki.version.collectAsStateWithLifecycle()
    val state by produceState<T?>(null, wiki, version, *keys) {
        value = withContext(Dispatchers.IO) { wiki.read() }
    }
    return state
}

/** The header, the sync banner, the content and an optional round add button. */
@Composable
fun Screen(
    title: String,
    subtitle: String? = null,
    top: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    fab: Pair<String, () -> Unit>? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val nav = LocalNav.current
    val bs = LocalBs.current
    Column(Modifier.fillMaxSize().background(bs.bg)) {
        TopBar(
            title = title,
            subtitle = subtitle,
            navIcon = if (top) R.drawable.ic_menu else R.drawable.bs_chevron_left,
            navLabel = if (top) t("common.header_menu_expand") else t("common.back"),
            onNav = if (top) nav.openDrawer else nav.back,
            actions = actions,
        )
        StatusBanner()
        Box(Modifier.weight(1f).fillMaxSize()) {
            content()
            if (fab != null) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(20.dp)
                        .size(56.dp)
                        .shadow(4.dp, RoundedCornerShape(28.dp))
                        .clip(RoundedCornerShape(28.dp))
                        .background(bs.primary)
                        .clickable(role = Role.Button, onClick = fab.second),
                    contentAlignment = Alignment.Center,
                ) {
                    BsIcon(R.drawable.bs_add, bs.onPrimary, size = 26.dp, label = fab.first)
                }
            }
        }
    }
}

@Composable
fun StatusBanner() {
    val nav = LocalNav.current
    val s = LocalStrings.current
    val status by nav.wiki.status.collectAsStateWithLifecycle()
    when {
        status.authProblem == "no_api_permission" -> Banner(s["app.no_api_permission"], error = true, action = s["app.change_token"], onAction = nav.reauth)
        status.authProblem != null -> Banner(s["app.token_rejected"], error = true, action = s["app.change_token"], onAction = nav.reauth)
        status.offline && status.pending > 0 -> Banner(s.count("app.offline_pending", status.pending), action = s["app.retry"]) { nav.wiki.requestSync() }
        status.offline -> Banner(s["app.offline"], action = s["app.retry"]) { nav.wiki.requestSync() }
        status.error -> Banner(s["errors.error_occurred"], action = s["app.retry"]) { nav.wiki.requestSync() }
        status.running && status.total > 0 -> Banner(s.f("app.syncing_pages", "done" to status.done, "total" to status.total), announce = false)
    }
}
