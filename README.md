# ron1n-tvOS

Una sola app per Android TV (con occhio a Fire TV) che fa da **home** e da **centro dei contenuti**: launcher con widget, sfondi dinamici e app, più film, serie, addon Stremio, plugin JS, torrent, salta intro e IPTV.

Nasce riscrivendo da zero le idee migliori di due fork:

- [tvOS-Launcher](https://github.com/1r0n51uv/tvOS-Launcher): la home leggera (widget, sfondi, vetro, Sorgenti HDMI, fix Fire TV).
- [ron1n-tv](https://github.com/1r0n51uv/ron1n-tv): il motore dei contenuti (addon, plugin, torrent, skip, IPTV), basato su Nuvio.

Obiettivo: **un MVP con un po' di tutto**, veloce su una TV da 2 GB di RAM.

## Documenti

- [Decisioni (ADR)](docs/adr/README.md): ogni scelta di progetto, con il perché.
- [Piano a fasi](docs/fasi/README.md): cosa si costruisce, in che ordine, e quando una fase è finita.
- [Flussi](docs/flussi.md): schermate, passaggi e stati del player; il giro col telecomando si rifà con `tools/esplora.py`.

## Build

Mai sull'host: Gradle gira nel container `ron1n/android-builder:36`.

```sh
tools/gradle.sh test :app:assembleRelease   # test e APK in app/build/outputs/apk/release/
tools/gradle.sh --stop                      # spegne daemon e container
```

Release: si aggiorna `CHANGELOG.md` e si spinge un tag `vX.Y.Z`; la CI pubblica l'APK firmato e l'app sulla TV propone l'aggiornamento.

## Crediti

Vedi [CREDITS.md](CREDITS.md).

## Licenza

GPL-3.0 (vedi [ADR 0002](docs/adr/0002-riscrittura-riuso-licenza.md)).
