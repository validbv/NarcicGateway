package dev.valid7996.narcicgeteway.domain.cloud

import dev.valid7996.narcicgeteway.platform.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

/**
 * Shared persistent Cloudflare account store and verification hooks.
 */
object CloudRuntime {
    private const val STORE_KEY = "cloud_accounts_v1"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true }

    @kotlin.concurrent.Volatile
    private var kvStore: KeyValueStore? = null

    private val _accounts = MutableStateFlow<List<CloudAccount>>(emptyList())
    val accounts: StateFlow<List<CloudAccount>> = _accounts.asStateFlow()

    private val _selectedId = MutableStateFlow<String?>(null)
    val selectedId: StateFlow<String?> = _selectedId.asStateFlow()

    @kotlin.concurrent.Volatile
    var verifyAndSaveAction: (suspend (token: String, email: String, label: String?) -> Result<CloudAccount>)? = null

    fun install(store: KeyValueStore) {
        kvStore = store
        val payload = store.getString(STORE_KEY)?.let { raw ->
            runCatching { json.decodeFromString(CloudAccountsPayload.serializer(), raw) }.getOrNull()
        } ?: CloudAccountsPayload()
        _accounts.value = payload.accounts
        _selectedId.value = payload.selectedAccountId?.takeIf { id -> payload.accounts.any { it.id == id } }
            ?: payload.accounts.firstOrNull()?.id
    }

    fun upsertAccount(account: CloudAccount) {
        val current = _accounts.value
        val next = if (current.any { it.accountId == account.accountId }) {
            current.map { if (it.accountId == account.accountId) account.copy(id = it.id) else it }
        } else {
            listOf(account) + current
        }
        val active = next.firstOrNull { it.accountId == account.accountId }?.id ?: account.id
        persist(next, active)
    }

    fun selectAccount(id: String) {
        if (_accounts.value.any { it.id == id }) {
            persist(_accounts.value, id)
        }
    }

    fun removeAccount(id: String) {
        val next = _accounts.value.filterNot { it.id == id }
        val active = if (_selectedId.value == id) next.firstOrNull()?.id else _selectedId.value
        persist(next, active)
    }

    fun activeAccount(): CloudAccount? =
        _accounts.value.firstOrNull { it.id == _selectedId.value } ?: _accounts.value.firstOrNull()

    private fun persist(list: List<CloudAccount>, selectedId: String?) {
        _accounts.value = list
        _selectedId.value = selectedId
        kvStore?.putString(
            STORE_KEY,
            json.encodeToString(
                CloudAccountsPayload.serializer(),
                CloudAccountsPayload(accounts = list, selectedAccountId = selectedId),
            ),
        )
    }
}
