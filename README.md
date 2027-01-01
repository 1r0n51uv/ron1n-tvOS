<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/logo.png">
  <img src="docs/logo-light.png" width="440" alt="ron1n tvOS">
</picture>

**La home e il centro dei contenuti per Fire TV e Android TV, in un'unica app e tutta in italiano.**

[![Ultima release](https://img.shields.io/github/v/release/1r0n51uv/ron1n-tvOS?label=release&style=for-the-badge&color=FF2A2A)](https://github.com/1r0n51uv/ron1n-tvOS/releases/latest)
[![Data della release](https://img.shields.io/github/release-date/1r0n51uv/ron1n-tvOS?label=pubblicata&style=for-the-badge)](https://github.com/1r0n51uv/ron1n-tvOS/releases/latest)
[![Download](https://img.shields.io/github/downloads/1r0n51uv/ron1n-tvOS/total?label=download&style=for-the-badge)](https://github.com/1r0n51uv/ron1n-tvOS/releases)
[![CI](https://img.shields.io/github/actions/workflow/status/1r0n51uv/ron1n-tvOS/ci.yml?branch=main&label=CI&style=for-the-badge)](https://github.com/1r0n51uv/ron1n-tvOS/actions/workflows/ci.yml)
[![Release build](https://img.shields.io/github/actions/workflow/status/1r0n51uv/ron1n-tvOS/release.yml?label=build%20release&style=for-the-badge)](https://github.com/1r0n51uv/ron1n-tvOS/actions/workflows/release.yml)

[![Ultimo commit](https://img.shields.io/github/last-commit/1r0n51uv/ron1n-tvOS?label=ultimo%20commit&style=flat-square)](https://github.com/1r0n51uv/ron1n-tvOS/commits/main)
[![Commit](https://img.shields.io/github/commit-activity/m/1r0n51uv/ron1n-tvOS?label=commit%20al%20mese&style=flat-square)](https://github.com/1r0n51uv/ron1n-tvOS/commits/main)
[![Licenza](https://img.shields.io/badge/licenza-GPL--3.0-blue?style=flat-square)](LICENSE)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.3-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Android TV](https://img.shields.io/badge/Android%20TV-7.0%2B%20(API%2024)-3DDC84?style=flat-square&logo=androidtv&logoColor=white)](#installazione)
[![Fire TV](https://img.shields.io/badge/Fire%20TV-supportata-FF9900?style=flat-square&logo=amazonfiretv&logoColor=white)](#installazione)
[![ABI](https://img.shields.io/badge/ABI-armeabi--v7a-555?style=flat-square)](#installazione)
[![Lingua](https://img.shields.io/badge/lingua-italiano-009246?style=flat-square)](#il-resto)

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
- **In arrivo** e **Nuovi episodi**: quello che è in corso adesso, le prossime puntate e partite, e gli episodi usciti delle serie che segui che non hai ancora visto.
- **Preferiti e cataloghi** degli addon in righe. Ci sono anche le pagine **Film** e **Serie**, con un carosello in alto.
- **Liquid Glass**: pannelli, barra laterale e widget in vetro, sopra uno sfondo che segue il titolo selezionato.
- **Salvaschermo** con gli sfondi dei titoli della home, dopo qualche minuto senza toccare il telecomando.

### I widget

- **Orologio** in vetro. Accanto ci sono lo stato della **rete**, con le tacche del Wi-Fi colorate dal verde al rosso secondo il segnale, e un pulsante per le **Impostazioni della Fire TV**.
- **Meteo**: col focus si allarga e mostra i tre giorni successivi.
- **Memoria**: quanta RAM è in uso. Con OK chiude le app in secondo piano.
- **Calcio** in cinque stili: Squadra del cuore, Fasce, Tabellone, Locandina e Classico. Chiuso ha sempre la stessa altezza e mostra le partite in corso col risultato, una alla volta ogni 5 secondi; con OK si allarga sulle prossime partite.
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
- **Salta intro, riassunto e titoli di coda** (TheIntroDB, IntroDB e AniSkip), anche in automatico. **Prossimo episodio** con conto alla rovescia, e tre ritardi per serie: sigla, riassunto e titoli di coda. I tempi di un episodio si correggono anche dal player. In prova: la sigla segnata una volta dal player si riconosce dall'audio negli altri episodi.
- **Sottotitoli** incorporati ed esterni, con ritardo, dimensione, colore e sfondo. **Ritardo dell'audio** regolabile.
- **Due stili dei comandi**: a sinistra (Play per primo, il tempo a destra sotto la barra) oppure al centro con i tempi nel vetro. La capsula è sempre larga quanto i pulsanti.
- **«Stai guardando»** in pausa: logo, voti e trama del titolo.

### Il resto

- **Aggiornamenti dall'app**: ogni volta che torni alla home controlla le release su GitHub, e una barra propone di installare la nuova versione.
- **Pannello di casa**: con [ron1n casa](https://github.com/1r0n51uv/ron1n-home) e Home Assistant, il tablet all'ingresso mostra cosa stai guardando, lo mette in pausa e fa ripartire un titolo.
- **Configurazione guidata** al primo avvio. **Pagina sul telefono**: un QR apre una pagina servita dalla TV, per configurare l'app, fare il backup e collegare l'account Nuvio.
- **Italiano**, con l'inglese come riserva.

## 📸 Screenshot

| Home | Barra laterale |
| :---: | :---: |
| ![Home](docs/screenshots/home.jpg) | ![Barra laterale aperta](docs/screenshots/barra-laterale.jpg) |

| Film | Serie |
| :---: | :---: |
| ![Film](docs/screenshots/film.jpg) | ![Serie](docs/screenshots/serie.jpg) |

| Dettaglio | Sport |
| :---: | :---: |
| ![Dettaglio di un film](docs/screenshots/dettaglio.jpg) | ![Sport](docs/screenshots/sport.jpg) |

| Calendario | Impostazioni |
| :---: | :---: |
| ![Calendario](docs/screenshots/calendario.jpg) | ![Impostazioni](docs/screenshots/impostazioni.jpg) |

<p align="center"><img src="docs/screenshots/widget.jpg" width="360" alt="Widget: impostazioni, rete, orologio, meteo, memoria e calcio"></p>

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

Se la TV spegne ogni tanto il servizio del tasto Home o il Debug ADB che serve al pannello di casa, con questo permesso l'app lo riaccende da sola (anche questo si dà una volta sola):

```sh
adb shell pm grant it.ron1n.tvos android.permission.WRITE_SECURE_SETTINGS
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

ron1n tvOS riprende idee e codice da [tvOS-Launcher](https://github.com/techgenius1/tvOS-Launcher) di techgenius (Apache-2.0) e da [Nuvio + IPTV](https://github.com/homelessbrian/NuvioPlusIPTV) di homelessbrian, a sua volta basato su [NuvioTV](https://github.com/NuvioMedia/NuvioTV) di NuvioMedia (GPL-3.0). Dati da TMDB, Cinemeta, TheIntroDB, IntroDB, AniSkip, Fribb/anime-lists, ESPN e Open-Meteo. Logo di [ron1n-tv](https://github.com/1r0n51uv/ron1n-tv), carattere [Chakra Petch](https://github.com/m4rc1e/Chakra-Petch) (SIL OFL 1.1). Dettagli e immagini in [CREDITS.md](CREDITS.md). ron1n tvOS non è affiliata a nessuno di loro.

## Note legali

L'app è un player lato client: non ospita né distribuisce contenuti e non include canali, playlist o fonti. Usa solo fonti che possiedi o a cui hai diritto di accedere. I loghi dei dispositivi HDMI sono marchi dei rispettivi proprietari.

Distribuita con licenza **GNU General Public License v3.0** (vedi [LICENSE](LICENSE) e [ADR 0002](docs/adr/0002-riscrittura-riuso-licenza.md)).
