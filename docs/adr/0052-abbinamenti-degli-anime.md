# 0052. Abbinamenti degli anime da Fribb/anime-lists

Stato: Accettato. Completa [0020](0020-skip-e-prossimo-episodio.md) e [0047](0047-tempi-per-durata.md).

## Contesto
AniSkip, quasi l'unica fonte dei riassunti degli anime, vuole l'id MyAnimeList. L'app lo chiedeva ad ARM (`arm.haglund.dev`). Il 29/12/2026 ARM risponde `[]` a ogni id IMDb, TMDB e TheTVDB, e per id MyAnimeList dà un altro anime: i riassunti sono spariti senza errori.

## Decisione
- Gli abbinamenti si leggono da [Fribb/anime-lists](https://github.com/Fribb/anime-lists), l'elenco pubblico con gli stessi id, aggiornato ogni giorno. ARM non si usa più.
- L'elenco (1,3 MB compressi) si scarica solo quando a un episodio mancano dei tempi. Sul dispositivo resta la parte utile, rinnovata ogni 7 giorni; se il rinnovo non riesce vale quella di prima. Un elenco vuoto conta come errore.
- Le voci hanno anche l'inizio dentro la stagione: le stagioni in due parti prendono l'episodio giusto.
- Gli errori di questa catena finiscono nel log.

## Conseguenze
- Il primo episodio dopo l'installazione aspetta il download prima dei tempi di AniSkip.
- Se l'elenco cambia forma i salti di AniSkip mancano, ma il log lo dice.
