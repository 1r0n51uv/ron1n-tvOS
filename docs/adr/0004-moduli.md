# 0004. Moduli Gradle

Stato: Accettato

## Decisione
| Modulo | Contiene |
|---|---|
| `app` | Activity, home, schermate, impostazioni, launcher |
| `core` | modelli, database Room, rete, TMDB, addon Stremio, sync, profilo dispositivo, log |
| `plugins` | runtime QuickJS e gestione dei repository di plugin |
| `torrent` | motore libtorrent4j e server http locale |
| `iptv` | M3U, Xtream, EPG |

`plugins`, `torrent` e `iptv` dipendono solo da `core`, mai tra loro né da `app`.

## Conseguenze
- Le parti pesanti sono isolate: un errore in una non rompe le altre, e si compilano separatamente.
- `core` espone interfacce piccole (es. `StreamSource`, `TorrentEngine`) che i moduli implementano.
