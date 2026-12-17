package org.tabulis.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.tabulis.i18n.t
import org.tabulis.ui.theme.LocalBs

/** A card in the middle: title, optional text, content, Cancel and the action at the trailing edge. */
@Composable
fun BsDialog(
    title: String,
    onDismiss: () -> Unit,
    action: String? = null,
    danger: Boolean = false,
    actionEnabled: Boolean = true,
    onAction: () -> Unit = {},
    text: String? = null,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val bs = LocalBs.current
    val cancel = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(bs.card)
                .border(1.dp, bs.border, RoundedCornerShape(6.dp))
                .padding(start = 20.dp, end = 12.dp, top = 20.dp, bottom = 10.dp),
        ) {
            Text(title, Modifier.padding(end = 8.dp).semantics { heading(); paneTitle = title }, color = bs.heading, fontSize = 18.sp, fontWeight = FontWeight.Medium)
            if (text != null) {
                Spacer(Modifier.height(8.dp))
                Text(text, Modifier.padding(end = 8.dp), color = bs.text, fontSize = 15.sp, lineHeight = 21.sp)
            }
            Column(Modifier.padding(end = 8.dp), content = content)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                // A dialog that only informs has nothing to cancel.
                TextBtn(if (action != null) t("common.cancel") else t("common.close"), Modifier.focusRequester(cancel), onClick = onDismiss)
                if (action != null) PrimaryButton(action, danger = danger, enabled = actionEnabled) { onAction() }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { cancel.requestFocus() } }
}

/** The question before something that cannot be undone; the button names what happens. */
@Composable
fun ConfirmDialog(title: String, action: String, onConfirm: () -> Unit, onDismiss: () -> Unit, text: String? = null, danger: Boolean = true) {
    BsDialog(title, onDismiss, action = action, danger = danger, text = text, onAction = {
        onDismiss()
        onConfirm()
    })
}

/** A designed single choice list (language, theme). */
@Composable
fun ChoiceDialog(title: String, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit, onDismiss: () -> Unit) {
    val bs = LocalBs.current
    BsDialog(title, onDismiss) {
        Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()).padding(top = 8.dp).selectableGroup()) {
            options.forEach { (value, label) ->
                val on = value == selected
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .selectable(on, role = Role.RadioButton) {
                            onSelect(value)
                            onDismiss()
                        }
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(20.dp).clip(CircleShape).border(2.dp, if (on) bs.accent else bs.muted, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (on) Box(Modifier.size(10.dp).clip(CircleShape).background(bs.accent))
                    }
                    Text(label, Modifier.padding(start = 14.dp), color = bs.heading, fontSize = 15.sp)
                }
            }
        }
    }
}

/** One message at a time at the bottom, with an optional action (Undo, Retry). */
class Toaster(val host: SnackbarHostState, private val scope: CoroutineScope) {
    fun show(text: String, action: String? = null, error: Boolean = false, onAction: () -> Unit = {}) {
        scope.launch {
            host.currentSnackbarData?.dismiss()
            if (host.showSnackbar(ToastVisuals(text, action, error)) == SnackbarResult.ActionPerformed) onAction()
        }
    }
}

private class ToastVisuals(override val message: String, override val actionLabel: String?, val error: Boolean) : SnackbarVisuals {
    override val withDismissAction = false
    override val duration = if (actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short
}

val LocalToaster = staticCompositionLocalOf<Toaster> { error("No toaster") }

@Composable
fun ToastHost(host: SnackbarHostState, modifier: Modifier = Modifier) {
    val bs = LocalBs.current
    SnackbarHost(host, modifier) { data: SnackbarData ->
        val error = (data.visuals as? ToastVisuals)?.error == true
        Row(
            Modifier
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(4.dp))
                // The light red keeps white text at 7.5:1 in dark mode too, where the dark theme's red would not.
                .background(if (error) Color(0xFFAB0F0E) else Color(0xFF333333))
                .semantics { liveRegion = LiveRegionMode.Polite }
                .padding(start = 16.dp, end = 4.dp)
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(data.visuals.message, Modifier.weight(1f).padding(vertical = 12.dp), color = Color.White, fontSize = 14.sp)
            data.visuals.actionLabel?.let { label -> TextBtn(label, color = if (error) Color.White else Color(0xFF8CC4F0)) { data.performAction() } }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val bs = LocalBs.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = bs.card,
        contentColor = bs.text,
        scrimColor = Color.Black.copy(alpha = .4f),
        shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp),
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 8.dp), content = content)
    }
}

/** The title at the top of a sheet, styled like a dialog's. */
@Composable
fun SheetTitle(text: String) {
    Text(
        text,
        Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 8.dp).semantics { heading() },
        color = LocalBs.current.heading,
        fontSize = 18.sp,
        fontWeight = FontWeight.Medium,
    )
}

@Composable
fun SheetRow(@DrawableRes icon: Int, text: String, color: Color? = null, iconColor: Color? = null, onClick: () -> Unit) {
    val bs = LocalBs.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        BsIcon(icon, iconColor ?: color ?: bs.muted, size = 22.dp)
        Text(text, color = color ?: bs.heading, fontSize = 15.sp)
    }
}
