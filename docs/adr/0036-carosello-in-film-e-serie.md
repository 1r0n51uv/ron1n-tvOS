# 0036. Il carosello passa a Film e Serie; la Home parte da «Continua a guardare»

Stato: Accettato

## Contesto
In Home il carosello in alto ripeteva i titoli di tendenza e spingeva in basso «Continua a guardare», la riga che si usa di più.
Le pagine Film e Serie invece erano una schermata a parte (non la Home): niente trailer, card che non si allargavano, pulsante
«Riproduci» su schermo nero finché non arrivavano i dati.

## Decisione
- **Home**: niente carosello. La prima riga è «Continua a guardare», con sopra l'hero del titolo col focus (più spazio: saluto
  più in alto, trama di quattro righe).
- **Film e Serie** sono la Home stessa (`CatalogActivity` estende `HomeActivity` con `page`): in alto il carosello, sotto i
  cataloghi degli addon di quel tipo con «Vedi tutto» in fondo a ogni riga; stessi hero, trailer e card della Home. (Dalla 0.21.10 «Vedi tutto» non c'è più.)
- **Carosello configurabile** per pagina (Impostazioni → Aspetto): in tendenza su TMDB o un catalogo di un addon di quel tipo
  (i titoli si abbinano a TMDB per logo, trama e voti). Finché i titoli non ci sono, segnaposto al posto di logo e pulsanti.
- **Comandi del carosello**: i pallini prendono il focus e con ← → cambiano titolo; i pulsanti non scorrono più il carosello.
  «Altre info» diventa i tre puntini (menu del titolo). Il trailer parte una volta sola e il carosello riparte quando finisce.

## Conseguenze
- `RowType.BANNER` resta solo per le pagine; un ordine salvato della Home con BANNER lo ignora.
- La scelta «Carosello in alto» (`heroSource`) non si usa più.
