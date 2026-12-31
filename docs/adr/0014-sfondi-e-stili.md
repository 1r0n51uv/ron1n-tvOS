# 0014. Sfondo dinamico e stili delle superfici

Stato: Accettato; gli sfondi personalizzati (immagine, cartella, Reddit) sono stati tolti nella 0.25.0, perché con la Home su fondo nero (ADR 0032) non si vedevano più. Resta lo sfondo dinamico.

## Decisione
- Sfondi dell'MVP: **immagine fissa, cartella locale, Reddit (immagini)**. Video animati dopo l'MVP.
- **Sfondo dinamico**: fermandoti su un film o una serie, lo sfondo sfuma nel backdrop TMDB del titolo; uscendo dalle righe di contenuti torna il tuo sfondo.
- Due **stili superficie** selezionabili: **vetro precotto** (sfocatura calcolata una volta sullo sfondo e riusata, come il launcher) e **pannelli scuri**. Mai sfocatura in tempo reale.
- Un solo tema scuro nell'MVP. Accento personalizzato, tema stagionale e colori dallo sfondo dopo l'MVP.

## Conseguenze
- In memoria al massimo due immagini di sfondo alla volta (attuale e successiva), a 1080p.
- Widget, popup e banner leggono lo stile da un solo `SurfaceStyle`, così cambiano tutti insieme.
