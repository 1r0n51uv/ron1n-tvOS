# 0027. Copia dei widget su file JSON

Stato: Accettato (precisa ADR 0015)

## Contesto
ADR 0015 diceva "ogni widget ha la sua piccola cache in Room". Room richiede KSP e uno schema per dati che sono solo l'ultima risposta di un servizio.

## Decisione
- Ogni widget salva la sua copia in **un file JSON** (`files/widgets/meteo.json`, `calcio.json`) con l'ora del salvataggio, letta in un colpo all'avvio (`CachedData`).
- Le impostazioni della home (layout, righe, dock, sfondo, città, squadre) sono **un solo JSON in DataStore**: finiranno così nel file di sync (ADR 0009).
- Room arriva quando servono dati veri da interrogare (Fase 2 in poi).

## Conseguenze
- Nessuna dipendenza nuova per la Fase 1 oltre a RecyclerView, DataStore e Coil, già previste da ADR 0003 e 0006.
