# 0050. ron1n Metadata, unico fornitore di film e serie

Stato: Accettato. Completa [0016](0016-addon-e-metadati.md) e [0035](0035-righe-e-pagine-dai-cataloghi-degli-addon.md).

## Contesto
Le righe venivano dagli addon, le schede da TMDB, il voto IMDb da Cinemeta. Lo stesso titolo aveva locandina, sfondo e lingua diversi a seconda della riga da cui si apriva, e tra le tendenze e i titoli simili di TMDB c'erano film cinesi e indiani. [ron1n Metadata](https://github.com/1r0n51uv/ron1n-metadata) è un addon nostro che unisce i cataloghi degli addon di Nuvio e dà schede complete in italiano.

## Decisione
- Se tra gli addon accesi c'è ron1n Metadata (id `space.ron1n.metadata`), tutto viene da lì: schede, stagioni, episodi, simili, trailer, voto IMDb, ricerca, carosello, uscite del calendario. Se ne occupa `MetadataClient`, che ha le stesse funzioni di `TmdbClient`.
- **TMDB resta di riserva**: se l'addon non c'è, non conosce il titolo o non risponde entro 6 secondi. Dopo un errore l'addon si salta per un minuto, così col mini PC spento si aspetta una volta sola.
- Si chiede la scheda senza episodi, e gli episodi una stagione alla volta: la scheda intera di One Piece pesa quasi 1 MB.
- I titoli delle righe portano il numero TMDB, quindi si aprono senza cercarli. Vale anche per gli id `tmdb:…`, che prima non si aprivano.
- Le immagini di TMDB si chiedono nelle misure dell'app, qualunque misura mandi l'addon.

## Conseguenze
- Le lingue nascoste nella paginetta di ron1n Metadata valgono anche per i titoli simili e il calendario.
- Fonti video e sottotitoli non passano da qui. I plugin e AniSkip chiedono ancora a TMDB le corrispondenze tra id.
- Senza l'addon l'app funziona come prima.
- L'indirizzo dell'addon contiene un segreto: non finisce nel log.
