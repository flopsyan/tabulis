package org.tabulis

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import org.tabulis.data.Account
import org.tabulis.data.Accounts
import org.tabulis.data.SecretStore
import org.tabulis.data.ServerTheme
import org.tabulis.data.Settings
import org.tabulis.data.SyncWorker
import org.tabulis.data.Wiki
import org.tabulis.data.newHttpClient
import org.tabulis.i18n.Strings

class TabulisApp : Application() {
    lateinit var settings: Settings
    lateinit var accounts: Accounts
    lateinit var http: OkHttpClient
    // A failed background job (a database error during a sync) must not take the app down with it.
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + kotlinx.coroutines.CoroutineExceptionHandler { _, e ->
        android.util.Log.e("Tabulis", "background job failed", e)
    })

    private val _strings = MutableStateFlow<Strings?>(null)
    val strings: StateFlow<Strings?> = _strings

    private val wikis = HashMap<String, Wiki>()
    private var lastForeground = 0L

    override fun onCreate() {
        super.onCreate()
        settings = Settings(this)
        accounts = Accounts(this, SecretStore(this))
        http = newHttpClient()
        _strings.value = Strings.load(this, settings.language.value)
        scope.launch {
            settings.language.drop(1).collect { _strings.value = Strings.load(this@TabulisApp, it) }
        }
        SyncWorker.schedulePeriodic(this)

        // Waiting changes go out the moment a network is back.
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                    accounts.current.value?.let { wiki(it) }?.takeIf { it.status.value.offline || it.status.value.pending > 0 }?.requestSync()
                }
            }
        })
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                // Back in the app after a while: the web may have changed meanwhile.
                val now = System.currentTimeMillis()
                if (now - lastForeground > 30_000) accounts.current.value?.let { wiki(it) }?.requestSync()
                lastForeground = now
            }
        })
    }

    /** The wiki of [account]; null when its secret is gone (Keystore reset), so the token must be entered again. */
    @Synchronized
    fun wiki(account: Account): Wiki? {
        // A new look (colours, name) keeps the wiki; only another server or token needs a new one.
        wikis[account.id]?.let { if (it.account.baseUrl == account.baseUrl && it.account.tokenId == account.tokenId) return it }
        val secret = accounts.secret(account) ?: return null
        val strings = { _strings.value ?: Strings.load(this, settings.language.value) }
        return Wiki(this, account, secret, http, settings, scope) { name -> strings().f("app.conflict_copy", "name" to name) }
            .also { wikis[account.id] = it }
    }

    /** Re-reads the server's colours, name and logo; called on each start of a sync from the UI. */
    fun refreshServerLook(account: Account) {
        scope.launch(Dispatchers.IO) {
            val wiki = wiki(account) ?: return@launch
            val colors = ServerTheme.fetch(http, account.baseUrl)
            val info = runCatching { wiki.api.system() }.getOrNull()
            val current = accounts.all.value.firstOrNull { it.id == account.id } ?: return@launch
            val updated = current.copy(
                colors = colors ?: current.colors,
                name = info?.appName ?: current.name,
                logo = info?.appLogo ?: current.logo,
                version = info?.version ?: current.version,
            )
            if (updated != current) accounts.update(updated)
        }
    }

    @Synchronized
    fun removeAccount(account: Account) {
        (wikis[account.id] ?: wiki(account))?.wipe(this)
        wikis.remove(account.id)
        accounts.remove(account)
    }
}

val LocalApp = staticCompositionLocalOf<TabulisApp> { error("No app") }
