@file:OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)

package dev.valid7996.narcicgeteway.data.config

import dev.valid7996.narcicgeteway.platform.AppInfo
import dev.valid7996.narcicgeteway.platform.KeyValueStore
import dev.valid7996.narcicgeteway.platform.currentTimeMillis
import dev.valid7996.narcicgeteway.platform.HttpTextResponse
import dev.valid7996.narcicgeteway.platform.httpGetResponse
import dev.valid7996.narcicgeteway.platform.newId
import dev.valid7996.narcicgeteway.crypto.ZsxCrypto
import dev.valid7996.narcicgeteway.crypto.ZsxExpiredException
import dev.valid7996.narcicgeteway.crypto.ZsxMetadata
import dev.valid7996.narcicgeteway.crypto.ZsxSealRequest
import dev.valid7996.narcicgeteway.domain.config.AetherLink
import dev.valid7996.narcicgeteway.domain.config.AmneziaLink
import dev.valid7996.narcicgeteway.domain.config.AutoMember
import dev.valid7996.narcicgeteway.domain.config.AutoSelectBuild
import dev.valid7996.narcicgeteway.domain.config.AutoSelectIds
import dev.valid7996.narcicgeteway.domain.config.AutoSelectTuning
import dev.valid7996.narcicgeteway.domain.config.RuleGroup
import dev.valid7996.narcicgeteway.domain.config.SniSpoofLink
import dev.valid7996.narcicgeteway.domain.config.NrgLink
import dev.valid7996.narcicgeteway.domain.config.ConfigParser
import dev.valid7996.narcicgeteway.domain.config.AwgConfig
import dev.valid7996.narcicgeteway.domain.config.ShareLink
import dev.valid7996.narcicgeteway.domain.config.CustomConfig
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.OvpnConfig
import dev.valid7996.narcicgeteway.domain.config.Protocol
import dev.valid7996.narcicgeteway.domain.config.ServerConfig
import dev.valid7996.narcicgeteway.domain.config.SsdLink
import dev.valid7996.narcicgeteway.domain.config.SshLink
import dev.valid7996.narcicgeteway.domain.config.SingBoxJson
import dev.valid7996.narcicgeteway.domain.config.SingBoxLinks
import dev.valid7996.narcicgeteway.domain.config.SingBoxOnlyServers
import dev.valid7996.narcicgeteway.domain.config.Subscription
import dev.valid7996.narcicgeteway.domain.config.SubscriptionHeaders
import dev.valid7996.narcicgeteway.domain.config.SubscriptionMeta
import dev.valid7996.narcicgeteway.domain.config.SubscriptionParser
import dev.valid7996.narcicgeteway.domain.config.SubscriptionSchedule
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.config.XrayJsonBuilder
import kotlin.io.encoding.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

class ProxyChainMemberMissingException(val missing: List<String>) :
    Exception("Proxy chain is missing ${missing.size} member(s): ${missing.joinToString(", ")}")

class CrossChainUnsupportedException(val reason: String, val engine: String) :
    Exception("Cross chain unsupported ($reason): $engine") {
    companion object {
        const val CARRIER = "carrier"
        const val DIALER = "dialer"
    }
}

class CrossChainUdpUnsupportedException(val protocol: String, val carrier: String) :
    Exception("$protocol needs UDP, which $carrier cannot relay")

class ConfigRepository(private val store: KeyValueStore) {
    private val json = Json { ignoreUnknownKeys = true }
    private val lenientJson = Json { ignoreUnknownKeys = true; isLenient = true }
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var defaultSubFetchJob: Job? = null

    private val _profiles = MutableStateFlow(loadProfiles())
    val profiles: StateFlow<List<VpnProfile>> = _profiles.asStateFlow()

    private val _subscriptions = MutableStateFlow(loadSubscriptions())
    val subscriptions: StateFlow<List<Subscription>> = _subscriptions.asStateFlow()

    private val _activeId = MutableStateFlow(store.getString(KEY_ACTIVE))
    val activeId: StateFlow<String?> = _activeId.asStateFlow()

    init {
        val savedIp = store.getString(KEY_SNISPOOF_IP)?.takeIf { it.isNotBlank() }
        if (savedIp != null) dev.valid7996.narcicgeteway.domain.config.SniSpoofConfig.defaultConnectIp = savedIp
        val savedPort = store.getInt(KEY_SNISPOOF_PORT, 0).takeIf { it in 1..65535 }
        if (savedPort != null) dev.valid7996.narcicgeteway.domain.config.SniSpoofConfig.defaultConnectPort = savedPort
        val savedSni = store.getString(KEY_SNISPOOF_SNI)?.takeIf { it.isNotBlank() }
        if (savedSni != null) dev.valid7996.narcicgeteway.domain.config.SniSpoofConfig.defaultFakeSni = savedSni
        val savedMethod = store.getString(KEY_SNISPOOF_METHOD)?.takeIf { it.isNotBlank() }
        if (savedMethod != null) dev.valid7996.narcicgeteway.domain.config.SniSpoofConfig.defaultMethod =
            dev.valid7996.narcicgeteway.domain.config.SniSpoofConfig.method(savedMethod)
    }

    fun activeProfile(): VpnProfile? = _activeId.value?.let { profile(it) }

    /** Shared persistent store (engine secrets/settings live here). */
    val keyValueStore: KeyValueStore get() = store

    fun getEngineUiPref(key: String): String? = store.getString(key)

    fun putEngineUiPref(key: String, value: String?) = store.putString(key, value)

    fun profile(id: String): VpnProfile? =
        _profiles.value.firstOrNull { it.id == id } ?: autoSelectProfile(id)

    private fun activeExists(): Boolean = _activeId.value?.let { profile(it) } != null

    fun importText(
        text: String,
        subscriptionId: String = "",
        persist: Boolean = true,
    ): Result<Int> = runCatching {
        val rawInput = text.trim().trim('\uFEFF').trim()
        require(rawInput.isNotEmpty()) { "empty" }

        val trimmed = if (dev.valid7996.narcicgeteway.crypto.NarcicSubscriptionCrypto.isEncryptedSubscription(rawInput)) {
            dev.valid7996.narcicgeteway.crypto.NarcicSubscriptionCrypto.decryptSubscription(rawInput)
        } else {
            rawInput
        }

        val sshLines = trimmed.lines().map { it.trim() }.filter { SshLink.isSshLink(it) }
        if (dev.valid7996.narcicgeteway.domain.argo.ArgoBuiltInServers.isArgoBridgeText(trimmed)) {
            val action = dev.valid7996.narcicgeteway.domain.argo.ArgoRuntime.importCustomTextAction
            if (action != null) {
                val res = kotlinx.coroutines.runBlocking { action(trimmed, dev.valid7996.narcicgeteway.domain.argo.ArgoProfile.KIND_BRIDGE) }
                val count = res.getOrNull()?.let { it.bridges + it.falcons } ?: 0
                if (count > 0) return@runCatching count
            }
        }
        if (sshLines.isNotEmpty()) {
            var added = 0
            sshLines.forEach { line ->
                SshLink.parse(line)?.let { (nm, prof) -> addSsh(prof, nm); added++ }
            }
            if (added > 0) return@runCatching added
            throw IllegalArgumentException("no usable ssh:// config found")
        }

        val aetherLines = trimmed.lines().map { it.trim() }.filter { AetherLink.isAetherLink(it) }
        if (aetherLines.isNotEmpty() && aetherLines.size == trimmed.lines().count { it.isNotBlank() }) {
            var added = 0
            aetherLines.forEach { line ->
                AetherLink.parse(line)?.let { (nm, prof) -> addAether(prof, nm, subscriptionId = subscriptionId); added++ }
            }
            if (added > 0) return@runCatching added
            throw IllegalArgumentException("no usable aether:// config found")
        }

        val sstpLines = trimmed.lines().map { it.trim() }.filter { it.startsWith("sstp://", ignoreCase = true) }
        if (sstpLines.isNotEmpty() && sstpLines.size == trimmed.lines().count { it.isNotBlank() }) {
            var added = 0
            sstpLines.forEach { line ->
                dev.valid7996.narcicgeteway.domain.config.SstpProfile.fromLink(line)?.let { (nm, prof) -> addSstp(prof, nm, subscriptionId = subscriptionId); added++ }
            }
            if (added > 0) return@runCatching added
            throw IllegalArgumentException("no usable sstp:// config found")
        }

        val softEtherLines = trimmed.lines().map { it.trim() }.filter {
            it.startsWith(dev.valid7996.narcicgeteway.domain.softether.SoftEtherUri.SCHEME, ignoreCase = true)
        }
        if (softEtherLines.isNotEmpty() && softEtherLines.size == trimmed.lines().count { it.isNotBlank() }) {
            var added = 0
            softEtherLines.forEach { line ->
                dev.valid7996.narcicgeteway.domain.softether.SoftEtherUri.parse(line)?.let { (nm, prof) ->
                    addSoftEther(prof, nm ?: prof.displayHost(), subscriptionId = subscriptionId)
                    added++
                }
            }
            if (added > 0) return@runCatching added
            throw IllegalArgumentException("no usable softether:// config found")
        }

        val ikev2Lines = trimmed.lines().map { it.trim() }.filter { it.startsWith("ikev2://", ignoreCase = true) }
        if (ikev2Lines.isNotEmpty() && ikev2Lines.size == trimmed.lines().count { it.isNotBlank() }) {
            var added = 0
            ikev2Lines.forEach { line ->
                dev.valid7996.narcicgeteway.domain.config.Ikev2Profile.fromLink(line)?.let { (nm, prof) -> addIkev2(prof, nm, subscriptionId = subscriptionId); added++ }
            }
            if (added > 0) return@runCatching added
            throw IllegalArgumentException("no usable ikev2:// config found")
        }

        val whiteDnsLines = trimmed.lines().map { it.trim() }.filter { dev.valid7996.narcicgeteway.domain.config.WhiteDnsConfig.isLink(it) }
        if (whiteDnsLines.isNotEmpty() && whiteDnsLines.size == trimmed.lines().count { it.isNotBlank() }) {
            var added = 0
            whiteDnsLines.forEach { line ->
                dev.valid7996.narcicgeteway.domain.config.WhiteDnsConfig.parseLink(line)?.let { (nm, prof) -> addWhiteDns(prof, nm); added++ }
            }
            if (added > 0) return@runCatching added
            throw IllegalArgumentException("no usable stormdns:// or cottendns:// link found")
        }

        if (NrgLink.isNrgLink(trimmed)) return@runCatching importNrgLink(trimmed, subscriptionId)

        val mhrvLooksLike = trimmed.startsWith(
            dev.valid7996.narcicgeteway.domain.config.MhrvRelayProfile.SHARE_PREFIX, ignoreCase = true,
        ) || (trimmed.startsWith("{") && "\"script_id" in trimmed && "\"auth_key\"" in trimmed)
        if (mhrvLooksLike) {
            val prof = dev.valid7996.narcicgeteway.domain.config.MhrvRelayProfile.fromText(trimmed)
                ?: throw IllegalArgumentException("invalid MHRV relay config")
            addMhrvRelay(prof, "MHRV Relay")
            return@runCatching 1
        }

        if (SniSpoofLink.isSniSpoofLink(trimmed)) {
            val (nm, prof) = SniSpoofLink.parse(trimmed)
                ?: throw IllegalArgumentException("invalid snispoof:// link")
            addSniSpoof(prof, nm)
            return@runCatching 1
        }

        val nrgMatch = dev.valid7996.narcicgeteway.domain.config.LockedConfigExtractor.extractLink(trimmed)
        if (nrgMatch != null && trimmed.lines().count { it.isNotBlank() } <= 1) {
            val bytes = dev.valid7996.narcicgeteway.crypto.NrgLink.decode(nrgMatch)
            val meta = ZsxCrypto.peek(bytes)
            if (meta.isExpired) throw ZsxExpiredException()

            if (meta.deviceBound) {
                // First try automatic unlock with this device's own ID
                val autoImp = importLocked(bytes, null, subscriptionId = subscriptionId)
                if (autoImp.isSuccess) return@runCatching 1

                val extractedKey = dev.valid7996.narcicgeteway.domain.config.LockedConfigExtractor.extractKey(trimmed)
                if (extractedKey != null) {
                    val keyImp = importLocked(bytes, extractedKey, subscriptionId = subscriptionId)
                    if (keyImp.isSuccess) return@runCatching 1
                }

                // If both failed, this config was locked for a different device
                throw IllegalArgumentException("This config is locked to another device.")
            }

            val extractedKey = dev.valid7996.narcicgeteway.domain.config.LockedConfigExtractor.extractKey(trimmed)
            if (meta.passwordProtected && extractedKey != null && !isKeyConsumed(extractedKey)) {
                val imp = importLocked(bytes, extractedKey, subscriptionId = subscriptionId)
                if (imp.isSuccess) return@runCatching 1
            }

            if (meta.passwordProtected) {
                throw dev.valid7996.narcicgeteway.crypto.ZsxPasswordRequiredException()
            }
            importLocked(bytes, null, subscriptionId = subscriptionId).getOrThrow()
            return@runCatching 1
        }

        if (SsdLink.isSsdLink(trimmed)) {
            val links = SsdLink.parse(trimmed)
            require(links.isNotEmpty()) { "no servers in this ssd:// subscription" }
            return@runCatching importText(links.joinToString("\n"), subscriptionId, persist).getOrThrow()
        }

        if (AmneziaLink.isAmneziaLink(trimmed) || AmneziaLink.isAmneziaJson(trimmed) ||
            AmneziaLink.isAmneziaBlob(trimmed)
        ) {
            when (val payload = AmneziaLink.parse(trimmed)) {
                is AmneziaLink.Payload.Configs -> {
                    var added = 0
                    var lastError: Throwable? = null
                    payload.items.forEach { item ->

                        importText(item.text, subscriptionId, persist)
                            .onSuccess { added += it }
                            .onFailure { lastError = it }
                    }
                    if (added == 0) {
                        throw IllegalArgumentException(
                            lastError?.message?.takeIf { it.isNotBlank() } ?: "unsupported vpn:// config",
                        )
                    }
                    return@runCatching added
                }

                AmneziaLink.Payload.Backup -> throw AmneziaLink.UnsupportedException(
                    AmneziaLink.Reason.Backup,
                    "this is an Amnezia backup - restore it, don't import it",
                )
                AmneziaLink.Payload.Subscription -> throw AmneziaLink.UnsupportedException(
                    AmneziaLink.Reason.Subscription,
                    "Amnezia Free/Premium subscriptions need Amnezia's own servers",
                )
                is AmneziaLink.Payload.Unusable -> throw AmneziaLink.UnsupportedException(
                    AmneziaLink.Reason.NoRunnableContainer,
                    "no runnable protocol in this Amnezia config (${payload.reason})",
                )
                AmneziaLink.Payload.Unsupported ->
                    throw IllegalArgumentException("unsupported vpn:// config")
            }
        }

        if (OvpnConfig.looksLikeOvpn(trimmed)) {
            addOvpn(trimmed, subscriptionId = subscriptionId).getOrThrow()
            return@runCatching 1
        }

        if (ConfigParser.looksLikeWireguardConf(trimmed)) {
            val link = ShareLink.build(ConfigParser.parseWireguardConf(trimmed))
            return@runCatching importText(link, subscriptionId, persist).getOrThrow()
        }

        val bodies = buildList {
            runCatching { ConfigParser.decodeBase64Utf8(trimmed) }
                .getOrNull()
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { add(it) }
            add(trimmed)
        }.distinct()

        bodies.forEach { body ->

            importSingBoxJson(body, subscriptionId)?.let { return@runCatching it }
        }

        bodies.forEach { body ->
            val custom = importCustomJson(body, subscriptionId)
            if (custom > 0) return@runCatching custom
        }

        val links = bodies.map { SubscriptionParser.extractLinks(it) }
            .firstOrNull { it.isNotEmpty() }
            ?: throw IllegalArgumentException("no supported links found")

        val current = _profiles.value
        val fresh = mutableListOf<VpnProfile>()
        var duplicates = 0
        // Duplicate checks used to scan (current + fresh) for every link, i.e. O(n^2) on a
        // large subscription. A set keeps the same semantics while importing thousands of
        // configs in linear time.
        fun dedupeKey(profile: VpnProfile, raw: String?): String = if (profile.isLocked) {
            "L|${profile.name}|${profile.subscriptionId}"
        } else {
            val payload = raw ?: profile.rawPayload()
            if (payload == null) "I|${profile.id}" else "U|$payload|${profile.subscriptionId}"
        }
        val seen = HashSet<String>(current.size + links.size)
        current.forEach { seen += dedupeKey(it, null) }
        links.forEach { link ->
            runCatching {
                if (SingBoxLinks.handles(link)) {
                    val parsed = SingBoxLinks.parse(link)
                    val server = SingBoxJson.servers(parsed.fragment).first()
                    VpnProfile.fromSingBox(
                        server = server,
                        id = newId(),
                        addedAt = currentTimeMillis(),
                        subscriptionId = subscriptionId,
                        name = parsed.name,
                        link = link,
                    )
                } else if (AetherLink.isAetherLink(link)) {
                    val (nm, prof) = AetherLink.parse(link)
                        ?: throw IllegalArgumentException("invalid aether link")
                    VpnProfile.fromAether(
                        settings = prof,
                        id = newId(),
                        addedAt = currentTimeMillis(),
                        name = nm,
                        subscriptionId = subscriptionId,
                    )
                } else if (link.startsWith("sstp://", ignoreCase = true)) {
                    val (nm, prof) = dev.valid7996.narcicgeteway.domain.config.SstpProfile.fromLink(link)
                        ?: throw IllegalArgumentException("invalid sstp link")
                    VpnProfile.fromSstp(
                        settings = prof,
                        id = newId(),
                        addedAt = currentTimeMillis(),
                        name = nm,
                        subscriptionId = subscriptionId,
                    ).let { if (isDefaultSubscription(subscriptionId)) it.copy(isLocked = true) else it }
                } else if (link.startsWith(dev.valid7996.narcicgeteway.domain.softether.SoftEtherUri.SCHEME, ignoreCase = true)) {
                    val (nm, prof) = dev.valid7996.narcicgeteway.domain.softether.SoftEtherUri.parse(link)
                        ?: throw IllegalArgumentException("invalid softether link")
                    VpnProfile.fromSoftEther(
                        settings = prof,
                        id = newId(),
                        addedAt = currentTimeMillis(),
                        name = nm,
                        subscriptionId = subscriptionId,
                    ).let { if (isDefaultSubscription(subscriptionId)) it.copy(isLocked = true) else it }
                } else if (link.startsWith("ikev2://", ignoreCase = true)) {
                    val (nm, prof) = dev.valid7996.narcicgeteway.domain.config.Ikev2Profile.fromLink(link)
                        ?: throw IllegalArgumentException("invalid ikev2 link")
                    VpnProfile.fromIkev2(
                        settings = prof,
                        id = newId(),
                        addedAt = currentTimeMillis(),
                        name = nm,
                        subscriptionId = subscriptionId,
                    ).let { if (isDefaultSubscription(subscriptionId)) it.copy(isLocked = true) else it }
                } else if (link.startsWith("nrg://", ignoreCase = true) || link.startsWith("zsx://", ignoreCase = true)) {
                    val bytes = dev.valid7996.narcicgeteway.crypto.NrgLink.decode(link)
                    createLockedProfile(bytes, null, subscriptionId = subscriptionId)
                } else {
                    VpnProfile.fromLink(
                        link = link,
                        id = newId(),
                        addedAt = currentTimeMillis(),
                        subscriptionId = subscriptionId,
                    ).let { if (isDefaultSubscription(subscriptionId)) it.copy(isLocked = true) else it }
                }
            }.onSuccess { profile ->
                if (!seen.add(dedupeKey(profile, link))) duplicates++ else fresh += profile
            }
        }

        lastImportDuplicates = duplicates

        _profiles.value =
            if (subscriptionId.isBlank()) fresh + current else current + fresh
        if (persist) persistProfiles()
        if (_activeId.value == null) setActive(_profiles.value.firstOrNull()?.id)
        fresh.size
    }

    private var lastImportDuplicates: Int = 0

    private fun importSingBoxJson(body: String, subscriptionId: String): Int? {
        val shape = SingBoxJson.shapeOf(body)
        if (shape == SingBoxJson.Shape.None) return null
        if (shape == SingBoxJson.Shape.FullConfig && subscriptionId.isBlank()) {
            addSingBoxConfig(body).getOrThrow()
            return 1
        }
        val servers = SingBoxJson.servers(body)
        if (servers.isEmpty()) throw IllegalArgumentException("no sing-box servers found")
        val current = _profiles.value
        val fresh = mutableListOf<VpnProfile>()
        var duplicates = 0
        servers.forEach { server ->
            val profile = VpnProfile.fromSingBox(
                server = server,
                id = newId(),
                addedAt = currentTimeMillis(),
                subscriptionId = subscriptionId,
            ).let { if (isDefaultSubscription(subscriptionId)) it.copy(isLocked = true) else it }
            val duplicate = (current + fresh).any {
                it.subscriptionId == subscriptionId && (it.source as? ProfileSource.SingBox)?.json == server.fragment
            }
            if (duplicate) duplicates++ else fresh += profile
        }
        lastImportDuplicates = duplicates
        _profiles.value = if (subscriptionId.isBlank()) fresh + current else current + fresh
        persistProfiles()
        if (_activeId.value == null) setActive(_profiles.value.firstOrNull()?.id)
        return fresh.size
    }

    fun addOvpn(
        text: String,
        name: String? = null,
        username: String? = null,
        password: String? = null,
        subscriptionId: String = "",
    ): Result<VpnProfile> = runCatching {
        val fragment = OvpnConfig.toSingBoxFragment(text, name = name, username = username, password = password)
        val server = SingBoxJson.servers(fragment).firstOrNull()
            ?: throw IllegalArgumentException("no OpenVPN server in the profile")
        val parsedProfile = VpnProfile.fromSingBox(
            server = server,
            id = newId(),
            addedAt = currentTimeMillis(),
            subscriptionId = subscriptionId,
            name = name,
        )
        val profile = if (dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearBuiltInServers.isTunnelBearHost(parsedProfile.address)) {
            parsedProfile.copy(
                countryCode = dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearBuiltInServers
                    .countryCodeForHost(parsedProfile.address)?.lowercase()
                    ?: parsedProfile.countryCode,
                transportLabel = "TunnelBear · OpenVPN",
            )
        } else {
            parsedProfile
        }
        profile.toXrayConfigJson()
        _profiles.value =
            if (subscriptionId.isBlank()) listOf(profile) + _profiles.value else _profiles.value + profile
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        profile
    }

    fun addSingBoxConfig(json: String, name: String? = null, subscriptionId: String = ""): Result<VpnProfile> = runCatching {
        require(SingBoxJson.shapeOf(json) != SingBoxJson.Shape.None) { "not a sing-box config" }
        val profile = VpnProfile.fromSingBoxConfig(
            json = json,
            id = newId(),
            addedAt = currentTimeMillis(),
            name = name,
            subscriptionId = subscriptionId,
        )
        _profiles.value = if (subscriptionId.isBlank()) listOf(profile) + _profiles.value else _profiles.value + profile
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        profile
    }

    fun updateSingBox(id: String, json: String): Result<VpnProfile> = runCatching {
        val existing = profile(id) ?: throw IllegalArgumentException("unknown profile")
        val rebuilt = when (existing.source) {
            is ProfileSource.SingBox -> {
                val server = SingBoxJson.servers(json).firstOrNull()
                    ?: throw IllegalArgumentException("no sing-box server in the JSON")
                VpnProfile.fromSingBox(server, existing.id, existing.addedAt, existing.subscriptionId, existing.name)
            }
            is ProfileSource.SingBoxConfig -> {
                require(SingBoxJson.shapeOf(json) != SingBoxJson.Shape.None) { "not a sing-box config" }
                VpnProfile.fromSingBoxConfig(json, existing.id, existing.addedAt, existing.name, existing.subscriptionId)
            }
            else -> throw IllegalArgumentException("not a sing-box profile")
        }.copy(lastPingMs = existing.lastPingMs, countryCode = existing.countryCode)
        _profiles.value = _profiles.value.map { if (it.id == id) rebuilt else it }
        persistProfiles()
        rebuilt
    }

    private fun importCustomJson(body: String, subscriptionId: String): Int {
        if (!CustomConfig.looksLikeCustomJson(body)) return 0

        val clean = dev.valid7996.narcicgeteway.domain.config.Jsonc.strip(body)
        val element = runCatching { lenientJson.parseToJsonElement(clean) }.getOrNull() ?: return 0

        val objects: List<JsonObject> = when (element) {
            is JsonArray -> element.mapNotNull { it as? JsonObject }
            is JsonObject -> listOf(element)
            else -> emptyList()
        }
        if (objects.isEmpty()) return 0

        var added = 0
        objects.forEach { obj ->
            val raw = Json { prettyPrint = true }
                .encodeToString(JsonObject.serializer(), obj)
            runCatching { addRawJson(raw, subscriptionId = subscriptionId).getOrThrow() }
                .onSuccess { added++ }
        }
        return added
    }

    fun addRawJson(
        rawJson: String,
        name: String? = null,
        subscriptionId: String = "",
    ): Result<VpnProfile> = runCatching {
        val profile = VpnProfile.fromRawJson(
            rawJson = rawJson,
            id = newId(),
            addedAt = currentTimeMillis(),
            fallbackName = name,
            subscriptionId = subscriptionId,
        )

        profile.toXrayConfigJson()

        _profiles.value =
            if (subscriptionId.isBlank()) listOf(profile) + _profiles.value
            else _profiles.value + profile
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        profile
    }

    fun updateRawJson(id: String, rawJson: String): Result<VpnProfile> = runCatching {
        val existing = profile(id) ?: throw IllegalArgumentException("unknown profile")
        val rebuilt = VpnProfile.fromRawJson(
            rawJson = rawJson,
            id = existing.id,
            addedAt = existing.addedAt,
            fallbackName = existing.name,
            subscriptionId = existing.subscriptionId,
        ).copy(lastPingMs = existing.lastPingMs, countryCode = existing.countryCode)
        rebuilt.toXrayConfigJson()
        _profiles.value = _profiles.value.map { if (it.id == id) rebuilt else it }
        persistProfiles()
        rebuilt
    }

    private fun carryOver(existing: VpnProfile?, built: VpnProfile): VpnProfile =
        if (existing == null) built else built.copy(
            subscriptionId = existing.subscriptionId,
            lastPingMs = existing.lastPingMs,
            countryCode = existing.countryCode,
            bytesDown = existing.bytesDown,
            bytesUp = existing.bytesUp,
        )

    fun addPsiphon(
        settings: dev.valid7996.narcicgeteway.domain.config.PsiphonProfile,
        name: String,
        id: String? = null,
    ): VpnProfile {
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromPsiphon(
            settings = settings,
            id = existing?.id ?: newId(),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
        ).let { carryOver(existing, it) }
        _profiles.value = if (existing != null) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else {
            listOf(profile) + _profiles.value
        }
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        return profile
    }

    fun addLantern(
        settings: dev.valid7996.narcicgeteway.domain.config.LanternProfile,
        name: String,
        id: String? = null,
        subscriptionId: String = "",
    ): VpnProfile {
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromLantern(
            settings = settings,
            id = existing?.id ?: newId(),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
            subscriptionId = subscriptionId.ifBlank { existing?.subscriptionId ?: "" },
        ).let { carryOver(existing, it) }
        _profiles.value = if (existing != null) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else {
            listOf(profile) + _profiles.value
        }
        persistProfiles()
        if (_activeId.value == null && subscriptionId.isBlank()) setActive(profile.id)
        return profile
    }

    fun addDnsTunnel(
        settings: dev.valid7996.narcicgeteway.domain.config.DnsTunnelProfile,
        name: String,
        id: String? = null,
    ): VpnProfile {
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromDnsTunnel(
            settings = settings,
            id = existing?.id ?: newId(),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
        ).let { carryOver(existing, it) }
        _profiles.value = if (existing != null) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else {
            listOf(profile) + _profiles.value
        }
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        return profile
    }

    fun addMasterDns(
        settings: dev.valid7996.narcicgeteway.domain.config.MasterDnsProfile,
        name: String,
        id: String? = null,
    ): VpnProfile {
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromMasterDns(
            settings = settings,
            id = existing?.id ?: newId(),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
        ).let { carryOver(existing, it) }
        _profiles.value = if (existing != null) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else {
            listOf(profile) + _profiles.value
        }
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        return profile
    }

    fun addWhiteDns(
        settings: dev.valid7996.narcicgeteway.domain.config.WhiteDnsProfile,
        name: String,
        id: String? = null,
    ): VpnProfile {
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromWhiteDns(
            settings = settings.normalized(),
            id = existing?.id ?: newId(),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
        ).let { carryOver(existing, it) }
        _profiles.value = if (existing != null) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else {
            listOf(profile) + _profiles.value
        }
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        return profile
    }

    fun addMhrvRelay(
        settings: dev.valid7996.narcicgeteway.domain.config.MhrvRelayProfile,
        name: String,
        id: String? = null,
    ): VpnProfile {
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromMhrvRelay(
            settings = settings,
            id = existing?.id ?: newId(),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
        ).let { carryOver(existing, it) }
        _profiles.value = if (existing != null) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else {
            listOf(profile) + _profiles.value
        }
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        return profile
    }

    fun addOpenConnect(
        settings: dev.valid7996.narcicgeteway.domain.config.OpenConnectProfile,
        name: String,
        id: String? = null,
    ): VpnProfile {
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromOpenConnect(
            settings = settings,
            id = existing?.id ?: newId(),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
        ).let { carryOver(existing, it) }
        _profiles.value = if (existing != null) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else {
            listOf(profile) + _profiles.value
        }
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        return profile
    }

    fun rememberOpenConnectCert(id: String, pin: String): Boolean {
        val target = profile(id) ?: return false
        val settings = target.openConnectSettings() ?: return false
        if (pin.isBlank() || settings.serverCertSha256 == pin) return false
        addOpenConnect(settings.copy(serverCertSha256 = pin), target.name, target.id)
        return true
    }

    fun addAether(
        settings: dev.valid7996.narcicgeteway.domain.config.AetherProfile,
        name: String,
        id: String? = null,
        subscriptionId: String = "",
    ): VpnProfile {
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromAether(
            settings = settings,
            id = existing?.id ?: newId(),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
            subscriptionId = subscriptionId.ifBlank { existing?.subscriptionId ?: "" },
        ).let { carryOver(existing, it) }
        _profiles.value = if (existing != null) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else {
            listOf(profile) + _profiles.value
        }
        persistProfiles()
        if (_activeId.value == null && subscriptionId.isBlank()) setActive(profile.id)
        return profile
    }

    fun addNarcissus(
        settings: dev.valid7996.narcicgeteway.domain.config.NarcissusProfile,
        name: String,
        id: String? = null,
        subscriptionId: String = "",
        countryCode: String? = null,
    ): VpnProfile {
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromNarcissus(
            settings = settings,
            id = existing?.id ?: newId(),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
            subscriptionId = subscriptionId.ifBlank { existing?.subscriptionId ?: "" },
            countryCode = countryCode ?: existing?.countryCode,
        ).let { carryOver(existing, it) }
        _profiles.value = if (existing != null) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else {
            listOf(profile) + _profiles.value
        }
        persistProfiles()
        if (_activeId.value == null && subscriptionId.isBlank()) setActive(profile.id)
        return profile
    }

    fun addUrnetwork(
        settings: dev.valid7996.narcicgeteway.domain.config.UrnetworkProfile,
        name: String,
        id: String? = null,
        subscriptionId: String = "",
        countryCode: String? = null,
    ): VpnProfile {
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromUrnetwork(
            settings = settings,
            id = existing?.id ?: newId(),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
            subscriptionId = subscriptionId.ifBlank { existing?.subscriptionId ?: "" },
            countryCode = countryCode ?: existing?.countryCode,
        ).let { carryOver(existing, it) }
        _profiles.value = if (existing != null) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else {
            listOf(profile) + _profiles.value
        }
        persistProfiles()
        if (_activeId.value == null && subscriptionId.isBlank()) setActive(profile.id)
        return profile
    }

    fun addWindscribe(
        settings: dev.valid7996.narcicgeteway.domain.config.WindscribeProfile,
        name: String,
        id: String? = null,
        subscriptionId: String = DEFAULT_SUB_WINDSCRIBE,
    ): VpnProfile {
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromWindscribe(
            settings = settings,
            id = existing?.id ?: dev.valid7996.narcicgeteway.domain.windscribe.WindscribeBuiltInServers.profileIdFor(settings.serverId),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
            subscriptionId = subscriptionId.ifBlank { existing?.subscriptionId ?: DEFAULT_SUB_WINDSCRIBE },
        ).let { carryOver(existing, it) }
        _profiles.value = if (existing != null || _profiles.value.any { it.id == profile.id }) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else {
            listOf(profile) + _profiles.value
        }
        persistProfiles()
        if (_activeId.value == null && subscriptionId.isBlank()) setActive(profile.id)
        return profile
    }

    fun addWarp(
        settings: dev.valid7996.narcicgeteway.domain.config.WarpProfile,
        name: String,
        id: String? = null,
        subscriptionId: String = DEFAULT_SUB_WARP,
    ): VpnProfile {
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromWarp(
            settings = settings,
            id = existing?.id ?: dev.valid7996.narcicgeteway.domain.warp.WarpBuiltInServers.profileIdFor(settings.exitCountryCode),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
            subscriptionId = subscriptionId.ifBlank { existing?.subscriptionId ?: DEFAULT_SUB_WARP },
        ).let { carryOver(existing, it) }
        _profiles.value = if (existing != null || _profiles.value.any { it.id == profile.id }) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else {
            listOf(profile) + _profiles.value
        }
        persistProfiles()
        if (_activeId.value == null && subscriptionId.isBlank()) setActive(profile.id)
        return profile
    }

    fun addGeph(
        settings: dev.valid7996.narcicgeteway.domain.config.GephProfile,
        name: String,
        id: String? = null,
        subscriptionId: String = DEFAULT_SUB_GEPH,
    ): VpnProfile {
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromGeph(
            settings = settings,
            id = existing?.id ?: dev.valid7996.narcicgeteway.domain.geph.GephBuiltInServers.profileIdFor(settings.countryCode),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
            subscriptionId = subscriptionId.ifBlank { existing?.subscriptionId ?: DEFAULT_SUB_GEPH },
        ).let { carryOver(existing, it) }
        _profiles.value = if (existing != null || _profiles.value.any { it.id == profile.id }) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else {
            listOf(profile) + _profiles.value
        }
        persistProfiles()
        if (_activeId.value == null && subscriptionId.isBlank()) setActive(profile.id)
        return profile
    }

    fun addSstp(
        settings: dev.valid7996.narcicgeteway.domain.config.SstpProfile,
        name: String,
        id: String? = null,
        subscriptionId: String = "",
    ): VpnProfile {
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromSstp(
            settings = settings,
            id = existing?.id ?: newId(),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
            subscriptionId = subscriptionId.ifBlank { existing?.subscriptionId ?: "" },
        ).let { carryOver(existing, it) }
        _profiles.value = if (existing != null) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else {
            listOf(profile) + _profiles.value
        }
        persistProfiles()
        if (_activeId.value == null && subscriptionId.isBlank()) setActive(profile.id)
        return profile
    }

    fun addSoftEther(
        settings: dev.valid7996.narcicgeteway.domain.softether.SoftEtherProfile,
        name: String? = null,
        id: String? = null,
        subscriptionId: String = "",
    ): VpnProfile {
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromSoftEther(
            settings = settings,
            id = existing?.id ?: newId(),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
            subscriptionId = subscriptionId.ifBlank { existing?.subscriptionId ?: "" },
        ).let { carryOver(existing, it) }
        _profiles.value = if (existing != null) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else {
            listOf(profile) + _profiles.value
        }
        persistProfiles()
        if (_activeId.value == null && subscriptionId.isBlank()) setActive(profile.id)
        return profile
    }

    fun addIkev2(
        settings: dev.valid7996.narcicgeteway.domain.config.Ikev2Profile,
        name: String,
        id: String? = null,
        subscriptionId: String = "",
    ): VpnProfile {
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromIkev2(
            settings = settings,
            id = existing?.id ?: newId(),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
            subscriptionId = subscriptionId.ifBlank { existing?.subscriptionId ?: "" },
        ).let { carryOver(existing, it) }
        _profiles.value = if (existing != null) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else if (subscriptionId.isBlank()) {
            listOf(profile) + _profiles.value
        } else {
            _profiles.value + profile
        }
        persistProfiles()
        if (_activeId.value == null && subscriptionId.isBlank()) setActive(profile.id)
        return profile
    }

    fun addProxyChain(memberIds: List<String>, name: String, id: String? = null, subscriptionId: String = ""): VpnProfile {
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromProxyChain(
            memberIds = memberIds,
            id = existing?.id ?: newId(),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
        ).let { built ->

            if (existing == null) built.copy(subscriptionId = subscriptionId) else built.copy(
                lastPingMs = existing.lastPingMs,
                countryCode = existing.countryCode,
                bytesDown = existing.bytesDown,
                bytesUp = existing.bytesUp,
                subscriptionId = subscriptionId.ifBlank { existing.subscriptionId },
            )
        }
        _profiles.value = if (existing != null) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else {
            listOf(profile) + _profiles.value
        }
        persistProfiles()
        if (_activeId.value == null && subscriptionId.isBlank()) setActive(profile.id)
        return profile
    }

    fun addCrossChain(
        innerId: String,
        outerId: String,
        name: String,
        id: String? = null,
        subscriptionId: String = "",
    ): VpnProfile {
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromCrossChain(
            innerId = innerId,
            outerId = outerId,
            id = existing?.id ?: newId(),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
            innerName = profile(innerId)?.name.orEmpty(),
            outerName = profile(outerId)?.name.orEmpty(),
        ).let { built ->
            if (existing == null) built.copy(subscriptionId = subscriptionId) else built.copy(
                lastPingMs = existing.lastPingMs,
                countryCode = existing.countryCode,
                bytesDown = existing.bytesDown,
                bytesUp = existing.bytesUp,
                subscriptionId = subscriptionId.ifBlank { existing.subscriptionId },
            )
        }
        _profiles.value = if (existing != null) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else {
            listOf(profile) + _profiles.value
        }
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        return profile
    }

    fun crossChainMembers(profile: VpnProfile): Pair<VpnProfile, VpnProfile> {
        val (innerId, outerId) = profile.crossChainSettings()
            ?: throw IllegalStateException("not a cross-chain profile")
        val missing = mutableListOf<String>()
        val inner = profile(innerId) ?: run { missing += innerId.take(8); null }
        val outer = profile(outerId) ?: run { missing += outerId.take(8); null }
        if (missing.isNotEmpty()) throw ProxyChainMemberMissingException(missing)
        inner!!; outer!!
        if (!outer.canCarryChain) {
            throw CrossChainUnsupportedException(CrossChainUnsupportedException.CARRIER, outer.name)
        }
        if (!inner.canDialThroughProxy) {
            throw CrossChainUnsupportedException(CrossChainUnsupportedException.DIALER, inner.name)
        }
        udpMismatch(inner, outer)?.let { throw it }
        return inner to outer
    }

    fun udpMismatch(inner: VpnProfile, outer: VpnProfile): CrossChainUdpUnsupportedException? {
        if (outer.carrierRelaysUdp) return null
        val offending = udpProtocolsOf(inner) ?: return null
        return CrossChainUdpUnsupportedException(offending, outer.name)
    }

    private val SEALED_UNKNOWN = "locked config"

    private fun udpProtocolsOf(profile: VpnProfile): String? {
        fun offending(c: ServerConfig): String? {
            val udpProtocol = c.protocol.isWireguardFamily || c.protocol == Protocol.HYSTERIA
            val udpTransport = c.transport.network.lowercase() in setOf("kcp", "mkcp")
            return when {
                udpProtocol -> c.protocol.label
                udpTransport -> c.transport.network.uppercase()
                else -> null
            }
        }
        profile.proxyChainSettings()?.let { ids ->
            return ids.asSequence()
                .mapNotNull { profile(it)?.rawPayload() }
                .mapNotNull { runCatching { ConfigParser.parse(it) }.getOrNull() }
                .mapNotNull { offending(it) }
                .firstOrNull()
        }

        if (profile.source is ProfileSource.Sealed) return SEALED_UNKNOWN

        (profile.source as? ProfileSource.SingBox)?.let { src ->
            val server = SingBoxJson.servers(src.json).firstOrNull() ?: return null
            return server.label.takeIf { server.udp }
        }
        val payload = profile.rawPayload() ?: return null
        runCatching { ConfigParser.parse(payload) }.getOrNull()?.let { return offending(it) }

        val lower = payload.lowercase()
        return when {
            "\"protocol\": \"wireguard\"" in lower || "\"protocol\":\"wireguard\"" in lower -> "WireGuard"
            "\"protocol\": \"hysteria\"" in lower || "\"protocol\":\"hysteria\"" in lower -> "Hysteria2"
            "\"network\": \"kcp\"" in lower || "\"network\":\"kcp\"" in lower -> "mKCP"
            else -> null
        }
    }

    fun buildChainConfig(
        profile: VpnProfile,
        options: XrayJsonBuilder.BuildOptions,
        forSpeedtest: Boolean = false,
    ): String {
        val ids = profile.proxyChainSettings()
            ?: throw IllegalStateException("not a proxy-chain profile")
        val missing = mutableListOf<String>()
        val servers = ids.mapNotNull { memberId ->
            val member = profile(memberId)
            if (member == null) {
                missing += memberId.take(8)
                return@mapNotNull null
            }

            (member.source as? ProfileSource.SingBox)?.let { src ->
                val server = SingBoxJson.servers(src.json).firstOrNull()
                    ?: run { missing += member.name; return@mapNotNull null }
                return@mapNotNull XrayJsonBuilder.ChainHop.SingBox(src.json, src.carrier, server)
            }
            (member.source as? ProfileSource.RawJson)?.takeIf { member.isServerless }?.let { src ->
                return@mapNotNull XrayJsonBuilder.ChainHop.Serverless(src.json)
            }
            val payload = member.rawPayload()
            if (payload == null) {
                missing += member.name
                return@mapNotNull null
            }
            if (SingBoxLinks.handles(payload)) {
                val parsed = runCatching { SingBoxLinks.parse(payload) }.getOrNull()
                val server = parsed?.let { SingBoxJson.servers(it.fragment).firstOrNull() }
                    ?: run { missing += member.name; return@mapNotNull null }
                return@mapNotNull XrayJsonBuilder.ChainHop.SingBox(parsed.fragment, parsed.name, server)
            }
            runCatching { ConfigParser.parse(payload) }.getOrNull()?.let { XrayJsonBuilder.ChainHop.Xray(it) }
                ?: run { missing += member.name; null }
        }
        if (missing.isNotEmpty()) throw ProxyChainMemberMissingException(missing)
        require(servers.isNotEmpty()) { "proxy chain has no usable members" }
        return XrayJsonBuilder.buildChainHops(servers, options = options, forSpeedtest = forSpeedtest)
    }

    fun chainProbeConfig(profile: VpnProfile): String? {
        if (!profile.isProxyChain) return null
        return runCatching {
            buildChainConfig(profile, XrayJsonBuilder.BuildOptions(), forSpeedtest = true)
        }.getOrNull()
    }

    fun resolveRuleOutbounds(
        rulesets: List<dev.valid7996.narcicgeteway.domain.model.RulesetItem>,
    ): Map<String, ServerConfig> = rulesets
        .asSequence()
        .filter { it.enabled }
        .mapNotNull { rule ->
            val id = dev.valid7996.narcicgeteway.domain.model.RulesetItem.profileIdOf(rule.outboundTag)
                ?: return@mapNotNull null
            val payload = profile(id)?.takeIf { it.source is ProfileSource.Link }?.rawPayload()
                ?: return@mapNotNull null
            runCatching { ConfigParser.parse(payload) }.getOrNull()?.let { rule.outboundTag to it }
        }
        .toMap()

    fun plainWireguardAmong(ids: Collection<String>): List<String> =
        _profiles.value.filter { p ->
            p.id in ids && p.protocol == Protocol.WIREGUARD.name &&
                runCatching { ConfigParser.parse(p.rawPayload().orEmpty()).awg.isEmpty }
                    .getOrDefault(false)
        }.map { it.id }

    fun enableWireguardObfuscation(ids: Collection<String>): Int {
        var changed = 0
        _profiles.value = _profiles.value.map { p ->
            if (p.id !in ids) return@map p
            val link = p.rawPayload() ?: return@map p
            val parsed = runCatching { ConfigParser.parse(link) }.getOrNull() ?: return@map p
            if (parsed.protocol != Protocol.WIREGUARD || !parsed.awg.isEmpty) return@map p
            val obfuscated = parsed.copy(
                protocol = Protocol.AMNEZIAWG,
                awg = AwgConfig.amneziaDefaults(),
            )
            changed++
            p.copy(
                protocol = Protocol.AMNEZIAWG.name,
                transportLabel = obfuscated.transportLabel,
                source = ProfileSource.Link(ShareLink.build(obfuscated)),
            )
        }
        if (changed > 0) persistProfiles()
        return changed
    }

    fun shareLinkOf(profile: VpnProfile): String? {
        if (profile.isLocked || (isDefaultSubscription(profile.subscriptionId) && !profile.isOutline)) return null
        val src = profile.source
        val memberIds = when (src) {
            is ProfileSource.ProxyChain -> src.memberIds
            is ProfileSource.CrossChain -> listOf(src.innerId, src.outerId)
            else -> return profile.rawPayload()
        }
        val byId = _profiles.value.associateBy { it.id }
        val members = memberIds.map { id ->
            val member = byId[id] ?: return null

            shareLinkOf(member) ?: return null
        }
        return NrgLink.build(profile.name, src, members)
    }

    private fun importNrgLink(text: String, subscriptionId: String = ""): Int {
        val payload = NrgLink.parse(text)
            ?: throw IllegalArgumentException("invalid share link")
        val name = payload.name
        return when (val src = payload.source) {
            is ProfileSource.Psiphon -> { addPsiphon(src.settings, name); 1 }
            is ProfileSource.Lantern -> { addLantern(src.settings, name, subscriptionId = subscriptionId); 1 }
            is ProfileSource.DnsTunnel -> { addDnsTunnel(src.settings, name); 1 }
            is ProfileSource.Tor -> { addTor(name); 1 }
            is ProfileSource.Ssh -> { addSsh(src.settings, name); 1 }
            is ProfileSource.MasterDns -> { addMasterDns(src.settings, name); 1 }
            is ProfileSource.WhiteDns -> { addWhiteDns(src.settings, name); 1 }
            is ProfileSource.MhrvRelay -> { addMhrvRelay(src.settings, name); 1 }
            is ProfileSource.OpenConnect -> { addOpenConnect(src.settings, name); 1 }
            is ProfileSource.Ikev2 -> { addIkev2(src.settings, name, subscriptionId = subscriptionId); 1 }
            is ProfileSource.Aether -> { addAether(src.settings, name, subscriptionId = subscriptionId); 1 }
            is ProfileSource.Sstp -> { addSstp(src.settings, name, subscriptionId = subscriptionId); 1 }
            is ProfileSource.Narcissus -> { addNarcissus(src.settings, name, subscriptionId = subscriptionId); 1 }
            is ProfileSource.Urnetwork -> { addUrnetwork(src.settings, name, subscriptionId = subscriptionId); 1 }
            is ProfileSource.Windscribe -> { addWindscribe(src.settings, name, subscriptionId = subscriptionId); 1 }
            is ProfileSource.Geph -> { addGeph(src.settings, name, subscriptionId = subscriptionId); 1 }
            is ProfileSource.Warp -> { addWarp(src.settings, name, subscriptionId = subscriptionId); 1 }
            is ProfileSource.Proton -> { upsertProtonServers(listOf(src.settings)); 1 }
            is ProfileSource.Argo -> { upsertArgoServers(listOf(src.settings)); 1 }
            is ProfileSource.ProxyChain, is ProfileSource.CrossChain -> {
                val ids = payload.members.map { link ->
                    val before = _profiles.value.map { it.id }.toSet()
                    importText(link, subscriptionId = subscriptionId).getOrThrow()
                    _profiles.value.firstOrNull { it.id !in before }?.id
                        ?: throw IllegalArgumentException("chain member did not import")
                }
                if (src is ProfileSource.ProxyChain) addProxyChain(ids, name, subscriptionId = subscriptionId)
                else addCrossChain(ids[0], ids[1], name, subscriptionId = subscriptionId)
                ids.size + 1
            }
            else -> throw IllegalArgumentException("unsupported share link payload")
        }
    }

    fun autoSelectProfile(id: String): VpnProfile? {
        if (!AutoSelectIds.isAuto(id)) return null
        val subscriptionId = AutoSelectIds.subscriptionOf(id)
        val groupName = when (subscriptionId) {
            null, "" -> ""
            else -> _subscriptions.value.firstOrNull { it.id == subscriptionId }?.name ?: return null
        }
        return VpnProfile.fromAutoSelect(subscriptionId, groupName, autoSelectMembers(subscriptionId).size)
    }

    fun autoSelectMembers(subscriptionId: String?, excluded: Set<String> = emptySet()): List<VpnProfile> = _profiles.value.filter { p ->
        !p.isLocked &&
            (subscriptionId == null || p.subscriptionId == subscriptionId) &&
            (subscriptionId != null || !isEngineProfile(p)) &&
            (p.source is ProfileSource.Link || p.source is ProfileSource.RawJson || p.source is ProfileSource.SingBox) &&
            (excluded.isEmpty() || dev.valid7996.narcicgeteway.domain.config.ProfileCountry.of(p) !in excluded)
    }

    private fun autoMembersOf(members: List<VpnProfile>): List<AutoMember> = members.mapNotNull { p ->
        when (val src = p.source) {
            is ProfileSource.Link -> if (SingBoxLinks.handles(src.link)) {
                runCatching { SingBoxLinks.parse(src.link) }.getOrNull()
                    ?.let { AutoMember.SingBox(p.id, it.fragment, it.name) }
            } else {
                runCatching { ConfigParser.parse(src.link) }.getOrNull()
                    ?.let { AutoMember.Server(p.id, it) }
            }
            is ProfileSource.RawJson -> AutoMember.Custom(p.id, src.json)
            is ProfileSource.SingBox -> AutoMember.SingBox(p.id, src.json, src.carrier)
            else -> null
        }
    }

    private fun fastestOf(members: List<VpnProfile>): String? =
        members.filter { (it.lastPingMs ?: -1) > 0 }.minByOrNull { it.lastPingMs!! }?.id

    fun resolveRuleGroups(
        rulesets: List<dev.valid7996.narcicgeteway.domain.model.RulesetItem>,
        excluded: Set<String> = emptySet(),
    ): Map<String, RuleGroup> = rulesets
        .asSequence()
        .filter { it.enabled && AutoSelectIds.isAuto(it.outboundTag) }
        .map { it.outboundTag }
        .distinct()
        .mapNotNull { tag ->
            val subscriptionId = AutoSelectIds.subscriptionOf(tag)
            if (!subscriptionId.isNullOrEmpty() && _subscriptions.value.none { it.id == subscriptionId }) return@mapNotNull null
            val members = autoSelectMembers(subscriptionId, excluded)
            val built = autoMembersOf(members)
            if (built.isEmpty()) return@mapNotNull null
            tag to RuleGroup(built, fastestOf(members))
        }
        .toMap()

    fun buildAutoSelectConfig(
        profile: VpnProfile,
        options: XrayJsonBuilder.BuildOptions,
        tuning: AutoSelectTuning,
    ): AutoSelectBuild {
        val group = profile.autoSelectSettings() ?: throw IllegalStateException("not an auto-select profile")
        val members = autoSelectMembers(group.subscriptionId)
        val built = members.mapNotNull { p ->
            when (val src = p.source) {
                is ProfileSource.Link -> if (SingBoxLinks.handles(src.link)) {
                    runCatching { SingBoxLinks.parse(src.link) }.getOrNull()
                        ?.let { AutoMember.SingBox(p.id, it.fragment, it.name) }
                } else {
                    runCatching { ConfigParser.parse(src.link) }.getOrNull()
                        ?.let { AutoMember.Server(p.id, it) }
                }
                is ProfileSource.RawJson -> AutoMember.Custom(p.id, src.json)
                is ProfileSource.SingBox -> AutoMember.SingBox(p.id, src.json, src.carrier)
                else -> null
            }
        }
        val remembered = lastAutoSelectPick(profile.id)?.takeIf { id -> members.any { it.id == id } }
        val fastest = members.filter { (it.lastPingMs ?: -1) > 0 }.minByOrNull { it.lastPingMs!! }?.id
        return XrayJsonBuilder.buildAutoSelect(
            members = built,
            tuning = tuning.copy(initialProfileId = tuning.initialProfileId ?: remembered ?: fastest),
            options = options,
        )
    }

    fun rememberAutoSelectPick(autoId: String, memberProfileId: String) {
        if (lastAutoSelectPick(autoId) != memberProfileId) store.putString(KEY_AUTO_PICK + autoId, memberProfileId)
    }

    fun lastAutoSelectPick(autoId: String): String? = store.getString(KEY_AUTO_PICK + autoId)

    fun getSniSpoofDefaults(): dev.valid7996.narcicgeteway.domain.config.SniSpoofProfile =
        dev.valid7996.narcicgeteway.domain.config.SniSpoofProfile(
            link = "",
            cleanIp = dev.valid7996.narcicgeteway.domain.config.SniSpoofConfig.defaultConnectIp,
            connectPort = dev.valid7996.narcicgeteway.domain.config.SniSpoofConfig.defaultConnectPort,
            fakeSni = dev.valid7996.narcicgeteway.domain.config.SniSpoofConfig.defaultFakeSni,
            method = dev.valid7996.narcicgeteway.domain.config.SniSpoofConfig.defaultMethod,
            noRoot = true,
        )

    fun saveSniSpoofDefaults(cleanIp: String, connectPort: Int, fakeSni: String, method: String) {
        val ip = cleanIp.trim().ifBlank { dev.valid7996.narcicgeteway.domain.config.SniSpoofConfig.DEFAULT_CONNECT_IP }
        val port = if (connectPort in 1..65535) connectPort else dev.valid7996.narcicgeteway.domain.config.SniSpoofConfig.DEFAULT_CONNECT_PORT
        val sni = fakeSni.trim().ifBlank { dev.valid7996.narcicgeteway.domain.config.SniSpoofConfig.DEFAULT_FAKE_SNI }
        val m = dev.valid7996.narcicgeteway.domain.config.SniSpoofConfig.method(method)

        dev.valid7996.narcicgeteway.domain.config.SniSpoofConfig.defaultConnectIp = ip
        dev.valid7996.narcicgeteway.domain.config.SniSpoofConfig.defaultConnectPort = port
        dev.valid7996.narcicgeteway.domain.config.SniSpoofConfig.defaultFakeSni = sni
        dev.valid7996.narcicgeteway.domain.config.SniSpoofConfig.defaultMethod = m

        store.putString(KEY_SNISPOOF_IP, ip)
        store.putInt(KEY_SNISPOOF_PORT, port)
        store.putString(KEY_SNISPOOF_SNI, sni)
        store.putString(KEY_SNISPOOF_METHOD, m)

        var changed = false
        val updated = _profiles.value.map { profile ->
            (profile.source as? ProfileSource.SniSpoof)?.let { src ->
                changed = true
                val s = src.settings.copy(
                    cleanIp = ip,
                    connectPort = port,
                    fakeSni = sni,
                    method = m,
                )
                profile.copy(source = ProfileSource.SniSpoof(s))
            } ?: profile
        }
        if (changed) {
            _profiles.value = updated
            persistProfiles()
        }
    }

    fun addSniSpoof(
        settings: dev.valid7996.narcicgeteway.domain.config.SniSpoofProfile,
        name: String,
        id: String? = null,
    ): VpnProfile {
        saveSniSpoofDefaults(settings.cleanIp, settings.connectPort, settings.fakeSni, settings.method)
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromSniSpoof(
            settings = settings,
            id = existing?.id ?: newId(),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
        ).let { carryOver(existing, it) }

        _profiles.value = if (existing != null) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else {
            listOf(profile) + _profiles.value
        }
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        return profile
    }

    fun addSsh(settings: dev.valid7996.narcicgeteway.domain.config.SshProfile, name: String): VpnProfile {
        val profile = VpnProfile.fromSsh(
            settings = settings,
            id = newId(),
            addedAt = currentTimeMillis(),
            name = name,
        )
        _profiles.value = listOf(profile) + _profiles.value
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        return profile
    }

    fun addTor(name: String = BUILTIN_TOR_DEFAULT_NAME): VpnProfile {
        val profile = VpnProfile.fromTor(
            id = newId(),
            addedAt = currentTimeMillis(),
            name = name,
        )
        _profiles.value = listOf(profile) + _profiles.value
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        return profile
    }

    /** Seeds ready-to-connect built-in Tor + WebTunnel entry directly inside Servers (no config or activation required). */
    fun ensureBuiltInTorServers(): Int {
        val existing = _profiles.value
        var upgraded = false
        val normalized = existing.map { p ->
            if (p.isTor && p.name.trim().equals("Tor", ignoreCase = true)) {
                upgraded = true
                p.copy(name = BUILTIN_TOR_DEFAULT_NAME)
            } else {
                p
            }
        }
        if (normalized.any { it.isTor }) {
            if (upgraded) {
                _profiles.value = normalized
                persistProfiles()
            }
            return 0
        }
        val builtIn = VpnProfile.fromTor(
            id = BUILTIN_TOR_ID,
            addedAt = 1L,
            name = BUILTIN_TOR_DEFAULT_NAME,
        )
        _profiles.value = normalized + builtIn
        persistProfiles()
        return 1
    }

    fun update(profile: VpnProfile) {
        _profiles.update { list -> list.map { if (it.id == profile.id) profile else it } }
        persistProfiles()
    }

    fun reorder(shownIdsInNewOrder: List<String>) {
        val current = _profiles.value
        val shownSet = shownIdsInNewOrder.toSet()
        val byId = current.associateBy { it.id }
        val newShown = shownIdsInNewOrder.mapNotNull { byId[it] }.iterator()
        _profiles.value = current.map { if (it.id in shownSet && newShown.hasNext()) newShown.next() else it }
        persistProfiles()
    }

    fun rename(id: String, newName: String) {
        profile(id)?.let { update(it.copy(name = newName)) }
    }

    fun remove(id: String) {
        val removed = profile(id)
        if (removed?.isOutline == true) {
            dev.valid7996.narcicgeteway.domain.outline.OutlineRuntime.addTombstones(listOf(id))
        }
        if (removed?.isArgo == true) {
            removed.argoSettings()?.endpointId?.let { epId ->
                dev.valid7996.narcicgeteway.domain.argo.ArgoRuntime.updateSettings { st ->
                    st.copy(removedIds = st.removedIds + epId)
                }
            }
        }
        _profiles.value = _profiles.value.filterNot { it.id == id }

        scrubChainMember(id)
        if (_activeId.value == id) setActive(_profiles.value.firstOrNull()?.id)
        persistProfiles()
    }

    private fun scrubChainMember(memberId: String) {
        val affected = _profiles.value.filter {
            it.proxyChainSettings()?.contains(memberId) == true
        }
        if (affected.isEmpty()) return
        val doomed = mutableSetOf<String>()
        _profiles.update { list ->
            list.mapNotNull { p ->
                val ids = p.proxyChainSettings() ?: return@mapNotNull p
                if (memberId !in ids) return@mapNotNull p
                val kept = ids.filterNot { it == memberId }
                if (kept.size < 2) {
                    doomed += p.id
                    null
                } else {
                    VpnProfile.fromProxyChain(
                        memberIds = kept,
                        id = p.id,
                        addedAt = p.addedAt,
                        name = p.name,
                    ).copy(
                        lastPingMs = p.lastPingMs,
                        countryCode = p.countryCode,
                        bytesDown = p.bytesDown,
                        bytesUp = p.bytesUp,
                        subscriptionId = p.subscriptionId,
                    )
                }
            }
        }
        if (_activeId.value in doomed) setActive(_profiles.value.firstOrNull()?.id)
    }

    fun removeAll(predicate: (VpnProfile) -> Boolean) {
        _profiles.value = _profiles.value.filterNot(predicate)
        if (!activeExists()) {
            setActive(_profiles.value.firstOrNull()?.id)
        }
        persistProfiles()
    }

    /**
     * Removes profiles imported from a specific subscription (if subscriptionId is given) or all
     * subscriptions (if subscriptionId is null). Locked vault profiles are kept. Returns the count
     * of removed profiles.
     */
    fun removeSubscriptionConfigs(subscriptionId: String? = null): Int {
        val before = _profiles.value.size
        _profiles.value = _profiles.value.filter {
            if (it.isLocked) return@filter true
            if (subscriptionId != null) {
                it.subscriptionId != subscriptionId
            } else {
                it.subscriptionId.isBlank() || isEngineSubscription(it.subscriptionId)
            }
        }
        val removed = before - _profiles.value.size
        if (removed > 0) {
            if (!activeExists()) setActive(_profiles.value.firstOrNull()?.id)
            persistProfiles()
            _subscriptions.value = _subscriptions.value.map { sub ->
                if (subscriptionId == null || sub.id == subscriptionId) {
                    sub.copy(serverCount = _profiles.value.count { it.subscriptionId == sub.id })
                } else {
                    sub
                }
            }
            persistSubscriptions()
        }
        return removed
    }

    fun removeDuplicates(): Int {
        val seen = HashSet<String>()
        val kept = ArrayList<VpnProfile>()
        var removed = 0
        _profiles.value.forEach { profile ->
            val key = profile.rawPayload() ?: profile.id
            if (profile.isLocked || seen.add(key)) kept += profile else removed++
        }
        if (removed > 0) {
            _profiles.value = kept
            if (!activeExists()) setActive(kept.firstOrNull()?.id)
            persistProfiles()
        }
        return removed
    }

    fun removeInvalid(): Int {
        val before = _profiles.value.size
        _profiles.value = _profiles.value.filter { keepAsValid(it) }
        val removed = before - _profiles.value.size
        if (removed > 0) {
            if (!activeExists()) {
                setActive(_profiles.value.firstOrNull()?.id)
            }
            persistProfiles()
        }
        return removed
    }

    fun invalidCount(): Int = _profiles.value.count { !keepAsValid(it) }

    private fun keepAsValid(profile: VpnProfile): Boolean {
        if (profile.isLocked || profile.isManagedTunnel || profile.isProxyChain) return true

        if (!profile.isCustom && !profile.isSingBoxConfig &&
            (profile.address.isBlank() || profile.address == "-" || profile.port <= 0)
        ) {
            return false
        }

        profile.lastPingMs?.let { if (it < 0) return false }
        return runCatching { profile.toXrayConfigJson() }.isSuccess
    }

    /** Flips the pin marker so the user can keep a server above the rest of the list. */
    fun togglePinned(profileId: String): Boolean {
        val current = profile(profileId) ?: return false
        val next = !current.pinned
        _profiles.value = _profiles.value.map { if (it.id == profileId) it.copy(pinned = next) else it }
        persistProfiles()
        return next
    }

    fun sortByTestResults() {
        _profiles.value = _profiles.value.sortedWith(
            compareBy { it.lastPingMs?.takeIf { ms -> ms > 0 } ?: Int.MAX_VALUE },
        )
        persistProfiles()
    }

    fun isDefaultSubscription(subscriptionId: String): Boolean =
        isDefaultSubscription(subscriptionId as String?)

    fun exportAllPayloads(): String =
        _profiles.value
            .filterNot { it.isLocked || it.source is ProfileSource.Sealed }
            .filterNot { isDefaultSubscription(it.subscriptionId) }
            .filter { it.subscriptionId.isEmpty() }
            .mapNotNull { it.rawPayload() }
            .joinToString("\n")

    fun setActive(id: String?) {
        _activeId.value = id
        store.putString(KEY_ACTIVE, id)
    }

    fun addUsage(id: String, downDelta: Long, upDelta: Long, persist: Boolean) {
        if (downDelta <= 0 && upDelta <= 0 && !persist) return
        _profiles.update { list ->
            list.map {
                if (it.id == id) it.copy(bytesDown = it.bytesDown + downDelta, bytesUp = it.bytesUp + upDelta)
                else it
            }
        }
        if (persist) persistProfiles()
    }

    fun resetUsage(id: String) {
        profile(id)?.let { update(it.copy(bytesDown = 0, bytesUp = 0)) }
    }

    fun setPing(id: String, pingMs: Int?, countryCode: String? = null, persist: Boolean = true) {
        _profiles.update { list ->
            list.map {
                if (it.id == id) it.copy(lastPingMs = pingMs, countryCode = countryCode ?: it.countryCode)
                else it
            }
        }
        if (persist) persistProfiles()
    }

    fun flushProfiles() = persistProfiles()

    fun clearPings(ids: Collection<String>, persist: Boolean = true) {
        if (ids.isEmpty()) return
        val target = ids.toSet()
        _profiles.update { list ->
            list.map { if (it.id in target && it.lastPingMs != null) it.copy(lastPingMs = null) else it }
        }
        if (persist) persistProfiles()
    }

    fun isSubscriptionUrl(text: String): Boolean = subscriptionUrlIn(text) != null

    suspend fun importPasted(rawText: String, subscriptionId: String = ""): Result<PastedImport> {
        val text = if (dev.valid7996.narcicgeteway.crypto.NrgLink.findRelay(rawText) != null) {
            resolveNrgRelay(rawText).getOrElse { return Result.failure(it) }
        } else {
            rawText
        }
        subscriptionUrlIn(text)?.let { return importSubscriptionUrl(it, name = null) }
        val parsed = runCatching {
            lastImportDuplicates = 0
            val added = importText(text, subscriptionId).getOrThrow()
            PastedImport(count = added, subscription = subscriptionId.isNotBlank(), duplicates = lastImportDuplicates)
        }
        if (parsed.getOrNull()?.let { it.count > 0 || it.duplicates > 0 } == true) return parsed
        val url = soleUrlIn(text) ?: return parsed
        return importSubscriptionUrl(url, name = null, keepIfUnreachable = false)
    }

    suspend fun importSubscriptionUrl(
        url: String,
        name: String?,
        keepIfUnreachable: Boolean = true,
    ): Result<PastedImport> = runCatching {
        val existing = _subscriptions.value.firstOrNull { it.url.equals(url, ignoreCase = true) }
        val sub = existing ?: addSubscription(name = name?.trim().orEmpty(), url = url)
        val added = updateSubscription(sub.id).getOrElse { e ->
            val savedForLater = existing == null && keepIfUnreachable && e is SubscriptionUnreachableException
            if (existing == null && !savedForLater) removeSubscription(sub.id)
            throw SubscriptionNotFetchedException(
                name = _subscriptions.value.firstOrNull { it.id == sub.id }?.name ?: sub.name,
                savedForLater = savedForLater,
                cause = e,
            )
        }

        val finalName = _subscriptions.value.firstOrNull { it.id == sub.id }?.name ?: sub.name
        PastedImport(count = added, subscription = true, subscriptionName = finalName)
    }

    class SubscriptionUnreachableException(cause: Throwable) : Exception(cause.message, cause)

    class SubscriptionNotFetchedException(
        val name: String,
        val savedForLater: Boolean,
        cause: Throwable,
    ) : Exception(cause.message, cause)

    data class PastedImport(
        val count: Int,
        val subscription: Boolean,
        val subscriptionName: String = "",

        val duplicates: Int = 0,
    )

    fun addSubscription(name: String, url: String, userAgent: String? = null): Subscription {
        val sub = Subscription(
            id = newId(),
            name = name.ifBlank { url.take(40) },
            url = url.trim(),
            userAgent = userAgent?.trim()?.takeIf { it.isNotBlank() },
        )
        _subscriptions.value = _subscriptions.value + sub
        persistSubscriptions()
        return sub
    }

    fun addGroup(name: String): Subscription {
        val group = Subscription(id = newId(), name = name.trim().ifBlank { "Group" }, url = "")
        _subscriptions.value = _subscriptions.value + group
        persistSubscriptions()
        return group
    }

    fun moveToGroup(profileId: String, groupId: String) = moveToGroup(listOf(profileId), groupId)

    fun moveToGroup(profileIds: Collection<String>, groupId: String) {
        val ids = profileIds.toSet()
        if (ids.isEmpty()) return
        _profiles.value = _profiles.value.map {
            if (it.id in ids) it.copy(subscriptionId = groupId) else it
        }
        persistProfiles()
        refreshSubscriptionCounts()
    }

    private fun refreshSubscriptionCounts() {
        _subscriptions.value = _subscriptions.value.map { sub ->
            sub.copy(serverCount = _profiles.value.count { it.subscriptionId == sub.id })
        }
        persistSubscriptions()
    }

    fun removeAll(ids: Collection<String>) {
        val doomed = ids.toSet()
        if (doomed.isEmpty()) return
        _profiles.value = _profiles.value.filterNot { it.id in doomed }
        doomed.forEach { scrubChainMember(it) }
        if (_activeId.value in doomed) setActive(_profiles.value.firstOrNull()?.id)
        persistProfiles()
    }

    fun renameSubscription(id: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        _subscriptions.value = _subscriptions.value.map {
            if (it.id == id) it.copy(name = trimmed) else it
        }
        persistSubscriptions()
    }

    fun editSubscription(
        id: String,
        newName: String,
        userAgent: String?,
        newUrl: String? = null,
        preset: dev.valid7996.narcicgeteway.domain.config.SubscriptionPreset? = null,
    ) {
        val trimmedName = newName.trim()
        val trimmedUa = userAgent?.trim()?.takeIf { it.isNotBlank() }
        val trimmedUrl = newUrl?.trim()?.takeIf { it.isNotBlank() }
        _subscriptions.value = _subscriptions.value.map {
            if (it.id != id) it
            else it.copy(
                name = trimmedName.ifEmpty { it.name },
                url = trimmedUrl ?: it.url,
                userAgent = trimmedUa,
                preset = preset ?: it.preset,
            )
        }
        persistSubscriptions()
    }

    fun looksLikeSubscriptionUrl(text: String): Boolean = subscriptionUrlIn(text) != null

    private fun subscriptionUrlIn(text: String): String? {
        val t = text.withoutFormatChars().trim()
        if (t.isEmpty() || t.any { it.isWhitespace() }) return null
        if (runCatching { ConfigParser.parse(t) }.isSuccess) return null
        return t.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
    }

    private fun soleUrlIn(text: String): String? =
        URL_IN_TEXT.findAll(text.withoutFormatChars())
            .map { it.value.trimEnd(*URL_TRAILING_PUNCTUATION) }
            .filter { it.length > "https://".length }
            .distinct()
            .singleOrNull()

    private fun String.withoutFormatChars(): String = filterNot { it.category == CharCategory.FORMAT }

    private fun reuseIdentities(
        subscriptionId: String,
        previous: List<VpnProfile>,
        persist: Boolean = true,
    ) {
        if (previous.isEmpty()) return
        val taken = mutableSetOf<String>()
        fun keys(p: VpnProfile) = listOf(
            p.rawPayload()?.let { "link:$it" },
            "ep:${p.name}|${p.address}|${p.port}",
            "name:${p.name}",
        )

        val byKey = HashMap<String, VpnProfile>()
        for (tier in 0..2) {
            previous.forEach { old ->
                val k = keys(old).getOrNull(tier) ?: return@forEach
                byKey.putIfAbsent(k, old)
            }
        }
        _profiles.update { list ->
            list.map { p ->
                if (p.subscriptionId != subscriptionId) return@map p
                val old = keys(p).asSequence()
                    .filterNotNull()
                    .mapNotNull { byKey[it] }
                    .firstOrNull { it.id !in taken }
                    ?: return@map p
                taken += old.id
                p.copy(
                    id = old.id,
                    addedAt = old.addedAt,
                    lastPingMs = p.lastPingMs ?: old.lastPingMs,
                    countryCode = p.countryCode ?: old.countryCode,
                    bytesDown = old.bytesDown,
                    bytesUp = old.bytesUp,
                )
            }
        }
        if (persist) persistProfiles()
    }

    fun removeSubscription(id: String, alsoRemoveServers: Boolean = true) {
        val target = _subscriptions.value.firstOrNull { it.id == id }
        _subscriptions.value = _subscriptions.value.filterNot { it.id == id }
        persistSubscriptions()
        if (isVaultSubscription(id)) store.remove(vaultFingerprintKey(id))
        if (target != null && target.url.isBlank() && !isDefaultSubscription(id)) {
            // Manual group/favorites list: deleting the list must not delete the
            // user's configs; they return to Manual.
            _profiles.value = _profiles.value.map {
                if (it.subscriptionId == id) it.copy(subscriptionId = "") else it
            }
            persistProfiles()
        } else if (alsoRemoveServers) {
            removeAll { it.subscriptionId == id }
        }
    }

    /**
     * جابه‌جایی سابسکرپشن به بالا/چپ یا پایین/راست
     */
    fun moveSubscription(id: String, moveUp: Boolean): Boolean {
        val current = _subscriptions.value.toMutableList()
        val index = current.indexOfFirst { it.id == id }
        if (index == -1) return false
        val targetIndex = if (moveUp) index - 1 else index + 1
        if (targetIndex !in current.indices) return false
        val item = current.removeAt(index)
        current.add(targetIndex, item)
        _subscriptions.value = current
        persistSubscriptions()
        return true
    }

    /**
     * جابه‌جایی مستقیم سابسکرپشن به ایندکس مشخص
     */
    fun moveSubscriptionToIndex(id: String, targetIndex: Int): Boolean {
        val current = _subscriptions.value.toMutableList()
        val index = current.indexOfFirst { it.id == id }
        if (index == -1 || targetIndex !in current.indices || index == targetIndex) return false
        val item = current.removeAt(index)
        current.add(targetIndex, item)
        _subscriptions.value = current
        persistSubscriptions()
        return true
    }

    fun setSubscriptionEnabled(id: String, enabled: Boolean) {
        _subscriptions.value = _subscriptions.value.map {
            if (it.id == id) it.copy(enabled = enabled) else it
        }
        persistSubscriptions()
    }

    suspend fun updateSubscription(id: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val sub = _subscriptions.value.firstOrNull { it.id == id }
                ?: throw IllegalArgumentException("unknown subscription")

            if (isVaultSubscription(id)) {
                return@runCatching refreshVaultSubscriptions(targetSubId = id).getOrThrow()
            }

            if (id == DEFAULT_SUB_URNW) {
                val fetcher = dev.valid7996.narcicgeteway.data.net.PingService.urnetworkLocations
                val live = runCatching { fetcher?.invoke().orEmpty() }.getOrDefault(emptyList())
                val locations = if (live.isNotEmpty()) {
                    live
                } else {
                    val targetUrl = sub.url.ifBlank {
                        dev.valid7996.narcicgeteway.domain.config.UrnetworkBuiltInServers.REMOTE_LOCATIONS_URL
                    }
                    val response = runCatching { fetch(targetUrl, DEFAULT_UA) }
                        .getOrElse { throw SubscriptionUnreachableException(it) }
                    dev.valid7996.narcicgeteway.domain.config.UrnetworkBuiltInServers.parseLocationsJson(response.body)
                }
                if (locations.isEmpty()) throw IllegalArgumentException("no URnetwork locations in response")
                val countryCount = syncUrnetworkServers(locations)
                return@runCatching countryCount + 1
            }
            if (id == DEFAULT_SUB_TUNNELBEAR) {
                val synced = syncTunnelBearServers()
                return@runCatching synced
            }
            if (id == DEFAULT_SUB_SOFTETHER) {
                val fetched = dev.valid7996.narcicgeteway.domain.softether.SoftEtherRuntime
                    .refresh(force = true)
                    .getOrElse { throw SubscriptionUnreachableException(it) }
                return@runCatching fetched
            }
            if (sub.url.isBlank()) return@runCatching 0
            if (id == DEFAULT_SUB_FIREFOX_VPN) {
                val response = runCatching { fetch(sub.url, DEFAULT_UA) }
                    .getOrElse { throw SubscriptionUnreachableException(it) }
                val previous = _profiles.value.filter { it.subscriptionId == id }
                val previousActive = _activeId.value
                val parsed = dev.valid7996.narcicgeteway.domain.narcissus.NarcissusBuiltInServers.parseRemoteSettingsToProfiles(
                    rawJson = response.body,
                    idGenerator = ::newId,
                    addedAt = currentTimeMillis(),
                    subscriptionId = id,
                )
                if (parsed.isEmpty()) throw IllegalArgumentException("no Firefox VPN locations in response")
                val keptOthers = _profiles.value.filterNot { it.subscriptionId == id }
                _profiles.value = keptOthers + parsed
                persistProfiles()
                reuseIdentities(id, previous)
                if (previousActive != null && _activeId.value != previousActive && profile(previousActive) != null) {
                    setActive(previousActive)
                }
                _subscriptions.value = _subscriptions.value.map {
                    if (it.id == id) it.copy(lastUpdated = currentTimeMillis(), serverCount = parsed.size) else it
                }
                persistSubscriptions()
                return@runCatching parsed.size
            }
            val primaryUa = resolveUa(sub.userAgent)
            val response = runCatching { fetch(sub.url, primaryUa) }
                .getOrElse { throw SubscriptionUnreachableException(it) }
            val body = response.body
            var meta = SubscriptionHeaders.parse(response.headers)

            val previous = _profiles.value.filter { it.subscriptionId == id }

            val previousActive = _activeId.value

            removeAll { it.subscriptionId == id }
            val first = importText(body, subscriptionId = id)
            var added = first.getOrElse { 0 }
            if (added == 0) {
                val fallbackUas = listOf(
                    if (primaryUa.startsWith(V2RAYNG_UA_PREFIX)) ALT_UA else DEFAULT_UA,
                    SING_BOX_UA,
                ).filter { it != primaryUa }
                val seenBodies = mutableSetOf(body)
                for (fallbackUa in fallbackUas) {
                    val retry = runCatching { fetch(sub.url, fallbackUa) }.getOrNull() ?: continue
                    if (!seenBodies.add(retry.body)) continue
                    added = importText(retry.body, subscriptionId = id).getOrElse { 0 }
                    if (added > 0) {
                        if (!SubscriptionHeaders.parse(retry.headers).isEmpty) {
                            meta = SubscriptionHeaders.parse(retry.headers)
                        }
                        break
                    }
                }
            }

            if (added == 0) throw first.exceptionOrNull()
                ?: IllegalArgumentException("no supported configs found")

            previous.firstOrNull { it.id == previousActive && SingBoxOnlyServers.isPlaceholder(it) }?.let { old ->
                _profiles.value
                    .firstOrNull { it.subscriptionId == id && it.name == old.name && SingBoxOnlyServers.isPlaceholder(it) }
                    ?.let { setActive(it.id) }
            }

            added += replaceSingBoxPlaceholders(id, sub.url)
            reuseIdentities(id, previous)
            if (previousActive != null && _activeId.value != previousActive &&
                profile(previousActive) != null
            ) {
                setActive(previousActive)
            }
            _subscriptions.value = _subscriptions.value.map {
                if (it.id == id) {
                    it.withMeta(meta).copy(lastUpdated = currentTimeMillis(), serverCount = added)
                } else {
                    it
                }
            }
            persistSubscriptions()
            added
        }
    }

    private fun replaceSingBoxPlaceholders(subscriptionId: String, url: String): Int {
        val imported = _profiles.value.filter { it.subscriptionId == subscriptionId }
        val placeholders = imported.filter { SingBoxOnlyServers.isPlaceholder(it) }
        if (placeholders.isEmpty()) return 0
        val body = runCatching { fetch(url, SING_BOX_UA).body }.getOrNull() ?: return 0
        if (SingBoxJson.shapeOf(body) == SingBoxJson.Shape.None) return 0
        val missing = SingBoxOnlyServers.missing(imported, SingBoxJson.servers(body))
        if (missing.isEmpty()) return 0
        val now = currentTimeMillis()
        val fresh = missing.map {
            VpnProfile.fromSingBox(server = it, id = newId(), addedAt = now, subscriptionId = subscriptionId)
        }
        val activeIndex = placeholders.indexOfFirst { it.id == _activeId.value }
        _profiles.value = SingBoxOnlyServers.splice(_profiles.value, placeholders, fresh)
        persistProfiles()
        if (activeIndex >= 0) {
            setActive(fresh.getOrNull(activeIndex)?.takeIf { fresh.size == placeholders.size }?.id ?: fresh.first().id)
        }
        return fresh.size - placeholders.size
    }

    private fun Subscription.withMeta(meta: SubscriptionMeta): Subscription {
        val unnamed = name.isBlank() || name == url.take(40)
        return copy(
            name = if (unnamed && meta.title != null) meta.title else name,
            upload = meta.upload,
            download = meta.download,
            total = meta.total,
            expireAt = meta.expireAt,
            title = meta.title,
            updateIntervalHours = meta.updateIntervalHours,
            supportUrl = meta.supportUrl,
            webPageUrl = meta.webPageUrl,
        )
    }

    fun dueSubscriptions(globalIntervalHours: Int, nowMs: Long = currentTimeMillis()): List<Subscription> =
        _subscriptions.value.filter { SubscriptionSchedule.isDue(it, globalIntervalHours, nowMs) }

    suspend fun updateDueSubscriptions(globalIntervalHours: Int): Int {
        var ok = 0
        dueSubscriptions(globalIntervalHours).forEach { sub ->
            if (updateSubscription(sub.id).isSuccess) ok++
        }
        return ok
    }

    suspend fun updateAllSubscriptions(): Int {
        var total = 0
        if (VaultSyncBridge.fetcher != null && hasRedeemedVaultSecret()) {
            refreshVaultSubscriptions().onSuccess { total += it }
        }
        _subscriptions.value.filter {
            it.enabled && !isEngineSubscription(it.id) && !isVaultSubscription(it.id)
        }.forEach { sub ->
            updateSubscription(sub.id).onSuccess { total += it }
        }
        return total
    }

    private fun fetch(url: String, userAgent: String? = null): HttpTextResponse {
        val ua = resolveUa(userAgent)
        val tunnelPort = dev.valid7996.narcicgeteway.core.VpnManager.activeSocksPort?.takeIf {
            it > 0 && dev.valid7996.narcicgeteway.core.VpnManager.status.value.state ==
                dev.valid7996.narcicgeteway.domain.model.ConnectionState.Connected
        }
        if (tunnelPort != null) {
            runCatching { return httpGetResponse(url, userAgent = ua, socksPort = tunnelPort) }
        }
        return httpGetResponse(url, userAgent = ua)
    }

    private fun resolveUa(userAgent: String?): String =
        userAgent?.trim()?.takeIf { it.isNotBlank() } ?: DEFAULT_UA

    fun isKeyConsumed(key: String): Boolean {
        val clean = key.trim().uppercase()
        val consumed = store.getString(KEY_CONSUMED_KEYS)?.split(",")?.toSet() ?: emptySet()
        return clean in consumed
    }

    private fun markKeyConsumed(key: String) {
        val clean = key.trim().uppercase()
        if (clean.isBlank()) return
        val current = store.getString(KEY_CONSUMED_KEYS)?.split(",")?.filter { it.isNotBlank() }?.toMutableSet() ?: mutableSetOf()
        current.add(clean)
        store.putString(KEY_CONSUMED_KEYS, current.joinToString(","))
    }

    fun createLockedZsx(request: ZsxSealRequest): ByteArray = ZsxCrypto.seal(request)

    fun peekLocked(bytes: ByteArray): ZsxMetadata = ZsxCrypto.peek(bytes)

    fun createLockedProfile(bytes: ByteArray, password: String?, subscriptionId: String = ""): VpnProfile {
        val meta = ZsxCrypto.peek(bytes)
        if (meta.isExpired) throw ZsxExpiredException()
        val cleanKey = password?.trim()?.takeIf { it.isNotBlank() }
        if (cleanKey != null && isKeyConsumed(cleanKey)) {
            throw dev.valid7996.narcicgeteway.crypto.ZsxKeyConsumedException()
        }
        val payload = if (meta.deviceBound) {
            val myDevice = nrgDeviceId()
            if (cleanKey != null) {
                runCatching { ZsxCrypto.open(bytes, cleanKey) }
                    .getOrElse {
                        runCatching { ZsxCrypto.open(bytes, cleanKey + "\u0000" + myDevice) }
                            .getOrElse { ZsxCrypto.open(bytes, myDevice) }
                    }
            } else {
                ZsxCrypto.open(bytes, myDevice)
            }
        } else {
            ZsxCrypto.open(bytes, cleanKey)
        }
        if (cleanKey != null) {
            markKeyConsumed(cleanKey)
        }
        val resealed = ZsxCrypto.seal(
            ZsxSealRequest(
                configPayload = payload,
                nameEn = meta.nameEn,
                nameFa = meta.nameFa,
                note = meta.note,
                expiresAt = meta.expiresAt,
                password = null,
            ),
        )
        val name = meta.nameEn.ifBlank { meta.nameFa }.ifBlank { "Locked config" }
        val baseProfile = VpnProfile(
            id = newId(),
            name = name,
            protocol = "LOCKED",
            address = "•••",
            port = 0,
            transportLabel = "Locked · .nrg",
            source = ProfileSource.Sealed(Base64.encode(resealed)),
            addedAt = currentTimeMillis(),
            isLocked = true,
            expiresAt = meta.expiresAt,
            note = meta.note.takeIf { it.isNotBlank() },
            subscriptionId = subscriptionId,
        )
        val unsealed = baseProfile.resolveUnsealed()
        return if (unsealed != null) {
            baseProfile.copy(
                protocol = unsealed.protocol,
                address = unsealed.address,
                port = unsealed.port,
                transportLabel = "Locked · ${unsealed.protocol}",
            )
        } else {
            baseProfile
        }
    }

    fun importLocked(bytes: ByteArray, password: String?, subscriptionId: String = ""): Result<VpnProfile> = runCatching {
        val profile = createLockedProfile(bytes, password, subscriptionId)
        _profiles.value = _profiles.value + profile
        persistProfiles()
        if (subscriptionId.isBlank() && _activeId.value == null) setActive(profile.id)
        profile
    }

    fun importLockedLink(linkOrBase64: String, userKey: String?, subscriptionId: String = ""): Result<VpnProfile> = runCatching {
        val bytes = dev.valid7996.narcicgeteway.crypto.NrgLink.decode(linkOrBase64)
        importLocked(bytes, userKey?.ifBlank { null }, subscriptionId = subscriptionId).getOrThrow()
    }

    /**
     * If [text] contains a short relay link (nrg://r.<id>@<host>) downloads the encrypted blob from the relay and
     * returns the text with a normal self-contained nrg:// link in its place. Text without a relay link is returned as is.
     */
    suspend fun resolveNrgRelay(text: String, key: String? = null): Result<String> = runCatching {
        val relay = dev.valid7996.narcicgeteway.crypto.NrgLink.findRelay(text) ?: return@runCatching text
        val userKey = key?.trim()?.takeIf { it.isNotEmpty() }
            ?: dev.valid7996.narcicgeteway.domain.config.LockedConfigExtractor.extractKey(text)
        val blob = NrgRelay.download(relay, userKey, nrgDeviceId())
        val link = dev.valid7996.narcicgeteway.crypto.NrgLink.encode(blob)
        val replaced = dev.valid7996.narcicgeteway.crypto.NrgLink.replaceRelay(text, link)
        // A key typed in the prompt is not part of the pasted text: add it so the normal import path finds it.
        if (key != null && dev.valid7996.narcicgeteway.domain.config.LockedConfigExtractor.extractKey(text) == null) {
            replaced + "\nkey: " + key.trim()
        } else {
            replaced
        }
    }

    /** Random id of this installation; the relay uses it to tell "same device again" from "another device". */
    fun nrgDeviceId(): String {
        store.getString(KEY_NRG_DEVICE)?.takeIf { it.isNotBlank() }?.let { return it }
        val id = dev.valid7996.narcicgeteway.crypto.NrgLink.toUrlSafe(ZsxCrypto.secureRandomBytes(12))
        store.putString(KEY_NRG_DEVICE, id)
        return id
    }

    /** Reads the sealed bytes + metadata out of a pasted message (self-contained links only; resolve relay links first). */
    fun lockedFromText(text: String): Pair<ByteArray, ZsxMetadata>? {
        val link = dev.valid7996.narcicgeteway.domain.config.LockedConfigExtractor.extractLink(text) ?: return null
        val bytes = runCatching { dev.valid7996.narcicgeteway.crypto.NrgLink.decode(link) }.getOrNull() ?: return null
        val meta = runCatching { ZsxCrypto.peek(bytes) }.getOrNull() ?: return null
        return bytes to meta
    }

    /** Seller-side settings of the optional short-link relay. */
    var nrgRelayEndpoint: String
        get() = store.getString(KEY_NRG_RELAY_URL).orEmpty()
        set(value) = store.putString(KEY_NRG_RELAY_URL, value.trim().ifBlank { null })

    var nrgRelayToken: String
        get() = store.getString(KEY_NRG_RELAY_TOKEN).orEmpty()
        set(value) = store.putString(KEY_NRG_RELAY_TOKEN, value.trim().ifBlank { null })

    fun importZsxLink(linkOrBase64: String, userKey: String?): Result<VpnProfile> =
        importLockedLink(linkOrBase64, userKey)

    fun restoreBackupData(
        newProfiles: List<VpnProfile>?,
        newSubscriptions: List<Subscription>?,
        replaceProfiles: Boolean = false,
        replaceSubscriptions: Boolean = false,
    ): Pair<Int, Int> {
        var addedProfiles = 0
        var addedSubs = 0

        if (newSubscriptions != null) {
            if (replaceSubscriptions) {
                _subscriptions.value = newSubscriptions
                addedSubs = newSubscriptions.size
            } else {
                val existingIds = _subscriptions.value.map { it.id }.toSet()
                val existingUrls = _subscriptions.value.map { it.url.lowercase() }.toSet()
                val toAdd = newSubscriptions.filter { it.id !in existingIds && it.url.lowercase() !in existingUrls }
                _subscriptions.value = _subscriptions.value + toAdd
                addedSubs = toAdd.size
            }
            persistSubscriptions()
        }

        if (newProfiles != null) {
            if (replaceProfiles) {
                _profiles.value = newProfiles
                addedProfiles = newProfiles.size
            } else {
                val existingIds = _profiles.value.map { it.id }.toSet()
                val toAdd = newProfiles.filter { it.id !in existingIds }
                _profiles.value = _profiles.value + toAdd
                addedProfiles = toAdd.size
            }
            persistProfiles()
            if (_activeId.value == null || profile(_activeId.value!!) == null) {
                _profiles.value.firstOrNull()?.id?.let { setActive(it) }
            }
        }

        return Pair(addedProfiles, addedSubs)
    }

    private fun persistProfiles() {
        store.putString(KEY_PROFILES, json.encodeToString(_profiles.value))
    }

    private fun persistSubscriptions() {
        store.putString(KEY_SUBS, json.encodeToString(_subscriptions.value))
    }

    private fun loadProfiles(): List<VpnProfile> {
        val raw = store.getString(KEY_PROFILES) ?: return emptyList()
        val loaded = runCatching { json.decodeFromString<List<VpnProfile>>(raw) }.getOrDefault(emptyList())
        // Purge broken proton-null profiles from the build #74 guest sync
        // on load (before any lazy list can crash on duplicate keys) and
        // drop any other duplicate profile ids, persisting the cleanup.
        val cleaned = loaded
            .filterNot {
                dev.valid7996.narcicgeteway.domain.proton.ProtonBuiltInServers
                    .isBrokenNullProfile(it)
            }
            .distinctBy { it.id }
        if (cleaned.size != loaded.size) {
            store.putString(KEY_PROFILES, json.encodeToString(cleaned))
        }
        return repairOpenVpnType(cleaned)
    }

    private fun repairOpenVpnType(profiles: List<VpnProfile>): List<VpnProfile> {
        var changed = false
        val repaired = profiles.map { profile ->
            val json = when (val source = profile.source) {
                is ProfileSource.SingBox -> source.json
                is ProfileSource.SingBoxConfig -> source.json
                else -> return@map profile
            }
            if (!json.contains("\"openvpn\"")) return@map profile
            val fixed = SingBoxJson.retypeOpenVpn(json) ?: return@map profile
            changed = true
            when (profile.source) {
                is ProfileSource.SingBox -> profile.copy(source = ProfileSource.SingBox(fixed))
                else -> profile.copy(source = ProfileSource.SingBoxConfig(fixed))
            }
        }
        if (changed) {
            store.putString(KEY_PROFILES, json.encodeToString(repaired))
        }
        return repaired
    }

    private fun loadSubscriptions(): List<Subscription> {
        val raw = store.getString(KEY_SUBS) ?: return emptyList()
        return runCatching { json.decodeFromString<List<Subscription>>(raw) }.getOrDefault(emptyList())
    }

    /** The subscriptions the app ships with when compiled with built-in default configs. */
    private fun defaultSubscriptions(): List<Subscription> = DefaultSubscriptionCatalog.subscriptions()

    /**
     * Seeds the ready-to-use Firefox VPN (Narcissus) server list locally so users see all
     * locations right away and are prompted to sign in / create an account on connect.
     */
    fun ensureBuiltInNarcissusServers(): Int {
        val existingSubs = loadSubscriptions().toMutableList()
        val hasSub = existingSubs.any { it.id == DEFAULT_SUB_FIREFOX_VPN }
        val existingServers = _profiles.value.filter { it.subscriptionId == DEFAULT_SUB_FIREFOX_VPN }
        if (existingServers.isNotEmpty() && hasSub) return 0

        val seeded = if (existingServers.isEmpty()) {
            dev.valid7996.narcicgeteway.domain.narcissus.NarcissusBuiltInServers.defaultProfiles(
                idGenerator = ::newId,
                addedAt = currentTimeMillis(),
                subscriptionId = DEFAULT_SUB_FIREFOX_VPN,
            )
        } else {
            emptyList()
        }
        if (seeded.isNotEmpty()) {
            _profiles.value = _profiles.value + seeded
            persistProfiles()
        }
        val count = _profiles.value.count { it.subscriptionId == DEFAULT_SUB_FIREFOX_VPN }
        val sub = Subscription(
            id = DEFAULT_SUB_FIREFOX_VPN,
            name = dev.valid7996.narcicgeteway.domain.narcissus.NarcissusBuiltInServers.SUBSCRIPTION_NAME,
            url = dev.valid7996.narcicgeteway.domain.narcissus.NarcissusBuiltInServers.REMOTE_SETTINGS_URL,
            enabled = true,
            serverCount = count,
        )
        if (!hasSub) {
            _subscriptions.value = listOf(sub) + existingSubs
        } else {
            _subscriptions.value = existingSubs.map {
                if (it.id == DEFAULT_SUB_FIREFOX_VPN) it.copy(serverCount = count) else it
            }
        }
        persistSubscriptions()
        return seeded.size
    }

    /**
     * Seeds the curated ready-to-use URnetwork server list locally (Best + top countries) so users
     * always see the full URnetwork country list out of the box like Firefox VPN, before opening
     * Settings or fetching live `/network/provider-locations`.
     */
    fun ensureBuiltInUrnetworkServers(): Int {
        val existingSubs = loadSubscriptions().toMutableList()
        val hasSub = existingSubs.any { it.id == DEFAULT_SUB_URNW }
        val existingServers = _profiles.value.filter { it.subscriptionId == DEFAULT_SUB_URNW }
        if (existingServers.isNotEmpty() && hasSub) {
            val currentSub = existingSubs.first { it.id == DEFAULT_SUB_URNW }
            if (currentSub.url.isNotBlank()) return 0
        }

        val seeded = if (existingServers.isEmpty()) {
            dev.valid7996.narcicgeteway.domain.config.UrnetworkBuiltInServers.defaultProfiles(
                addedAt = currentTimeMillis(),
                subscriptionId = DEFAULT_SUB_URNW,
            )
        } else {
            emptyList()
        }
        if (seeded.isNotEmpty()) {
            val kept = _profiles.value.filterNot { it.source is ProfileSource.Urnetwork && it.subscriptionId.isBlank() }
            _profiles.value = kept + seeded
            persistProfiles()
        }
        val count = _profiles.value.count { it.subscriptionId == DEFAULT_SUB_URNW }
        val sub = Subscription(
            id = DEFAULT_SUB_URNW,
            name = dev.valid7996.narcicgeteway.domain.config.UrnetworkBuiltInServers.SUBSCRIPTION_NAME,
            url = dev.valid7996.narcicgeteway.domain.config.UrnetworkBuiltInServers.REMOTE_LOCATIONS_URL,
            enabled = true,
            serverCount = count,
        )
        if (!hasSub) {
            _subscriptions.value = listOf(sub) + existingSubs
        } else {
            _subscriptions.value = existingSubs.map {
                if (it.id == DEFAULT_SUB_URNW) {
                    it.copy(
                        url = it.url.ifBlank { dev.valid7996.narcicgeteway.domain.config.UrnetworkBuiltInServers.REMOTE_LOCATIONS_URL },
                        serverCount = count,
                    )
                } else {
                    it
                }
            }
        }
        persistSubscriptions()
        return seeded.size
    }

    /**
     * Syncs the ready-made URnetwork server list from the live `/network/provider-locations`
     * answer: one profile per country plus a "Best (Automatic)" profile on top, under the
     * URnetwork subscription, so the servers page shows every country like the Firefox VPN
     * list does. Profile ids are stable, so a refresh updates the same profiles, keeps
     * their usage and ping, and the active server survives it. Countries that lost all
     * providers drop out; the old single ungrouped URnetwork profile is replaced by the
     * list. An empty list never wipes anything — it means the locations answer did not
     * come. Returns the number of country servers (best not counted).
     */
    fun syncUrnetworkServers(locations: List<dev.valid7996.narcicgeteway.domain.config.UrnetworkLocation>): Int {
        if (locations.isEmpty()) return 0
        val now = currentTimeMillis()
        val built = dev.valid7996.narcicgeteway.domain.config.UrnetworkBuiltInServers.buildProfiles(
            locations = locations,
            addedAt = now,
        )
        val existing = _profiles.value
        val existingById = existing.associateBy { it.id }
        val merged = built.map { fresh ->
            val old = existingById[fresh.id]
            if (old == null) fresh else fresh.copy(
                addedAt = old.addedAt,
                lastPingMs = old.lastPingMs,
                bytesDown = old.bytesDown,
                bytesUp = old.bytesUp,
            )
        }
        val mergedIds = merged.map { it.id }.toSet()
        val kept = existing.filterNot { p ->
            (p.subscriptionId == DEFAULT_SUB_URNW && p.id !in mergedIds) ||
                (p.source is ProfileSource.Urnetwork && p.subscriptionId.isBlank())
        }
        val previousActive = _activeId.value
        val unchanged = kept.size == existing.size && merged.all { fresh ->
            val old = existingById[fresh.id]
            old != null && old.name == fresh.name && old.source == fresh.source &&
                old.subscriptionId == fresh.subscriptionId && old.countryCode == fresh.countryCode
        }
        val subs = loadSubscriptions().toMutableList()
        val hasSub = subs.any { it.id == DEFAULT_SUB_URNW }
        val subUrl = dev.valid7996.narcicgeteway.domain.config.UrnetworkBuiltInServers.REMOTE_LOCATIONS_URL
        if (unchanged && hasSub && subs.first { it.id == DEFAULT_SUB_URNW }.url == subUrl) {
            return merged.size - 1
        }
        _profiles.value = kept.filterNot { it.id in mergedIds } + merged
        persistProfiles()
        val count = merged.size
        val sub = Subscription(
            id = DEFAULT_SUB_URNW,
            name = dev.valid7996.narcicgeteway.domain.config.UrnetworkBuiltInServers.SUBSCRIPTION_NAME,
            url = subUrl,
            enabled = true,
            lastUpdated = now,
            serverCount = count,
        )
        if (!hasSub) {
            _subscriptions.value = listOf(sub) + subs
        } else {
            _subscriptions.value = subs.map {
                if (it.id == DEFAULT_SUB_URNW) it.copy(url = subUrl, lastUpdated = now, serverCount = count) else it
            }
        }
        persistSubscriptions()
        if (previousActive != null && profile(previousActive) == null) {
            // The active URnetwork server vanished with the refresh; fall back to Best.
            setActive(dev.valid7996.narcicgeteway.domain.config.UrnetworkBuiltInServers.BEST_PROFILE_ID)
        } else if (_activeId.value == null) {
            setActive(dev.valid7996.narcicgeteway.domain.config.UrnetworkBuiltInServers.BEST_PROFILE_ID)
        }
        return merged.size - 1
    }

    /**
     * Seeds the curated ready-to-use TunnelBear OpenVPN server list (47 countries in Narcic
     * sing-box `openvpn-client` format) locally so users see them out of the box and are
     * prompted for their TunnelBear credentials when connecting.
     */
    fun ensureBuiltInTunnelBearServers(): Int {
        val existingSubs = loadSubscriptions().toMutableList()
        val hasSub = existingSubs.any { it.id == DEFAULT_SUB_TUNNELBEAR }
        val existingServers = _profiles.value.filter { it.subscriptionId == DEFAULT_SUB_TUNNELBEAR }
        if (existingServers.isNotEmpty() && hasSub) return 0

        val seeded = if (existingServers.isEmpty()) {
            dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearBuiltInServers.buildProfiles(
                addedAt = currentTimeMillis(),
                subscriptionId = DEFAULT_SUB_TUNNELBEAR,
            )
        } else {
            emptyList()
        }
        if (seeded.isNotEmpty()) {
            _profiles.value = _profiles.value + seeded
            persistProfiles()
        }
        val count = _profiles.value.count { it.subscriptionId == DEFAULT_SUB_TUNNELBEAR }
        val sub = Subscription(
            id = DEFAULT_SUB_TUNNELBEAR,
            name = dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearBuiltInServers.SUBSCRIPTION_NAME,
            url = dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearBuiltInServers.ACCOUNT_URL,
            enabled = true,
            serverCount = count,
        )
        if (!hasSub) {
            _subscriptions.value = listOf(sub) + existingSubs
        } else {
            _subscriptions.value = existingSubs.map {
                if (it.id == DEFAULT_SUB_TUNNELBEAR) it.copy(serverCount = count) else it
            }
        }
        persistSubscriptions()
        return seeded.size
    }

    fun syncBuiltInTunnelBearServers(): Int = syncTunnelBearServers()

    private fun syncTunnelBearServers(): Int {
        val now = currentTimeMillis()
        val built = dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearBuiltInServers.buildProfiles(
            addedAt = now,
            subscriptionId = DEFAULT_SUB_TUNNELBEAR,
            splitTcp = dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearRuntime.useSplitTcp.value,
        )
        val existing = _profiles.value
        val existingById = existing.associateBy { it.id }
        val merged = built.map { fresh ->
            val old = existingById[fresh.id]
            if (old == null) fresh else fresh.copy(
                addedAt = old.addedAt,
                lastPingMs = old.lastPingMs,
                bytesDown = old.bytesDown,
                bytesUp = old.bytesUp,
            )
        }
        val mergedIds = merged.map { it.id }.toSet()
        val kept = existing.filterNot { it.subscriptionId == DEFAULT_SUB_TUNNELBEAR && it.id !in mergedIds }
        _profiles.value = kept.filterNot { it.id in mergedIds } + merged
        persistProfiles()
        val count = merged.size
        val subs = loadSubscriptions().toMutableList()
        val hasSub = subs.any { it.id == DEFAULT_SUB_TUNNELBEAR }
        val sub = Subscription(
            id = DEFAULT_SUB_TUNNELBEAR,
            name = dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearBuiltInServers.SUBSCRIPTION_NAME,
            url = dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearBuiltInServers.ACCOUNT_URL,
            enabled = true,
            lastUpdated = now,
            serverCount = count,
        )
        if (!hasSub) {
            _subscriptions.value = listOf(sub) + subs
        } else {
            _subscriptions.value = subs.map {
                if (it.id == DEFAULT_SUB_TUNNELBEAR) it.copy(url = sub.url, lastUpdated = now, serverCount = count) else it
            }
        }
        persistSubscriptions()
        return count
    }

    /**
     * Seeds the curated initial Windscribe server list so users see the Windscribe catalog inside the
     * Engines tab right away; signing in replaces it with their live datacenter inventory.
     */
    fun ensureBuiltInWindscribeServers(): Int {
        val existingSubs = loadSubscriptions().toMutableList()
        val hasSub = existingSubs.any { it.id == DEFAULT_SUB_WINDSCRIBE }
        val existingServers = _profiles.value.filter { it.subscriptionId == DEFAULT_SUB_WINDSCRIBE }
        val allStaleCurated = existingServers.isNotEmpty() && existingServers.all {
            it.windscribeSettings()?.serverId?.startsWith("ws-curated-") == true
        }
        if (existingServers.isNotEmpty() && !allStaleCurated && hasSub) return 0

        val seeded = if (existingServers.isEmpty() || allStaleCurated) {
            dev.valid7996.narcicgeteway.domain.windscribe.WindscribeBuiltInServers.defaultProfiles(
                addedAt = currentTimeMillis(),
                subscriptionId = DEFAULT_SUB_WINDSCRIBE,
            )
        } else {
            emptyList()
        }
        if (seeded.isNotEmpty()) {
            val baseProfiles = if (allStaleCurated) {
                _profiles.value.filterNot { it.subscriptionId == DEFAULT_SUB_WINDSCRIBE }
            } else {
                _profiles.value
            }
            _profiles.value = baseProfiles + seeded
            persistProfiles()
        }
        val count = _profiles.value.count { it.subscriptionId == DEFAULT_SUB_WINDSCRIBE }
        val sub = Subscription(
            id = DEFAULT_SUB_WINDSCRIBE,
            name = dev.valid7996.narcicgeteway.domain.windscribe.WindscribeBuiltInServers.SUBSCRIPTION_NAME,
            url = dev.valid7996.narcicgeteway.domain.windscribe.WindscribeBuiltInServers.ACCOUNT_URL,
            enabled = true,
            serverCount = count,
        )
        if (!hasSub) {
            _subscriptions.value = listOf(sub) + existingSubs
        } else {
            _subscriptions.value = existingSubs.map {
                if (it.id == DEFAULT_SUB_WINDSCRIBE) it.copy(serverCount = count) else it
            }
        }
        persistSubscriptions()
        return seeded.size
    }

    fun syncWindscribeServers(nodes: List<dev.valid7996.narcicgeteway.domain.config.WindscribeProfile>): Int {
        if (nodes.isEmpty()) return 0
        val now = currentTimeMillis()
        val protocol = dev.valid7996.narcicgeteway.domain.windscribe.WindscribeRuntime.protocol.value
        val fresh = nodes.map { settings ->
            VpnProfile.fromWindscribe(
                settings = settings,
                addedAt = now,
                subscriptionId = DEFAULT_SUB_WINDSCRIBE,
                protocol = protocol,
            )
        }
        val existing = _profiles.value
        val existingById = existing.associateBy { it.id }
        val merged = fresh.map { node ->
            val old = existingById[node.id]
            if (old == null) node else node.copy(
                addedAt = old.addedAt,
                lastPingMs = old.lastPingMs,
                bytesDown = old.bytesDown,
                bytesUp = old.bytesUp,
            )
        }
        val mergedIds = merged.map { it.id }.toSet()
        // Keep user-imported Windscribe .conf tunnels alongside live API datacenter entries.
        val kept = existing.filterNot {
            it.subscriptionId == DEFAULT_SUB_WINDSCRIBE &&
                it.windscribeSettings()?.isManualImport != true &&
                it.id !in mergedIds
        }
        _profiles.value = kept.filterNot { it.id in mergedIds } + merged
        persistProfiles()
        val count = _profiles.value.count { it.subscriptionId == DEFAULT_SUB_WINDSCRIBE }
        val subs = loadSubscriptions().toMutableList()
        val hasSub = subs.any { it.id == DEFAULT_SUB_WINDSCRIBE }
        val sub = Subscription(
            id = DEFAULT_SUB_WINDSCRIBE,
            name = dev.valid7996.narcicgeteway.domain.windscribe.WindscribeBuiltInServers.SUBSCRIPTION_NAME,
            url = dev.valid7996.narcicgeteway.domain.windscribe.WindscribeBuiltInServers.ACCOUNT_URL,
            enabled = true,
            lastUpdated = now,
            serverCount = count,
        )
        if (!hasSub) {
            _subscriptions.value = listOf(sub) + subs
        } else {
            _subscriptions.value = subs.map {
                if (it.id == DEFAULT_SUB_WINDSCRIBE) it.copy(lastUpdated = now, serverCount = count) else it
            }
        }
        persistSubscriptions()
        return count
    }

    fun ensureBuiltInWarpServers(): Int {
        val existingSubs = loadSubscriptions().toMutableList()
        val hasSub = existingSubs.any { it.id == DEFAULT_SUB_WARP }
        val existingServers = _profiles.value.filter { it.subscriptionId == DEFAULT_SUB_WARP }
        val activeSettings = dev.valid7996.narcicgeteway.domain.warp.WarpRuntime.settings.value
        val desired = dev.valid7996.narcicgeteway.domain.warp.WarpBuiltInServers.defaultProfiles(
            addedAt = currentTimeMillis(),
            subscriptionId = DEFAULT_SUB_WARP,
            settings = activeSettings,
        )
        val seeded = if (existingServers.isEmpty()) desired else emptyList()
        if (seeded.isNotEmpty()) {
            val ids = seeded.map { it.id }.toSet()
            _profiles.value = _profiles.value.filterNot { it.id in ids } + seeded
            persistProfiles()
        }
        val count = _profiles.value.count { it.subscriptionId == DEFAULT_SUB_WARP }
        val sub = Subscription(
            id = DEFAULT_SUB_WARP,
            name = dev.valid7996.narcicgeteway.domain.warp.WarpBuiltInServers.SUBSCRIPTION_NAME,
            url = "warp://cloudflareclient.com",
            enabled = true,
            serverCount = count,
        )
        if (!hasSub) {
            _subscriptions.value = listOf(sub) + existingSubs
        } else {
            _subscriptions.value = existingSubs.map {
                if (it.id == DEFAULT_SUB_WARP) it.copy(serverCount = count) else it
            }
        }
        persistSubscriptions()
        return seeded.size
    }

    /** Refreshes Cloudflare WARP built-in entries while preserving user ping measurements and traffic stats. */
    fun syncWarpServers(
        settings: dev.valid7996.narcicgeteway.domain.config.WarpProfile = dev.valid7996.narcicgeteway.domain.warp.WarpRuntime.settings.value,
    ): Int {
        val now = currentTimeMillis()
        val existing = _profiles.value
        val existingById = existing.filter { it.subscriptionId == DEFAULT_SUB_WARP }.associateBy { it.id }
        val fresh = dev.valid7996.narcicgeteway.domain.warp.WarpBuiltInServers.defaultProfiles(
            addedAt = now,
            subscriptionId = DEFAULT_SUB_WARP,
            settings = settings,
        )
        val merged = fresh.map { node ->
            val old = existingById[node.id]
            if (old == null) node else node.copy(
                addedAt = old.addedAt,
                lastPingMs = old.lastPingMs,
                bytesDown = old.bytesDown,
                bytesUp = old.bytesUp,
            )
        }
        val mergedIds = merged.map { it.id }.toSet()
        val kept = existing.filterNot { it.subscriptionId == DEFAULT_SUB_WARP }
        _profiles.value = kept.filterNot { it.id in mergedIds } + merged
        persistProfiles()
        val count = _profiles.value.count { it.subscriptionId == DEFAULT_SUB_WARP }
        val subs = loadSubscriptions().toMutableList()
        val hasSub = subs.any { it.id == DEFAULT_SUB_WARP }
        val sub = Subscription(
            id = DEFAULT_SUB_WARP,
            name = dev.valid7996.narcicgeteway.domain.warp.WarpBuiltInServers.SUBSCRIPTION_NAME,
            url = "warp://cloudflareclient.com",
            enabled = true,
            lastUpdated = now,
            serverCount = count,
        )
        if (!hasSub) {
            _subscriptions.value = listOf(sub) + subs
        } else {
            _subscriptions.value = subs.map {
                if (it.id == DEFAULT_SUB_WARP) it.copy(lastUpdated = now, serverCount = count) else it
            }
        }
        persistSubscriptions()
        return count
    }

    /** Seeds curated Shadowmere Outline servers (idempotent, respects tombstones). */
    fun ensureBuiltInOutlineServers(): Int {
        val existingSubs = loadSubscriptions().toMutableList()
        val hasSub = existingSubs.any { it.id == DEFAULT_SUB_OUTLINE }
        val existingServers = _profiles.value.filter { it.subscriptionId == DEFAULT_SUB_OUTLINE }
        val now = currentTimeMillis()
        val tombstones = dev.valid7996.narcicgeteway.domain.outline.OutlineRuntime.settings.value.tombstones
        val desired = if (existingServers.isEmpty()) {
            dev.valid7996.narcicgeteway.domain.outline.OutlineBuiltInServers
                .defaultProfiles(addedAt = now, subscriptionId = DEFAULT_SUB_OUTLINE)
                .filterNot { it.id in tombstones }
        } else {
            emptyList()
        }
        if (desired.isNotEmpty()) {
            val ids = desired.map { it.id }.toHashSet()
            _profiles.value = _profiles.value.filterNot { it.id in ids } + desired
            persistProfiles()
        }
        val count = _profiles.value.count { it.subscriptionId == DEFAULT_SUB_OUTLINE }
        val sub = Subscription(
            id = DEFAULT_SUB_OUTLINE,
            name = dev.valid7996.narcicgeteway.domain.outline.OutlineBuiltInServers.SUBSCRIPTION_NAME,
            url = "outline://shadowmere.xyz",
            enabled = true,
            serverCount = count,
        )
        if (!hasSub) {
            _subscriptions.value = listOf(sub) + existingSubs
        } else {
            _subscriptions.value = existingSubs.map {
                if (it.id == DEFAULT_SUB_OUTLINE) it.copy(serverCount = count) else it
            }
        }
        persistSubscriptions()
        return desired.size
    }

    /** Merges newly fetched Outline servers into the built-in Outline group, respecting tombstones & favorites. */
    fun mergeOutlineServers(
        incoming: List<dev.valid7996.narcicgeteway.domain.outline.OutlineParsedServer>,
        now: Long = currentTimeMillis(),
    ): Triple<Int, Int, Int> {
        val prevIds = _profiles.value.filter { it.subscriptionId == DEFAULT_SUB_OUTLINE }.map { it.id }.toHashSet()
        val settings = dev.valid7996.narcicgeteway.domain.outline.OutlineRuntime.settings.value
        val merged = dev.valid7996.narcicgeteway.domain.outline.OutlineBuiltInServers.mergeProfiles(
            existingAll = _profiles.value,
            incoming = incoming,
            tombstones = settings.tombstones,
            favorites = settings.favorites,
            now = now,
            subscriptionId = DEFAULT_SUB_OUTLINE,
        )
        _profiles.value = merged
        persistProfiles()
        val outlineAfter = merged.filter { it.subscriptionId == DEFAULT_SUB_OUTLINE }
        val addedCount = outlineAfter.count { it.id !in prevIds }
        val updatedCount = incoming.size.coerceAtMost(outlineAfter.size)
        updateOutlineSubscriptionMeta(now, outlineAfter.size)
        return Triple(addedCount, updatedCount, outlineAfter.size)
    }

    /** Adds or updates user-pasted `ss://` or `ssconf://` Outline keys and keeps them across list refreshes. */
    fun upsertUserOutlineServers(
        items: List<dev.valid7996.narcicgeteway.domain.outline.OutlineParsedServer>,
        now: Long = currentTimeMillis(),
    ): List<String> {
        if (items.isEmpty()) return emptyList()
        val existingById = _profiles.value.associateBy { it.id }
        val newProfiles = items.map { item ->
            val pid = dev.valid7996.narcicgeteway.domain.outline.OutlineBuiltInServers.profileIdFor(item.serverId)
            val old = existingById[pid]
            dev.valid7996.narcicgeteway.domain.outline.OutlineBuiltInServers.toProfile(
                parsed = item,
                addedAt = now,
                subscriptionId = DEFAULT_SUB_OUTLINE,
                existing = old,
            )
        }
        val replaceIds = newProfiles.map { it.id }.toHashSet()
        _profiles.value = newProfiles + _profiles.value.filterNot { it.id in replaceIds }
        persistProfiles()
        val count = _profiles.value.count { it.subscriptionId == DEFAULT_SUB_OUTLINE }
        updateOutlineSubscriptionMeta(now, count)
        return newProfiles.map { it.id }
    }

    /** Updates direct/WARP-carrier status and consecutive failure count after testing an Outline server. */
    fun updateOutlineViaCf(profileId: String, viaCf: Boolean, latencyMs: Int?) {
        var changed = false
        _profiles.value = _profiles.value.map { p ->
            if (p.id != profileId) return@map p
            val o = p.outlineSettings() ?: return@map p
            val ok = latencyMs != null && latencyMs > 0
            val nextFails = if (ok) 0 else o.fails + 1
            val nextViaCf = if (ok) viaCf else o.viaCf
            val nextLabel = buildString {
                append(o.method)
                if (nextViaCf) append(" · WARP")
                else if (o.prefix) append(" · prefix")
            }
            changed = true
            p.copy(
                transportLabel = nextLabel,
                source = ProfileSource.Outline(o.copy(viaCf = nextViaCf, fails = nextFails)),
                lastPingMs = latencyMs ?: p.lastPingMs,
            )
        }
        if (changed) persistProfiles()
    }

    /** Removes non-favorite failed Outline servers, recording tombstones, and returns removed profiles for undo. */
    fun removeDeadOutlineServers(): List<VpnProfile> {
        val favorites = dev.valid7996.narcicgeteway.domain.outline.OutlineRuntime.settings.value.favorites
        val dead = _profiles.value.filter { p ->
            p.subscriptionId == DEFAULT_SUB_OUTLINE &&
                p.id !in favorites &&
                p.lastPingMs != null &&
                p.lastPingMs <= 0 &&
                p.outlineSettings()?.userAdded != true
        }
        if (dead.isEmpty()) return emptyList()
        val deadIds = dead.map { it.id }.toHashSet()
        dev.valid7996.narcicgeteway.domain.outline.OutlineRuntime.addTombstones(deadIds)
        _profiles.value = _profiles.value.filterNot { it.id in deadIds }
        if (_activeId.value in deadIds) setActive(_profiles.value.firstOrNull { it.isOutline }?.id ?: _profiles.value.firstOrNull()?.id)
        persistProfiles()
        updateOutlineSubscriptionMeta(currentTimeMillis(), _profiles.value.count { it.subscriptionId == DEFAULT_SUB_OUTLINE })
        return dead
    }

    /** Restores Outline profiles after an undo action and clears their tombstones. */
    fun restoreOutlineServers(profiles: List<VpnProfile>) {
        if (profiles.isEmpty()) return
        val ids = profiles.map { it.id }.toHashSet()
        dev.valid7996.narcicgeteway.domain.outline.OutlineRuntime.removeTombstones(ids)
        _profiles.value = _profiles.value.filterNot { it.id in ids } + profiles
        persistProfiles()
        updateOutlineSubscriptionMeta(currentTimeMillis(), _profiles.value.count { it.subscriptionId == DEFAULT_SUB_OUTLINE })
    }

    private fun updateOutlineSubscriptionMeta(now: Long, count: Int) {
        val subs = loadSubscriptions().toMutableList()
        val hasSub = subs.any { it.id == DEFAULT_SUB_OUTLINE }
        val sub = Subscription(
            id = DEFAULT_SUB_OUTLINE,
            name = dev.valid7996.narcicgeteway.domain.outline.OutlineBuiltInServers.SUBSCRIPTION_NAME,
            url = "outline://shadowmere.xyz",
            enabled = true,
            lastUpdated = now,
            serverCount = count,
        )
        _subscriptions.value = if (!hasSub) {
            listOf(sub) + subs
        } else {
            subs.map { if (it.id == DEFAULT_SUB_OUTLINE) it.copy(lastUpdated = now, serverCount = count) else it }
        }
        persistSubscriptions()
    }

    /** Inserts or refreshes Proton VPN profiles under [DEFAULT_SUB_PROTON], preserving pings & stats. */
    fun upsertProtonServers(
        servers: List<dev.valid7996.narcicgeteway.domain.proton.ProtonProfile>,
        replaceExisting: Boolean = false,
    ): Int {
        if (servers.isEmpty() && !replaceExisting) return 0
        val now = currentTimeMillis()
        val existing = _profiles.value
        val existingProtonById = existing.filter { it.subscriptionId == DEFAULT_SUB_PROTON }.associateBy { it.id }
        val nonProton = existing.filterNot { it.subscriptionId == DEFAULT_SUB_PROTON }
        // Drop null-host entries and duplicate ids before they can reach
        // the lazy server grid (duplicate key crash, build #74), and purge
        // already-stored proton-null profiles from that sync.
        val cleanServers = servers
            .filter { it.entryIp.isNotBlank() && !it.entryIp.equals("null", ignoreCase = true) }
            .distinctBy {
                dev.valid7996.narcicgeteway.domain.proton.ProtonBuiltInServers
                    .profileIdFor(it.entryIp, it.logicalName)
            }
        val incomingProfiles = cleanServers.map { s ->
            val id = dev.valid7996.narcicgeteway.domain.proton.ProtonBuiltInServers.profileIdFor(s.entryIp, s.logicalName)
            dev.valid7996.narcicgeteway.domain.proton.ProtonBuiltInServers.toProfile(
                settings = s,
                addedAt = now,
                subscriptionId = DEFAULT_SUB_PROTON,
                existing = existingProtonById[id],
            )
        }
        val incomingIds = incomingProfiles.map { it.id }.toHashSet()
        val keptProton = if (replaceExisting) {
            emptyList()
        } else {
            existing.filter { it.subscriptionId == DEFAULT_SUB_PROTON && it.id !in incomingIds }
                .filterNot {
                    dev.valid7996.narcicgeteway.domain.proton.ProtonBuiltInServers
                        .isBrokenNullProfile(it)
                }
                .distinctBy { it.id }
        }
        _profiles.value = (nonProton.filterNot { it.id in incomingIds } + keptProton + incomingProfiles)
            .distinctBy { it.id }
        persistProfiles()
        val count = _profiles.value.count { it.subscriptionId == DEFAULT_SUB_PROTON }
        updateProtonSubscriptionMeta(now, count)
        if (_activeId.value == null || profile(_activeId.value!!) == null) {
            setActive(_profiles.value.firstOrNull { it.isProton }?.id ?: _profiles.value.firstOrNull()?.id)
        }
        return incomingProfiles.size
    }

    /** Clears all Proton VPN profiles and the built-in Proton group on sign-out. */
    fun clearProtonServers() {
        val currentActive = _activeId.value
        _profiles.value = _profiles.value.filterNot { it.subscriptionId == DEFAULT_SUB_PROTON || it.isProton }
        persistProfiles()
        _subscriptions.value = loadSubscriptions().filterNot { it.id == DEFAULT_SUB_PROTON }
        persistSubscriptions()
        if (currentActive != null && profile(currentActive) == null) {
            setActive(_profiles.value.firstOrNull()?.id)
        }
    }

    private fun updateProtonSubscriptionMeta(now: Long, count: Int) {
        val subs = loadSubscriptions().toMutableList()
        val hasSub = subs.any { it.id == DEFAULT_SUB_PROTON }
        val sub = Subscription(
            id = DEFAULT_SUB_PROTON,
            name = dev.valid7996.narcicgeteway.domain.proton.ProtonBuiltInServers.SUBSCRIPTION_NAME,
            url = dev.valid7996.narcicgeteway.domain.proton.ProtonBuiltInServers.SIGN_IN_URL,
            enabled = true,
            lastUpdated = now,
            serverCount = count,
        )
        _subscriptions.value = if (!hasSub) {
            listOf(sub) + subs
        } else {
            subs.map { if (it.id == DEFAULT_SUB_PROTON) it.copy(lastUpdated = now, serverCount = count) else it }
        }
        persistSubscriptions()
    }

    /** Seeds the bundled ArgoVPN bridges, falcons, and public servers once if missing. */
    fun ensureBuiltInArgoServers(): Int {
        val existingSubs = loadSubscriptions().toMutableList()
        val hasSub = existingSubs.any { it.id == DEFAULT_SUB_ARGO }
        val existingServers = _profiles.value.filter { it.subscriptionId == DEFAULT_SUB_ARGO }
        if (existingServers.isNotEmpty() && hasSub) return 0

        val st = dev.valid7996.narcicgeteway.domain.argo.ArgoRuntime.settings.value
        val customArgo = existingServers.mapNotNull { it.argoSettings() }.filter { it.userAdded }
        val seeded = if (existingServers.isEmpty()) {
            dev.valid7996.narcicgeteway.domain.argo.ArgoBuiltInServers.buildVpnProfiles(
                settings = st,
                existingCustom = customArgo,
            )
        } else {
            emptyList()
        }
        if (seeded.isNotEmpty()) {
            val ids = seeded.map { it.id }.toHashSet()
            _profiles.value = _profiles.value.filterNot { it.id in ids } + seeded
            persistProfiles()
        }
        val count = _profiles.value.count { it.subscriptionId == DEFAULT_SUB_ARGO }
        if (!hasSub) {
            val now = currentTimeMillis()
            val sub = Subscription(
                id = DEFAULT_SUB_ARGO,
                name = dev.valid7996.narcicgeteway.domain.argo.ArgoBuiltInServers.SUBSCRIPTION_TITLE,
                url = dev.valid7996.narcicgeteway.domain.argo.ArgoBuiltInServers.SUBSCRIPTION_URL,
                enabled = true,
                lastUpdated = now,
                serverCount = count,
            )
            _subscriptions.value = listOf(sub) + existingSubs
            persistSubscriptions()
        } else if (seeded.isNotEmpty()) {
            _subscriptions.value = existingSubs.map {
                if (it.id == DEFAULT_SUB_ARGO) it.copy(serverCount = count) else it
            }
            persistSubscriptions()
        }
        return seeded.size
    }

    /** Merges newly harvested or manually imported ArgoVPN endpoints under [DEFAULT_SUB_ARGO]. */
    fun upsertArgoServers(
        servers: List<dev.valid7996.narcicgeteway.domain.argo.ArgoProfile>,
        replaceExisting: Boolean = false,
    ): Int {
        if (servers.isEmpty() && !replaceExisting) return 0
        val now = currentTimeMillis()
        val existing = _profiles.value
        val existingByEpId = existing
            .filter { it.subscriptionId == DEFAULT_SUB_ARGO }
            .mapNotNull { vp -> vp.argoSettings()?.let { it.endpointId to vp } }
            .toMap()
        val nonArgo = existing.filterNot { it.subscriptionId == DEFAULT_SUB_ARGO }
        val argoSettings = dev.valid7996.narcicgeteway.domain.argo.ArgoRuntime.settings.value

        val incomingMerged = LinkedHashMap<String, VpnProfile>()
        if (!replaceExisting) {
            existing.filter { it.subscriptionId == DEFAULT_SUB_ARGO }.forEach { vp ->
                vp.argoSettings()?.let { incomingMerged[it.endpointId] = vp }
            }
        }
        for (rawEp in servers) {
            val ep = rawEp.normalized()
            if (ep.endpointId in argoSettings.removedIds) continue
            val prevVp = existingByEpId[ep.endpointId]
            val prevEp = prevVp?.argoSettings()
            val combinedEp = if (prevEp == null) {
                ep
            } else {
                ep.copy(
                    v0 = maxOf(ep.v0, prevEp.v0),
                    cc0 = ep.cc0.ifBlank { prevEp.cc0 },
                    ip0 = ep.ip0.ifBlank { prevEp.ip0 },
                    seen = maxOf(ep.seen, prevEp.seen),
                    userAdded = ep.userAdded || prevEp.userAdded,
                    headers = ep.headers.ifEmpty { prevEp.headers },
                )
            }
            incomingMerged[combinedEp.endpointId] =
                dev.valid7996.narcicgeteway.domain.argo.ArgoBuiltInServers.toVpnProfile(
                    argo = combinedEp,
                    probe = argoSettings.results[combinedEp.endpointId],
                    existing = prevVp,
                )
        }
        val finalArgo = incomingMerged.values.sortedWith(
            compareByDescending<VpnProfile> { (it.lastPingMs ?: -1) > 0 }
                .thenBy { val p = it.lastPingMs ?: -1; if (p > 0) p else Int.MAX_VALUE }
                .thenByDescending { (it.argoSettings()?.v0 ?: 0L) > 0L }
                .thenByDescending { it.argoSettings()?.seen ?: 0L },
        )
        val finalIds = finalArgo.map { it.id }.toHashSet()
        _profiles.value = nonArgo.filterNot { it.id in finalIds } + finalArgo
        persistProfiles()
        updateArgoSubscriptionMeta(now, finalArgo.size)
        return servers.size
    }

    /** Updates ping/country fields for already-stored Argo profiles without replacing non-Argo items. */
    fun updateArgoProbeStates(updatedArgoProfiles: List<VpnProfile>) {
        if (updatedArgoProfiles.isEmpty()) return
        val byId = updatedArgoProfiles.associateBy { it.id }
        _profiles.value = _profiles.value.map { vp -> byId[vp.id] ?: vp }
        persistProfiles()
    }

    private fun updateArgoSubscriptionMeta(now: Long, count: Int) {
        val subs = loadSubscriptions().toMutableList()
        val hasSub = subs.any { it.id == DEFAULT_SUB_ARGO }
        val sub = Subscription(
            id = DEFAULT_SUB_ARGO,
            name = dev.valid7996.narcicgeteway.domain.argo.ArgoBuiltInServers.SUBSCRIPTION_TITLE,
            url = dev.valid7996.narcicgeteway.domain.argo.ArgoBuiltInServers.SUBSCRIPTION_URL,
            enabled = true,
            lastUpdated = now,
            serverCount = count,
        )
        _subscriptions.value = if (!hasSub) {
            listOf(sub) + subs
        } else {
            subs.map { if (it.id == DEFAULT_SUB_ARGO) it.copy(lastUpdated = now, serverCount = count) else it }
        }
        persistSubscriptions()
    }

    /** Seeds the default Geph auto-select entry so Geph shows immediately inside the Engines tab. */
    fun ensureBuiltInGephServers(): Int {
        val existingSubs = loadSubscriptions().toMutableList()
        val hasSub = existingSubs.any { it.id == DEFAULT_SUB_GEPH }
        val existingServers = _profiles.value.filter { it.subscriptionId == DEFAULT_SUB_GEPH }
        if (existingServers.isNotEmpty() && hasSub) return 0

        val seeded = if (existingServers.isEmpty()) {
            dev.valid7996.narcicgeteway.domain.geph.GephBuiltInServers.defaultProfiles(
                addedAt = currentTimeMillis(),
                subscriptionId = DEFAULT_SUB_GEPH,
                allowDirect = dev.valid7996.narcicgeteway.domain.geph.GephRuntime.allowDirect.value,
            )
        } else {
            emptyList()
        }
        if (seeded.isNotEmpty()) {
            _profiles.value = _profiles.value + seeded
            persistProfiles()
        }
        val count = _profiles.value.count { it.subscriptionId == DEFAULT_SUB_GEPH }
        val sub = Subscription(
            id = DEFAULT_SUB_GEPH,
            name = dev.valid7996.narcicgeteway.domain.geph.GephBuiltInServers.SUBSCRIPTION_NAME,
            url = dev.valid7996.narcicgeteway.domain.geph.GephBuiltInServers.ACCOUNT_URL,
            enabled = true,
            serverCount = count,
        )
        if (!hasSub) {
            _subscriptions.value = listOf(sub) + existingSubs
        } else {
            _subscriptions.value = existingSubs.map {
                if (it.id == DEFAULT_SUB_GEPH) it.copy(serverCount = count) else it
            }
        }
        persistSubscriptions()
        return seeded.size
    }

    /** Seeds the default Lantern auto entry so Lantern shows immediately inside the Engines tab. */
    /**
     * Narcic TG server entries: one per local gateway mode (FakeTLS ee,
     * padded dd, SOCKS5), selectable in the servers list like every other
     * engine. Connecting one from Home starts the gateway proxy-only in
     * the foreground service; the tg:// link for Telegram is copied from
     * the engine detail page (actual bound port + persistent secret).
     */
    fun ensureBuiltInNarcicTgServers(): Int {
        val existingSubs = loadSubscriptions().toMutableList()
        val hasSub = existingSubs.any { it.id == DEFAULT_SUB_NARCIC_TG }
        val existingServers = _profiles.value.filter { it.subscriptionId == DEFAULT_SUB_NARCIC_TG }
        if (existingServers.isNotEmpty() && hasSub) return 0
        val seeded = if (existingServers.isEmpty()) {
            listOf(
                VpnProfile.fromNarcicTg(
                    settings = dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTgProfile(
                        mode = dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTgMode.FakeTls.name,
                    ),
                    id = "narcic-tg-ee",
                    addedAt = currentTimeMillis(),
                    name = "Narcic TG · FakeTLS",
                    subscriptionId = DEFAULT_SUB_NARCIC_TG,
                ),
                VpnProfile.fromNarcicTg(
                    settings = dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTgProfile(
                        mode = dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTgMode.Padded.name,
                    ),
                    id = "narcic-tg-dd",
                    addedAt = currentTimeMillis(),
                    name = "Narcic TG · MTProto dd",
                    subscriptionId = DEFAULT_SUB_NARCIC_TG,
                ),
                VpnProfile.fromNarcicTg(
                    settings = dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTgProfile(
                        mode = dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTgMode.Socks5.name,
                    ),
                    id = "narcic-tg-socks5",
                    addedAt = currentTimeMillis(),
                    name = "Narcic TG · SOCKS5",
                    subscriptionId = DEFAULT_SUB_NARCIC_TG,
                ),
            )
        } else {
            emptyList()
        }
        if (seeded.isNotEmpty()) {
            _profiles.value = _profiles.value + seeded
            persistProfiles()
        }
        val count = _profiles.value.count { it.subscriptionId == DEFAULT_SUB_NARCIC_TG }
        val sub = Subscription(
            id = DEFAULT_SUB_NARCIC_TG,
            name = "Narcic TG",
            url = "",
            enabled = true,
            serverCount = count,
        )
        if (!hasSub) {
            _subscriptions.value = listOf(sub) + existingSubs
        } else {
            _subscriptions.value = existingSubs.map {
                if (it.id == DEFAULT_SUB_NARCIC_TG) it.copy(serverCount = count) else it
            }
        }
        persistSubscriptions()
        return seeded.size
    }

    fun ensureBuiltInLanternServers(): Int {
        val existingSubs = loadSubscriptions().toMutableList()
        val hasSub = existingSubs.any { it.id == DEFAULT_SUB_LANTERN }
        val existingServers = _profiles.value.filter { it.subscriptionId == DEFAULT_SUB_LANTERN }
        if (existingServers.isNotEmpty() && hasSub) return 0

        val seeded = if (existingServers.isEmpty()) {
            listOf(
                VpnProfile.fromLantern(
                    settings = dev.valid7996.narcicgeteway.domain.config.LanternProfile(),
                    id = BUILTIN_LANTERN_ID,
                    addedAt = currentTimeMillis(),
                    name = "Lantern",
                    subscriptionId = DEFAULT_SUB_LANTERN,
                ),
            )
        } else {
            emptyList()
        }
        if (seeded.isNotEmpty()) {
            _profiles.value = _profiles.value + seeded
            persistProfiles()
        }
        val count = _profiles.value.count { it.subscriptionId == DEFAULT_SUB_LANTERN }
        val sub = Subscription(
            id = DEFAULT_SUB_LANTERN,
            name = "Lantern",
            // Blank on purpose: the core fetches its own config, and a blank url
            // makes updateSubscription() a no-op instead of a generic fetch.
            url = "",
            enabled = true,
            serverCount = count,
        )
        if (!hasSub) {
            _subscriptions.value = listOf(sub) + existingSubs
        } else {
            _subscriptions.value = existingSubs.map {
                if (it.id == DEFAULT_SUB_LANTERN) it.copy(serverCount = count) else it
            }
        }
        persistSubscriptions()
        return seeded.size
    }

    /**
     * Materializes the locations the Lantern core reported
     * ([dev.valid7996.narcicgeteway.domain.config.LanternLocationStore])
     * as selectable entries in the Lantern servers list, next to the auto
     * entry — the same built-in-server pattern as Geph/WARP. Each location
     * is a real Lantern profile whose serverTag is the core's current tag
     * for that place, so selecting it and connecting goes through the
     * existing connectToServer(tag) path.
     *
     * Idempotent across fetches: profile ids are keyed by
     * city+country+protocol (tags rotate per config), existing entries are
     * updated in place keeping selection, ping and traffic counters, stale
     * locations are dropped unless one is the active profile, and manual
     * Lantern profiles (blank subscription) are never touched. A stored
     * -1 ping on a Lantern entry is the old fake "timeout" (there was no
     * probe) and is cleared. Returns the number of Lantern list entries.
     */
    fun syncBuiltInLanternServers(
        locations: List<dev.valid7996.narcicgeteway.domain.config.LanternLocation>,
    ): Int {
        if (locations.isEmpty()) return 0
        ensureBuiltInLanternServers()
        val desired = locations.associateBy { it.profileId }
        val auto = _profiles.value.firstOrNull { it.id == BUILTIN_LANTERN_ID }
            ?: _profiles.value.firstOrNull {
                it.subscriptionId == DEFAULT_SUB_LANTERN && it.lanternSettings()?.serverTag.isNullOrBlank()
            }
        val base = auto?.lanternSettings()
            ?: dev.valid7996.narcicgeteway.domain.config.LanternProfile()

        fun locationProfile(
            location: dev.valid7996.narcicgeteway.domain.config.LanternLocation,
            existing: VpnProfile?,
        ): VpnProfile = VpnProfile.fromLantern(
            settings = base.copy(serverTag = location.tag, country = location.countryCode),
            id = location.profileId,
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = location.label,
            subscriptionId = DEFAULT_SUB_LANTERN,
        ).copy(
            // The core's own probe RTT is the real ping for this location;
            // it replaces any stored "needs connection" placeholder.
            lastPingMs = location.pingMs
                ?: existing?.lastPingMs?.takeIf { it > 0 },
            bytesDown = existing?.bytesDown ?: 0,
            bytesUp = existing?.bytesUp ?: 0,
        )

        val kept = _profiles.value.filterNot {
            it.subscriptionId == DEFAULT_SUB_LANTERN &&
                it.id != BUILTIN_LANTERN_ID &&
                it.id !in desired &&
                it.id != _activeId.value
        }
        val updated = kept.map { profile ->
            val location = desired[profile.id]
            when {
                location != null -> locationProfile(location, profile)
                // Auto entry: its ping is the fastest location the core
                // probed (auto-select picks from exactly these), unless a
                // through-tunnel measurement already stored a real number.
                profile.id == BUILTIN_LANTERN_ID -> {
                    val fastest = locations.mapNotNull { it.pingMs }.minOrNull()
                    when {
                        fastest != null && (profile.lastPingMs == null || profile.lastPingMs <= 0) ->
                            profile.copy(lastPingMs = fastest)
                        profile.lastPingMs == -1 || profile.lastPingMs == -2 ->
                            profile.copy(lastPingMs = fastest)
                        else -> profile
                    }
                }
                profile.isLantern && profile.lastPingMs == -1 -> profile.copy(lastPingMs = null)
                else -> profile
            }
        }
        val present = updated.mapTo(mutableSetOf()) { it.id }
        val added = desired.values.filter { it.profileId !in present }
            .map { locationProfile(it, null) }
        val merged = if (added.isEmpty()) {
            updated
        } else {
            val autoIndex = updated.indexOfFirst { it.id == BUILTIN_LANTERN_ID }
            if (autoIndex < 0) {
                added + updated
            } else {
                updated.toMutableList().apply { addAll(autoIndex + 1, added) }
            }
        }
        if (merged != _profiles.value) {
            _profiles.value = merged
            persistProfiles()
        }
        val count = _profiles.value.count { it.subscriptionId == DEFAULT_SUB_LANTERN }
        val existingSubs = loadSubscriptions()
        if (existingSubs.any { it.id == DEFAULT_SUB_LANTERN && it.serverCount != count }) {
            _subscriptions.value = existingSubs.map {
                if (it.id == DEFAULT_SUB_LANTERN) it.copy(serverCount = count) else it
            }
            persistSubscriptions()
        }
        return count
    }

    /** Seeds the four Daffodil region entries (idempotent). */
    fun ensureBuiltInGoleNargesServers(): Int {
        val existingSubs = loadSubscriptions().toMutableList()
        val hasSub = existingSubs.any { it.id == DEFAULT_SUB_GOLE_NARGES }
        val existingServers = _profiles.value.filter { it.subscriptionId == DEFAULT_SUB_GOLE_NARGES }
        if (existingServers.isNotEmpty() && hasSub) return 0

        val seeded = if (existingServers.isEmpty()) {
            dev.valid7996.narcicgeteway.domain.golenarges.GoleNargesBuiltInServers.defaultProfiles(
                addedAt = currentTimeMillis(),
            )
        } else {
            emptyList()
        }
        if (seeded.isNotEmpty()) {
            _profiles.value = _profiles.value + seeded
            persistProfiles()
        }
        val count = _profiles.value.count { it.subscriptionId == DEFAULT_SUB_GOLE_NARGES }
        val sub = Subscription(
            id = DEFAULT_SUB_GOLE_NARGES,
            name = dev.valid7996.narcicgeteway.domain.golenarges.GoleNargesBuiltInServers.SUBSCRIPTION_NAME,
            url = "opera-proxy://gole-narges",
            enabled = true,
            serverCount = count,
        )
        if (!hasSub) {
            _subscriptions.value = listOf(sub) + existingSubs
        } else {
            _subscriptions.value = existingSubs.map {
                if (it.id == DEFAULT_SUB_GOLE_NARGES) it.copy(serverCount = count) else it
            }
        }
        persistSubscriptions()
        return seeded.size
    }

    /** Seeds the known VeePN free locations (idempotent); guest sync refreshes them. */
    fun ensureBuiltInVeepnServers(): Int {
        val existingSubs = loadSubscriptions().toMutableList()
        val hasSub = existingSubs.any { it.id == DEFAULT_SUB_VEEPN }
        val existingServers = _profiles.value.filter { it.subscriptionId == DEFAULT_SUB_VEEPN }
        if (existingServers.isNotEmpty() && hasSub) return 0
        val seeded = if (existingServers.isEmpty()) {
            dev.valid7996.narcicgeteway.domain.veepn.VeepnBuiltInServers.defaultProfiles(
                addedAt = currentTimeMillis(),
            )
        } else {
            emptyList()
        }
        if (seeded.isNotEmpty()) {
            _profiles.value = _profiles.value + seeded
            persistProfiles()
        }
        val count = _profiles.value.count { it.subscriptionId == DEFAULT_SUB_VEEPN }
        val sub = Subscription(
            id = DEFAULT_SUB_VEEPN,
            name = dev.valid7996.narcicgeteway.domain.veepn.VeepnBuiltInServers.SUBSCRIPTION_NAME,
            url = "veepn-guest://free",
            enabled = true,
            serverCount = count,
        )
        if (!hasSub) {
            _subscriptions.value = listOf(sub) + existingSubs
        } else {
            _subscriptions.value = existingSubs.map {
                if (it.id == DEFAULT_SUB_VEEPN) it.copy(serverCount = count) else it
            }
        }
        persistSubscriptions()
        return seeded.size
    }

    /** Seeds the single MITM domain-fronting entry (idempotent). */
    fun ensureBuiltInMitmServers(): Int {
        val existingSubs = loadSubscriptions().toMutableList()
        val hasSub = existingSubs.any { it.id == DEFAULT_SUB_MITM }
        val existingServers = _profiles.value.filter { it.subscriptionId == DEFAULT_SUB_MITM }
        if (existingServers.isNotEmpty() && hasSub) return 0
        val seeded = if (existingServers.isEmpty()) {
            listOf(
                dev.valid7996.narcicgeteway.domain.mitm.MitmBuiltIn.toProfile(
                    addedAt = currentTimeMillis(),
                ),
            )
        } else {
            emptyList()
        }
        if (seeded.isNotEmpty()) {
            _profiles.value = _profiles.value + seeded
            persistProfiles()
        }
        val count = _profiles.value.count { it.subscriptionId == DEFAULT_SUB_MITM }
        val sub = Subscription(
            id = DEFAULT_SUB_MITM,
            name = dev.valid7996.narcicgeteway.domain.mitm.MitmBuiltIn.SUBSCRIPTION_NAME,
            url = "mitm-local://fronting",
            enabled = true,
            serverCount = count,
        )
        if (!hasSub) {
            _subscriptions.value = listOf(sub) + existingSubs
        } else {
            _subscriptions.value = existingSubs.map {
                if (it.id == DEFAULT_SUB_MITM) it.copy(serverCount = count) else it
            }
        }
        persistSubscriptions()
        return seeded.size
    }

    /** Replaces VeePN locations with the live free guest list, preserving ping/stats/pins. */
    fun syncVeepnServers(
        locations: List<dev.valid7996.narcicgeteway.domain.veepn.VeepnLocation>,
    ): Int {
        if (locations.isEmpty()) return 0
        val now = currentTimeMillis()
        val existingById = _profiles.value
            .filter { it.subscriptionId == DEFAULT_SUB_VEEPN }
            .associateBy { it.id }
        val incoming = locations.distinctBy { it.region }.map { location ->
            val id = dev.valid7996.narcicgeteway.domain.veepn.VeepnBuiltInServers.entryId(location.region)
            dev.valid7996.narcicgeteway.domain.veepn.VeepnBuiltInServers.toProfile(
                location = location,
                addedAt = now,
                existing = existingById[id],
            )
        }
        val incomingIds = incoming.map { it.id }.toSet()
        val kept = _profiles.value.filterNot {
            it.subscriptionId == DEFAULT_SUB_VEEPN && it.id !in incomingIds
        }
        val keptIds = kept.map { it.id }.toSet()
        _profiles.value = kept.map { profile ->
            incoming.firstOrNull { it.id == profile.id } ?: profile
        } + incoming.filter { it.id !in keptIds }
        persistProfiles()
        ensureBuiltInVeepnServers()
        val subs = loadSubscriptions()
        _subscriptions.value = subs.map {
            if (it.id == DEFAULT_SUB_VEEPN) {
                it.copy(serverCount = incoming.size, lastUpdated = now)
            } else {
                it
            }
        }
        persistSubscriptions()
        return incoming.size
    }

    /** Replaces Geph exit country entries from broker `net_status` while preserving pinned Auto and user pings. */
    fun syncGephServers(groups: List<dev.valid7996.narcicgeteway.domain.geph.GephCountryGroup>): Int {
        val now = currentTimeMillis()
        val existing = _profiles.value
        val existingById = existing.filter { it.subscriptionId == DEFAULT_SUB_GEPH }.associateBy { it.id }
        val allowDirect = dev.valid7996.narcicgeteway.domain.geph.GephRuntime.allowDirect.value
        val autoProfile = dev.valid7996.narcicgeteway.domain.geph.GephBuiltInServers.toAutoProfile(
            addedAt = now,
            subscriptionId = DEFAULT_SUB_GEPH,
            allowDirect = allowDirect,
        )
        val fresh = buildList {
            add(autoProfile)
            groups.forEach { group ->
                add(
                    dev.valid7996.narcicgeteway.domain.geph.GephBuiltInServers.toCountryProfile(
                        group = group,
                        addedAt = now,
                        subscriptionId = DEFAULT_SUB_GEPH,
                        allowDirect = allowDirect,
                    ),
                )
            }
        }
        val merged = fresh.map { node ->
            val old = existingById[node.id]
            if (old == null) node else node.copy(
                addedAt = old.addedAt,
                lastPingMs = old.lastPingMs,
                bytesDown = old.bytesDown,
                bytesUp = old.bytesUp,
            )
        }
        val mergedIds = merged.map { it.id }.toSet()
        val kept = existing.filterNot { it.subscriptionId == DEFAULT_SUB_GEPH }
        _profiles.value = kept.filterNot { it.id in mergedIds } + merged
        persistProfiles()
        val count = _profiles.value.count { it.subscriptionId == DEFAULT_SUB_GEPH }
        val subs = loadSubscriptions().toMutableList()
        val hasSub = subs.any { it.id == DEFAULT_SUB_GEPH }
        val sub = Subscription(
            id = DEFAULT_SUB_GEPH,
            name = dev.valid7996.narcicgeteway.domain.geph.GephBuiltInServers.SUBSCRIPTION_NAME,
            url = dev.valid7996.narcicgeteway.domain.geph.GephBuiltInServers.ACCOUNT_URL,
            enabled = true,
            lastUpdated = now,
            serverCount = count,
        )
        if (!hasSub) {
            _subscriptions.value = listOf(sub) + subs
        } else {
            _subscriptions.value = subs.map {
                if (it.id == DEFAULT_SUB_GEPH) it.copy(lastUpdated = now, serverCount = count) else it
            }
        }
        persistSubscriptions()
        return count
    }

    /** Ensures the SoftEther VPN Gate subscription exists and seeds from SoftEtherRuntime if already loaded. */
    fun ensureBuiltInSoftEtherServers(): Int {
        val myList = dev.valid7996.narcicgeteway.domain.softether.SoftEtherRuntime.currentMyList()
        val fetchedAt = dev.valid7996.narcicgeteway.domain.softether.SoftEtherRuntime.fetchedAt.value
        val existingServers = _profiles.value.filter { it.subscriptionId == DEFAULT_SUB_SOFTETHER }
        val existingSubs = loadSubscriptions()
        val hasSub = existingSubs.any { it.id == DEFAULT_SUB_SOFTETHER }
        if (myList.isNotEmpty() && existingServers.isEmpty()) {
            return syncSoftEtherServers(myList, fetchedAt)
        }
        if (!hasSub) {
            val sub = Subscription(
                id = DEFAULT_SUB_SOFTETHER,
                name = dev.valid7996.narcicgeteway.domain.softether.SoftEtherBuiltInServers.SUBSCRIPTION_NAME,
                url = "http://www.vpngate.net/api/iphone/",
                enabled = true,
                lastUpdated = fetchedAt.takeIf { it > 0L } ?: 0L,
                serverCount = existingServers.size,
            )
            _subscriptions.value = existingSubs + sub
            persistSubscriptions()
        }
        return 0
    }

    /** Synchronizes SoftEther VPN Gate profiles in `DEFAULT_SUB_SOFTETHER` while preserving pings and pins. */
    fun syncSoftEtherServers(
        servers: List<dev.valid7996.narcicgeteway.domain.softether.VpnGateServer>,
        fetchedAt: Long = currentTimeMillis(),
    ): Int {
        val now = currentTimeMillis()
        val udpEnabled = dev.valid7996.narcicgeteway.domain.softether.SoftEtherRuntime.udpAcceleration.value
        val existing = _profiles.value
        val existingById = existing.filter { it.subscriptionId == DEFAULT_SUB_SOFTETHER }.associateBy { it.id }
        val fresh = servers.map { s ->
            val port = dev.valid7996.narcicgeteway.domain.softether.SoftEtherRuntime.workingPortFor(s.hostName)
            val label = if (s.countryLong.isNotBlank()) {
                if (s.isOfficialRelay) "${s.countryLong} · ${s.hostName}" else "${s.countryLong} (${s.ip})"
            } else {
                s.hostName
            }
            VpnProfile.fromSoftEther(
                settings = s.toProfile(udpAcceleration = udpEnabled, overridePort = port),
                id = s.id,
                addedAt = now,
                name = label,
                subscriptionId = DEFAULT_SUB_SOFTETHER,
            ).let { node ->
                val old = existingById[node.id]
                if (old == null) node else node.copy(
                    addedAt = old.addedAt,
                    lastPingMs = old.lastPingMs,
                    pinned = old.pinned,
                    bytesDown = old.bytesDown,
                    bytesUp = old.bytesUp,
                )
            }
        }
        val previousActive = _activeId.value
        val kept = existing.filterNot { it.subscriptionId == DEFAULT_SUB_SOFTETHER }
        val freshIds = fresh.map { it.id }.toSet()
        _profiles.value = kept.filterNot { it.id in freshIds } + fresh
        persistProfiles()
        if (previousActive != null && profile(previousActive) == null) {
            setActive(_profiles.value.firstOrNull()?.id)
        }
        val count = fresh.size
        val subs = loadSubscriptions().toMutableList()
        val hasSub = subs.any { it.id == DEFAULT_SUB_SOFTETHER }
        val updatedAt = fetchedAt.takeIf { it > 0L } ?: now
        val sub = Subscription(
            id = DEFAULT_SUB_SOFTETHER,
            name = dev.valid7996.narcicgeteway.domain.softether.SoftEtherBuiltInServers.SUBSCRIPTION_NAME,
            url = "http://www.vpngate.net/api/iphone/",
            enabled = true,
            lastUpdated = updatedAt,
            serverCount = count,
        )
        if (!hasSub) {
            _subscriptions.value = subs + sub
        } else {
            _subscriptions.value = subs.map {
                if (it.id == DEFAULT_SUB_SOFTETHER) it.copy(lastUpdated = updatedAt, serverCount = count) else it
            }
        }
        persistSubscriptions()
        return count
    }

    /**
     * Writes the shipped subscriptions when the store has none, and with [autoFetch] fetches their
     * servers once, quietly. Also syncs updated default subscription names/URLs and prunes retired
     * built-in subscriptions on app updates.
     */
    fun purgeExpiredVaultSubscriptions(now: Long = currentTimeMillis()): Int {
        val expiredIds = _subscriptions.value
            .filter { isVaultSubscription(it.id) && it.expireAt != null && it.expireAt <= now }
            .map { it.id }
            .toSet()
        if (expiredIds.isEmpty()) return 0
        val previousActive = _activeId.value
        _profiles.value = _profiles.value.filterNot { it.subscriptionId in expiredIds }
        persistProfiles()
        _subscriptions.value = _subscriptions.value.filterNot { it.id in expiredIds }
        persistSubscriptions()
        if (previousActive != null && profile(previousActive) == null) {
            setActive(_profiles.value.firstOrNull()?.id)
        }
        return expiredIds.size
    }

    fun isVaultCodeEntryAvailable(): Boolean =
        VaultSyncBridge.fetcher != null && (VaultSyncBridge.isAvailable?.invoke() != false)

    fun savedVaultSecret(): String? =
        store.getString(KEY_VAULT_SECRET)?.trim()?.takeIf { it.isNotEmpty() }

    fun hasRedeemedVaultSecret(): Boolean = savedVaultSecret() != null

    suspend fun redeemVaultSecret(rawSecret: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = rawSecret.trim()
            require(clean.isNotEmpty()) { "vault secret cannot be blank" }
            val importedCount = refreshVaultSubscriptions(secretOverride = clean).getOrThrow()
            store.putString(KEY_VAULT_SECRET, clean)
            importedCount
        }
    }

    fun clearVaultSecret(removeVaultSubscriptions: Boolean = true): Int {
        store.remove(KEY_VAULT_SECRET)
        if (!removeVaultSubscriptions) return 0
        val vaultIds = _subscriptions.value.filter { isVaultSubscription(it.id) }.map { it.id }
        vaultIds.forEach {
            store.remove(vaultFingerprintKey(it))
            removeSubscription(it, alsoRemoveServers = true)
        }
        return vaultIds.size
    }

    private fun vaultFingerprintKey(subscriptionId: String): String =
        KEY_VAULT_FP_PREFIX + subscriptionId

    /**
     * Stable, cheap fingerprint of a vault pack. Re-importing and re-sealing an unchanged pack
     * is the expensive part of a large vault, so this must change whenever the configs or the
     * embedded expiry change. A 64-bit rolling hash keeps it cheap even for thousands of links.
     */
    private fun vaultFingerprint(item: VaultSubscriptionItem, expireAtMs: Long?): String {
        var hash = 1125899906842597L
        item.configs.forEach { config -> hash = 31L * hash + config.hashCode() }
        return "${item.configs.size}:$hash:${expireAtMs ?: 0L}"
    }

    suspend fun refreshVaultSubscriptions(
        targetSubId: String? = null,
        secretOverride: String? = null,
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val fetcher = VaultSyncBridge.fetcher
                ?: throw VaultFetchException("UNAVAILABLE")
            val secret = (secretOverride ?: savedVaultSecret())
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: throw VaultFetchException("EMPTY")
            val rawJson = try {
                fetcher(secret)?.takeIf { it.isNotBlank() }
                    ?: throw SubscriptionUnreachableException(VaultFetchException("EMPTY"))
            } catch (e: Throwable) {
                val diag = (e as? VaultFetchException)?.code ?: e.message ?: "error"
                dev.valid7996.narcicgeteway.core.LogBus.append("W/Vault fetch failed: $diag")
                throw e
            }
            if (VaultPayloadCodec.parse(rawJson) == null) {
                dev.valid7996.narcicgeteway.core.LogBus.append("W/Vault payload parse failed")
                throw VaultFetchException("PAYLOAD")
            }
            val counts = syncVaultSubscriptions(rawJson).getOrThrow()
            if (targetSubId != null) counts[targetSubId] ?: 0 else counts.values.sum()
        }
    }

    fun syncVaultSubscriptions(rawJson: String): Result<Map<String, Int>> = runCatching {
        val payload = VaultPayloadCodec.parse(rawJson)
            ?: throw IllegalArgumentException("invalid vault payload")
        val now = currentTimeMillis()
        val previousActive = _activeId.value
        val existingSubs = _subscriptions.value
        val existingById = existingSubs.associateBy { it.id }

        val activeItems = payload.subscriptions.mapNotNull { item ->
            val rawId = item.id.trim()
            if (rawId.isEmpty()) return@mapNotNull null
            val expireAtMs = VaultPayloadCodec.normalizeExpireAtMs(item.expireAt)
            if (expireAtMs != null && expireAtMs <= now) return@mapNotNull null
            Triple("$VAULT_SUB_ID_PREFIX$rawId", item.copy(id = rawId), expireAtMs)
        }
        val activeIds = activeItems.mapTo(LinkedHashSet()) { it.first }

        // Remove stale or expired vault subscriptions first so their old profiles don't linger.
        val staleVaultIds = existingSubs
            .filter { isVaultSubscription(it.id) && it.id !in activeIds }
            .map { it.id }
            .toSet()
        var profilesChanged = false
        if (staleVaultIds.isNotEmpty()) {
            staleVaultIds.forEach { store.remove(vaultFingerprintKey(it)) }
            _profiles.value = _profiles.value.filterNot { it.subscriptionId in staleVaultIds }
            profilesChanged = true
        }

        val counts = LinkedHashMap<String, Int>(activeItems.size)
        val syncedSubs = LinkedHashMap<String, Subscription>(activeItems.size)
        var skippedPacks = 0

        activeItems.forEach { (subId, item, expireAtMs) ->
            val previousSub = existingById[subId]
            val previousProfiles = _profiles.value.filter { it.subscriptionId == subId }
            val fpKey = vaultFingerprintKey(subId)
            val fingerprint = vaultFingerprint(item, expireAtMs)
            val unchanged = previousSub != null &&
                store.getString(fpKey) == fingerprint &&
                previousProfiles.size == previousSub.serverCount
            if (unchanged) {
                // The payload is byte-for-byte the same pack. Re-importing and re-sealing every
                // server again was the reason a large vault made startup and the server list
                // crawl: one saved code re-did all the crypto work on every app launch.
                val prev = previousSub!!
                counts[subId] = previousProfiles.size
                syncedSubs[subId] = prev.copy(
                    name = item.name.trim().ifBlank { prev.name.trim().ifBlank { "Narcic" } },
                    url = VAULT_OPAQUE_URL,
                    lastUpdated = prev.lastUpdated,
                    serverCount = previousProfiles.size,
                    expireAt = expireAtMs,
                )
                skippedPacks++
                return@forEach
            }

            _profiles.value = _profiles.value.filterNot { it.subscriptionId == subId }
            profilesChanged = true

            val uriBatch = mutableListOf<String>()
            val specialPayloads = mutableListOf<String>()
            item.configs.forEach { rawCfg ->
                val cfg = rawCfg.trim()
                if (cfg.isEmpty()) return@forEach
                val lower = cfg.lowercase()
                val looksSpecial = cfg.contains('\n') ||
                    cfg.contains('\r') ||
                    cfg.startsWith("{") ||
                    cfg.startsWith("[") ||
                    lower.startsWith("nrg://") ||
                    lower.startsWith("zsx://") ||
                    lower.startsWith("vpn://") ||
                    lower.startsWith("ssd://") ||
                    lower.startsWith("ssh://") ||
                    lower.startsWith("aether://") ||
                    lower.startsWith("sstp://") ||
                    lower.startsWith(dev.valid7996.narcicgeteway.domain.softether.SoftEtherUri.SCHEME) ||
                    lower.startsWith("ikev2://") ||
                    lower.startsWith("stormdns://") ||
                    lower.startsWith("cottendns://") ||
                    lower.startsWith("snispoof://") ||
                    lower.startsWith("mhrv://")
                if (looksSpecial) specialPayloads += cfg else uriBatch += cfg
            }
            if (uriBatch.isNotEmpty()) {
                runCatching { importText(uriBatch.joinToString("\n"), subscriptionId = subId, persist = false) }
            }
            specialPayloads.forEach { entry ->
                runCatching { importText(entry, subscriptionId = subId, persist = false) }
            }

            _profiles.update { list ->
                list.map { p ->
                    if (p.subscriptionId != subId) {
                        p
                    } else {
                        val effectiveExp = listOfNotNull(p.expiresAt, expireAtMs).minOrNull()
                        val rawPayload = p.rawPayload()
                        val sealedBytes = if (rawPayload != null && p.source !is ProfileSource.Sealed) {
                            runCatching {
                                ZsxCrypto.seal(
                                    ZsxSealRequest(
                                        configPayload = rawPayload,
                                        nameEn = p.name,
                                        nameFa = "",
                                        note = p.note.orEmpty(),
                                        expiresAt = effectiveExp,
                                        password = null,
                                    ),
                                )
                            }.getOrNull()
                        } else {
                            null
                        }
                        if (sealedBytes != null) {
                            p.copy(
                                source = ProfileSource.Sealed(Base64.encode(sealedBytes)),
                                address = "•••",
                                port = 0,
                                transportLabel = "Locked · ${p.protocol}",
                                isLocked = true,
                                expiresAt = effectiveExp,
                            )
                        } else {
                            p.copy(isLocked = true, expiresAt = effectiveExp)
                        }
                    }
                }
            }
            reuseIdentities(subId, previousProfiles, persist = false)

            val serverCount = _profiles.value.count { it.subscriptionId == subId }
            counts[subId] = serverCount
            if (serverCount > 0 || item.configs.isEmpty()) {
                store.putString(fpKey, fingerprint)
            }
            val prevSub = existingById[subId]
            syncedSubs[subId] = (prevSub ?: Subscription(
                id = subId,
                name = "",
                url = VAULT_OPAQUE_URL,
            )).copy(
                name = item.name.trim().ifBlank { prevSub?.name?.ifBlank { null } ?: "Narcic" },
                url = VAULT_OPAQUE_URL,
                lastUpdated = now,
                serverCount = serverCount,
                expireAt = expireAtMs,
            )
        }

        if (skippedPacks > 0) {
            dev.valid7996.narcicgeteway.core.LogBus.append(
                "I/Vault sync: reused $skippedPacks unchanged pack(s)",
            )
        }

        val updatedList = mutableListOf<Subscription>()
        val placedVaultIds = mutableSetOf<String>()
        existingSubs.forEach { sub ->
            if (isVaultSubscription(sub.id)) {
                val updated = syncedSubs[sub.id]
                if (updated != null && placedVaultIds.add(sub.id)) {
                    updatedList += updated
                }
            } else {
                updatedList += sub
            }
        }
        val firstManualIdx = updatedList.indexOfFirst { !isDefaultSubscription(it.id) }.let {
            if (it >= 0) it else updatedList.size
        }
        val newlyAdded = syncedSubs.values.filter { it.id !in placedVaultIds }
        if (newlyAdded.isNotEmpty()) {
            updatedList.addAll(firstManualIdx, newlyAdded)
        }
        _subscriptions.value = updatedList
        if (updatedList != existingSubs) persistSubscriptions()
        if (profilesChanged) persistProfiles()

        if (previousActive != null && profile(previousActive) != null) {
            setActive(previousActive)
        } else if (_activeId.value == null || _activeId.value?.let { profile(it) } == null) {
            setActive(_profiles.value.firstOrNull()?.id)
        }
        counts.toMap()
    }

    fun ensureDefaultSubscriptions(autoFetch: Boolean) {
        val defaults = defaultSubscriptions()
        val vaultEnabled = VaultSyncBridge.fetcher != null && hasRedeemedVaultSecret()
        val obsolete = DefaultSubscriptionCatalog.obsoleteIds
        if (defaults.isEmpty() && obsolete.isEmpty() && !vaultEnabled) return

        purgeExpiredVaultSubscriptions()

        val existing = loadSubscriptions().toMutableList()
        val removedObsolete = if (obsolete.isEmpty()) false else existing.removeAll { it.id in obsolete }
        var modified = removedObsolete

        if (obsolete.isNotEmpty() && _profiles.value.any { it.subscriptionId in obsolete }) {
            _profiles.value = _profiles.value.filterNot { it.subscriptionId in obsolete }
            persistProfiles()
            val currentActiveId = _activeId.value
            if (currentActiveId != null && profile(currentActiveId) == null) {
                setActive(_profiles.value.firstOrNull()?.id)
            }
        }

        val toFetch = mutableListOf<String>()

        if (existing.isEmpty() && defaults.isNotEmpty()) {
            _subscriptions.value = defaults
            persistSubscriptions()
            toFetch.addAll(defaults.map { it.id })
        } else {
            defaults.forEach { def ->
                val idx = existing.indexOfFirst { it.id == def.id }
                if (idx >= 0) {
                    val current = existing[idx]
                    val urlChanged = current.url != def.url
                    if (current.name != def.name || urlChanged) {
                        existing[idx] = current.copy(name = def.name, url = def.url)
                        modified = true
                    }
                    if (urlChanged || _profiles.value.none { it.subscriptionId == def.id }) {
                        toFetch.add(def.id)
                    }
                } else {
                    existing.add(def)
                    modified = true
                    toFetch.add(def.id)
                }
            }

            if (modified) {
                _subscriptions.value = existing
                persistSubscriptions()
            }
        }

        if (autoFetch && (toFetch.isNotEmpty() || vaultEnabled)) {
            defaultSubFetchJob?.cancel()
            defaultSubFetchJob = repoScope.launch {
                if (vaultEnabled) {
                    runCatching { refreshVaultSubscriptions() }
                }
                toFetch.distinct().forEach { id ->
                    runCatching { updateSubscription(id) }
                }
            }
        }
    }

    companion object {
        private const val PREFS = "nrg_configs"
        private const val KEY_PROFILES = "profiles"
        private const val KEY_SUBS = "subscriptions"
        private const val KEY_ACTIVE = "active_id"
        private const val KEY_AUTO_PICK = "auto_pick:"
        private const val KEY_CONSUMED_KEYS = "consumed_nrg_keys"
        private const val KEY_NRG_DEVICE = "nrg_device_id"
        private const val KEY_NRG_RELAY_URL = "nrg_relay_url"
        private const val KEY_NRG_RELAY_TOKEN = "nrg_relay_token"
        private const val KEY_VAULT_SECRET = "vault_redeemed_secret"
        private const val KEY_VAULT_FP_PREFIX = "vault_fp:"
        const val KEY_SNISPOOF_IP = "snispoof_default_ip"
        const val KEY_SNISPOOF_PORT = "snispoof_default_port"
        const val KEY_SNISPOOF_SNI = "snispoof_default_sni"
        const val KEY_SNISPOOF_METHOD = "snispoof_default_method"

        const val DEFAULT_SUB_FIREFOX_VPN = dev.valid7996.narcicgeteway.domain.narcissus.NarcissusBuiltInServers.SUBSCRIPTION_ID

        const val DEFAULT_SUB_URNW = dev.valid7996.narcicgeteway.domain.config.UrnetworkBuiltInServers.SUBSCRIPTION_ID

        const val DEFAULT_SUB_TUNNELBEAR = dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearBuiltInServers.SUBSCRIPTION_ID

        const val DEFAULT_SUB_WINDSCRIBE = dev.valid7996.narcicgeteway.domain.windscribe.WindscribeBuiltInServers.SUBSCRIPTION_ID

        const val DEFAULT_SUB_GEPH = dev.valid7996.narcicgeteway.domain.geph.GephBuiltInServers.SUBSCRIPTION_ID

        const val DEFAULT_SUB_LANTERN = "engine-lantern"

        const val DEFAULT_SUB_NARCIC_TG = "engine-narcic-tg"

        const val BUILTIN_LANTERN_ID = "lantern-auto"

        const val DEFAULT_SUB_WARP = dev.valid7996.narcicgeteway.domain.warp.WarpBuiltInServers.SUBSCRIPTION_ID

        const val DEFAULT_SUB_OUTLINE = dev.valid7996.narcicgeteway.domain.outline.OutlineBuiltInServers.SUBSCRIPTION_ID

        const val DEFAULT_SUB_PROTON = dev.valid7996.narcicgeteway.domain.proton.ProtonBuiltInServers.SUBSCRIPTION_ID

        const val DEFAULT_SUB_ARGO = dev.valid7996.narcicgeteway.domain.argo.ArgoBuiltInServers.SUBSCRIPTION_ID

        const val DEFAULT_SUB_GOLE_NARGES =
            dev.valid7996.narcicgeteway.domain.golenarges.GoleNargesBuiltInServers.SUBSCRIPTION_ID

        const val DEFAULT_SUB_SOFTETHER =
            dev.valid7996.narcicgeteway.domain.softether.SoftEtherBuiltInServers.SUBSCRIPTION_ID

        const val DEFAULT_SUB_VEEPN =
            dev.valid7996.narcicgeteway.domain.veepn.VeepnBuiltInServers.SUBSCRIPTION_ID

        const val DEFAULT_SUB_MITM =
            dev.valid7996.narcicgeteway.domain.mitm.MitmBuiltIn.SUBSCRIPTION_ID

        const val BUILTIN_TOR_ID = "builtin-tor-webtunnel"

        const val BUILTIN_TOR_DEFAULT_NAME = "تور + وب تانل"

        val ENGINE_SUBSCRIPTION_IDS: Set<String> = setOf(
            DEFAULT_SUB_FIREFOX_VPN,
            DEFAULT_SUB_URNW,
            DEFAULT_SUB_TUNNELBEAR,
            DEFAULT_SUB_WINDSCRIBE,
            DEFAULT_SUB_GEPH,
            DEFAULT_SUB_LANTERN,
            DEFAULT_SUB_WARP,
            DEFAULT_SUB_OUTLINE,
            DEFAULT_SUB_PROTON,
            DEFAULT_SUB_ARGO,
            DEFAULT_SUB_GOLE_NARGES,
            DEFAULT_SUB_SOFTETHER,
            DEFAULT_SUB_NARCIC_TG,
            DEFAULT_SUB_VEEPN,
            DEFAULT_SUB_MITM,
        )

        val DEFAULT_SUB_IDS: Set<String> by lazy {
            DefaultSubscriptionCatalog.ids + DEFAULT_SUB_FIREFOX_VPN + DEFAULT_SUB_URNW + DEFAULT_SUB_TUNNELBEAR + DEFAULT_SUB_WINDSCRIBE + DEFAULT_SUB_GEPH + DEFAULT_SUB_LANTERN + DEFAULT_SUB_WARP + DEFAULT_SUB_OUTLINE + DEFAULT_SUB_PROTON + DEFAULT_SUB_ARGO + DEFAULT_SUB_GOLE_NARGES + DEFAULT_SUB_SOFTETHER + DEFAULT_SUB_NARCIC_TG + DEFAULT_SUB_VEEPN + DEFAULT_SUB_MITM
        }

        fun isEngineSubscription(id: String?): Boolean {
            if (id.isNullOrBlank()) return false
            return id in ENGINE_SUBSCRIPTION_IDS
        }

        fun isEngineProfile(profile: VpnProfile): Boolean =
            profile.isNarcissus ||
                profile.isUrnetwork ||
                profile.isTunnelBear ||
                profile.isWindscribe ||
                profile.isGeph ||
                profile.isLantern ||
                profile.isWarp ||
                profile.isOutline ||
                profile.isProton ||
                profile.isArgo ||
                profile.isGoleNarges ||
                profile.isSoftEther ||
                profile.isNarcicTg ||
                profile.isVeepn ||
                profile.isMitm ||
                isEngineSubscription(profile.subscriptionId)

        const val VAULT_SUB_ID_PREFIX = "vault:"

        const val VAULT_OPAQUE_URL = "narcic-vault://"

        fun isVaultSubscription(id: String?): Boolean =
            id?.startsWith(VAULT_SUB_ID_PREFIX) == true

        fun isDefaultSubscription(id: String?): Boolean {
            if (id.isNullOrBlank()) return false
            return id in DEFAULT_SUB_IDS || isVaultSubscription(id)
        }

        val DEFAULT_UA = "v2rayNG/${AppInfo.versionName}"

        val ALT_UA = "NarcicGeteway/${AppInfo.versionName}"

        const val SING_BOX_UA = "SFA/1.14.4 (sing-box 1.14.4)"

        const val V2RAYNG_UA_PREFIX = "v2rayNG/"

        private val URL_IN_TEXT = Regex("""https?://[^\s<>"'«»]+""", RegexOption.IGNORE_CASE)

        private val URL_TRAILING_PUNCTUATION = charArrayOf('.', ',', ';', ':', '!', '?', ')', ']', '}', '،', '؛')
    }
}
