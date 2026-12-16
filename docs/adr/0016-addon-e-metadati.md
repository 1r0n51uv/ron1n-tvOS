# 0016. Addon Stremio e metadati da TMDB

Stato: Accettato

## Contesto
Gli addon Stremio sono un protocollo aperto: un addon è un URL che risponde con `manifest.json`, `/catalog/`, `/meta/`, `/stream/` e `/subtitles/` in JSON. Funzionano con Stremio, Nuvio e qualsiasi app che li parla. L'app Stremio non serve.

## Decisione
- Il modulo `core` parla il **protocollo addon Stremio**.
- Preinstallati: **Cinemeta** e l'addon **TMDB in it-IT** usato in ron1n-tv (`RonItalianCatalogs.kt`).
- Gli addon si aggiungono con **URL o QR** dal telefono. Niente login o import dall'account Stremio.
- Titoli, trame e immagini in italiano da **TMDB diretto** (chiave gratuita in `local.properties`); gli addon danno cataloghi extra e fonti.
- Pagina dettaglio MVP: poster, trama, cast, stagioni ed episodi, fonti. Trailer e titoli simili dopo.

## Conseguenze
- Riferimento da ron1n-tv: `data/repository/AddonRepositoryImpl.kt`, `CatalogRepositoryImpl.kt`, `MetaRepositoryImpl.kt`, `StreamRepositoryImpl.kt`.
