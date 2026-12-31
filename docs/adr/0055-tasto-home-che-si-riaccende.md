# 0055. Il servizio del tasto Home si riaccende da solo

Stato: Accettato (estende ADR 0042)

## Contesto
A volte il tasto Home torna ad aprire la home di Amazon: il servizio di accessibilità non lavora più. Sulla
TV di riferimento (letta via adb il 2026-12-31) l'elenco dei servizi accesi era vuoto e l'ultima a scriverlo era
`com.amazon.logan`, l'app di accessibilità di Amazon, che parte più volte al giorno anche a schermo spento. In più Android toglie
il servizio dopo un arresto forzato, e chiude spesso l'app per poca memoria. La Fire TV non mostra il servizio in Accessibilità, quindi dal telecomando non si poteva riaccendere.

## Decisione
- `HomeKeeper` controlla il servizio all'avvio dell'app, all'accensione della TV, dopo un aggiornamento e a ogni modifica
  dell'elenco. Se `forceHome` è acceso e il servizio manca o non è avviato, lo toglie e lo rimette, lasciando stare gli altri.
- Un lavoro di `JobScheduler` legato all'elenco fa ripartire l'app se cambia mentre è chiusa.
- Serve `WRITE_SECURE_SETTINGS`, che si dà una volta sola via adb, come `DUMP`. Senza, l'app lo segnala nel log e in Impostazioni.
- Al più quattro tentativi ogni dieci minuti, per non litigare con un'altra app che riscrive l'elenco.

## Conseguenze
- Per spegnere il fix si usa «Forza il tasto Home»: spento solo da Accessibilità, tornerebbe acceso.
- Dopo un arresto forzato l'app non riceve avvisi: il servizio torna quando la si riapre.
