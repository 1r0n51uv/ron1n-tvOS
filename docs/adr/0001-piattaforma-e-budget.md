# 0001. Piattaforma e budget di memoria

Stato: Accettato

## Contesto
I due fork girano su Android TV e Fire TV. La TV di casa ha 2 GB di RAM: ad Android e al sistema ne restano liberi circa 700-900 MB. Il modello esatto della TV è ancora da raccogliere.

## Decisione
- Piattaforma: **Android TV**, con **Fire TV** come secondo bersaglio. Niente Apple TV, nonostante il nome del repo.
- Una sola ABI: **armeabi-v7a** (32 bit), come ron1n-tv.
- Budget: l'app resta sotto **250-300 MB** di memoria anche durante la riproduzione.
- Niente Google Play Services (Fire TV non li ha).

## Conseguenze
- Ogni fase si chiude misurando sulla TV con `adb shell dumpsys meminfo <pacchetto>`.
- Sui dispositivi a 64 bit l'app gira in compatibilità: va bene, l'APK resta piccolo.
- Le librerie native (ffmpeg, libtorrent, QuickJS) si includono solo per armeabi-v7a.
