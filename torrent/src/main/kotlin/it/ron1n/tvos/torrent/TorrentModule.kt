package it.ron1n.tvos.torrent

import it.ron1n.tvos.core.torrent.TorrentEngine
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/** Il motore torrent (ADR 0022). */
val torrentModule = module {
    single<TorrentEngine> { NuvioTorrentEngine(androidContext(), get()) }
}
