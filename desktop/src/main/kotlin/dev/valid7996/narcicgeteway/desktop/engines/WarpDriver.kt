package dev.valid7996.narcicgeteway.desktop.engines

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.desktop.sys.EngineWorkspace
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.desktop.sys.PortAllocator
import dev.valid7996.narcicgeteway.domain.config.PsiphonProfile
import dev.valid7996.narcicgeteway.domain.config.WarpProfile
import dev.valid7996.narcicgeteway.domain.warp.WarpEngineHost
import dev.valid7996.narcicgeteway.domain.warp.WarpRuntime
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class WarpDriver {
    @Volatile
    private var session: WarpEngineHost.RunningSession? = null

    private val psiphonDriver = PsiphonDriver()
    private val stopping = AtomicBoolean(false)

    @Volatile
    private var psiphonChained = false

    fun installHost() {
        WarpEngineHost.install(
            binaryProvider = { EngineWorkspace.extractBinary("warp") },
            workDirProvider = { HostOs.workDir("warp") },
        )
    }

    fun isAvailable(): Boolean {
        installHost()
        return WarpEngineHost.isBinaryAvailable()
    }

    fun start(profile: WarpProfile, preferredSocksPort: Int): Result<Int> {
        stop()
        stopping.set(false)
        installHost()
        if (!WarpEngineHost.isBinaryAvailable()) {
            return Result.failure(IllegalStateException(WarpEngineHost.MSG_MISSING_BINARY))
        }

        val effective = WarpRuntime.effectiveProfile(profile)
        val chain = effective.isChainExit
        psiphonChained = chain
        val warpPort = if (chain) PortAllocator.allocateTcp() else PortAllocator.allocateTcp(preferred = preferredSocksPort)

        val started = runBlocking {
            WarpEngineHost.startSession(
                profileSettings = effective,
                socksPort = warpPort,
                throughPsiphon = chain,
                stopSignal = { stopping.get() },
            )
        }.getOrElse { err ->
            return Result.failure(err)
        }
        session = started

        if (!chain) {
            LogBus.append("I/warp Cloudflare WARP SOCKS listening on $warpPort")
            return Result.success(warpPort)
        }

        val psiSocks = PortAllocator.allocateTcp(preferred = preferredSocksPort)
        val psiHttp = PortAllocator.allocateTcp(preferred = psiSocks + 1)
        val psiRes = psiphonDriver.start(
            profile = PsiphonProfile(country = effective.normalizedCountry()),
            preferredSocksPort = psiSocks,
            preferredHttpPort = psiHttp,
            upstreamSocksPort = warpPort,
        )
        return psiRes.fold(
            onSuccess = { (boundSocks, _) ->
                LogBus.append("I/warp WARP -> Psiphon SOCKS listening on $boundSocks")
                Result.success(boundSocks)
            },
            onFailure = { err ->
                stop()
                Result.failure(err)
            },
        )
    }

    fun currentBypassHosts(): Set<String> {
        val peerHost = session?.peerRef?.get().orEmpty()
            .removePrefix("[")
            .substringBefore("]:")
            .let { if (it.count { c -> c == ':' } == 1) it.substringBefore(':') else it }
            .trim()
        return buildSet {
            if (peerHost.isNotBlank()) add(peerHost)
        }
    }

    fun isAlive(): Boolean {
        val outerAlive = session?.isAlive() == true
        return outerAlive && (!psiphonChained || psiphonDriver.isAlive())
    }

    fun stop() {
        stopping.set(true)
        psiphonDriver.stop()
        session?.stop()
        session = null
    }
}
