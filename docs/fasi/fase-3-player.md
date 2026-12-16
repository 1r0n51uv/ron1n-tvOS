# Fase 3: Player

**Obiettivo**: da una fonte http si guarda un film o una serie con skip, prossimo episodio e sottotitoli italiani.

ADR: 0019, 0020, 0021.

## Da dove copiare (ron1n-tv)
- Decoder: `app/libs/lib-decoder-ffmpeg-release.aar`.
- Skip: `data/repository/SkipIntroRepository.kt`, `ui/screens/player/SkipIntroVisibilityRules.kt`.
- Prossimo episodio: `ui/screens/player/PlayerNextEpisodeRules.kt`, `PostPlayRecommendationTiming.kt`.
- Sottotitoli: `data/repository/SubtitleRepositoryImpl.kt`, `core/player/OpenSubtitlesHasher.kt`, `SubtitleCharsetDetector.kt`.
- Qualità e capacità: `core/player/StreamQualityRank.kt`, `DisplayCapabilities.kt`.

## Step
1. Activity del player con ExoPlayer + decoder ffmpeg; controlli col telecomando.
2. Regole audio/sottotitoli: italiano, altrimenti originale + sub italiani; passthrough se supportato.
3. Sottotitoli da addon e OpenSubtitles.
4. Skip: IntroDB, AniSkip, capitoli; pulsante "Salta"; salto automatico opzionale.
5. Prossimo episodio: scheda ai titoli, partenza dopo 10 s con la stessa fonte, precaricato.
6. Salvataggio della posizione (serve alla Fase 5).

## Fatto quando
- Un episodio con intro mostra "Salta" al momento giusto e passa da solo al successivo.
- Un file con audio DTS si sente.
- Memoria in riproduzione 1080p sotto 250 MB.
