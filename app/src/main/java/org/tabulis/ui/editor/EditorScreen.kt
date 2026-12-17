package org.tabulis.ui.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.tabulis.R
import org.tabulis.data.Draft
import org.tabulis.data.Drafts
import org.tabulis.data.Page
import org.tabulis.data.TagDto
import org.tabulis.i18n.LocalStrings
import org.tabulis.logic.MdEdit
import org.tabulis.ui.EditorRoute
import org.tabulis.ui.LocalNav
import org.tabulis.ui.PageRoute
import org.tabulis.ui.components.BsIcon
import org.tabulis.ui.components.ConfirmDialog
import org.tabulis.ui.components.IconBtn
import org.tabulis.ui.components.LocalToaster
import org.tabulis.ui.components.Spinner
import org.tabulis.ui.components.TextBtn
import org.tabulis.ui.components.TopBar
import org.tabulis.ui.theme.LocalBs
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/** Images picked in the editor are named tabulis-image:<key> until saving turns them into data URIs, which BookStack stores as gallery images. */
const val IMAGE_SCHEME = Drafts.IMAGE_SCHEME

/**
 * Edit or create a page. Markdown pages get the Markdown editor; HTML pages ([EditorRoute.wysiwyg])
 * the rich text editor. Saving goes through the outbox, so it works offline.
 */
@OptIn(FlowPreview::class, ExperimentalFoundationApi::class)
@Composable
fun EditorScreen(route: EditorRoute) {
    val nav = LocalNav.current
    val s = LocalStrings.current
    val bs = LocalBs.current
    val toaster = LocalToaster.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val wiki = nav.wiki
    val drafts = wiki.drafts
    val draftKey = if (route.pageId != 0L) "page_${wiki.current(route.pageId)}" else "new_${route.bookId}_${route.chapterId}"

    var loaded by remember { mutableStateOf(false) }
    var start by remember { mutableStateOf<Page?>(null) }
    var markdown by remember { mutableStateOf(!route.wysiwyg) }
    val title = rememberTextFieldState()
    val content = rememberTextFieldState()
    val tags = remember { mutableStateListOf<TagDto>() }
    val images = remember { mutableStateMapOf<String, String>() }
    var original by remember { mutableStateOf(Draft("", "", emptyList())) }
    var preview by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var tagSheet by remember { mutableStateOf(false) }
    var linkSheet by remember { mutableStateOf(false) }
    var linkDialog by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    // Set when leaving: the draft writer must not put back a draft that saving or discarding just removed.
    var closing by remember { mutableStateOf(false) }
    val html = remember { WysiwygState() }

    LaunchedEffect(route) {
        val page = if (route.pageId != 0L) withContext(Dispatchers.IO) { wiki.page(wiki.current(route.pageId)) } else null
        start = page
        if (page != null) markdown = page.isMarkdown
        val base = Draft(page?.name.orEmpty(), if (page == null) "" else if (page.isMarkdown) page.markdown.orEmpty() else page.rawHtml ?: page.html.orEmpty(), page?.tags.orEmpty())
        original = base
        val draft = withContext(Dispatchers.IO) { drafts.load(draftKey) }
        // A restored draft is checked against the version it was written on, not today's.
        if (page != null && draft != null && draft.baseRev >= 0) start = page.copy(revisionCount = draft.baseRev, markdown = draft.baseMarkdown, rawHtml = draft.baseHtml)
        val use = draft ?: base
        title.setTextAndPlaceCursorAtEnd(use.name)
        content.setTextAndPlaceCursorAtEnd(use.text)
        content.undoState.clearHistory()
        tags.clear(); tags.addAll(use.tags)
        images.clear(); images.putAll(use.images)
        html.initial = use.text
        if (draft != null && draft != base) toaster.show(s["app.draft_restored"])
        loaded = true
    }

    fun currentText(): String = if (markdown) content.text.toString() else html.current ?: html.initial
    fun currentDraft() = Draft(
        title.text.toString(), currentText(), tags.toList(), images.toMap(),
        baseRev = start?.revisionCount ?: -1, baseMarkdown = start?.markdown, baseHtml = start?.rawHtml ?: start?.html,
    )
    fun dirty() = loaded && currentDraft().let { it.name != original.name || it.text != original.text || it.tags != original.tags }

    // A copy on disk a second after each change.
    LaunchedEffect(loaded) {
        if (!loaded) return@LaunchedEffect
        combine(snapshotFlow { title.text.toString() }, snapshotFlow { content.text.toString() }, snapshotFlow { tags.toList() }, snapshotFlow { html.current }) { _, _, _, _ -> }
            .drop(1).debounce(1000).collect {
                if (closing) return@collect
                val d = currentDraft()
                withContext(Dispatchers.IO) { if (dirty()) drafts.save(draftKey, d) else drafts.delete(draftKey) }
            }
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val key = withContext(Dispatchers.IO) { importImage(context, uri, drafts.imageDir) }
            if (key == null) {
                toaster.show(s["app.image_failed"], error = true)
                return@launch
            }
            images[key.first] = key.second
            val name = s["app.image"]
            if (markdown) content.apply(MdEdit::insert, "![$name]($IMAGE_SCHEME${key.first})") else html.insertImage("$IMAGE_SCHEME${key.first}", name)
        }
    }

    fun save() {
        val name = title.text.toString().trim().ifEmpty { s["entities.pages_initial_name"] }
        saving = true
        closing = true
        scope.launch {
            // Pictures stay tabulis-image:<key> here; the outbox turns them into data only when sending.
            val text = if (markdown) content.text.toString() else html.finalHtml()
            val pictures = images.filterKeys { text.contains(IMAGE_SCHEME + it) }
            val tagList = tags.filter { it.name.isNotBlank() }.map { TagDto(it.name.trim(), it.value.trim()) }
            val p = start
            if (p == null) {
                val id = wiki.createPage(route.bookId, route.chapterId.takeIf { it != 0L }, name, if (markdown) text else null, if (markdown) null else text, tagList, pictures)
                withContext(Dispatchers.IO) { drafts.delete(draftKey, keepImages = true) }
                nav.replace(PageRoute(id))
            } else {
                wiki.updatePage(
                    p.id,
                    name = name.takeIf { it != p.name },
                    markdown = if (markdown) text else null,
                    html = if (markdown) null else text,
                    tags = tagList.takeIf { it != p.tags },
                    base = p,
                    images = pictures,
                )
                withContext(Dispatchers.IO) { drafts.delete(draftKey, keepImages = true) }
                nav.back()
            }
        }
    }

    // While saving, back is swallowed: leaving would cancel the save halfway.
    BackHandler(enabled = loaded) {
        if (saving) return@BackHandler
        if (dirty()) confirmDiscard = true else nav.back()
    }

    Column(Modifier.fillMaxSize().background(bs.bg).imePadding()) {
        TopBar(
            title = if (start == null) s["entities.pages_new"] else s["entities.pages_editing_page"],
            navIcon = R.drawable.bs_close,
            navLabel = s["common.cancel"],
            onNav = { if (dirty()) confirmDiscard = true else nav.back() },
            actions = {
                IconBtn(R.drawable.bs_tag, s["entities.tags"], bs.onPrimary) { tagSheet = true }
                if (saving) Spinner(Modifier.padding(horizontal = 12.dp), size = 22.dp)
                else TextBtn(s["common.save"], color = bs.onPrimary, enabled = loaded) { save() }
            },
        )
        if (!loaded) return@Column
        // BookStack's title field above the editor.
        Box(Modifier.fillMaxWidth().background(bs.card).padding(horizontal = 16.dp, vertical = 12.dp)) {
            BasicTextField(
                state = title,
                textStyle = TextStyle(color = bs.heading, fontSize = 22.sp),
                cursorBrush = SolidColor(bs.accent),
                lineLimits = androidx.compose.foundation.text.input.TextFieldLineLimits.SingleLine,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
                decorator = { inner ->
                    Box {
                        if (title.text.isEmpty()) Text(s["entities.pages_title"], color = bs.muted, fontSize = 22.sp)
                        inner()
                    }
                },
            )
        }
        HorizontalDivider(color = bs.border)
        if (markdown) {
            Tabs(preview, s["entities.pages_md_editor"], s["entities.pages_md_preview"]) { preview = it }
            Box(Modifier.weight(1f).fillMaxWidth().background(bs.card)) {
                if (preview) MarkdownPreview(content.text.toString(), drafts.imageDir, images)
                else BasicTextField(
                    state = content,
                    textStyle = TextStyle(color = bs.heading, fontSize = 15.sp, fontFamily = FontFamily.Monospace, lineHeight = 22.sp),
                    cursorBrush = SolidColor(bs.accent),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
                    scrollState = rememberScrollState(),
                )
            }
            if (!preview) MarkdownToolbar(
                content = content,
                onImage = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                onLinkPage = { linkSheet = true },
            )
        } else {
            Box(Modifier.weight(1f).fillMaxWidth().background(bs.card)) {
                WysiwygEditor(
                    html, drafts.imageDir,
                    onImage = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    onLink = { linkDialog = true },
                    onLinkPage = { linkSheet = true },
                )
            }
        }
    }

    if (confirmDiscard) ConfirmDialog(
        s["app.discard_changes"], s["app.discard"], text = s["app.discard_changes_text"],
        onConfirm = {
            closing = true
            scope.launch {
                withContext(Dispatchers.IO) { drafts.delete(draftKey) }
                nav.back()
            }
        },
        onDismiss = { confirmDiscard = false },
    )
    if (tagSheet) TagSheet(tags) { tagSheet = false }
    if (linkDialog) LinkDialog(onDismiss = { linkDialog = false }) { url, text -> html.insertLink(url, text) }
    if (linkSheet) PageLinkSheet(onDismiss = { linkSheet = false }) { name, url ->
        if (markdown) content.apply(MdEdit::insert, "[$name]($url)") else html.insertLink(url, name)
    }
}

/** Applies a [MdEdit] function to the text field, keeping undo. */
fun TextFieldState.apply(op: (MdEdit.Edit) -> MdEdit.Edit) {
    val sel = selection
    val r = op(MdEdit.Edit(text.toString(), sel.min, sel.max))
    edit {
        replace(0, length, r.text)
        selection = TextRange(r.start, r.end)
    }
}

fun TextFieldState.apply(op: (MdEdit.Edit, String) -> MdEdit.Edit, arg: String) = apply { op(it, arg) }

@Composable
private fun Tabs(preview: Boolean, editor: String, previewLabel: String, onChange: (Boolean) -> Unit) {
    val bs = LocalBs.current
    Row(Modifier.fillMaxWidth().background(bs.card).selectableGroup()) {
        listOf(false to editor, true to previewLabel).forEach { (value, label) ->
            val on = value == preview
            Column(
                Modifier.weight(1f).heightIn(min = 48.dp).selectable(on, role = Role.Tab) { onChange(value) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(label, color = if (on) bs.accent else bs.muted, fontSize = 14.sp, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal)
                Spacer(Modifier.height(6.dp))
                Box(Modifier.width(48.dp).height(2.dp).background(if (on) bs.accent else bs.card))
            }
        }
    }
    HorizontalDivider(color = bs.border)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MarkdownToolbar(content: TextFieldState, onImage: () -> Unit, onLinkPage: () -> Unit) {
    val bs = LocalBs.current
    val s = LocalStrings.current
    Column(Modifier.fillMaxWidth().background(bs.card).navigationBarsPadding()) {
        HorizontalDivider(color = bs.border)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val tint = bs.text
            IconBtn(R.drawable.bs_ed_undo, s["editor.undo"], tint, enabled = content.undoState.canUndo) { content.undoState.undo() }
            IconBtn(R.drawable.bs_ed_redo, s["editor.redo"], tint, enabled = content.undoState.canRedo) { content.undoState.redo() }
            IconBtn(R.drawable.bs_ed_bold, s["editor.bold"], tint) { content.apply { MdEdit.wrap(it, "**", "**", s["editor.bold"]) } }
            IconBtn(R.drawable.bs_ed_italic, s["editor.italic"], tint) { content.apply { MdEdit.wrap(it, "*", "*", s["editor.italic"]) } }
            HeadingButton(tint, nextHeadingLabel(content.text.toString(), content.selection.min)) { content.apply(MdEdit::cycleHeading) }
            IconBtn(R.drawable.bs_ed_list_bullet, s["editor.list_bullet"], tint) { content.apply(MdEdit::linePrefix, "- ") }
            IconBtn(R.drawable.bs_ed_list_numbered, s["editor.list_numbered"], tint) { content.apply(MdEdit::linePrefix, "1. ") }
            IconBtn(R.drawable.bs_ed_list_check, s["editor.list_task"], tint) { content.apply(MdEdit::linePrefix, "- [ ] ") }
            IconBtn(R.drawable.bs_ed_link, s["editor.insert_link"], tint) { content.apply { MdEdit.wrap(it, "[", "](https://)", s["app.link_text"]) } }
            IconBtn(R.drawable.bs_page, s["editor.link_selector"], tint) { onLinkPage() }
            IconBtn(R.drawable.bs_ed_image, s["editor.insert_image"], tint) { onImage() }
            IconBtn(R.drawable.bs_info, s["editor.callouts"], tint) { content.apply(MdEdit::cycleCallout) }
            IconBtn(R.drawable.bs_ed_code, s["editor.inline_code"], tint) { content.apply { MdEdit.wrap(it, "`", "`", "code") } }
            IconBtn(R.drawable.bs_ed_code_block, s["editor.insert_code_block"], tint) { content.apply(MdEdit::codeBlock) }
            IconBtn(R.drawable.bs_ed_strikethrough, s["editor.strikethrough"], tint) { content.apply { MdEdit.wrap(it, "~~", "~~", s["editor.strikethrough"]) } }
            IconBtn(R.drawable.bs_ed_table, s["editor.table"], tint) { content.apply { MdEdit.table(it, s["common.name"], s["common.description"]) } }
            IconBtn(R.drawable.bs_ed_horizontal_rule, s["editor.insert_horizontal_line"], tint) { content.apply { MdEdit.block(it, "---") } }
        }
    }
}

@Composable
private fun HeadingButton(tint: androidx.compose.ui.graphics.Color, labelKey: String, onClick: () -> Unit) {
    val s = LocalStrings.current
    // The button cycles paragraph, large, medium, small header; TalkBack hears what the next tap makes.
    Box(
        Modifier.heightIn(min = 48.dp).width(48.dp).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = s[labelKey] },
        contentAlignment = Alignment.Center,
    ) {
        Text("H", color = tint, fontSize = 19.sp, fontWeight = FontWeight.Bold)
    }
}

/** The label for what the heading button turns the caret's line into next. */
private fun nextHeadingLabel(text: String, caret: Int): String {
    val start = if (caret <= 0) 0 else text.lastIndexOf('\n', caret - 1) + 1
    val level = Regex("^(#{1,6}) ").find(text.substring(start.coerceAtMost(text.length)))?.groupValues?.get(1)?.length ?: 0
    return when (level) {
        0 -> "editor.header_large"
        2 -> "editor.header_medium"
        3 -> "editor.header_small"
        else -> "editor.paragraph"
    }
}

/** Reads a picked picture, scales it to 1920 px on the long edge and keeps it as JPEG (PNG and GIF stay as they are). */
private fun importImage(context: android.content.Context, uri: Uri, dir: File): Pair<String, String>? = runCatching {
    val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
    val key = UUID.randomUUID().toString()
    dir.mkdirs()
    // Small PNGs (screenshots) stay sharp; bigger ones would trip a proxy's upload limit, so they become JPEG.
    if (mime == "image/gif" || mime == "image/png" && bytes.size < 700_000) {
        File(dir, key).writeBytes(bytes)
        return key to mime
    }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1920) sample *= 2
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    val rotated = rotateByExif(context, uri, decoded)
    val scale = 1920f / maxOf(rotated.width, rotated.height)
    val out = if (scale < 1f) Bitmap.createScaledBitmap(rotated, (rotated.width * scale).toInt(), (rotated.height * scale).toInt(), true) else rotated
    val buffer = ByteArrayOutputStream()
    out.compress(Bitmap.CompressFormat.JPEG, 85, buffer)
    File(dir, key).writeBytes(buffer.toByteArray())
    key to "image/jpeg"
}.getOrNull()

private fun rotateByExif(context: android.content.Context, uri: Uri, bitmap: Bitmap): Bitmap {
    val degrees = runCatching {
        context.contentResolver.openInputStream(uri)?.use {
            when (androidx.exifinterface.media.ExifInterface(it).getAttributeInt(androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION, 1)) {
                androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } ?: 0f
    }.getOrDefault(0f)
    if (degrees == 0f) return bitmap
    val m = android.graphics.Matrix().apply { postRotate(degrees) }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
}
