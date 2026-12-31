@file:OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)

package dev.valid7996.narcicgeteway.domain.config

import dev.valid7996.narcicgeteway.crypto.ZsxCrypto
import kotlin.io.encoding.Base64
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

@Serializable
sealed interface ProfileSource {
    @Serializable
    @SerialName("link")
    data class Link(val link: String) : ProfileSource

    @Serializable
    @SerialName("json")
    data class RawJson(val json: String) : ProfileSource

    @Serializable
    @SerialName("sealed")
    data class Sealed(val zsxBase64: String) : ProfileSource

    @Serializable
    @SerialName("psiphon")
    data class Psiphon(val settings: PsiphonProfile) : ProfileSource

    @Serializable
    @SerialName("dns_tunnel")
    data class DnsTunnel(val settings: DnsTunnelProfile) : ProfileSource

    @Serializable
    @SerialName("tor")
    data object Tor : ProfileSource

    @Serializable
    @SerialName("ssh")
    data class Ssh(val settings: SshProfile) : ProfileSource

    @Serializable
    @SerialName("sni_spoof")
    data class SniSpoof(val settings: SniSpoofProfile) : ProfileSource

    @Serializable
    @SerialName("master_dns")
    data class MasterDns(val settings: MasterDnsProfile) : ProfileSource

    @Serializable
    @SerialName("white_dns")
    data class WhiteDns(val settings: WhiteDnsProfile) : ProfileSource

    @Serializable
    @SerialName("mhrv_relay")
    data class MhrvRelay(val settings: MhrvRelayProfile) : ProfileSource

    @Serializable
    @SerialName("openconnect")
    data class OpenConnect(val settings: OpenConnectProfile) : ProfileSource

    @Serializable
    @SerialName("aether")
    data class Aether(val settings: AetherProfile) : ProfileSource

    @Serializable
    @SerialName("ikev2")
    data class Ikev2(val settings: Ikev2Profile) : ProfileSource

    @Serializable
    @SerialName("proxy_chain")
    data class ProxyChain(val memberIds: List<String>) : ProfileSource

    @Serializable
    @SerialName("cross_chain")
    data class CrossChain(val innerId: String, val outerId: String) : ProfileSource

    @Serializable
    @SerialName("auto_select")
    data class AutoSelect(val subscriptionId: String? = null) : ProfileSource

    @Serializable
    @SerialName("sing_box")
    data class SingBox(val json: String, val carrier: String? = null, val link: String? = null) : ProfileSource

    @Serializable
    @SerialName("sing_box_config")
    data class SingBoxConfig(val json: String) : ProfileSource

    @Serializable
    @SerialName("sstp")
    data class Sstp(val settings: SstpProfile) : ProfileSource

    @Serializable
    @SerialName("narcissus")
    data class Narcissus(val settings: NarcissusProfile) : ProfileSource

    @Serializable
    @SerialName("urnetwork")
    data class Urnetwork(val settings: UrnetworkProfile) : ProfileSource

    @Serializable
    @SerialName("windscribe")
    data class Windscribe(val settings: WindscribeProfile) : ProfileSource

    @Serializable
    @SerialName("geph")
    data class Geph(val settings: GephProfile) : ProfileSource

    @Serializable
    @SerialName("lantern")
    data class Lantern(val settings: LanternProfile) : ProfileSource

    @Serializable
    @SerialName("warp")
    data class Warp(val settings: WarpProfile) : ProfileSource

    @Serializable
    @SerialName("outline")
    data class Outline(val settings: dev.valid7996.narcicgeteway.domain.outline.OutlineProfile) : ProfileSource

    @Serializable
    @SerialName("proton")
    data class Proton(val settings: dev.valid7996.narcicgeteway.domain.proton.ProtonProfile) : ProfileSource

    @Serializable
    @SerialName("argo")
    data class Argo(val settings: dev.valid7996.narcicgeteway.domain.argo.ArgoProfile) : ProfileSource

    @Serializable
    @SerialName("gole_narges")
    data class GoleNarges(val settings: dev.valid7996.narcicgeteway.domain.golenarges.GoleNargesProfile) : ProfileSource

    @Serializable
    @SerialName("softether")
    data class SoftEther(val settings: dev.valid7996.narcicgeteway.domain.softether.SoftEtherProfile) : ProfileSource

    @Serializable
    @SerialName("narcic_tg")
    data class NarcicTg(val settings: dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTgProfile) : ProfileSource

    @Serializable
    @SerialName("veepn")
    data class Veepn(val settings: dev.valid7996.narcicgeteway.domain.veepn.VeepnProfile) : ProfileSource

    @Serializable
    @SerialName("mitm")
    data class Mitm(val settings: dev.valid7996.narcicgeteway.domain.mitm.MitmProfile) : ProfileSource
}

@Serializable
data class VpnProfile(
    val id: String,
    val name: String,
    val protocol: String,
    val address: String,
    val port: Int,
    val transportLabel: String,
    val source: ProfileSource,
    val addedAt: Long,
    val isLocked: Boolean = false,

    val subscriptionId: String = "",
    val lastPingMs: Int? = null,
    val countryCode: String? = null,

    val bytesDown: Long = 0,
    val bytesUp: Long = 0,

    val note: String? = null,
    val expiresAt: Long? = null,

    /** Pinned servers stay at the top of the list regardless of ping or recency. */
    val pinned: Boolean = false,
) {
    val isCustom: Boolean get() = source is ProfileSource.RawJson

    val isServerless: Boolean by lazy { (source as? ProfileSource.RawJson)?.json?.let(CustomConfig::isServerless) == true }

    val isPsiphon: Boolean get() = source is ProfileSource.Psiphon

    val isDnsTunnel: Boolean get() = source is ProfileSource.DnsTunnel

    val isMasterDns: Boolean get() = source is ProfileSource.MasterDns

    val isWhiteDns: Boolean get() = source is ProfileSource.WhiteDns

    val isMhrvRelay: Boolean get() = source is ProfileSource.MhrvRelay

    val isTor: Boolean get() = source is ProfileSource.Tor

    val isSsh: Boolean get() = source is ProfileSource.Ssh

    val isLoopbackOrRstaPort: Boolean
        get() = SniSpoofConfig.isSpoofTarget(address, port)

    // Narcic TG profiles also point at 127.0.0.1 (the local MTProto/SOCKS5
    // gateway, ports 1443/10818), so the loopback heuristic must never
    // classify them as SNI-spoof: that routed home connect into
    // toXrayConfigJson(), which rightly throws for Narcic TG.
    val isSniSpoof: Boolean
        get() = source is ProfileSource.SniSpoof || (isLoopbackOrRstaPort && !isNarcicTg)

    /** The SNI spoof that runs without root, on the SNI spoof engine; its address says nothing about the server, so it is pinged through the engine. */
    val isNoRootSniSpoof: Boolean
        get() = (source as? ProfileSource.SniSpoof)?.settings?.noRoot == true ||
            (isLoopbackOrRstaPort && !isNarcicTg &&
                source !is ProfileSource.CrossChain && source !is ProfileSource.AutoSelect)


    val isOpenConnect: Boolean get() = source is ProfileSource.OpenConnect

    val isAether: Boolean get() = ((resolveUnsealed() ?: this).source is ProfileSource.Aether)

    val isIkev2: Boolean get() = source is ProfileSource.Ikev2

    val isOpenVpn: Boolean
        get() = protocol.equals("OPENVPN", ignoreCase = true) ||
                transportLabel.contains("openvpn", ignoreCase = true) ||
                (source as? ProfileSource.SingBox)?.json?.contains("\"openvpn\"") == true ||
                ((resolveUnsealed() ?: this).let { un ->
                    un.protocol.equals("OPENVPN", ignoreCase = true) ||
                    (un.source as? ProfileSource.SingBox)?.json?.contains("\"openvpn\"") == true
                })

    val isSstp: Boolean get() = ((resolveUnsealed() ?: this).source is ProfileSource.Sstp)

    val isNarcissus: Boolean get() = ((resolveUnsealed() ?: this).source is ProfileSource.Narcissus)

    val isUrnetwork: Boolean get() = ((resolveUnsealed() ?: this).source is ProfileSource.Urnetwork)

    val isWindscribe: Boolean get() = ((resolveUnsealed() ?: this).source is ProfileSource.Windscribe)

    val isGeph: Boolean get() = ((resolveUnsealed() ?: this).source is ProfileSource.Geph)

    val isLantern: Boolean get() = ((resolveUnsealed() ?: this).source is ProfileSource.Lantern)

    val isWarp: Boolean get() = ((resolveUnsealed() ?: this).source is ProfileSource.Warp)

    val isOutline: Boolean get() = ((resolveUnsealed() ?: this).source is ProfileSource.Outline)

    val isProton: Boolean get() = ((resolveUnsealed() ?: this).source is ProfileSource.Proton)

    val isArgo: Boolean get() = ((resolveUnsealed() ?: this).source is ProfileSource.Argo)

    val isGoleNarges: Boolean get() = ((resolveUnsealed() ?: this).source is ProfileSource.GoleNarges)

    val isSoftEther: Boolean get() = ((resolveUnsealed() ?: this).source is ProfileSource.SoftEther)

    val isNarcicTg: Boolean get() = ((resolveUnsealed() ?: this).source is ProfileSource.NarcicTg)

    val isVeepn: Boolean get() = ((resolveUnsealed() ?: this).source is ProfileSource.Veepn)

    val isMitm: Boolean get() = ((resolveUnsealed() ?: this).source is ProfileSource.Mitm)

    val isTunnelBear: Boolean
        get() = dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearBuiltInServers.isTunnelBearProfile(this)

    val isProxyChain: Boolean get() = source is ProfileSource.ProxyChain

    val isAutoSelect: Boolean get() = source is ProfileSource.AutoSelect

    val isSingBox: Boolean get() = source is ProfileSource.SingBox

    val isSingBoxConfig: Boolean get() = source is ProfileSource.SingBoxConfig

    fun autoSelectSettings(): ProfileSource.AutoSelect? = source as? ProfileSource.AutoSelect

    private val chainProtocol: Protocol?
        get() = (source as? ProfileSource.Link)
            ?.let { runCatching { ConfigParser.parse(it.link) }.getOrNull()?.protocol }

    val needsUdpHop: Boolean
        get() = chainProtocol?.let { it.isWireguardFamily || it == Protocol.HYSTERIA } == true

    val carriesUdpHop: Boolean get() = chainProtocol?.carriesUdp != false

    fun sshSettings(): SshProfile? = (source as? ProfileSource.Ssh)?.settings

    fun sniSpoofSettings(): SniSpoofProfile? {
        // See isSniSpoof: a Narcic TG gateway profile is loopback by design
        // and must reach its own proxy-only start, never the Xray builder.
        if (isNarcicTg) return null
        if (source is ProfileSource.CrossChain || source is ProfileSource.AutoSelect) return null
        if (source is ProfileSource.SniSpoof) {
            val s = (source as ProfileSource.SniSpoof).settings
            return SniSpoofProfile(
                link = s.link,
                fakeSni = SniSpoofConfig.defaultFakeSni.ifBlank { s.fakeSni },
                cleanIp = SniSpoofConfig.defaultConnectIp.ifBlank { s.cleanIp },
                noRoot = true,
                method = SniSpoofConfig.defaultMethod.ifBlank { s.method },
                connectPort = SniSpoofConfig.defaultConnectPort.takeIf { it in 1..65535 && it != SniSpoofConfig.RSTA_LOCAL_PORT } ?: s.connectPort,
            )
        }
        if (isLoopbackOrRstaPort) {
            val rawLnk = (source as? ProfileSource.Link)?.link
                ?: (source as? ProfileSource.RawJson)?.json
                ?: ""
            return SniSpoofProfile(
                link = rawLnk,
                fakeSni = SniSpoofConfig.defaultFakeSni,
                cleanIp = SniSpoofConfig.defaultConnectIp,
                noRoot = true,
                method = SniSpoofConfig.defaultMethod,
                connectPort = SniSpoofConfig.defaultConnectPort,
            )
        }
        return null
    }

    val isManagedTunnel: Boolean
        get() = isPsiphon || isDnsTunnel || isMasterDns || isWhiteDns || isMhrvRelay || isTor || isSsh || isSniSpoof ||
            isOpenConnect || isIkev2 || isAether || isCrossChain || isSingBoxConfig || isSstp || isNarcissus || isUrnetwork || isWindscribe || isGeph || isLantern || isWarp || isProton || isArgo || isSoftEther || isNarcicTg || isVeepn || isMitm

    val isDnsBasedTunnel: Boolean get() = isDnsTunnel || isMasterDns || isWhiteDns

    fun psiphonSettings(): PsiphonProfile? = (source as? ProfileSource.Psiphon)?.settings

    fun dnsTunnelSettings(): DnsTunnelProfile? = (source as? ProfileSource.DnsTunnel)?.settings

    fun masterDnsSettings(): MasterDnsProfile? = (source as? ProfileSource.MasterDns)?.settings

    fun whiteDnsSettings(): WhiteDnsProfile? = (source as? ProfileSource.WhiteDns)?.settings

    fun mhrvRelaySettings(): MhrvRelayProfile? = (source as? ProfileSource.MhrvRelay)?.settings

    fun openConnectSettings(): OpenConnectProfile? = (source as? ProfileSource.OpenConnect)?.settings

    fun aetherSettings(): AetherProfile? = ((resolveUnsealed() ?: this).source as? ProfileSource.Aether)?.settings

    fun ikev2Settings(): Ikev2Profile? = (source as? ProfileSource.Ikev2)?.settings

    fun sstpSettings(): SstpProfile? = ((resolveUnsealed() ?: this).source as? ProfileSource.Sstp)?.settings

    fun narcissusSettings(): NarcissusProfile? = ((resolveUnsealed() ?: this).source as? ProfileSource.Narcissus)?.settings

    fun urNetworkSettings(): UrnetworkProfile? = ((resolveUnsealed() ?: this).source as? ProfileSource.Urnetwork)?.settings

    fun windscribeSettings(): WindscribeProfile? = ((resolveUnsealed() ?: this).source as? ProfileSource.Windscribe)?.settings

    fun gephSettings(): GephProfile? = ((resolveUnsealed() ?: this).source as? ProfileSource.Geph)?.settings

    fun lanternSettings(): LanternProfile? = ((resolveUnsealed() ?: this).source as? ProfileSource.Lantern)?.settings

    fun warpSettings(): WarpProfile? = ((resolveUnsealed() ?: this).source as? ProfileSource.Warp)?.settings

    fun outlineSettings(): dev.valid7996.narcicgeteway.domain.outline.OutlineProfile? =
        ((resolveUnsealed() ?: this).source as? ProfileSource.Outline)?.settings

    fun protonSettings(): dev.valid7996.narcicgeteway.domain.proton.ProtonProfile? =
        ((resolveUnsealed() ?: this).source as? ProfileSource.Proton)?.settings

    fun argoSettings(): dev.valid7996.narcicgeteway.domain.argo.ArgoProfile? =
        ((resolveUnsealed() ?: this).source as? ProfileSource.Argo)?.settings

    fun goleNargesSettings(): dev.valid7996.narcicgeteway.domain.golenarges.GoleNargesProfile? =
        ((resolveUnsealed() ?: this).source as? ProfileSource.GoleNarges)?.settings

    fun softEtherSettings(): dev.valid7996.narcicgeteway.domain.softether.SoftEtherProfile? =
        ((resolveUnsealed() ?: this).source as? ProfileSource.SoftEther)?.settings

    fun narcicTgSettings(): dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTgProfile? =
        ((resolveUnsealed() ?: this).source as? ProfileSource.NarcicTg)?.settings

    fun veepnSettings(): dev.valid7996.narcicgeteway.domain.veepn.VeepnProfile? =
        ((resolveUnsealed() ?: this).source as? ProfileSource.Veepn)?.settings

    fun mitmSettings(): dev.valid7996.narcicgeteway.domain.mitm.MitmProfile? =
        ((resolveUnsealed() ?: this).source as? ProfileSource.Mitm)?.settings

    fun proxyChainSettings(): List<String>? = (source as? ProfileSource.ProxyChain)?.memberIds

    val isCrossChain: Boolean get() = source is ProfileSource.CrossChain

    val canCarryChain: Boolean
        get() = when (source) {
            is ProfileSource.Link, is ProfileSource.RawJson, is ProfileSource.Sealed,
            is ProfileSource.ProxyChain, is ProfileSource.SingBox,
            is ProfileSource.Psiphon, is ProfileSource.Tor,
            is ProfileSource.Aether, is ProfileSource.Narcissus,
            is ProfileSource.Lantern,
            is ProfileSource.Outline -> true
            else -> false
        }

    val canDialThroughProxy: Boolean
        get() = when (source) {
            is ProfileSource.Tor, is ProfileSource.Psiphon -> true
            is ProfileSource.Link, is ProfileSource.RawJson, is ProfileSource.Sealed,
            is ProfileSource.ProxyChain, is ProfileSource.SingBox,
            is ProfileSource.Aether, is ProfileSource.Narcissus,
            is ProfileSource.Windscribe, is ProfileSource.Proton,
            is ProfileSource.Outline -> true
            else -> false
        }

    val carrierRelaysUdp: Boolean
        get() = when (source) {
            is ProfileSource.Link, is ProfileSource.RawJson, is ProfileSource.Sealed,
            is ProfileSource.ProxyChain, is ProfileSource.SingBox, is ProfileSource.Psiphon,
            is ProfileSource.Aether, is ProfileSource.Narcissus,
            is ProfileSource.Lantern,
            is ProfileSource.Outline -> true
            else -> false
        }

    fun crossChainSettings(): Pair<String, String>? =
        (source as? ProfileSource.CrossChain)?.let { it.innerId to it.outerId }

    val isEditable: Boolean get() = !isLocked

    val engineLabel: String
        get() = engineLabelOf(source)

    val standardLink: String?
        get() = when (val src = source) {
            is ProfileSource.Link -> src.link
            is ProfileSource.SingBox -> src.link
            else -> null
        }?.takeUnless { SingBoxLinks.handles(it) }

    val linkServer: ServerConfig?
        get() = standardLink?.let { runCatching { ConfigParser.parse(it) }.getOrNull() }

    fun unsealed(): VpnProfile {
        val src = source as? ProfileSource.Sealed ?: return this
        val payload = runCatching {
            dev.valid7996.narcicgeteway.crypto.ZsxCrypto.open(Base64.decode(src.zsxBase64), password = null)
        }.getOrNull() ?: return this
        val inner = sourceOfPayload(payload) ?: return this
        return copy(source = inner)
    }


    fun resolveUnsealed(): VpnProfile? {
        val sealed = source as? ProfileSource.Sealed ?: return null
        val payload = runCatching {
            dev.valid7996.narcicgeteway.crypto.ZsxCrypto.open(Base64.decode(sealed.zsxBase64), password = null)
        }.getOrNull()?.trim() ?: return null
        if (payload.isEmpty()) return null

        // 1. narcicgeteway:// link
        if (NrgLink.isNrgLink(payload)) {
            val parsed = NrgLink.parse(payload)
            if (parsed != null) {
                val src = parsed.source
                return when (src) {
                    is ProfileSource.Sstp -> copy(
                        source = src,
                        protocol = "SSTP",
                        address = src.settings.serverHost(),
                        port = src.settings.effectivePort(),
                        transportLabel = "SSTP",
                    )
                    is ProfileSource.Aether -> copy(
                        source = src,
                        protocol = "AETHER",
                        address = src.settings.server,
                        port = src.settings.serverPort,
                        transportLabel = src.settings.protocol.uppercase(),
                    )
                    is ProfileSource.OpenConnect -> copy(
                        source = src,
                        protocol = "OPENCONNECT",
                        address = src.settings.server,
                        port = src.settings.serverPort(),
                        transportLabel = src.settings.protocol.uppercase(),
                    )
                    is ProfileSource.Ikev2 -> copy(
                        source = src,
                        protocol = "IKEV2",
                        address = src.settings.server,
                        port = 0,
                        transportLabel = "IKEv2",
                    )
                    is ProfileSource.SoftEther -> copy(
                        source = src,
                        protocol = "SOFTETHER",
                        address = src.settings.dialHost(),
                        port = src.settings.effectivePort(),
                        transportLabel = "SoftEther · SSL-VPN",
                    )
                    else -> copy(source = src)
                }
            }
        }

        // 1.5 SSTP link
        if (payload.startsWith("sstp://", ignoreCase = true)) {
            val parsed = SstpProfile.fromLink(payload)
            if (parsed != null) {
                val (profName, settings) = parsed
                return copy(
                    source = ProfileSource.Sstp(settings),
                    protocol = "SSTP",
                    address = settings.serverHost(),
                    port = settings.effectivePort(),
                    name = profName.ifBlank { name },
                    transportLabel = "SSTP",
                )
            }
        }

        // 1.55 SoftEther link
        dev.valid7996.narcicgeteway.domain.softether.SoftEtherUri.parse(payload)?.let { (profName, settings) ->
            return copy(
                source = ProfileSource.SoftEther(settings),
                protocol = "SOFTETHER",
                address = settings.dialHost(),
                port = settings.effectivePort(),
                name = profName?.ifBlank { null } ?: name,
                transportLabel = "SoftEther · SSL-VPN",
            )
        }

        // 1.6 Aether link
        if (AetherLink.isAetherLink(payload)) {
            val parsed = AetherLink.parse(payload)
            if (parsed != null) {
                val (profName, settings) = parsed
                return copy(
                    source = ProfileSource.Aether(settings),
                    protocol = "AETHER",
                    address = settings.server,
                    port = settings.serverPort,
                    name = profName.ifBlank { name },
                    transportLabel = settings.protocol.uppercase(),
                )
            }
        }

        // 1.7 SniSpoof link
        if (SniSpoofLink.isSniSpoofLink(payload)) {
            val parsed = SniSpoofLink.parse(payload)
            if (parsed != null) {
                val (profName, settings) = parsed
                return copy(
                    source = ProfileSource.SniSpoof(settings),
                    protocol = "SniSpoof",
                    name = profName.ifBlank { name },
                )
            }
        }

        // 2. MHRV
        if (payload.startsWith(MhrvRelayProfile.SHARE_PREFIX, ignoreCase = true) ||
            (payload.startsWith("{") && "\"script_id" in payload && "\"auth_key\"" in payload)
        ) {
            val mhrv = MhrvRelayProfile.fromText(payload)
            if (mhrv != null) {
                return copy(
                    source = ProfileSource.MhrvRelay(mhrv),
                    protocol = "MHRV",
                    address = mhrv.googleIp.ifBlank { MhrvRelayProfile.DEFAULT_GOOGLE_IP },
                    port = 443,
                )
            }
        }

        // 3. SingBox links (vless with reality, hysteria2, tuic, wireguard, etc.)
        if (SingBoxLinks.handles(payload)) {
            val parsed = SingBoxLinks.parse(payload)
            return copy(source = ProfileSource.SingBox(parsed.fragment, parsed.name, link = payload), protocol = parsed.name)
        }

        // 3.5 OpenVPN ovpn text
        if (OvpnConfig.looksLikeOvpn(payload)) {
            val fragment = runCatching { OvpnConfig.toSingBoxFragment(payload) }.getOrNull()
            if (fragment != null) {
                val server = SingBoxJson.servers(fragment).firstOrNull()
                if (server != null) {
                    return copy(
                        source = ProfileSource.SingBox(json = server.fragment, carrier = server.tag),
                        protocol = "OPENVPN",
                        address = server.address ?: address,
                        port = server.port ?: port,
                        transportLabel = "OpenVPN · sing-box",
                    )
                }
            }
        }

        // 4. Sing-box JSON (full config vs server fragment)
        when (SingBoxJson.shapeOf(payload)) {
            SingBoxJson.Shape.FullConfig ->
                return copy(source = ProfileSource.SingBoxConfig(payload), protocol = "SingBox")
            SingBoxJson.Shape.None -> Unit
            else -> {
                val server = SingBoxJson.servers(payload).firstOrNull()
                if (server != null) {
                    val isOvpn = payload.contains("\"openvpn") || server.type.contains("openvpn")
                    val proto = if (isOvpn) "OPENVPN" else SingBoxJson.typeLabel(server.type).uppercase()
                    return copy(
                        source = ProfileSource.SingBox(json = server.fragment, carrier = server.tag),
                        protocol = proto,
                        address = server.address ?: address,
                        port = server.port ?: port,
                        transportLabel = if (isOvpn) "OpenVPN · sing-box" else "${server.label} · sing-box",
                    )
                }
            }
        }

        // 5. Standard Xray link
        val xScheme = payload.substringBefore("://", "").lowercase()
        if (Protocol.fromScheme(xScheme) != null) {
            val parsed = runCatching { ConfigParser.parse(payload) }.getOrNull()
            if (parsed != null) {
                return copy(
                    source = ProfileSource.Link(payload),
                    protocol = parsed.protocol.name,
                    address = parsed.address,
                    port = parsed.port,
                )
            }
        }

        // 6. Custom Xray JSON
        if (CustomConfig.looksLikeCustomJson(payload)) {
            return copy(source = ProfileSource.RawJson(payload), protocol = "Xray")
        }

        return null
    }

    fun rawPayload(): String? = when (val src = source) {
        is ProfileSource.Link -> src.link
        is ProfileSource.RawJson -> src.json

        is ProfileSource.Sealed -> null

        is ProfileSource.Psiphon -> NrgLink.build(name, src)
        is ProfileSource.DnsTunnel -> NrgLink.build(name, src)
        is ProfileSource.Tor -> NrgLink.build(name, src)
        is ProfileSource.Ssh -> NrgLink.build(name, src)

        is ProfileSource.SniSpoof -> SniSpoofLink.build(src.settings, name)
        is ProfileSource.MasterDns -> NrgLink.build(name, src)
        is ProfileSource.WhiteDns -> NrgLink.build(name, src)
        is ProfileSource.MhrvRelay -> NrgLink.build(name, src)
        is ProfileSource.OpenConnect -> NrgLink.build(name, src)
        is ProfileSource.Ikev2 -> NrgLink.build(name, src)
        is ProfileSource.Aether -> AetherLink.build(src.settings, name)
        is ProfileSource.Sstp -> src.settings.toLink(name)
        is ProfileSource.Narcissus -> NrgLink.build(name, src)
        is ProfileSource.Urnetwork -> NrgLink.build(name, src)
        is ProfileSource.Windscribe -> NrgLink.build(name, src)
        is ProfileSource.Geph -> NrgLink.build(name, src)
        is ProfileSource.Lantern -> NrgLink.build(name, src)
        is ProfileSource.Warp -> NrgLink.build(name, src)
        is ProfileSource.Outline -> src.settings.uri
        is ProfileSource.Proton -> NrgLink.build(name, src)
        is ProfileSource.Argo -> NrgLink.build(name, src)
        is ProfileSource.GoleNarges -> null
        is ProfileSource.SoftEther -> dev.valid7996.narcicgeteway.domain.softether.SoftEtherUri.format(src.settings, name)
        is ProfileSource.NarcicTg -> NrgLink.build(name, src)
        // Guest credentials must never travel in a share link.
        is ProfileSource.Veepn -> null
        // The local CA is per-device; a MITM profile is not shareable.
        is ProfileSource.Mitm -> null

        is ProfileSource.ProxyChain -> null
        is ProfileSource.CrossChain -> null

        is ProfileSource.AutoSelect -> null

        is ProfileSource.SingBox -> src.link ?: src.json
        is ProfileSource.SingBoxConfig -> src.json
    }

    fun toXrayConfigJson(
        options: XrayJsonBuilder.BuildOptions = XrayJsonBuilder.BuildOptions(),
        forSpeedtest: Boolean = false,
    ): String = when (val src = source) {
        is ProfileSource.Link -> if (SingBoxLinks.handles(src.link)) {
            val parsed = SingBoxLinks.parse(src.link)
            XrayJsonBuilder.buildSingBox(parsed.fragment, parsed.name, options = options, forSpeedtest = forSpeedtest)
        } else {
            val parsed = ConfigParser.parse(src.link)
            val target = if (isLoopbackOrRstaPort && forSpeedtest) {
                val serverName = parsed.tls.sni?.takeIf { it.isNotBlank() && !SniSpoofConfig.isLoopback(it) }
                    ?: parsed.transport.host?.split(",")?.firstOrNull()?.takeIf { it.isNotBlank() && !SniSpoofConfig.isLoopback(it) }
                    ?: SniSpoofConfig.defaultFakeSni
                parsed.copy(
                    address = "127.0.0.1",
                    port = SniSpoofConfig.RSTA_LOCAL_PORT,
                    tls = parsed.tls.copy(
                        sni = serverName,
                        verifyPeerCertByName = parsed.tls.verifyPeerCertByName?.takeIf { it.isNotBlank() } ?: serverName,
                        allowInsecure = true,
                    ),
                )
            } else {
                parsed
            }
            XrayJsonBuilder.build(
                target,
                options = options,
                forSpeedtest = forSpeedtest,
            )
        }
        is ProfileSource.RawJson -> XrayJsonBuilder.normalizeRawJson(
            src.json,
            forSpeedtest = forSpeedtest,
            geoAssetsAvailable = options.geoAssetsAvailable,
        )
        is ProfileSource.Sealed -> {
            val unsealed = resolveUnsealed()
            if (unsealed != null && unsealed.source !is ProfileSource.Sealed) {
                unsealed.toXrayConfigJson(options, forSpeedtest)
            } else {
                configJsonFromPayload(
                    dev.valid7996.narcicgeteway.crypto.ZsxCrypto.open(Base64.decode(src.zsxBase64), password = null),
                    options,
                    forSpeedtest,
                )
            }
        }

        is ProfileSource.Psiphon -> throw IllegalStateException("Psiphon profiles do not build Xray config")
        is ProfileSource.DnsTunnel -> throw IllegalStateException("DNS-tunnel profiles do not build Xray config")
        is ProfileSource.MasterDns -> throw IllegalStateException("MasterDNS profiles do not build Xray config")
        is ProfileSource.WhiteDns -> throw IllegalStateException("WhiteDNS profiles do not build Xray config")
        is ProfileSource.MhrvRelay -> throw IllegalStateException("MHRV relay profiles do not build Xray config")
        is ProfileSource.OpenConnect -> {
            val host = src.settings.serverUrl().removePrefix("https://").substringBefore('/').substringBefore(':')
            val frag = kotlinx.serialization.json.buildJsonObject {
                put("type", "openconnect")
                put("tag", "proxy")
                put("server", host)
                put("server_port", src.settings.serverPort())
                if (src.settings.username.isNotBlank()) put("username", src.settings.username)
                if (src.settings.password.isNotBlank()) put("password", src.settings.password)
                if (src.settings.authgroup.isNotBlank()) put("authgroup", src.settings.authgroup)
                if (src.settings.disableDtls) put("disable_dtls", true)
            }.toString()
            XrayJsonBuilder.buildSingBox(
                fragment = frag,
                carrier = null,
                options = options,
                forSpeedtest = forSpeedtest,
            )
        }
        is ProfileSource.Aether -> {
            val endpoint = src.settings.endpointText() ?: "engage.cloudflareclient.com:2408"
            val host = endpoint.substringBeforeLast(':').removeSurrounding("[", "]")
            val port = endpoint.substringAfterLast(':').toIntOrNull() ?: 2408
            val frag = kotlinx.serialization.json.buildJsonObject {
                put("type", "wireguard")
                put("tag", "proxy")
                put("server", host)
                put("server_port", port)
                putJsonArray("local_address") {
                    add("172.16.0.2/32")
                    add("2606:4700:110:8f86:31df:ec01:b241:1dc5/128")
                }
                put("peer_public_key", "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=")
                put("private_key", "aGVsY29tZXRveHJheWNvcmV3aXJlZ3VhcmRzZWNyZXQ=")
            }.toString()
            XrayJsonBuilder.buildSingBox(
                fragment = frag,
                carrier = null,
                options = options,
                forSpeedtest = forSpeedtest,
            )
        }
        is ProfileSource.Ikev2 -> throw IllegalStateException("IKEv2 profiles do not build Xray config")
        is ProfileSource.Sstp -> throw IllegalStateException("SSTP profiles do not build Xray config")
        is ProfileSource.Narcissus -> throw IllegalStateException("Firefox VPN profiles do not build Xray config")
        is ProfileSource.Urnetwork -> throw IllegalStateException("URnetwork profiles do not build Xray config")
        is ProfileSource.Windscribe -> throw IllegalStateException("Windscribe profiles require active account session preparation")
        is ProfileSource.Geph -> throw IllegalStateException("Geph profiles do not build Xray config")
        is ProfileSource.Lantern -> throw IllegalStateException("Lantern profiles do not build Xray config")
        is ProfileSource.Warp -> throw IllegalStateException("Cloudflare WARP profiles do not build Xray config")
        is ProfileSource.Outline -> dev.valid7996.narcicgeteway.domain.outline.OutlineRuntime.buildXrayConfigJson(
            outline = src.settings,
            options = options,
            forSpeedtest = forSpeedtest,
        )
        is ProfileSource.Proton -> dev.valid7996.narcicgeteway.domain.proton.ProtonRuntime.buildWireGuardXrayJson(
            proton = src.settings,
            endpointHost = src.settings.entryIp,
            endpointPort = src.settings.wgPort,
            options = options,
            forSpeedtest = forSpeedtest,
        )
        is ProfileSource.Argo -> {
            val action = dev.valid7996.narcicgeteway.domain.argo.ArgoRuntime.prepareXrayConfigAction
            if (action != null) {
                kotlinx.coroutines.runBlocking { action(src.settings, options, emptyList()) }
            } else {
                dev.valid7996.narcicgeteway.domain.argo.ArgoRuntime.buildXrayConfigJson(
                    profile = src.settings,
                    options = options,
                    forSpeedtest = forSpeedtest,
                )
            }
        }
        is ProfileSource.Tor -> throw IllegalStateException("Tor profiles do not build Xray config")
        is ProfileSource.GoleNarges -> throw IllegalStateException("Daffodil profiles do not build Xray config")
        is ProfileSource.SoftEther -> throw IllegalStateException("SoftEther profiles do not build Xray config")
        is ProfileSource.NarcicTg -> throw IllegalStateException("Narcic TG profiles do not build Xray config")
        is ProfileSource.Veepn -> throw IllegalStateException("VeePN profiles do not build Xray config")
        is ProfileSource.Mitm -> throw IllegalStateException("MITM profiles do not build Xray config")
        is ProfileSource.Ssh -> throw IllegalStateException("SSH profiles do not build Xray config")

        is ProfileSource.ProxyChain ->
            throw IllegalStateException("Proxy-chain profiles are built via ConfigRepository.buildChainConfig")

        is ProfileSource.CrossChain ->
            throw IllegalStateException("Cross-chain profiles are built via ConfigRepository.buildCrossChainConfig")
        is ProfileSource.AutoSelect ->
            throw IllegalStateException("Auto-select profiles are built via ConfigRepository.buildAutoSelectConfig")
        is ProfileSource.SingBox -> XrayJsonBuilder.buildSingBox(
            fragment = src.json,
            carrier = src.carrier,
            options = options,
            forSpeedtest = forSpeedtest,
        )

        is ProfileSource.SingBoxConfig -> if (forSpeedtest) {
            val server = SingBoxJson.probeServer(src.json)
                ?: throw IllegalStateException("The sing-box config has no server to measure")
            XrayJsonBuilder.buildSingBox(server.fragment, server.tag, options, forSpeedtest = true)
        } else {
            throw IllegalStateException("sing-box configs run on the sing-box engine")
        }

        is ProfileSource.SniSpoof -> if (CustomConfig.looksLikeCustomJson(src.settings.link)) {
            val normalized = XrayJsonBuilder.normalizeRawJson(
                src.settings.link,
                forSpeedtest = forSpeedtest,
                geoAssetsAvailable = options.geoAssetsAvailable,
            )
            if (forSpeedtest) {
                XrayJsonBuilder.rewriteToLoopbackSpoof(normalized)
            } else {
                normalized
            }
        } else {
            val parsed = ConfigParser.parse(src.settings.link)
            val target = if (forSpeedtest) {
                val serverName = parsed.tls.sni?.takeIf { it.isNotBlank() && !SniSpoofConfig.isLoopback(it) }
                    ?: parsed.transport.host?.split(",")?.firstOrNull()?.takeIf { it.isNotBlank() && !SniSpoofConfig.isLoopback(it) }
                    ?: if (!SniSpoofConfig.isLoopback(parsed.address)) parsed.address else null
                    ?: src.settings.fakeSni.ifBlank { SniSpoofConfig.defaultFakeSni }

                parsed.copy(
                    address = "127.0.0.1",
                    port = SniSpoofConfig.RSTA_LOCAL_PORT,
                    tls = parsed.tls.copy(
                        sni = serverName,
                        verifyPeerCertByName = parsed.tls.verifyPeerCertByName?.takeIf { it.isNotBlank() } ?: serverName,
                        allowInsecure = true,
                    ),
                )
            } else {
                parsed
            }
            XrayJsonBuilder.build(
                target,
                options = options,
                forSpeedtest = forSpeedtest,
            )
        }
    }

    companion object {

        fun engineLabelOf(source: ProfileSource): String = when (val src = source) {
            is ProfileSource.SingBox, is ProfileSource.SingBoxConfig -> ENGINE_SINGBOX
            is ProfileSource.Link -> if (SingBoxLinks.handles(src.link)) ENGINE_SINGBOX else ENGINE_XRAY
            is ProfileSource.Tor -> "Tor"
            is ProfileSource.Psiphon -> "Psiphon"
            is ProfileSource.DnsTunnel -> if (src.settings.isVaydns) "VayDNS" else "DNSTT"
            is ProfileSource.MasterDns -> "MasterDNS"
            is ProfileSource.WhiteDns -> src.settings.engineLabel
            is ProfileSource.Ssh -> "SSH"
            is ProfileSource.OpenConnect -> "OpenConnect"
            is ProfileSource.Ikev2 -> "IKEv2"
            is ProfileSource.SniSpoof -> "Xray · SNI"
            is ProfileSource.Aether -> "Aether"
            is ProfileSource.Sstp -> "SSTP"
            is ProfileSource.Narcissus -> "Firefox VPN"
            is ProfileSource.Urnetwork -> "URnetwork"
            is ProfileSource.Windscribe -> "Windscribe"
            is ProfileSource.Geph -> "Geph"
            is ProfileSource.Lantern -> "Lantern"
            is ProfileSource.Warp -> "Cloudflare WARP"
            is ProfileSource.Outline -> "Outline"
            is ProfileSource.Proton -> "Proton VPN"
            is ProfileSource.Argo -> "Argo VPN"
            is ProfileSource.GoleNarges -> "Daffodil"
            is ProfileSource.SoftEther -> "SoftEther"
            is ProfileSource.NarcicTg -> "Narcic TG"
            is ProfileSource.Veepn -> "VeePN"
            is ProfileSource.Mitm -> "MITM"
            is ProfileSource.MhrvRelay -> "MHRV"
            is ProfileSource.CrossChain -> ENGINE_CHAIN
            is ProfileSource.AutoSelect -> ENGINE_AUTO
            is ProfileSource.Sealed -> sealedEngineLabel(src.zsxBase64)
            is ProfileSource.RawJson, is ProfileSource.ProxyChain -> ENGINE_XRAY
        }

        private val sealedLabels = java.util.concurrent.ConcurrentHashMap<String, String>()

        private fun sealedEngineLabel(zsx: String): String = sealedLabels.getOrPut(zsx) {
            val payload = runCatching {
                dev.valid7996.narcicgeteway.crypto.ZsxCrypto.open(Base64.decode(zsx), password = null)
            }.getOrNull()
            payload?.let { sourceOfPayload(it) }?.takeIf { it !is ProfileSource.Sealed }?.let { engineLabelOf(it) } ?: ENGINE_XRAY
        }

        fun sourceOfPayload(payload: String): ProfileSource? {
            val text = payload.trim()
            if (text.isEmpty()) return null
            if (NrgLink.isNrgLink(text)) {
                return NrgLink.parse(text)?.source?.takeIf { NrgLink.handles(it) && it !is ProfileSource.ProxyChain && it !is ProfileSource.CrossChain }
            }
            if (SniSpoofLink.isSniSpoofLink(text)) {
                return SniSpoofLink.parse(text)?.second?.let { ProfileSource.SniSpoof(it) }
            }
            if (AetherLink.isAetherLink(text)) {
                return AetherLink.parse(text)?.second?.let { ProfileSource.Aether(it) }
            }
            if (text.startsWith("sstp://", ignoreCase = true)) {
                return SstpProfile.fromLink(text)?.second?.let { ProfileSource.Sstp(it) }
            }
            dev.valid7996.narcicgeteway.domain.softether.SoftEtherUri.parse(text)?.second?.let {
                return ProfileSource.SoftEther(it)
            }
            if (text.startsWith(MhrvRelayProfile.SHARE_PREFIX, ignoreCase = true)) {
                return MhrvRelayProfile.fromText(text)?.let { ProfileSource.MhrvRelay(it) }
            }
            when (SingBoxJson.shapeOf(text)) {
                SingBoxJson.Shape.FullConfig -> return ProfileSource.SingBoxConfig(text)
                SingBoxJson.Shape.None -> Unit
                else -> {
                    val server = SingBoxJson.servers(text).firstOrNull() ?: return null
                    return ProfileSource.SingBox(json = server.fragment, carrier = server.tag)
                }
            }
            if (CustomConfig.looksLikeCustomJson(text)) return ProfileSource.RawJson(text)
            return runCatching { fromAnyLink(text, id = "sealed", addedAt = 0).source }.getOrNull()
        }

        fun fromAnyLink(
            link: String,
            id: String,
            addedAt: Long,
            locked: Boolean = false,
            subscriptionId: String = "",
            name: String? = null,
        ): VpnProfile {
            if (SingBoxLinks.handles(link)) {
                val parsed = SingBoxLinks.parse(link)
                val server = SingBoxJson.servers(parsed.fragment).firstOrNull()
                    ?: throw ConfigParseException("Invalid sing-box link")
                return fromSingBox(server, id, addedAt, subscriptionId, name ?: parsed.name, link)
                    .copy(isLocked = locked)
            }
            val parsed = ConfigParser.parse(link)
            val profile = if (parsed.runOnSingBox && SingBoxConvert.canRun(parsed)) {
                val tag = SingBoxConvert.tagOf(parsed)
                VpnProfile(
                    id = id,
                    name = parsed.remark.ifBlank { "${parsed.address}:${parsed.port}" },
                    protocol = parsed.protocol.name,
                    address = parsed.address,
                    port = parsed.port,
                    transportLabel = parsed.transportLabel,
                    source = ProfileSource.SingBox(json = SingBoxConvert.fragment(parsed, tag), carrier = tag, link = link),
                    addedAt = addedAt,
                    isLocked = locked,
                    subscriptionId = subscriptionId,
                )
            } else {
                fromLink(link, id, addedAt, locked, subscriptionId)
            }
            return if (name.isNullOrBlank()) profile else profile.copy(name = name)
        }

        const val ENGINE_XRAY = "Xray"
        const val ENGINE_SINGBOX = "sing-box"
        const val ENGINE_CHAIN = "Chain"
        const val ENGINE_AUTO = "Auto"

        fun fromPsiphon(
            settings: PsiphonProfile,
            id: String,
            addedAt: Long,
            name: String,
        ): VpnProfile = VpnProfile(
            id = id,
            name = name.ifBlank { "Psiphon" },
            protocol = "PSIPHON",
            address = "psiphon",
            port = 0,
            transportLabel = "Psiphon",
            source = ProfileSource.Psiphon(settings),
            addedAt = addedAt,
            countryCode = settings.country.takeIf { it.isNotBlank() }?.uppercase(),
        )

        fun fromLantern(
            settings: LanternProfile,
            id: String,
            addedAt: Long,
            name: String = "",
            subscriptionId: String = "",
        ): VpnProfile = VpnProfile(
            id = id,
            name = name.ifBlank { "Lantern" },
            protocol = "LANTERN",
            address = "lantern",
            port = 0,
            transportLabel = "Lantern",
            source = ProfileSource.Lantern(settings),
            addedAt = addedAt,
            subscriptionId = subscriptionId,
            countryCode = settings.country.takeIf { it.isNotBlank() }?.uppercase(),
        )

        fun fromDnsTunnel(
            settings: DnsTunnelProfile,
            id: String,
            addedAt: Long,
            name: String,
        ): VpnProfile = VpnProfile(
            id = id,
            name = name.ifBlank { if (settings.isVaydns) "VayDNS" else "DNSTT" },
            protocol = settings.engine.uppercase(),
            address = settings.domain,
            port = 0,
            transportLabel = if (settings.isVaydns) "VayDNS" else "DNSTT",
            source = ProfileSource.DnsTunnel(settings),
            addedAt = addedAt,
        )

        fun fromMasterDns(
            settings: MasterDnsProfile,
            id: String,
            addedAt: Long,
            name: String,
        ): VpnProfile = VpnProfile(
            id = id,
            name = name.ifBlank { "MasterDNS" },
            protocol = "MASTERDNS",
            address = settings.domains.split(',', '\n').firstOrNull()?.trim().orEmpty(),
            port = 0,
            transportLabel = "MasterDNS",
            source = ProfileSource.MasterDns(settings),
            addedAt = addedAt,
        )


        fun fromWhiteDns(
            settings: WhiteDnsProfile,
            id: String,
            addedAt: Long,
            name: String,
        ): VpnProfile = VpnProfile(
            id = id,
            name = name.ifBlank { settings.primaryDomain().ifBlank { settings.engineLabel } },
            protocol = "WHITEDNS",
            address = settings.primaryDomain(),
            port = 0,
            transportLabel = settings.engineLabel,
            source = ProfileSource.WhiteDns(settings),
            addedAt = addedAt,
        )

        fun fromMhrvRelay(
            settings: MhrvRelayProfile,
            id: String,
            addedAt: Long,
            name: String,
        ): VpnProfile = VpnProfile(
            id = id,
            name = name.ifBlank { "MHRV Relay" },
            protocol = "MHRV",
            address = settings.googleIp.trim().ifEmpty { MhrvRelayProfile.DEFAULT_GOOGLE_IP },
            port = 443,
            transportLabel = when (settings.mode) {
                MhrvRelayProfile.MODE_FULL -> "Apps Script · Full"
                MhrvRelayProfile.MODE_DIRECT -> "Google fronting"
                else -> "Apps Script"
            },
            source = ProfileSource.MhrvRelay(settings),
            addedAt = addedAt,
        )

        fun fromOpenConnect(
            settings: OpenConnectProfile,
            id: String,
            addedAt: Long,
            name: String,
        ): VpnProfile = VpnProfile(
            id = id,
            name = name.ifBlank { "OpenConnect ${settings.server}" },
            protocol = "OPENCONNECT",
            address = settings.server,

            port = settings.serverPort(),
            transportLabel = settings.protocol.uppercase(),
            source = ProfileSource.OpenConnect(settings),
            addedAt = addedAt,
        )

        fun fromIkev2(
            settings: Ikev2Profile,
            id: String,
            addedAt: Long,
            name: String,
            subscriptionId: String = "",
        ): VpnProfile = VpnProfile(
            id = id,
            name = name.ifBlank { "IKEv2 ${settings.server}" },
            protocol = "IKEV2",
            address = settings.server,
            port = 0,
            transportLabel = "IKEv2",
            source = ProfileSource.Ikev2(settings),
            addedAt = addedAt,
            subscriptionId = subscriptionId,
        )

        fun fromAether(
            settings: AetherProfile,
            id: String,
            addedAt: Long,
            name: String,
            subscriptionId: String = "",
        ): VpnProfile = VpnProfile(
            id = id,
            name = name.ifBlank { "Aether ${settings.server.ifBlank { "scan" }}" },
            protocol = "AETHER",
            address = settings.server,
            port = settings.serverPort,
            transportLabel = settings.protocol.uppercase(),
            source = ProfileSource.Aether(settings),
            addedAt = addedAt,
            subscriptionId = subscriptionId,
        )

        fun fromSstp(
            settings: SstpProfile,
            id: String,
            addedAt: Long,
            name: String,
            subscriptionId: String = "",
        ): VpnProfile = VpnProfile(
            id = id,
            name = name.ifBlank { "SSTP ${settings.serverHost()}:${settings.effectivePort()}" },
            protocol = "SSTP",
            address = settings.serverHost(),
            port = settings.effectivePort(),
            transportLabel = "SSTP",
            source = ProfileSource.Sstp(settings),
            addedAt = addedAt,
            subscriptionId = subscriptionId,
        )

        fun fromNarcissus(
            settings: NarcissusProfile,
            id: String,
            addedAt: Long,
            name: String,
            subscriptionId: String = "",
            countryCode: String? = null,
        ): VpnProfile {
            val iso = (countryCode ?: settings.countryCode).trim().uppercase()
                .takeIf { it.length == 2 && it != "XX" && it != NarcissusProfile.CODE_RECOMMENDED_CODE }
            val transportName = when (settings.transport.lowercase()) {
                NarcissusProfile.TRANSPORT_H3 -> "Firefox · HTTP/3"
                NarcissusProfile.TRANSPORT_H1 -> "Firefox · HTTP/1.1"
                else -> "Firefox · HTTP/2"
            }
            val displayHost = settings.serverHost.ifBlank {
                if (settings.isFastest) "fastest.firefox.vpn" else "p.m1.fastly-masque.net"
            }
            return VpnProfile(
                id = id,
                name = name.ifBlank { settings.countryName.ifBlank { "Firefox VPN" } },
                protocol = "FX-VPN",
                address = displayHost,
                port = settings.serverPort.takeIf { it in 1..65535 } ?: NarcissusProfile.DEFAULT_SERVER_PORT,
                transportLabel = transportName,
                source = ProfileSource.Narcissus(settings),
                addedAt = addedAt,
                subscriptionId = subscriptionId,
                countryCode = iso?.lowercase(),
            )
        }

        fun fromUrnetwork(
            settings: UrnetworkProfile,
            id: String,
            addedAt: Long,
            name: String,
            subscriptionId: String = "",
            countryCode: String? = null,
        ): VpnProfile {
            val iso = (countryCode ?: settings.countryCode).trim().uppercase()
                .takeIf { it.length == 2 }
            return VpnProfile(
                id = id,
                name = name.ifBlank { settings.countryName.ifBlank { "URnetwork" } },
                protocol = "URNW",
                address = "urnetwork",
                port = 0,
                transportLabel = "URnetwork · 30 GB/day",
                source = ProfileSource.Urnetwork(settings),
                addedAt = addedAt,
                subscriptionId = subscriptionId,
                countryCode = iso?.lowercase(),
            )
        }

        fun fromWindscribe(
            settings: WindscribeProfile,
            id: String = dev.valid7996.narcicgeteway.domain.windscribe.WindscribeBuiltInServers.profileIdFor(settings.serverId),
            addedAt: Long,
            name: String = "",
            subscriptionId: String = dev.valid7996.narcicgeteway.domain.windscribe.WindscribeBuiltInServers.SUBSCRIPTION_ID,
            protocol: WindscribeProtocol = dev.valid7996.narcicgeteway.domain.windscribe.WindscribeRuntime.protocol.value,
        ): VpnProfile = dev.valid7996.narcicgeteway.domain.windscribe.WindscribeBuiltInServers.toProfile(
            settings = settings,
            addedAt = addedAt,
            subscriptionId = subscriptionId,
            protocol = protocol,
        ).let { base -> if (id.isNotBlank() && id != base.id) base.copy(id = id) else base }
            .let { base -> if (name.isNotBlank()) base.copy(name = name) else base }

        fun fromGeph(
            settings: GephProfile,
            id: String = dev.valid7996.narcicgeteway.domain.geph.GephBuiltInServers.profileIdFor(settings.countryCode),
            addedAt: Long,
            name: String = "",
            subscriptionId: String = dev.valid7996.narcicgeteway.domain.geph.GephBuiltInServers.SUBSCRIPTION_ID,
        ): VpnProfile {
            val base = if (settings.isAuto) {
                dev.valid7996.narcicgeteway.domain.geph.GephBuiltInServers.toAutoProfile(
                    addedAt = addedAt,
                    subscriptionId = subscriptionId,
                    allowDirect = settings.allowDirect,
                )
            } else {
                val iso = settings.normalizedCountry()
                val label = settings.countryName.ifBlank {
                    dev.valid7996.narcicgeteway.domain.geph.GephBuiltInServers.countryDisplayName(iso)
                }
                VpnProfile(
                    id = id,
                    name = name.ifBlank { "$label · Geph" },
                    protocol = "GEPH",
                    address = "exit-${iso.lowercase()}.geph.io",
                    port = 443,
                    transportLabel = if (settings.cityName.isNotBlank()) "Geph5 · ${settings.cityName}" else "Geph5",
                    source = ProfileSource.Geph(settings.copy(countryCode = iso, countryName = label)),
                    addedAt = addedAt,
                    subscriptionId = subscriptionId,
                    countryCode = iso.lowercase(),
                )
            }
            return base
                .let { if (id.isNotBlank() && id != it.id) it.copy(id = id) else it }
                .let { if (name.isNotBlank()) it.copy(name = name) else it }
        }

        fun fromWarp(
            settings: WarpProfile,
            id: String = dev.valid7996.narcicgeteway.domain.warp.WarpBuiltInServers.profileIdFor(settings.exitCountryCode),
            addedAt: Long,
            name: String = "",
            subscriptionId: String = dev.valid7996.narcicgeteway.domain.warp.WarpBuiltInServers.SUBSCRIPTION_ID,
        ): VpnProfile {
            val clean = settings.validated()
            val base = if (clean.isChainExit && clean.normalizedCountry().isNotEmpty()) {
                dev.valid7996.narcicgeteway.domain.warp.WarpBuiltInServers.toChainProfile(
                    countryCode = clean.normalizedCountry(),
                    settings = clean,
                    addedAt = addedAt,
                    subscriptionId = subscriptionId,
                )
            } else {
                dev.valid7996.narcicgeteway.domain.warp.WarpBuiltInServers.toDirectProfile(
                    settings = clean,
                    addedAt = addedAt,
                    subscriptionId = subscriptionId,
                )
            }
            return base
                .let { if (id.isNotBlank() && id != it.id) it.copy(id = id) else it }
                .let { if (name.isNotBlank()) it.copy(name = name) else it }
        }

        fun fromAutoSelect(subscriptionId: String?, groupName: String, members: Int): VpnProfile = VpnProfile(
            id = AutoSelectIds.of(subscriptionId),
            name = groupName,
            protocol = "AUTO",
            address = "auto",
            port = 0,
            transportLabel = "Auto-select · $members",
            source = ProfileSource.AutoSelect(subscriptionId),
            addedAt = 0,
            subscriptionId = subscriptionId.orEmpty(),
        )

        fun fromSingBox(
            server: SingBoxJson.Server,
            id: String,
            addedAt: Long,
            subscriptionId: String = "",
            name: String? = null,
            link: String? = null,
            countryCode: String? = null,
        ): VpnProfile = VpnProfile(
            id = id,
            name = name?.takeIf { it.isNotBlank() } ?: server.tag,

            protocol = server.type.removeSuffix("-client").uppercase(),
            address = server.address ?: "-",
            port = server.port ?: 0,
            transportLabel = "${server.label} · sing-box",
            source = ProfileSource.SingBox(json = server.fragment, carrier = server.tag, link = link),
            addedAt = addedAt,
            subscriptionId = subscriptionId,
            countryCode = countryCode,
        )

        fun fromSingBoxConfig(
            json: String,
            id: String,
            addedAt: Long,
            name: String? = null,
            subscriptionId: String = "",
        ): VpnProfile {
            val probe = SingBoxJson.probeServer(json)
            return VpnProfile(
                id = id,
                name = name?.takeIf { it.isNotBlank() } ?: probe?.tag ?: "sing-box config",
                protocol = "SING-BOX",
                address = probe?.address ?: "-",
                port = probe?.port ?: 0,
                transportLabel = "sing-box config",
                source = ProfileSource.SingBoxConfig(json),
                addedAt = addedAt,
                subscriptionId = subscriptionId,
            )
        }

        fun fromNarcicTg(
            settings: dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTgProfile,
            id: String,
            addedAt: Long,
            name: String,
            subscriptionId: String = "",
        ): VpnProfile = VpnProfile(
            id = id,
            name = name.ifBlank { "Narcic TG" },
            protocol = "NARCIC-TG",
            address = "127.0.0.1",
            port = if (settings.modeEnum == dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTgMode.Socks5) 10818 else 1443,
            transportLabel = when (settings.modeEnum) {
                dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTgMode.FakeTls -> "MTProto FakeTLS"
                dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTgMode.Padded -> "MTProto dd"
                dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTgMode.Socks5 -> "SOCKS5"
            },
            source = ProfileSource.NarcicTg(settings),
            addedAt = addedAt,
            subscriptionId = subscriptionId,
        )

        fun fromTor(id: String, addedAt: Long, name: String): VpnProfile = VpnProfile(
            id = id,
            name = name.ifBlank { "Tor" },
            protocol = "TOR",
            address = "tor",
            port = 0,
            transportLabel = "Tor",
            source = ProfileSource.Tor,
            addedAt = addedAt,
        )

        /** One entry per Daffodil region; the region is the only per-server setting. */
        fun fromGoleNarges(
            id: String,
            addedAt: Long,
            name: String,
            region: dev.valid7996.narcicgeteway.domain.golenarges.GoleNargesRegion,
            subscriptionId: String = "",
        ): VpnProfile = VpnProfile(
            id = id,
            name = name,
            protocol = "GOLE-NARGES",
            address = "opera-proxy",
            port = 0,
            transportLabel = "Opera proxy",
            source = ProfileSource.GoleNarges(
                dev.valid7996.narcicgeteway.domain.golenarges.GoleNargesProfile(region = region),
            ),
            addedAt = addedAt,
            subscriptionId = subscriptionId,
        )

        fun fromSoftEther(
            settings: dev.valid7996.narcicgeteway.domain.softether.SoftEtherProfile,
            id: String,
            addedAt: Long,
            name: String? = null,
            subscriptionId: String = "",
        ): VpnProfile = VpnProfile(
            id = id,
            name = name?.trim()?.takeIf { it.isNotEmpty() }
                ?: settings.countryLong.trim().takeIf { it.isNotEmpty() }
                ?: settings.displayHost(),
            protocol = "SOFTETHER",
            address = settings.dialHost(),
            port = settings.effectivePort(),
            transportLabel = if (settings.officialRelay) "SoftEther · Official" else "SoftEther · SSL-VPN",
            source = ProfileSource.SoftEther(settings),
            addedAt = addedAt,
            subscriptionId = subscriptionId,
            countryCode = settings.countryCode.trim().takeIf { it.length == 2 }?.lowercase(),
        )

        fun fromProxyChain(
            memberIds: List<String>,
            id: String,
            addedAt: Long,
            name: String,
        ): VpnProfile = VpnProfile(
            id = id,
            name = name.ifBlank { "Proxy chain" },
            protocol = "CHAIN",
            address = "chain",
            port = 0,
            transportLabel = "Proxy chain · ${memberIds.size}",
            source = ProfileSource.ProxyChain(memberIds),
            addedAt = addedAt,
        )

        fun fromCrossChain(
            innerId: String,
            outerId: String,
            id: String,
            addedAt: Long,
            name: String,
            innerName: String = "",
            outerName: String = "",
        ): VpnProfile = VpnProfile(
            id = id,
            name = name.ifBlank {
                if (innerName.isNotBlank() && outerName.isNotBlank()) "$innerName via $outerName"
                else "Cross chain"
            },
            protocol = "CROSSCHAIN",
            address = "cross",
            port = 0,

            transportLabel = if (innerName.isNotBlank() && outerName.isNotBlank()) {
                "$innerName \u2192 $outerName"
            } else "Cross chain",
            source = ProfileSource.CrossChain(innerId = innerId, outerId = outerId),
            addedAt = addedAt,
        )

        fun fromSniSpoof(settings: SniSpoofProfile, id: String, addedAt: Long, name: String): VpnProfile {
            val custom = CustomConfig.looksLikeCustomJson(settings.link)
            val info = if (custom) CustomConfig.inspect(settings.link) else null
            val parsed =
                if (custom) null else runCatching { ConfigParser.parse(settings.link) }.getOrNull()
            return VpnProfile(
                id = id,
                name = name.ifBlank {
                    (info?.remarks ?: parsed?.remark)?.ifBlank { null } ?: "SNI spoof"
                },
                protocol = "SNI-SPOOF",

                address = info?.address ?: parsed?.address ?: "sni-spoof",
                port = info?.port ?: parsed?.port ?: 0,
                transportLabel = "SNI spoof",
                source = ProfileSource.SniSpoof(settings),
                addedAt = addedAt,
            )
        }

        fun fromSsh(settings: SshProfile, id: String, addedAt: Long, name: String): VpnProfile = VpnProfile(
            id = id,
            name = name.ifBlank { "SSH ${settings.host}" },
            protocol = "SSH",
            address = settings.host,
            port = settings.port,
            transportLabel = "SSH",
            source = ProfileSource.Ssh(settings),
            addedAt = addedAt,
        )

        internal fun configJsonFromPayload(
            payload: String,
            options: XrayJsonBuilder.BuildOptions = XrayJsonBuilder.BuildOptions(),
            forSpeedtest: Boolean = false,
        ): String {
            val trimmed = payload.trim()
            return when {
                CustomConfig.looksLikeCustomJson(trimmed) -> {
                    XrayJsonBuilder.normalizeRawJson(
                        trimmed,
                        forSpeedtest = forSpeedtest,
                        geoAssetsAvailable = options.geoAssetsAvailable,
                    )
                }
                SingBoxLinks.handles(trimmed) -> {
                    val parsed = SingBoxLinks.parse(trimmed)
                    XrayJsonBuilder.buildSingBox(parsed.fragment, parsed.name, options = options, forSpeedtest = forSpeedtest)
                }
                else -> {
                    XrayJsonBuilder.build(
                        ConfigParser.parse(trimmed),
                        options = options,
                        forSpeedtest = forSpeedtest,
                    )
                }
            }
        }

        fun fromLink(
            link: String,
            id: String,
            addedAt: Long,
            locked: Boolean = false,
            subscriptionId: String = "",
        ): VpnProfile {
            val parsed = ConfigParser.parse(link)
            return VpnProfile(
                id = id,
                name = parsed.remark.ifBlank { "${parsed.address}:${parsed.port}" },
                protocol = parsed.protocol.name,
                address = parsed.address,
                port = parsed.port,
                transportLabel = parsed.transportLabel,
                source = ProfileSource.Link(link),
                addedAt = addedAt,
                isLocked = locked,
                subscriptionId = subscriptionId,

                countryCode = null,
            )
        }

        fun fromRawJson(
            rawJson: String,
            id: String,
            addedAt: Long,
            fallbackName: String? = null,
            subscriptionId: String = "",
        ): VpnProfile {
            val info = CustomConfig.inspect(rawJson)
            val name = info.remarks
                ?: fallbackName?.takeIf { it.isNotBlank() }
                ?: info.address?.let { a -> info.port?.let { p -> "$a:$p" } ?: a }
                ?: "Custom config"

            return VpnProfile(
                id = id,
                name = name,
                protocol = "CUSTOM",
                address = info.address ?: "-",
                port = info.port ?: 0,
                transportLabel = "Custom config",
                source = ProfileSource.RawJson(rawJson),
                addedAt = addedAt,
                subscriptionId = subscriptionId,
                countryCode = null,
            )
        }
    }
}
