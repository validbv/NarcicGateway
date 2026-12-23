package dev.valid7996.narcicgeteway

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.svg.SvgDecoder
import dev.valid7996.narcicgeteway.core.AetherDelayProbe
import dev.valid7996.narcicgeteway.core.RstaSpoofClient
import dev.valid7996.narcicgeteway.data.settings.SettingsRepository
import dev.valid7996.narcicgeteway.core.XrayController
import dev.valid7996.narcicgeteway.data.net.PingService
import dev.valid7996.narcicgeteway.core.platform.LocaleManager
import dev.valid7996.narcicgeteway.di.AppContainer

class NrgSecureApp : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(LocaleManager.wrap(base, SettingsRepository.readLanguageTag(base)))
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        LocaleManager.reassert(SettingsRepository.readLanguageTag(this))
    }

    override fun onCreate() {
        super.onCreate()
        dev.valid7996.narcicgeteway.core.PlatformHttpGuard.install()
        dev.valid7996.narcicgeteway.core.CrashHandler.install(this)
        dev.valid7996.narcicgeteway.platform.AppInfo.versionName = BuildConfig.VERSION_NAME

        container = AppContainer(this)

        XrayController.warmUp(this)
        PingService.rstaSpoofLease = { RstaSpoofClient.lease(this, SettingsRepository(this).settings.value) }
        PingService.aetherTunnel = { profile, measure -> AetherDelayProbe.run(this, profile, measure) }
        PingService.dnsEngineTunnel = { profile, measure ->
            dev.valid7996.narcicgeteway.core.DnsEngineDelayProbe.run(this, profile, SettingsRepository(this).settings.value, measure)
        }
        PingService.sniProbe = { ip, sni ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val res = runCatching { com.therealaleph.mhrv.Native.testSni(ip, sni) }.getOrNull()
                if (res != null && res.contains("\"ok\":true")) {
                    runCatching { org.json.JSONObject(res).optLong("latencyMs", -1L) }.getOrDefault(-1L)
                } else {
                    -1L
                }
            }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.05)
                    .build()
            }
            .components { add(SvgDecoder.Factory()) }
            .build()

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            runCatching { SingletonImageLoader.get(this).memoryCache?.clear() }
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        runCatching { SingletonImageLoader.get(this).memoryCache?.clear() }
    }
}
