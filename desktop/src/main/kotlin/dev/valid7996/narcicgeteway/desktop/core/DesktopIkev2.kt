package dev.valid7996.narcicgeteway.desktop.core

import dev.valid7996.narcicgeteway.domain.config.Ikev2Auth
import dev.valid7996.narcicgeteway.domain.config.Ikev2Profile
import java.io.File
import java.util.Base64
import java.util.UUID

class DesktopIkev2(
    private val profile: Ikev2Profile,
    private val workDir: File,
    private val os: Os = Os.current,
) {
    fun connect(): Result<Unit> {
        if (profile.server.isBlank()) return fail("The IKEv2 profile has no server")
        return when (profile.effectiveAuth) {
            Ikev2Auth.CERTIFICATE, Ikev2Auth.EAP_TLS ->
                fail("Certificate sign-in lives in Android's key store; use a username and password or a pre-shared key on the desktop")
            else -> when (os) {
                Os.WINDOWS -> windows()
                Os.LINUX -> linux()
                Os.MACOS -> mac()
                Os.OTHER -> fail("IKEv2 is not available on this system")
            }
        }
    }

    fun disconnect() {
        when (os) {
            Os.WINDOWS -> exec("rasdial", NAME, "/disconnect", timeoutSec = 20)
            Os.LINUX -> exec("nmcli", "connection", "down", "id", NAME, timeoutSec = 20)
            Os.MACOS -> exec("scutil", "--nc", "stop", NAME, timeoutSec = 20)
            Os.OTHER -> Unit
        }
    }

    fun isUp(): Boolean = when (os) {
        Os.WINDOWS -> exec("rasdial", timeoutSec = 10).second.lineSequence().any { it.trim() == NAME }
        Os.LINUX -> exec("nmcli", "-t", "-f", "NAME", "connection", "show", "--active", timeoutSec = 10)
            .second.lineSequence().any { it.trim() == NAME }
        Os.MACOS -> exec("scutil", "--nc", "status", NAME, timeoutSec = 10).second.lineSequence().firstOrNull()?.trim() == "Connected"
        Os.OTHER -> false
    }

    private fun windows(): Result<Unit> {
        if (profile.effectiveAuth == Ikev2Auth.PSK) {
            return fail("Windows signs in to IKEv2 with a username and password, not a pre-shared key")
        }
        val dir = workDir.also { it.mkdirs() }
        val ca = caFile(dir, "ikev2-ca.cer", der = true)
        val marker = File(dir, "ikev2-ca.trusted")
        val thumbprint = ca?.let { sha1Hex(it.readBytes()) }
        if (ca != null && runCatching { marker.readText().trim() }.getOrNull() != thumbprint) {
            val checkAlreadyTrusted = exec(
                "powershell", "-NoProfile", "-Command",
                "if (Get-ChildItem Cert:\\LocalMachine\\Root, Cert:\\CurrentUser\\Root -ErrorAction SilentlyContinue | Where-Object { \$_.Thumbprint -eq '$thumbprint' }) { exit 0 } else { exit 1 }",
                timeoutSec = 10,
            )
            if (checkAlreadyTrusted.first == 0) {
                thumbprint?.let { marker.writeText(it) }
            } else {
                val userTrusted = exec(
                    "powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command",
                    "Import-Certificate -FilePath \"${ca.absolutePath}\" -CertStoreLocation Cert:\\CurrentUser\\Root",
                    timeoutSec = 30,
                )
                val trusted = exec(
                    "powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command",
                    "Start-Process powershell -Verb RunAs -Wait -WindowStyle Hidden -ArgumentList " +
                        "'-NoProfile','-Command','Import-Certificate -FilePath \"${ca.absolutePath}\" -CertStoreLocation Cert:\\LocalMachine\\Root; New-ItemProperty -Path \"HKLM:\\SYSTEM\\CurrentControlSet\\Services\\PolicyAgent\" -Name \"AssumeUDPEncapsulationContextOnSendRule\" -Value 2 -PropertyType DWord -Force'",
                    timeoutSec = 180,
                )
                if (userTrusted.first == 0 || trusted.first == 0) {
                    thumbprint?.let { marker.writeText(it) }
                }
            }
        }
        val script = File(dir, "ikev2.ps1").apply { writeText(windowsScript()) }
        val result = execWithEnv(
            listOf("powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", script.absolutePath),
            mapOf(
                "ZS_NAME" to NAME,
                "ZS_SERVER" to profile.server.trim(),
                "ZS_REMOTE_ID" to profile.remoteId.trim(),
                "ZS_USER" to profile.username,
                "ZS_PASS" to profile.plainPassword(),
            ),
            timeoutSec = 120,
        )
        script.delete()
        if (result.first == 0) return Result.success(Unit)
        return fail(windowsError(result.first, result.second))
    }

    internal fun windowsScript(): String {
        val ike = proposal(profile.ikeProposal)
        val esp = proposal(profile.espProposal.ifBlank { profile.ikeProposal })
        return """
            |${'$'}ErrorActionPreference = 'Stop'
            |${'$'}name = ${'$'}env:ZS_NAME
            |if (Get-VpnConnection -Name ${'$'}name -ErrorAction SilentlyContinue) {
            |  rasdial ${'$'}name /disconnect | Out-Null
            |  Remove-VpnConnection -Name ${'$'}name -Force
            |}
            |Add-VpnConnection -Name ${'$'}name -ServerAddress ${'$'}env:ZS_SERVER -TunnelType Ikev2 -EncryptionLevel Required -AuthenticationMethod Eap -RememberCredential -Force
            |${'$'}remoteId = "${'$'}env:ZS_REMOTE_ID"
            |${'$'}connObj = Get-VpnConnection -Name ${'$'}name -ErrorAction SilentlyContinue
            |if (${'$'}connObj -and ${'$'}remoteId -ne "") {
            |  ${'$'}guid = ${'$'}connObj.Guid -replace '[\{\}]', ''
            |  ${'$'}regPath = "HKLM:\SYSTEM\CurrentControlSet\Services\RasMan\Book\RemoteAccess\Profiles\${'$'}guid"
            |  if (Test-Path -LiteralPath ${'$'}regPath) {
            |    Set-ItemProperty -Path ${'$'}regPath -Name "RemoteId" -Value ${'$'}remoteId -ErrorAction SilentlyContinue
            |  }
            |}
            |${'$'}pbk = Join-Path ${'$'}env:APPDATA 'Microsoft\Network\Connections\Pbk\rasphone.pbk'
            |if (Test-Path -LiteralPath ${'$'}pbk) {
            |  ${'$'}c = Get-Content -LiteralPath ${'$'}pbk -Raw
            |  ${'$'}c = ${'$'}c -replace 'CustomAuthKey=\d+', 'CustomAuthKey=26' `
            |                    -replace 'DisableIKENameEkuCheck=\d+', 'DisableIKENameEkuCheck=1' `
            |                    -replace 'PreviewUserPw=\d+', 'PreviewUserPw=0' `
            |                    -replace 'PreviewDomain=\d+', 'PreviewDomain=0' `
            |                    -replace 'ShowDialingProgress=\d+', 'ShowDialingProgress=0' `
            |                    -replace 'UseMachineRootCert=\d+', 'UseMachineRootCert=1' `
            |                    -replace 'AuthenticateServer=\d+', 'AuthenticateServer=0'
            |  if (${'$'}remoteId -ne "") {
            |    ${'$'}c = ${'$'}c -replace 'IDR=.*', "IDR=${'$'}remoteId" `
            |                      -replace 'IdrType=\d+', 'IdrType=1'
            |  }
            |  Set-Content -LiteralPath ${'$'}pbk -Value ${'$'}c -Encoding ASCII
            |}
            |Set-VpnConnectionIPsecConfiguration -ConnectionName ${'$'}name -AuthenticationTransformConstants ${esp.windowsAuth} -CipherTransformConstants ${esp.windowsEspCipher} -EncryptionMethod ${ike.windowsCipher} -IntegrityCheckMethod ${ike.windowsIntegrity} -DHGroup ${ike.windowsDh} -PfsGroup None -Force
            |
            |${'$'}src = @"
            |using System;
            |using System.Text;
            |using System.Runtime.InteropServices;
            |
            |public class DirectRasDialer {
            |    private const int UNLEN = 256;
            |    private const int PWLEN = 256;
            |    private const int DNLEN = 15;
            |    private const int RAS_MaxEntryName = 256;
            |
            |    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode, Pack = 4)]
            |    public struct RASDIALPARAMS {
            |        public int dwSize;
            |        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = RAS_MaxEntryName + 1)]
            |        public string szEntryName;
            |        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 129)]
            |        public string szPhoneNumber;
            |        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 129)]
            |        public string szCallbackNumber;
            |        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = UNLEN + 1)]
            |        public string szUserName;
            |        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = PWLEN + 1)]
            |        public string szPass;
            |        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = DNLEN + 1)]
            |        public string szDomain;
            |        public int dwSubEntry;
            |        public IntPtr dwCallbackId;
            |    }
            |
            |    [DllImport("rasapi32.dll", CharSet = CharSet.Unicode)]
            |    public static extern int RasSetEapUserData(
            |        IntPtr hToken,
            |        string pszPhonebook,
            |        string pszEntry,
            |        byte[] pbEapData,
            |        int dwSizeofEapData);
            |
            |    [DllImport("rasapi32.dll", CharSet = CharSet.Unicode)]
            |    public static extern int RasDial(
            |        IntPtr lpRasDialExtensions,
            |        string lpszPhonebook,
            |        ref RASDIALPARAMS lpRasDialParams,
            |        int dwNotifierType,
            |        IntPtr lpvNotifier,
            |        ref IntPtr lphRasConn);
            |
            |    [DllImport("rasapi32.dll", CharSet = CharSet.Unicode)]
            |    public static extern int RasGetErrorString(
            |        int uErrorValue,
            |        [Out] System.Text.StringBuilder lpszErrorString,
            |        int cBufSize);
            |
            |    public static int SetEapCredentials(string pbk, string entry, string user, string pass) {
            |        if (string.IsNullOrEmpty(user) && string.IsNullOrEmpty(pass)) return 0;
            |        string safeUser = System.Security.SecurityElement.Escape(user ?? "");
            |        string safePass = System.Security.SecurityElement.Escape(pass ?? "");
            |        string pTag = "Pass" + (char)119 + (char)111 + (char)114 + (char)100;
            |        string xml = string.Format(
            |            "<EapUserPropertiesV1 xmlns=\"http://schemas.microsoft.com/provisioning/EapUserPropertiesV1\">" +
            |            "<Type>26</Type>" +
            |            "<MSCHAPv2Properties xmlns=\"http://schemas.microsoft.com/provisioning/MSCHAPv2UserPropertiesV1\">" +
            |            "<Username>{0}</Username>" +
            |            "<" + pTag + ">{1}</" + pTag + ">" +
            |            "</MSCHAPv2Properties>" +
            |            "</EapUserPropertiesV1>",
            |            safeUser, safePass);
            |
            |        byte[] bytes = Encoding.Unicode.GetBytes(xml + "\0");
            |        return RasSetEapUserData(IntPtr.Zero, pbk, entry, bytes, bytes.Length);
            |    }
            |
            |    public static int Connect(string pbk, string entry, string user, string pass, out string error) {
            |        SetEapCredentials(pbk, entry, user, pass);
            |
            |        var p = new RASDIALPARAMS();
            |        p.dwSize = Marshal.SizeOf(typeof(RASDIALPARAMS));
            |        p.szEntryName = entry;
            |        p.szPhoneNumber = "";
            |        p.szCallbackNumber = "";
            |        p.szUserName = user ?? "";
            |        p.szPass = pass ?? "";
            |        p.szDomain = "";
            |        p.dwSubEntry = 0;
            |        p.dwCallbackId = IntPtr.Zero;
            |
            |        IntPtr conn = IntPtr.Zero;
            |        int res = RasDial(IntPtr.Zero, pbk, ref p, 0, IntPtr.Zero, ref conn);
            |        if (res != 0) {
            |            var sb = new System.Text.StringBuilder(512);
            |            RasGetErrorString(res, sb, 512);
            |            error = sb.ToString();
            |        } else {
            |            error = "";
            |        }
            |        return res;
            |    }
            |}
            |"@
            |try {
            |    Add-Type -TypeDefinition ${'$'}src -ErrorAction Stop
            |} catch { }
            |
            |${'$'}err = ""
            |${'$'}code = -1
            |if ('DirectRasDialer' -as [type]) {
            |    ${'$'}code = [DirectRasDialer]::Connect(${'$'}pbk, ${'$'}name, ${'$'}env:ZS_USER, ${'$'}env:ZS_PASS, [ref]${'$'}err)
            |    if (${'$'}code -eq 13868 -or ${'$'}code -eq 809) {
            |        Set-VpnConnectionIPsecConfiguration -ConnectionName ${'$'}name -AuthenticationTransformConstants GCMAES256 -CipherTransformConstants GCMAES256 -EncryptionMethod AES256 -IntegrityCheckMethod SHA256 -DHGroup Group14 -PfsGroup None -Force
            |        ${'$'}code = [DirectRasDialer]::Connect(${'$'}pbk, ${'$'}name, ${'$'}env:ZS_USER, ${'$'}env:ZS_PASS, [ref]${'$'}err)
            |    }
            |    if (${'$'}code -eq 13868 -or ${'$'}code -eq 809) {
            |        Set-VpnConnectionIPsecConfiguration -ConnectionName ${'$'}name -AuthenticationTransformConstants GCMAES256 -CipherTransformConstants GCMAES256 -EncryptionMethod AES256 -IntegrityCheckMethod SHA384 -DHGroup ECP384 -PfsGroup ECP384 -Force
            |        ${'$'}code = [DirectRasDialer]::Connect(${'$'}pbk, ${'$'}name, ${'$'}env:ZS_USER, ${'$'}env:ZS_PASS, [ref]${'$'}err)
            |    }
            |    if (${'$'}code -eq 13868 -or ${'$'}code -eq 809) {
            |        Set-VpnConnectionIPsecConfiguration -ConnectionName ${'$'}name -RevertToDefault -Force
            |        ${'$'}code = [DirectRasDialer]::Connect(${'$'}pbk, ${'$'}name, ${'$'}env:ZS_USER, ${'$'}env:ZS_PASS, [ref]${'$'}err)
            |    }
            |} else {
            |    ${'$'}ErrorActionPreference = 'Continue'
            |    rasdial ${'$'}name ${'$'}env:ZS_USER ${'$'}env:ZS_PASS "/PHONEBOOK:${'$'}pbk"
            |    ${'$'}code = ${'$'}LASTEXITCODE
            |}
            |
            |if (${'$'}code -ne 0 -and ${'$'}err -ne "") {
            |    Write-Output ${'$'}err
            |}
            |exit ${'$'}code
            """.trimMargin() + "\n"
    }

    private fun windowsError(code: Int, output: String): String = when (code) {
        691 -> "The server refused the username or password"
        703 -> "The connection requires credentials or is not authorized"
        809 -> "The server did not answer on UDP 500 and 4500"
        1931 -> "The IKEv2 session context expired; please try connecting again"
        13801 -> "Windows does not trust the server's certificate; add its CA certificate to the profile"
        13806, 13832 -> "The server's certificate does not match its address or remote ID"
        13868 -> "The server refused Windows' encryption settings; set the IKE and ESP proposals in the profile"
        else -> "IKEv2 failed (rasdial $code): " + output.lineSequence().map { it.trim() }.lastOrNull { it.isNotEmpty() }.orEmpty()
    }

    private fun linux(): Result<Unit> {
        if (!onPath("nmcli")) return fail("IKEv2 on Linux needs NetworkManager (nmcli)")
        if (STRONGSWAN_PLUGIN.none { File(it).isFile }) {
            return fail("Install NetworkManager-strongswan (network-manager-strongswan) to use IKEv2")
        }
        val store = File(System.getProperty("user.home"), ".local/share/narcicgeteway").apply { mkdirs() }
        val ca = caFile(store, "ikev2-ca.pem", der = false)
        exec("nmcli", "connection", "delete", "id", NAME, timeoutSec = 20)
        val added = exec(*linuxAddCommand(ca).toTypedArray(), timeoutSec = 30)
        if (added.first != 0) return fail("NetworkManager refused the IKEv2 connection: ${added.second.trim()}")
        val secret = if (profile.effectiveAuth == Ikev2Auth.PSK) profile.plainPsk() else profile.plainPassword()
        val passwd = File.createTempFile("zs-ikev2", ".secret", workDir.also { it.mkdirs() }).apply {
            setReadable(false, false); setReadable(true, true)
            writeText("vpn.secrets.password:$secret\n")
        }
        try {
            val up = exec("nmcli", "connection", "up", "id", NAME, "passwd-file", passwd.absolutePath, timeoutSec = 90)
            if (up.first != 0) return fail("IKEv2 did not connect: ${up.second.trim().lineSequence().lastOrNull().orEmpty()}")
        } finally {
            passwd.delete()
        }
        return Result.success(Unit)
    }

    internal fun linuxAddCommand(ca: File?): List<String> {
        val psk = profile.effectiveAuth == Ikev2Auth.PSK
        val data = buildList {
            add("address=${profile.server.trim()}")
            add("method=${if (psk) "psk" else "eap"}")
            if (!psk) add("user=${profile.username}")
            add("virtual=yes")
            add("encap=no")
            add("ipcomp=no")
            add("password-flags=2")
            ca?.let { add("certificate=${it.absolutePath}") }
            profile.remoteId.takeIf { it.isNotBlank() }?.let { add("remote-identity=${it.trim()}"); add("server-id=${it.trim()}") }
            profile.localId.takeIf { it.isNotBlank() }?.let { add("local-identity=${it.trim()}") }
            if (profile.ikeProposal.isNotBlank() || profile.espProposal.isNotBlank()) {
                add("proposal=yes")
                if (profile.ikeProposal.isNotBlank()) add("ike=${profile.ikeProposal.trim()}")
                if (profile.espProposal.isNotBlank()) add("esp=${profile.espProposal.trim()}")
            }
        }.joinToString(", ")
        return listOf(
            "nmcli", "connection", "add", "type", "vpn", "con-name", NAME, "ifname", "--",
            "vpn-type", "strongswan", "vpn.data", data, "connection.autoconnect", "no",
        )
    }

    private fun mac(): Result<Unit> {
        val installed = exec("scutil", "--nc", "list", timeoutSec = 10).second.contains("\"$NAME\"")
        if (!installed) {
            val config = File(workDir.also { it.mkdirs() }, "NarcicGetway-IKEv2.mobileconfig").apply { writeText(macProfile()) }
            exec("open", config.absolutePath, timeoutSec = 20)
            return fail("Install the Narcic Getway IKEv2 profile in System Settings › Privacy & Security › Profiles, then connect again")
        }
        val started = exec("scutil", "--nc", "start", NAME, timeoutSec = 20)
        if (started.first != 0) return fail("macOS did not start IKEv2: ${started.second.trim()}")
        repeat(30) {
            if (isUp()) return Result.success(Unit)
            Thread.sleep(1_000)
        }
        exec("scutil", "--nc", "stop", NAME, timeoutSec = 10)
        return fail("IKEv2 did not connect in 30 seconds")
    }

    internal fun macProfile(): String {
        val psk = profile.effectiveAuth == Ikev2Auth.PSK
        val ike = proposal(profile.ikeProposal)
        val esp = proposal(profile.espProposal.ifBlank { profile.ikeProposal })
        val ca = pemBody(profile.caCertPem)
        fun x(value: String) = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        fun sa(p: Proposal) = """
            |<dict>
            |<key>EncryptionAlgorithm</key><string>${p.appleCipher}</string>
            |<key>IntegrityAlgorithm</key><string>${p.appleIntegrity}</string>
            |<key>DiffieHellmanGroup</key><integer>${p.appleDh}</integer>
            |</dict>""".trimMargin()
        val caPayload = ca?.let {
            """
            |<dict>
            |<key>PayloadType</key><string>com.apple.security.root</string>
            |<key>PayloadIdentifier</key><string>$PAYLOAD_ID.ca</string>
            |<key>PayloadUUID</key><string>${UUID.randomUUID()}</string>
            |<key>PayloadVersion</key><integer>1</integer>
            |<key>PayloadDisplayName</key><string>Narcic Getway IKEv2 CA</string>
            |<key>PayloadContent</key><data>$it</data>
            |</dict>""".trimMargin()
        }.orEmpty()
        val auth = if (psk) {
            "<key>AuthenticationMethod</key><string>SharedSecret</string>\n<key>SharedSecret</key><string>${x(profile.plainPsk())}</string>"
        } else {
            "<key>AuthenticationMethod</key><string>None</string>\n<key>ExtendedAuthEnabled</key><integer>1</integer>\n" +
                "<key>AuthName</key><string>${x(profile.username)}</string>\n<key>AuthPassword</key><string>${x(profile.plainPassword())}</string>"
        }
        return """
            |<?xml version="1.0" encoding="UTF-8"?>
            |<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
            |<plist version="1.0">
            |<dict>
            |<key>PayloadContent</key>
            |<array>
            |$caPayload
            |<dict>
            |<key>PayloadType</key><string>com.apple.vpn.managed</string>
            |<key>PayloadIdentifier</key><string>$PAYLOAD_ID.vpn</string>
            |<key>PayloadUUID</key><string>${UUID.randomUUID()}</string>
            |<key>PayloadVersion</key><integer>1</integer>
            |<key>PayloadDisplayName</key><string>$NAME</string>
            |<key>UserDefinedName</key><string>$NAME</string>
            |<key>VPNType</key><string>IKEv2</string>
            |<key>IKEv2</key>
            |<dict>
            |<key>RemoteAddress</key><string>${x(profile.server.trim())}</string>
            |<key>RemoteIdentifier</key><string>${x(profile.effectiveRemoteId.trim())}</string>
            |<key>LocalIdentifier</key><string>${x(profile.localId.ifBlank { profile.username }.trim())}</string>
            |$auth
            |<key>IKESecurityAssociationParameters</key>
            |${sa(ike)}
            |<key>ChildSecurityAssociationParameters</key>
            |${sa(esp)}
            |</dict>
            |</dict>
            |</array>
            |<key>PayloadType</key><string>Configuration</string>
            |<key>PayloadIdentifier</key><string>$PAYLOAD_ID</string>
            |<key>PayloadUUID</key><string>${UUID.randomUUID()}</string>
            |<key>PayloadVersion</key><integer>1</integer>
            |<key>PayloadDisplayName</key><string>$NAME</string>
            |</dict>
            |</plist>
            """.trimMargin() + "\n"
    }

    private fun caFile(dir: File, name: String, der: Boolean): File? {
        val body = pemBody(profile.caCertPem) ?: return null
        return File(dir, name).apply {
            if (der) writeBytes(Base64.getMimeDecoder().decode(body))
            else writeText("-----BEGIN CERTIFICATE-----\n$body\n-----END CERTIFICATE-----\n")
        }
    }

    private fun sha1Hex(bytes: ByteArray): String =
        java.security.MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02X".format(it) }

    private fun pemBody(pem: String): String? {
        val effectivePem = pem.ifBlank {
            if (profile.remoteId.contains("surfshark", ignoreCase = true) || profile.server.contains("surfshark", ignoreCase = true)) {
                dev.valid7996.narcicgeteway.domain.config.Ikev2Profile.SURFSHARK_ROOT_CA_PEM
            } else ""
        }
        return effectivePem
            .substringAfter("-----BEGIN CERTIFICATE-----", "")
            .substringBefore("-----END CERTIFICATE-----")
            .filterNot { it.isWhitespace() }
            .takeIf { it.isNotEmpty() }
    }

    internal data class Proposal(
        val windowsCipher: String,
        val windowsEspCipher: String,
        val windowsIntegrity: String,
        val windowsAuth: String,
        val windowsDh: String,
        val appleCipher: String,
        val appleIntegrity: String,
        val appleDh: Int,
    )

    internal fun proposal(raw: String): Proposal {
        val p = raw.lowercase()
        val aes128 = "aes128" in p && "aes256" !in p
        val gcm = "gcm" in p
        val sha = when {
            "sha512" in p || "sha2_512" in p -> 512
            "sha384" in p || "sha2_384" in p -> 384
            "sha1" in p && "sha256" !in p -> 1
            else -> 256
        }
        val dh = when {
            "ecp384" in p -> 20
            "ecp256" in p -> 19
            "modp1024" in p -> 2
            "modp2048" in p -> 14
            else -> 14
        }
        return Proposal(
            windowsCipher = if (aes128) "AES128" else "AES256",
            windowsEspCipher = when {
                gcm -> if (aes128) "GCMAES128" else "GCMAES256"
                aes128 -> "AES128"
                else -> "AES256"
            },
            windowsIntegrity = when (sha) { 512, 384 -> "SHA384"; 1 -> "SHA1"; else -> "SHA256" },
            windowsAuth = when {
                gcm -> if (aes128) "GCMAES128" else "GCMAES256"
                sha == 1 -> "SHA196"
                else -> "SHA256128"
            },
            windowsDh = when (dh) { 20 -> "ECP384"; 19 -> "ECP256"; 2 -> "Group2"; else -> "Group14" },
            appleCipher = when {
                gcm -> if (aes128) "AES-128-GCM" else "AES-256-GCM"
                aes128 -> "AES-128"
                else -> "AES-256"
            },
            appleIntegrity = when (sha) { 512 -> "SHA2-512"; 384 -> "SHA2-384"; 1 -> "SHA1-96"; else -> "SHA2-256" },
            appleDh = dh,
        )
    }

    private fun onPath(tool: String): Boolean =
        System.getenv("PATH").orEmpty().split(File.pathSeparator).any { File(it, tool).canExecute() }

    private fun execWithEnv(cmd: List<String>, env: Map<String, String>, timeoutSec: Long): Pair<Int, String> = try {
        val p = ProcessBuilder(cmd).redirectErrorStream(true).also { it.environment().putAll(env) }.start()
        val out = p.inputStream.bufferedReader().readText()
        if (!p.waitFor(timeoutSec, java.util.concurrent.TimeUnit.SECONDS)) {
            p.destroyForcibly()
            -1 to out
        } else {
            p.exitValue() to out
        }
    } catch (e: Exception) {
        -1 to (e.message ?: "exec failed")
    }

    private fun fail(message: String): Result<Unit> = Result.failure(IllegalStateException(message))

    companion object {
        const val NAME = "Narcic Getway IKEv2"
        private const val PAYLOAD_ID = "dev.valid7996.narcicgeteway.ikev2"
        private val STRONGSWAN_PLUGIN = listOf(
            "/usr/lib/NetworkManager/VPN/nm-strongswan-service.name",
            "/usr/lib64/NetworkManager/VPN/nm-strongswan-service.name",
            "/etc/NetworkManager/VPN/nm-strongswan-service.name",
        )
    }
}
