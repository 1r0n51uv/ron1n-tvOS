# 0031. Layout definitivo della home e libreria

Stato: Accettato (sostituisce le varianti di 0013)

## Decisione
- Il layout **TV** (barra a scomparsa, banner da bordo a bordo, widget in alto che sfumano) è quello definitivo e quello di default. Cinema, Widget e Scena restano come varianti nelle Impostazioni → Aspetto.
- Righe del layout TV, in ordine: banner, **Continua a guardare**, **La mia libreria**, **consigli dagli addon** (Per te e tre tematici), Film in tendenza, Serie in tendenza, App, Sorgenti. Le righe senza dati (niente da riprendere, libreria vuota, nessun addon di consigli) si nascondono da sole.
- **Continua a guardare**: entra dopo 2 minuti, esce oltre il 90%; per le serie finite compare l'episodio dopo. OK riprende subito dall'ultima fonte; se non parte più si ripiega sulla lista delle fonti.
- **Libreria**: film e serie preferiti, aggiunti dal dettaglio. I canali preferiti stanno nella pagina TV.
- **Sync**: un solo file JSON da Impostazioni → Sistema → Backup (QR): impostazioni, addon, repository di plugin, playlist M3U, libreria, canali preferiti, posizioni. **Non contiene** le credenziali Xtream, ma contiene gli indirizzi degli addon: se un indirizzo porta un token (come Recommendr) il file lo contiene, quindi non va condiviso.
- **Log** leggibile dal telefono con la stessa pagina.

## Rimandato
«In arrivo» (nuovi episodi delle serie seguite) e le impostazioni rapide in alto.
