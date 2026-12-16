# Fase 0: Fondamenta

**Obiettivo**: un progetto che compila, si installa sulla TV, si apre come home vuota e scrive nel log su che dispositivo gira.

ADR: 0001-0012.

## Step
1. Progetto Gradle con i moduli `app`, `core`, `plugins`, `torrent`, `iptv` (ADR 0004), Kotlin, `minSdk` da decidere col modello della TV, solo `armeabi-v7a`.
2. Dipendenze di base (ADR 0006) e Koin con un modulo per ogni modulo Gradle, più il test del grafo (ADR 0005).
3. `strings.xml` italiano e inglese, italiano di default (ADR 0010).
4. `DeviceProfile` in `core`: tipo di dispositivo, modello, Android, RAM, codec video/audio (ADR 0007).
5. Log locale a rotazione con il profilo in testa (ADR 0025, la parte del QR arriva in Fase 6).
6. Activity principale registrata come `HOME`, schermo vuoto con orologio.
7. GitHub Actions: CI su ogni PR, release firmata a ogni tag (ADR 0011). Updater in-app copiato da `AppUpdater.java` del launcher.
8. Action che apre una issue a ogni release dei fork (ADR 0012).
9. `LICENSE` GPL-3.0, `CHANGELOG.md`, crediti.

## Fatto quando
- Su un tag la CI pubblica l'APK, la TV lo installa e si aggiorna da sola alla release successiva.
- Premendo Home sulla TV si apre la nostra app (su Android TV; su Fire TV il fix arriva in Fase 1).
- Il log mostra il profilo della TV.

## Da raccogliere
Modello della TV e versione di Android, per `minSdk` e per il profilo.
