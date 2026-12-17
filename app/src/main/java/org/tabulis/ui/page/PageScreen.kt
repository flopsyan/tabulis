package org.tabulis.ui.page

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.tabulis.R
import org.tabulis.data.ApiException
import org.tabulis.data.AttachmentItem
import org.tabulis.data.Wiki
import org.tabulis.i18n.LocalStrings
import org.tabulis.i18n.Strings
import org.tabulis.logic.Html
import org.tabulis.ui.BookRoute
import org.tabulis.ui.ChapterRoute
import org.tabulis.ui.EditorRoute
import org.tabulis.ui.LocalNav
import org.tabulis.ui.Nav
import org.tabulis.ui.PageRoute
import org.tabulis.ui.Screen
import org.tabulis.ui.SearchRoute
import org.tabulis.ui.ShelfRoute
import org.tabulis.ui.browse.Centered
import org.tabulis.ui.components.BsDialog
import org.tabulis.ui.components.ConfirmDialog
import org.tabulis.ui.components.EmptyText
import org.tabulis.ui.components.Field
import org.tabulis.ui.components.IconBtn
import org.tabulis.ui.components.LocalToaster
import org.tabulis.ui.components.Sheet
import org.tabulis.ui.components.SheetRow
import org.tabulis.ui.components.SheetTitle
import org.tabulis.ui.components.Spinner
import org.tabulis.ui.components.Toaster
import org.tabulis.ui.rememberWiki
import org.tabulis.ui.theme.LocalBs
import java.io.File
import java.io.FileInputStream

@Composable
fun PageScreen(id: Long, anchor: String) {
    val nav = LocalNav.current
    val s = LocalStrings.current
    val bs = LocalBs.current
    val toaster = LocalToaster.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val wiki = nav.wiki
    val page = rememberWiki(id) { page(current(id)) }
    val names = rememberWiki(id) { page(current(id))?.let { p -> bookName(p.bookId) to p.chapterId?.let(::chapterName) } }
    val where = names?.let { (b, c) -> listOfNotNull(b, c).joinToString(" / ") }
    val neighbours = rememberWiki(id) { neighbours(current(id)) }
    val status by wiki.status.collectAsStateWithLifecycle()
    var attachments by remember { mutableStateOf<List<AttachmentItem>>(emptyList()) }
    var missing by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var contents by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    var commentTo by remember { mutableStateOf<Long?>(null) }
    var commenting by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var linking by remember { mutableStateOf(false) }
    var attachmentsVersion by remember { mutableStateOf(0) }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            if (uploadAttachment(context, wiki, wiki.current(id), uri, toaster, s)) attachmentsVersion++
        }
    }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var scrollY by rememberSaveable(id) { mutableStateOf(0) }

    LaunchedEffect(id) {
        val real = wiki.current(id)
        if (!wiki.ensurePage(real)) missing = wiki.page(real) == null
        else if (wiki.page(real)?.local == false) wiki.refreshPage(real)
    }
    LaunchedEffect(id, attachmentsVersion) {
        val real = wiki.current(id)
        attachments = withContext(Dispatchers.IO) { runCatching { if (real > 0) wiki.api.attachments(real).sortedBy { it.order } else emptyList() }.getOrDefault(attachments) }
    }

    val dark = bs.dark
    val account = wiki.account
    val palette = if (dark) account.colors.dark else account.colors.light
    val headings = remember(page?.html) { page?.html?.let(Html::headings).orEmpty() }
    // The reader follows the system's non-linear font scale (Android 14+) for its 15 px body.
    val displayMetrics = context.resources.displayMetrics
    val textZoom = (android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 15f, displayMetrics) / displayMetrics.density / 15f * 100).toInt()
    val narrow = LocalConfiguration.current.screenWidthDp < 360
    val currentNav by rememberUpdatedState(nav)

    Screen(
        title = page?.name ?: s["entities.page"],
        subtitle = where,
        actions = {
            // Below 360 dp three actions leave no room for the title; the contents move to the menu.
            if (headings.isNotEmpty() && !narrow) IconBtn(R.drawable.bs_contents, s["entities.pages_navigation"], bs.onPrimary) { contents = true }
            if (page?.hasContent == true) IconBtn(R.drawable.bs_edit, s["common.edit"], bs.onPrimary) {
                nav.go(EditorRoute(pageId = page.id, wysiwyg = !page.isMarkdown))
            }
            IconBtn(R.drawable.bs_more, s["common.more"], bs.onPrimary) { menu = true }
        },
    ) {
        val p = page
        when {
            // Offline, a page not stored yet is not "not found".
            p == null && missing && !status.offline -> EmptyText(s["errors.page_not_found"])
            p == null || !p.hasContent -> Centered {
                if (status.offline) EmptyText(s["app.page_not_offline"]) else Spinner()
            }
            else -> {
                val onPrimary = bs.onPrimary.toArgb().toLong() and 0xFFFFFFFFL
                val linkColor = bs.link.toArgb().toLong() and 0xFFFFFFFFL
                // jsoup work off the main thread; a long page would otherwise stall the first frame.
                val html by androidx.compose.runtime.produceState<String?>(null, p, attachments, neighbours, dark, s, palette) {
                    value = withContext(Dispatchers.Default) {
                        PageDocument.build(context, p, palette.copy(link = linkColor), onPrimary, dark, s, attachments, neighbours ?: (null to null))
                    }
                }
                val baseUrl = account.baseUrl + "/link/" + p.id
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            // WRAP_CONTENT leaves CSS without a definite height; see the WebView note.
                            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                            configureReader(this)
                            webView = this
                        }
                    },
                    update = { view ->
                        view.settings.textZoom = textZoom
                        view.webViewClient = ReaderClient(
                            wiki = wiki,
                            onRoute = { url -> currentNav.route(url, wiki, context, toaster, s, scope) { replyTo -> commentTo = replyTo.takeIf { it > 0 }; commenting = true } },
                            onFinished = {
                                if (anchor.isNotBlank()) scrollTo(view, anchor) else if (scrollY > 0) view.scrollTo(0, scrollY)
                            },
                        )
                        val doc = html ?: return@AndroidView
                        if (view.tag != doc) {
                            // A reload (attachments or neighbours arrived) keeps the reading position.
                            if (view.tag != null) scrollY = view.scrollY
                            view.tag = doc
                            view.loadDataWithBaseURL(baseUrl, doc, "text/html", "utf-8", null)
                        }
                    },
                )
                DisposableEffect(Unit) { onDispose { webView?.let { scrollY = it.scrollY } } }
            }
        }
    }

    if (contents) Sheet({ contents = false }) {
        SheetTitle(s["entities.pages_navigation"])
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
            // Pages rarely use h1; the top level present starts at the edge.
            val top = headings.minOfOrNull { it.second } ?: 1
            headings.forEach { (hid, level, text) ->
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) {
                        contents = false
                        webView?.let { scrollTo(it, hid) }
                    }.padding(start = (24 + (level - top).coerceIn(0, 3) * 14).dp, end = 24.dp, top = 12.dp, bottom = 12.dp),
                ) {
                    Text(text, color = if (level == top) bs.heading else bs.text, fontSize = 15.sp)
                }
            }
        }
    }

    if (menu) Sheet({ menu = false }) {
        val p = page
        if (p != null) {
            // Like BookStack's breadcrumb: the chapter and book by name.
            p.chapterId?.let { cid -> names?.second?.let { SheetRow(R.drawable.bs_chapter, it, iconColor = bs.chapter) { menu = false; nav.go(ChapterRoute(cid)) } } }
            names?.first?.let { SheetRow(R.drawable.bs_book, it, iconColor = bs.book) { menu = false; nav.go(BookRoute(p.bookId)) } }
            if (narrow && headings.isNotEmpty()) SheetRow(R.drawable.bs_contents, s["entities.pages_navigation"]) { menu = false; contents = true }
            SheetRow(R.drawable.bs_folder, s["entities.pages_move"]) { menu = false; moving = true }
            if (p.id > 0) {
                SheetRow(R.drawable.bs_attach, s["entities.attachments_upload"]) { menu = false; pickFile.launch(arrayOf("*/*")) }
                SheetRow(R.drawable.bs_ed_link, s["entities.attachments_link"]) { menu = false; linking = true }
                SheetRow(R.drawable.bs_download, s["entities.export"]) { menu = false; exporting = true }
                SheetRow(R.drawable.bs_link, s["app.share_link"]) {
                    menu = false
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "${account.baseUrl}/link/${p.id}"), null))
                }
                SheetRow(R.drawable.bs_export, s["app.open_in_browser"]) { menu = false; openExternal(context, "${account.baseUrl}/link/${p.id}") }
            }
            SheetRow(R.drawable.bs_delete, s["entities.pages_delete"], color = bs.negative) { menu = false; confirmDelete = true }
        }
    }

    if (confirmDelete) ConfirmDialog(
        s["entities.pages_delete"], s["common.delete"], text = s["entities.pages_delete_confirm"],
        onConfirm = { scope.launch { wiki.deletePage(wiki.current(id)); nav.back() } },
        onDismiss = { confirmDelete = false },
    )

    if (moving) page?.let { p -> MoveSheet(p.bookId, p.chapterId, onDismiss = { moving = false }) { book, chapter -> scope.launch { wiki.movePage(p.id, book, chapter) } } }

    if (exporting) Sheet({ exporting = false }) {
        SheetTitle(s["entities.export"])
        listOf("pdf" to s["entities.export_pdf"], "markdown" to s["entities.export_md"], "plaintext" to s["entities.export_text"], "html" to s["entities.export_html"]).forEach { (format, label) ->
            SheetRow(R.drawable.bs_file, label) {
                exporting = false
                page?.let { p -> scope.launch { exportPage(context, wiki, p.id, p.slug.ifBlank { "page" }, format, toaster, s) } }
            }
        }
    }

    if (linking) AttachLinkDialog(onDismiss = { linking = false }) { name, url ->
        scope.launch {
            try {
                wiki.api.addLinkAttachment(wiki.current(id), name, url)
                attachmentsVersion++
            } catch (e: ApiException.Offline) {
                toaster.show(s["app.needs_connection"], error = true)
            } catch (e: ApiException) {
                toaster.show(s["errors.error_occurred"], error = true)
            }
        }
    }

    if (commenting) CommentDialog(
        title = if (commentTo != null) s["common.reply"] else s["entities.comment_add"],
        onDismiss = { commenting = false },
    ) { text ->
        scope.launch { wiki.addComment(wiki.current(id), text, commentTo) }
        toaster.show(s["app.comment_queued"])
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun configureReader(view: WebView) {
    view.settings.apply {
        // Only for scrolling to a heading; the page's own scripts are stripped in Html.forReader.
        javaScriptEnabled = true
        domStorageEnabled = false
        allowFileAccess = false
        allowContentAccess = false
        builtInZoomControls = true
        displayZoomControls = false
        loadWithOverviewMode = false
    }
    view.setBackgroundColor(android.graphics.Color.TRANSPARENT)
}

private fun scrollTo(view: WebView, id: String) {
    val safe = id.replace("\\", "").replace("'", "")
    view.evaluateJavascript("(function(){var e=document.getElementById('$safe');if(e)e.scrollIntoView();})()", null)
}

/** Images come from the offline store (or are fetched into it); links go back to the app. */
private class ReaderClient(
    private val wiki: Wiki,
    private val onRoute: (String) -> Unit,
    private val onFinished: () -> Unit,
) : WebViewClient() {
    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val url = request.url.toString()
        // Pictures of an edit that has not gone out yet.
        if (url.startsWith(org.tabulis.data.Drafts.IMAGE_SCHEME)) {
            val f = File(wiki.drafts.imageDir, url.removePrefix(org.tabulis.data.Drafts.IMAGE_SCHEME))
            return if (f.exists()) WebResourceResponse("image/jpeg", null, FileInputStream(f)) else null
        }
        if (!url.startsWith("http")) return null
        val path = request.url.path.orEmpty().lowercase()
        val looksImage = request.requestHeaders["Accept"]?.startsWith("image/") == true ||
            Regex("""\.(png|jpe?g|gif|webp|avif|svg|bmp)$""").containsMatchIn(path) || path.contains("/uploads/images/")
        if (!looksImage || request.isForMainFrame) return null
        val file = runCatching { runBlocking(Dispatchers.IO) { wiki.images.get(url) } }.getOrNull() ?: return null
        return WebResourceResponse(file.second.substringBefore(';'), null, FileInputStream(file.first))
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val url = request.url.toString()
        // Jumps inside the page stay in the WebView.
        if (url.substringBefore('#') == view.url?.substringBefore('#') && url.contains('#')) return false
        onRoute(url)
        return true
    }

    override fun onPageFinished(view: WebView, url: String?) = onFinished()

    // A crashed or killed renderer takes only this view, not the app.
    override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
        (view.parent as? ViewGroup)?.removeView(view)
        view.destroy()
        return true
    }
}

/** Where a tapped link leads: another wiki item in the app, an attachment, or the browser. */
private fun Nav.route(url: String, wiki: Wiki, context: Context, toaster: Toaster, s: Strings, scope: kotlinx.coroutines.CoroutineScope, onComment: (Long) -> Unit) {
    if (url.startsWith("tabulis://")) {
        val rest = url.removePrefix("tabulis://")
        when {
            rest.startsWith("page/") -> rest.removePrefix("page/").toLongOrNull()?.let { go(PageRoute(it)) }
            rest == "comment" -> onComment(0)
            rest.startsWith("reply/") -> rest.removePrefix("reply/").toLongOrNull()?.let(onComment)
            rest.startsWith("attachment/") -> rest.removePrefix("attachment/").toLongOrNull()?.let { openAttachment(it, wiki, context, toaster, s, scope) }
        }
        return
    }
    val target = url.toHttpUrlOrNull()
    val base = wiki.account.baseUrl.toHttpUrlOrNull()
    if (target == null || base == null || !wiki.api.sameServer(target)) {
        openExternal(context, url)
        return
    }
    val prefix = base.pathSegments.filter { it.isNotEmpty() }
    val seg = target.pathSegments.filter { it.isNotEmpty() }.let { if (it.take(prefix.size) == prefix) it.drop(prefix.size) else it }
    val anchor = target.fragment.orEmpty()
    when {
        seg.size == 2 && seg[0] == "link" -> seg[1].toLongOrNull()?.let { go(PageRoute(it, anchor)) } ?: openExternal(context, url)
        seg.size >= 4 && seg[0] == "books" && seg[2] == "page" -> {
            val book = wiki.bookIdBySlug(seg[1])
            val page = book?.let { wiki.pageIdBySlug(it, seg[3]) }
            if (page != null) go(PageRoute(page, anchor)) else openExternal(context, url)
        }
        seg.size >= 4 && seg[0] == "books" && seg[2] == "chapter" -> {
            val chapter = wiki.bookIdBySlug(seg[1])?.let { wiki.chapterIdBySlug(it, seg[3]) }
            if (chapter != null) go(ChapterRoute(chapter)) else openExternal(context, url)
        }
        seg.size == 2 && seg[0] == "books" -> wiki.bookIdBySlug(seg[1])?.let { go(BookRoute(it)) } ?: openExternal(context, url)
        seg.size == 2 && seg[0] == "shelves" -> wiki.shelfIdBySlug(seg[1])?.let { go(ShelfRoute(it)) } ?: openExternal(context, url)
        seg.size == 2 && seg[0] == "attachments" -> seg[1].toLongOrNull()?.let { openAttachment(it, wiki, context, toaster, s, scope) }
        seg.size == 1 && seg[0] == "search" -> go(SearchRoute(target.queryParameter("term").orEmpty()))
        seg.firstOrNull() == "uploads" -> scope.launch {
            val file = withContext(Dispatchers.IO) { runCatching { wiki.images.get(url) }.getOrNull() }
            if (file != null) openFile(context, file.first, file.second, toaster, s) else openExternal(context, url)
        }
        else -> openExternal(context, url)
    }
}

private fun openAttachment(id: Long, wiki: Wiki, context: Context, toaster: Toaster, s: Strings, scope: kotlinx.coroutines.CoroutineScope) {
    scope.launch {
        try {
            val a = wiki.api.attachment(id)
            if (a.external) {
                openExternal(context, a.content)
                return@launch
            }
            val file = withContext(Dispatchers.IO) {
                val dir = File(context.cacheDir, "attachments").apply { mkdirs() }
                val name = a.name.replace(Regex("""[/\\]"""), "_").let { if (a.extension.isNotBlank() && !it.endsWith(".${a.extension}")) "$it.${a.extension}" else it }
                File(dir, name).apply { writeBytes(Base64.decode(a.content, Base64.DEFAULT)) }
            }
            val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(a.extension.lowercase()) ?: "application/octet-stream"
            openFile(context, file, mime, toaster, s)
        } catch (e: ApiException.Offline) {
            toaster.show(s["app.needs_connection"], error = true)
        } catch (e: ApiException) {
            toaster.show(s["errors.error_occurred"], error = true)
        }
    }
}

private fun openFile(context: Context, file: File, mime: String, toaster: Toaster, s: Strings) {
    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    } catch (e: ActivityNotFoundException) {
        toaster.show(s["app.no_app_for_file"], error = true)
    }
}

fun openExternal(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: ActivityNotFoundException) {
        // Nothing can open it; the tap does nothing.
    }
}

@Composable
private fun CommentDialog(title: String, onDismiss: () -> Unit, onSend: (String) -> Unit) {
    val s = LocalStrings.current
    var text by remember { mutableStateOf("") }
    BsDialog(title, onDismiss, action = s["entities.comment_save"], actionEnabled = text.isNotBlank(), onAction = {
        onSend(text)
        onDismiss()
    }) {
        Field(
            text, { text = it }, "", Modifier.padding(top = 12.dp), placeholder = s["entities.comment_placeholder"], singleLine = false, minLines = 4,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
    }
}

/** Uploads a picked file as an attachment of the page; needs the server. */
private suspend fun uploadAttachment(context: Context, wiki: Wiki, pageId: Long, uri: Uri, toaster: Toaster, s: Strings): Boolean {
    return try {
        val (name, bytes) = withContext(Dispatchers.IO) {
            val name = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: "file"
            name to (context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0))
        }
        wiki.api.uploadAttachment(pageId, name, context.contentResolver.getType(uri) ?: "application/octet-stream", bytes)
        true
    } catch (e: ApiException.Offline) {
        toaster.show(s["app.needs_connection"], error = true)
        false
    } catch (e: ApiException) {
        toaster.show(s["errors.error_occurred"], error = true)
        false
    }
}

/** BookStack's export, handed to the share sheet. */
private suspend fun exportPage(context: Context, wiki: Wiki, pageId: Long, slug: String, format: String, toaster: Toaster, s: Strings) {
    try {
        val bytes = wiki.api.export(pageId, format)
        val (ext, mime) = when (format) {
            "pdf" -> "pdf" to "application/pdf"
            "markdown" -> "md" to "text/markdown"
            "html" -> "html" to "text/html"
            else -> "txt" to "text/plain"
        }
        val file = withContext(Dispatchers.IO) {
            File(File(context.cacheDir, "exports").apply { mkdirs() }, "$slug.$ext").apply { writeBytes(bytes) }
        }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        context.startActivity(
            Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null),
        )
    } catch (e: ApiException.Offline) {
        toaster.show(s["app.needs_connection"], error = true)
    } catch (e: ApiException) {
        toaster.show(s["errors.error_occurred"], error = true)
    }
}

@Composable
private fun AttachLinkDialog(onDismiss: () -> Unit, onAdd: (String, String) -> Unit) {
    val s = LocalStrings.current
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("https://") }
    BsDialog(s["entities.attachments_link"], onDismiss, action = s["common.add"], actionEnabled = name.isNotBlank() && url.length > 8, onAction = {
        onAdd(name.trim(), url.trim())
        onDismiss()
    }) {
        Field(name, { name = it }, s["common.name"], Modifier.padding(top = 12.dp))
        Field(url, { url = it }, s["editor.url"], Modifier.padding(top = 12.dp), keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri, autoCorrectEnabled = false))
    }
}
