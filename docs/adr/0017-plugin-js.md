# 0017. Plugin JS compatibili Nuvio su QuickJS

Stato: Accettato

## Contesto
I plugin JS (scraper "locali") sono un'invenzione di Nuvio e sono fondamentali. Stremio non li ha.

## Decisione
- Stesso **formato dei repository di plugin Nuvio**: gli URL che si usano oggi in ron1n-tv funzionano uguali.
- Motore **QuickJS** (quickjs-kt), come Nuvio, isolato nel modulo `plugins`.
- Ogni plugin gira con limite di tempo e di memoria; un plugin che sbaglia non blocca gli altri.

## Conseguenze
- Riferimento da ron1n-tv: `app/src/full/.../core/plugin/PluginRuntime.kt` e `PluginManager.kt` (~2.700 righe), `core/plugin/PluginSafety.kt`.
- Se Nuvio cambia il formato non arriva più un avviso (ADR 0012 ritirato): lo si scopre dai plugin che non funzionano.
- Le estensioni Cloudstream presenti in ron1n-tv restano fuori.
