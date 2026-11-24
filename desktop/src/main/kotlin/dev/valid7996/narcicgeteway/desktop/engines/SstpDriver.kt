package dev.valid7996.narcicgeteway.desktop.engines

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.desktop.sys.ManagedProcess
import dev.valid7996.narcicgeteway.desktop.sys.ProcessSupervisor
import dev.valid7996.narcicgeteway.domain.config.SstpProfile
import java.io.File
import java.util.Base64
import java.util.concurrent.TimeUnit

class SstpDriver {
    companion object {
        const val WIN_CONN_NAME = "NarcicGetway-SSTP"
    }

    private var linuxProcess: ManagedProcess? = null

    fun connect(profile: SstpProfile, workDir: File = HostOs.workDir("sstp")): Result<Unit> {
        return when (HostOs.current) {
            HostOs.WINDOWS -> connectWindows(profile, workDir)
            HostOs.LINUX -> connectLinux(profile)
            HostOs.MACOS -> Result.failure(IllegalStateException("Native SSTP is not supported on macOS"))
        }
    }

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

    private fun connectWindows(profile: SstpProfile, workDir: File): Result<Unit> {
        workDir.mkdirs()
        val host = profile.serverHost()
        val port = profile.effectivePort()
        val server = if (port != 443) "$host:$port" else host
        val script = """
            ${'$'}ErrorActionPreference = 'Continue'
            ${'$'}connName = '$WIN_CONN_NAME'
            ${'$'}server = '${server.replace("'", "''")}'
            ${'$'}user = [System.Text.Encoding]::UTF8.GetString([System.Convert]::FromBase64String(${'$'}env:NRG_SSTP_USER_B64))
            ${'$'}pass = [System.Text.Encoding]::UTF8.GetString([System.Convert]::FromBase64String(${'$'}env:NRG_SSTP_PASS_B64))

            try { rasdial ${'$'}connName /DISCONNECT 2>&1 | Out-Null } catch {}
            try { Remove-VpnConnection -Name ${'$'}connName -Force -PassThru -ErrorAction SilentlyContinue | Out-Null } catch {}
            Add-VpnConnection -Name ${'$'}connName -ServerAddress ${'$'}server -TunnelType Sstp -AuthenticationMethod MSChapv2 -EncryptionLevel Required -SplitTunneling:${'$'}false -Force -RememberCredential:${'$'}true
            rasdial ${'$'}connName ${'$'}user ${'$'}pass
            exit ${'$'}LASTEXITCODE
        """.trimIndent()
        val file = File(workDir, "sstp-connect.ps1").apply { writeText(script) }
        val p = ProcessBuilder("powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-WindowStyle", "Hidden", "-File", file.absolutePath).apply {
            redirectErrorStream(true)
            environment()["NRG_SSTP_USER_B64"] = Base64.getEncoder().encodeToString(profile.username.toByteArray())
            environment()["NRG_SSTP_PASS_B64"] = Base64.getEncoder().encodeToString(profile.password.toByteArray())
        }.start()
        val out = p.inputStream.bufferedReader().readText()
        val ok = p.waitFor(30, TimeUnit.SECONDS) && p.exitValue() == 0
        out.lines().filter { it.isNotBlank() }.forEach { LogBus.append("I/SSTP $it") }
        return if (ok) Result.success(Unit) else Result.failure(IllegalStateException("SSTP failed: ${out.lines().lastOrNull().orEmpty()}"))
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
