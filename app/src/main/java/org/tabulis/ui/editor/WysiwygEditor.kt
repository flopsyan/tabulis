package org.tabulis.ui.editor

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import org.tabulis.R
import org.tabulis.data.AppJson
import org.tabulis.i18n.LocalStrings
import org.tabulis.logic.Html
import org.tabulis.ui.LocalNav
import org.tabulis.ui.components.BsIcon
import org.tabulis.ui.page.PageDocument
import org.tabulis.ui.theme.LocalBs
import java.io.File
import java.io.FileInputStream
import kotlin.coroutines.resume

/** The bridge between the editor in the WebView and the screen: the HTML, the toolbar state, commands. */
class WysiwygState {
    var initial: String = ""
    /** The editor's HTML after the last change; null until the user changed something. */
    var current by mutableStateOf<String?>(null)
    var active by mutableStateOf<Set<String>>(emptySet())
    internal var view: WebView? = null

    fun run(js: String) {
        view?.evaluateJavascript(js, null)
    }

    fun insertImage(src: String, alt: String) = run("tb.image(${q(src)}, ${q(alt)})")
    fun insertLink(url: String, text: String) = run("tb.link(${q(url)}, ${q(text)})")

    /** The final HTML straight from the editor, so the last keystrokes before Save are in it. */
    suspend fun finalHtml(): String = view?.let { v ->
        suspendCancellableCoroutine { c ->
            v.evaluateJavascript("tb.html()") { r -> c.resume(runCatching { AppJson.decodeFromString(String.serializer(), r) }.getOrNull() ?: current ?: initial) }
        }
    } ?: current ?: initial

    private fun q(s: String) = AppJson.encodeToString(String.serializer(), s)
}

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun WysiwygEditor(state: WysiwygState, imageDir: File, onImage: () -> Unit, onLink: () -> Unit, onLinkPage: () -> Unit) {
    val context = LocalContext.current
    val nav = LocalNav.current
    val bs = LocalBs.current
    val s = LocalStrings.current
    val wiki = nav.wiki
    val palette = if (bs.dark) wiki.account.colors.dark else wiki.account.colors.light
    Column(Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    settings.javaScriptEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    val main = Handler(Looper.getMainLooper())
                    addJavascriptInterface(object {
                        @JavascriptInterface
                        fun onChange(html: String) = main.post { state.current = html }.let { }

                        @JavascriptInterface
                        fun onState(json: String) = main.post {
                            state.active = runCatching { AppJson.decodeFromString(ListSerializer(String.serializer()), json).toSet() }.getOrDefault(emptySet())
                        }.let { }
                    }, "TabulisEditor")
                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                            val url = request.url.toString()
                            if (url.startsWith(IMAGE_SCHEME)) {
                                val file = File(imageDir, url.removePrefix(IMAGE_SCHEME))
                                return if (file.exists()) WebResourceResponse("image/jpeg", null, FileInputStream(file)) else null
                            }
                            if (!url.startsWith("http") || request.isForMainFrame) return null
                            val file = runCatching { runBlocking(Dispatchers.IO) { wiki.images.get(url) } }.getOrNull() ?: return null
                            return WebResourceResponse(file.second.substringBefore(';'), null, FileInputStream(file.first))
                        }

                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

                        override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                            (view.parent as? ViewGroup)?.removeView(view)
                            view.destroy()
                            return true
                        }
                    }
                    val doc = PageDocument.editor(context, Html.forEditor(state.current ?: state.initial), palette, bs.onPrimary.toArgb().toLong() and 0xFFFFFFFFL, bs.dark, s)
                    loadDataWithBaseURL(wiki.account.baseUrl + "/", doc, "text/html", "utf-8", null)
                    state.view = this
                }
            },
            onRelease = { if (state.view === it) state.view = null },
        )
        Toolbar(state, onImage, onLink, onLinkPage)
    }
}

@Composable
private fun Toolbar(state: WysiwygState, onImage: () -> Unit, onLink: () -> Unit, onLinkPage: () -> Unit) {
    val bs = LocalBs.current
    val s = LocalStrings.current
    val a = state.active
    val heading = a.firstOrNull { it.startsWith("block:h") }?.removePrefix("block:")
    Column(Modifier.fillMaxWidth().background(bs.card).navigationBarsPadding()) {
        HorizontalDivider(color = bs.border)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Tool(R.drawable.bs_ed_undo, s["editor.undo"], enabled = "undo:true" in a) { state.run("tb.undo()") }
            Tool(R.drawable.bs_ed_redo, s["editor.redo"], enabled = "redo:true" in a) { state.run("tb.redo()") }
            Tool(R.drawable.bs_ed_bold, s["editor.bold"], on = "bold" in a, toggle = true) { state.run("tb.exec('bold')") }
            Tool(R.drawable.bs_ed_italic, s["editor.italic"], on = "italic" in a, toggle = true) { state.run("tb.exec('italic')") }
            // Says what the next tap makes: paragraph, h2, h3, h4, back to paragraph.
            val nextHeading = when (heading) { null -> "editor.header_large"; "h2" -> "editor.header_medium"; "h3" -> "editor.header_small"; else -> "editor.paragraph" }
            TextTool(heading?.uppercase() ?: "H", s[nextHeading], on = heading != null) { state.run("tb.heading()") }
            Tool(R.drawable.bs_ed_list_bullet, s["editor.list_bullet"], on = "insertUnorderedList" in a, toggle = true) { state.run("tb.exec('insertUnorderedList')") }
            Tool(R.drawable.bs_ed_list_numbered, s["editor.list_numbered"], on = "insertOrderedList" in a, toggle = true) { state.run("tb.exec('insertOrderedList')") }
            Tool(R.drawable.bs_ed_link, if ("link" in a) s["editor.remove_link"] else s["editor.insert_link"], on = "link" in a) {
                if ("link" in a) state.run("tb.unlink()") else onLink()
            }
            Tool(R.drawable.bs_page, s["editor.link_selector"]) { onLinkPage() }
            Tool(R.drawable.bs_ed_image, s["editor.insert_image"]) { onImage() }
            Tool(R.drawable.bs_info, s["editor.callouts"], on = "callout" in a, toggle = true) { state.run("tb.callout()") }
            Tool(R.drawable.bs_ed_code, s["editor.inline_code"], on = "code" in a, toggle = true) { state.run("tb.code()") }
            Tool(R.drawable.bs_ed_code_block, s["editor.insert_code_block"], on = "block:pre" in a, toggle = true) { state.run("tb.codeBlock()") }
            Tool(R.drawable.bs_ed_underlined, s["editor.underline"], on = "underline" in a, toggle = true) { state.run("tb.exec('underline')") }
            Tool(R.drawable.bs_ed_strikethrough, s["editor.strikethrough"], on = "strikeThrough" in a, toggle = true) { state.run("tb.exec('strikeThrough')") }
            Tool(R.drawable.bs_ed_table, s["editor.table"]) { state.run("tb.table(${js(s["common.name"])}, ${js(s["common.description"])})") }
            Tool(R.drawable.bs_ed_details, s["editor.insert_collapsible"]) { state.run("tb.details(${js(s["common.details"])})") }
            Tool(R.drawable.bs_ed_horizontal_rule, s["editor.insert_horizontal_line"]) { state.run("tb.hr()") }
            Tool(R.drawable.bs_ed_format_clear, s["editor.clear_formatting"]) { state.run("tb.exec('removeFormat')") }
        }
    }
}

private fun js(s: String) = AppJson.encodeToString(String.serializer(), s)

@Composable
private fun Tool(icon: Int, label: String, on: Boolean = false, enabled: Boolean = true, toggle: Boolean = false, onClick: () -> Unit) {
    val bs = LocalBs.current
    // Formats are on/off states TalkBack should announce; the rest are plain actions.
    val action = if (toggle) Modifier.toggleable(value = on, enabled = enabled, role = Role.Checkbox) { onClick() }
    else Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
    Box(
        Modifier
            .width(48.dp)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(if (on) bs.accent.copy(alpha = .15f) else Color.Transparent)
            .then(action),
        contentAlignment = Alignment.Center,
    ) {
        BsIcon(icon, if (!enabled) bs.muted.copy(alpha = .4f) else if (on) bs.accent else bs.text, size = 22.dp, label = label)
    }
}

@Composable
private fun TextTool(text: String, label: String, on: Boolean, onClick: () -> Unit) {
    val bs = LocalBs.current
    Box(
        Modifier
            .width(48.dp)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(if (on) bs.accent.copy(alpha = .15f) else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (on) bs.accent else bs.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}
