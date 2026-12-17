package org.tabulis.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.util.UUID

/** One BookStack server with one API token. The secret lives in [SecretStore], never here. */
@Serializable
data class Account(
    val id: String,
    val baseUrl: String,
    val tokenId: String,
    val name: String = "",
    val logo: String? = null,
    val version: String = "",
    val colors: ServerColors = ServerColors(),
)

class Accounts(context: Context, private val secrets: SecretStore) {
    private val prefs = context.getSharedPreferences("accounts", Context.MODE_PRIVATE)
    // A Keystore that fails to write leaves the secret here for this process only.
    private val memorySecrets = HashMap<String, String>()

    private val _all = MutableStateFlow(load())
    val all: StateFlow<List<Account>> = _all

    private val _current = MutableStateFlow(_all.value.firstOrNull { it.id == prefs.getString("current", null) } ?: _all.value.firstOrNull())
    val current: StateFlow<Account?> = _current

    private fun load(): List<Account> = runCatching {
        AppJson.decodeFromString(ListSerializer(Account.serializer()), prefs.getString("list", "[]") ?: "[]")
    }.getOrDefault(emptyList())

    private fun save(list: List<Account>) {
        prefs.edit().putString("list", AppJson.encodeToString(ListSerializer(Account.serializer()), list)).apply()
        _all.value = list
    }

    fun secret(account: Account): String? = memorySecrets[account.id] ?: secrets.get("token_${account.id}")

    fun add(baseUrl: String, tokenId: String, secret: String, info: SystemInfo?, colors: ServerColors): Account {
        val existing = _all.value.firstOrNull { it.baseUrl.equals(baseUrl, true) && it.tokenId == tokenId }
        val account = Account(
            id = existing?.id ?: UUID.randomUUID().toString(),
            baseUrl = baseUrl,
            tokenId = tokenId,
            name = info?.appName.orEmpty(),
            logo = info?.appLogo,
            version = info?.version.orEmpty(),
            colors = colors,
        )
        secrets.put("token_${account.id}", secret)
        if (secrets.get("token_${account.id}") == null) memorySecrets[account.id] = secret
        save(_all.value.filter { it.id != account.id } + account)
        select(account.id)
        return account
    }

    fun update(account: Account) {
        save(_all.value.map { if (it.id == account.id) account else it })
        if (_current.value?.id == account.id) _current.value = account
    }

    fun replaceToken(account: Account, tokenId: String, secret: String) {
        secrets.put("token_${account.id}", secret)
        if (secrets.get("token_${account.id}") == null) memorySecrets[account.id] = secret
        update(account.copy(tokenId = tokenId))
    }

    fun select(id: String?) {
        prefs.edit().putString("current", id).apply()
        _current.value = _all.value.firstOrNull { it.id == id }
    }

    fun remove(account: Account) {
        secrets.put("token_${account.id}", null)
        memorySecrets.remove(account.id)
        save(_all.value.filter { it.id != account.id })
        if (_current.value?.id == account.id) select(_all.value.firstOrNull()?.id)
    }
}
