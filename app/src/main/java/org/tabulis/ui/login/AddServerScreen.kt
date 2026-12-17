package org.tabulis.ui.login

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.tabulis.LocalApp
import org.tabulis.R
import org.tabulis.data.Account
import org.tabulis.data.ApiException
import org.tabulis.data.BookStackApi
import org.tabulis.data.ServerTheme
import org.tabulis.data.normalizeServer
import org.tabulis.i18n.LocalStrings
import org.tabulis.ui.components.BsCard
import org.tabulis.ui.components.Field
import org.tabulis.ui.components.IconBtn
import org.tabulis.ui.components.PrimaryButton
import org.tabulis.ui.components.Spinner
import org.tabulis.ui.components.TextBtn
import org.tabulis.ui.components.TopBar
import org.tabulis.ui.theme.LocalBs

/** Connects a BookStack with an API token; with [existing] it only replaces that server's token. */
@Composable
fun AddServerScreen(existing: Account?, onDone: () -> Unit, onCancel: (() -> Unit)?) {
    val app = LocalApp.current
    val bs = LocalBs.current
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    var server by rememberSaveable { mutableStateOf(existing?.baseUrl.orEmpty()) }
    var tokenId by rememberSaveable { mutableStateOf("") }
    // Not saveable: the secret must not end up in the saved instance state.
    var secret by remember { mutableStateOf("") }
    var showSecret by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    // A problem with the address shows under the address, one with the token under the secret.
    var serverError by remember { mutableStateOf<String?>(null) }
    var tokenError by remember { mutableStateOf<String?>(null) }
    val url = normalizeServer(server)
    val insecure = url != null && url.startsWith("http://") && !Regex("""^http://(localhost|127\.|10\.|192\.168\.)""").containsMatchIn(url)

    fun connect() {
        if (url == null || tokenId.isBlank() || secret.isBlank() || busy) return
        busy = true
        serverError = null
        tokenError = null
        scope.launch {
            val api = BookStackApi(url, tokenId.trim(), secret.trim(), app.http)
            try {
                api.check()
                val info = withContext(Dispatchers.IO) { runCatching { api.system() }.getOrNull() }
                val colors = ServerTheme.fetch(app.http, url) ?: org.tabulis.data.ServerColors()
                if (existing != null && existing.baseUrl == url) {
                    app.accounts.replaceToken(existing, tokenId.trim(), secret.trim())
                    app.accounts.update(app.accounts.all.value.first { it.id == existing.id }.copy(colors = colors, name = info?.appName ?: existing.name))
                    app.accounts.select(existing.id)
                } else {
                    app.accounts.add(url, tokenId.trim(), secret.trim(), info, colors)
                }
                onDone()
            } catch (e: ApiException) {
                when (e) {
                    is ApiException.Offline -> serverError = s["app.server_unreachable"]
                    is ApiException.NotBookStack -> serverError = s["app.not_bookstack"]
                    is ApiException.Unauthorized -> tokenError = s["app.token_wrong"]
                    is ApiException.NoApiPermission -> tokenError = s.f("app.needs_api_permission", "permission" to s["settings.role_access_api"])
                    is ApiException.RateLimited -> serverError = s["app.rate_limited"]
                    else -> serverError = s["errors.error_occurred"]
                }
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxSize().background(bs.bg)) {
        TopBar(
            title = if (existing != null) s["app.change_token"] else if (onCancel == null) "Tabulis" else s["app.add_server"],
            navIcon = if (onCancel != null) R.drawable.bs_chevron_left else null,
            navLabel = s["common.back"],
            onNav = onCancel,
        )
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BsCard(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (existing == null && onCancel == null) {
                        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.ic_brand), "Tabulis", Modifier.size(48.dp))
                    }
                    Text(s["app.connect_intro"], color = bs.text, fontSize = 15.sp, lineHeight = 22.sp)
                    Field(
                        server, { server = it; serverError = null }, s["app.server_address"],
                        placeholder = "wiki.example.org",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next, autoCorrectEnabled = false),
                        hint = if (insecure) s["app.http_warning"] else null,
                        error = serverError,
                    )
                    Field(
                        tokenId, { tokenId = it; tokenError = null }, s["settings.user_api_token_id"],
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next, autoCorrectEnabled = false),
                        mono = true,
                    )
                    Field(
                        secret, { secret = it; tokenError = null }, s["settings.user_api_token_secret"],
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, autoCorrectEnabled = false),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { connect() }),
                        visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                        mono = true,
                        error = tokenError,
                        trailing = {
                            IconBtn(
                                if (showSecret) R.drawable.bs_watch_ignore else R.drawable.bs_watch,
                                if (showSecret) s["app.hide_secret"] else s["app.show_secret"],
                                bs.muted,
                            ) { showSecret = !showSecret }
                        },
                    )
                    Text(s.f("app.token_where", "account" to s["preferences.my_account"], "security" to s["preferences.auth"]), color = bs.muted, fontSize = 13.sp, lineHeight = 19.sp)
                    Spacer(Modifier.height(4.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                        if (busy) Spinner()
                        if (onCancel != null) TextBtn(s["common.cancel"], onClick = onCancel)
                        PrimaryButton(s["app.connect"], enabled = url != null && tokenId.isNotBlank() && secret.isNotBlank() && !busy) { connect() }
                    }
                }
            }
        }
    }
}
