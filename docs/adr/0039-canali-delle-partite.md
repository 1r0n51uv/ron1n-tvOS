# 0039. Pagina Sport con classifica e canali delle partite

Stato: Accettato

## Contesto
La pagina Sport (ADR 0037) mostrava le partite ma non diceva dove vederle. Nella lista IPTV ci sono canali dedicati alle squadre
a più qualità («Napoli HD», «Napoli SD», «Champions Napoli HD») e la guida TV (XMLTV) ha i programmi dei canali in chiaro.

## Decisione
- **Layout**: a destra, fissa, la classifica del campionato della squadra del cuore; a sinistra prima le sue partite (card), poi
  un elenco per campionato con l'etichetta della data.
- **Canali di una partita** (`MatchChannels`, puro e provato coi test):
  - dalla guida i programmi in onda al calcio d'inizio (fino a 10 minuti dopo, per almeno 30) con una squadra nel titolo,
    riportati ai canali con lo stesso id della guida (`EpgStore.search`);
  - dalla lista i canali col nome della squadra; quelli con il nome di una competizione solo per le partite di quella
    competizione, e prima degli altri;
  - ordine: guida con entrambe le squadre, guida con una, canale di competizione, canale di squadra; a parità la qualità
    (4K, FHD, HD, SD) scritta nel nome.
- I nomi ESPN si riducono alla parola usata nei canali («AS Roma» → «roma», «Inter Milan» → «inter»).
- Le partite della squadra del cuore stanno anche in «In arrivo» e nel Calendario, con lo stesso popup.

## Conseguenze
- Senza IPTV il popup porta alle impostazioni IPTV; senza corrispondenze apre la TV.
- Le parole delle competizioni sono poche e fisse: un canale chiamato diversamente («UCL Napoli») si aggiunge alla lista.
