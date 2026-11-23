package dev.valid7996.narcicgeteway.desktop.core

import dev.valid7996.narcicgeteway.domain.config.AetherCommands
import dev.valid7996.narcicgeteway.domain.config.AetherExitJson
import dev.valid7996.narcicgeteway.domain.config.AetherProfile
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Runs one Aether profile with the real Aether core (the Rust program the Android app ships as libaether.so).
 *
 * Until now the desktop app did not run Aether at all: it built a plain sing-box WireGuard outbound out of
 * placeholder keys, so the app said "connected" and nothing worked. This starts the core the same way the Android
 * app does: registers the WARP identity it needs the first time, starts the Xray exit proxy when the profile has
 * one, runs the core on a loopback SOCKS port and calls it ready only once that port answers (and, for Psiphon,
 * once the core says Psiphon has a tunnel). If the core is not bundled in the build it says so instead of faking.
 */
internal class DesktopAether(
    private val profile: AetherProfile,
    private val workDir: File,
    private val socksPort: Int,
) {
    @Volatile private var process: Process? = null
    @Volatile private var exitProxy: XrayCore? = null
    @Volatile private var readyWord = false
    @Volatile var stopped = false
        private set
    private val recent = ArrayDeque<String>()

    val isRunning: Boolean get() = process?.isAlive == true

    val lastOutput: String get() = synchronized(recent) { recent.joinToString("\n") }

    /** Null once the core is up on [socksPort]; otherwise the reason it is not. Blocks until one or the other. */
    fun start(): String? {
        workDir.mkdirs()
        val binary = BundledBinary.extract(workDir, "aether", "aether.exe")
            ?: return "The Aether core is not part of this desktop build. Build it with .github/workflows/aether-native.yml " +
                "(job aether-desktop) and put it in desktop/src/main/resources/bin/<os>/aether."

        val capabilities = capabilitiesOf(binary)

        // The WARP identity the protocol needs; the first run registers it.
        val missing = AetherIdentityFiles.filesOf(profile.protocol).filter { AetherIdentityFiles.read(File(workDir, it)) == null }
        if (missing.isNotEmpty()) {
            DesktopLog.i(TAG, "no WARP identity yet (${missing.joinToString()}); registering")
            val upstream = startExitProxy()
            val registered = register(binary, upstream)
            if (stopped) return "stopped"
            if (!registered) {
                stopExitProxy()
                return "The WARP identity could not be registered. Check the log above; the registration needs a network " +
                    "path to Cloudflare, so set the exit proxy or the API address of the profile if it is blocked."
            }
        }

        var arguments = AetherCommands.withInfoLines(AetherCommands.runArguments(profile, socksPort))
        arguments = AetherCommands.withShippedList(arguments, null)
        arguments = AetherCommands.withOverlay(arguments, null)
        arguments = adapt(arguments, capabilities)

        val port = AetherCommands.listenerPortOf(arguments) ?: socksPort
        val needsWord = AetherCommands.readyNeedsWord(arguments)

        if (AetherCommands.UPSTREAM !in arguments) {
            startExitProxy()?.let { arguments = arguments + listOf(AetherCommands.UPSTREAM, "socks5://127.0.0.1:$it") }
        }

        DesktopLog.i(TAG, "starting: ${arguments.joinToString(" ")}")
        val started = try {
            spawn(binary, arguments)
        } catch (e: Exception) {
            stopExitProxy()
            return "The Aether core could not be started: ${e.message}"
        }
        process = started

        val deadline = System.nanoTime() + READY_TIMEOUT_MS * 1_000_000
        while (System.nanoTime() < deadline) {
            if (stopped) return "stopped"
            if (!started.isAlive) {
                stopExitProxy()
                return "The Aether core stopped (exit code ${runCatching { started.exitValue() }.getOrNull()}). " +
                    lastOutput.lines().lastOrNull().orEmpty()
            }
            if ((!needsWord || readyWord) && XrayCore.answersSocks(port)) {
                DesktopLog.i(TAG, "ready on 127.0.0.1:$port")
                return null
            }
            try { Thread.sleep(300) } catch (_: InterruptedException) { return "stopped" }
        }
        stop()
        return "The Aether core did not come up within ${READY_TIMEOUT_MS / 1000} seconds. ${lastOutput.lines().lastOrNull().orEmpty()}"
    }

    /** Calls [callback] with the exit code when the core ends on its own. */
    fun onExit(callback: (Int) -> Unit) {
        val running = process ?: return
        Thread({
            val code = runCatching { running.waitFor() }.getOrDefault(-1)
            if (!stopped && process === running) callback(code)
        }, "aether-exit-watch").apply { isDaemon = true; start() }
    }

    fun stop() {
        stopped = true
        val running = process
        process = null
        if (running != null) XrayCore.stopProcess(running)
        stopExitProxy()
    }

    // ------------------------------------------------------------------ pieces

    private fun spawn(binary: File, arguments: List<String>): Process {
        val builder = ProcessBuilder(listOf(binary.absolutePath) + arguments)
            .directory(workDir)
            .redirectErrorStream(true)
        builder.environment().putAll(environment())
        val started = builder.start()
        DesktopLog.pipe(TAG, started.inputStream) { line ->
            synchronized(recent) {
                recent.addLast(line)
                while (recent.size > RECENT_LINES) recent.removeFirst()
            }
            if (AetherCommands.isReadyWord(line)) readyWord = true
        }
        return started
    }

    private fun environment(): Map<String, String> {
        val tmp = File(System.getProperty("java.io.tmpdir"), "narcicgeteway/aether-tmp").apply { mkdirs() }
        return mutableMapOf(
            "HOME" to workDir.absolutePath,
            "TMPDIR" to tmp.absolutePath,
            "AETHER_CONFIG" to File(workDir, AetherIdentityFiles.BASE_FILE).absolutePath,
            "AETHER_MASQUE_CONFIG" to File(workDir, AetherIdentityFiles.MASQUE_FILE).absolutePath,
            "AETHER_WG_CONFIG" to File(workDir, AetherIdentityFiles.WIREGUARD_FILE).absolutePath,
        ).apply {
            if (Os.current == Os.WINDOWS) put("USERPROFILE", workDir.absolutePath)
            // The Psiphon client the desktop app already ships, for profiles that carry Psiphon.
            BundledBinary.extract(workDir, "psiphon", "psiphon.exe")?.let { put("AETHER_PSIPHON_BIN", it.absolutePath) }
        }
    }

    /** The Xray exit proxy of the profile, if it has one. Returns the loopback port it listens on. */
    private fun startExitProxy(): Int? {
        exitProxy?.let { return AetherExitJson.EXIT_SOCKS_PORT }
        val json = runCatching {
            AetherExitJson.exitConfig(profile.finalMask, profile.dialMode, profile.targetStrategy)
        }.getOrNull() ?: return null
        val core = XrayCore(workDir)
        if (!core.start(json)) return null
        if (!core.awaitSocks(AetherExitJson.EXIT_SOCKS_PORT, 8_000)) {
            core.stop()
            DesktopLog.w(TAG, "the exit proxy did not open its port; going on without it")
            return null
        }
        exitProxy = core
        DesktopLog.i(TAG, "exit proxy on 127.0.0.1:${AetherExitJson.EXIT_SOCKS_PORT}")
        return AetherExitJson.EXIT_SOCKS_PORT
    }

    private fun stopExitProxy() {
        exitProxy?.stop()
        exitProxy = null
    }

    private fun register(binary: File, upstreamPort: Int?): Boolean {
        var arguments = AetherCommands.keysArguments(
            AetherCommands.KeysRequest(kind = AetherProfile.registerKindOf(profile.protocol)),
        )
        if (upstreamPort != null) arguments = arguments + listOf(AetherCommands.UPSTREAM, "socks5://127.0.0.1:$upstreamPort")
        val registered = Regex("""identities ready: \S""")
        return try {
            val p = spawnForRegistration(binary, arguments)
            var done = false
            val reader = Thread {
                runCatching {
                    p.inputStream.bufferedReader().forEachLine { raw ->
                        val line = raw.trim()
                        if (line.isNotEmpty()) {
                            DesktopLog.write(DesktopLog.levelOf(line), TAG, line)
                            if (registered.containsMatchIn(line)) done = true
                        }
                    }
                }
            }.apply { isDaemon = true; start() }
            val end = System.nanoTime() + REGISTER_TIMEOUT_MS * 1_000_000
            while (System.nanoTime() < end && !done && !stopped && p.isAlive) Thread.sleep(250)
            if (p.isAlive) XrayCore.stopProcess(p)
            reader.join(2_000)
            done
        } catch (e: Exception) {
            DesktopLog.e(TAG, "registration failed to run: ${e.message}")
            false
        }
    }

    private fun spawnForRegistration(binary: File, arguments: List<String>): Process {
        val builder = ProcessBuilder(listOf(binary.absolutePath) + arguments).directory(workDir).redirectErrorStream(true)
        builder.environment().putAll(environment())
        return builder.start()
    }

    private fun capabilitiesOf(binary: File): String = runCatching {
        val p = ProcessBuilder(binary.absolutePath, "--help").directory(workDir).redirectErrorStream(true).start()
        val text = p.inputStream.bufferedReader().readText()
        p.waitFor(10, TimeUnit.SECONDS)
        text
    }.getOrDefault("")

    /** Drops the flags this core build does not know, so an older core still starts the profile. */
    private fun adapt(arguments: List<String>, help: String): List<String> {
        if (help.isBlank()) return arguments
        var out = arguments
        val optional = listOf(
            AetherCommands.MASQUE_SNI, AetherCommands.API_ADDRESS, AetherCommands.API_SNI, AetherCommands.API_HOST,
            AetherCommands.ENROLL_ADDRESS, AetherCommands.GOOL_PEER, AetherCommands.TOR_BIND, AetherCommands.PSIPHON_BIND,
        )
        for (flag in optional) {
            if (flag in out && flag !in help) {
                DesktopLog.w(TAG, "this core does not know $flag; leaving it out")
                out = AetherCommands.withoutOption(out, flag)
            }
        }
        return out
    }

    private companion object {
        const val TAG = "Aether"
        const val RECENT_LINES = 12
        const val READY_TIMEOUT_MS = 5 * 60_000L
        const val REGISTER_TIMEOUT_MS = 4 * 60_000L
    }
}

/** The files the core keeps its WARP identities in (the same names the Android app uses). */
internal object AetherIdentityFiles {
    const val BASE_FILE = "aether.toml"
    const val MASQUE_FILE = "aether-masque.toml"
    const val MASQUE_INNER_FILE = "aether-masque-secondary.toml"
    const val WIREGUARD_FILE = "aether-wg.toml"
    const val WIREGUARD_INNER_FILE = "aether-wg-secondary.toml"
    const val MASQUE_GOOL_FILE = "aether-masque-gool.toml"

    fun filesOf(protocol: String): List<String> = when (protocol) {
        AetherProfile.PROTO_MASQUE -> listOf(MASQUE_FILE)
        AetherProfile.PROTO_WG -> listOf(WIREGUARD_FILE)
        AetherProfile.PROTO_GOOL -> listOf(WIREGUARD_FILE, WIREGUARD_INNER_FILE)
        AetherProfile.PROTO_MIM -> listOf(MASQUE_FILE, MASQUE_INNER_FILE)
        AetherProfile.PROTO_WG_OVER_MASQUE -> listOf(MASQUE_FILE, MASQUE_GOOL_FILE)
        else -> listOf(WIREGUARD_FILE)
    }

    private val deviceId = Regex("""^device_id\s*=\s*"([^"]+)"$""")

    /** The device id of an identity file, or null when the file is missing or holds none. */
    fun read(file: File): String? = runCatching {
        if (!file.isFile) null
        else file.readLines().map { it.trim() }.firstNotNullOfOrNull { deviceId.matchEntire(it)?.groupValues?.get(1) }?.takeIf { it.isNotBlank() }
    }.getOrNull()
}
