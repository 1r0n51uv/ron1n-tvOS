# 0011. Rilascio da GitHub e updater in-app

Stato: Accettato

## Decisione
- GitHub Actions: CI a ogni PR (build + test), e a ogni tag `vX.Y.Z` una release con l'APK firmato.
- La chiave di firma sta in un secret del repo e non cambia mai (Android rifiuta aggiornamenti firmati con un'altra chiave).
- L'app controlla l'ultima release all'avvio e propone l'aggiornamento, come `AppUpdater.java` del launcher e `updater/` di ron1n-tv.
- `CHANGELOG.md` in italiano, una sezione per versione.
