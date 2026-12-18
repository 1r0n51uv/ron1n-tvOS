# 0029. Impostazioni a due livelli e Liquid Glass di default

Stato: Accettato (precisa ADR 0014 e 0025)

## Contesto
Le impostazioni erano un'unica lista lunga e il "vetro" era un semplice sfondo sfocato. In tvOS-Launcher le impostazioni hanno due livelli e il Liquid Glass ha lente ai bordi, luce sul bordo e tinta.

## Decisione
- **Impostazioni a due livelli**: a sinistra le sezioni (Aspetto, Liquid Glass, Widget, Sistema, Info), a destra le opzioni della sezione. Il focus su una sezione la mostra; → entra nelle opzioni, ← o Indietro torna alle sezioni. Su e giù scorrono le righe e si fermano alle estremità.
- **Liquid Glass di default** su tutti i pannelli (barra, widget, schede, impostazioni), preso da `MainActivity.LiquidGlass` del launcher: corpo con lo sfondo sfocato, bordo-lente con lo sfondo ingrandito, tinta che segue la luminosità, riflesso in alto e bordo che prende la luce in diagonale. Rifrazione, luce sul bordo e tinta hanno tre livelli in Impostazioni → Liquid Glass; "Pannelli scuri" resta come alternativa.
- **Barra**: le stesse voci di ron1n-tv (Home, Film, Serie, TV, Sport, Calendario, Cerca) più Applicazioni; Impostazioni in fondo. Le sezioni non ancora pronte mostrano "Arriva nelle prossime fasi".
- **Test di accessibilità**: `tools/esplora.py` (prima `a11y_test.py`) percorre col telecomando le schermate e segnala focus perso, elementi non raggiungibili o fuori schermo e crash; mappa dei flussi in `docs/flussi.md`.

## Conseguenze
- Il focus ingrandisce le voci oltre il loro padding: i contenitori con padding hanno `clipToPadding = false`, altrimenti la voce con il focus resta tagliata.
- Il test di accessibilità è lento (un `uiautomator dump` a ogni tasto, circa 3 s) e va lanciato a mano.
