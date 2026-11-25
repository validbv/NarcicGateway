package dev.valid7996.narcicgeteway.desktop.engines

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.desktop.sys.ManagedProcess
import dev.valid7996.narcicgeteway.desktop.sys.ProcessSupervisor
import dev.valid7996.narcicgeteway.desktop.sys.SessionTrafficTracker
import dev.valid7996.narcicgeteway.desktop.sys.WindowsNative
import dev.valid7996.narcicgeteway.domain.config.SstpProfile
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.abs

class SstpDriver {
    companion object {
        const val WIN_CONN_NAME = "NarcicGetway-SSTP"
    }

    private var linuxProcess: ManagedProcess? = null
    private val trafficTracker = SessionTrafficTracker(listOf(WIN_CONN_NAME, "ppp0"))

    fun connect(
        profile: SstpProfile,
        workDir: File = HostOs.workDir("sstp"),
        enableIpv6: Boolean = false,
        mtu: Int = 1360,
    ): Result<Unit> {
        return when (HostOs.current) {
            HostOs.WINDOWS -> connectWindows(profile, enableIpv6, mtu)
            HostOs.LINUX -> {
                trafficTracker.captureBaseline()
                connectLinux(profile)
            }
            HostOs.MACOS -> Result.failure(IllegalStateException("Native SSTP is not supported on macOS"))
        }
    }

    fun queryTrafficTotals(): Pair<Long, Long>? = trafficTracker.querySessionTotals()

    fun disconnect() {
        when (HostOs.current) {
            HostOs.WINDOWS -> runCatching {
                ProcessBuilder("rasdial", WIN_CONN_NAME, "/DISCONNECT").redirectErrorStream(true).start().waitFor(4, TimeUnit.SECONDS)
            }
            HostOs.LINUX -> {
                linuxProcess?.stop()
                linuxProcess = null
            }
            HostOs.MACOS -> Unit
        }
    }

    fun isConnected(): Boolean = when (HostOs.current) {
        HostOs.WINDOWS -> runCatching {
            val p = ProcessBuilder("rasdial").redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            p.waitFor(3, TimeUnit.SECONDS) && out.contains(WIN_CONN_NAME, ignoreCase = true)
        }.getOrDefault(false)
        HostOs.LINUX -> linuxProcess?.isAlive == true
        HostOs.MACOS -> false
    }

    private fun connectWindows(profile: SstpProfile, enableIpv6: Boolean, mtu: Int): Result<Unit> {
        trafficTracker.captureBaseline()
        disconnect()
        val host = profile.serverHost()
        val port = profile.effectivePort()
        val server = if (port != 443) "$host:$port" else host

        val pbkFile = WindowsNative.windowsPhonebookFile()
        WindowsNative.upsertPbkSection(
            pbkFile = pbkFile,
            entryName = WIN_CONN_NAME,
            sectionText = buildWindowsPbkEntry(serverAddress = server, enableIpv6 = enableIpv6),
        )

        val rc = WindowsNative.rasDial(
            pbkPath = pbkFile.absolutePath,
            entryName = WIN_CONN_NAME,
            username = profile.username,
            password = profile.password,
        )
        return if (rc == 0) {
            WindowsNative.trySetWindowsInterfaceMtu(WIN_CONN_NAME, minOf(mtu.coerceIn(1200, 1400), 1360))
            WindowsNative.flushDnsCache()
            LogBus.append("I/SSTP connected to $server")
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException("SSTP failed (rasdial $rc)"))
        }
    }

    internal fun buildWindowsPbkEntry(
        entryName: String = WIN_CONN_NAME,
        serverAddress: String,
        enableIpv6: Boolean = false,
    ): String {
        val guidHex = UUID.randomUUID().toString().replace("-", "").uppercase()
        val uid = abs(UUID.randomUUID().leastSignificantBits % 89999999L) + 10000000L
        return """
            [$entryName]
            Encoding=1
            PBVersion=8
            Type=2
            AutoLogon=0
            UseRasCredentials=1
            DialParamsUID=$uid
            Guid=$guidHex
            VpnStrategy=5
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
            DisableIKENameEkuCheck=0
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
            CustomAuthKey=0
            AuthRestrictions=512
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
            Ipv6Assign=${if (enableIpv6) 1 else 0}
            Ipv6Address=::
            Ipv6PrefixLength=0
            Ipv6PrioritizeRemote=${if (enableIpv6) 1 else 0}
            Ipv6InterfaceMetric=0
            Ipv6NameAssign=${if (enableIpv6) 1 else 0}
            Ipv6DnsAddress=::
            Ipv6Dns2Address=::
            Ipv6Prefix=0000000000000000
            Ipv6InterfaceId=0000000000000000

            NETCOMPONENTS=
            ms_msclient=1
            ms_server=1

            MEDIA=rastapi
            Port=VPN1-0
            Device=WAN Miniport (SSTP)

            DEVICE=vpn
            PhoneNumber=$serverAddress
            TryNextAlternateOnFail=1
        """.trimIndent().replace("\n", "\r\n")
    }

    private fun connectLinux(profile: SstpProfile): Result<Unit> {
        val host = profile.serverHost()
        val port = profile.effectivePort()
        val target = if (port != 443) "$host:$port" else host
        val cmd = buildList {
            add("pkexec"); add("sstpc")
            add("--log-stderr")
            if (profile.acceptAllCertificates) add("--cert-warn")
            add("--user"); add(profile.username)
            add("--password"); add(profile.password)
            add(target)
            add("usepeerdns"); add("require-mschap-v2"); add("noauth"); add("defaultroute")
        }
        val proc = runCatching { ProcessSupervisor.start("SSTP", cmd) }.getOrElse {
            return Result.failure(IllegalStateException("Failed to start sstpc: ${it.message}"))
        }
        linuxProcess = proc
        Thread.sleep(2500)
        return if (proc.isAlive) Result.success(Unit)
        else Result.failure(IllegalStateException("sstpc failed: ${proc.recentOutput(6)}"))
    }
}
