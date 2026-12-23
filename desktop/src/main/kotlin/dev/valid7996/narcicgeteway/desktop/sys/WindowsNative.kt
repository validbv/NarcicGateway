package dev.valid7996.narcicgeteway.desktop.sys

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.WString
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.Shell32
import com.sun.jna.platform.win32.ShellAPI
import com.sun.jna.platform.win32.WinBase
import com.sun.jna.platform.win32.WinNT
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions
import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.ui.servers.CertInspector
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit

internal object WindowsNative {
    private const val INTERNET_OPTION_REFRESH = 37
    private const val INTERNET_OPTION_SETTINGS_CHANGED = 39

    private val CERT_STORE_PROV_SYSTEM_W = Pointer.createConstant(10L)
    private const val CERT_STORE_ENCODING = 0x00010001 // X509_ASN_ENCODING | PKCS_7_ASN_ENCODING
    private const val CERT_SYSTEM_STORE_CURRENT_USER = 0x00010000
    private const val CERT_SYSTEM_STORE_LOCAL_MACHINE = 0x00020000
    private const val CERT_STORE_READONLY_FLAG = 0x00008000
    private const val CERT_STORE_ADD_REPLACE_EXISTING = 3
    private const val CERT_FIND_SHA1_HASH = 0x00010000
    private const val SEE_MASK_NOCLOSEPROCESS = 0x00000040

    private interface WinInetLib : StdCallLibrary {
        fun InternetSetOptionW(
            hInternet: Pointer?,
            dwOption: Int,
            lpBuffer: Pointer?,
            dwBufferLength: Int,
        ): Boolean

        companion object {
            val INSTANCE: WinInetLib by lazy {
                Native.load("wininet", WinInetLib::class.java, W32APIOptions.UNICODE_OPTIONS)
            }
        }
    }

    private interface Crypt32Lib : StdCallLibrary {
        fun CertOpenStore(
            lpszStoreProvider: Pointer?,
            dwMsgAndCertEncodingType: Int,
            hCryptProv: Pointer?,
            dwFlags: Int,
            pvPara: WString,
        ): Pointer?

        fun CertAddEncodedCertificateToStore(
            hCertStore: Pointer,
            dwCertEncodingType: Int,
            pbCertEncoded: ByteArray,
            cbCertEncoded: Int,
            dwAddDisposition: Int,
            ppCertContext: Pointer?,
        ): Boolean

        fun CertFindCertificateInStore(
            hCertStore: Pointer,
            dwCertEncodingType: Int,
            dwFindFlags: Int,
            dwFindType: Int,
            pvFindPara: Pointer,
            pPrevCertContext: Pointer?,
        ): Pointer?

        fun CertFreeCertificateContext(pCertContext: Pointer): Boolean

        fun CertCloseStore(hCertStore: Pointer, dwFlags: Int): Boolean

        companion object {
            val INSTANCE: Crypt32Lib by lazy {
                Native.load("crypt32", Crypt32Lib::class.java, W32APIOptions.UNICODE_OPTIONS)
            }
        }
    }

    @Structure.FieldOrder("cbData", "pbData")
    class CryptHashBlob : Structure() {
        @JvmField var cbData: Int = 0
        @JvmField var pbData: Pointer? = null
    }

    @Structure.FieldOrder(
        "dwSize",
        "szEntryName",
        "szPhoneNumber",
        "szCallbackNumber",
        "szUserName",
        "szPassword",
        "szDomain",
    )
    class RasDialParamsW : Structure() {
        @JvmField var dwSize: Int = 0
        @JvmField var szEntryName: CharArray = CharArray(257)
        @JvmField var szPhoneNumber: CharArray = CharArray(129)
        @JvmField var szCallbackNumber: CharArray = CharArray(129)
        @JvmField var szUserName: CharArray = CharArray(257)
        @JvmField var szPassword: CharArray = CharArray(257)
        @JvmField var szDomain: CharArray = CharArray(16)

        init {
            dwSize = size()
        }
    }

    private interface RasApi32Lib : StdCallLibrary {
        fun RasDialW(
            lpRasDialExtensions: Pointer?,
            lpszPhonebook: WString,
            lpRasDialParams: RasDialParamsW,
            dwNotifierType: Int,
            lpvNotifier: Pointer?,
            lphRasConn: PointerByReference,
        ): Int

        fun RasHangUpW(hRasConn: Pointer): Int

        companion object {
            val INSTANCE: RasApi32Lib by lazy {
                Native.load("rasapi32", RasApi32Lib::class.java, W32APIOptions.UNICODE_OPTIONS)
            }
        }
    }

    fun notifyWinInetProxyChanged(): Boolean {
        if (HostOs.current != HostOs.WINDOWS) return false
        return runCatching {
            val ok1 = WinInetLib.INSTANCE.InternetSetOptionW(null, INTERNET_OPTION_SETTINGS_CHANGED, null, 0)
            val ok2 = WinInetLib.INSTANCE.InternetSetOptionW(null, INTERNET_OPTION_REFRESH, null, 0)
            ok1 && ok2
        }.getOrDefault(false)
    }

    fun parseX509Certificates(pem: String): List<X509Certificate> =
        CertInspector.readCertificates(pem.toByteArray())

    fun isPemTrustedInMachineRoot(pem: String): Boolean {
        if (HostOs.current != HostOs.WINDOWS) return true
        val certs = parseX509Certificates(pem)
        if (certs.isEmpty()) return false
        return certs.all { isCertSha1InStore(sha1Digest(it.encoded), machineStore = true) }
    }

    fun sha1Digest(derBytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-1").digest(derBytes)

    fun isCertSha1InStore(sha1: ByteArray, machineStore: Boolean): Boolean {
        if (HostOs.current != HostOs.WINDOWS || sha1.size != 20) return false
        return runCatching {
            val flags = (if (machineStore) CERT_SYSTEM_STORE_LOCAL_MACHINE else CERT_SYSTEM_STORE_CURRENT_USER) or
                CERT_STORE_READONLY_FLAG
            val hStore = Crypt32Lib.INSTANCE.CertOpenStore(
                CERT_STORE_PROV_SYSTEM_W,
                0,
                null,
                flags,
                WString("Root"),
            ) ?: return false
            try {
                val mem = Memory(sha1.size.toLong()).apply { write(0, sha1, 0, sha1.size) }
                val blob = CryptHashBlob().apply {
                    cbData = sha1.size
                    pbData = mem
                    write()
                }
                val ctx = Crypt32Lib.INSTANCE.CertFindCertificateInStore(
                    hStore,
                    CERT_STORE_ENCODING,
                    0,
                    CERT_FIND_SHA1_HASH,
                    blob.pointer,
                    null,
                )
                if (ctx != null) {
                    Crypt32Lib.INSTANCE.CertFreeCertificateContext(ctx)
                    true
                } else {
                    false
                }
            } finally {
                Crypt32Lib.INSTANCE.CertCloseStore(hStore, 0)
            }
        }.getOrDefault(false)
    }

    private fun addCertToSystemRootStore(derBytes: ByteArray, machineStore: Boolean): Boolean {
        if (HostOs.current != HostOs.WINDOWS) return false
        return runCatching {
            val flags = if (machineStore) CERT_SYSTEM_STORE_LOCAL_MACHINE else CERT_SYSTEM_STORE_CURRENT_USER
            val hStore = Crypt32Lib.INSTANCE.CertOpenStore(
                CERT_STORE_PROV_SYSTEM_W,
                0,
                null,
                flags,
                WString("Root"),
            ) ?: return false
            try {
                Crypt32Lib.INSTANCE.CertAddEncodedCertificateToStore(
                    hStore,
                    CERT_STORE_ENCODING,
                    derBytes,
                    derBytes.size,
                    CERT_STORE_ADD_REPLACE_EXISTING,
                    null,
                )
            } finally {
                Crypt32Lib.INSTANCE.CertCloseStore(hStore, 0)
            }
        }.getOrDefault(false)
    }

    /**
     * Installs every X.509 certificate in [pem] into LocalMachine\Root.
     * LocalMachine\Root is required by Windows IKEEXT service (LocalSystem) and inherited by users.
     * Avoids prompting for elevation when all certificates are already present in LocalMachine\Root.
     */
    fun ensureCaCertTrustedForMachine(pem: String, caFile: File): Boolean {
        if (HostOs.current != HostOs.WINDOWS) return true
        val certs = parseX509Certificates(pem)
        if (certs.isEmpty()) return false

        val missing = mutableListOf<X509Certificate>()
        for (cert in certs) {
            val der = cert.encoded
            val sha1 = sha1Digest(der)
            if (!isCertSha1InStore(sha1, machineStore = true)) {
                if (!addCertToSystemRootStore(der, machineStore = true)) {
                    missing.add(cert)
                }
            }
        }
        if (missing.isEmpty()) return true

        // Request single UAC elevation via built-in System32 certutil.exe using binary DER .cer files.
        val caDir = (caFile.parentFile ?: File(".")).apply { mkdirs() }
        val certutilExe = windowsSystem32Exe("certutil.exe")
        val rc = if (missing.size == 1) {
            val base = caFile.nameWithoutExtension.ifBlank { "ikev2-ca" }
            val derFile = File(caDir, "$base.cer")
            derFile.writeBytes(missing.first().encoded)
            shellExecuteElevateAndWait(
                exePath = certutilExe,
                arguments = "-addstore -f Root \"${derFile.absolutePath}\"",
                workingDir = caDir,
                timeoutMs = 30_000L,
            )
        } else {
            val derFiles = missing.mapIndexed { idx, cert ->
                File(caDir, "ca-root-$idx.cer").apply { writeBytes(cert.encoded) }
            }
            val cmdChain = derFiles.joinToString(" && ") { f ->
                "\"$certutilExe\" -addstore -f Root \"${f.name}\""
            }
            shellExecuteElevateAndWait(
                exePath = windowsSystem32Exe("cmd.exe"),
                arguments = "/c $cmdChain",
                workingDir = caDir,
                timeoutMs = 30_000L,
            )
        }
        if (rc != 0) {
            LogBus.append("W/WindowsNative certutil elevation returned $rc")
        }
        return certs.all { isCertSha1InStore(sha1Digest(it.encoded), machineStore = true) }
    }

    fun rasDial(pbkPath: String, entryName: String, username: String, password: String): Int {
        require(HostOs.current == HostOs.WINDOWS) { "RasDialW is only available on Windows" }
        val params = RasDialParamsW().apply {
            writeWideChars(szEntryName, entryName)
            writeWideChars(szUserName, username)
            writeWideChars(szPassword, password)
        }
        val connRef = PointerByReference()
        val rc = RasApi32Lib.INSTANCE.RasDialW(null, WString(pbkPath), params, 0, null, connRef)
        if (rc != 0) {
            connRef.value?.let { hConn ->
                if (hConn != Pointer.NULL) {
                    runCatching { RasApi32Lib.INSTANCE.RasHangUpW(hConn) }
                }
            }
        }
        return rc
    }

    private fun executeRunAs(exePath: String, arguments: String, workingDir: File?): WinNT.HANDLE? {
        val info = ShellAPI.SHELLEXECUTEINFO().apply {
            cbSize = size()
            fMask = SEE_MASK_NOCLOSEPROCESS
            lpVerb = "runas"
            lpFile = exePath
            lpParameters = arguments
            lpDirectory = workingDir?.absolutePath
            nShow = WinUser.SW_HIDE
        }
        return if (Shell32.INSTANCE.ShellExecuteEx(info)) info.hProcess ?: WinBase.INVALID_HANDLE_VALUE else null
    }

    fun launchElevated(exePath: String, arguments: String, workingDir: File? = null): Boolean {
        if (HostOs.current != HostOs.WINDOWS) return false
        val hProc = executeRunAs(exePath, arguments, workingDir) ?: return false
        if (hProc != WinBase.INVALID_HANDLE_VALUE) {
            Kernel32.INSTANCE.CloseHandle(hProc)
        }
        return true
    }

    fun shellExecuteElevateAndWait(
        exePath: String,
        arguments: String,
        workingDir: File? = null,
        timeoutMs: Long = 30_000L,
    ): Int? {
        if (HostOs.current != HostOs.WINDOWS) return null
        val hProc = executeRunAs(exePath, arguments, workingDir) ?: return null
        if (hProc == WinBase.INVALID_HANDLE_VALUE) return 0
        return try {
            val waitRes = Kernel32.INSTANCE.WaitForSingleObject(hProc, timeoutMs.coerceIn(1000L, 120_000L).toInt())
            if (waitRes != WinBase.WAIT_OBJECT_0) {
                null
            } else {
                val exitCode = IntByReference()
                if (Kernel32.INSTANCE.GetExitCodeProcess(hProc, exitCode)) exitCode.value else null
            }
        } finally {
            Kernel32.INSTANCE.CloseHandle(hProc)
        }
    }

    private fun writeWideChars(dest: CharArray, value: String) {
        dest.fill('\u0000')
        val count = minOf(value.length, dest.size - 1)
        value.toCharArray(dest, 0, 0, count)
    }

    fun windowsPhonebookFile(): File {
        val appData = System.getenv("APPDATA")?.takeIf { it.isNotBlank() }
            ?: File(System.getProperty("user.home"), "AppData\\Roaming").absolutePath
        return File(appData, "Microsoft\\Network\\Connections\\Pbk\\rasphone.pbk")
    }

    fun upsertPbkSection(pbkFile: File, entryName: String, sectionText: String) {
        val existing = if (pbkFile.exists()) pbkFile.readText() else ""
        val pat = Regex("(?ms)^\\[${Regex.escape(entryName)}\\].*?(?=\\r?\\n\\[|\\z)")
        val stripped = pat.replace(existing, "").trimEnd()
        val combined = if (stripped.isEmpty()) sectionText + "\r\n" else stripped + "\r\n\r\n" + sectionText + "\r\n"
        pbkFile.parentFile?.mkdirs()
        pbkFile.writeText(combined)
    }

    const val HOSTS_MARKER = "# NarcicGetway-IKEv2"
    private val helperJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Serializable
    internal data class WindowsHostsJob(
        val action: String, // "set" or "clear"
        val ip: String = "",
        val hostname: String = "",
    )

    private fun windowsRootDir(): String =
        System.getenv("SystemRoot")?.takeIf { it.isNotBlank() }
            ?: System.getenv("WINDIR")?.takeIf { it.isNotBlank() }
            ?: "C:\\Windows"

    private fun windowsSystem32Exe(exeName: String): String {
        val candidate = File(windowsRootDir(), "System32\\$exeName")
        return if (candidate.isFile) candidate.absolutePath else exeName
    }

    fun windowsHostsFile(): File = File(windowsRootDir(), "System32\\drivers\\etc\\hosts")

    fun isProcessElevated(): Boolean = runCatching {
        val p = ProcessBuilder("whoami", "/groups").redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        if (p.waitFor(3, TimeUnit.SECONDS) && p.exitValue() == 0) {
            return@runCatching "S-1-16-12288" in out || ("S-1-5-32-544" in out && "deny only" !in out.lowercase())
        }
        false
    }.getOrDefault(false) || runCatching {
        val p = ProcessBuilder("net", "session").redirectErrorStream(true).start()
        p.waitFor(2, TimeUnit.SECONDS) && p.exitValue() == 0
    }.getOrDefault(false)

    fun resolveSelfHelperCommand(
        flag: String,
        argPath: String,
        workDir: File,
        argFileName: String,
    ): Triple<String, List<String>, String> {
        val appPath = System.getProperty("jpackage.app-path")?.takeIf { it.isNotBlank() }?.let(::File)
        if (appPath != null && appPath.exists()) {
            val args = listOf(flag, argPath)
            val argStr = "\"$flag\" \"$argPath\""
            return Triple(appPath.absolutePath, args, argStr)
        }
        val javaHome = File(System.getProperty("java.home"))
        val javaw = File(javaHome, "bin\\javaw.exe").takeIf { it.exists() }
            ?: File(javaHome, "bin\\java.exe")
        val cp = System.getProperty("java.class.path").orEmpty().replace("\\", "\\\\").replace("\"", "\\\"")
        val jobEscaped = argPath.replace("\\", "\\\\").replace("\"", "\\\"")
        workDir.mkdirs()
        val argFile = File(workDir, argFileName).apply {
            writeText("-cp\n\"$cp\"\ndev.valid7996.narcicgeteway.desktop.MainKt\n$flag\n\"$jobEscaped\"\n")
        }
        val atArg = "@${argFile.absolutePath}"
        return Triple(javaw.absolutePath, listOf(atArg), "\"$atArg\"")
    }

    fun hasManagedHostsEntry(hostsFile: File = windowsHostsFile()): Boolean = runCatching {
        hostsFile.isFile && hostsFile.readLines().any { HOSTS_MARKER in it }
    }.getOrDefault(false)

    internal fun upsertManagedHostsText(existing: String, ip: String, hostname: String): String {
        val eol = if ("\r\n" in existing) "\r\n" else "\n"
        val cleaned = existing.lines().filterNot { HOSTS_MARKER in it }.dropLastWhile { it.isBlank() }
        val entry = "$ip $hostname $HOSTS_MARKER"
        return (cleaned + entry).joinToString(eol) + eol
    }

    internal fun removeManagedHostsText(existing: String): String {
        val eol = if ("\r\n" in existing) "\r\n" else "\n"
        val cleaned = existing.lines().filterNot { HOSTS_MARKER in it }.dropLastWhile { it.isBlank() }
        return if (cleaned.isEmpty()) "" else cleaned.joinToString(eol) + eol
    }

    fun setIkev2HostsMapping(ip: String, hostname: String, workDir: File): Boolean {
        if (HostOs.current != HostOs.WINDOWS) return true
        if (!isSafeIpLiteral(ip) || !isSafeHostname(hostname)) return false
        return runHostsJob(WindowsHostsJob(action = "set", ip = ip.trim(), hostname = hostname.trim()), workDir)
    }

    fun clearIkev2HostsMapping(workDir: File): Boolean {
        if (HostOs.current != HostOs.WINDOWS) return true
        if (!hasManagedHostsEntry()) return true
        return runHostsJob(WindowsHostsJob(action = "clear"), workDir)
    }

    private fun runHostsJob(job: WindowsHostsJob, workDir: File): Boolean {
        workDir.mkdirs()
        val jobFile = File(workDir, "hosts-job.json").apply {
            writeText(helperJson.encodeToString(WindowsHostsJob.serializer(), job))
        }
        return try {
            if (isProcessElevated()) {
                runWindowsHostsHelper(jobFile) == 0
            } else {
                val (exe, _, argStr) = resolveSelfHelperCommand(
                    flag = "--hosts-helper",
                    argPath = jobFile.absolutePath,
                    workDir = workDir,
                    argFileName = "hosts-helper.args",
                )
                shellExecuteElevateAndWait(exe, argStr, workDir, timeoutMs = 30_000L) == 0
            }
        } finally {
            runCatching { jobFile.delete() }
        }
    }

    fun runWindowsHostsHelper(jobFile: File): Int {
        val job = runCatching {
            helperJson.decodeFromString(WindowsHostsJob.serializer(), jobFile.readText())
        }.getOrNull() ?: return 1
        val hosts = windowsHostsFile()
        return runCatching {
            val current = if (hosts.exists()) hosts.readText() else ""
            val updated = when (job.action) {
                "set" -> {
                    if (!isSafeIpLiteral(job.ip) || !isSafeHostname(job.hostname)) return 2
                    upsertManagedHostsText(current, job.ip, job.hostname)
                }
                "clear" -> removeManagedHostsText(current)
                else -> return 3
            }
            if (updated != current) {
                hosts.parentFile?.mkdirs()
                hosts.writeText(updated)
            }
            flushDnsCache()
            0
        }.getOrDefault(1)
    }

    fun flushDnsCache(): Boolean = runQuietCommand(listOf("ipconfig", "/flushdns"), timeoutSec = 4)

    fun trySetWindowsInterfaceMtu(interfaceName: String, mtu: Int): Boolean {
        if (HostOs.current != HostOs.WINDOWS) return false
        return runQuietCommand(
            listOf("netsh", "interface", "ipv4", "set", "subinterface", interfaceName, "mtu=$mtu", "store=active"),
            timeoutSec = 4,
        )
    }

    /**
     * IKEv2 hands out an adapter whose DNS is whatever the server pushed, and when the server pushes
     * nothing the adapter keeps `IpDnsAddress=0.0.0.0`. Windows then has no resolver on the tunnel, so
     * the IP changes while every hostname (YouTube, Telegram, Discord) fails to resolve. Ask the tunnel
     * for the pushed resolvers first and fall back to well-known public ones.
     */
    fun applyIkev2Dns(interfaceName: String, fallback: List<String> = listOf("1.1.1.1", "9.9.9.9")): Boolean {
        if (HostOs.current != HostOs.WINDOWS) return false
        val viaDhcp = runQuietCommand(
            listOf("netsh", "interface", "ipv4", "set", "dnsservers", "name=$interfaceName", "source=dhcp"),
            timeoutSec = 4,
        )
        if (viaDhcp && hasUsableDnsOn(interfaceName)) {
            flushDnsCache()
            return true
        }
        val primary = fallback.firstOrNull() ?: return false
        val applied = runQuietCommand(
            listOf(
                "netsh", "interface", "ipv4", "set", "dnsservers",
                "name=$interfaceName", "source=static", "address=$primary", "register=primary",
            ),
            timeoutSec = 4,
        )
        fallback.drop(1).forEachIndexed { index, dns ->
            runQuietCommand(
                listOf(
                    "netsh", "interface", "ipv4", "add", "dnsservers",
                    "name=$interfaceName", "address=$dns", "index=${index + 2}",
                ),
                timeoutSec = 4,
            )
        }
        flushDnsCache()
        return applied
    }

    private fun hasUsableDnsOn(interfaceName: String): Boolean {
        val dump = runCatching {
            val p = ProcessBuilder("netsh", "interface", "ipv4", "show", "dnsservers", "name=$interfaceName")
                .redirectErrorStream(true)
                .start()
            p.inputStream.bufferedReader().readText().also { p.waitFor(4, TimeUnit.SECONDS) }
        }.getOrDefault("")
        return Regex("""\b(?:\d{1,3}\.){3}\d{1,3}\b""").containsMatchIn(dump) &&
            !dump.contains("0.0.0.0")
    }

    private fun runQuietCommand(cmd: List<String>, timeoutSec: Long): Boolean = runCatching {
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        p.inputStream.bufferedReader().readText()
        p.waitFor(timeoutSec, TimeUnit.SECONDS) && p.exitValue() == 0
    }.getOrDefault(false)

    internal fun isSafeIpLiteral(ip: String): Boolean {
        val t = ip.trim()
        return Regex("^\\d{1,3}(\\.\\d{1,3}){3}$").matches(t) ||
            Regex("^[0-9a-fA-F:]+$").matches(t)
    }

    internal fun isSafeHostname(host: String): Boolean =
        Regex("^[a-zA-Z0-9.-]{1,253}$").matches(host.trim())
}
