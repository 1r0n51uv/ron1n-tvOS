# 0032. Ridisegno: grafica Apple, contenuti e player come Nuvio

Stato: Accettato (aggiorna 0028 e 0031)

## Contesto
La home aveva troppe card: ogni locandina, canale, app e widget era un riquadro di vetro. Le scelte sono state prese il 2026-12-17 confrontando l'app con Nuvio TV (contenuti e player) e con le linee guida tvOS e lo stile Apple (grafica).

## Decisione
- **Vetro solo sui comandi** che galleggiano sopra i contenuti: colonna di navigazione, widget, pulsanti, capsula e pannelli del player, pannello delle fonti, impostazioni. Mai sulle locandine. Di default è marcato (rifrazione forte, bordo luminoso). La base del vetro è l'immagine che il comando ha dietro: il carosello, lo sfondo del titolo col focus, lo sfondo del dettaglio. I pannelli grandi hanno una velatura scura in più.
- **Navigazione**: colonna di icone sempre visibile a sinistra (come Nuvio), che col focus si allarga mostrando i nomi.
- **Home**: in cima il carosello (con il logo del titolo); scendendo, lo sfondo segue il titolo col focus (hero) con logo, riga dei dati e trama, e la riga col focus sta a metà schermo; le righe sopra spariscono.
- **Locandine senza cornice**. Il focus è configurabile (Impostazioni → Aspetto): si allarga mostrando lo sfondo (come Nuvio) o si ingrandisce con l'ombra (come Apple TV). Card orizzontali: ingrandimento con filo bianco.
- **Riga dei dati** come Nuvio: tipo, generi, durata, data di uscita, divieto, badge IMDb e TMDB col voto. Il voto IMDb viene da Cinemeta (nessuna chiave). Dal dettaglio TMDB si leggono anche logo, regia/ideatori, paesi, divieto italiano e trailer.
- **Dettaglio** come Nuvio: sfondo pieno, logo, «Riproduci» a pillola e pulsanti rotondi (libreria, visto, trailer su YouTube), regia, trama, dati; episodi e cast (foto rotonde) senza riquadri.
- **Fonti** come Nuvio: sfondo e logo a sinistra, pannello di vetro a destra con i filtri per fornitore.
- **Player** configurabile: «Nuvio con vetro» (titolo, barra sottile, pulsanti rotondi in una capsula di vetro, tempo a destra, ora e «Finisce alle» in alto) o «Apple TV» (pannello di vetro con barra e tempo trascorso/mancante). In pausa compare «Stai guardando» con logo e trama. Audio e sottotitoli in un pannello di vetro a destra.
- **Carattere** a scelta: Inter (default, il più vicino a SF Pro, che non si può includere), Manrope, Outfit o quello di sistema. I file sono il sottoinsieme latino da Fontsource, licenza SIL Open Font License 1.1.
- **Serie**: oltre a quanto fa Nuvio, lo sfondo del dettaglio segue l'episodio col focus (immagine dell'episodio) e la stagione scelta (primo episodio). Valutazioni per episodio da TMDB (Nuvio usa IMDb per episodio, che senza chiave non c'è).
- **Pagine senza sfondo proprio** (TV, tutte le app) usano una base di vetro neutra, per non riflettere l'ultimo titolo visto.
