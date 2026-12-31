package it.ron1n.tvos.core

import android.util.Log
import it.ron1n.tvos.core.device.DeviceProfileReader
import it.ron1n.tvos.core.log.RotatingLog
import it.ron1n.tvos.core.net.HostFailover
import it.ron1n.tvos.core.net.IPv4FirstDns
import kotlinx.serialization.json.Json
import okhttp3.Cache
import okhttp3.OkHttpClient
import org.koin.core.qualifier.named
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module
import java.io.File
import java.util.concurrent.TimeUnit

/** Il client con la copia su disco delle risposte. */
val CACHED_HTTP = named("cache")

val coreModule = module {
    single { DeviceProfileReader(androidContext()).read() }
    single { RotatingLog(File(androidContext().filesDir, "logs"), echo = { Log.i("ron1n", it) }) }
    single { HostFailover() }
    single {
        OkHttpClient.Builder()
            // I server di riserva dell'account IPTV: vale per API, guida, diretta e On Demand (ADR 0043).
            .addInterceptor(get<HostFailover>())
            // IPv4 per prima: sulla Fire TV un IPv6 che non risponde faceva aspettare 5-10 s a ogni nuova connessione.
            .dns(IPv4FirstDns())
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }
    // Per schede, ricerca e voti: tiene su disco le risposte finché il server dice che valgono, così riaprire un titolo non le riscarica.
    // Solo per questi: video, guida, account IPTV e aggiornamenti passano dal client normale e non lasciano copie.
    single(CACHED_HTTP) { get<OkHttpClient>().newBuilder().cache(Cache(File(androidContext().cacheDir, "http"), 20L * 1024 * 1024)).build() }
    single { Json { ignoreUnknownKeys = true } }
}
