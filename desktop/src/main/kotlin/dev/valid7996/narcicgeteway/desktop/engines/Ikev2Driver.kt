package dev.valid7996.narcicgeteway.desktop.engines

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.desktop.sys.SessionTrafficTracker
import dev.valid7996.narcicgeteway.desktop.sys.WindowsNative
import dev.valid7996.narcicgeteway.domain.config.Ikev2Auth
import dev.valid7996.narcicgeteway.domain.config.Ikev2Profile
import dev.valid7996.narcicgeteway.ui.servers.CertImport
import dev.valid7996.narcicgeteway.ui.servers.CertInspector
import java.io.File
import java.net.InetAddress
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.abs

class Ikev2Driver internal constructor(
    private val commandRunner: ProtocolCommandRunner,
    private val sleeper: (Long) -> Unit,
) {
    constructor() : this(::runProtocolCommand, { Thread.sleep(it) })

    companion object {
        const val WIN_CONN_NAME = "NarcicGetway-IKEv2"
        const val MAC_CONN_NAME = WIN_CONN_NAME
        const val LINUX_CONN_NAME = "narcicgeteway-ikev2"

        internal const val IPSEC_POLICY_GCMAES128 = "020000000500000004000000060000000300000004000000"
        internal const val IPSEC_POLICY_GCMAES256 = "020000000600000004000000080000000500000004000000"
        internal const val IPSEC_POLICY_AES256_SHA256 = "020000000400000003000000050000000200000000000000"
        internal const val IPSEC_POLICY_AES128_SHA256 = "020000000200000003000000030000000200000000000000"

        internal const val DEFAULT_WINDOWS_IKEV2_MTU = 1360
    }

    private val logTag = "IKEv2"
    private val trafficTracker = SessionTrafficTracker(listOf(WIN_CONN_NAME, LINUX_CONN_NAME, "ipsec0", "ppp0"))

    fun connect(
        profile: Ikev2Profile,
        workDir: File = HostOs.workDir("ikev2"),
        enableIpv6: Boolean = false,
        mtu: Int = DEFAULT_WINDOWS_IKEV2_MTU,
    ): Result<Unit> {
        if (profile.effectiveAuth == Ikev2Auth.CERTIFICATE) {
            return Result.failure(
                IllegalStateException("Certificate-based IKEv2 authentication requires the OS key store and is not supported automatically"),
            )
        }
        return when (HostOs.current) {
            HostOs.WINDOWS -> connectWindows(profile, workDir, enableIpv6, mtu)
            HostOs.LINUX -> connectLinux(profile, workDir)
            HostOs.MACOS -> connectMacos(profile, workDir)
        }
    }

    fun disconnect(): Boolean = when (HostOs.current) {
        HostOs.WINDOWS -> runCmd(listOf("rasdial", WIN_CONN_NAME, "/DISCONNECT")).also {
            runCatching { WindowsNative.clearIkev2HostsMapping(HostOs.workDir("ikev2")) }
        }
        HostOs.LINUX -> runCmd(listOf("nmcli", "connection", "down", LINUX_CONN_NAME))
        HostOs.MACOS -> disconnectMacos(HostOs.workDir("ikev2"))
    }.also {
        LogBus.append("I/$logTag disconnected")
    }

    fun queryTrafficTotals(): Pair<Long, Long>? = trafficTracker.querySessionTotals()

    fun isConnected(): Boolean = when (HostOs.current) {
        HostOs.WINDOWS -> runCmdOutput(listOf("rasdial"))?.contains(WIN_CONN_NAME, ignoreCase = true) == true
        HostOs.LINUX -> runCmdOutput(listOf("nmcli", "-t", "-f", "NAME", "connection", "show", "--active"))
            ?.lines()?.any { it.trim() == LINUX_CONN_NAME } == true
        HostOs.MACOS -> macStatus() == MacVpnStatus.CONNECTED
    }

    internal enum class MacVpnStatus {
        CONNECTED,
        CONNECTING,
        DISCONNECTED,
        DISCONNECTING,
        MISSING,
        UNKNOWN,
    }

    internal fun parseMacStatus(output: String, exitCode: Int? = 0): MacVpnStatus {
        val first = output.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
        return when {
            first.equals("Connected", ignoreCase = true) -> MacVpnStatus.CONNECTED
            first.equals("Connecting", ignoreCase = true) -> MacVpnStatus.CONNECTING
            first.equals("Disconnected", ignoreCase = true) -> MacVpnStatus.DISCONNECTED
            first.equals("Disconnecting", ignoreCase = true) -> MacVpnStatus.DISCONNECTING
            exitCode != 0 && (
                "no such" in output.lowercase() ||
                    "not found" in output.lowercase() ||
                    "does not exist" in output.lowercase() ||
                    "invalid" in output.lowercase()
                ) -> MacVpnStatus.MISSING
            else -> MacVpnStatus.UNKNOWN
        }
    }

    /** Parses `scutil --nc list` output; returns the status for [serviceName], if present. */
    internal fun parseMacServiceList(output: String, serviceName: String = MAC_CONN_NAME): MacVpnStatus? {
        for (line in output.lineSequence()) {
            if (!line.contains("\"$serviceName\"")) continue
            val status = Regex("""\(([^)]+)\)""").find(line)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            return parseMacStatus(status)
        }
        return null
    }

    internal fun macStatusCommand(serviceName: String = MAC_CONN_NAME): List<String> =
        listOf("scutil", "--nc", "status", serviceName)

    internal fun macStartCommand(serviceName: String = MAC_CONN_NAME): List<String> =
        listOf("scutil", "--nc", "start", serviceName)

    internal fun macStopCommand(serviceName: String = MAC_CONN_NAME): List<String> =
        listOf("scutil", "--nc", "stop", serviceName)

    private fun macStatus(): MacVpnStatus {
        val result = commandRunner(macStatusCommand(), 5_000L, null)
        val parsed = parseMacStatus(result.output, result.exitCode)
        if (parsed != MacVpnStatus.UNKNOWN) return parsed
        // Some macOS versions print nothing useful for a missing service; the list is authoritative.
        val list = commandRunner(listOf("scutil", "--nc", "list"), 5_000L, null)
        return parseMacServiceList(list.output) ?: MacVpnStatus.MISSING
    }

    internal fun resolveCaPem(profile: Ikev2Profile): String? {
        profile.caCertPem.trim().takeIf { it.isNotEmpty() }?.let { raw ->
            return CertInspector.readCaCertPem(raw.toByteArray()) ?: raw
        }
        if (profile.server.contains("surfshark", ignoreCase = true) ||
            profile.effectiveRemoteId.contains("surfshark", ignoreCase = true)
        ) {
            return CertImport.builtInIkev2CaPem?.invoke() ?: Ikev2Profile.SURFSHARK_ROOT_CA_PEM
        }
        return null
    }

    private fun prepareCaFile(profile: Ikev2Profile, workDir: File): File? {
        val pem = resolveCaPem(profile) ?: return null
        workDir.mkdirs()
        return File(workDir, "ikev2-ca.cer").apply { writeText(pem) }
    }

    private fun connectWindows(
        profile: Ikev2Profile,
        workDir: File,
        enableIpv6: Boolean,
        mtu: Int,
    ): Result<Unit> {
        if (profile.effectiveAuth == Ikev2Auth.PSK) {
            return Result.failure(
                IllegalStateException("IKEv2 Pre-Shared Key (PSK) is not supported by the built-in Windows IKEv2 client"),
            )
        }

        val effectiveMtu = minOf(mtu.coerceIn(1200, 1400), DEFAULT_WINDOWS_IKEV2_MTU)
        trafficTracker.captureBaseline()
        runCmd(listOf("rasdial", WIN_CONN_NAME, "/DISCONNECT"))
        WindowsNative.clearIkev2HostsMapping(workDir)

        val caPem = resolveCaPem(profile)
        if (caPem != null) {
            workDir.mkdirs()
            val caFile = File(workDir, "ikev2-ca.cer").apply { writeText(caPem) }
            val trusted = WindowsNative.ensureCaCertTrustedForMachine(caPem, caFile)
            if (!trusted) {
                LogBus.append("W/$logTag CA certificate could not be confirmed in LocalMachine\\Root")
            }
        }

        val pbkPath = WindowsNative.windowsPhonebookFile()
        pbkPath.parentFile?.mkdirs()

        val user = profile.username
        val secret = profile.plainPassword()
        val remoteId = profile.effectiveRemoteId.ifBlank { profile.server }.trim()
        val primaryServer = profile.server.trim()

        val primaryRc = dialWindowsTarget(
            pbkFile = pbkPath,
            serverAddress = primaryServer,
            remoteId = remoteId,
            profile = profile,
            user = user,
            password = secret,
            enableIpv6 = enableIpv6,
        )
        if (primaryRc == 0) {
            onWindowsConnected(effectiveMtu)
            return Result.success(Unit)
        }

        // Windows IKEEXT verifies certificate SAN against PhoneNumber/ServerAddress rather than IDR.
        // If connecting by raw IP fails with 13801 and remoteId is a hostname (e.g. Surfshark), retry with remoteId.
        if (primaryRc == 13801 &&
            remoteId.isNotBlank() &&
            !remoteId.equals(primaryServer, ignoreCase = true) &&
            !isIpAddressLiteral(remoteId)
        ) {
            val dnsHealthy = isHostnameResolvablePublicly(remoteId)
            if (!dnsHealthy && isIpAddressLiteral(primaryServer)) {
                return dialWithTemporaryHostsMapping(
                    pbkFile = pbkPath,
                    ip = primaryServer,
                    hostname = remoteId,
                    profile = profile,
                    user = user,
                    password = secret,
                    enableIpv6 = enableIpv6,
                    mtu = effectiveMtu,
                    workDir = workDir,
                    reasonLog = "DNS lookup for $remoteId is unavailable or poisoned; mapping $remoteId -> $primaryServer temporarily",
                )
            }

            LogBus.append("I/$logTag certificate mismatch on IP ($primaryServer); retrying with hostname $remoteId")
            val hostRc = dialWindowsTarget(
                pbkFile = pbkPath,
                serverAddress = remoteId,
                remoteId = remoteId,
                profile = profile,
                user = user,
                password = secret,
                enableIpv6 = enableIpv6,
            )
            if (hostRc == 0) {
                onWindowsConnected(effectiveMtu)
                return Result.success(Unit)
            }
            if (hostRc == 809 && isIpAddressLiteral(primaryServer)) {
                return dialWithTemporaryHostsMapping(
                    pbkFile = pbkPath,
                    ip = primaryServer,
                    hostname = remoteId,
                    profile = profile,
                    user = user,
                    password = secret,
                    enableIpv6 = enableIpv6,
                    mtu = effectiveMtu,
                    workDir = workDir,
                    reasonLog = "hostname $remoteId failed on UDP 500/4500 (rasdial 809); mapping $remoteId -> $primaryServer temporarily",
                )
            }
            return Result.failure(IllegalStateException(translateWindowsError("IKEv2 failed (rasdial $hostRc)")))
        }

        return Result.failure(IllegalStateException(translateWindowsError("IKEv2 failed (rasdial $primaryRc)")))
    }

    private fun dialWithTemporaryHostsMapping(
        pbkFile: File,
        ip: String,
        hostname: String,
        profile: Ikev2Profile,
        user: String,
        password: String,
        enableIpv6: Boolean,
        mtu: Int,
        workDir: File,
        reasonLog: String,
    ): Result<Unit> {
        LogBus.append("I/$logTag $reasonLog")
        if (!WindowsNative.setIkev2HostsMapping(ip = ip, hostname = hostname, workDir = workDir)) {
            return Result.failure(
                IllegalStateException("Blocked DNS hostname $hostname could not be mapped to $ip (administrator permission required)"),
            )
        }
        val rc = dialWindowsTarget(
            pbkFile = pbkFile,
            serverAddress = hostname,
            remoteId = hostname,
            profile = profile,
            user = user,
            password = password,
            enableIpv6 = enableIpv6,
        )
        return if (rc == 0) {
            onWindowsConnected(mtu)
            Result.success(Unit)
        } else {
            WindowsNative.clearIkev2HostsMapping(workDir)
            Result.failure(IllegalStateException(translateWindowsError("IKEv2 failed (rasdial $rc)")))
        }
    }

    private fun onWindowsConnected(mtu: Int) {
        if (WindowsNative.trySetWindowsInterfaceMtu(WIN_CONN_NAME, mtu)) {
            LogBus.append("I/$logTag set $WIN_CONN_NAME interface MTU=$mtu")
        }
        val dnsOk = WindowsNative.applyIkev2Dns(WIN_CONN_NAME)
        LogBus.append(
            if (dnsOk) {
                "I/$logTag DNS assigned on $WIN_CONN_NAME"
            } else {
                "W/$logTag DNS could not be assigned on $WIN_CONN_NAME; hostnames may not resolve"
            },
        )
        WindowsNative.flushDnsCache()
    }

    internal fun isHostnameResolvablePublicly(host: String): Boolean = runCatching {
        val addrs = InetAddress.getAllByName(host.trim())
        addrs.any { isPublicRoutableAddress(it) }
    }.getOrDefault(false)

    internal fun isPublicRoutableAddress(addr: InetAddress): Boolean {
        if (addr.isAnyLocalAddress || addr.isLoopbackAddress || addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress || addr.isMulticastAddress
        ) {
            return false
        }
        val b = addr.address
        if (b.size == 4) {
            val o0 = b[0].toInt() and 0xFF
            val o1 = b[1].toInt() and 0xFF
            // Exclude RFC6598 CGNAT (100.64.0.0/10) and benchmark/reserved blocks commonly used for DNS sinkholes
            if (o0 == 0 || o0 == 127) return false
            if (o0 == 100 && o1 in 64..127) return false
        }
        return true
    }

    private fun dialWindowsTarget(
        pbkFile: File,
        serverAddress: String,
        remoteId: String,
        profile: Ikev2Profile,
        user: String,
        password: String,
        enableIpv6: Boolean,
    ): Int {
        val proposals = buildList {
            add(ipsecPolicyHex(profile))
            add(IPSEC_POLICY_GCMAES256)
            add(IPSEC_POLICY_AES128_SHA256)
        }.distinct()

        var lastRc = 1
        for ((idx, hexPolicy) in proposals.withIndex()) {
            if (idx > 0) {
                LogBus.append("I/$logTag proposal retry #$idx after rasdial $lastRc")
            }
            WindowsNative.upsertPbkSection(
                pbkFile = pbkFile,
                entryName = WIN_CONN_NAME,
                sectionText = buildWindowsPbkEntry(
                    entryName = WIN_CONN_NAME,
                    serverAddress = serverAddress,
                    remoteId = remoteId,
                    policyHex = hexPolicy,
                    enableIpv6 = enableIpv6,
                ),
            )
            lastRc = WindowsNative.rasDial(
                pbkPath = pbkFile.absolutePath,
                entryName = WIN_CONN_NAME,
                username = user,
                password = password,
            )
            if (lastRc == 0) return 0
            if (lastRc != 13868 && lastRc != 809) return lastRc
        }
        return lastRc
    }

    internal fun translateWindowsError(raw: String): String {
        val code = Regex("\\(rasdial (-?\\d+)\\)|code[=:\\s]+(-?\\d+)").find(raw)
            ?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.toIntOrNull()
        return when (code) {
            809 -> "The server did not answer on UDP 500 and 4500 (blocked by network/ISP or firewall)"
            13801 -> "Windows does not trust the server's IKEv2 CA certificate (13801) — install the Surfshark/server .crt certificate in IKEv2 or VPN settings"
            13868 -> "IPsec policy negotiation mismatch with server (13868)"
            691, 703 -> "The connection requires valid EAP credentials or is not authorized ($code)"
            789 -> "IKEv2 negotiation timed out or cipher rejected (789)"
            else -> raw
        }
    }

    internal fun isIpAddressLiteral(host: String): Boolean {
        val t = host.trim()
        return Regex("^\\d{1,3}(\\.\\d{1,3}){3}$").matches(t) || t.contains(':')
    }

    internal fun ipsecPolicyHex(profile: Ikev2Profile): String {
        val ike = profile.ikeProposal.lowercase()
        val esp = profile.espProposal.lowercase()
        return when {
            "gcm" in ike && "128" in ike -> IPSEC_POLICY_GCMAES128
            "gcm" in ike || "gcm" in esp -> IPSEC_POLICY_GCMAES256
            "aes128" in ike || "aes128" in esp -> IPSEC_POLICY_AES128_SHA256
            else -> IPSEC_POLICY_AES256_SHA256
        }
    }

    internal fun buildWindowsPbkEntry(
        entryName: String = WIN_CONN_NAME,
        serverAddress: String,
        remoteId: String,
        policyHex: String,
        enableIpv6: Boolean = false,
    ): String {
        val guidHex = UUID.randomUUID().toString().replace("-", "").uppercase()
        val uid = abs(UUID.randomUUID().leastSignificantBits % 89999999L) + 10000000L
        val ipv6Flag = if (enableIpv6) 1 else 0
        return """
            [$entryName]
            Encoding=1
            PBVersion=8
            Type=2
            AutoLogon=0
            UseRasCredentials=1
            DialParamsUID=$uid
            Guid=$guidHex
            VpnStrategy=7
            ExcludedProtocols=0
            LcpExtensions=1
            DataEncryption=256
            SwCompression=0
            NegotiateMultilinkAlways=0
            SkipDoubleDialDialog=0
            DialMode=0
            OverridePref=15
            RedialAttempts=3
            RedialSeconds=60
            IdleDisconnectSeconds=0
            RedialOnLinkFailure=1
            CallbackMode=0
            ForceSecureCompartment=0
            DisableIKENameEkuCheck=1
            AuthenticateServer=0
            ShareMsFilePrint=1
            BindMsNetClient=1
            SharedPhoneNumbers=0
            GlobalDeviceSettings=0
            PreviewUserPw=1
            PreviewDomain=1
            PreviewPhoneNumber=0
            ShowDialingProgress=0
            ShowMonitorIconInTaskBar=1
            CustomAuthKey=26
            CustomAuthData=314442431A00000008000000010000000000000000000000
            AuthRestrictions=128
            IpPrioritizeRemote=1
            IpInterfaceMetric=0
            IpHeaderCompression=0
            IpAddress=0.0.0.0
            IpDnsAddress=0.0.0.0
            IpDns2Address=0.0.0.0
            IpWinsAddress=0.0.0.0
            IpWins2Address=0.0.0.0
            IpAssign=1
            IpNameAssign=1
            IpDnsFlags=0
            IpNBTFlags=1
            TcpWindowSize=0
            UseFlags=2
            IpSecFlags=0
            IpDnsSuffix=
            Ipv6Assign=$ipv6Flag
            Ipv6Address=::
            Ipv6PrefixLength=0
            Ipv6PrioritizeRemote=$ipv6Flag
            Ipv6InterfaceMetric=0
            Ipv6NameAssign=$ipv6Flag
            Ipv6DnsAddress=::
            Ipv6Dns2Address=::
            Ipv6Prefix=0000000000000000
            Ipv6InterfaceId=0000000000000000
            DisableClassBasedDefaultRoute=0
            DisableMobility=0
            NetworkOutageTime=1800
            IDI=
            IDR=$remoteId
            ImsConfig=0
            IdiType=0
            IdrType=1
            ProvisionType=0
            PreSharedKey=
            CacheCredentials=1
            NumCustomPolicy=1
            CustomIPSecPolicies=$policyHex
            NumEku=0
            UseMachineRootCert=1
            Disable_IKEv2_Fragmentation=0
            PlumbIKEv2TSAsRoutes=0

            NETCOMPONENTS=
            ms_msclient=1
            ms_server=1

            MEDIA=rastapi
            Port=VPN2-0
            Device=WAN Miniport (IKEv2)

            DEVICE=vpn
            PhoneNumber=$serverAddress
            TryNextAlternateOnFail=1
        """.trimIndent().replace("\n", "\r\n")
    }

    internal fun linuxAddCommand(profile: Ikev2Profile, caFile: File?): List<String> {
        val remoteId = profile.effectiveRemoteId.ifBlank { profile.server }
        val isPsk = profile.effectiveAuth == Ikev2Auth.PSK
        val data = buildList {
            add("address=${profile.server}")
            if (isPsk) {
                add("method=psk")
            } else {
                add("method=eap")
                add("user=${profile.username}")
            }
            if (caFile != null) add("certificate=${caFile.absolutePath}")
            if (remoteId.isNotBlank()) add("remote-identity=$remoteId")
            add("virtual=yes")
            add("encap=no")
            add("ipcomp=no")
        }.joinToString(",")
        return listOf(
            "nmcli", "connection", "add",
            "type", "vpn",
            "con-name", LINUX_CONN_NAME,
            "ifname", "*",
            "vpn-type", "strongswan",
            "--",
            "vpn.data", data,
        )
    }

    private fun connectLinux(profile: Ikev2Profile, workDir: File): Result<Unit> {
        val caFile = prepareCaFile(profile, workDir)
        runCmd(listOf("nmcli", "connection", "delete", LINUX_CONN_NAME))
        val addCmd = linuxAddCommand(profile, caFile)
        if (!runCmd(addCmd)) {
            return Result.failure(IllegalStateException("Failed to create NetworkManager strongSwan profile"))
        }
        val secretFile = File(workDir, "nm-secret").apply {
            val sec = if (profile.effectiveAuth == Ikev2Auth.PSK) profile.plainPsk() else profile.plainPassword()
            writeText("vpn.secrets.password:$sec\n")
            setReadable(false, false)
            setReadable(true, true)
        }
        val upOk = runCmd(listOf("nmcli", "connection", "up", LINUX_CONN_NAME, "passwd-file", secretFile.absolutePath))
        secretFile.delete()
        return if (upOk) Result.success(Unit) else Result.failure(IllegalStateException("NetworkManager failed to bring up strongSwan IKEv2 connection"))
    }

    /**
     * Fingerprint of everything that ends up in the installed macOS profile.
     * Stored next to the work dir so a later connect can tell "the profile for
     * this exact server/credential is already installed" (just `scutil start`)
     * apart from "a stale NarcicGetway-IKEv2 service exists" (must reinstall).
     * Only a SHA-256 digest is stored, never the secret itself.
     */
    internal fun macProfileFingerprint(profile: Ikev2Profile): String {
        val material = listOf(
            profile.server.trim(),
            profile.effectiveRemoteId.trim(),
            profile.localId.trim(),
            profile.effectiveAuth.name,
            profile.username,
            if (profile.effectiveAuth == Ikev2Auth.PSK) profile.plainPsk() else profile.plainPassword(),
            resolveCaPem(profile).orEmpty(),
        ).joinToString("\u0000")
        return MessageDigest.getInstance("SHA-256")
            .digest(material.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private fun macDeterministicUuid(seed: String): String =
        UUID.nameUUIDFromBytes(seed.toByteArray(Charsets.UTF_8)).toString().uppercase()

    internal fun buildMacProfileXml(profile: Ikev2Profile): String {
        val fingerprint = macProfileFingerprint(profile)
        val remoteIdRaw = profile.effectiveRemoteId.ifBlank { profile.server }.trim()
        val remoteId = escXml(remoteIdRaw)
        val server = escXml(profile.server.trim())
        val user = escXml(profile.username)
        val localId = escXml(profile.localId.ifBlank { profile.username })
        val pass = escXml(profile.plainPassword())
        val psk = escXml(profile.plainPsk())
        val isPsk = profile.effectiveAuth == Ikev2Auth.PSK
        val vpnUuid = macDeterministicUuid("narcic-ikev2-vpn:$fingerprint")
        val profileUuid = macDeterministicUuid("narcic-ikev2-profile:$fingerprint")
        val authBlock = if (isPsk) {
            "<key>AuthenticationMethod</key><string>SharedSecret</string>\n" +
                "        <key>SharedSecret</key><string>$psk</string>"
        } else {
            "<key>AuthenticationMethod</key><string>None</string>\n" +
                "        <key>ExtendedAuthEnabled</key><integer>1</integer>\n" +
                "        <key>AuthName</key><string>$user</string>\n" +
                "        <key>AuthPassword</key><string>$pass</string>"
        }
        val serverCertBlock = if (!isIpAddressLiteral(remoteIdRaw)) {
            "\n        <key>ServerCertificateCommonName</key><string>$remoteId</string>"
        } else {
            ""
        }

        // Bundle the CA (e.g. Surfshark root) as a root-certificate payload so
        // macOS can verify the IKE server instead of failing trust checks.
        val caPayload = resolveCaPem(profile)?.let { pem ->
            val certs = CertInspector.readCertificates(pem.toByteArray())
            certs.mapIndexed { index, cert ->
                val caUuid = macDeterministicUuid("narcic-ikev2-ca:$fingerprint:$index")
                val derBase64 = Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(cert.encoded)
                """
    <dict>
      <key>PayloadCertificateFileName</key><string>narcic-ikev2-ca-$index.cer</string>
      <key>PayloadContent</key>
      <data>
$derBase64
      </data>
      <key>PayloadDescription</key><string>Narcic Getway IKEv2 CA</string>
      <key>PayloadDisplayName</key><string>Narcic Getway IKEv2 CA</string>
      <key>PayloadIdentifier</key><string>dev.valid7996.narcicgeteway.ikev2.ca.$index</string>
      <key>PayloadType</key><string>com.apple.security.root</string>
      <key>PayloadUUID</key><string>$caUuid</string>
      <key>PayloadVersion</key><integer>1</integer>
    </dict>""".trimIndent()
            }.joinToString("\n")
        }.orEmpty()

        return """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>PayloadContent</key>
  <array>
$caPayload
    <dict>
      <key>IKEv2</key>
      <dict>
        <key>RemoteAddress</key><string>$server</string>
        <key>RemoteIdentifier</key><string>$remoteId</string>
        <key>LocalIdentifier</key><string>$localId</string>
        $authBlock$serverCertBlock
        <key>DeadPeerDetectionRate</key><string>Medium</string>
        <key>DisableMOBIKE</key><integer>0</integer>
        <key>DisableRedirect</key><integer>0</integer>
        <key>EnableCertificateRevocationCheck</key><integer>1</integer>
        <key>EnablePFS</key><integer>1</integer>
        <key>UseConfigurationAttributeInternalIPSubnet</key><integer>0</integer>
      </dict>
      <key>PayloadDescription</key><string>Narcic Getway IKEv2</string>
      <key>PayloadDisplayName</key><string>$MAC_CONN_NAME</string>
      <key>PayloadIdentifier</key><string>dev.valid7996.narcicgeteway.ikev2</string>
      <key>PayloadType</key><string>com.apple.vpn.managed</string>
      <key>PayloadUUID</key><string>$vpnUuid</string>
      <key>PayloadVersion</key><integer>1</integer>
      <key>UserDefinedName</key><string>$MAC_CONN_NAME</string>
      <key>VPNType</key><string>IKEv2</string>
    </dict>
  </array>
  <key>PayloadDescription</key><string>Narcic Getway IKEv2 VPN</string>
  <key>PayloadDisplayName</key><string>Narcic Getway IKEv2</string>
  <key>PayloadIdentifier</key><string>dev.valid7996.narcicgeteway.profile</string>
  <key>PayloadRemovalDisallowed</key><false/>
  <key>PayloadType</key><string>Configuration</string>
  <key>PayloadUUID</key><string>$profileUuid</string>
  <key>PayloadVersion</key><integer>1</integer>
</dict>
</plist>"""
    }

    private fun macFingerprintFile(workDir: File): File = File(workDir, "mac-profile.fingerprint")
    private fun macPendingFingerprintFile(workDir: File): File = File(workDir, "mac-profile.pending")
    private fun macProfileFile(workDir: File): File = File(workDir, "narcic-ikev2.mobileconfig")

    /**
     * macOS IKEv2 flow:
     * 1. If the installed service matches this profile's fingerprint, start it
     *    with `scutil --nc start` and wait until status is Connected.
     * 2. Otherwise write a private .mobileconfig, open it for the user to
     *    install (macOS has no silent install for user profiles), then poll
     *    for the service to appear and start it automatically.
     * Success is only reported once scutil reports Connected; routes/DNS are
     * owned by the OS VPN service and are torn down by `scutil --nc stop`.
     */
    internal fun connectMacos(
        profile: Ikev2Profile,
        workDir: File,
        installWaitMs: Long = 90_000L,
        connectWaitMs: Long = 45_000L,
    ): Result<Unit> {
        if (profile.server.isBlank()) {
            return Result.failure(IllegalStateException("IKEv2 server is empty"))
        }
        trafficTracker.captureBaseline()
        workDir.mkdirs()
        val fingerprint = macProfileFingerprint(profile)
        val installedFingerprint = runCatching { macFingerprintFile(workDir).readText().trim() }.getOrNull()
        val pendingFingerprint = runCatching { macPendingFingerprintFile(workDir).readText().trim() }.getOrNull()
        val status = macStatus()

        if (status != MacVpnStatus.MISSING &&
            (installedFingerprint == fingerprint || pendingFingerprint == fingerprint)
        ) {
            macFingerprintFile(workDir).writeText(fingerprint)
            runCatching { macPendingFingerprintFile(workDir).delete() }
            if (status == MacVpnStatus.CONNECTED) return Result.success(Unit)
            return startMacServiceAndWait(workDir, connectWaitMs)
        }
        if (status == MacVpnStatus.CONNECTED || status == MacVpnStatus.CONNECTING) {
            // A different (stale) profile is up; stop it before replacing it.
            commandRunner(macStopCommand(), 10_000L, null)
            waitForMacStatus(setOf(MacVpnStatus.DISCONNECTED, MacVpnStatus.MISSING), 15_000L)
        }

        macPendingFingerprintFile(workDir).writeText(fingerprint)
        val profileFile = writePrivateFile(macProfileFile(workDir), buildMacProfileXml(profile))
        LogBus.append("I/$logTag opening macOS IKEv2 profile for install ($MAC_CONN_NAME)")
        val opened = commandRunner(listOf("open", profileFile.absolutePath), 10_000L, null)
        if (!opened.succeeded) {
            return Result.failure(
                IllegalStateException(
                    "Could not open the macOS IKEv2 profile (${opened.firstUsefulLine()}). " +
                        "Install ${profileFile.absolutePath} manually in System Settings, then connect again.",
                ),
            )
        }

        // Wait for the user to approve the profile in System Settings.
        val deadline = System.currentTimeMillis() + installWaitMs
        while (System.currentTimeMillis() < deadline) {
            if (macStatus() != MacVpnStatus.MISSING) {
                macFingerprintFile(workDir).writeText(fingerprint)
                runCatching { macPendingFingerprintFile(workDir).delete() }
                return startMacServiceAndWait(workDir, connectWaitMs)
            }
            sleeper(1_000L)
        }
        return Result.failure(
            IllegalStateException(
                "macOS IKEv2 profile was opened but not installed yet. Install \"$MAC_CONN_NAME\" in " +
                    "System Settings > General > VPN & Device Management (or Privacy & Security > Profiles), " +
                    "then press Connect again — it will start automatically with scutil.",
            ),
        )
    }

    private fun startMacServiceAndWait(workDir: File, connectWaitMs: Long): Result<Unit> {
        val started = commandRunner(macStartCommand(), 15_000L, null)
        if (!started.succeeded && macStatus() == MacVpnStatus.MISSING) {
            return Result.failure(
                IllegalStateException(
                    "macOS VPN service \"$MAC_CONN_NAME\" is not installed (${started.firstUsefulLine()}). " +
                        "Install the opened profile in System Settings, then connect again.",
                ),
            )
        }
        return when (val finalStatus = waitForMacStatus(setOf(MacVpnStatus.CONNECTED), connectWaitMs)) {
            MacVpnStatus.CONNECTED -> {
                // The installed profile now holds the credential; drop our copy.
                runCatching { macProfileFile(workDir).delete() }
                LogBus.append("I/$logTag macOS IKEv2 connected via scutil")
                Result.success(Unit)
            }
            else -> {
                commandRunner(macStopCommand(), 10_000L, null)
                Result.failure(
                    IllegalStateException(
                        "macOS IKEv2 did not reach Connected state (last status: $finalStatus). " +
                            "Check the server address, Remote ID, username/password and CA certificate, " +
                            "or try the same server over OpenVPN.",
                    ),
                )
            }
        }
    }

    private fun waitForMacStatus(wanted: Set<MacVpnStatus>, timeoutMs: Long): MacVpnStatus {
        val deadline = System.currentTimeMillis() + timeoutMs
        var last = macStatus()
        while (last !in wanted && System.currentTimeMillis() < deadline) {
            if (last == MacVpnStatus.DISCONNECTED && MacVpnStatus.CONNECTED in wanted) {
                // Give the service a moment to move Disconnected -> Connecting;
                // if it stays Disconnected the start was rejected.
                sleeper(1_000L)
                val again = macStatus()
                if (again == MacVpnStatus.DISCONNECTED) return again
                last = again
                continue
            }
            sleeper(500L)
            last = macStatus()
        }
        return last
    }

    internal fun disconnectMacos(workDir: File): Boolean {
        val stopped = commandRunner(macStopCommand(), 10_000L, null).succeeded
        waitForMacStatus(setOf(MacVpnStatus.DISCONNECTED, MacVpnStatus.MISSING), 15_000L)
        // OS service removes its routes/DNS on stop; flush resolver cache so
        // stale tunnel DNS answers do not linger.
        commandRunner(listOf("dscacheutil", "-flushcache"), 5_000L, null)
        runCatching { macProfileFile(workDir).delete() }
        return stopped || macStatus() != MacVpnStatus.CONNECTED
    }

    private fun escXml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private fun runCmd(cmd: List<String>): Boolean = runCatching {
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0
    }.getOrDefault(false)

    private fun runCmdOutput(cmd: List<String>): String? = runCatching {
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        if (p.waitFor(5, TimeUnit.SECONDS) && p.exitValue() == 0) out else null
    }.getOrNull()
}
