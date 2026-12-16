package dev.valid7996.narcicgeteway.ui.servers

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.valid7996.narcicgeteway.domain.config.ConfigParser
import dev.valid7996.narcicgeteway.domain.config.ShareLink
import dev.valid7996.narcicgeteway.domain.config.SingBoxLinks
import dev.valid7996.narcicgeteway.domain.config.SingBoxTuning
import dev.valid7996.narcicgeteway.domain.config.TrustTunnelLink
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.*
import dev.valid7996.narcicgeteway.ui.components.PickerField
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

enum class SingBoxKind(val label: String) {
    TUIC("TUIC"),
    ANYTLS("AnyTLS"),
    HYSTERIA("Hysteria v1"),
    MIERU("Mieru"),
    TRUST_TUNNEL("TrustTunnel"),
    SUDOKU("Sudoku"),
    JUICITY("Juicity"),
    SHADOWQUIC("ShadowQUIC"),
    NAIVE("NaïveProxy"),
    SOCKS4("SOCKS4 / 4a"),
    SNELL("Snell"),
}

@Stable
class SingBoxDraft(link: String?) {
    var kind by mutableStateOf(SingBoxKind.TUIC)
    var name by mutableStateOf("")
    var server by mutableStateOf("")
    var port by mutableStateOf("443")
    var user by mutableStateOf("")
    var password by mutableStateOf("")
    var quic by mutableStateOf(false)
    var socks4a by mutableStateOf(false)
    val params = mutableStateMapOf<String, String>()

    init {
        if (link != null) load(link)
    }

    private fun load(link: String) {
        val scheme = link.substringBefore("://").lowercase()
        kind = when (scheme) {
            "anytls" -> SingBoxKind.ANYTLS
            "hysteria" -> SingBoxKind.HYSTERIA
            "mierus", "mieru" -> SingBoxKind.MIERU
            "tt", "trusttunnel", "trust-tunnel" -> SingBoxKind.TRUST_TUNNEL
            "sudoku" -> SingBoxKind.SUDOKU
            "juicity" -> SingBoxKind.JUICITY
            "shadowquic" -> SingBoxKind.SHADOWQUIC
            "naive+https", "naive+quic" -> SingBoxKind.NAIVE
            "socks4", "socks4a" -> SingBoxKind.SOCKS4
            "snell" -> SingBoxKind.SNELL
            else -> SingBoxKind.TUIC
        }
        quic = scheme == "naive+quic"
        socks4a = scheme == "socks4a"
        if (kind == SingBoxKind.SUDOKU) {
            val fields = SingBoxLinks.sudokuFields(link)
            name = fields["n"].orEmpty()
            server = fields["h"].orEmpty()
            port = fields["p"] ?: "443"
            params.clear()
            fields.forEach { (k, v) ->
                when (k) {
                    "n", "h", "p" -> Unit
                    "k" -> params["key"] = v
                    "a" -> params["table"] = v
                    "e" -> params["aead"] = v
                    else -> params[k] = v
                }
            }
            return
        }
        if (kind == SingBoxKind.TRUST_TUNNEL) {
            val endpoint = TrustTunnelLink.decode(if (scheme == "tt") link else "tt://" + link.substringAfter("://"))
            name = endpoint.name ?: endpoint.hostname ?: ""
            val address = endpoint.addresses.firstOrNull().orEmpty()
            val bracketed = address.startsWith("[")
            server = if (bracketed) address.substringAfter('[').substringBefore(']') else address.substringBeforeLast(':')
            port = (if (bracketed) address.substringAfter("]:", "") else address.substringAfterLast(':', ""))
                .toIntOrNull()?.toString() ?: "443"
            user = endpoint.username.orEmpty()
            password = endpoint.password.orEmpty()
            params.clear()
            (endpoint.customSni ?: endpoint.hostname)?.takeIf { it.isNotBlank() }?.let { params["sni"] = it }
            if (endpoint.skipVerification) params["insecure"] = "1"
            if (endpoint.http3) params["http3"] = "1"
            return
        }
        val parts = ConfigParser.parseLink(link.substringAfter("://"))
        name = parts.fragment
        server = parts.host
        port = parts.port?.toString() ?: if (kind == SingBoxKind.SOCKS4) "1080" else "443"
        val info = parts.userInfo
        when (kind) {
            SingBoxKind.ANYTLS, SingBoxKind.SNELL -> password = info
            SingBoxKind.SOCKS4 -> user = info.substringBefore(':')
            else -> {
                user = info.substringBefore(':')
                password = info.substringAfter(':', "")
            }
        }
        params.clear()
        parts.query.forEach { (k, v) -> params[k] = v }
        if (kind == SingBoxKind.HYSTERIA) params.remove("auth")?.let { user = it }
        if (kind == SingBoxKind.SNELL) {
            params.remove("psk")?.let { if (password.isBlank()) password = it }
            if (params["version"].isNullOrBlank()) params["version"] = "4"
        }
    }

    fun select(newKind: SingBoxKind) {
        if (newKind == kind) return
        kind = newKind
        params.clear()
        if (newKind == SingBoxKind.SNELL) params["version"] = "4"
        if (newKind == SingBoxKind.SOCKS4 && port == "443") port = "1080"
        if (newKind != SingBoxKind.SOCKS4 && port == "1080") port = "443"
    }

    operator fun get(key: String): String = params[key].orEmpty()

    operator fun set(key: String, value: String) {
        if (value.isEmpty()) params.remove(key) else params[key] = value
    }

    val ready: Boolean
        get() = server.isNotBlank() && port.toIntOrNull() in 1..65535 && when (kind) {
            SingBoxKind.TUIC -> user.isNotBlank()
            SingBoxKind.ANYTLS -> password.isNotBlank()
            SingBoxKind.MIERU -> user.isNotBlank() && password.isNotBlank()
            SingBoxKind.TRUST_TUNNEL -> server.isNotBlank()
            SingBoxKind.SUDOKU -> get("key").isNotBlank()
            SingBoxKind.JUICITY -> user.isNotBlank()
            SingBoxKind.SHADOWQUIC -> user.isNotBlank() && password.isNotBlank()
            SingBoxKind.SNELL -> password.isNotBlank() && !snellKeyTooShort
            else -> true
        }

    val snellKeyTooShort: Boolean
        get() = kind == SingBoxKind.SNELL && params["version"] == "6" && password.encodeToByteArray().size !in SNELL_V6_KEY

    fun toLink(): String {
        val enc = ShareLink::enc
        val host = server.trim().let { if (':' in it && !it.startsWith("[")) "[$it]" else it }
        val label = name.trim().ifEmpty { "$host:${port.trim()}" }
        val fragment = "#${enc(label)}"
        if (kind == SingBoxKind.MIERU) {
            val ports = port.trim().takeIf { it.isNotEmpty() } ?: "443"
            val query = buildList {
                add("port" to ports)
                add("protocol" to get("protocol").ifBlank { "TCP" })
                params.forEach { (k, v) -> if (k != "port" && k != "protocol" && v.isNotBlank()) add(k to v.trim()) }
            }.joinToString("&") { (k, v) -> "$k=${enc(v)}" }
            return "mierus://${enc(user.trim())}:${enc(password)}@$host?$query$fragment"
        }
        if (kind == SingBoxKind.TRUST_TUNNEL) {
            return TrustTunnelLink.encode(
                TrustTunnelLink.Endpoint(
                    hostname = get("sni").ifBlank { server.trim() },
                    addresses = listOf("$host:${port.trim()}"),
                    customSni = get("sni").takeIf { it.isNotBlank() },
                    username = user.trim().takeIf { it.isNotBlank() },
                    password = password.takeIf { it.isNotBlank() },
                    skipVerification = get("insecure") == "1",
                    certificate = null,
                    http3 = get("http3") == "1",
                    name = label,
                ),
            )
        }
        if (kind == SingBoxKind.SUDOKU) {
            val fields = linkedMapOf(
                "n" to label,
                "h" to server.trim(),
                "p" to port.trim(),
                "k" to get("key"),
            )
            get("table").takeIf { it.isNotBlank() }?.let { fields["a"] = it }
            get("aead").takeIf { it.isNotBlank() }?.let { fields["e"] = it }
            return SingBoxLinks.sudokuLink(fields)
        }
        val scheme = when (kind) {
            SingBoxKind.TUIC -> "tuic"
            SingBoxKind.ANYTLS -> "anytls"
            SingBoxKind.HYSTERIA -> "hysteria"
            SingBoxKind.JUICITY -> "juicity"
            SingBoxKind.SHADOWQUIC -> "shadowquic"
            SingBoxKind.NAIVE -> if (quic) "naive+quic" else "naive+https"
            SingBoxKind.SOCKS4 -> if (socks4a) "socks4a" else "socks4"
            SingBoxKind.SNELL -> "snell"
            else -> "tuic"
        }
        val credentials = when (kind) {
            SingBoxKind.TUIC -> "${enc(user.trim())}:${enc(password)}@"
            SingBoxKind.ANYTLS, SingBoxKind.SNELL -> "${enc(password)}@"
            SingBoxKind.HYSTERIA -> ""
            SingBoxKind.JUICITY, SingBoxKind.SHADOWQUIC -> "${enc(user.trim())}:${enc(password)}@"
            SingBoxKind.NAIVE -> when {
                user.isNotBlank() && password.isNotEmpty() -> "${enc(user.trim())}:${enc(password)}@"
                user.isNotBlank() -> "${enc(user.trim())}@"
                password.isNotEmpty() -> ":${enc(password)}@"
                else -> ""
            }
            SingBoxKind.SOCKS4 -> if (user.isBlank()) "" else "${enc(user.trim())}@"
            else -> ""
        }
        val query = buildList {
            if (kind == SingBoxKind.HYSTERIA && user.isNotEmpty()) add("auth" to user)
            if (kind != SingBoxKind.SOCKS4) params.forEach { (k, v) -> if (v.isNotBlank()) add(k to v.trim()) }
        }.joinToString("&") { (k, v) -> "$k=${enc(v)}" }
        return "$scheme://$credentials$host:${port.trim()}${if (query.isEmpty()) "" else "?$query"}$fragment"
    }

    fun valid(): Boolean = ready && runCatching { SingBoxLinks.parse(toLink()) }.isSuccess

    companion object {
        private val SNELL_V6_KEY = 12..255

        fun canEdit(link: String): Boolean = SingBoxLinks.handles(link)
    }
}

private val TUIC_CONGESTION = listOf("" to "—", "cubic" to "cubic", "new_reno" to "new_reno", "bbr" to "bbr")
private val TUIC_RELAY = listOf("" to "—", "native" to "native", "quic" to "quic")
private val NAIVE_CONGESTION = listOf("" to "—", "bbr" to "bbr", "bbr2" to "bbr2", "cubic" to "cubic", "reno" to "reno")
private val MIERU_TRANSPORTS = listOf("TCP" to "TCP", "UDP" to "UDP")
private val MIERU_MULTIPLEXING = listOf("" to "—") + SingBoxLinks.MIERU_MULTIPLEXING.map { it to it }
private val MIERU_HANDSHAKES = listOf("" to "—") + SingBoxLinks.MIERU_HANDSHAKES.map { it to it }
private val SUDOKU_TABLES = listOf("" to "—") + SingBoxLinks.SUDOKU_TABLES.map { it to it }
private val SUDOKU_AEAD = listOf("" to "—") + SingBoxLinks.SUDOKU_AEAD.map { it to it }
private val SNELL_VERSIONS = listOf("4" to "v4", "6" to "v6")
private val SNELL_OBFS = listOf("" to "—") + SingBoxLinks.SNELL_OBFS.map { it to it }
private val SNELL_MODES = listOf("" to "—") + SingBoxLinks.SNELL_MODES.map { it to it }
private val SNELL_NETWORKS = listOf("" to "TCP + UDP", "tcp" to "TCP", "udp" to "UDP")

@Composable
fun SingBoxFields(draft: SingBoxDraft) {
    SbField(draft.name, { draft.name = it }, Res.string.manual_remark)
    SbField(draft.server, { draft.server = it }, Res.string.manual_address)
    SbField(draft.port, { draft.port = it.filter(Char::isDigit).take(5) }, Res.string.manual_port, number = true)
    when (draft.kind) {
        SingBoxKind.TUIC -> {
            SbField(draft.user, { draft.user = it }, Res.string.manual_uuid)
            SbField(draft.password, { draft.password = it }, Res.string.manual_password)
            PickerField(stringResource(Res.string.sb_congestion), TUIC_CONGESTION, draft["congestion_control"], { draft["congestion_control"] = it })
            val overStream = draft["udp_over_stream"].let { it == "1" || it.equals("true", ignoreCase = true) }
            LabeledToggle(stringResource(Res.string.sb_udp_over_stream), overStream) {
                draft["udp_over_stream"] = if (it) "1" else ""
                if (it) draft["udp_relay_mode"] = ""
            }
            if (!overStream) {
                PickerField(stringResource(Res.string.sb_udp_relay), TUIC_RELAY, draft["udp_relay_mode"], { draft["udp_relay_mode"] = it })
            }
            SbSwitch(Res.string.sb_zero_rtt, draft, "zero_rtt_handshake")
            SbField(draft["heartbeat"], { draft["heartbeat"] = it }, Res.string.sb_heartbeat)
            TlsFields(draft, alpnDefault = "h3", fingerprint = false)
        }
        SingBoxKind.ANYTLS -> {
            SbField(draft.password, { draft.password = it }, Res.string.manual_password)
            SbField(draft["idle_session_check_interval"], { draft["idle_session_check_interval"] = it }, Res.string.sb_idle_check)
            SbField(draft["idle_session_timeout"], { draft["idle_session_timeout"] = it }, Res.string.sb_idle_timeout)
            SbField(draft["min_idle_session"], { draft["min_idle_session"] = it.filter(Char::isDigit).take(4) }, Res.string.sb_min_idle, number = true)
            TlsFields(draft, alpnDefault = null, fingerprint = true)
        }
        SingBoxKind.HYSTERIA -> {
            SbField(draft.user, { draft.user = it }, Res.string.manual_auth)
            SbField(draft["upmbps"], { draft["upmbps"] = it.filter(Char::isDigit).take(6) }, Res.string.manual_bandwidth_up, number = true)
            SbField(draft["downmbps"], { draft["downmbps"] = it.filter(Char::isDigit).take(6) }, Res.string.manual_bandwidth_down, number = true)
            SbField(draft["obfsParam"], { draft["obfsParam"] = it }, Res.string.manual_obfs_password)
            SbField(draft["mport"], { draft["mport"] = it }, Res.string.manual_port_hopping)
            if (draft["mport"].isNotBlank()) SbField(draft["hop_interval"], { draft["hop_interval"] = it }, Res.string.manual_hop_interval)
            SbField(draft["recv_window_conn"], { draft["recv_window_conn"] = it.filter(Char::isDigit).take(12) }, Res.string.sb_recv_window_conn, number = true)
            SbField(draft["recv_window"], { draft["recv_window"] = it.filter(Char::isDigit).take(12) }, Res.string.sb_recv_window, number = true)
            SbSwitch(Res.string.sb_disable_mtu, draft, "disable_mtu_discovery")
            TlsFields(draft, alpnDefault = "hysteria", fingerprint = false, sniKey = "peer")
        }
        SingBoxKind.MIERU -> {
            SbField(draft.user, { draft.user = it }, Res.string.manual_username)
            SbField(draft.password, { draft.password = it }, Res.string.manual_password)
            PickerField(stringResource(Res.string.sb_mieru_transport), MIERU_TRANSPORTS, draft["protocol"].ifBlank { "TCP" }, { draft["protocol"] = it })
            PickerField(stringResource(Res.string.sb_mieru_multiplexing), MIERU_MULTIPLEXING, draft["multiplexing"], { draft["multiplexing"] = it })
            PickerField(stringResource(Res.string.sb_mieru_handshake), MIERU_HANDSHAKES, draft["handshake-mode"], { draft["handshake-mode"] = it })
            SbField(draft["traffic-pattern"], { draft["traffic-pattern"] = it }, Res.string.sb_mieru_traffic)
            SbField(draft["mtu"], { draft["mtu"] = it.filter(Char::isDigit).take(5) }, Res.string.manual_mtu, number = true)
        }
        SingBoxKind.TRUST_TUNNEL -> {
            SbField(draft.user, { draft.user = it }, Res.string.manual_username)
            SbField(draft.password, { draft.password = it }, Res.string.manual_password)
            SbField(draft["sni"], { draft["sni"] = it }, Res.string.manual_sni)
            SbSwitch(Res.string.sb_trusttunnel_http3, draft, "http3")
            SbSwitch(Res.string.manual_allow_insecure, draft, "insecure")
        }
        SingBoxKind.SUDOKU -> {
            SbField(draft["key"], { draft["key"] = it }, Res.string.sb_sudoku_key)
            PickerField(stringResource(Res.string.sb_sudoku_table), SUDOKU_TABLES, draft["a"], { draft["a"] = it })
            PickerField(stringResource(Res.string.sb_sudoku_aead), SUDOKU_AEAD, draft["e"], { draft["e"] = it })
        }
        SingBoxKind.JUICITY -> {
            SbField(draft.user, { draft.user = it }, Res.string.manual_uuid)
            SbField(draft.password, { draft.password = it }, Res.string.manual_password)
            PickerField(stringResource(Res.string.sb_congestion), TUIC_CONGESTION, draft["congestion_control"], { draft["congestion_control"] = it })
            SbField(draft["sni"], { draft["sni"] = it }, Res.string.manual_sni)
            SbSwitch(Res.string.manual_allow_insecure, draft, "insecure")
        }
        SingBoxKind.SHADOWQUIC -> {
            SbField(draft.user, { draft.user = it }, Res.string.manual_username)
            SbField(draft.password, { draft.password = it }, Res.string.manual_password)
            SbField(draft["sni"], { draft["sni"] = it }, Res.string.manual_sni)
            SbField(draft["alpn"], { draft["alpn"] = it }, Res.string.manual_alpn)
            PickerField(stringResource(Res.string.sb_congestion), TUIC_CONGESTION, draft["congestion_control"], { draft["congestion_control"] = it })
            SbSwitch(Res.string.sb_zero_rtt, draft, "zero_rtt")
            SbSwitch(Res.string.sb_udp_over_stream, draft, "udp_over_stream")
        }
        SingBoxKind.NAIVE -> {
            SbField(draft.user, { draft.user = it }, Res.string.manual_username)
            SbField(draft.password, { draft.password = it }, Res.string.manual_password)
            LabeledToggle(stringResource(Res.string.sb_quic), draft.quic) { draft.quic = it }
            if (draft.quic) {
                PickerField(stringResource(Res.string.sb_quic_congestion), NAIVE_CONGESTION, draft["quic_congestion_control"], { draft["quic_congestion_control"] = it })
            }
            SbField(draft["insecure-concurrency"], { draft["insecure-concurrency"] = it.filter(Char::isDigit).take(3) }, Res.string.sb_insecure_concurrency, number = true)
            SbField(
                draft["extra-headers"].replace("\r\n", "; "),
                { draft["extra-headers"] = it.split(';').map(String::trim).filter(String::isNotEmpty).joinToString("\r\n") },
                Res.string.manual_masque_headers,
            )
            SbField(draft["sni"], { draft["sni"] = it }, Res.string.manual_sni)
            SbField(draft["ech"], { draft["ech"] = it }, Res.string.manual_ech)
        }
        SingBoxKind.SOCKS4 -> {
            SbField(draft.user, { draft.user = it }, Res.string.manual_username)
            LabeledToggle(stringResource(Res.string.sb_socks4a), draft.socks4a) { draft.socks4a = it }
        }
        SingBoxKind.SNELL -> {
            SbField(draft.password, { draft.password = it }, Res.string.sb_snell_psk)
            if (draft.snellKeyTooShort && draft.password.isNotEmpty()) {
                Text(
                    stringResource(Res.string.sb_snell_psk_short),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
            PickerField(stringResource(Res.string.sb_snell_version), SNELL_VERSIONS, draft["version"].ifEmpty { "4" }, { version ->
                if (version != draft["version"]) {
                    listOf("obfs", "obfs-host", "mode").forEach { draft[it] = "" }
                    draft["version"] = version
                }
            })
            if (draft["version"] == "6") {
                PickerField(stringResource(Res.string.manual_mode), SNELL_MODES, draft["mode"], { draft["mode"] = it })
            } else {
                PickerField(stringResource(Res.string.sb_snell_obfs), SNELL_OBFS, draft["obfs"], {
                    draft["obfs"] = it
                    if (it.isEmpty() || it == "none") draft["obfs-host"] = ""
                })
                if (draft["obfs"] == "http" || draft["obfs"] == "tls") {
                    SbField(draft["obfs-host"], { draft["obfs-host"] = it.trim() }, Res.string.sb_snell_obfs_host)
                }
            }
            SbField(draft["userkey"], { draft["userkey"] = it }, Res.string.sb_snell_userkey)
            PickerField(stringResource(Res.string.sb_network), SNELL_NETWORKS, draft["network"], { draft["network"] = it })
            SbSwitch(Res.string.sb_snell_reuse, draft, "reuse")
        }
    }
}

@Composable
private fun TlsFields(draft: SingBoxDraft, alpnDefault: String?, fingerprint: Boolean, sniKey: String = "sni") {
    SbField(draft[sniKey], { draft[sniKey] = it }, Res.string.manual_sni)
    OutlinedTextField(
        value = draft["alpn"],
        onValueChange = { draft["alpn"] = it },
        label = { Text(stringResource(Res.string.manual_alpn)) },
        placeholder = alpnDefault?.let { { Text(it) } },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    if (fingerprint) {
        PickerField(
            stringResource(Res.string.manual_fingerprint),
            listOf("" to "—") + SingBoxTuning.FINGERPRINTS.map { it to it },
            draft["fp"],
            { draft["fp"] = it },
        )
    }
    if (sniKey == "sni") SbField(draft["ech"], { draft["ech"] = it }, Res.string.manual_ech)
    SbSwitch(Res.string.sb_disable_sni, draft, "disable_sni")
    SbSwitch(Res.string.manual_allow_insecure, draft, "insecure")
}

@Composable
private fun SbSwitch(label: StringResource, draft: SingBoxDraft, key: String) {
    val on = draft[key].let { it == "1" || it.equals("true", ignoreCase = true) }
    LabeledToggle(stringResource(label), on) { draft[key] = if (it) "1" else "" }
}

@Composable
private fun LabeledToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SbField(value: String, onValueChange: (String) -> Unit, label: StringResource, number: Boolean = false) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(stringResource(label)) },
        singleLine = true,
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
        modifier = Modifier.fillMaxWidth(),
    )
}
