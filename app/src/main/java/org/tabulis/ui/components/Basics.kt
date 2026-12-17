package org.tabulis.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.tabulis.R
import org.tabulis.data.TagDto
import org.tabulis.ui.theme.LocalBs
import org.tabulis.i18n.LocalStrings
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.error

@Composable
fun BsIcon(@DrawableRes res: Int, tint: Color, modifier: Modifier = Modifier, size: Dp = 20.dp, label: String? = null) {
    Icon(painterResource(res), label, modifier.size(size), tint = tint)
}

/** The type's name for TalkBack: the colour and shape alone say nothing to it. */
fun entityLabel(type: String): String = when (type) {
    "bookshelf", "shelf" -> "entities.shelf"
    "book" -> "entities.book"
    "chapter" -> "entities.chapter"
    else -> "entities.page"
}

@DrawableRes
fun entityIcon(type: String): Int = when (type) {
    "bookshelf", "shelf" -> R.drawable.bs_bookshelf
    "book" -> R.drawable.bs_book
    "chapter" -> R.drawable.bs_chapter
    else -> R.drawable.bs_page
}

/** A 48 dp tap target around a 24 dp icon. */
@Composable
fun IconBtn(@DrawableRes res: Int, label: String, tint: Color, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier
            .size(48.dp)
            .clip(RoundedCornerShape(24.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        BsIcon(res, if (enabled) tint else tint.copy(alpha = .4f), size = 24.dp, label = label)
    }
}

/** BookStack's header: the server's primary colour behind the status bar too. */
@Composable
fun TopBar(
    title: String,
    navIcon: Int? = null,
    navLabel: String = "",
    onNav: (() -> Unit)? = null,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val bs = LocalBs.current
    Box(Modifier.fillMaxWidth().background(bs.primary).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (navIcon != null && onNav != null) IconBtn(navIcon, navLabel, bs.onPrimary, onClick = onNav) else Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(title, color = bs.onPrimary, fontSize = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                if (!subtitle.isNullOrBlank()) Text(subtitle, color = bs.onPrimary.copy(alpha = .9f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            actions()
        }
    }
}

/** BookStack's .card: white, 4 dp corners; flat like the list cards. */
@Composable
fun BsCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val bs = LocalBs.current
    Column(
        modifier
            .clip(RoundedCornerShape(4.dp))
            .background(bs.card),
        content = content,
    )
}

/** BookStack's .button: primary background, white text, 4 dp corners. [danger] uses the negative red. */
@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, danger: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val bs = LocalBs.current
    // BookStack's dark red is too light for white text (3.4:1); the light theme's red works in both.
    val bg = if (danger) Color(0xFFAB0F0E) else bs.primary
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(if (enabled) bg else bg.copy(alpha = .5f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (danger) Color.White else bs.onPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

/** BookStack's .button.outline. */
@Composable
fun OutlineButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val bs = LocalBs.current
    val c = if (bs.dark) bs.text else bs.accent
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(4.dp))
            .border(1.dp, c.copy(alpha = if (enabled) 1f else .4f), RoundedCornerShape(4.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = c.copy(alpha = if (enabled) 1f else .4f), fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun TextBtn(text: String, modifier: Modifier = Modifier, color: Color = LocalBs.current.muted, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(4.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (enabled) color else color.copy(alpha = .5f), fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

/**
 * BookStack's form field: the label above, a bordered box that turns to the accent on focus.
 * Label, hint and error sit inside the text field's decoration, so TalkBack reads them with it.
 */
@Composable
fun Field(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    minLines: Int = 1,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    hint: String? = null,
    error: String? = null,
    mono: Boolean = false,
    trailing: @Composable (() -> Unit)? = null,
) {
    val bs = LocalBs.current
    var focused by remember { mutableStateOf(false) }
    // The plain muted grey is too faint on the dark field.
    val placeholderColor = if (bs.dark) Color(0xFFA8A8A8) else bs.muted
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = singleLine,
        minLines = minLines,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        visualTransformation = visualTransformation,
        cursorBrush = SolidColor(bs.accent),
        textStyle = TextStyle(color = bs.heading, fontSize = 15.sp, fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default),
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .semantics { if (error != null) error(error) },
        decorationBox = { inner ->
            Column {
                if (label.isNotEmpty()) {
                    Text(label, color = bs.heading, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(6.dp))
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(3.dp))
                        .background(bs.input)
                        .border(1.dp, if (error != null) bs.negative else if (focused) bs.accent else bs.inputBorder, RoundedCornerShape(3.dp)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f).heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 12.dp), contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty() && placeholder.isNotEmpty()) Text(placeholder, color = placeholderColor, fontSize = 15.sp)
                        inner()
                    }
                    trailing?.invoke()
                }
                if (error != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(error, Modifier.semantics { liveRegion = LiveRegionMode.Assertive }, color = bs.negative, fontSize = 13.sp)
                } else if (hint != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(hint, color = bs.muted, fontSize = 13.sp)
                }
            }
        },
    )
}

/** A shelf, book, chapter or page in a list: its icon and name in the entity colour. */
@Composable
fun EntityRow(
    type: String,
    name: String,
    description: String? = null,
    meta: String? = null,
    modifier: Modifier = Modifier,
    pending: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val bs = LocalBs.current
    val s = LocalStrings.current
    val color = bs.entity(type)
    Row(
        modifier
            .fillMaxWidth()
            .combinedClickable(role = Role.Button, onLongClick = onLongClick, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        // A name alone sits in the middle of the row; with more lines the icon stays by the first.
        verticalAlignment = if (description.isNullOrBlank() && meta.isNullOrBlank() && !pending) Alignment.CenterVertically else Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        BsIcon(entityIcon(type), color, Modifier.padding(top = if (description.isNullOrBlank() && meta.isNullOrBlank() && !pending) 0.dp else 2.dp), size = 22.dp, label = s[entityLabel(type)])
        Column(Modifier.weight(1f)) {
            Text(name, color = color, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!description.isNullOrBlank()) Text(description, color = bs.muted, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 20.sp)
            if (!meta.isNullOrBlank() || pending) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (pending) BsIcon(R.drawable.bs_time, bs.muted, size = 14.dp, label = s["app.not_synced_yet"])
                    if (!meta.isNullOrBlank()) Text(meta, color = bs.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** BookStack's tag boxes: name, and value in a second cell. */
@Composable
fun TagChips(tags: List<TagDto>, modifier: Modifier = Modifier) {
    if (tags.isEmpty()) return
    val bs = LocalBs.current
    androidx.compose.foundation.layout.FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        tags.forEach { tag ->
            Row(Modifier.clip(RoundedCornerShape(4.dp)).border(1.dp, if (bs.dark) Color(0xFF666666) else Color(0xFFCCCCCC), RoundedCornerShape(4.dp))) {
                Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    BsIcon(R.drawable.bs_tag, bs.muted, size = 14.dp)
                    Spacer(Modifier.width(4.dp))
                    Text(tag.name, color = bs.text, fontSize = 13.sp)
                }
                if (tag.value.isNotBlank()) {
                    Box(Modifier.background(bs.hover).padding(horizontal = 8.dp, vertical = 4.dp)) { Text(tag.value, color = bs.text, fontSize = 13.sp) }
                }
            }
        }
    }
}

@Composable
fun Spinner(modifier: Modifier = Modifier, size: Dp = 28.dp) {
    CircularProgressIndicator(modifier.size(size), color = LocalBs.current.accent, strokeWidth = 3.dp)
}

/** A line under the header: offline, syncing, a problem with the token. [announce] reads it out once. */
@Composable
fun Banner(text: String, modifier: Modifier = Modifier, error: Boolean = false, action: String? = null, announce: Boolean = true, onAction: () -> Unit = {}) {
    val bs = LocalBs.current
    Column(modifier.fillMaxWidth().background(if (error) bs.negative.copy(alpha = .12f) else bs.card)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text,
                Modifier.weight(1f).padding(vertical = 8.dp).semantics { if (announce) liveRegion = LiveRegionMode.Polite },
                color = if (error) bs.negative else bs.text,
                fontSize = 13.sp,
            )
            if (action != null) TextBtn(action, color = bs.accent, onClick = onAction)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(bs.border))
    }
}

/** A title over a card, on the cards' grid (12 dp in, 840 dp at most, centred). */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Text(
            text,
            Modifier.padding(horizontal = 12.dp).widthIn(max = 840.dp).fillMaxWidth().padding(start = 16.dp, top = 16.dp, bottom = 6.dp).semantics { heading() },
            color = LocalBs.current.heading,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
fun EmptyText(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Text(text, Modifier.padding(horizontal = 12.dp).widthIn(max = 840.dp).fillMaxWidth().padding(16.dp), color = LocalBs.current.muted, fontSize = 15.sp)
    }
}
