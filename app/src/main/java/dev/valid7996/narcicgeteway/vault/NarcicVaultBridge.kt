package dev.valid7996.narcicgeteway.vault

import android.content.Context

internal object NarcicVaultBridge {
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
        if (!loaded) return null
        val trimmed = secret.trim()
        if (trimmed.isEmpty()) return null
        return runCatching { a(context.applicationContext, trimmed, socksPort) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
    }
}
