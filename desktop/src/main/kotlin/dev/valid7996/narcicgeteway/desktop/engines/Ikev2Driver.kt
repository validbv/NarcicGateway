package dev.valid7996.narcicgeteway.desktop.engines

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.desktop.sys.EngineWorkspace
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.domain.config.Ikev2Auth
import dev.valid7996.narcicgeteway.domain.config.Ikev2Profile
import java.io.File
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit

class Ikev2Driver {
    companion object {
        const val WIN_CONN_NAME = "NarcicGetway-IKEv2"
        const val LINUX_CONN_NAME = "narcicgeteway-ikev2"
    }

    private val logTag = "IKEv2"

    fun connect(profile: Ikev2Profile, workDir: File = HostOs.workDir("ikev2")): Result<Unit> {
        if (profile.effectiveAuth == Ikev2Auth.CERTIFICATE) {
            return Result.failure(
                IllegalStateException("Certificate-based IKEv2 authentication requires the OS key store and is not supported automatically"),
            )
        }
        return when (HostOs.current) {
            HostOs.WINDOWS -> connectWindows(profile, workDir)
            HostOs.LINUX -> connectLinux(profile, workDir)
            HostOs.MACOS -> connectMacos(profile, workDir)
        }
    }

    fun disconnect(): Boolean = when (HostOs.current) {
        HostOs.WINDOWS -> runCmd(listOf("rasdial", WIN_CONN_NAME, "/DISCONNECT"))
        HostOs.LINUX -> runCmd(listOf("nmcli", "connection", "down", LINUX_CONN_NAME))
        HostOs.MACOS -> runCmd(listOf("scutil", "--nc", "stop", WIN_CONN_NAME))
    }.also {
        LogBus.append("I/$logTag disconnected")
    }

    fun isConnected(): Boolean = when (HostOs.current) {
        HostOs.WINDOWS -> runCmdOutput(listOf("rasdial"))?.contains(WIN_CONN_NAME, ignoreCase = true) == true
        HostOs.LINUX -> runCmdOutput(listOf("nmcli", "-t", "-f", "NAME", "connection", "show", "--active"))
            ?.lines()?.any { it.trim() == LINUX_CONN_NAME } == true
        HostOs.MACOS -> runCmdOutput(listOf("scutil", "--nc", "status", WIN_CONN_NAME))
            ?.lines()?.firstOrNull()?.trim()?.equals("Connected", ignoreCase = true) == true
    }

    private fun prepareCaFile(profile: Ikev2Profile, workDir: File): File? {
        workDir.mkdirs()
        val pem = profile.caCertPem.trim().takeIf { it.isNotEmpty() }
            ?: EngineWorkspace.extractCommonAsset("nrg-ca.crt", workDir)?.readText()?.trim()?.takeIf { it.isNotEmpty() }
            ?: Ikev2Profile.SURFSHARK_ROOT_CA_PEM
        return File(workDir, "ikev2-ca.cer").apply { writeText(pem) }
    }

    private fun connectWindows(profile: Ikev2Profile, workDir: File): Result<Unit> {
        val caFile = prepareCaFile(profile, workDir)
        val script = buildWindowsScript(profile, caFile)
        val scriptFile = File(workDir, "ikev2-connect.ps1").apply { writeText(script) }

        val user = profile.username
        val secret = if (profile.effectiveAuth == Ikev2Auth.PSK) profile.plainPsk() else profile.plainPassword()
        val userB64 = Base64.getEncoder().encodeToString(user.toByteArray(Charsets.UTF_8))
        val passB64 = Base64.getEncoder().encodeToString(secret.toByteArray(Charsets.UTF_8))

        val pb = ProcessBuilder(
            "powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-WindowStyle", "Hidden", "-File", scriptFile.absolutePath,
        ).apply {
            redirectErrorStream(true)
            environment()["NRG_IKE_USER_B64"] = userB64
            environment()["NRG_IKE_PASS_B64"] = passB64
        }

        val proc = pb.start()
        val lines = java.util.Collections.synchronizedList(mutableListOf<String>())
        val readerThread = kotlin.concurrent.thread(isDaemon = true, name = "ikev2-ps-log") {
            runCatching {
                proc.inputStream.bufferedReader().forEachLine { line ->
                    if (line.isNotBlank()) {
                        lines.add(line)
                        if (!line.startsWith("NRG_IKE_")) LogBus.append("I/$logTag $line")
                    }
                }
            }
        }
        val finished = proc.waitFor(45, TimeUnit.SECONDS)
        if (!finished) {
            runCatching { proc.destroyForcibly() }
            readerThread.join(1000)
            return Result.failure(IllegalStateException("IKEv2 connection timed out (UDP 500/4500 may be blocked)"))
        }
        readerThread.join(2000)
        val output = lines.joinToString("\n")

        if (proc.exitValue() == 0 && output.contains("NRG_IKE_CONNECTED")) {
            return Result.success(Unit)
        }

        val errLine = output.lines().lastOrNull { it.startsWith("NRG_IKE_ERR:") }?.removePrefix("NRG_IKE_ERR:")?.trim()
            ?: output.lines().lastOrNull { it.isNotBlank() }
            ?: "IKEv2 failed (exit ${proc.exitValue()})"
        return Result.failure(IllegalStateException(translateWindowsError(errLine)))
    }

    internal fun translateWindowsError(raw: String): String {
        val code = Regex("\\(rasdial (\\d+)\\)|code[=:\\s]+(\\d+)").find(raw)
            ?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.toIntOrNull()
        return when (code) {
            809 -> "The server did not answer on UDP 500 and 4500 (blocked by network/ISP or firewall)"
            13801 -> "Windows does not trust the server's IKEv2 CA certificate (13801)"
            13868 -> "IPsec policy negotiation mismatch with server (13868)"
            691, 703 -> "The connection requires valid EAP credentials or is not authorized ($code)"
            789 -> "IKEv2 negotiation timed out or cipher rejected (789)"
            else -> raw
        }
    }

    internal fun buildWindowsScript(profile: Ikev2Profile, caFile: File?): String {
        val remoteId = profile.effectiveRemoteId.ifBlank { profile.server }
        val isPsk = profile.effectiveAuth == Ikev2Auth.PSK
        val ipsecCmd = buildIpsecConfigCmdlet(profile)
        val certImport = if (caFile != null) {
            val escaped = caFile.absolutePath.replace("'", "''")
            """
            if (Test-Path -LiteralPath '$escaped') {
                try { Import-Certificate -FilePath '$escaped' -CertStoreLocation Cert:\CurrentUser\Root -ErrorAction SilentlyContinue | Out-Null } catch {}
                try { Import-Certificate -FilePath '$escaped' -CertStoreLocation Cert:\LocalMachine\Root -ErrorAction SilentlyContinue | Out-Null } catch {}
            }
            """.trimIndent()
        } else ""

        val directRasDialerBlock = buildString {
            appendLine("Add-Type -TypeDefinition @\"")
            appendLine(
                """
                using System;
                using System.Runtime.InteropServices;
                public class DirectRasDialer {
                    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
                    public struct RASDIALPARAMS {
                        public int dwSize;
                        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 257)] public string szEntryName;
                        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 129)] public string szPhoneNumber;
                        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 129)] public string szCallbackNumber;
                        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 257)] public string szUserName;
                        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 257)] public string szPassword;
                        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 16)]  public string szDomain;
                    }
                    [DllImport("rasapi32.dll", CharSet = CharSet.Unicode)]
                    public static extern int RasDial(IntPtr lpRasDialExtensions, string lpszPhonebook, ref RASDIALPARAMS lpRasDialParams, int dwNotifierType, IntPtr lpvNotifier, out IntPtr lphRasConn);
                    [DllImport("rasapi32.dll", CharSet = CharSet.Unicode)]
                    public static extern int RasHangUp(IntPtr hRasConn);
                    [DllImport("rasapi32.dll", CharSet = CharSet.Unicode)]
                    public static extern int RasSetEapUserData(IntPtr hToken, string pszPhonebook, string pszEntry, byte[] pbEapData, int dwSizeofEapData);

                    public static int Dial(string entry, string user, string pass, string pbk) {
                        var p = new RASDIALPARAMS();
                        p.dwSize = Marshal.SizeOf(typeof(RASDIALPARAMS));
                        p.szEntryName = entry;
                        p.szPhoneNumber = "";
                        p.szCallbackNumber = "";
                        p.szUserName = user;
                        p.szPassword = pass;
                        p.szDomain = "";
                        IntPtr hConn = IntPtr.Zero;
                        int rc = RasDial(IntPtr.Zero, pbk, ref p, 0, IntPtr.Zero, out hConn);
                        if (rc != 0 && hConn != IntPtr.Zero) RasHangUp(hConn);
                        return rc;
                    }
                }
                """.trimIndent(),
            )
            append("\"@")
        }

        val addConnCmd = if (isPsk) {
            "Add-VpnConnection -Name \$connName -ServerAddress \$server -TunnelType Ikev2 -AuthenticationMethod PSK -PresharedKey \$pass -EncryptionLevel Required -SplitTunneling:\$false -Force -RememberCredential:\$true"
        } else {
            "Add-VpnConnection -Name \$connName -ServerAddress \$server -TunnelType Ikev2 -AuthenticationMethod Eap -EncryptionLevel Required -SplitTunneling:\$false -Force -RememberCredential:\$true"
        }
        val authMode = if (isPsk) "PSK" else "EAP"

        val template = """
            ${'$'}ErrorActionPreference = 'Continue'
            ${'$'}connName = '$WIN_CONN_NAME'
            ${'$'}server = '${profile.server.replace("'", "''")}'
            ${'$'}remoteId = '${remoteId.replace("'", "''")}'
            ${'$'}user = [System.Text.Encoding]::UTF8.GetString([System.Convert]::FromBase64String(${'$'}env:NRG_IKE_USER_B64))
            ${'$'}pass = [System.Text.Encoding]::UTF8.GetString([System.Convert]::FromBase64String(${'$'}env:NRG_IKE_PASS_B64))

            __CERT_IMPORT__

            try { rasdial ${'$'}connName /DISCONNECT 2>&1 | Out-Null } catch {}
            try { Remove-VpnConnection -Name ${'$'}connName -Force -PassThru -ErrorAction SilentlyContinue | Out-Null } catch {}

            $addConnCmd

            $ipsecCmd -ErrorAction SilentlyContinue | Out-Null

            ${'$'}pbkPath = Join-Path ${'$'}env:APPDATA 'Microsoft\Network\Connections\Pbk\rasphone.pbk'
            if (Test-Path -LiteralPath ${'$'}pbkPath) {
                ${'$'}rawPbk = Get-Content -LiteralPath ${'$'}pbkPath -Raw
                ${'$'}sectionPattern = "(?ms)(\[" + [regex]::Escape(${'$'}connName) + "\].*?)(?=\r?\n\[|\z)"
                ${'$'}rawPbk = [regex]::Replace(${'$'}rawPbk, ${'$'}sectionPattern, {
                    param(${'$'}m)
                    ${'$'}sec = ${'$'}m.Value
                    ${'$'}sec = ${'$'}sec -replace 'IDR=.*', "IDR=${'$'}remoteId"
                    ${'$'}sec = ${'$'}sec -replace 'IdrType=\d+', 'IdrType=1'
                    ${'$'}sec = ${'$'}sec -replace 'UseMachineRootCert=\d+', 'UseMachineRootCert=1'
                    ${'$'}sec = ${'$'}sec -replace 'DisableIKENameEkuCheck=\d+', 'DisableIKENameEkuCheck=1'
                    ${'$'}sec = ${'$'}sec -replace 'AuthenticateServer=\d+', 'AuthenticateServer=0'
                    ${'$'}sec
                })
                Set-Content -LiteralPath ${'$'}pbkPath -Value ${'$'}rawPbk -NoNewline
            }

            __DIRECT_RAS_DIALER__

            function Invoke-DialAttempt {
                if ('$authMode' -eq 'EAP') {
                    return [DirectRasDialer]::Dial(${'$'}connName, ${'$'}user, ${'$'}pass, ${'$'}pbkPath)
                } else {
                    rasdial ${'$'}connName ${'$'}user ${'$'}pass | Out-Null
                    return ${'$'}LASTEXITCODE
                }
            }

            ${'$'}rc = Invoke-DialAttempt
            if (${'$'}rc -eq 13868 -or ${'$'}rc -eq 809) {
                Write-Output "Proposal retry with GCMAES256 (after rc=${'$'}rc)"
                Set-VpnConnectionIPsecConfiguration -ConnectionName ${'$'}connName -AuthenticationTransformConstants GCMAES256 -CipherTransformConstants GCMAES256 -EncryptionMethod GCMAES256 -IntegrityCheckMethod SHA256 -DHGroup ECP256 -PfsGroup ECP256 -Force -ErrorAction SilentlyContinue | Out-Null
                ${'$'}rc = Invoke-DialAttempt
            }
            if (${'$'}rc -eq 13868 -or ${'$'}rc -eq 809) {
                Write-Output "Proposal retry with AES128/SHA256 (after rc=${'$'}rc)"
                Set-VpnConnectionIPsecConfiguration -ConnectionName ${'$'}connName -AuthenticationTransformConstants SHA256128 -CipherTransformConstants AES128 -EncryptionMethod AES128 -IntegrityCheckMethod SHA256 -DHGroup Group14 -PfsGroup None -Force -ErrorAction SilentlyContinue | Out-Null
                ${'$'}rc = Invoke-DialAttempt
            }

            if (${'$'}rc -eq 0) {
                Write-Output "NRG_IKE_CONNECTED"
                exit 0
            } else {
                Write-Output "NRG_IKE_ERR:IKEv2 failed (rasdial ${'$'}rc)"
                exit 1
            }
        """.trimIndent()

        return template
            .replace("__CERT_IMPORT__", certImport)
            .replace("__DIRECT_RAS_DIALER__", directRasDialerBlock)
    }

    internal fun buildIpsecConfigCmdlet(profile: Ikev2Profile): String {
        val ike = profile.ikeProposal.lowercase()
        val esp = profile.espProposal.lowercase()
        return when {
            "gcm" in ike && "128" in ike ->
                "Set-VpnConnectionIPsecConfiguration -ConnectionName \$connName -AuthenticationTransformConstants GCMAES128 -CipherTransformConstants GCMAES128 -EncryptionMethod GCMAES128 -IntegrityCheckMethod SHA256 -DHGroup ECP256 -PfsGroup ECP256 -Force"
            "gcm" in ike || "gcm" in esp ->
                "Set-VpnConnectionIPsecConfiguration -ConnectionName \$connName -AuthenticationTransformConstants GCMAES256 -CipherTransformConstants GCMAES256 -EncryptionMethod GCMAES256 -IntegrityCheckMethod SHA256 -DHGroup ECP256 -PfsGroup ECP256 -Force"
            else ->
                "Set-VpnConnectionIPsecConfiguration -ConnectionName \$connName -AuthenticationTransformConstants SHA256128 -CipherTransformConstants AES256 -EncryptionMethod AES256 -IntegrityCheckMethod SHA256 -DHGroup Group14 -PfsGroup None -Force"
        }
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

    internal fun buildMacProfileXml(profile: Ikev2Profile): String {
        val remoteId = escXml(profile.effectiveRemoteId.ifBlank { profile.server })
        val server = escXml(profile.server)
        val user = escXml(profile.username)
        val pass = escXml(profile.plainPassword())
        val psk = escXml(profile.plainPsk())
        val isPsk = profile.effectiveAuth == Ikev2Auth.PSK
        val uuid1 = UUID.randomUUID().toString().uppercase()
        val uuid2 = UUID.randomUUID().toString().uppercase()
        val authBlock = if (isPsk) {
            "<key>AuthenticationMethod</key><string>SharedSecret</string>\n        <key>SharedSecret</key><string>$psk</string>"
        } else {
            "<key>AuthenticationMethod</key><string>None</string>\n        <key>ExtendedAuthEnabled</key><integer>1</integer>\n        <key>AuthName</key><string>$user</string>\n        <key>AuthPassword</key><string>$pass</string>"
        }

        return """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>PayloadContent</key>
  <array>
    <dict>
      <key>IKEv2</key>
      <dict>
        <key>RemoteAddress</key><string>$server</string>
        <key>RemoteIdentifier</key><string>$remoteId</string>
        <key>LocalIdentifier</key><string>$user</string>
        $authBlock
      </dict>
      <key>PayloadDescription</key><string>Narcic Getway IKEv2</string>
      <key>PayloadDisplayName</key><string>$WIN_CONN_NAME</string>
      <key>PayloadIdentifier</key><string>dev.valid7996.narcicgeteway.ikev2</string>
      <key>PayloadType</key><string>com.apple.vpn.managed</string>
      <key>PayloadUUID</key><string>$uuid1</string>
      <key>PayloadVersion</key><integer>1</integer>
      <key>UserDefinedName</key><string>$WIN_CONN_NAME</string>
      <key>VPNType</key><string>IKEv2</string>
    </dict>
  </array>
  <key>PayloadDisplayName</key><string>Narcic Getway IKEv2</string>
  <key>PayloadIdentifier</key><string>dev.valid7996.narcicgeteway.profile</string>
  <key>PayloadType</key><string>Configuration</string>
  <key>PayloadUUID</key><string>$uuid2</string>
  <key>PayloadVersion</key><integer>1</integer>
</dict>
</plist>"""
    }

    private fun connectMacos(profile: Ikev2Profile, workDir: File): Result<Unit> {
        val file = File(workDir, "narcic-ikev2.mobileconfig").apply { writeText(buildMacProfileXml(profile)) }
        runCmd(listOf("open", file.absolutePath))
        return Result.failure(IllegalStateException("Opened macOS configuration profile (${file.name}). Please install it in System Settings -> Privacy & Security -> Profiles, then connect."))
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
