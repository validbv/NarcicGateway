package dev.valid7996.narcicgeteway.domain.argo

import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

object ArgoBuiltInServers {
    const val SUBSCRIPTION_ID = "default-argo"
    val SUBSCRIPTION_TITLE: String
        get() = dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
            en = "Argo VPN (Bridges & Falcons)",
            fa = "آرگو VPN (پل‌ها و فالکن‌ها)",
            ar = "Argo VPN (الجسور و Falcon)",
            es = "Argo VPN (Puentes y Falcons)",
            ru = "Argo VPN (Мосты и Falcons)",
            zh = "Argo VPN（网桥与 Falcon）",
        )
    const val SUBSCRIPTION_URL = "https://narcic.local/argo"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val HOST_RE = Regex(
        "^(?=.{1,253}\$)([a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z][a-z0-9-]{1,23}\$",
    )
    private val IPV4_RE = Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+\$")
    private val NOT_FALCON_RE = Regex(
        "(^|\\.)(t\\.me|telegram\\.(org|me)|argovpn\\.com|google\\.com|youtube\\.com|youtu\\.be|instagram\\.com|twitter\\.com|x\\.com|github\\.com|githubusercontent\\.com|apple\\.com|play\\.google\\.com|cafebazaar\\.ir|myket\\.ir|bit\\.ly|tinyurl\\.com|aparat\\.com|wikipedia\\.org|whatsapp\\.com|cloudflare\\.com|workers\\.dev|pages\\.dev)\$",
    )
    val BRIDGE_BLOCK_RE = Regex(
        "[-+]+\\s*BEGIN ARGO VPN BRIDGE BLOCK\\s*[-+]+([\\s\\S]*?)[-+]+\\s*END ARGO VPN BRIDGE BLOCK\\s*[-+]+",
    )
    val BRIDGE_BLOCK_STRIP_RE = Regex(
        "[-+]+\\s*BEGIN ARGO VPN BRIDGE BLOCK[\\s\\S]*?END ARGO VPN BRIDGE BLOCK\\s*[-+]+",
    )
    private val INVISIBLES_RE = Regex("[\\u200c\\u200f\\u200e\\u202a-\\u202e]")

    data class BundledSnapshot(
        val profiles: List<ArgoProfile>,
        val falconOrigins: List<ArgoFalconOrigin>,
        val builtIso: String,
    )

    val bundledSnapshot: BundledSnapshot by lazy { parseSnapshot(ArgoPoolSnapshot.rawJson) }

    fun looksLikeHost(host: String?): Boolean {
        if (host.isNullOrBlank()) return false
        val len = host.length
        if (len !in 4..253) return false
        return HOST_RE.matches(host) && !IPV4_RE.matches(host)
    }

    fun isArgoBridgeText(text: String): Boolean {
        val trimmed = text.trim()
        if (BRIDGE_BLOCK_RE.containsMatchIn(trimmed)) return true
        val compact = trimmed.replace(Regex("\\s+"), "")
        return compact.startsWith("eJ") && compact.length >= 60 && compact.matches(Regex("^eJ[A-Za-z0-9+/=]{60,}\$"))
    }

    fun extractBridgeRawBlocks(text: String): List<String> {
        val matches = BRIDGE_BLOCK_RE.findAll(text).map { it.value }.toMutableList()
        if (matches.isEmpty()) {
            val compact = text.replace(Regex("\\s+"), "")
            if (compact.matches(Regex("^eJ[A-Za-z0-9+/=]{60,}\$"))) {
                matches += compact
            }
        }
        return matches
    }

    fun extractFalconHosts(text: String, allowUrls: Boolean = false): List<String> {
        val out = LinkedHashSet<String>()
        for (line in text.split(Regex("\\r?\\n"))) {
            var token = line
                .replace(INVISIBLES_RE, "")
                .trim()
                .replace(Regex("^[^a-zA-Z0-9]+"), "")
                .replace(Regex("[^a-zA-Z0-9.]+\$"), "")
            if (allowUrls) {
                token = token
                    .replace(Regex("^https?://", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("[/:].*\$"), "")
            }
            if (token.isEmpty() || token.any { it.isWhitespace() }) continue
            val lower = token.lowercase()
            if (looksLikeHost(lower) && !NOT_FALCON_RE.containsMatchIn(lower)) {
                out += lower
            }
        }
        return out.toList()
    }

    fun defaultSources(): List<ArgoSource> {
        val official = listOf(
            ArgoSource(
                id = "argo:config",
                type = "argo:config",
                value = listOf(
                    "https://raw.githubusercontent.com/legend-wizard/browse/refs/heads/main/data6.br",
                    "https://akeptumbesnow.com/repo6",
                    "https://s3.amazonaws.com/argovpn/browse/data6.br",
                ),
                label = dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                    en = "Official Argo public server list",
                    fa = "فهرست رسمی سرورهای عمومی آرگو",
                    ar = "القائمة الرسمية لخوادم Argo العامة",
                    es = "Lista oficial de servidores públicos de Argo",
                    ru = "Официальный список публичных серверов Argo",
                    zh = "Argo 官方公共服务器列表",
                ),
                builtin = true,
            ),
            ArgoSource(
                id = "argo:falcon",
                type = "argo:falcon",
                value = listOf(
                    "https://raw.githubusercontent.com/ArgoConfBot/ARG/master/lib.br",
                ),
                label = dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                    en = "Official Falcon server list (for custom Falcon)",
                    fa = "فهرست رسمی سرورهای فالکن (برای ساخت فالکن شخصی)",
                    ar = "القائمة الرسمية لخوادم Falcon (لإنشاء Falcon خاص)",
                    es = "Lista oficial de servidores Falcon (para Falcon personal)",
                    ru = "Официальный список серверов Falcon (для своего Falcon)",
                    zh = "官方 Falcon 服务器列表（用于自建 Falcon）",
                ),
                builtin = true,
            ),
            ArgoSource(
                id = "gh:bannedbook-ssvpn",
                type = "url",
                value = listOf("https://github.com/bannedbook/ssvpn/issues"),
                label = dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                    en = "GitHub — bannedbook/ssvpn issues",
                    fa = "گیت‌هاب — ایشوهای bannedbook/ssvpn",
                    ar = "GitHub — إصدارات bannedbook/ssvpn",
                    es = "GitHub — issues de bannedbook/ssvpn",
                    ru = "GitHub — задачи bannedbook/ssvpn",
                    zh = "GitHub — bannedbook/ssvpn Issues",
                ),
                builtin = true,
            ),
        )
        val channels = listOf(
            "argooo_vpn",
            "ARGO_VPNN",
            "falconchi",
            "argo_falcon",
            "falcon_argo",
            "argovpn_falcon",
            "argo_bridge",
            "ArgoVPNs",
            "vvpnfc",
            "falconsazi",
            "pol_argo",
        ).map { ch ->
            ArgoSource(
                id = "tg:$ch",
                type = "telegram",
                value = listOf(ch),
                label = "@$ch",
                builtin = true,
            )
        }
        return official + channels
    }

    fun buildVpnProfiles(
        settings: ArgoSettings = ArgoRuntime.settings.value,
        existingCustom: List<ArgoProfile> = emptyList(),
    ): List<VpnProfile> {
        val merged = LinkedHashMap<String, ArgoProfile>()
        for (p in bundledSnapshot.profiles) {
            if (p.endpointId !in settings.removedIds) {
                merged[p.endpointId] = p
            }
        }
        for (c in existingCustom) {
            val norm = c.normalized()
            if (norm.endpointId !in settings.removedIds) {
                val prev = merged[norm.endpointId]
                merged[norm.endpointId] = if (prev == null) {
                    norm
                } else {
                    norm.copy(
                        v0 = maxOf(norm.v0, prev.v0),
                        cc0 = norm.cc0.ifBlank { prev.cc0 },
                        ip0 = norm.ip0.ifBlank { prev.ip0 },
                        seen = maxOf(norm.seen, prev.seen),
                        userAdded = norm.userAdded || prev.userAdded,
                        headers = norm.headers.ifEmpty { prev.headers },
                    )
                }
            }
        }

        val sorted = merged.values.sortedWith(
            compareByDescending<ArgoProfile> { p ->
                val r = settings.results[p.endpointId]
                r?.ok == true
            }.thenBy { p ->
                val r = settings.results[p.endpointId]
                if (r?.ok == true && r.ms > 0) r.ms else Long.MAX_VALUE
            }.thenByDescending { p ->
                p.v0 > 0L
            }.thenByDescending { p ->
                p.seen
            }.thenBy { it.host },
        )

        return sorted.map { toVpnProfile(it, settings.results[it.endpointId]) }
    }

    fun toVpnProfile(
        argo: ArgoProfile,
        probe: ArgoProbeResult? = null,
        existing: VpnProfile? = null,
    ): VpnProfile {
        val cc = probe?.cc?.takeIf { it.isNotBlank() && it != "??" }
            ?: argo.cc0.takeIf { it.isNotBlank() && it != "??" }
            ?: existing?.countryCode
        val ping: Int? = when {
            probe != null && probe.ok && probe.ms > 0L -> probe.ms.toInt()
            probe != null && !probe.ok -> -2
            existing?.lastPingMs != null -> existing.lastPingMs
            else -> null
        }
        val transportTag = buildString {
            append(if (argo.protocol == "B") "gRPC" else "WS")
            append(" · ")
            append(argo.kindLabelEn)
        }
        return VpnProfile(
            id = existing?.id ?: argo.profileId,
            name = "${argo.displayName} · ${argo.kindLabelEn}",
            protocol = dev.valid7996.narcicgeteway.domain.config.Protocol.VMESS.name,
            address = argo.host,
            port = argo.port,
            transportLabel = transportTag,
            source = ProfileSource.Argo(argo),
            addedAt = existing?.addedAt ?: if (argo.seen > 0L) argo.seen * 1000L else 0L,
            lastPingMs = ping,
            bytesDown = existing?.bytesDown ?: 0L,
            bytesUp = existing?.bytesUp ?: 0L,
            subscriptionId = SUBSCRIPTION_ID,
            countryCode = cc,
        )
    }

    private fun parseSnapshot(raw: String): BundledSnapshot {
        val root = json.parseToJsonElement(raw).jsonObject
        val builtIso = (root["built"] as? JsonPrimitive)?.content.orEmpty()
        val itemsArr = root["items"]?.jsonArray ?: JsonArray(emptyList())
        val profiles = ArrayList<ArgoProfile>(itemsArr.size)
        for (el in itemsArr) {
            val row = el as? JsonArray ?: continue
            if (row.size < 2) continue
            val kindCode = (row[0] as? JsonPrimitive)?.content ?: "p"
            val kind = when (kindCode) {
                "b" -> ArgoProfile.KIND_BRIDGE
                "f" -> ArgoProfile.KIND_FALCON
                else -> ArgoProfile.KIND_PUBLIC
            }
            val host = (row[1] as? JsonPrimitive)?.content.orEmpty()
            if (!looksLikeHost(host.lowercase())) continue
            val port = row.getOrNull(2)?.jsonPrimitive?.intOrNull?.takeIf { it in 1..65535 } ?: 443
            val proto = (row.getOrNull(3) as? JsonPrimitive)?.content?.takeIf { it == "B" } ?: "A"
            val src = (row.getOrNull(4) as? JsonPrimitive)?.content.orEmpty()
            val seen = row.getOrNull(5)?.jsonPrimitive?.longOrNull ?: 0L
            val profileScope = (row.getOrNull(6) as? JsonPrimitive)?.content?.takeIf { it != "0" }.orEmpty()
            val cc0 = (row.getOrNull(7) as? JsonPrimitive)?.content?.takeIf { it != "0" }.orEmpty()
            val v0 = row.getOrNull(8)?.jsonPrimitive?.longOrNull ?: 0L
            val ip0 = (row.getOrNull(9) as? JsonPrimitive)?.content?.takeIf { it != "0" }.orEmpty()
            profiles += ArgoProfile(
                host = host,
                port = port,
                kind = kind,
                protocol = proto,
                src = src,
                seen = seen,
                userAdded = false,
                profileScope = profileScope,
                cc0 = cc0,
                v0 = v0,
                ip0 = ip0,
            ).normalized()
        }
        val originsArr = root["falconServers"]?.jsonArray ?: JsonArray(emptyList())
        val origins = originsArr.mapNotNull { el ->
            val obj = el.jsonObject
            val ip = obj["ip"]?.jsonPrimitive?.content?.trim().orEmpty()
            if (ip.isEmpty()) return@mapNotNull null
            ArgoFalconOrigin(
                ip = ip,
                cc = obj["cc"]?.jsonPrimitive?.content?.trim()?.uppercase().orEmpty().ifEmpty { "??" },
                load = obj["load"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
            )
        }
        return BundledSnapshot(
            profiles = profiles,
            falconOrigins = origins,
            builtIso = builtIso,
        )
    }
}
