package org.tabulis.ui.editor

import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.tabulis.R
import org.tabulis.data.PageSummary
import org.tabulis.data.TagDto
import org.tabulis.i18n.LocalStrings
import org.tabulis.logic.Html
import org.tabulis.ui.LocalNav
import org.tabulis.ui.components.BsIcon
import org.tabulis.ui.components.Field
import org.tabulis.ui.components.IconBtn
import org.tabulis.ui.components.PrimaryButton
import org.tabulis.ui.components.Sheet
import org.tabulis.ui.page.PageDocument
import org.tabulis.ui.theme.LocalBs
import java.io.File
import java.io.FileInputStream

/** The rendered Markdown, with picked images from the draft folder and the rest from the offline store. */
@Composable
fun MarkdownPreview(markdown: String, imageDir: File, images: Map<String, String>) {
    val context = LocalContext.current
    val nav = LocalNav.current
    val bs = LocalBs.current
    val s = LocalStrings.current
    val wiki = nav.wiki
    val palette = if (bs.dark) wiki.account.colors.dark else wiki.account.colors.light
    val doc = remember(markdown, bs.dark) {
        PageDocument.preview(context, Html.markdown(markdown), palette, bs.onPrimary.toArgb().toLong() and 0xFFFFFFFFL, bs.dark, s)
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                        val url = request.url.toString()
                        if (url.startsWith(IMAGE_SCHEME)) {
                            val key = url.removePrefix(IMAGE_SCHEME)
                            val file = File(imageDir, key)
                            return if (file.exists()) WebResourceResponse(images[key] ?: "image/jpeg", null, FileInputStream(file)) else null
                        }
                        if (!url.startsWith("http")) return null
                        val file = runCatching { runBlocking(Dispatchers.IO) { wiki.images.get(url) } }.getOrNull() ?: return null
                        return WebResourceResponse(file.second.substringBefore(';'), null, FileInputStream(file.first))
                    }

                    // The preview is for looking only.
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

                    override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                        (view.parent as? ViewGroup)?.removeView(view)
                        view.destroy()
                        return true
                    }
                }
            }
        },
        update = { view ->
            if (view.tag != doc) {
                view.tag = doc
                view.loadDataWithBaseURL(wiki.account.baseUrl + "/", doc, "text/html", "utf-8", null)
            }
        },
    )
}

/** BookStack's tag editor: name and optional value per row. */
@Composable
fun TagSheet(tags: SnapshotStateList<TagDto>, onDismiss: () -> Unit) {
    val s = LocalStrings.current
    val bs = LocalBs.current
    LaunchedEffect(Unit) { if (tags.isEmpty()) tags.add(TagDto()) }
    Sheet({
        tags.removeAll { it.name.isBlank() && it.value.isBlank() }
        onDismiss()
    }) {
        org.tabulis.ui.components.SheetTitle(s["entities.tags"])
        Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            tags.forEachIndexed { i, tag ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(tag.name, { tags[i] = tag.copy(name = it) }, "", Modifier.weight(1f), placeholder = s["entities.tag_name"], keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
                    Field(tag.value, { tags[i] = tag.copy(value = it) }, "", Modifier.weight(1f), placeholder = s["entities.tag_value"], keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
                    IconBtn(R.drawable.bs_close, s["entities.tags_remove"], bs.muted) { tags.removeAt(i) }
                }
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { tags.add(TagDto()) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BsIcon(R.drawable.bs_add, bs.accent)
                Text(s["entities.tags_add"], color = bs.accent, fontSize = 15.sp)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp), horizontalArrangement = Arrangement.End) {
            PrimaryButton(s["common.close"]) {
                tags.removeAll { it.name.isBlank() && it.value.isBlank() }
                onDismiss()
            }
        }
    }
}

/** BookStack's entity link selector: pick a page, get a /link/<id> URL that survives renames. */
@Composable
fun PageLinkSheet(onDismiss: () -> Unit, onPick: (String, String) -> Unit) {
    val s = LocalStrings.current
    val bs = LocalBs.current
    val wiki = LocalNav.current.wiki
    var query by remember { mutableStateOf("") }
    var pages by remember { mutableStateOf<List<PageSummary>>(emptyList()) }
    LaunchedEffect(query) {
        pages = withContext(Dispatchers.IO) {
            if (query.isBlank()) wiki.recentPages(30)
            else wiki.searchLocal(query).filter { it.type == "page" && it.id > 0 }.map { PageSummary(it.id, 0, null, it.name, "", "", false, false) }
        }
    }
    Sheet(onDismiss) {
        org.tabulis.ui.components.SheetTitle(s["editor.link_selector"])
        Field(query, { query = it }, "", Modifier.padding(horizontal = 24.dp), placeholder = s["common.search"])
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(top = 8.dp)) {
            if (pages.none { it.id > 0 } && query.isNotBlank()) Text(s["entities.search_no_pages"], Modifier.padding(horizontal = 24.dp, vertical = 12.dp), color = bs.muted, fontSize = 15.sp)
            pages.filter { it.id > 0 }.forEach { p ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) {
                        onDismiss()
                        onPick(p.name, "${wiki.account.baseUrl}/link/${p.id}")
                    }.padding(horizontal = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    BsIcon(R.drawable.bs_page, bs.page, size = 20.dp, label = s["entities.page"])
                    Text(p.name, color = bs.page, fontSize = 15.sp)
                }
            }
        }
    }
}

/** URL and text for a link in the rich text editor. */
@Composable
fun LinkDialog(onDismiss: () -> Unit, onInsert: (String, String) -> Unit) {
    val s = LocalStrings.current
    var url by remember { mutableStateOf("https://") }
    var text by remember { mutableStateOf("") }
    org.tabulis.ui.components.BsDialog(
        s["editor.insert_link_title"], onDismiss, action = s["common.add"], actionEnabled = url.length > 8,
        onAction = {
            onInsert(url.trim(), text.trim().ifEmpty { url.trim() })
            onDismiss()
        },
    ) {
        Field(url, { url = it }, s["editor.url"], Modifier.padding(top = 12.dp), keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri, autoCorrectEnabled = false))
        Field(text, { text = it }, s["editor.text_to_display"], Modifier.padding(top = 12.dp))
    }
}
