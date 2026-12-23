# 0044. Anteprime sulla barra di avanzamento

Stato: Accettato

## Contesto
NuvioPlusIPTV fa le anteprime sulla TV, leggendo il file del video a parte, senza aiuto dal server. La TV di riferimento ha 2 GB di RAM (ADR 0001), quindi il lavoro deve restare piccolo e potersi spegnere.

## Decisione
- `SeekThumbs`: un thread a bassa priorità con il `MediaMetadataRetriever` di Android. Circa 300 immagini da 240×135 per video, prima una ogni sei e poi le altre, a partire da dove si è.
- Lavora solo in pausa o con almeno 20 secondi di buffer davanti; si ferma se la memoria scarseggia. In memoria al più 3 MB, su disco 60 MB nella cache.
- Accese di default, si spengono in Impostazioni → Player.
- HLS (`HlsPieces`, dalla 0.21.1): si scarica solo il pezzo del punto cercato, dalla qualità più leggera della playlist. Dei pezzi fino a 15 secondi bastano i primi 512 KB, con la loro prima immagine: arriva prima, ma può essere di qualche secondo più indietro. Se non basta si prende il pezzo intero.
- HLS: i pezzi si scaricano due alla volta e li decodifica `FirstFrame`, con un decoder che resta aperto. Sulla TV, con il `MediaMetadataRetriever`, aprire e chiudere il decoder costava circa 0,4 secondi dei 1,2 di ogni immagine. Se il decoder non si presta si torna al `MediaMetadataRetriever`.
- Un'immagine non ancora pronta lascia il posto al riquadro col tempo, che si riempie quando arriva.
- **Escluse**: torrent, DASH, flussi protetti, 4K e HDR, i video per cui la TV non ha un decoder da parte, l'On Demand del provider con un abbonamento da un solo flusso.

## Conseguenze
- Il video si legge due volte: un po' di banda in più mentre si guarda.
- Codice adattato da `livetv/thumbs/` di NuvioPlusIPTV (GPL-3.0), senza il suo lettore nativo.
- Il servizio dei codec di Android è uno solo: sull'emulatore, saltando molto, una volta è caduto e con lui il film. Se succede mentre si fanno le anteprime, il player le spegne per quel video e riprende da dov'era.
