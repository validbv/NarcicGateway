package dev.valid7996.narcicgeteway.domain.warp

import dev.valid7996.narcicgeteway.domain.config.WarpOuterPlan
import dev.valid7996.narcicgeteway.domain.config.WarpProfile
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * Pure JVM configuration builder, TOML identity parser, and learned path memory store
 * for Blackdey's Cloudflare WARP core (`tools/warp-core`).
 */
object WarpCoreConfig {
    private const val STALE_PATH_MEMORY_MS = 7L * 24L * 60L * 60L * 1000L

    fun identityFile(workDir: File): File = File(workDir, "warp-identity.toml")

    fun masqueCacheFile(workDir: File): File = File(workDir, "warp-masque-cache.json")

    fun lastconnFile(workDir: File): File = File(workDir, "warp-lastconn.toml")

    fun goolLastconnFile(workDir: File): File = File(workDir, "warp-gool-lastconn.toml")

    fun cleanH2File(workDir: File): File = File(workDir, "warp-clean-h2.json")

    fun pathMemoryFiles(workDir: File): List<File> = listOf(
        masqueCacheFile(workDir),
        lastconnFile(workDir),
        goolLastconnFile(workDir),
        cleanH2File(workDir),
    )

    fun expireStalePathMemory(workDir: File, nowMs: Long = System.currentTimeMillis()): Int =
        pathMemoryFiles(workDir).count { file ->
            file.isFile && nowMs - file.lastModified() > STALE_PATH_MEMORY_MS && file.delete()
        }

    fun forgetPathMemory(workDir: File): Int =
        pathMemoryFiles(workDir).count { file -> file.isFile && file.delete() }

    fun forgetIdentity(workDir: File): Boolean {
        val base = identityFile(workDir)
        val secondary = File(workDir, "warp-identity-secondary.toml")
        val deletedMain = base.isFile && base.delete()
        if (secondary.isFile) secondary.delete()
        return deletedMain
    }

    fun buildStartJson(
        workDir: File,
        protocol: String,
        settings: WarpProfile,
        socksPort: Int,
        discovery: String = "cache",
        scanMode: String = settings.scanMode,
        carrierClass: String = "other",
        renewMasque: Boolean = false,
        apiCamoOverride: String? = null,
    ): String {
        val clean = settings.validated()
        val plan = clean.outerPlan(carrierClass)
        val effectiveDiscovery = if (clean.linkRecipe == WarpProfile.RECIPE_MASQUE_H2_SAVED) "clean" else discovery
        val effectiveTransport = when {
            protocol != WarpProfile.PROTO_MASQUE -> "h3"
            clean.linkRecipe == WarpProfile.RECIPE_MASQUE_H3_EXPERIMENTAL -> WarpProfile.TRANSPORT_H3_EXPERIMENTAL
            else -> plan.masqueTransport
        }
        return buildJsonObject {
            put("config_path", identityFile(workDir).absolutePath)
            put("protocol", protocol)
            put("listen", "127.0.0.1:$socksPort")
            put("scan_mode", WarpProfile.normalizeScanMode(scanMode))
            put("ip_scan", clean.ipScanFor(plan, protocol))
            put("ip_scan_strict", clean.ipScanStrict(protocol))
            put("endpoint_cache_path", masqueCacheFile(workDir).absolutePath)
            put("endpoint_discovery", effectiveDiscovery)
            put("masque_transport", effectiveTransport)
            put("obfuscation_profile", clean.effectiveObfuscation(protocol, plan))
            put("retry_obfuscation_profiles", true)
            put("tls_curve_preset", "chrome")
            put("wireguard_data_check", true)
            put("log_level", "info")
            put("perf_profile", if (clean.optimizedMode) "medium" else "high")
            put("h2_fragmentation", clean.effectiveH2Fragment(protocol, plan))
            put("quic_tuned", clean.quicTuned)
            put("h2_large_windows", clean.h2LargeWindows)
            put("h2_socket_tuning", clean.h2SocketTuning)
            put("h2_speed_pick", clean.h2SpeedPick)
            put("h2_fingerprint", clean.h2Fingerprint)
            put("api_camo", apiCamoOverride ?: clean.keyFetch)
            put("renew_masque", renewMasque)
            put("scan_once", true)
            put("gateway", false)
        }.toString()
    }

    fun readIdentityStatus(workDir: File): WarpIdentityStatus {
        val file = identityFile(workDir)
        if (!file.isFile) return WarpIdentityStatus()
        val fields = runCatching { parseTomlScalars(file.readText()) }.getOrDefault(emptyMap())
        val token = fields["access_token"].orEmpty()
        val privateKey = fields["wg_private_key"].orEmpty()
        val cert = fields["cert_pem"].orEmpty()
        val peer = fields["wg_peer_public_key"].orEmpty()
        return WarpIdentityStatus(
            present = true,
            enrolled = token.length > 8 && privateKey.length > 20,
            deviceId = fields["device_id"].orEmpty(),
            ipv4 = fields["ipv4"].orEmpty(),
            ipv6 = fields["ipv6"].orEmpty(),
            endpoint = fields["assigned_endpoint"].orEmpty(),
            organization = fields["organization"].orEmpty(),
            masqueCertificate = cert.contains("BEGIN CERTIFICATE"),
            issuedAtEpochSec = fields["cert_issued_at"]?.toLongOrNull() ?: 0L,
            peerPublicPrefix = peer.take(16),
        )
    }

    fun readLearnedPath(workDir: File, globalOuter: String?): WarpLearnedPath = WarpLearnedPath(
        globalOuter = globalOuter,
        masqueLastPeer = parseTomlPeer(runCatching { lastconnFile(workDir).readText() }.getOrNull()),
        wowLastPeer = parseTomlPeer(runCatching { goolLastconnFile(workDir).readText() }.getOrNull()),
        masqueCachedGateways = parseMasqueGateways(runCatching { masqueCacheFile(workDir).readText() }.getOrNull()),
        cleanH2Peers = parseCleanH2Peers(runCatching { cleanH2File(workDir).readText() }.getOrNull()),
    )

    fun parseCleanH2Peers(text: String?): List<String> {
        if (text.isNullOrBlank()) return emptyList()
        val body = text.substringAfter("\"peers\"").substringAfter('[').substringBefore(']')
        return body.split(',')
            .map { it.trim().trim('"') }
            .filter { it.contains('.') || it.contains(':') }
    }

    fun parseTomlPeer(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val line = text.lineSequence().firstOrNull { it.trim().startsWith("peer") } ?: return null
        val value = line.substringAfter('=', "").trim().trim('"', '\'')
        return value.takeIf { it.contains(':') && it.length in 3..80 }
    }

    fun parseMasqueGateways(text: String?): List<String> {
        if (text.isNullOrBlank()) return emptyList()
        return Regex("""\{[^{}]*\}""").findAll(text).mapNotNull { match ->
            val ip = Regex(""""ip"\s*:\s*"([^"]+)"""").find(match.value)?.groupValues?.getOrNull(1)?.trim()
            val port = Regex(""""port"\s*:\s*(\d+)""").find(match.value)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (!ip.isNullOrBlank() && port != null && port in 1..65_535) "$ip:$port" else null
        }.distinct().toList()
    }

    fun parseTomlScalars(text: String): Map<String, String> {
        val out = linkedMapOf<String, String>()
        val lines = text.lineSequence().iterator()
        while (lines.hasNext()) {
            val raw = lines.next().trim()
            if (raw.isEmpty() || raw.startsWith('#') || raw.startsWith('[')) continue
            val eq = raw.indexOf('=')
            if (eq <= 0) continue
            val key = raw.substring(0, eq).trim()
            val value = raw.substring(eq + 1).trim()
            out[key] = when {
                value.startsWith("\"\"\"") -> readMultiline(value.removePrefix("\"\"\""), lines)
                value.startsWith('"') -> unquote(value)
                else -> value.substringBefore('#').trim()
            }
        }
        return out
    }

    private fun readMultiline(first: String, lines: Iterator<String>): String {
        if (first.endsWith("\"\"\"") && first.length >= 3) {
            return first.removeSuffix("\"\"\"").trim()
        }
        val buffer = StringBuilder(first)
        while (lines.hasNext()) {
            val next = lines.next()
            val end = next.trimEnd()
            if (end.endsWith("\"\"\"")) {
                buffer.append('\n').append(end.removeSuffix("\"\"\""))
                break
            }
            if (buffer.isNotEmpty()) buffer.append('\n')
            buffer.append(next)
        }
        return buffer.toString().trim()
    }

    private fun unquote(quoted: String): String {
        val inner = if (quoted.length >= 2 && quoted.last() == '"') quoted.substring(1, quoted.length - 1) else quoted
        val out = StringBuilder(inner.length)
        var i = 0
        while (i < inner.length) {
            val c = inner[i]
            if (c == '\\' && i + 1 < inner.length) {
                when (inner[++i]) {
                    'n' -> out.append('\n')
                    'r' -> out.append('\r')
                    't' -> out.append('\t')
                    '"' -> out.append('"')
                    '\\' -> out.append('\\')
                    else -> out.append(inner[i])
                }
            } else {
                out.append(c)
            }
            i++
        }
        return out.toString()
    }
}
