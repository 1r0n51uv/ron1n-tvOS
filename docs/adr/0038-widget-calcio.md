# 0038. Widget calcio con più informazioni e i colori delle squadre

Stato: Accettato

## Contesto
Il widget calcio della Home era un elenco di tre righe senza colori: per la squadra preferita non diceva più del nome e dell'ora.
Con la pagina Sport (ADR 0037) ci sono già colori delle squadre, stadio e classifica.

## Decisione
- Un widget nuovo (`SportWidget`) con quattro stili scelti dall'utente in Impostazioni → Widget: «Squadra del cuore»
  (predefinito), «Fasce», «Tabellone a colori», «Locandina». Il widget di prima resta come stile «Classico».
- La prima partita è sempre quella della preferita (come prima); la sua riga di classifica arriva dal campionato della prossima
  partita (`FootballRepository.standings`, in memoria 30 minuti).
- I colori ESPN troppo chiari si scuriscono (testo bianco sempre leggibile). Nessun elemento esce dal riquadro.
- OK apre la pagina Sport; OK tenuto premuto aggiorna. Il widget è alto 150 dp (132 il tabellone, 104 il classico).

## Conseguenze
- La colonna dei widget in alto a destra è più alta: resta sopra l'hero, a destra del testo.
