package org.tabulis.data

import android.content.Context
import com.google.crypto.tink.Aead
import com.google.crypto.tink.integration.android.AndroidKeystore
import java.io.File

/**
 * API token secrets, AES-256-GCM under a non-exportable Keystore key in noBackupFilesDir.
 * A key lost after an OS update or a restore cannot be repaired: the value is dropped and the
 * user enters the token once more, which beats an app that crashes on every start.
 */
class SecretStore(context: Context) {
    private val dir = File(context.noBackupFilesDir, "secrets")
    private var aead: Aead? = null

    @Synchronized
    private fun aead(): Aead = aead ?: run {
        if (!AndroidKeystore.hasKey(ALIAS)) AndroidKeystore.generateNewAes256GcmKey(ALIAS)
        AndroidKeystore.getAead(ALIAS).also { aead = it }
    }

    @Synchronized
    fun get(key: String): String? {
        val file = File(dir, "$key.bin")
        if (!file.exists()) return null
        return try {
            aead().decrypt(file.readBytes(), key.toByteArray()).decodeToString()
        } catch (e: Exception) {
            file.delete()
            null
        }
    }

    @Synchronized
    fun put(key: String, value: String?) {
        val file = File(dir, "$key.bin")
        if (value == null) {
            file.delete()
            return
        }
        try {
            dir.mkdirs()
            val tmp = File(dir, "$key.tmp")
            tmp.writeBytes(aead().encrypt(value.encodeToByteArray(), key.toByteArray()))
            tmp.renameTo(file)
        } catch (e: Exception) {
            // Without a working Keystore the secret lives in memory only, see Accounts.
            file.delete()
        }
    }

    private companion object {
        const val ALIAS = "tabulis_secret_key"
    }
}

