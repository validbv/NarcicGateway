package dev.valid7996.narcicgeteway.desktop.sys

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Builds the sing-box configuration that carries the desktop TUN when per-app
 * routing is on.
 *
 * The selected engine (Xray, Aether, Geph, WARP, Tor, …) keeps running exactly
 * as before and exposes its local SOCKS port; this config only replaces the
 * hev/zeptun TUN layer, which cannot tell processes apart. sing-box owns the
 * TUN inbound (`auto_route`), sends the chosen processes to a SOCKS outbound
 * pointing at the engine, and sends everything else direct — or the mirror
 * image in bypass mode:
 *
 *  - include ("only selected apps"): process rule → `proxy`, `route.final` → `direct`
 *  - bypass ("all except selected"): process rule → `direct`, `route.final` → `proxy`
 *
 * A selection is stored in `AppSettings.perAppPackages` (the same set Android
 * uses for package names). On desktop an entry is either an executable path
 * (what the app picker stores) or a bare process name (what a manual entry
 * usually is). Paths emit both a `process_path` rule and a `process_name`
 * rule with the base name, so an app that moves (an updater swapping its
 * install directory) still matches by name.
 */
object PerAppTunConfig {
    const val PROXY_TAG = "proxy"
    const val DIRECT_TAG = "direct"
    const val TUN_TAG = "tun-in"

    /**
     * Our own engine processes must never enter the tunnel: their upstream
     * sockets are what the SOCKS outbound ultimately rides on, so routing
     * them into `proxy` would loop. The bypass host routes installed next to
     * the TUN are the second line of defence for in-process relays (SSH,
     * Proton, TunnelBear) whose traffic belongs to the app process itself.
     */
    private val CORE_PROCESS_NAMES = listOf(
        "xray", "aether", "warp", "geph", "tor", "narcissus", "gole-narges",
        "psiphon", "zeddns", "hev-socks5-tunnel", "zeptun", "lyrebird", "webtunnel",
        "java", "javaw", "Narcic Getway", "NarcicGetway", "narcicgeteway",
    )

    data class Selection(
        val processNames: List<String>,
        val processPaths: List<String>,
    ) {
        val isEmpty: Boolean get() = processNames.isEmpty() && processPaths.isEmpty()
    }

    /** Splits stored selections into sing-box `process_name` / `process_path` values. */
    fun classify(selections: Collection<String>, os: HostOs): Selection {
        val names = LinkedHashSet<String>()
        val paths = LinkedHashSet<String>()
        for (raw in selections) {
            val entry = raw.trim().trim('"', '\'')
            if (entry.isEmpty()) continue
            if ('/' in entry || '\\' in entry) {
                paths += entry
                baseName(entry).takeIf { it.isNotEmpty() }?.let { names += normalizeName(it, os) }
            } else {
                names += normalizeName(entry, os)
            }
        }
        return Selection(names.toList(), paths.toList())
    }

    private fun baseName(path: String): String =
        path.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')

    private fun normalizeName(name: String, os: HostOs): String =
        if (os == HostOs.WINDOWS && '.' !in name) "$name.exe" else name

    private fun coreNames(os: HostOs): List<String> =
        CORE_PROCESS_NAMES.map { normalizeName(it, os) }.distinct()

    fun build(
        socksPort: Int,
        mtu: Int,
        bypassMode: Boolean,
        selections: Collection<String>,
        bypassIpv4s: List<String> = emptyList(),
        enableIpv6: Boolean = false,
        stack: String = "",
        strictRoute: Boolean = false,
        endpointIndependentNat: Boolean = false,
        os: HostOs = HostOs.current,
    ): String {
        require(socksPort in 1..65535) { "Invalid SOCKS port for per-app TUN: $socksPort" }
        val selection = classify(selections, os)
        require(!selection.isEmpty) {
            "Per-app routing is on but no app is selected; pick at least one app or turn per-app off"
        }
        val tunMtu = mtu.coerceIn(1280, 1500)
        val selectedOutbound = if (bypassMode) DIRECT_TAG else PROXY_TAG
        val finalOutbound = if (bypassMode) PROXY_TAG else DIRECT_TAG
        val selectedDns = if (bypassMode) "dns-direct" else "dns-remote"
        val finalDns = if (bypassMode) "dns-remote" else "dns-direct"
        val bypassCidrs = bypassIpv4s
            .map { it.trim() }
            .filter { IPV4.matches(it) }
            .distinct()
            .map { "$it/32" }

        val config = buildJsonObject {
            putJsonObject("log") {
                put("level", "info")
                put("timestamp", false)
            }
            putJsonObject("dns") {
                // sing-box uses the first DNS server when no rule matches,
                // so the default side of the split is listed first instead
                // of relying on the newer dns.final field.
                putJsonArray("servers") {
                    val remote = buildJsonObject {
                        put("tag", "dns-remote")
                        put("type", "tcp")
                        put("server", "8.8.8.8")
                        put("detour", PROXY_TAG)
                    }
                    val direct = buildJsonObject {
                        put("tag", "dns-direct")
                        put("type", "local")
                    }
                    if (finalDns == "dns-remote") {
                        add(remote); add(direct)
                    } else {
                        add(direct); add(remote)
                    }
                }
                putJsonArray("rules") {
                    if (!enableIpv6) {
                        addJsonObject {
                            putJsonArray("query_type") { add(JsonPrimitive("AAAA")) }
                            put("action", "reject")
                        }
                    }
                    // DNS follows the same process split as the traffic itself,
                    // so a bypassed app does not leak its lookups into the
                    // tunnel and a proxied app does not leak them outside it.
                    processRules(selection).forEach { rule ->
                        addJsonObject {
                            rule.forEach { (k, v) -> put(k, v) }
                            put("action", "route")
                            put("server", selectedDns)
                        }
                    }
                }
                put("strategy", if (enableIpv6) "prefer_ipv4" else "ipv4_only")
            }
            putJsonArray("inbounds") {
                addJsonObject {
                    put("type", "tun")
                    put("tag", TUN_TAG)
                    // macOS only accepts utun<N> names; leaving it out lets
                    // sing-box pick the next free utun interface.
                    when (os) {
                        HostOs.WINDOWS -> put("interface_name", "NarcicTun")
                        HostOs.LINUX -> put("interface_name", "narcictun0")
                        HostOs.MACOS -> Unit
                    }
                    putJsonArray("address") {
                        add(JsonPrimitive("172.19.0.1/30"))
                        if (enableIpv6) add(JsonPrimitive("fdfe:dcba:9876::1/126"))
                    }
                    put("mtu", tunMtu)
                    put("auto_route", true)
                    if (strictRoute) put("strict_route", true)
                    if (endpointIndependentNat) put("endpoint_independent_nat", true)
                    if (stack.isNotBlank()) put("stack", stack)
                }
            }
            putJsonArray("outbounds") {
                addJsonObject {
                    put("type", "socks")
                    put("tag", PROXY_TAG)
                    put("server", "127.0.0.1")
                    put("server_port", socksPort)
                    put("version", "5")
                }
                addJsonObject {
                    put("type", "direct")
                    put("tag", DIRECT_TAG)
                }
            }
            putJsonObject("route") {
                putJsonArray("rules") {
                    addJsonObject { put("action", "sniff") }
                    // Before the private/bypass rules: a lookup sent to the
                    // LAN resolver must still be hijacked and split by process.
                    addJsonObject {
                        put("protocol", "dns")
                        put("action", "hijack-dns")
                    }
                    addJsonObject {
                        put("ip_is_private", true)
                        put("outbound", DIRECT_TAG)
                    }
                    if (bypassCidrs.isNotEmpty()) {
                        addJsonObject {
                            putJsonArray("ip_cidr") { bypassCidrs.forEach { add(JsonPrimitive(it)) } }
                            put("outbound", DIRECT_TAG)
                        }
                    }
                    addJsonObject {
                        putJsonArray("process_name") { coreNames(os).forEach { add(JsonPrimitive(it)) } }
                        put("outbound", DIRECT_TAG)
                    }
                    addJsonObject {
                        putJsonArray("ip_cidr") {
                            add(JsonPrimitive("224.0.0.0/4"))
                            add(JsonPrimitive("169.254.0.0/16"))
                            add(JsonPrimitive("255.255.255.255/32"))
                            add(JsonPrimitive("ff00::/8"))
                        }
                        put("network", "udp")
                        put("action", "reject")
                    }
                    processRules(selection).forEach { rule ->
                        addJsonObject {
                            rule.forEach { (k, v) -> put(k, v) }
                            put("outbound", selectedOutbound)
                        }
                    }
                }
                put("final", finalOutbound)
                put("auto_detect_interface", true)
                put("default_domain_resolver", "dns-direct")
            }
        }
        return config.toString()
    }

    /** One rule per match field: fields in a single rule are ANDed, these must be ORed. */
    private fun processRules(selection: Selection): List<JsonObject> = buildList {
        if (selection.processPaths.isNotEmpty()) {
            add(
                buildJsonObject {
                    putJsonArray("process_path") { selection.processPaths.forEach { add(JsonPrimitive(it)) } }
                },
            )
        }
        if (selection.processNames.isNotEmpty()) {
            add(
                buildJsonObject {
                    putJsonArray("process_name") { selection.processNames.forEach { add(JsonPrimitive(it)) } }
                },
            )
        }
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")

    /**
     * Structural validation of a generated config before it is handed to the
     * elevated helper. Returns the list of problems; empty means valid.
     * (The bundled desktop core is the combined xray-core-desktop pin whose
     * `singbox` subcommand has no
     * documented `check` verb, so validation stays in-process instead of
     * guessing at a CLI that might start the TUN instead of checking it.)
     */
    fun validate(configJson: String, bypassMode: Boolean, selections: Collection<String>, os: HostOs = HostOs.current): List<String> {
        val problems = mutableListOf<String>()
        val root = runCatching { json.parseToJsonElement(configJson).jsonObject }.getOrElse {
            return listOf("config is not valid JSON: ${it.message}")
        }

        val inbounds = (root["inbounds"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        val tun = inbounds.firstOrNull { it.str("type") == "tun" }
        if (tun == null) {
            problems += "no TUN inbound"
        } else {
            if ((tun["auto_route"] as? JsonPrimitive)?.contentOrNull != "true") {
                problems += "TUN inbound does not set auto_route"
            }
            val mtu = (tun["mtu"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
            if (mtu == null || mtu !in 1280..1500) problems += "TUN mtu out of range: $mtu"
            if (os == HostOs.MACOS && tun.str("interface_name")?.let { !it.startsWith("utun") } == true) {
                problems += "macOS TUN interface_name must be utun<N> or omitted"
            }
        }

        val outbounds = (root["outbounds"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        val socks = outbounds.firstOrNull { it.str("tag") == PROXY_TAG }
        if (socks == null || socks.str("type") != "socks") {
            problems += "no SOCKS outbound tagged '$PROXY_TAG'"
        } else {
            if (socks.str("server") != "127.0.0.1") problems += "SOCKS outbound is not loopback"
            val port = (socks["server_port"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
            if (port == null || port !in 1..65535) problems += "SOCKS outbound port invalid: $port"
        }
        if (outbounds.none { it.str("tag") == DIRECT_TAG && it.str("type") == "direct" }) {
            problems += "no direct outbound tagged '$DIRECT_TAG'"
        }

        val route = root["route"] as? JsonObject
        if (route == null) {
            problems += "no route section"
        } else {
            val wantFinal = if (bypassMode) PROXY_TAG else DIRECT_TAG
            if (route.str("final") != wantFinal) {
                problems += "route.final is '${route.str("final")}', expected '$wantFinal'"
            }
            val rules = (route["rules"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
            val wantOutbound = if (bypassMode) DIRECT_TAG else PROXY_TAG
            val selection = classify(selections, os)
            if (selection.isEmpty) problems += "no app selected"
            val matchedNames = rules
                .filter { it.str("outbound") == wantOutbound }
                .flatMap { (it["process_name"] as? JsonArray)?.mapNotNull { el -> (el as? JsonPrimitive)?.contentOrNull }.orEmpty() }
            val matchedPaths = rules
                .filter { it.str("outbound") == wantOutbound }
                .flatMap { (it["process_path"] as? JsonArray)?.mapNotNull { el -> (el as? JsonPrimitive)?.contentOrNull }.orEmpty() }
            if (!matchedNames.containsAll(selection.processNames)) {
                problems += "process_name rule misses selected apps"
            }
            if (!matchedPaths.containsAll(selection.processPaths)) {
                problems += "process_path rule misses selected apps"
            }
            if (rules.none { it.str("action") == "hijack-dns" }) problems += "no hijack-dns rule"
            // The core-process direct rule must precede the selected-app rule,
            // otherwise bypass mode would route the engine into itself.
            val coreIdx = rules.indexOfFirst { rule ->
                rule.str("outbound") == DIRECT_TAG &&
                    (rule["process_name"] as? JsonArray)?.any {
                        (it as? JsonPrimitive)?.contentOrNull == normalizeName("xray", os)
                    } == true
            }
            val selectedIdx = rules.indexOfFirst { it.str("outbound") == wantOutbound && (it.containsKey("process_name") || it.containsKey("process_path")) }
            if (coreIdx < 0) problems += "no core-process direct rule"
            if (coreIdx >= 0 && selectedIdx >= 0 && coreIdx > selectedIdx && !bypassMode) {
                problems += "core-process rule comes after the selected-app rule"
            }
        }
        return problems
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull
}
