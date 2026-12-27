package dev.valid7996.narcicgeteway.desktop.runtime

import dev.valid7996.narcicgeteway.core.AutoSelect
import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.core.SharedExecutors
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.data.assets.GeoAssets
import dev.valid7996.narcicgeteway.data.assets.GeoCodeReader
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.data.config.CrossChainUnsupportedException
import dev.valid7996.narcicgeteway.data.config.ProxyChainMemberMissingException
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.domain.config.AetherFront
import dev.valid7996.narcicgeteway.domain.config.AetherProfile
import dev.valid7996.narcicgeteway.domain.config.AutoSelectNoMembersException
import dev.valid7996.narcicgeteway.domain.config.DnsGuard
import dev.valid7996.narcicgeteway.domain.config.DnsTunnelProfile
import dev.valid7996.narcicgeteway.domain.config.Ikev2Profile
import dev.valid7996.narcicgeteway.domain.config.LanternProfile
import dev.valid7996.narcicgeteway.domain.config.MasterDnsProfile
import dev.valid7996.narcicgeteway.domain.config.MhrvRelayProfile
import dev.valid7996.narcicgeteway.domain.config.NarcissusProfile
import dev.valid7996.narcicgeteway.domain.config.OpenConnectProfile
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.PsiphonProfile
import dev.valid7996.narcicgeteway.domain.config.RoutingMigration
import dev.valid7996.narcicgeteway.domain.config.ServerConfig
import dev.valid7996.narcicgeteway.domain.config.ServerlessHopException
import dev.valid7996.narcicgeteway.domain.config.SniSpoofProfile
import dev.valid7996.narcicgeteway.domain.config.SshProfile
import dev.valid7996.narcicgeteway.domain.config.SstpProfile
import dev.valid7996.narcicgeteway.domain.config.UdpHopUnsupportedException
import dev.valid7996.narcicgeteway.domain.config.UnsupportedTransportException
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.config.XrayJsonBuilder
import dev.valid7996.narcicgeteway.domain.config.autoSelectTuning
import dev.valid7996.narcicgeteway.domain.config.effectiveLocalProxyPort
import dev.valid7996.narcicgeteway.domain.config.toBuildOptions
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import dev.valid7996.narcicgeteway.domain.model.OutboundDomainResolve
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URLEncoder
import java.util.concurrent.Callable
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

class DesktopPlanner(
    private val configRepository: ConfigRepository,
    private val settingsRepository: DesktopSettingsRepository,
    private val geoAssets: GeoAssets,
    private val narcissusAvailable: () -> Boolean = { true },
    private val narcissusHasAccount: () -> Boolean = { true },
    private val gephAvailable: () -> Boolean = { true },
    private val warpAvailable: () -> Boolean = { true },
    private val goleNargesAvailable: () -> Boolean = { true },
    private val urnetworkAvailable: () -> Boolean = { true },
    private val urnetworkHasAccount: () -> Boolean = { true },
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
        data class SoftEtherNative(
            val remark: String,
            val profile: dev.valid7996.narcicgeteway.domain.softether.SoftEtherProfile,
        ) : Plan
        data class Tor(val remark: String, val settings: AppSettings, val socksPort: Int) : Plan
        data class Psiphon(val remark: String, val profile: PsiphonProfile, val socksPort: Int, val httpPort: Int) : Plan
        // Lantern's novpn inbound is mixed SOCKS/HTTP, so a single port serves both.
        data class Lantern(val remark: String, val profile: LanternProfile, val socksPort: Int) : Plan
        data class Ssh(val remark: String, val profile: SshProfile, val socksPort: Int) : Plan
        data class DnsTunnel(val remark: String, val profile: DnsTunnelProfile, val socksPort: Int) : Plan
        data class MasterDns(val remark: String, val profile: MasterDnsProfile, val socksPort: Int) : Plan
        data class WhiteDns(
            val remark: String,
            val profile: dev.valid7996.narcicgeteway.domain.config.WhiteDnsProfile,
            val socksPort: Int,
        ) : Plan
        data class Aether(val remark: String, val profile: AetherProfile, val frontConfigJson: String?, val socksPort: Int) : Plan
        data class Narcissus(val remark: String, val profile: NarcissusProfile, val socksPort: Int) : Plan
        data class Geph(val remark: String, val profile: dev.valid7996.narcicgeteway.domain.config.GephProfile, val socksPort: Int) : Plan
        data class Warp(val remark: String, val profile: dev.valid7996.narcicgeteway.domain.config.WarpProfile, val socksPort: Int) : Plan
        data class GoleNarges(
            val remark: String,
            val profile: dev.valid7996.narcicgeteway.domain.golenarges.GoleNargesProfile,
            val socksPort: Int,
            val httpPort: Int,
        ) : Plan
        data class Proton(
            val remark: String,
            val profile: dev.valid7996.narcicgeteway.domain.proton.ProtonProfile,
            val xrayTemplateJson: String,
            val socksPort: Int,
            val httpPort: Int,
        ) : Plan
        data class Argo(
            val remark: String,
            val profile: dev.valid7996.narcicgeteway.domain.argo.ArgoProfile,
            val options: dev.valid7996.narcicgeteway.domain.config.XrayJsonBuilder.BuildOptions,
            val fallbackProfiles: List<dev.valid7996.narcicgeteway.domain.argo.ArgoProfile>,
            val socksPort: Int,
            val httpPort: Int,
        ) : Plan
        data class Urnetwork(
            val remark: String,
            val profile: dev.valid7996.narcicgeteway.domain.config.UrnetworkProfile,
            val socksPort: Int,
        ) : Plan
        data class NeedsUrnetworkAuth(val profileId: String, val remark: String, val reason: String? = null) : Plan
        data class NeedsNarcissusAuth(val profileId: String, val remark: String, val reason: String? = null) : Plan
        data class NeedsTunnelBearAuth(val profileId: String, val remark: String, val reason: String? = null) : Plan
        data class NeedsWindscribeAuth(val profileId: String, val remark: String, val reason: String? = null) : Plan
        data class SniSpoof(
            val remark: String,
            val profile: SniSpoofProfile,
            val xrayConfigJson: String,
            val socksPort: Int,
            val httpPort: Int,
        ) : Plan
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
            // A DNS engine talks to its resolvers directly; it has no upstream-proxy option, so
            // putting it in a chain would silently send its resolver traffic outside the carrier.
            // Refuse instead of leaking.
            // Lantern is the same as an inner engine: Radiance has no supported
            // upstream-proxy option, so it cannot dial through a carrier yet.
            // As the outer carrier it is fine: its SOCKS port feeds the inner engine.
            if (innerProfile.isLantern) return lanternInChainFailure()
            for (member in listOf(innerProfile, outerProfile)) {
                val resolved = member.resolveUnsealed() ?: member
                resolved.masterDnsSettings()?.let { return dnsInChainFailure("MasterDNS") }
                resolved.whiteDnsSettings()?.let { return dnsInChainFailure(it.engineLabel) }
            }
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
        // Like Psiphon, Lantern binds the user's local proxy port directly
        // (no bridge in front), so the plan carries socksPort as the
        // preferred port; LocalPorts.LANTERN_SOCKS is the fixed Android port.
        // When Lantern is a cross-chain carrier this is socksPort + 10, as
        // planEffective was called for the outer member.
        profile.lanternSettings()?.let { return Plan.Lantern(displayName, it, socksPort) }
        if (profile.isTor) return Plan.Tor(displayName, settings, socksPort)

        profile.masterDnsSettings()?.let { master ->
            if (isCarrier) return dnsInChainFailure("MasterDNS")
            if (!master.isValid) return Plan.Failure("MasterDNS needs domains and an encryption key")
            return Plan.MasterDns(displayName, master, socksPort)
        }
        profile.dnsTunnelSettings()?.let { raw ->
            val effective = applyGlobalDnsTunnelSettings(raw, settings)
            return Plan.DnsTunnel(displayName, effective, socksPort)
        }
        profile.whiteDnsSettings()?.let { white ->
            if (isCarrier) return dnsInChainFailure(white.engineLabel)
            val normalized = white.normalized()
            if (!normalized.isValid) {
                return Plan.Failure(
                    if (normalized.isSoar) {
                        "Soar needs one ASCII tunnel domain (max 45 characters) and a base64 32-byte server public key"
                    } else {
                        "${normalized.engineLabel} needs domains and an encryption key"
                    },
                )
            }
            return Plan.WhiteDns(displayName, normalized, socksPort)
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

        profile.narcissusSettings()?.let { narcissus ->
            if (!isCarrier && !narcissusAvailable()) {
                return Plan.Failure(
                    trRuntime(
                        "Firefox VPN core (narcissus) is not available in this desktop build",
                        "هسته Firefox VPN (narcissus) در این نسخه دسکتاپ موجود نیست",
                        "نواة Firefox VPN (narcissus) غير متوفرة في هذا الإصدار المكتبي",
                        "El núcleo de Firefox VPN (narcissus) no está disponible en escritorio",
                        "Ядро Firefox VPN (narcissus) недоступно в этой сборке для ПК",
                        "此桌面版不包含 Firefox VPN (narcissus) 核心",
                    ),
                )
            }
            if (!isCarrier && !narcissusHasAccount()) {
                return Plan.NeedsNarcissusAuth(profile.id, displayName)
            }
            return Plan.Narcissus(displayName, narcissus, socksPort)
        }

        profile.urNetworkSettings()?.let { urnetwork ->
            if (!urnetworkAvailable()) {
                return Plan.Failure(
                    dev.valid7996.narcicgeteway.desktop.engines.UrnetworkDriver.MSG_MISSING_BINARY,
                )
            }
            if (!urnetworkHasAccount()) {
                return Plan.NeedsUrnetworkAuth(profile.id, displayName)
            }
            return Plan.Urnetwork(displayName, urnetwork, socksPort)
        }

        profile.gephSettings()?.let { geph ->
            if (!isCarrier && !gephAvailable()) {
                return Plan.Failure(dev.valid7996.narcicgeteway.domain.geph.GephEngineHost.MSG_MISSING_BINARY)
            }
            return Plan.Geph(displayName, geph, socksPort)
        }

        profile.warpSettings()?.let { warp ->
            if (!isCarrier && !warpAvailable()) {
                return Plan.Failure(dev.valid7996.narcicgeteway.domain.warp.WarpEngineHost.MSG_MISSING_BINARY)
            }
            return Plan.Warp(displayName, warp, socksPort)
        }

        if (!isCarrier && profile.isTunnelBear &&
            !dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearConfig.hasInlineCredentials(profile) &&
            !dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearRuntime.hasUsableAccount()
        ) {
            return Plan.NeedsTunnelBearAuth(profile.id, displayName)
        }

        profile.windscribeSettings()?.let { ws ->
            if (!isCarrier &&
                !ws.hasInlineWireGuard() &&
                !dev.valid7996.narcicgeteway.domain.windscribe.WindscribeRuntime.hasUsableAccount()
            ) {
                return Plan.NeedsWindscribeAuth(profile.id, displayName)
            }
            val geoReady = geoAssets.allPresent()
            val options = settings.buildOptions(geoReady, isCarrier, profile)
            val json = runBlocking {
                dev.valid7996.narcicgeteway.domain.windscribe.WindscribeSessionManager.prepareXrayConfig(
                    profile = ws,
                    options = options,
                    availableServers = { configRepository.profiles.value.mapNotNull { it.windscribeSettings() } },
                    syncServers = { nodes -> configRepository.syncWindscribeServers(nodes) },
                )
            }
            return Plan.Xray(displayName, json, socksPort, httpPort, VpnManager.KIND_XRAY)
        }

        profile.goleNargesSettings()?.let { gn ->
            if (!isCarrier && !goleNargesAvailable()) {
                return Plan.Failure(
                    trRuntime(
                        "Daffodil core (Opera free proxy) is not available in this desktop build",
                        "هسته دافودیل (پروکسی رایگان اپرا) در این نسخه دسکتاپ موجود نیست",
                        "نواة Daffodil (بروكسي Opera المجاني) غير متوفرة في هذا الإصدار المكتبي",
                        "El núcleo de Daffodil (proxy gratuito de Opera) no está disponible en escritorio",
                        "Ядро Daffodil (бесплатный прокси Opera) недоступно в этой сборке для ПК",
                        "此桌面版不包含 Daffodil（Opera 免费代理）核心",
                    ),
                )
            }
            return Plan.GoleNarges(displayName, gn, socksPort, httpPort)
        }

        profile.softEtherSettings()?.let { se ->
            val ovpnText = dev.valid7996.narcicgeteway.domain.softether.SoftEtherRuntime.ovpnTextFor(se.hostName)
            if (ovpnText == null) {
                // Direct softether:// profile with no OpenVPN clone config:
                // optional native client on Windows/Linux; macOS cannot host
                // the TAP adapter, so point at OpenVPN/L2TP on the same server.
                return if (HostOs.current == HostOs.MACOS) {
                    Plan.Failure(
                        dev.valid7996.narcicgeteway.desktop.engines.SoftEtherNativeDriver
                            .macFallbackMessage(se),
                    )
                } else {
                    Plan.SoftEtherNative(displayName, se)
                }
            }
            val singBoxJson = runCatching {
                dev.valid7996.narcicgeteway.domain.config.OvpnConfig.toSingBoxFragment(
                    text = ovpnText,
                    name = displayName,
                )
            }.getOrElse { err ->
                return Plan.Failure("VPN Gate config error: ${err.message ?: err.javaClass.simpleName}")
            }
            return Plan.SingBox(displayName, singBoxJson, socksPort, httpPort, VpnManager.KIND_SOFTETHER)
        }

        (profile.source as? ProfileSource.SingBoxConfig)?.let { src ->
            return Plan.SingBox(displayName, src.json, socksPort, httpPort, VpnManager.KIND_SINGBOX)
        }

        val geoReady = geoAssets.allPresent()
        profile.protonSettings()?.let { proton ->
            val options = settings.buildOptions(geoReady, isCarrier, profile)
            val xrayTemplate = dev.valid7996.narcicgeteway.domain.proton.ProtonRuntime.buildWireGuardXrayJson(
                proton = proton,
                endpointHost = "127.0.0.1",
                endpointPort = PROTON_RELAY_SENTINEL_PORT,
                options = options,
            )
            return Plan.Proton(displayName, proton, xrayTemplate, socksPort, httpPort)
        }
        profile.argoSettings()?.let { argo ->
            val options = settings.buildOptions(geoReady, isCarrier, profile)
            val fallback = if (isCarrier) {
                emptyList()
            } else {
                configRepository.profiles.value
                    .filter { it.isArgo }
                    .sortedWith(
                        compareByDescending<VpnProfile> { (it.lastPingMs ?: -1) > 0 }
                            .thenBy { val p = it.lastPingMs ?: -1; if (p > 0) p else Int.MAX_VALUE }
                            .thenByDescending { (it.argoSettings()?.v0 ?: 0L) > 0L },
                    )
                    .mapNotNull { it.argoSettings() }
            }
            return Plan.Argo(displayName, argo, options, fallback, socksPort, httpPort)
        }
        profile.sniSpoofSettings()?.let { sni ->
            val options = settings.buildOptions(geoReady, isCarrier, profile)
            val xrayConfigJson = profile.toXrayConfigJson(options, forSpeedtest = false)
            return Plan.SniSpoof(displayName, sni, xrayConfigJson, socksPort, httpPort)
        }
        if (profile.isAutoSelect) {
            val build = configRepository.buildAutoSelectConfig(
                profile,
                settings.buildOptions(geoReady, isCarrier),
                settings.autoSelectTuning(),
            )
            AutoSelect.prepare(profile.id, build.memberProfiles)
            return Plan.Xray("Auto · ${profile.name}", build.json, socksPort, httpPort, VpnManager.KIND_XRAY)
        }

        val options = settings.buildOptions(geoReady, isCarrier, profile)
        val configJson = if (profile.proxyChainSettings() != null) {
            configRepository.buildChainConfig(profile, options)
        } else {
            profile.toXrayConfigJson(options)
        }
        return Plan.Xray(displayName, configJson, socksPort, httpPort, VpnManager.KIND_XRAY)
    }

    private fun lanternInChainFailure(): Plan.Failure = Plan.Failure(
        trRuntime(
            "Lantern cannot be the inner engine of a cross-chain yet: it has no upstream-proxy option, so its traffic would bypass the carrier. Use Lantern as the carrier (outer) instead.",
            "Lantern هنوز نمی‌تواند موتور داخلی زنجیرهٔ متقاطع باشد: گزینهٔ پروکسی بالادستی ندارد و ترافیکش از حامل رد نمی‌شود. به‌جایش Lantern را حامل (لایهٔ بیرونی) بگذارید.",
            "لا يمكن أن يكون Lantern المحرك الداخلي في سلسلة متقاطعة بعد: ليس لديه خيار بروكسي علوي، لذا ستتجاوز حركته الحامل. استخدم Lantern حاملاً (خارجياً) بدلاً من ذلك.",
            "Lantern aún no puede ser el motor interno de una cadena cruzada: no tiene opción de proxy ascendente, así que su tráfico evitaría el portador. Usa Lantern como portador (externo).",
            "Lantern пока не может быть внутренним движком кросс-цепочки: у него нет опции upstream-прокси, и его трафик пойдёт мимо носителя. Используйте Lantern как носитель (внешний).",
            "Lantern 尚不能作为交叉链的内层引擎：它没有上游代理选项，流量会绕过载体。请改用 Lantern 作为载体（外层）。",
        ),
    )

    private fun dnsInChainFailure(engine: String): Plan.Failure = Plan.Failure(
        trRuntime(
            "$engine cannot be used in a cross-chain on desktop: its resolver traffic cannot go through the carrier",
            "$engine در دسکتاپ داخل زنجیرهٔ متقاطع قابل استفاده نیست: ترافیک ریزالورهایش از حامل رد نمی‌شود",
            "لا يمكن استخدام $engine في سلسلة متقاطعة على المكتب: حركة محللاته لا تمر عبر الحامل",
            "$engine no puede usarse en una cadena cruzada en escritorio: su tráfico de resolutores no pasa por el portador",
            "$engine нельзя использовать в кросс-цепочке на ПК: его трафик к резолверам не идёт через носитель",
            "$engine 在桌面端不能用于交叉链：其解析器流量无法通过载体",
        ),
    )

    private fun AppSettings.buildOptions(
        geoReady: Boolean,
        carrier: Boolean = false,
        resolveFor: VpnProfile? = null,
    ): XrayJsonBuilder.BuildOptions {
        val rulesets = RoutingMigration.effectiveRulesets(this)
        val ruleOutbounds = configRepository.resolveRuleOutbounds(rulesets)
        val ruleGroups = if (carrier) emptyMap() else configRepository.resolveRuleGroups(rulesets, autoSelectExcludedCountries.toSet())
        val hosts = if (resolveFor != null && outboundDomainResolve != OutboundDomainResolve.DoNotResolve) {
            resolveServerHosts(physicalServersOf(resolveFor) + ruleOutbounds.values, preferIpv6)
        } else {
            emptyMap()
        }
        return toBuildOptions(
            geoAssetsAvailable = geoReady,
            geoCodes = if (geoReady) GeoCodeReader.readFor(HostOs.geoDir(), rulesets) else null,
            carrier = carrier,
            ruleOutbounds = ruleOutbounds,
            ruleGroups = ruleGroups,
            resolvedServerHosts = hosts,
            networkType = null,
        ).let { if (carrier) it.copy(lan = null, appendHttpProxy = false) else it }
    }

    private fun physicalServersOf(profile: VpnProfile): List<ServerConfig> {
        val server = when (profile.source) {
            is ProfileSource.ProxyChain -> profile.proxyChainSettings()?.firstOrNull()
                ?.let { configRepository.profile(it) }
                ?.linkServer
            else -> profile.linkServer
        }
        return listOfNotNull(server)
    }

    private fun resolveServerHosts(servers: Collection<ServerConfig>, preferIpv6: Boolean): Map<String, List<String>> {
        val hosts = servers.map { it.address.trim() }
            .filter { it.isNotEmpty() && !XrayJsonBuilder.isIpLiteral(it) }
            .distinct()
        if (hosts.isEmpty()) return emptyMap()
        val pending = LinkedHashMap<String, Future<List<InetAddress>>>(hosts.size)
        return try {
            hosts.forEach { host ->
                pending[host] = SharedExecutors.dnsLookupPool.submit(Callable { guardedLookup(host) })
            }
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(2_500L)
            pending.mapNotNull { (host, future) ->
                val left = (deadline - System.nanoTime()).coerceAtLeast(0)
                val addresses = runCatching { future.get(left, TimeUnit.NANOSECONDS) }.getOrNull()
                    ?: return@mapNotNull null
                orderAddresses(addresses, preferIpv6).takeIf { it.isNotEmpty() }?.let { host to it }
            }.toMap()
        } finally {
            pending.values.forEach { it.cancel(true) }
        }
    }

    private fun guardedLookup(host: String): List<InetAddress> {
        val found = InetAddress.getAllByName(host).toList()
        val clean = found.filterNot { DnsGuard.isPoisoned(it.hostAddress.orEmpty()) }
        if (clean.isNotEmpty() || found.isEmpty()) return clean
        LogBus.append("W/DNS: $host resolved to poisoned address; checking DoH")
        val real = runBlocking { DnsGuard.lookup(host) } ?: return emptyList()
        LogBus.append("I/DNS: $host resolved via DoH -> $real")
        return listOf(InetAddress.getByName(real))
    }

    private fun orderAddresses(addresses: List<InetAddress>, preferIpv6: Boolean): List<String> {
        val v4 = addresses.filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress }
        if (!preferIpv6) return v4.distinct()
        val v6 = addresses.filterIsInstance<Inet6Address>().mapNotNull { it.hostAddress?.substringBefore('%') }
        return (v6 + v4).distinct()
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
        val encodedName = URLEncoder.encode(name, "UTF-8")
        val synth = VpnProfile(
            id = "mhrv-$name",
            name = name,
            protocol = "VLESS",
            address = ip,
            port = 443,
            transportLabel = "ws",
            source = ProfileSource.Link(
                "vless://${mhrv.authKey}@$ip:443?encryption=none&security=tls&sni=$sni&type=ws&path=/#$encodedName",
            ),
            addedAt = 0L,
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

    companion object {
        const val PROTON_RELAY_SENTINEL_PORT = 51829
    }
}
