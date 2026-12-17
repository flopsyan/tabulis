package org.tabulis.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.tabulis.LocalApp
import org.tabulis.R
import org.tabulis.data.Account
import org.tabulis.data.Wiki
import org.tabulis.data.WikiEvent
import org.tabulis.i18n.LocalStrings
import org.tabulis.i18n.Strings
import org.tabulis.ui.browse.BookScreen
import org.tabulis.ui.browse.ChapterScreen
import org.tabulis.ui.browse.EntityFormScreen
import org.tabulis.ui.browse.HomeScreen
import org.tabulis.ui.browse.ShelfScreen
import org.tabulis.ui.browse.ShelvesScreen
import org.tabulis.ui.components.BsIcon
import org.tabulis.ui.components.LocalToaster
import org.tabulis.ui.components.ToastHost
import org.tabulis.ui.components.Toaster
import org.tabulis.ui.editor.EditorScreen
import org.tabulis.ui.login.AddServerScreen
import org.tabulis.ui.page.PageScreen
import org.tabulis.ui.search.SearchScreen
import org.tabulis.ui.settings.SettingsScreen
import org.tabulis.ui.theme.LocalBs
import org.tabulis.ui.theme.TabulisTheme
import org.tabulis.ui.theme.isDark

@Serializable object HomeRoute
@Serializable object ShelvesRoute
@Serializable data class ShelfRoute(val id: Long)
@Serializable data class BookRoute(val id: Long)
@Serializable data class ChapterRoute(val id: Long)
@Serializable data class PageRoute(val id: Long, val anchor: String = "")
@Serializable data class SearchRoute(val query: String = "", val bookId: Long = 0)

/** A new page has no [pageId]; it goes into [chapterId] when set, else into [bookId]. */
@Serializable data class EditorRoute(val pageId: Long = 0, val bookId: Long = 0, val chapterId: Long = 0, val wysiwyg: Boolean = false)

/** Create (id 0) or edit a shelf, book or chapter; a new chapter needs its book as [parentId]. */
@Serializable data class EntityFormRoute(val type: String, val id: Long = 0, val parentId: Long = 0)
@Serializable object SettingsRoute
@Serializable data class AddServerRoute(val accountId: String = "")

@Composable
fun Root() {
    val app = LocalApp.current
    val strings by app.strings.collectAsStateWithLifecycle()
    val account by app.accounts.current.collectAsStateWithLifecycle()
    val theme by app.settings.theme.collectAsStateWithLifecycle()
    val s = strings ?: return
    val dark = isDark(theme)
    CompositionLocalProvider(
        LocalStrings provides s,
        LocalLayoutDirection provides if (s.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
    ) {
        TabulisTheme(account?.colors ?: org.tabulis.data.ServerColors(), dark) {
            SystemBars(dark)
            val current = account
            val wiki = current?.let { remember(it.id, it.baseUrl, it.tokenId) { app.wiki(it) } }
            when {
                current == null -> AddServerScreen(existing = null, onDone = {}, onCancel = null)
                wiki == null -> AddServerScreen(existing = current, onDone = {}, onCancel = null)
                else -> key(current.id) { WikiShell(current, wiki, s) }
            }
        }
    }
}

@Composable
private fun WikiShell(account: Account, wiki: Wiki, s: Strings) {
    val app = LocalApp.current
    val navController = rememberNavController()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val toaster = remember { Toaster(snackbar, scope) }

    LaunchedEffect(wiki) {
        app.refreshServerLook(account)
        wiki.requestSync()
    }
    LaunchedEffect(wiki) {
        // What happened while nobody looked (background sync, another account) first.
        wiki.takeStoredEvents().forEach { e ->
            when (e) {
                is WikiEvent.ConflictCopy -> toaster.show(s.f("app.conflict_saved_copy", "name" to e.name))
                is WikiEvent.Rejected -> toaster.show(if (e.name.isBlank()) s["errors.error_occurred"] else s.f("app.change_rejected", "message" to e.name), error = true)
            }
        }
        wiki.events.collect { e ->
            when (e) {
                is WikiEvent.ConflictCopy -> toaster.show(s.f("app.conflict_saved_copy", "name" to e.name))
                is WikiEvent.Rejected -> toaster.show(if (e.name.isBlank()) s["errors.error_occurred"] else s.f("app.change_rejected", "message" to e.name), error = true)
            }
        }
    }

    val nav = remember(wiki, navController) {
        Nav(
            wiki = wiki,
            // No launchSingleTop: it matches the route type, so page to page would replace instead of push.
            go = { navController.navigate(it) },
            back = { if (!navController.popBackStack()) Unit },
            openDrawer = { scope.launch { drawer.open() } },
            replace = { route -> navController.navigate(route) { navController.currentDestination?.id?.let { popUpTo(it) { inclusive = true } } } },
            reauth = { navController.navigate(AddServerRoute(account.id)) },
        )
    }
    CompositionLocalProvider(LocalNav provides nav, LocalToaster provides toaster) {
        ModalNavigationDrawer(
            drawerState = drawer,
            drawerContent = {
                Drawer(account, navController) { scope.launch { drawer.close() } }
            },
        ) {
            Box(Modifier.fillMaxSize()) {
                NavHost(navController, startDestination = HomeRoute) {
                    composable<HomeRoute> { HomeScreen() }
                    composable<ShelvesRoute> { ShelvesScreen() }
                    composable<ShelfRoute> { ShelfScreen(it.toRoute<ShelfRoute>().id) }
                    composable<BookRoute> { BookScreen(it.toRoute<BookRoute>().id) }
                    composable<ChapterRoute> { ChapterScreen(it.toRoute<ChapterRoute>().id) }
                    composable<PageRoute> { val r = it.toRoute<PageRoute>(); PageScreen(r.id, r.anchor) }
                    composable<SearchRoute> { val r = it.toRoute<SearchRoute>(); SearchScreen(r.query, r.bookId) }
                    composable<EditorRoute> { EditorScreen(it.toRoute()) }
                    composable<EntityFormRoute> { EntityFormScreen(it.toRoute()) }
                    composable<SettingsRoute> { SettingsScreen() }
                    composable<AddServerRoute> {
                        val r = it.toRoute<AddServerRoute>()
                        AddServerScreen(
                            existing = app.accounts.all.value.firstOrNull { a -> a.id == r.accountId },
                            onDone = { navController.popBackStack(HomeRoute, inclusive = false) },
                            onCancel = { navController.popBackStack() },
                        )
                    }
                }
                ToastHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
            }
        }
    }
}

@Composable
private fun Drawer(account: Account, nav: NavHostController, close: () -> Unit) {
    val app = LocalApp.current
    val bs = LocalBs.current
    val s = LocalStrings.current
    val accounts by app.accounts.all.collectAsStateWithLifecycle()
    fun go(route: Any, root: Boolean = false) {
        close()
        nav.navigate(route) {
            if (root) popUpTo(HomeRoute) { inclusive = route == HomeRoute }
            launchSingleTop = true
        }
    }
    // No insets of its own: the coloured header runs under the status bar like the top bar.
    ModalDrawerSheet(drawerContainerColor = bs.card, drawerShape = RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp), windowInsets = WindowInsets(0)) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            Column(Modifier.fillMaxWidth().background(bs.primary).statusBarsPadding().padding(20.dp)) {
                ServerLogo(account, Modifier.size(40.dp), onHeader = true)
                Spacer(Modifier.height(10.dp))
                Text(account.name.ifBlank { "BookStack" }, color = bs.onPrimary, fontSize = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(account.baseUrl.removePrefix("https://").removePrefix("http://"), color = bs.onPrimary.copy(alpha = .8f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(8.dp))
            DrawerRow(R.drawable.bs_books, s["entities.books"]) { go(HomeRoute, root = true) }
            DrawerRow(R.drawable.bs_bookshelf, s["entities.shelves"]) { go(ShelvesRoute, root = true) }
            DrawerRow(R.drawable.bs_search, s["common.search"]) { go(SearchRoute()) }
            DrawerRow(R.drawable.bs_swap_vertical, s["app.sync_now"]) {
                close()
                app.refreshServerLook(account)
                app.wiki(account)?.requestSync()
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = bs.border)
            Text(s["app.servers"], Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { heading() }, color = bs.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            accounts.forEach { a ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).selectable(a.id == account.id, role = Role.RadioButton) {
                        close()
                        app.accounts.select(a.id)
                    }.padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ServerLogo(a, Modifier.size(24.dp))
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(a.name.ifBlank { "BookStack" }, color = bs.heading, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(serverLabel(a, accounts), color = bs.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (a.id == account.id) BsIcon(R.drawable.bs_check, bs.accent, size = 20.dp, label = s["app.current_server"])
                }
            }
            DrawerRow(R.drawable.bs_add_circle, s["app.add_server"]) { go(AddServerRoute()) }
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = bs.border)
            DrawerRow(R.drawable.bs_settings, s["app.settings"]) { go(SettingsRoute) }
        }
    }
}

@Composable
private fun DrawerRow(icon: Int, text: String, onClick: () -> Unit) {
    val bs = LocalBs.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        BsIcon(icon, bs.muted, size = 24.dp)
        Text(text, color = bs.heading, fontSize = 15.sp)
    }
}

/**
 * The server's logo from its settings. BookStack draws it on the header colour (the default one is
 * white), so outside the header it sits on a tile of that server's colour.
 */
@Composable
fun ServerLogo(account: Account, modifier: Modifier = Modifier, onHeader: Boolean = false) {
    val app = LocalApp.current
    val bs = LocalBs.current
    val file = org.tabulis.ui.components.rememberImageFile(app.wiki(account), account.logo)
    val tile = androidx.compose.ui.graphics.Color(if (bs.dark) account.colors.dark.primary else account.colors.light.primary)
    Box(
        modifier.clip(RoundedCornerShape(4.dp)).then(if (onHeader) Modifier else Modifier.background(tile).padding(3.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (file != null) coil3.compose.AsyncImage(file, null, Modifier.fillMaxSize())
        else BsIcon(R.drawable.bs_book, if (onHeader) bs.onPrimary else androidx.compose.ui.graphics.Color.White)
    }
}

/** The server's address; two tokens for one server are told apart by the token ID. */
fun serverLabel(account: Account, all: List<Account>): String {
    val host = account.baseUrl.removePrefix("https://").removePrefix("http://")
    return if (all.count { it.baseUrl == account.baseUrl } > 1) "$host, ${account.tokenId.take(10)}" else host
}

/** Status bar icons follow the header colour, navigation bar icons the app's ground. */
@Composable
private fun SystemBars(dark: Boolean) {
    val view = androidx.compose.ui.platform.LocalView.current
    val lightHeader = LocalBs.current.onPrimary != androidx.compose.ui.graphics.Color.White
    androidx.compose.runtime.SideEffect {
        val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
        androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = lightHeader
            isAppearanceLightNavigationBars = !dark
        }
    }
}
