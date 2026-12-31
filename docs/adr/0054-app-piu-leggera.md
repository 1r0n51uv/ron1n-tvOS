# 0054. App più leggera: R8, dati letti in sottofondo, memoria del video

Stato: Accettato

## Contesto
La Home leggeva decine di file sul thread dell'interfaccia, il player poteva tenere in memoria 138 MB di video e l'APK conteneva tutto il codice delle librerie, usato o no.

## Decisione
- **R8** toglie codice e risorse inutili ma **non cambia i nomi**: il log dei crash resta leggibile. Il codice chiamato dalle librerie native è elencato in `app/proguard-rules.pro`.
- Le copie salvate (`CachedData`) si leggono **quando servono**; all'avvio `SavedHome` le legge tutte insieme fuori dal thread dell'interfaccia.
- Il video già scaricato usa al massimo **un terzo della memoria** che la TV dà all'app, tra 48 e 80 MB (`VideoBuffer`).
- La cache di rete su disco vale solo per schede e voti, mai per video, IPTV e aggiornamenti.
- `app/src/main/baseline-prof.txt` elenca il codice da compilare all'installazione.

## Conseguenze
- Una libreria nuova con codice nativo o che cerca classi per nome va aggiunta alle regole di R8, e la build di release va provata sulla TV.
- Per provare una build accanto all'app installata: `./gradlew :app:assembleRelease -PidSuffix=.prova`.
