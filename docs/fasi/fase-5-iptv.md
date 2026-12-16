# Fase 5: IPTV

**Obiettivo**: canali live con mini guida, preferiti in home, VOD del provider tra le fonti.

ADR: 0023.

## Da dove copiare (ron1n-tv)
- `livetv/data/M3uParser.kt`, `XmltvParser.kt`, `XtreamLineup.kt`, `XtreamHostRouting.kt`, `EpgDatabase.kt`.

## Step
1. Modulo `iptv`: playlist M3U e account Xtream (password solo sulla TV, mai nel file di sync).
2. EPG XMLTV del provider + URL extra opzionale; salvata in Room, aggiornata in background.
3. Player live: su/giù cambia canale, OK apre la lista con ora e dopo.
4. Righe in home: Canali preferiti, In onda ora.
5. VOD Xtream collegato ai titoli TMDB e mostrato tra le fonti.
6. Canali nella ricerca unica.

## Fatto quando
- Lo zapping tra canali è sotto 2 secondi.
- La guida di 7 giorni non fa salire la memoria (si legge solo la finestra corrente).
- Un film del provider compare tra le fonti dello stesso film TMDB.

## Dopo l'MVP
Portali Stalker, griglia completa, catch-up, pausa della diretta.
