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
import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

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

    fun parseX509Certificates(pem: String): List<X509Certificate> = runCatching {
        val cf = CertificateFactory.getInstance("X.509")
        cf.generateCertificates(pem.byteInputStream()).mapNotNull { it as? X509Certificate }
    }.getOrDefault(emptyList())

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
     * Installs every X.509 certificate in [pem] into CurrentUser\Root and LocalMachine\Root.
     * LocalMachine\Root is required by Windows IKEEXT service (LocalSystem).
     * Avoids prompting for elevation when all certificates are already present in LocalMachine\Root.
     */
    fun ensureCaCertTrustedForMachine(pem: String, caFile: File): Boolean {
        if (HostOs.current != HostOs.WINDOWS) return true
        val certs = parseX509Certificates(pem)
        if (certs.isEmpty()) return false

        var allInMachine = true
        for (cert in certs) {
            val der = cert.encoded
            val sha1 = sha1Digest(der)
            if (!isCertSha1InStore(sha1, machineStore = false)) {
                addCertToSystemRootStore(der, machineStore = false)
            }
            if (!isCertSha1InStore(sha1, machineStore = true)) {
                if (!addCertToSystemRootStore(der, machineStore = true)) {
                    allInMachine = false
                }
            }
        }
        if (allInMachine) return true

        // Request single UAC elevation via built-in certutil.exe (no PowerShell needed)
        caFile.parentFile?.mkdirs()
        caFile.writeText(pem)
        val rc = shellExecuteElevateAndWait(
            exePath = "certutil.exe",
            arguments = "-addstore -f Root \"${caFile.absolutePath}\"",
            workingDir = caFile.parentFile,
            timeoutMs = 30_000L,
        )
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
}
