# 0053. Righe, caroselli e salvaschermo solo da ron1n Metadata

Stato: Accettato. Completa [0050](0050-ron1n-metadata-unico-fornitore.md) e cambia [0035](0035-righe-e-pagine-dai-cataloghi-degli-addon.md).

## Contesto
Con la 0.22 le schede vengono da ron1n Metadata, ma le righe erano ancora quelle di tutti gli addon accesi, e i caroselli e il
salvaschermo potevano mostrare le tendenze di TMDB. ron1n Metadata unisce già i cataloghi degli altri addon: le stesse righe
comparivano due volte, e quelle prese direttamente non rispettavano le lingue nascoste.

## Decisione
- Se ron1n Metadata è acceso e ha almeno una riga, le righe di Home, Film e Serie e le scelte del carosello sono solo le sue
  (`MetadataClient.rowAddons`). Altrimenti valgono tutti gli addon, come prima.
- Le tendenze (carosello e salvaschermo) sono la riga `tendenza` dell'addon, o `popolari` se quella non c'è. TMDB si usa solo
  senza l'addon, o finché l'addon non ha mai risposto.
- Se l'addon non risponde vale l'ultima copia salvata: per le tendenze la loro, per Film e Serie quella della stessa riga in Home.
- Il salvaschermo usa nome e sfondo della scheda, anche per i titoli della libreria.

## Conseguenze
- Una riga di un altro addon si accende dalla paginetta di ron1n Metadata, non dall'app.
- Le schede tengono TMDB di riserva (ADR 0050): un titolo si apre anche col mini PC spento.
- In Film e Serie, col mini PC spento, una riga che non è in Home non compare.
- Fonti e sottotitoli continuano a venire da tutti gli addon.
