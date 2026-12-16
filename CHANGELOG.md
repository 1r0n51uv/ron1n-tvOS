# Changelog

Una sezione per versione, la più nuova in alto (ADR 0011).

## [Non rilasciato]

Fase 1, home in stile Apple TV (ADR 0028).

- Meno zoom: tutto è disegnato su una tela di 1280 dp, quindi su Fire TV testi e riquadri sono più piccoli e non vanno più a capo.
- Banner da bordo a bordo che sfuma nello sfondo, come la Top Shelf.
- La barra a sinistra è nascosta: si apre con ← sul bordo e si chiude con →, Indietro o scegliendo una voce.
- Saluto, orologio e widget stanno sopra il banner e spariscono quando si scende nelle righe.
- La riga col focus sale in cima; le righe scorrono fino al bordo dello schermo.

## [0.1.0] - 2026-12-16

Fase 0, fondamenta.

- Progetto Gradle con i moduli `app`, `core`, `plugins`, `torrent`, `iptv`, solo `armeabi-v7a`.
- L'app si registra come home: schermo vuoto con orologio, tipo di TV e versione.
- Profilo del dispositivo (Fire OS / Google TV / Android TV, modello, Android, RAM, codec video, passthrough audio) scritto in testa al log.
- Log locale degli ultimi 3 giorni, con i crash.
- Aggiornamento dall'app: all'avvio controlla l'ultima release su GitHub e propone di installarla.
- CI a ogni PR, release firmata a ogni tag, issue automatica alle release di tvOS-Launcher e ron1n-tv.
- Italiano di default, inglese di riserva.
