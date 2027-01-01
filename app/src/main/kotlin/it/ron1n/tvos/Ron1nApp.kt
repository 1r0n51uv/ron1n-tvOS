package it.ron1n.tvos

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import okhttp3.OkHttpClient
import it.ron1n.tvos.core.coreModule
import it.ron1n.tvos.core.device.DeviceProfile
import it.ron1n.tvos.core.log.RotatingLog
import it.ron1n.tvos.iptv.iptvModule
import it.ron1n.tvos.plugins.pluginsModule
import it.ron1n.tvos.torrent.torrentModule
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

/** Tutti i moduli Koin, uno per modulo Gradle (ADR 0005). */
val allModules = listOf(coreModule, pluginsModule, torrentModule, iptvModule, appModule)

class Ron1nApp : Application() {

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLocale.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@Ron1nApp)
            modules(allModules)
        }
        it.ron1n.tvos.ui.Fonts.use(this, get<it.ron1n.tvos.settings.AppSettings>().current.font)
        AppLocale.zoom = get<it.ron1n.tvos.settings.AppSettings>().current.uiZoom
        // Overscan: su molte TV i bordi sono tagliati; tutte le schermate (tranne video e salvaschermo) si rimpiccioliscono un poco, con bordo nero.
        registerActivityLifecycleCallbacks(object : android.app.Application.ActivityLifecycleCallbacks {
            private var started = 0
            override fun onActivityStarted(a: android.app.Activity) {
                started++
                if (a is it.ron1n.tvos.player.PlayerActivity || a is it.ron1n.tvos.screensaver.ScreensaverActivity) return
                val k = get<it.ron1n.tvos.settings.AppSettings>().current.safeMargin / 100f
                val v = a.window.decorView
                v.scaleX = k; v.scaleY = k
                a.window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF000000.toInt()))
            }
            // Interfaccia alla frequenza più alta che lo schermo offre alla stessa risoluzione (120 Hz dove c'è): scorrimenti più fluidi.
            // Il player no: lì conta la frequenza del video.
            override fun onActivityCreated(a: android.app.Activity, b: android.os.Bundle?) {
                if (a is it.ron1n.tvos.player.PlayerActivity) return
                runCatching {
                    @Suppress("DEPRECATION") val d = a.windowManager.defaultDisplay ?: return@runCatching
                    val cur = d.mode
                    val best = d.supportedModes.filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }.maxByOrNull { it.refreshRate } ?: return@runCatching
                    if (best.refreshRate > cur.refreshRate + 1f) a.window.attributes = a.window.attributes.apply { preferredDisplayModeId = best.modeId }
                }
            }
            override fun onActivityResumed(a: android.app.Activity) {}
            override fun onActivityPaused(a: android.app.Activity) {}
            override fun onActivityStopped(a: android.app.Activity) {
                started--
                if (started == 0 && !a.isChangingConfigurations) it.ron1n.tvos.firetv.HomeFixService.appLeft()
            }
            override fun onActivitySaveInstanceState(a: android.app.Activity, b: android.os.Bundle) {}
            override fun onActivityDestroyed(a: android.app.Activity) {}
        })
        get<it.ron1n.tvos.plugins.PluginManager>().enabled = get<it.ron1n.tvos.settings.AppSettings>().current.pluginsOn
        val log = get<RotatingLog>()
        val profile = get<DeviceProfile>()
        log.start(listOf("ron1n-tvOS ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})") + profile.describe())
        // Immagini con Coil (ADR 0006): cache in memoria di circa 40 MB, rete con lo stesso OkHttp.
        val http = get<OkHttpClient>()
        SingletonImageLoader.setSafe { ctx ->
            ImageLoader.Builder(ctx)
                .components { add(OkHttpNetworkFetcherFactory(callFactory = { http })) }
                .memoryCache { MemoryCache.Builder().maxSizeBytes(40L * 1024 * 1024).build() }
                .crossfade(true)
                .build()
        }
        MainWatchdog.start(log)
        get<it.ron1n.tvos.firetv.HomeKeeper>().start()
        get<it.ron1n.tvos.firetv.AdbKeeper>().start()
        // Lo sfondo personalizzato non c'è più (0.25.0): si libera il posto della sua immagine.
        Thread { java.io.File(filesDir, "sfondo").deleteRecursively() }.apply { priority = Thread.MIN_PRIORITY }.start()
        Thread.setDefaultUncaughtExceptionHandler(CrashLogger(log, Thread.getDefaultUncaughtExceptionHandler()))
    }
}

/** Scrive i crash nel log locale prima di lasciarli al sistema. */
private class CrashLogger(
    private val log: RotatingLog,
    private val next: Thread.UncaughtExceptionHandler?,
) : Thread.UncaughtExceptionHandler {
    override fun uncaughtException(t: Thread, e: Throwable) {
        // Scrittura diretta: il thread del log potrebbe non fare in tempo prima della chiusura.
        runCatching { log.crash(t.name, e) }
        next?.uncaughtException(t, e)
    }
}
