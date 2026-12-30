# Flussi dell'app

Mappa delle schermate e dei passaggi tra loro, ricavata dal codice e da un giro completo col telecomando sull'emulatore
(2026-12-18, `tools/esplora.py`). Serve a vedere a colpo d'occhio dove si arriva da dove e quali stati ha il player.

## Schermate

```mermaid
stateDiagram-v2
    [*] --> Home
    Home --> Wizard: primo avvio
    Wizard --> Impostazioni: Account Nuvio
    Home --> Barra: ← dal bordo
    Barra --> Home
    Barra --> Cerca
    Barra --> Film
    Barra --> Serie
    Barra --> TV
    Barra --> Calendario
    Barra --> App
    Barra --> Impostazioni
    Barra --> Sport: «presto disponibile» (solo un messaggio)

    Home --> Dettaglio: OK su hero (Altre info) o su una locandina
    Home --> Fonti: Continua a guardare mai riprodotto qui / «Continua con un'altra fonte»
    Home --> Player: Continua a guardare con fonte salvata, predefinita o ultima riprodotta
    Home --> Player: canale preferito (diretta)
    Home --> Salvaschermo: inattività
    Salvaschermo --> Home: un tasto

    Film --> Dettaglio
    Serie --> Dettaglio
    Cerca --> Dettaglio
    Cerca --> Player: canale (diretta)
    Calendario --> Dettaglio

    Dettaglio --> Fonti: Riproduci / episodio / «Riproduci manualmente»
    Dettaglio --> Player: fonte predefinita (caricamento del player)
    Dettaglio --> Trailer: YouTube

    Fonti --> Player: OK su una fonte, o subito con fonte pronta/predefinita
    Player --> Fonti: «Fonti», episodio dal pannello, predefinita che non parte
    Player --> Player: prossimo episodio (stessa schermata)

    TV --> Player: canale
    TV --> Impostazioni: «Configura IPTV» (sezione IPTV)
    App --> AltraApp: OK
    Impostazioni --> Wizard: Configurazione guidata
    Impostazioni --> ImpostazioniTV: Sistema → Impostazioni della TV
```

Film e Serie sono hero più i cataloghi degli addon di quel tipo (ADR 0035). Indietro torna alla schermata di prima; dalla barra laterale si parte sempre dalla Home (la pila resta Home → pagina).
Dopo il passaggio al prossimo episodio la selezione fonti dell'episodio di prima si chiude da sola.
Nelle fonti, a sinistra, i fornitori con sorgenti salgono in alto man mano che rispondono (il predefinito per primo); in fondo restano chi cerca ancora e chi non ha trovato niente. Il focus parte da quell'elenco e segue sempre lo stesso fornitore: → o OK entra nelle sorgenti (se ce ne sono già), ← torna al fornitore scelto.

## Player

```mermaid
stateDiagram-v2
    [*] --> Caricamento: sfondo e logo che pulsa
    Caricamento --> Ricerca: senza indirizzo, con fonte predefinita o ultima riprodotta
    Ricerca --> Caricamento: trovata
    Ricerca --> Fonti: non trovata in 30 s
    Caricamento --> Riproduzione: primo fotogramma
    Caricamento --> Errore
    Errore --> Ricerca: fonte salvata scaduta (nella predefinita o, senza, dallo stesso fornitore)
    Errore --> Fonti: predefinita o ultima fonte che non parte

    Riproduzione --> Comandi: ↑ ↓ MENU (focus su Play)
    Comandi --> Riproduzione: 5 s senza tasti / Indietro
    Comandi --> Pannello: Audio, Sottotitoli, Episodi
    Pannello --> Comandi: Indietro o scelta
    Riproduzione --> Pausa: OK
    Pausa --> StaiGuardando: 6 s senza tasti
    StaiGuardando --> Comandi: un tasto

    Riproduzione --> Salta: dentro intro / riassunto / titoli (dati TheIntroDB + IntroDB + AniSkip)
    Salta --> Riproduzione: OK (salto preciso) o fine del tratto
    Riproduzione --> Prossimo: inizio dei titoli, o ultimi 90 s / 6%
    Prossimo --> Riproduzione: Indietro (nascosto, torna con i comandi)
    Prossimo --> ProssimoEpisodio: OK, fine del conto alla rovescia, fine del file
    ProssimoEpisodio --> Caricamento: fonte pronta o predefinita
    ProssimoEpisodio --> Fonti: nessuna delle due
```

Regole dei pulsanti «Salta» e «Prossimo»:
- «Salta intro» / «Salta riassunto» / «Salta i titoli» / «Vai alla scena dopo i titoli» secondo il tratto; durante la scena dopo i titoli non c'è.
- Per l'avvio automatico la scelta della serie («Titoli di coda e prossimo episodio») vale più di quella generale.
- Con «Avvio automatico» spento «Prossimo episodio» non compare da solo: c'è solo a comandi aperti.
- Con «Prossimo episodio» a schermo «Salta i titoli» non compare.
- A comandi chiusi il focus sta su «Prossimo» o, se non c'è, su «Salta»; ←/→ passano dall'uno all'altro.
- Il conto alla rovescia parte solo con fonte pronta o predefinita e se non c'è una scena dopo i titoli da vedere.

## Giro del 2026-12-18: cosa è emerso

| Dove | Problema | Stato |
| --- | --- | --- |
| Player | «Fonti», episodio dal pannello e predefinita che non parte facevano crashare l'app (`SourcesActivity$Companion`): si tornava alla Home | corretto |
| TV | Senza account IPTV → portava il focus sulla lista vuota (focus invisibile) | corretto |
| TV | Vicolo cieco: «aggiungilo in Impostazioni → IPTV» senza modo di andarci | corretto: pulsante «Configura IPTV» |
| Impostazioni, Configurazione guidata | La riga IPTV diceva «aggiungilo in Impostazioni → IPTV» anche lì dentro (troncato) | corretto: «Non configurata» |
| Elenchi (Applicazioni, Film/Serie, Cerca, TV, righe della Home) | Una lista vuota poteva prendere il focus | corretto |
| Barra laterale | «Sport» mostra solo «presto disponibile» | da decidere |
| Impostazioni → Aspetto | «Sfondo» non si vede più: era dei layout della Home tolti (ADR 0034) | da decidere |
| Home | La trama dell'hero, che scorre da sola, mostrava righe tagliate a metà di netto | corretto: sfuma sui bordi |
| Configurazione guidata | Sotto la riga col focus c'è una banda d'ombra scura | estetico, aperto |

Il giro si rifà con `tools/esplora.py` (emulatore acceso e app configurata): percorre ogni schermata e segnala focus perso,
elementi tagliati, elementi visibili non raggiunti, crash. Gli elementi «non raggiunti» vanno guardati a mano: il giro va
solo verso destra e in basso (più un passaggio in alto), quindi segnala anche il cast o le sezioni delle Impostazioni, che
si raggiungono con ←.
