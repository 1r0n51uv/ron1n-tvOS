# Decisioni di progetto (ADR)

Un ADR (Architecture Decision Record) è una nota breve: **contesto, decisione, conseguenze**. Si scrive una volta e non si riscrive: se una decisione cambia, si aggiunge un nuovo ADR che la sostituisce e si segna il vecchio come "Superato".

Tutte le decisioni qui sotto sono state prese il 2026-12-16 con un giro di domande, sezione per sezione.

| # | Titolo | Sezione |
|---|---|---|
| [0001](0001-piattaforma-e-budget.md) | Piattaforma e budget di memoria | 0 Fondamenta |
| [0002](0002-riscrittura-riuso-licenza.md) | Riscrittura da zero, riuso dai fork, GPL-3.0 | 0 Fondamenta |
| [0003](0003-kotlin-e-view.md) | Kotlin con le View classiche | 0 Fondamenta |
| [0004](0004-moduli.md) | Moduli Gradle | 0 Fondamenta |
| [0005](0005-koin.md) | Dependency injection con Koin | 0 Fondamenta |
| [0006](0006-librerie-di-base.md) | Una libreria per tipo | 0 Fondamenta |
| [0007](0007-profilo-dispositivo.md) | Profilo dispositivo e fix Fire TV | 0 Fondamenta |
| [0008](0008-app-launcher.md) | L'app è il launcher | 0 Fondamenta |
| [0009](0009-sync-file-json.md) | Sync con un file JSON | 0 Fondamenta |
| [0010](0010-lingua.md) | Italiano principale, inglese di riserva | 0 Fondamenta |
| [0011](0011-rilascio-updater.md) | Rilascio da GitHub e updater in-app | 0 Fondamenta |
| [0012](0012-seguire-i-fork.md) | Seguire le novità dei fork (ritirato) | 0 Fondamenta |
| [0013](0013-home-ibrida-banner.md) | Home ibrida con banner e layout da provare | 1 Home |
| [0014](0014-sfondi-e-stili.md) | Sfondo dinamico e stili delle superfici | 1 Home |
| [0015](0015-widget-e-dati.md) | Widget dell'MVP e aggiornamento dei dati | 1 Home |
| [0016](0016-addon-e-metadati.md) | Addon Stremio e metadati da TMDB | 2 Contenuti |
| [0017](0017-plugin-js.md) | Plugin JS compatibili Nuvio su QuickJS | 2 Contenuti |
| [0018](0018-ricerca-fonti-e-ricerca.md) | Ricerca delle fonti e ricerca unica | 2 Contenuti |
| [0019](0019-player.md) | Player ExoPlayer con decoder ffmpeg | 3 Player |
| [0020](0020-skip-e-prossimo-episodio.md) | Salta intro e prossimo episodio | 3 Player |
| [0021](0021-audio-e-sottotitoli.md) | Regole di audio e sottotitoli | 3 Player |
| [0022](0022-torrent.md) | Torrent con libtorrent4j | 6 Torrent |
| [0023](0023-iptv.md) | IPTV: M3U, Xtream, mini guida | 4 IPTV |
| [0024](0024-continua-preferiti-in-arrivo.md) | Continua a guardare, Preferiti, In arrivo | 5 Libreria |
| [0025](0025-impostazioni-e-log.md) | Impostazioni e log | 5 Libreria |
| [0026](0026-convivenza-con-tvos-launcher.md) | Per ora convive con tvOS-Launcher | 1 Home |
| [0027](0027-cache-widget-su-file.md) | Copia dei widget su file JSON | 1 Home |
| [0028](0028-home-stile-apple-tv.md) | Home in stile Apple TV | 1 Home |
| [0029](0029-impostazioni-a-due-livelli-e-liquid-glass.md) | Impostazioni a due livelli e Liquid Glass di default | 1 Home |
| [0030](0030-qr-e-pagina-dal-telefono.md) | QR e pagina sul telefono | 2 Contenuti |
| [0031](0031-layout-definitivo-e-libreria.md) | Layout definitivo della home e libreria | 5 Libreria |
| [0032](0032-ridisegno-stile-apple-e-nuvio.md) | Ridisegno: grafica Apple, contenuti e player come Nuvio | 0.9 |
| [0033](0033-account-nuvio.md) | Account Nuvio: addon, plugin e libreria non si gestiscono qui | 0.10 |
| [0034](0034-una-sola-home-e-un-solo-player.md) | Una sola home (template moderno) e un solo player (Liquid Glass) | 0.15.7 |
| [0035](0035-righe-e-pagine-dai-cataloghi-degli-addon.md) | Righe della Home e pagine Film e Serie dai cataloghi degli addon | 0.17.0 |
| [0036](0036-carosello-in-film-e-serie.md) | Il carosello passa a Film e Serie; la Home parte da «Continua a guardare» | 0.18.0 |
| [0037](0037-pagina-sport.md) | Pagina Sport: aspetto di ron1n-tv, dati del widget di tvOS-Launcher | 0.18.0 |
| [0038](0038-widget-calcio.md) | Widget calcio con più informazioni e i colori delle squadre | 0.18.1 |
| [0039](0039-canali-delle-partite.md) | Pagina Sport con classifica e canali delle partite | 0.18.2 |
| [0040](0040-giornate-e-turni.md) | Le partite per giornata o turno | 0.18.3 |
| [0041](0041-home-di-sistema.md) | ron1n tvOS come home di sistema | 0.18.5 |
| [0042](0042-forza-tasto-home.md) | «Forza tasto Home» su tutte le TV | non rilasciato |
| [0043](0043-diretta-affidabile.md) | Diretta che si riprende da sola, guida intera, server di riserva | 0.21 |
| [0044](0044-anteprime-della-barra.md) | Anteprime sulla barra di avanzamento | 0.21 |
| [0045](0045-highlights.md) | Highlights da una fonte sostituibile (YouTube) | 0.21 |
| [0046](0046-tempi-dall-audio.md) | Tempi della sigla dall'audio (scartata) | 0.21 |
| [0047](0047-tempi-per-durata.md) | Tempi dei salti scelti per durata del video | 0.21 |
| [0048](0048-in-arrivo-e-nuovi-episodi.md) | In arrivo e Nuovi episodi | 0.21 |
| [0049](0049-sigla-riconosciuta-mentre-si-guarda.md) | Sigla riconosciuta dall'audio mentre si guarda | 0.21 |
| [0050](0050-ron1n-metadata-unico-fornitore.md) | ron1n Metadata, unico fornitore di film e serie | 0.22 |
| [0051](0051-pannello-di-casa.md) | Il pannello di casa vede cosa va in onda e fa partire un titolo | non rilasciato |
| [0052](0052-abbinamenti-degli-anime.md) | Gli abbinamenti degli anime da Fribb/anime-lists, non da ARM | 0.23.3 |
| [0053](0053-righe-e-caroselli-da-ron1n-metadata.md) | Righe, caroselli e salvaschermo solo da ron1n Metadata | 0.24 |
| [0055](0055-tasto-home-che-si-riaccende.md) | Il servizio del tasto Home si riaccende da solo | 0.25.2 |
| [0056](0056-ricontrollo-del-tasto-home.md) | Dopo ogni pressione di Home si ricontrolla chi è davanti | 0.25.3 |
| [0057](0057-debug-adb-acceso.md) | Il Debug ADB resta acceso per il pannello di casa | 0.25.4 |

Escluso di proposito: debrid, Usenet, VPN, registrazioni, multiview, debloater, mappatura tasti, App Lock, Trakt, Simkl, watch party, account Stremio, temi colorati (dopo l'MVP).
