package it.ron1n.tvos.core

import android.util.Log
import it.ron1n.tvos.core.device.DeviceProfileReader
import it.ron1n.tvos.core.log.RotatingLog
import it.ron1n.tvos.core.net.HostFailover
import it.ron1n.tvos.core.net.IPv4FirstDns
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module
import java.io.File
import java.util.concurrent.TimeUnit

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
    single { Json { ignoreUnknownKeys = true } }
}
