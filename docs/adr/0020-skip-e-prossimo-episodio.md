# 0020. Salta intro e prossimo episodio

Stato: Accettato

## Decisione
- Tempi di intro, riepilogo e titoli di coda da **IntroDB**, **AniSkip** (anime), **TheIntroDB** (episodi, [0047](0047-tempi-per-durata.md)) e **capitoli** del file.
- Compare un **pulsante "Salta"**; il salto automatico è un'opzione nelle impostazioni, anche per singolo titolo. Salta quando il pulsante si è riempito; Indietro lo annulla.
- **Prossimo episodio**: scheda all'inizio dei titoli di coda, parte da solo dopo **10 secondi** con la **stessa fonte**, già precaricato. Con l'avvio automatico spento non compare da sola, solo a comandi aperti.

## Conseguenze
- Riferimenti da ron1n-tv: `data/repository/SkipIntroRepository.kt` (~380 righe), `ui/screens/player/SkipIntroVisibilityRules.kt`, `PlayerNextEpisodeRules.kt`.
