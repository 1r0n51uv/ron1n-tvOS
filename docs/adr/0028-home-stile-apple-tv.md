# 0028. Home in stile Apple TV

Stato: Accettato (precisa ADR 0008 e 0013)

## Contesto
La prima home della Fase 1 aveva la barra a sinistra e i widget a destra sempre visibili, con le righe strette in mezzo. Sulla Fire TV (1080p dichiarata a 320 dpi, cioè 960×540 dp) tutto appariva troppo grande: testi che andavano a capo nella barra e widget sopra le righe.

## Decisione
- **Scala fissa**: tutte le Activity disegnano su una tela larga 1280 dp (`AppLocale`), qualunque sia la densità dichiarata dalla TV. Su 1080p sono 1,5 px per dp.
- **Banner come la Top Shelf**: nel layout "TV" il banner va da bordo a bordo, è alto due terzi dello schermo e in basso sfuma nello sfondo (`FadeFrame`).
- **Barra a scomparsa**: è nascosta. Entra da sinistra quando si preme ← sul bordo sinistro e esce con →, Indietro o quando si sceglie una voce. Mentre è aperta, su e giù restano dentro la barra e un velo scurisce la home.
- **Widget solo in cima**: saluto, data, orologio, meteo, calcio e memoria stanno sopra il banner. Appena si scende nelle righe sfumano via e non prendono il focus.
- **Righe allineate**: la riga col focus sale a una posizione fissa sotto il bordo sicuro (`AlignedLayoutManager`), come in tvOS. Le righe scorrono fino al bordo dello schermo, ma partono dal margine sicuro.

## Conseguenze
- Gli altri layout (Cinema, Widget, Scena) non hanno barra né intestazione: lì si arriva alle impostazioni dalla riga App.
- Icone Wi-Fi e notifiche tolte finché non fanno qualcosa.
