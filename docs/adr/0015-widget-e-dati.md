# 0015. Widget dell'MVP e aggiornamento dei dati

Stato: Accettato

## Decisione
- Widget dell'MVP: **Meteo**, **Sorgenti HDMI**, **Calcio** (dal launcher: `Weather.java`, `Sources.java`, partite in `HomeDashboard.java`, solo calcio europeo, Napoli preferita).
- Cliccando un widget: **solo azione diretta** (Sorgenti cambia ingresso). Nessun popup di dettaglio.
- **Copia salvata + aggiornamento in background**: la home appare subito dai dati su disco; meteo ogni 30 minuti, calcio ogni 5 minuti durante le partite, cataloghi ogni 6 ore.

## Conseguenze
- Ogni widget ha la sua piccola cache in Room e il suo intervallo.
- L'avvio non aspetta mai la rete.
