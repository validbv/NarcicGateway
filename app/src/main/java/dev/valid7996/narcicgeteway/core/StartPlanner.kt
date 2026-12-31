package dev.valid7996.narcicgeteway.core

import android.content.Context
import dev.valid7996.narcicgeteway.R
import dev.valid7996.narcicgeteway.NrgSecureApp
import dev.valid7996.narcicgeteway.data.assets.GeoAssetsRepository
import dev.valid7996.narcicgeteway.domain.config.ConfigParser
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.config.Ikev2Profile
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.config.LocalProxy
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.RoutingMigration
import dev.valid7996.narcicgeteway.domain.config.ServerConfig
import dev.valid7996.narcicgeteway.domain.config.UnsupportedTransportException
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.config.XrayJsonBuilder
import dev.valid7996.narcicgeteway.domain.config.autoSelectTuning
import dev.valid7996.narcicgeteway.data.assets.GeoCodeReader
import dev.valid7996.narcicgeteway.domain.config.effectiveLocalProxyPort
import dev.valid7996.narcicgeteway.domain.config.engineRemoteDns
import dev.valid7996.narcicgeteway.domain.config.singBoxDeviceOptions
import dev.valid7996.narcicgeteway.domain.config.toBuildOptions
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import dev.valid7996.narcicgeteway.domain.model.OutboundDomainResolve
import dev.valid7996.narcicgeteway.domain.model.RunMode
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.concurrent.Callable
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

class StartPlanner(context: Context) {
    private val appContext = context.applicationContext
    private val container get() = (appContext as NrgSecureApp).container
    private val configRepository get() = container.configRepository
    private val settingsRepository get() = container.settingsRepository

    sealed interface Plan {
        data class Start(
            val configJson: String,
            val remark: String,
            val kind: String,
            val socksPort: Int,
            val proxyOnly: Boolean,
            val engine: String,
        ) : Plan

        data class Ikev2(val remark: String, val profile: Ikev2Profile) : Plan

        data class NeedsNarcissusAuth(
            val profileId: String,
            val remark: String,
            val reason: String? = null,
        ) : Plan

        data class NeedsUrnetworkAuth(
            val profileId: String,
            val remark: String,
            val reason: String? = null,
        ) : Plan

        data class NeedsTunnelBearAuth(
            val profileId: String,
            val remark: String,
            val reason: String? = null,
        ) : Plan

        data class NeedsWindscribeAuth(
            val profileId: String,
            val remark: String,
            val reason: String? = null,
        ) : Plan

        data class Failure(val message: String) : Plan
    }

    fun planActive(allowProxyOnly: Boolean): Plan = plan(configRepository.activeProfile(), allowProxyOnly)

    fun plan(profile: VpnProfile?, allowProxyOnly: Boolean = true): Plan {
        AutoSelect.clearPrepared()
        if (profile == null) return Plan.Failure(appContext.getString(R.string.select_config_first))
        val exp = profile.expiresAt
        if (profile.isLocked && exp != null && System.currentTimeMillis() >= exp) {
            return Plan.Failure(appContext.getString(R.string.zsx_expired))
        }
        val effective = profile.resolveUnsealed() ?: profile
        effective.ikev2Settings()?.let { return Plan.Ikev2(profile.name, it) }
        effective.narcissusSettings()?.let {
            if (!NarcissusSupport.isBinaryAvailable(appContext)) {
                return Plan.Failure(
                    trRuntime(
                        en = "Firefox VPN core (libnarcissus.so) is not available in this build",
                        fa = "هسته Firefox VPN (libnarcissus.so) در این نسخه موجود نیست",
                        ar = "نواة Firefox VPN (libnarcissus.so) غير متوفرة في هذا الإصدار",
                        es = "El núcleo Firefox VPN (libnarcissus.so) no está disponible en esta compilación",
                        ru = "Ядро Firefox VPN (libnarcissus.so) отсутствует в этой сборке",
                        zh = "此版本未包含 Firefox VPN 内核（libnarcissus.so）",
                    ),
                )
            }
            if (!NarcissusSupport.hasUsableAccount(appContext)) {
                return Plan.NeedsNarcissusAuth(profile.id, profile.name)
            }
        }
        effective.urNetworkSettings()?.let {
            if (!UrnetworkSupport.isBinaryAvailable(appContext)) {
                return Plan.Failure(
                    trRuntime(
                        en = "URnetwork core (liburnetwork.so) is not available in this build",
                        fa = "هسته URnetwork (liburnetwork.so) در این نسخه موجود نیست",
                        ar = "نواة URnetwork (liburnetwork.so) غير متوفرة في هذا الإصدار",
                        es = "El núcleo URnetwork (liburnetwork.so) no está disponible en esta compilación",
                        ru = "Ядро URnetwork (liburnetwork.so) отсутствует в этой сборке",
                        zh = "此版本未包含 URnetwork 内核（liburnetwork.so）",
                    ),
                )
            }
            if (!UrnetworkSupport.hasAccount(appContext)) {
                return Plan.NeedsUrnetworkAuth(profile.id, profile.name)
            }
        }
        if (effective.isTunnelBear &&
            !dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearConfig.hasInlineCredentials(effective) &&
            !dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearRuntime.hasUsableAccount()
        ) {
            return Plan.NeedsTunnelBearAuth(profile.id, profile.name)
        }
        effective.windscribeSettings()?.let { ws ->
            if (!ws.hasInlineWireGuard() &&
                !dev.valid7996.narcicgeteway.domain.windscribe.WindscribeRuntime.hasUsableAccount()
            ) {
                return Plan.NeedsWindscribeAuth(profile.id, profile.name)
            }
        }
        effective.gephSettings()?.let {
            if (!GephSupport.isBinaryAvailable(appContext)) {
                return Plan.Failure(dev.valid7996.narcicgeteway.domain.geph.GephEngineHost.MSG_MISSING_BINARY)
            }
        }
        effective.warpSettings()?.let {
            if (!WarpSupport.isBinaryAvailable(appContext)) {
                return Plan.Failure(dev.valid7996.narcicgeteway.domain.warp.WarpEngineHost.MSG_MISSING_BINARY)
            }
        }
        val carrierChain = carrierChainFor(effective)
        if (carrierChain != null) {
            val carrier = configRepository.profile(carrierChain.carrierProfileId)
            val carrierKind = carrier?.let { engineKindOf(it) }
            if (carrierKind == VpnManager.KIND_AETHER && !AetherSupport.isCoreSupported(appContext)) {
                return Plan.Failure(
                    trRuntime(
                        en = "The Aether core (libaether.so) is not bundled in this build.",
                        fa = "هسته Aether (libaether.so) در این نسخه موجود نیست.",
                        ar = "نواة Aether (libaether.so) غير مضمنة في هذا الإصدار.",
                        es = "El núcleo de Aether (libaether.so) no está incluido en esta compilación.",
                        ru = "Ядро Aether (libaether.so) не входит в эту сборку.",
                        zh = "此版本未内置 Aether（libaether.so）核心。",
                    ),
                )
            }
            if (carrierKind == VpnManager.KIND_NARCISSUS && !NarcissusSupport.isBinaryAvailable(appContext)) {
                return Plan.Failure(
                    trRuntime(
                        en = "The Firefox core (libnarcissus.so) is not bundled in this build.",
                        fa = "هسته فایرفاکس (libnarcissus.so) در این نسخه موجود نیست.",
                        ar = "نواة Firefox (libnarcissus.so) غير مضمنة في هذا الإصدار.",
                        es = "El núcleo de Firefox (libnarcissus.so) no está incluido en esta compilación.",
                        ru = "Ядро Firefox (libnarcissus.so) не входит в эту сборку.",
                        zh = "此版本未内置 Firefox（libnarcissus.so）核心。",
                    ),
                )
            }
        }
        effective.goleNargesSettings()?.let {
            if (!GoleNargesSupport.isBinaryAvailable(appContext)) {
                return Plan.Failure(
                    trRuntime(
                        en = "The Daffodil core (libopera.so) is not bundled in this build.",
                        fa = "هسته دافودیل (libopera.so) در این نسخه موجود نیست.",
                        ar = "نواة Daffodil (libopera.so) غير مضمنة في هذا الإصدار.",
                        es = "El núcleo de Daffodil (libopera.so) no está incluido en esta compilación.",
                        ru = "Ядро Daffodil (libopera.so) не входит в эту сборку.",
                        zh = "此版本未内置 Daffodil（libopera.so）核心。",
                    ),
                )
            }
        }
        effective.mhrvRelaySettings()?.let {
            if (!it.isValid) return Plan.Failure(appContext.getString(R.string.mhrv_missing_creds))
        }
        val kind = if (carrierChain != null) VpnManager.KIND_CROSS_CHAIN else engineKindOf(effective)
        val configJson = try {
            when {
                carrierChain != null -> buildEngineChainWrapper(effective, carrierChain)
                kind == VpnManager.KIND_CROSS_CHAIN -> buildCrossChainWrapper(effective)
                else -> engineConfigOf(effective, resolveServers = kind == VpnManager.KIND_XRAY)
            }
        } catch (e: Exception) {
            return Plan.Failure(messageFor(e))
        }
        val settings = settingsRepository.settings.value

        // Narcic TG is a Telegram-only local gateway: it never creates a
        // TUN, so it always runs proxy-only inside the foreground service,
        // whatever the run mode says.
        val proxyOnly = kind == VpnManager.KIND_NARCIC_TG ||
            (allowProxyOnly && settings.runMode == RunMode.ProxyOnly &&
                (kind == VpnManager.KIND_XRAY || kind in PROXY_ENGINES))
        return Plan.Start(
            configJson = configJson,
            remark = if (profile.isAutoSelect) autoSelectRemark(profile) else profile.name,
            kind = kind,
            socksPort = settings.effectiveLocalProxyPort,
            proxyOnly = proxyOnly,
            engine = profile.engineLabel,
        )
    }

    private fun autoSelectRemark(profile: VpnProfile): String {
        val group = when (profile.autoSelectSettings()?.subscriptionId) {
            null -> appContext.getString(R.string.auto_group_all_short)
            "" -> appContext.getString(R.string.auto_group_manual_short)
            else -> profile.name
        }
        return appContext.getString(R.string.auto_notif_remark, group)
    }

    private fun messageFor(e: Exception): String = when (e) {
        is UnsupportedTransportException -> appContext.getString(R.string.transport_unsupported, e.transport)

        is dev.valid7996.narcicgeteway.crypto.ZsxLegacyException -> appContext.getString(R.string.zsx_legacy)
        is dev.valid7996.narcicgeteway.crypto.ZsxExpiredException -> appContext.getString(R.string.zsx_expired)

        is dev.valid7996.narcicgeteway.data.config.ProxyChainMemberMissingException ->
            appContext.getString(R.string.chain_member_missing, e.missing.joinToString(", "))

        is dev.valid7996.narcicgeteway.data.config.CrossChainUnsupportedException ->
            if (e.reason == dev.valid7996.narcicgeteway.data.config.CrossChainUnsupportedException.CARRIER) {
                appContext.getString(R.string.crosschain_bad_carrier, e.engine)
            } else {
                appContext.getString(R.string.crosschain_bad_dialer, e.engine)
            }

        is dev.valid7996.narcicgeteway.data.config.CrossChainUdpUnsupportedException ->
            appContext.getString(R.string.crosschain_udp_unsupported, e.protocol, e.carrier)
        is dev.valid7996.narcicgeteway.domain.config.UdpHopUnsupportedException ->
            appContext.getString(R.string.chain_udp_hop_unsupported, e.member, e.previous)
        is dev.valid7996.narcicgeteway.domain.config.ServerlessHopException -> appContext.getString(
            when (e.reason) {
                dev.valid7996.narcicgeteway.domain.config.ServerlessHopException.Reason.NotFirst -> R.string.chain_serverless_not_first
                dev.valid7996.narcicgeteway.domain.config.ServerlessHopException.Reason.NoServer -> R.string.chain_serverless_no_server
                dev.valid7996.narcicgeteway.domain.config.ServerlessHopException.Reason.NoDirectOutbound -> R.string.chain_serverless_no_direct
            },
        )
        is dev.valid7996.narcicgeteway.domain.config.AutoSelectNoMembersException ->
            appContext.getString(R.string.auto_no_members)
        is IllegalStateException -> e.message?.takeIf { it.isNotBlank() } ?: appContext.getString(R.string.config_invalid)
        else -> appContext.getString(R.string.config_invalid)
    }

    fun engineKindOf(profile: VpnProfile): String = when {
        profile.isCrossChain -> VpnManager.KIND_CROSS_CHAIN
        profile.psiphonSettings() != null -> VpnManager.KIND_PSIPHON
        profile.dnsTunnelSettings() != null -> VpnManager.KIND_DNS_TUNNEL
        profile.masterDnsSettings() != null -> VpnManager.KIND_MASTERDNS
        profile.whiteDnsSettings() != null -> VpnManager.KIND_WHITEDNS
        profile.mhrvRelaySettings() != null -> VpnManager.KIND_MHRV
        profile.openConnectSettings() != null -> VpnManager.KIND_OPENCONNECT
        profile.aetherSettings() != null -> VpnManager.KIND_AETHER
        profile.ikev2Settings() != null -> VpnManager.KIND_IKEV2
        profile.sstpSettings() != null -> VpnManager.KIND_SSTP
        profile.softEtherSettings() != null -> VpnManager.KIND_SOFTETHER
        profile.narcissusSettings() != null -> VpnManager.KIND_NARCISSUS
        profile.urNetworkSettings() != null -> VpnManager.KIND_URNW
        profile.gephSettings() != null -> VpnManager.KIND_GEPH
        profile.lanternSettings() != null -> VpnManager.KIND_LANTERN
        profile.narcicTgSettings() != null -> VpnManager.KIND_NARCIC_TG
        profile.warpSettings() != null -> VpnManager.KIND_WARP
        profile.goleNargesSettings() != null -> VpnManager.KIND_GOLE_NARGES
        profile.veepnSettings() != null -> VpnManager.KIND_VEEPN
        profile.mitmSettings() != null -> VpnManager.KIND_MITM
        profile.protonSettings() != null -> VpnManager.KIND_PROTON
        profile.argoSettings() != null -> VpnManager.KIND_ARGO
        profile.isTor -> VpnManager.KIND_TOR
        profile.sshSettings() != null -> VpnManager.KIND_SSH
        profile.sniSpoofSettings() != null -> VpnManager.KIND_SNISPOOF
        profile.isSingBoxConfig -> VpnManager.KIND_SINGBOX
        else -> VpnManager.KIND_XRAY
    }

    private fun engineConfigOf(
        profile: VpnProfile,
        carrier: Boolean = false,
        resolveServers: Boolean = false,
    ): String {
        // Narcic TG first, before the SNI-spoof branch below: its gateway
        // profile points at 127.0.0.1, which the spoof heuristic also
        // matches, and that branch builds an Xray config -- which Narcic TG
        // profiles must never do. The serialized NarcicTgProfile is the
        // whole config; plan() marks it KIND_NARCIC_TG + proxyOnly, and
        // NrgVpnService.startNarcicTg runs the gateway with real stages.
        profile.narcicTgSettings()?.let {
            return kotlinx.serialization.json.Json.encodeToString(
                dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTgProfile.serializer(), it,
            )
        }
        profile.sniSpoofSettings()?.let { sniSpoof ->
            val geoReady = GeoAssetsRepository(appContext).allPresent()
            val xray = profile.toXrayConfigJson(
                settingsRepository.settings.value.buildOptions(geoReady, carrier),
            )
            return org.json.JSONObject().apply {
                put("xray", org.json.JSONObject(xray))
                put("sni", org.json.JSONObject().apply {
                    put("fakeSni", sniSpoof.fakeSni)
                    put("cleanIp", sniSpoof.cleanIp)
                    put("noRoot", sniSpoof.noRoot)
                    put("method", sniSpoof.method)
                    put("connectPort", sniSpoof.connectPort)
                })
            }.toString()
        }
        if (profile.isTor) return "tor"
        (profile.source as? dev.valid7996.narcicgeteway.domain.config.ProfileSource.SingBoxConfig)?.let { src ->

            val s = settingsRepository.settings.value
            return dev.valid7996.narcicgeteway.domain.config.SingBoxConfigs.prepareForDevice(
                src.json,
                ipv6 = s.enableIpv6,
                device = s.singBoxDeviceOptions(),
            ).json
        }
        profile.sshSettings()?.let {
            return kotlinx.serialization.json.Json.encodeToString(
                dev.valid7996.narcicgeteway.domain.config.SshProfile.serializer(), it,
            )
        }
        profile.psiphonSettings()?.let { psiphon ->
            val dataDir = java.io.File(appContext.filesDir, "psiphon").apply { mkdirs() }
            return dev.valid7996.narcicgeteway.domain.config.PsiphonConfigBuilder.build(
                profile = psiphon,
                dataDirPath = dataDir.absolutePath,
                socksPort = LocalPorts.PSIPHON_SOCKS,
                httpPort = LocalPorts.PSIPHON_HTTP,
            )
        }
        profile.masterDnsSettings()?.let {
            return kotlinx.serialization.json.Json.encodeToString(
                dev.valid7996.narcicgeteway.domain.config.MasterDnsProfile.serializer(), it,
            )
        }
        profile.whiteDnsSettings()?.let {
            return kotlinx.serialization.json.Json.encodeToString(
                dev.valid7996.narcicgeteway.domain.config.WhiteDnsProfile.serializer(), it,
            )
        }
        profile.mhrvRelaySettings()?.let {
            return kotlinx.serialization.json.Json.encodeToString(
                dev.valid7996.narcicgeteway.domain.config.MhrvRelayProfile.serializer(), it,
            )
        }
        profile.openConnectSettings()?.let {
            return kotlinx.serialization.json.Json.encodeToString(
                dev.valid7996.narcicgeteway.domain.config.OpenConnectProfile.serializer(), it,
            )
        }
        profile.aetherSettings()?.let { aether ->
            val profileJson = kotlinx.serialization.json.Json.encodeToString(
                dev.valid7996.narcicgeteway.domain.config.AetherProfile.serializer(), aether,
            )
            // An engine chain starts this profile as a plain carrier; its routing front belongs
            // to a direct Aether session, not to the chain wrapper.
            if (carrier) return profileJson
            // The routing settings are rules of Xray: with any set, an Xray applies them in front of the core.
            val geoReady = GeoAssetsRepository(appContext).allPresent()
            val options = settingsRepository.settings.value.buildOptions(geoReady)
            if (!dev.valid7996.narcicgeteway.domain.config.AetherFront.needed(options)) return profileJson
            return org.json.JSONObject().apply {
                put("aether", org.json.JSONObject(profileJson))
                put("front", dev.valid7996.narcicgeteway.domain.config.AetherFront.config(aether, options))
            }.toString()
        }
        profile.ikev2Settings()?.let {
            return kotlinx.serialization.json.Json.encodeToString(
                dev.valid7996.narcicgeteway.domain.config.Ikev2Profile.serializer(), it,
            )
        }
        profile.sstpSettings()?.let {
            return kotlinx.serialization.json.Json.encodeToString(
                dev.valid7996.narcicgeteway.domain.config.SstpProfile.serializer(), it,
            )
        }
        profile.softEtherSettings()?.let { se ->
            val effectivePort = dev.valid7996.narcicgeteway.domain.softether.SoftEtherRuntime
                .workingPortFor(se.hostName, se.effectivePort())
            val effectiveUdp = se.udpAcceleration ||
                dev.valid7996.narcicgeteway.domain.softether.SoftEtherRuntime.udpAcceleration.value
            return kotlinx.serialization.json.Json.encodeToString(
                dev.valid7996.narcicgeteway.domain.softether.SoftEtherProfile.serializer(),
                se.copy(sslPort = effectivePort, udpAcceleration = effectiveUdp),
            )
        }
        profile.narcissusSettings()?.let {
            return kotlinx.serialization.json.Json.encodeToString(
                dev.valid7996.narcicgeteway.domain.config.NarcissusProfile.serializer(), it,
            )
        }
        profile.urNetworkSettings()?.let {
            val effectiveUrn = it.copy(blockerEnabled = it.blockerEnabled || UrnetworkSupport.blocker(appContext))
            return kotlinx.serialization.json.Json.encodeToString(
                dev.valid7996.narcicgeteway.domain.config.UrnetworkProfile.serializer(), effectiveUrn,
            )
        }
        profile.gephSettings()?.let {
            return kotlinx.serialization.json.Json.encodeToString(
                dev.valid7996.narcicgeteway.domain.config.GephProfile.serializer(), it,
            )
        }
        profile.lanternSettings()?.let {
            // Like Geph, the serialized profile is the whole config: the Radiance
            // core fetches its own server config and keeps its account state in
            // filesDir/lantern, so nothing else belongs in configJson. This also
            // makes Lantern usable as a cross-chain carrier (carrier = true is a
            // no-op here); as an inner engine it is rejected in NrgVpnService.
            return kotlinx.serialization.json.Json.encodeToString(
                dev.valid7996.narcicgeteway.domain.config.LanternProfile.serializer(), it,
            )
        }
        profile.warpSettings()?.let {
            return kotlinx.serialization.json.Json.encodeToString(
                dev.valid7996.narcicgeteway.domain.config.WarpProfile.serializer(), it,
            )
        }
        profile.goleNargesSettings()?.let {
            return kotlinx.serialization.json.Json.encodeToString(
                dev.valid7996.narcicgeteway.domain.golenarges.GoleNargesProfile.serializer(), it,
            )
        }
        profile.veepnSettings()?.let {
            // Region only; guest credentials stay in the encrypted store.
            return kotlinx.serialization.json.Json.encodeToString(
                dev.valid7996.narcicgeteway.domain.veepn.VeepnProfile.serializer(), it,
            )
        }
        profile.mitmSettings()?.let {
            // Marker only; CA and settings stay in the MITM runtime/store.
            return kotlinx.serialization.json.Json.encodeToString(
                dev.valid7996.narcicgeteway.domain.mitm.MitmProfile.serializer(), it,
            )
        }
        profile.dnsTunnelSettings()?.let { dnsTunnel ->
            val s = settingsRepository.settings.value
            var effective = dnsTunnel

            if (s.dnsGlobalResolverEnabled && s.dnsGlobalResolvers.isNotBlank()) {
                effective = effective.copy(resolvers = s.dnsGlobalResolvers)
            }

            val workers = when (s.dnsWorkerMode) {
                "two" -> 2; "three" -> 3; "five" -> 5; else -> 0
            }
            if (workers > 0) {
                effective = effective.copy(
                    resolverMode = dev.valid7996.narcicgeteway.domain.config.DnsTunnelProfile.MODE_ROUND_ROBIN,
                    rrSpreadCount = workers,
                )
            }
            return kotlinx.serialization.json.Json.encodeToString(
                dev.valid7996.narcicgeteway.domain.config.DnsTunnelProfile.serializer(), effective,
            )
        }
        val geoReady = GeoAssetsRepository(appContext).allPresent()
        val settings = settingsRepository.settings.value
        profile.protonSettings()?.let { proton ->
            val options = settings.buildOptions(geoReady, carrier)
            val xray = dev.valid7996.narcicgeteway.domain.proton.ProtonRuntime.buildWireGuardXrayJson(
                proton = proton,
                endpointHost = "127.0.0.1",
                endpointPort = PROTON_RELAY_SENTINEL_PORT,
                options = options,
            )
            val protonJson = kotlinx.serialization.json.Json.encodeToString(
                dev.valid7996.narcicgeteway.domain.proton.ProtonProfile.serializer(), proton,
            )
            return org.json.JSONObject().apply {
                put("proton", org.json.JSONObject(protonJson))
                put("xray", org.json.JSONObject(xray))
            }.toString()
        }
        profile.windscribeSettings()?.let { ws ->
            VpnManager.onStageDetail(
                trRuntime(
                    en = "Getting the Windscribe session, server list and WireGuard key…",
                    fa = "دریافت نشست، فهرست سرورها و کلید WireGuard از Windscribe…",
                    ar = "جارٍ الحصول على جلسة Windscribe وقائمة الخوادم ومفتاح WireGuard…",
                    es = "Obteniendo sesión, servidores y clave WireGuard de Windscribe…",
                    ru = "Получение сессии, серверов и ключа WireGuard Windscribe…",
                    zh = "正在获取 Windscribe 会话、服务器列表和 WireGuard 密钥…",
                ),
            )
            return try {
                kotlinx.coroutines.runBlocking {
                    dev.valid7996.narcicgeteway.domain.windscribe.WindscribeSessionManager.prepareXrayConfig(
                        profile = ws,
                        options = settings.buildOptions(geoReady, carrier),
                        availableServers = {
                            configRepository.profiles.value.mapNotNull { it.windscribeSettings() }
                        },
                        syncServers = { nodes -> configRepository.syncWindscribeServers(nodes) },
                    )
                }
            } catch (e: dev.valid7996.narcicgeteway.domain.windscribe.WindscribeException) {
                throw IllegalStateException(e.message, e)
            }
        }
        profile.argoSettings()?.let { argo ->
            VpnManager.onStageDetail(
                trRuntime(
                    en = "Preparing the Argo config and fallback servers…",
                    fa = "آماده‌سازی پیکربندی Argo و سرورهای جایگزین…",
                    ar = "جارٍ تجهيز إعدادات Argo والخوادم الاحتياطية…",
                    es = "Preparando la configuración Argo y servidores alternativos…",
                    ru = "Подготовка конфигурации Argo и запасных серверов…",
                    zh = "正在准备 Argo 配置和备用服务器…",
                ),
            )
            val options = settings.buildOptions(geoReady, carrier, profile)
            val fallback = if (carrier) {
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
            val prep = dev.valid7996.narcicgeteway.domain.argo.ArgoRuntime.prepareXrayConfigAction
            return if (prep != null) {
                kotlinx.coroutines.runBlocking { prep(argo, options, fallback) }
            } else {
                dev.valid7996.narcicgeteway.domain.argo.ArgoRuntime.buildXrayConfigJson(argo, options = options)
            }
        }
        if (profile.isAutoSelect) {
            VpnManager.onStageDetail(
                trRuntime(
                    en = "Building the auto-select config over its servers…",
                    fa = "ساخت پیکربندی انتخاب خودکار روی سرورهایش…",
                    ar = "جارٍ بناء إعدادات الاختيار التلقائي على خوادمه…",
                    es = "Creando la configuración automática sobre sus servidores…",
                    ru = "Сборка конфигурации автовыбора по его серверам…",
                    zh = "正在基于其服务器构建自动选择配置…",
                ),
            )
            val build = configRepository.buildAutoSelectConfig(
                profile,
                settings.buildOptions(geoReady, carrier),
                settings.autoSelectTuning(),
            )
            AutoSelect.prepare(profile.id, build.memberProfiles)
            return build.json
        }
        if (resolveServers) {
            VpnManager.onStageDetail(
                trRuntime(
                    en = "Resolving the server address and building the Xray config…",
                    fa = "حل نشانی سرور و ساخت پیکربندی Xray…",
                    ar = "جارٍ حل عنوان الخادم وبناء إعدادات Xray…",
                    es = "Resolviendo la dirección y creando la configuración Xray…",
                    ru = "Разрешение адреса сервера и сборка конфигурации Xray…",
                    zh = "正在解析服务器地址并构建 Xray 配置…",
                ),
            )
        }
        val options = settings.buildOptions(geoReady, carrier, if (resolveServers) profile else null)

        return if (profile.proxyChainSettings() != null) {
            configRepository.buildChainConfig(profile, options)
        } else {
            profile.toXrayConfigJson(options)
        }
    }

    private val reserved = mutableSetOf<Int>()

    private fun freePort(preferred: Int): Int = LocalPortPicker.pick(preferred, reserved).also { reserved += it }

    private fun buildCrossChainWrapper(profile: VpnProfile): String {
        val (inner, outer) = configRepository.crossChainMembers(profile)

        return org.json.JSONObject().apply {
            put("innerKind", engineKindOf(inner))
            put("inner", engineConfigOf(inner))
            put("outerKind", engineKindOf(outer))

            put("outer", engineConfigOf(outer, carrier = true))
        }.toString()
    }

    /**
     * Chain selected in the Proton / Windscribe engine panel. The outer hop is the
     * Aether or Firefox profile the user picked; the engine itself is the exit.
     */
    private fun buildEngineChainWrapper(
        profile: VpnProfile,
        chain: dev.valid7996.narcicgeteway.domain.config.CarrierChainSettings,
    ): String {
        val clean = chain.normalized()
        val carrier = clean.carrierProfileId.takeIf { it.isNotBlank() }
            ?.let { configRepository.profile(it) }
            ?: throw IllegalStateException("Select an Aether or Firefox carrier first")
        val carrierKind = engineKindOf(carrier)
        if (carrierKind != VpnManager.KIND_AETHER && carrierKind != VpnManager.KIND_NARCISSUS) {
            throw IllegalStateException("The selected carrier is no longer an Aether or Firefox profile")
        }
        if (!carrier.canCarryChain) {
            throw IllegalStateException("The selected carrier cannot carry another engine")
        }
        return org.json.JSONObject().apply {
            put("innerKind", engineKindOf(profile))
            put("inner", engineConfigOf(profile))
            put("outerKind", carrierKind)
            put("outer", engineConfigOf(carrier, carrier = true))
        }.toString()
    }

    /** The engine-panel chain that applies to this profile, if its toggle is on. */
    private fun carrierChainFor(profile: VpnProfile): dev.valid7996.narcicgeteway.domain.config.CarrierChainSettings? {
        val settings = when {
            profile.protonSettings() != null ->
                dev.valid7996.narcicgeteway.domain.proton.ProtonRuntime.settings.value.chain
            profile.windscribeSettings() != null ->
                dev.valid7996.narcicgeteway.domain.windscribe.WindscribeRuntime.chain.value
            else -> return null
        }
        return settings.normalized().takeIf { it.enabled }
    }

    fun engineFront(enginePort: Int, onion: Boolean = false): String {
        val settings = settingsRepository.settings.value
        return XrayJsonBuilder.buildEngineFront(
            XrayJsonBuilder.EngineFront(enginePort, onion),
            LocalProxy.SOCKS_PORT,
            settings.buildOptions(GeoAssetsRepository(appContext).allPresent()),
            settings.engineRemoteDns(),
        )
    }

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
        } else emptyMap()
        return toBuildOptions(
            geoAssetsAvailable = geoReady,
            geoCodes = if (geoReady) GeoCodeReader.readFor(GeoAssetsRepository(appContext).assetDir, rulesets) else null,
            carrier = carrier,
            ruleOutbounds = ruleOutbounds,
            ruleGroups = ruleGroups,
            resolvedServerHosts = hosts,
            networkType = NetworkKind.current(appContext),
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
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(RESOLVE_BUDGET_MS)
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
        val clean = found.filterNot { dev.valid7996.narcicgeteway.domain.config.DnsGuard.isPoisoned(it.hostAddress.orEmpty()) }
        if (clean.isNotEmpty() || found.isEmpty()) return clean
        dev.valid7996.narcicgeteway.core.LogBus.append(
            "W/DNS: $host resolved to ${found.joinToString { it.hostAddress.orEmpty() }}, a filtering block page; asking DNS over HTTPS instead",
        )
        val real = kotlinx.coroutines.runBlocking { dev.valid7996.narcicgeteway.domain.config.DnsGuard.lookup(host) }
        if (real == null) {
            dev.valid7996.narcicgeteway.core.LogBus.append("W/DNS: no clean address for $host; the core resolves it on its own")
            return emptyList()
        }
        dev.valid7996.narcicgeteway.core.LogBus.append("I/DNS: $host is $real by DNS over HTTPS")
        return listOf(InetAddress.getByName(real))
    }

    private fun orderAddresses(addresses: List<InetAddress>, preferIpv6: Boolean): List<String> {
        val v4 = addresses.filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress }
        if (!preferIpv6) return v4.distinct()
        val v6 = addresses.filterIsInstance<Inet6Address>().mapNotNull { it.hostAddress?.substringBefore('%') }
        return (v6 + v4).distinct()
    }

    companion object {
        private const val RESOLVE_BUDGET_MS = 2_500L
        const val PROTON_RELAY_SENTINEL_PORT = 51829

        val PROXY_ENGINES = setOf(
            VpnManager.KIND_PSIPHON,
            VpnManager.KIND_DNS_TUNNEL,
            VpnManager.KIND_MASTERDNS,
            VpnManager.KIND_WHITEDNS,
            VpnManager.KIND_TOR,
            VpnManager.KIND_SSH,
            VpnManager.KIND_NARCISSUS,
            VpnManager.KIND_URNW,
            VpnManager.KIND_GEPH,
            VpnManager.KIND_LANTERN,
            VpnManager.KIND_WARP,
            VpnManager.KIND_GOLE_NARGES,
            VpnManager.KIND_VEEPN,
            VpnManager.KIND_MITM,
            VpnManager.KIND_NARCIC_TG,
        )
    }
}
