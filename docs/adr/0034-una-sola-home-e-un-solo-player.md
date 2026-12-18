# 0034. Una sola home e un solo stile del player

Stato: Accettato

## Contesto
L'ADR 0013 prevedeva più layout della home da provare sulla TV per poi tenerne uno; l'ADR 0032 lasciava scegliere tra due stili del player. Dopo la prova (2026-12-18) si tiene il template moderno della home e il player Liquid Glass.

## Decisione
- **Home**: resta solo il layout `tv` (ADR 0028): barra a sinistra, hero con trailer, widget a destra, righe sotto. Tolti i layout Cinema, Widget e Scena, la scelta in Impostazioni → Aspetto e le righe che servivano solo a loro (orologio grande, riga dei widget). L'ordine e le righe nascoste salvati per `tv` restano.
- **Player**: resta solo lo stile Nuvio con capsula di Liquid Glass. Tolto lo stile Apple TV e la sua scelta nelle impostazioni.
- I campi `layout` e `playerStyle` spariscono dalle impostazioni: quelle già salvate si leggono lo stesso (le chiavi sconosciute si ignorano).

## Conseguenze
- Meno codice e meno combinazioni da provare: tutte le correzioni di layout valgono per l'unica home e l'unico player.
- Lo sfondo del tema (Impostazioni → Sfondo) nella home moderna non si vede: era degli altri layout. Da decidere se toglierlo o usarlo altrove.
