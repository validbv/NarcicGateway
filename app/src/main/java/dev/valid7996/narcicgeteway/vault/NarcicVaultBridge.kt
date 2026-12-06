package dev.valid7996.narcicgeteway.vault

import android.content.Context

internal object NarcicVaultBridge {
    private val loaded: Boolean by lazy {
        runCatching {
            System.loadLibrary("narcic_vault")
            true
        }.getOrDefault(false)
    }

    @JvmStatic
    private external fun a(context: Context): String

    fun fetchVaultJson(context: Context): String? {
        if (!loaded) return null
        return runCatching { a(context.applicationContext) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
    }
}
