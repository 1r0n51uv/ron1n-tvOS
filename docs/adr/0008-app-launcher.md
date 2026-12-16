# 0008. L'app è il launcher

Stato: Accettato

## Decisione
- L'app **sostituisce la home di sistema** (intent `HOME`).
- Nell'MVP, dal launcher: **dock delle app**, **Altre app**, **Sorgenti HDMI** (`Sources.java`, `Inputs.java`, `SourcePlayerActivity.java` del fork).
- Un solo profilo, con il codice pronto per aggiungerne altri (un `profileId` nei dati, sempre "default" per ora).

## Conseguenze
- Su Fire TV la home resta quella di Amazon: si usa il fix di ADR 0007.
- Dopo l'MVP: pannello rapido, salvaschermo, nascondi/rinomina app.
