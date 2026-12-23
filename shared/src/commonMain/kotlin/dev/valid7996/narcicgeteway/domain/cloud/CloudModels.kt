package dev.valid7996.narcicgeteway.domain.cloud

import kotlinx.serialization.Serializable

/**
 * Shared Cloudflare account entry used by Telegram Proxy Builder (Workers/Pages/Custom Domain)
 * across Android and Desktop.
 */
@Serializable
data class CloudAccount(
    val id: String,
    val name: String,
    val email: String = "",
    val token: String,
    val accountId: String,
    val authScheme: String = "bearer",
    val workersSubdomain: String? = null,
    val addedAt: Long = 0L,
)

@Serializable
data class CloudAccountsPayload(
    val accounts: List<CloudAccount> = emptyList(),
    val selectedAccountId: String? = null,
)

object CloudAuth {
    private val GLOBAL_KEY = Regex("^[0-9a-f]{37}$")

    fun isGlobalKey(token: String, email: String): Boolean =
        email.isNotBlank() && GLOBAL_KEY.matches(token.trim())

    fun useBearer(account: CloudAccount): Boolean = when (account.authScheme.lowercase()) {
        "bearer" -> true
        "global" -> false
        else -> !isGlobalKey(account.token, account.email)
    }

    fun authHeaders(token: String, email: String, forcedScheme: String? = null): Map<String, String> {
        val bearer = when (forcedScheme?.lowercase()) {
            "bearer" -> true
            "global" -> false
            else -> !isGlobalKey(token, email)
        }
        return if (bearer) {
            mapOf("Authorization" to "Bearer ${token.trim()}")
        } else {
            mapOf(
                "X-Auth-Email" to email.trim(),
                "X-Auth-Key" to token.trim(),
            )
        }
    }

    fun authHeaders(account: CloudAccount): Map<String, String> =
        authHeaders(account.token, account.email, account.authScheme)
}
