# 0040. Le partite per giornata o turno

Stato: Accettato

## Contesto
La pagina Sport mostrava le partite delle prossime tre settimane: le competizioni senza partite in quel periodo (es. la
Champions in pausa) sparivano, e per i campionati comparivano più giornate insieme. ESPN non dice a quale giornata appartenga
una partita (niente numero di giornata nei tabelloni).

## Decisione
- Si chiedono i tabelloni del mese precedente, corrente e successivo.
- Le giornate si ricavano dalle date (`Rounds.split`): una giornata nuova comincia quando una squadra compare di nuovo o dopo
  più di 4 giorni senza partite. Vale anche per la fase a girone della Champions e per andata e ritorno dei turni.
- Si mostra la giornata in corso, altrimenti la prima con partite da giocare (ignorando i rinvii rimasti «da giocare» con data
  passata), altrimenti l'ultima giocata. ← e → sulle partite passano alle altre giornate.
- Il popup dei canali: guida, poi canali della squadra del cuore (o di casa), poi dell'altra; con i loghi dei canali.

## Conseguenze
- Le giornate sono un'approssimazione: un recupero isolato diventa una giornata a sé.
- Etichetta con le date («Giornata · ven 18 – dom 20 dic»), non il numero.
