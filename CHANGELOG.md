# Changelog

Una sezione per versione, la più nuova in alto (ADR 0011).

## [0.1.0] - 2026-12-16

Fase 0, fondamenta.

- Progetto Gradle con i moduli `app`, `core`, `plugins`, `torrent`, `iptv`, solo `armeabi-v7a`.
- L'app si registra come home: schermo vuoto con orologio, tipo di TV e versione.
- Profilo del dispositivo (Fire OS / Google TV / Android TV, modello, Android, RAM, codec video, passthrough audio) scritto in testa al log.
- Log locale degli ultimi 3 giorni, con i crash.
- Aggiornamento dall'app: all'avvio controlla l'ultima release su GitHub e propone di installarla.
- CI a ogni PR, release firmata a ogni tag, issue automatica alle release di tvOS-Launcher e ron1n-tv.
- Italiano di default, inglese di riserva.
