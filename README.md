<div align="center">

# ron1n tvOS

**La home e il centro dei contenuti per Fire TV e Android TV, in un'unica app e tutta in italiano.**

[![Release](https://img.shields.io/github/v/release/1r0n51uv/ron1n-tvOS?label=release&style=for-the-badge)](https://github.com/1r0n51uv/ron1n-tvOS/releases/latest)
[![Licenza](https://img.shields.io/badge/licenza-GPL--3.0-blue?style=for-the-badge)](LICENSE)
[![Android TV · Fire TV](https://img.shields.io/badge/Android%20TV%20%C2%B7%20Fire%20TV-7.0%2B-3DDC84?style=for-the-badge)](#installazione)

📦 **[Scarica l'ultima versione](https://github.com/1r0n51uv/ron1n-tvOS/releases/latest)** · [Tutte le release](https://github.com/1r0n51uv/ron1n-tvOS/releases) · [Novità](CHANGELOG.md)

![La home](docs/screenshots/home.jpg)

</div>

---

ron1n tvOS prende il posto della home della TV: widget, sfondi e app da una parte, film, serie, TV in diretta e sport dall'altra. Nasce riscrivendo da zero le idee migliori di due fork, [tvOS-Launcher](https://github.com/1r0n51uv/tvOS-Launcher) (la home leggera, i widget, il vetro, gli ingressi HDMI) e [ron1n-tv](https://github.com/1r0n51uv/ron1n-tv) (il motore dei contenuti di Nuvio: addon, plugin, torrent, salti, IPTV). È pensata per una TV con 2 GB di RAM.

## ✨ Funzionalità

### La home

- **Home di sistema**: si imposta come home della TV. Su Fire TV il tasto Home riporta qui in circa mezzo secondo, e le Impostazioni di Fire OS restano raggiungibili.
- **Banner in alto** con logo, generi, durata, voti IMDb e TMDB e trama del titolo selezionato. Fermandosi su un titolo parte il trailer, o un'anteprima di quello che stavi guardando.
- **Continua a guardare** dal punto in cui eri, con la stessa fonte. Ogni card mostra l'icona della fonte e quanto manca; i progressi si sincronizzano con l'account Nuvio.
- **In arrivo**: le prossime puntate delle serie che segui, le partite delle squadre preferite e i programmi della guida TV.
- **Preferiti e cataloghi** degli addon in righe. Ci sono anche le pagine **Film** e **Serie**, con un carosello in alto.
- **Liquid Glass**: pannelli, barra laterale e widget in vetro, sopra uno sfondo che segue il titolo selezionato.
- **Salvaschermo** con gli sfondi dei titoli della home, dopo qualche minuto senza toccare il telecomando.

### I widget

- **Orologio** in vetro. Accanto ci sono lo stato della **rete**, con le tacche del Wi-Fi colorate dal verde al rosso secondo il segnale, e un pulsante per le **Impostazioni della Fire TV**.
- **Meteo**: col focus si allarga e mostra i tre giorni successivi.
- **Memoria**: quanta RAM è in uso. Con OK chiude le app in secondo piano.
- **Calcio** in cinque stili: Squadra del cuore, Fasce, Tabellone, Locandina e Classico. Chiuso ha sempre la stessa altezza; con OK si allarga sulle prossime partite.
- **Sorgenti HDMI**: un riquadro per ogni dispositivo collegato, che compare e sparisce da solo. PS5, PS4, Switch, Xbox, PC, Apple TV, decoder e altri si riconoscono dal nome HDMI-CEC; tenendo premuto si scelgono tipo e nome. OK apre l'ingresso, e su Fire TV lo mostra a tutto schermo nell'app.

### I contenuti

- **Addon Stremio** per cataloghi e fonti, con i dati di TMDB in italiano.
- **Plugin JavaScript compatibili con Nuvio** (QuickJS), con una **sorgente predefinita** per titolo.
- **Torrent** integrato (libtorrent4j), con l'avanzamento del caricamento nella lista delle fonti.
- **IPTV**: playlist M3U e Xtream, guida TV e **On Demand**, cioè i film e le serie del provider tra le fonti.
- **Ricerca** di film e serie su TMDB, con le fonti di addon, plugin, torrent e IPTV quando apri un titolo.
- **Account Nuvio**: addon, plugin, libreria e progressi arrivano dal tuo account.
- **Sport**: le partite per giornata o turno, la classifica e i canali che le trasmettono. **Calendario** delle uscite.

### Il player

- **ExoPlayer con ffmpeg**: legge anche DTS, TrueHD e i formati che il decoder della TV non conosce.
- **Salta intro, riassunto e titoli di coda** (IntroDB e AniSkip), anche in automatico. **Prossimo episodio** con conto alla rovescia, e due ritardi per serie: uno per intro e riassunto, uno per i titoli di coda.
- **Sottotitoli** incorporati ed esterni, con ritardo, dimensione, colore e sfondo. **Ritardo dell'audio** regolabile.
- **Due stili dei comandi**: a sinistra con il tempo sotto la barra, oppure al centro con i tempi nel vetro. La capsula è sempre larga quanto i pulsanti.
- **«Stai guardando»** in pausa: logo, voti e trama del titolo.

### Il resto

- **Aggiornamenti dall'app**: ogni volta che torni alla home controlla le release su GitHub, e una barra propone di installare la nuova versione.
- **Configurazione guidata** al primo avvio. **Pagina sul telefono**: un QR apre una pagina servita dalla TV, per configurare l'app, fare il backup e collegare l'account Nuvio.
- **Italiano**, con l'inglese come riserva.

## 📸 Screenshot

| Home | Col focus su una sorgente HDMI |
| :---: | :---: |
| ![Home](docs/screenshots/home.jpg) | ![Sorgente HDMI col focus](docs/screenshots/home-sorgente.jpg) |

| Widget | Meteo allargato | Più sorgenti |
| :---: | :---: | :---: |
| ![Widget](docs/screenshots/widget.jpg) | ![Meteo allargato](docs/screenshots/widget-meteo.jpg) | ![Più sorgenti](docs/screenshots/widget-sorgenti.jpg) |

## Installazione

1. Scarica `ron1n-tvos-X.Y.Z.apk` dall'[ultima release](https://github.com/1r0n51uv/ron1n-tvOS/releases/latest).
2. Installalo sulla TV, per esempio con adb:
   ```sh
   adb connect <ip-della-tv>:5555
   adb install -r ron1n-tvos-X.Y.Z.apk
   ```
3. Al primo avvio la configurazione guidata aiuta a impostarla come home. Le versioni successive si installano dall'app.

**Requisiti**: Android TV o Fire TV con Android 7.0 (API 24) o più recente, processore ARM (`armeabi-v7a`).

Per riconoscere i dispositivi HDMI dal loro nome serve un permesso che si dà una volta sola via adb:

```sh
adb shell pm grant it.ron1n.tvos android.permission.DUMP
```

## Compilare

Gradle non gira mai sull'host: tutto passa dal container `ron1n/android-builder:36` (JDK 17 e Android SDK 36).

```sh
tools/gradle.sh test :app:assembleRelease   # test e APK in app/build/outputs/apk/release/
tools/gradle.sh --stop                      # spegne daemon e container
```

Per una release si aggiorna [CHANGELOG.md](CHANGELOG.md) e si spinge un tag `vX.Y.Z`: la CI pubblica l'APK firmato e l'app sulla TV propone l'aggiornamento.

## 📚 Documenti

| Documento | Cosa contiene |
|---|---|
| [Decisioni (ADR)](docs/adr/README.md) | Ogni scelta di progetto, con il perché |
| [Piano a fasi](docs/fasi/README.md) | Cosa si costruisce, in che ordine, e quando una fase è finita |
| [Flussi](docs/flussi.md) | Schermate, passaggi e stati del player |
| [Novità](CHANGELOG.md) | Una sezione per versione |

## 🙌 Crediti

ron1n tvOS riprende idee e codice da [tvOS-Launcher](https://github.com/techgenius1/tvOS-Launcher) di techgenius (Apache-2.0) e da [Nuvio + IPTV](https://github.com/homelessbrian/NuvioPlusIPTV) di homelessbrian, a sua volta basato su [NuvioTV](https://github.com/NuvioMedia/NuvioTV) di NuvioMedia (GPL-3.0). Dati da TMDB, Cinemeta, IntroDB, AniSkip, ESPN e Open-Meteo. Dettagli e immagini in [CREDITS.md](CREDITS.md). ron1n tvOS non è affiliata a nessuno di loro.

## Note legali

L'app è un player lato client: non ospita né distribuisce contenuti e non include canali, playlist o fonti. Usa solo fonti che possiedi o a cui hai diritto di accedere. I loghi dei dispositivi HDMI sono marchi dei rispettivi proprietari.

Distribuita con licenza **GNU General Public License v3.0** (vedi [LICENSE](LICENSE) e [ADR 0002](docs/adr/0002-riscrittura-riuso-licenza.md)).
