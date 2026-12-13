package dev.valid7996.narcicgeteway.domain.tgproxy

import dev.valid7996.narcicgeteway.platform.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.security.MessageDigest

/**
 * Shared persistent state & action bridge for Cloudflare-backed Telegram WEB proxy services
 * (`tg://webproxy`), usable from Android & Desktop UI.
 */
object TgProxyRuntime {
    private const val STORE_KEY = "tgproxy_store_v1"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true }

    @kotlin.concurrent.Volatile
    private var kvStore: KeyValueStore? = null

    private val _services = MutableStateFlow<List<TgService>>(emptyList())
    val services: StateFlow<List<TgService>> = _services.asStateFlow()

    private val _warnedTerms = MutableStateFlow(false)
    val warnedTerms: StateFlow<Boolean> = _warnedTerms.asStateFlow()

    private val _progress = MutableStateFlow<TgProgress?>(null)
    val progress: StateFlow<TgProgress?> = _progress.asStateFlow()

    private val _notice = MutableStateFlow<TgNotice?>(null)
    val notice: StateFlow<TgNotice?> = _notice.asStateFlow()

    private val _orphans = MutableStateFlow<List<TgOrphan>>(emptyList())
    val orphans: StateFlow<List<TgOrphan>> = _orphans.asStateFlow()

    private val _zones = MutableStateFlow<List<TgZone>>(emptyList())
    val zones: StateFlow<List<TgZone>> = _zones.asStateFlow()

    @kotlin.concurrent.Volatile
    var createAction: ((TgMethod, String) -> Boolean)? = null

    @kotlin.concurrent.Volatile
    var resumeAction: ((String) -> Boolean)? = null

    @kotlin.concurrent.Volatile
    var checkAction: ((String) -> Boolean)? = null

    @kotlin.concurrent.Volatile
    var deleteAction: ((String) -> Boolean)? = null

    @kotlin.concurrent.Volatile
    var scanAction: ((String) -> Boolean)? = null

    @kotlin.concurrent.Volatile
    var deleteOrphanAction: ((TgOrphan) -> Boolean)? = null

    @kotlin.concurrent.Volatile
    var loadZonesAction: ((String) -> Boolean)? = null

    @kotlin.concurrent.Volatile
    var attachDomainAction: ((String, TgZone, String) -> Boolean)? = null

    @kotlin.concurrent.Volatile
    var detachDomainAction: ((String) -> Boolean)? = null

    @kotlin.concurrent.Volatile
    var cancelAction: (() -> Unit)? = null

    @kotlin.concurrent.Volatile
    var pickCleanIpAction: (suspend (host: String, secret: String) -> List<Pair<String, Long>>)? = null

    fun install(store: KeyValueStore) {
        kvStore = store
        val payload = store.getString(STORE_KEY)?.let { raw ->
            runCatching { json.decodeFromString(TgProxyStorePayload.serializer(), raw) }.getOrNull()
        } ?: TgProxyStorePayload()
        // Any build interrupted while running recovers to PARTIAL on startup.
        val recovered = payload.services.map {
            if (it.state == TgState.BUILDING) it.copy(state = TgState.PARTIAL, reason = "interrupted") else it
        }
        _services.value = recovered
        _warnedTerms.value = payload.warnedTerms
        if (recovered != payload.services) persist()
    }

    fun markTermsWarned() {
        _warnedTerms.value = true
        persist()
    }

    fun updateServices(transform: (List<TgService>) -> List<TgService>) {
        _services.value = transform(_services.value)
        persist()
    }

    fun putService(id: String, transform: (TgService) -> TgService) {
        _services.value = _services.value.map { if (it.id == id) transform(it) else it }
        persist()
    }

    fun forgetService(id: String) {
        if (_progress.value != null) return
        _services.value = _services.value.filterNot { it.id == id }
        persist()
    }

    fun getService(id: String): TgService? = _services.value.firstOrNull { it.id == id }

    fun setProgress(p: TgProgress?) {
        _progress.value = p
    }

    fun emitNotice(code: String, arg: Long = 0L) {
        _notice.value = TgNotice(code, arg)
    }

    fun consumeNotice() {
        _notice.value = null
    }

    fun setOrphans(list: List<TgOrphan>) {
        _orphans.value = list
    }

    fun setZones(list: List<TgZone>) {
        _zones.value = list
    }

    fun bundledWorkerScript(): String = TgProxyWorkerScript.script

    fun bundledRev(): String {
        val bytes = TgProxyWorkerScript.script.toByteArray(Charsets.UTF_8)
        return MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
            .take(16)
    }

    private fun persist() {
        kvStore?.putString(
            STORE_KEY,
            json.encodeToString(
                TgProxyStorePayload.serializer(),
                TgProxyStorePayload(services = _services.value, warnedTerms = _warnedTerms.value),
            ),
        )
    }
}
