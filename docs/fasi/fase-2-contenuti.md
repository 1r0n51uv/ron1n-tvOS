# Fase 2: Contenuti

**Obiettivo**: la home si riempie di film e serie veri, si apre un dettaglio e si vedono le fonti.

ADR: 0016, 0017, 0018.

## Da dove copiare (ron1n-tv)
- Addon: `data/repository/AddonRepositoryImpl.kt`, `CatalogRepositoryImpl.kt`, `MetaRepositoryImpl.kt`, `StreamRepositoryImpl.kt`.
- Cataloghi italiani: `RonItalianCatalogs.kt`.
- Plugin: `app/src/full/.../core/plugin/PluginRuntime.kt`, `PluginManager.kt`, `core/plugin/PluginSafety.kt`.
- Server locale per QR: `core/server/AddonWebPage.kt`.

## Step
1. Client TMDB (it-IT) per metadati, immagini, stagioni ed episodi.
2. Client addon Stremio: manifest, catalog, meta, stream, subtitles. Cinemeta e TMDB it-IT preinstallati.
3. Righe di catalogo in home; il banner usa i titoli veri; sfondo dinamico col backdrop.
4. Pagina dettaglio: poster, trama, cast, stagioni/episodi, fonti.
5. Fonti in parallelo da tutti gli addon, 10 s di limite, lista che si riempie man mano.
6. Modulo `plugins`: runtime QuickJS, repository in formato Nuvio, fonti dei plugin nella stessa lista.
7. Aggiunta di addon e repository con URL o QR (server http locale + pagina sul telefono).
8. Ricerca unica (TMDB + addon; i canali arrivano in Fase 4).

## Fatto quando
- Un repository di plugin usato oggi in ron1n-tv funziona incollando lo stesso URL.
- Aprendo un film arrivano fonti da almeno un addon e un plugin.
- Memoria scorrendo la home e il dettaglio sotto 200 MB.
