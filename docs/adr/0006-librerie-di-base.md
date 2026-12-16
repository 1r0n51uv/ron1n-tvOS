# 0006. Una libreria per tipo

Stato: Accettato

## Contesto
ron1n-tv usa tre librerie JSON (Moshi, Gson, kotlinx) e più client http (Retrofit, Ktor, OkHttp).

## Decisione
| Bisogno | Libreria |
|---|---|
| Rete | OkHttp |
| JSON | kotlinx.serialization |
| Database | Room (SQLite) |
| Impostazioni | DataStore |
| Immagini | Coil 3 |
| Player | Media3 (ExoPlayer) |
| DI | Koin |
| Plugin JS | quickjs-kt |
| Torrent | libtorrent4j |
| QR | zxing core (o il generatore Nayuki del launcher) |

## Conseguenze
- Una nuova dipendenza si aggiunge solo con un ADR.
- Coil: cache in memoria di circa 40 MB, immagini caricate alla dimensione a schermo.
