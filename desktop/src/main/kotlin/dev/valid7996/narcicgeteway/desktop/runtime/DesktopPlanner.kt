package dev.valid7996.narcicgeteway.desktop.runtime

import dev.valid7996.narcicgeteway.core.AutoSelect
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.data.assets.GeoAssets
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.data.config.CrossChainUnsupportedException
import dev.valid7996.narcicgeteway.data.config.ProxyChainMemberMissingException
import dev.valid7996.narcicgeteway.data.settings.SettingsRepository
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.domain.config.AetherFront
import dev.valid7996.narcicgeteway.domain.config.AetherProfile
import dev.valid7996.narcicgeteway.domain.config.AutoSelectNoMembersException
import dev.valid7996.narcicgeteway.domain.config.ConfigParser
import dev.valid7996.narcicgeteway.domain.config.DnsTunnelProfile
import dev.valid7996.narcicgeteway.domain.config.Ikev2Profile
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.config.MasterDnsProfile
import dev.valid7996.narcicgeteway.domain.config.MhrvRelayProfile
import dev.valid7996.narcicgeteway.domain.config.OpenConnectProfile
import dev.valid7996.narcicgeteway.domain.config.PsiphonProfile
import dev.valid7996.narcicgeteway.domain.config.ServerlessHopException
import dev.valid7996.narcicgeteway.domain.config.SingBoxConfigs
import dev.valid7996.narcicgeteway.domain.config.SshProfile
import dev.valid7996.narcicgeteway.domain.config.SstpProfile
import dev.valid7996.narcicgeteway.domain.config.UdpHopUnsupportedException
import dev.valid7996.narcicgeteway.domain.config.UnsupportedTransportException
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.config.XrayJsonBuilder
import dev.valid7996.narcicgeteway.domain.config.autoSelectTuning
import dev.valid7996.narcicgeteway.domain.config.effectiveLocalProxyPort
import dev.valid7996.narcicgeteway.domain.config.toBuildOptions
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import dev.valid7996.narcicgeteway.domain.model.RunMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

class DesktopPlanner(
    private val configRepository: ConfigRepository,
    private val settingsRepository: SettingsRepository,
    private val geoAssets: GeoAssets,
) {
    sealed interface Plan {
        data class Xray(
            val remark: String,
            val configJson: String,
            val socksPort: Int,
            val httpPort: Int,
            val kind: String = VpnManager.KIND_XRAY,
        ) : Plan

        data class SingBox(
            val remark: String,
            val configJson: String,
            val socksPort: Int,
            val httpPort: Int,
            val kind: String = VpnManager.KIND_SINGBOX,
        ) : Plan

        data class Ikev2(val remark: String, val profile: Ikev2Profile) : Plan
        data class Sstp(val remark: String, val profile: SstpProfile) : Plan
        data class Tor(val remark: String, val settings: AppSettings, val socksPort: Int) : Plan
        data class Psiphon(val remark: String, val profile: PsiphonProfile, val socksPort: Int, val httpPort: Int) : Plan
        data class Ssh(val remark: String, val profile: SshProfile, val socksPort: Int) : Plan
        data class DnsTunnel(val remark: String, val profile: DnsTunnelProfile, val socksPort: Int) : Plan
        data class MasterDns(val remark: String, val profile: MasterDnsProfile, val socksPort: Int) : Plan
        data class Aether(val remark: String, val profile: AetherProfile, val frontConfigJson: String?, val socksPort: Int) : Plan
        data class CrossChain(val remark: String, val inner: Plan, val outer: Plan) : Plan
        data class Failure(val message: String) : Plan
    }

    fun plan(profile: VpnProfile?): Plan {
        AutoSelect.clearPrepared()
        if (profile == null) return Plan.Failure("Please select a server configuration first")

        val exp = profile.expiresAt
        if (profile.isLocked && exp != null && System.currentTimeMillis() >= exp) {
            return Plan.Failure("This configuration has expired")
        }

        val effective = profile.resolveUnsealed() ?: profile
        val settings = settingsRepository.settings.value
        val socksPort = settings.effectiveLocalProxyPort
        val httpPort = socksPort + 1

        return try {
            planEffective(effective, profile.name, settings, socksPort, httpPort, isCarrier = false)
        } catch (e: Exception) {
            Plan.Failure(readableError(e))
        }
    }

    private fun planEffective(
        profile: VpnProfile,
        displayName: String,
        settings: AppSettings,
        socksPort: Int,
        httpPort: Int,
        isCarrier: Boolean,
    ): Plan {
        if (profile.isCrossChain) {
            val (innerProfile, outerProfile) = configRepository.crossChainMembers(profile)
            val innerPlan = planEffective(
                innerProfile.resolveUnsealed() ?: innerProfile,
                innerProfile.name,
                settings,
                socksPort,
                httpPort,
                isCarrier = false,
            )
            val outerPlan = planEffective(
                outerProfile.resolveUnsealed() ?: outerProfile,
                outerProfile.name,
                settings,
                socksPort + 10,
                httpPort + 10,
                isCarrier = true,
            )
            return Plan.CrossChain(displayName, innerPlan, outerPlan)
        }

        profile.ikev2Settings()?.let { return Plan.Ikev2(displayName, it) }
        profile.sstpSettings()?.let { return Plan.Sstp(displayName, it) }
        profile.sshSettings()?.let { return Plan.Ssh(displayName, it, socksPort) }
        profile.psiphonSettings()?.let { return Plan.Psiphon(displayName, it, socksPort, httpPort) }
        if (profile.isTor) return Plan.Tor(displayName, settings, socksPort)

        profile.masterDnsSettings()?.let { return Plan.MasterDns(displayName, it, socksPort) }
        profile.dnsTunnelSettings()?.let { raw ->
            val effective = applyGlobalDnsTunnelSettings(raw, settings)
            return Plan.DnsTunnel(displayName, effective, socksPort)
        }
        profile.whiteDnsSettings()?.let {
            return Plan.Failure("WhiteDNS requires Android native engines and is not supported on desktop")
        }

        profile.mhrvRelaySettings()?.let { mhrv ->
            if (!mhrv.isValid) return Plan.Failure("MHRV relay credentials are missing")
            val json = buildMhrvXrayConfig(mhrv, displayName, settings)
            return Plan.Xray(displayName, json, socksPort, httpPort, VpnManager.KIND_MHRV)
        }

        profile.openConnectSettings()?.let { oc ->
            val json = buildOpenConnectSingBoxConfig(oc)
            return Plan.SingBox(displayName, json, socksPort, httpPort, VpnManager.KIND_OPENCONNECT)
        }

        profile.aetherSettings()?.let { aether ->
            val geoReady = geoAssets.allPresent()
            val options = settings.buildOptions(geoReady, isCarrier)
            val frontJson = if (AetherFront.needed(options)) AetherFront.config(aether, options) else null
            return Plan.Aether(displayName, aether, frontJson, socksPort)
        }

        (profile.source as? dev.valid7996.narcicgeteway.domain.config.ProfileSource.SingBoxConfig)?.let { src ->
            return Plan.SingBox(displayName, src.json, socksPort, httpPort, VpnManager.KIND_SINGBOX)
        }

        profile.sniSpoofSettings()?.let {
            return Plan.Failure("Android no-root SNI spoof requires native kernel sockets; use Xray Fragment/ECH on desktop")
        }

        val geoReady = geoAssets.allPresent()
        if (profile.isAutoSelect) {
            val build = configRepository.buildAutoSelectConfig(
                profile,
                settings.buildOptions(geoReady, isCarrier),
                settings.autoSelectTuning(),
            )
            AutoSelect.prepare(profile.id, build.memberProfiles)
            val label = if (profile.isAutoSelect) "Auto · ${profile.name}" else displayName
            return Plan.Xray(label, build.json, socksPort, httpPort, VpnManager.KIND_XRAY)
        }

        val options = settings.buildOptions(geoReady, isCarrier, profile)
        val configJson = if (profile.proxyChainSettings() != null) {
            configRepository.buildChainConfig(profile, options)
        } else {
            profile.toXrayConfigJson(options)
        }
        return Plan.Xray(displayName, configJson, socksPort, httpPort, VpnManager.KIND_XRAY)
    }

    private fun applyGlobalDnsTunnelSettings(dnsTunnel: DnsTunnelProfile, s: AppSettings): DnsTunnelProfile {
        var effective = dnsTunnel
        if (s.dnsGlobalResolverEnabled && s.dnsGlobalResolvers.isNotBlank()) {
            effective = effective.copy(resolvers = s.dnsGlobalResolvers)
        }
        val workers = when (s.dnsWorkerMode) {
            "two" -> 2; "three" -> 3; "five" -> 5; else -> 0
        }
        if (workers > 0) {
            effective = effective.copy(
                resolverMode = DnsTunnelProfile.MODE_ROUND_ROBIN,
                rrSpreadCount = workers,
            )
        }
        return effective
    }

    private fun buildMhrvXrayConfig(
        mhrv: MhrvRelayProfile,
        name: String,
        settings: AppSettings,
    ): String {
        val ip = mhrv.googleIp.trim().ifEmpty { MhrvRelayProfile.DEFAULT_GOOGLE_IP }
        val sni = mhrv.sniList().firstOrNull()?.trim()?.ifEmpty { null }
            ?: mhrv.frontDomain.trim().ifEmpty { MhrvRelayProfile.DEFAULT_FRONT_DOMAIN }
        val synth = VpnProfile(
            id = "mhrv-$name",
            name = name,
            protocol = "VLESS",
            address = ip,
            port = 443,
            transportLabel = "ws",
            source = dev.valid7996.narcicgeteway.domain.config.ProfileSource.Link(
                "vless://${mhrv.password}@$ip:443?encryption=none&security=tls&sni=$sni&type=ws&path=/#${java.net.URLEncoder.encode(name, "UTF-8")}",
            ),
        )
        return synth.toXrayConfigJson(settings.buildOptions(geoAssets.allPresent(), false, synth))
    }

    internal fun buildOpenConnectSingBoxConfig(oc: OpenConnectProfile): String {
        val host = oc.server.removePrefix("https://").removePrefix("http://").substringBefore('/').substringBefore(':')
        return buildJsonObject {
            putJsonArray("outbounds") {
                addJsonObject {
                    put("type", "openconnect")
                    put("tag", "proxy")
                    put("server", host)
                    put("server_port", oc.serverPort())
                    if (oc.username.isNotBlank()) put("username", oc.username)
                    if (oc.password.isNotBlank()) put("password", oc.password)
                    if (oc.authgroup.isNotBlank()) put("authgroup", oc.authgroup)
                    if (oc.disableDtls) put("disable_dtls", true)
                }
            }
        }.toString()
    }

    private fun readableError(e: Exception): String = when (e) {
        is UnsupportedTransportException -> "Transport '${e.transport}' is not supported"
        is ProxyChainMemberMissingException -> "Missing chain member(s): ${e.missing.joinToString(", ")}"
        is CrossChainUnsupportedException -> "Cross-chain error with ${e.engine}"
        is UdpHopUnsupportedException -> "UDP hop unsupported between ${e.member} and ${e.previous}"
        is ServerlessHopException -> e.message ?: "Invalid serverless hop"
        is AutoSelectNoMembersException -> "No eligible servers in Auto-Select group"
        else -> e.message ?: "Invalid configuration"
    }
}
