package dev.valid7996.narcicgeteway.vault

import android.content.Context
import dev.valid7996.narcicgeteway.data.config.VaultFetchException

internal object NarcicVaultBridge {
    private const val ERR_PREFIX = "!ERR:"

    private val loaded: Boolean by lazy {
        runCatching {
            System.loadLibrary("narcic_vault")
            true
        }.getOrDefault(false)
    }

    fun isLoaded(): Boolean = loaded

    @JvmStatic
    private external fun a(context: Context, secret: String, socksPort: Int): String

    fun fetchVaultJson(context: Context, secret: String, socksPort: Int = 0): String? {
        if (!loaded) throw VaultFetchException("LIB")
        val trimmed = secret.trim()
        if (trimmed.isEmpty()) throw VaultFetchException("EMPTY")
        val raw = try {
            a(context.applicationContext, trimmed, socksPort)
        } catch (t: Throwable) {
            throw VaultFetchException("JNI", t)
        }
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) throw VaultFetchException("EMPTY")
        if (cleaned.startsWith(ERR_PREFIX)) {
            throw VaultFetchException(cleaned.removePrefix(ERR_PREFIX).ifBlank { "UNKNOWN" })
        }
        return raw
    }
}
