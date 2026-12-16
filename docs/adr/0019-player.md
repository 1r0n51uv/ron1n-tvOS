# 0019. Player ExoPlayer con decoder ffmpeg

Stato: Accettato

## Decisione
- Un solo player: **Media3 / ExoPlayer**.
- Più il **decoder audio ffmpeg** già compilato (DTS, TrueHD, AC3, E-AC3), come `lib-decoder-ffmpeg-release.aar` di ron1n-tv.
- Niente mpv. Se un giorno troppi file non partono, un nuovo ADR valuta mpv di riserva.

## Conseguenze
- Alcuni file Dolby Vision profilo 7 potrebbero non partire: si annotano e si valuta dopo.
- Riferimenti da ron1n-tv: `core/player/` (StreamQualityRank, DisplayCapabilities, OpenSubtitlesHasher).
