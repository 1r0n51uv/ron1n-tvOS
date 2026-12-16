package it.ron1n.tvos.plugins

import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/** Runtime QuickJS e repository di plugin (ADR 0017). La chiave TMDB per i plugin arriva dall'app. */
val pluginsModule = module {
    single { PluginManager(androidContext().filesDir, get(), PluginRuntime(tmdbApiKey = get<PluginConfig>().tmdbApiKey, appVersion = get<PluginConfig>().appVersion), get(), get()) }
}

/** Valori che il modulo `plugins` riceve dall'app (non ha accesso a BuildConfig). */
data class PluginConfig(val tmdbApiKey: String, val appVersion: String)
