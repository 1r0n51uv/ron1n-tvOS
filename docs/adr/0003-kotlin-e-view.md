# 0003. Kotlin con le View classiche

Stato: Accettato

## Contesto
tvOS-Launcher usa le View classiche in Java ed è leggerissimo anche su TV da 1 GB. ron1n-tv usa Jetpack Compose for TV, più moderno ma più pesante all'avvio.

## Decisione
- Interfaccia con le **View classiche** di Android (layout XML o View costruite in codice, `RecyclerView` per le righe).
- Linguaggio **Kotlin**, con le coroutine per rete e database.

## Conseguenze
- Il codice UI del launcher si traduce da Java a Kotlin quasi riga per riga.
- Il codice UI di ron1n-tv (Compose) non si copia: si prende solo la logica.
- Focus e navigazione col telecomando si gestiscono a mano (`nextFocus*`, `RecyclerView` con focus), come nel launcher.
