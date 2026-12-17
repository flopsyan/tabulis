package org.tabulis.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.tabulis.BuildConfig
import org.tabulis.LocalApp
import org.tabulis.R
import org.tabulis.data.Account
import org.tabulis.i18n.LocalStrings
import org.tabulis.i18n.Strings
import org.tabulis.ui.AddServerRoute
import org.tabulis.ui.LocalNav
import org.tabulis.ui.Screen
import org.tabulis.ui.ServerLogo
import org.tabulis.ui.browse.CardRow
import org.tabulis.ui.components.BsDialog
import org.tabulis.ui.components.ChoiceDialog
import org.tabulis.ui.components.ConfirmDialog
import org.tabulis.ui.components.IconBtn
import org.tabulis.ui.components.SectionTitle
import org.tabulis.ui.page.openExternal
import org.tabulis.ui.theme.LocalBs

@Composable
fun SettingsScreen() {
    val app = LocalApp.current
    val nav = LocalNav.current
    val s = LocalStrings.current
    val bs = LocalBs.current
    val context = LocalContext.current
    val theme by app.settings.theme.collectAsStateWithLifecycle()
    val language by app.settings.language.collectAsStateWithLifecycle()
    val offlineImages by app.settings.offlineImages.collectAsStateWithLifecycle()
    val newEditor by app.settings.newPageEditor.collectAsStateWithLifecycle()
    val accounts by app.accounts.all.collectAsStateWithLifecycle()
    var pick by remember { mutableStateOf<String?>(null) }
    var remove by remember { mutableStateOf<Account?>(null) }
    var licenses by remember { mutableStateOf(false) }

    val themes = listOf("system" to s["app.theme_system"], "light" to s["common.light_mode"], "dark" to s["common.dark_mode"])
    val languages = listOf("system" to s["app.language_system"]) + Strings.LANGUAGES.map { it to s["settings.language_select.$it"] }
    val editors = listOf("markdown" to "Markdown", "wysiwyg" to "WYSIWYG")

    Screen(title = s["app.settings"]) {
        LazyColumn {
            item { SectionTitle(s["app.appearance"]) }
            item { CardRow(0, 2, 16.dp) { ValueRow(s["app.theme"], themes.first { it.first == theme }.second) { pick = "theme" } } }
            item { CardRow(1, 2, 16.dp) { ValueRow(s["settings.users_preferred_language"], languages.firstOrNull { it.first == language }?.second ?: language) { pick = "language" } } }

            item { SectionTitle(s["app.editing"]) }
            item { CardRow(0, 1, 16.dp) { ValueRow(s["app.new_page_editor"], editors.first { it.first == newEditor }.second) { pick = "editor" } } }

            item { SectionTitle(s["app.offline_section"]) }
            item {
                CardRow(0, 1) {
                    SwitchRow(s["app.offline_images"], s["app.offline_images_hint"], offlineImages) { app.settings.setOfflineImages(it) }
                }
            }

            item { SectionTitle(s["app.servers"]) }
            items(accounts.size) { i ->
                val a = accounts[i]
                CardRow(i, accounts.size) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        ServerLogo(a, Modifier.size(24.dp))
                        Spacer(Modifier.size(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(a.name.ifBlank { "BookStack" }, color = bs.heading, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(listOf(org.tabulis.ui.serverLabel(a, accounts), a.version).filter { it.isNotBlank() }.joinToString("  "), color = bs.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconBtn(R.drawable.bs_edit, s["app.change_token"], bs.muted) { nav.go(AddServerRoute(a.id)) }
                        IconBtn(R.drawable.bs_delete, s["app.remove_server"], bs.muted) { remove = a }
                    }
                }
            }

            item { SectionTitle(s["app.about"]) }
            item { CardRow(0, 3, 16.dp) { ValueRow("Tabulis", BuildConfig.VERSION_NAME, null) } }
            item { CardRow(1, 3, 16.dp) { ValueRow(s["app.source_code"], "github.com/flopsyan/tabulis") { openExternal(context, "https://github.com/flopsyan/tabulis") } } }
            item { CardRow(2, 3, 16.dp) { ValueRow(s["app.licenses"], "Apache-2.0, MIT") { licenses = true } } }
            item { Spacer(Modifier.height(48.dp)) }
        }
    }

    when (pick) {
        "theme" -> ChoiceDialog(s["app.theme"], themes, theme, { app.settings.setTheme(it) }) { pick = null }
        "language" -> ChoiceDialog(s["settings.users_preferred_language"], languages, language, { app.settings.setLanguage(it) }) { pick = null }
        "editor" -> ChoiceDialog(s["app.new_page_editor"], editors, newEditor, { app.settings.setNewPageEditor(it) }) { pick = null }
    }
    remove?.let { a ->
        // Unsent changes go with the server's data; say so when there are any.
        val pending = app.wiki(a)?.status?.value?.pending ?: 0
        val name = a.name.ifBlank { a.baseUrl }
        ConfirmDialog(
            s["app.remove_server"], s["common.remove"],
            text = if (pending > 0) s.count("app.remove_server_pending", pending, "name" to name) else s.f("app.remove_server_text", "name" to name),
            onConfirm = { app.removeAccount(a) },
            onDismiss = { remove = null },
        )
    }
    if (licenses) BsDialog(s["app.licenses"], { licenses = false }, text = s["app.licenses_text"])
}

@Composable
private fun ValueRow(label: String, value: String, onClick: (() -> Unit)?) {
    val bs = LocalBs.current
    Column(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(label, color = bs.heading, fontSize = 15.sp)
        Text(value, color = bs.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SwitchRow(label: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val bs = LocalBs.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = bs.heading, fontSize = 15.sp)
            Text(hint, color = bs.muted, fontSize = 13.sp, lineHeight = 18.sp)
        }
        Spacer(Modifier.size(12.dp))
        Switch(
            checked, null,
            colors = SwitchDefaults.colors(checkedTrackColor = bs.accent, checkedThumbColor = bs.onAccent, uncheckedTrackColor = bs.hover, uncheckedThumbColor = bs.muted, uncheckedBorderColor = bs.muted),
        )
    }
}
