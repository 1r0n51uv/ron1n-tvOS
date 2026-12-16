# Piano a fasi (MVP)

Ogni fase finisce con un APK che si installa e si usa sulla TV, e con una misura di memoria. Una fase non parte finché la precedente non è "fatta quando".

| Fase | Cosa | ADR |
|---|---|---|
| [0](fase-0-fondamenta.md) | Fondamenta: progetto, moduli, CI, profilo dispositivo, log | 0001-0012 |
| [1](fase-1-home.md) | Home: launcher, banner, dock, widget, sfondi | 0008, 0013-0015 |
| [2](fase-2-contenuti.md) | Contenuti: TMDB, addon, plugin JS, dettaglio, ricerca | 0016-0018 |
| [3](fase-3-player.md) | Player: ExoPlayer, skip, prossimo episodio, sottotitoli | 0019-0021 |
| [4](fase-4-iptv.md) | IPTV: M3U, Xtream, mini guida, VOD | 0023 |
| [5](fase-5-libreria-impostazioni.md) | Continua a guardare, Preferiti, In arrivo, impostazioni, sync | 0009, 0024, 0025 |
| [6](fase-6-torrent.md) | Torrent: libtorrent4j e streaming locale (ultima fase, per scelta) | 0022 |

Regole per ogni fase:
- Prima si legge il codice di riferimento nei fork, poi si scrive la versione minima.
- Un file copiato porta in testa da dove viene (repo, percorso, commit).
- Test per la logica (parser, regole, ordinamenti); prova a mano sulla TV per l'interfaccia.
- Misura: `adb shell dumpsys meminfo <pacchetto>` sotto 250-300 MB, avvio a freddo sotto 2 secondi alla home.
