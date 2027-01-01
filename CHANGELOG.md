# Changelog

Una sezione per versione, la più nuova in alto (ADR 0011).

## [0.25.4] - 2027-01-01

- Pannello di casa: se la TV spegne il Debug ADB, l'app lo riaccende da sola. Senza, Home Assistant non vede la TV accesa e il titolo premuto sul tablet non parte. Serve lo stesso permesso del tasto Home; si spegne da «Tieni acceso il Debug ADB» in Impostazioni → Sistema, che compare con il pannello collegato.

## [0.25.3] - 2026-12-31

- Tasto Home: a volte, per esempio uscendo da una sorgente HDMI, la TV restava sulla home di Amazon e premere ancora Home non serviva. Ora a ogni pressione l'app ricontrolla per qualche secondo chi è davanti e torna a ron1n tvOS. Le Impostazioni della TV restano raggiungibili.
- Il servizio del tasto Home ora può vedere quale app è davanti. Non legge quello che mostra.
- Il log scrive ogni pressione di Home e cosa ha deciso il servizio.

## [0.25.2] - 2026-12-31

- Tasto Home: se la TV spegne il servizio che lo riporta a ron1n tvOS, l'app lo riaccende da sola, anche dopo un riavvio o un aggiornamento. Serve un permesso da dare una volta sola dal computer: `adb shell pm grant it.ron1n.tvos android.permission.WRITE_SECURE_SETTINGS`.
- «Forza il tasto Home» in Impostazioni → Sistema dice se il servizio sta lavorando davvero e, con il permesso, lo riaccende con OK. Sulla Fire TV non manda più alla pagina Accessibilità, dove il servizio non compare.
- Il log scrive quando il servizio si perde e quando viene riacceso.

## [0.25.1] - 2026-12-31

- Fonti: i plugin danno di nuovo le loro sorgenti. Nella 0.25.0 rispondevano, ma l'app non riusciva a leggere la risposta e restava solo On Demand.
- Home, Film e Serie: l'immagine di sfondo sfuma di nuovo nel nero a sinistra, senza la striscia dal bordo netto.
- Il log scrive quante fonti dà ogni addon.

## [0.25.0] - 2026-12-31

- Avvio: righe, canali, meteo e partite salvati si leggono mentre si vede l'animazione, non più uno dopo l'altro sul thread dell'interfaccia.
- L'app pesa circa un terzo in meno: il codice che non serve resta fuori, e quello di Home e player si compila all'installazione.
- Video: la memoria usata per il video già scaricato ha un limite che segue la TV (prima poteva arrivare a 138 MB), anche per trailer e anteprime.
- Torrent grandi: il player aspetta fino a 90 secondi ogni pezzo e riprova, invece di arrendersi dopo 15 secondi. Si usano anche i tracker e il nome del file indicati dalla fonte, e se un torrent non parte il log dice perché.
- TV in diretta: cambiare categoria non ripassa più tutti i canali, e la guida smette di aggiornarsi quando è dietro al player. I programmi in onda si aggiornano da soli.
- Home: a ogni rientro si aggiornano solo le righe cambiate.
- Home, Film e Serie: immagini di sfondo, trailer e sfumature si disegnano in un passaggio solo, quindi scorrere pesa meno sulla TV.
- Dettaglio delle serie: gli episodi si preparano quando stanno per comparire. Una stagione con centinaia di episodi non blocca più l'app.
- Plugin: lavorano sei alla volta e a bassa priorità, senza rallentare lo schermo. Il tempo di ciascuno parte quando tocca a lui.
- Fonti: la ricerca nei film della tua IPTV non ferma più lo schermo (sulla TV erano 2,7 secondi).
- Schede e ricerca: le risposte ancora valide restano su disco e non si riscaricano.
- HDMI: il widget e la riga «Sorgenti» usano la stessa schermata.
- Il log dell'app segna quando l'interfaccia resta ferma oltre 0,7 secondi, e dove.
- Tolto lo sfondo personalizzato, che non si vedeva più.

## [0.24.3] - 2026-12-31

- Pannello di casa: un titolo fatto partire dal tablet a TV spenta parte anche se la TV si è appena accesa. L'app aspetta la rete, tiene la richiesta finché il titolo non si apre e non resta più ferma ad aspettare la sincronizzazione completa con Nuvio.
- Pannello di casa: un titolo che sulla TV non risulta a metà parte lo stesso, invece di fermarsi sulla scheda. Se non è mai partito da questa TV e non ha una fonte predefinita, la fonte si sceglie ancora dall'elenco.

## [0.24.2] - 2026-12-31

- Passando da un HDMI all'altro la Home fa meno lavoro a ogni rientro: le righe si ridisegnano solo se è cambiato qualcosa, e gli aggiornamenti in rete ripartono solo se ci resti almeno un secondo e mezzo.
- Guida TV: uscendo e rientrando mentre si scaricava, ogni passaggio metteva in coda un altro scaricamento intero. Ora è uno solo.
- Mentre guardi un HDMI o un video, le animazioni della Home nascosta si fermano, e l'app non rilegge più i dispositivi collegati a ogni avviso della TV.
- Film e Serie: il carosello non cambia più immagine mentre hai un'altra schermata davanti.

## [0.24.1] - 2026-12-30

- Fonti: mentre si caricano, i fornitori che hanno già sorgenti salgono in alto uno dopo l'altro; quelli che stanno ancora cercando e quelli senza sorgenti vanno in fondo. La fonte predefinita è la prima appena ha sorgenti. Se sei su un fornitore ci resti, anche quando cambia posto.

## [0.24.0] - 2026-12-30

- Con [ron1n Metadata](https://github.com/1r0n51uv/ron1n-metadata) acceso, tutte le righe di Home, Film e Serie vengono da lì, che unisce già i cataloghi degli altri addon. Le righe prese direttamente dagli altri addon non compaiono più: si scelgono dalla paginetta di ron1n Metadata.
- Il carosello di Film e quello di Serie mostrano le tendenze di ron1n Metadata o un'altra sua riga. Se avevi scelto il catalogo di un altro addon si torna a «Di tendenza».
- Salvaschermo: i titoli sono quelli di tendenza di ron1n Metadata e la tua libreria, con nomi e sfondi di ron1n Metadata. Non arrivano più dalle tendenze di TMDB.
- Se ron1n Metadata non risponde, righe, carosello e salvaschermo tengono l'ultima copia salvata invece di passare a TMDB.
- Gli altri addon continuano a dare fonti e sottotitoli. Senza ron1n Metadata l'app funziona come prima.
- Il log non contiene più gli indirizzi degli addon, che possono avere dentro una chiave.

## [0.23.3] - 2026-12-29

- Anime: «Salta riassunto» funziona di nuovo, e con lui le sigle che solo AniSkip conosce. Il servizio che abbinava ogni anime ai suoi tempi risponde vuoto per tutti i titoli; ora l'app legge gli abbinamenti dall'elenco originale, lo tiene in memoria e lo rinnova ogni settimana.
- Anime: i salti arrivano anche per le serie con speciali legati allo stesso titolo (Naruto) e per le stagioni divise in due parti.
- Un errore di rete non toglie più i salti di una serie fino al riavvio dell'app.

## [0.23.2] - 2026-12-29

- «Continua a guardare» senza sorgente predefinita riparte dall'ultima fonte riprodotta. Prima si apriva l'elenco delle fonti se l'indirizzo era scaduto, se la fonte era un torrent o se toccava all'episodio dopo; ora l'app la cerca di nuovo dallo stesso fornitore e la fa partire dal punto in cui eri. Per l'episodio dopo sceglie, dallo stesso fornitore, la stessa qualità se c'è. L'elenco si apre solo se quel fornitore non trova niente o la fonte non parte.

## [0.23.1] - 2026-12-29

- Film e Serie: le righe delle categorie (Azione, Avventura, Commedia…) e ogni altra riga accesa su un addon compaiono appena apri la pagina. Prima l'app rileggeva l'elenco delle righe solo ogni 12 ore.
- Home: le righe nuove o tolte su un addon si aggiornano entro dieci minuti.
- Film e Serie: le righe già note compaiono senza aspettare la risposta degli addon, e se una non si carica l'app la richiede da sola.

## [0.23.0] - 2026-12-29

- Pannello di casa: con l'indirizzo di un webhook di Home Assistant (Impostazioni → Sistema → «Pannello di casa»), il tablet all'ingresso mostra cosa c'è nel player, dove sei arrivato e se è in pausa. Dal tablet si fa ripartire un titolo di «Continua a guardare».
- Player: i tasti play, pausa, avanti e indietro valgono sempre. Prima, con i comandi aperti o con «Stai guardando» a schermo, play non faceva ripartire il video.

## [0.22.1] - 2026-12-29

- Se la sorgente predefinita non trova niente si apre l'elenco delle fonti. Prima l'app si chiudeva.

## [0.22.0] - 2026-12-29

- Con l'addon [ron1n Metadata](https://github.com/1r0n51uv/ron1n-metadata) acceso, tutto quello che vedi di film e serie viene da lì: titoli, trame, immagini, stagioni, episodi, cast, trailer, voti, ricerca, carosello e uscite del calendario. Lo stesso titolo è uguale da qualunque riga lo apri.
- I titoli simili, il carosello e il calendario non mostrano più le lingue che nascondi nella paginetta di ron1n Metadata.
- Se l'addon non risponde si usa TMDB, come prima.
- Si aprono anche i titoli che gli addon danno senza id IMDb: prima la scheda dava errore.
- Righe: le immagini si scaricano nella misura giusta anche dagli addon che le mandano in 4K.

## [0.21.14] - 2026-12-29

- Sigla riconosciuta dall'audio (in prova, spenta di base): Impostazioni → Player → «Riconoscimento della sigla». In un episodio apri «Salti» nel player e scegli «La sigla inizia qui», poi, quando finisce, «La sigla finisce qui». Negli altri episodi l'app la riconosce mentre guardi, anche se parte in un altro momento, e mostra «Salta» fino alla fine giusta. Non scarica niente in più. I ritardi scelti per la serie restano per quando non la riconosce.
- «Cercala da sola» (sperimentale): l'app cerca il pezzo d'audio che si ripete tra un episodio e l'altro, senza che tu segni niente. Deve sentire la sigla per intero in due episodi, poi la riconosce dal terzo.
- Si sceglie quanto dev'essere sicura prima di mostrare «Salta», e se decodificare nell'app l'audio Dolby e DTS, che altrimenti non può ascoltare. Le sigle imparate si dimenticano da lì o, per una serie sola, da «Salti».
- Limiti: quando la sigla cambia va segnata di nuovo; non vale per riassunti e titoli di coda.

## [0.21.13] - 2026-12-29

- Barra laterale: con la barra aperta, ← non sposta più le card dietro. Il focus resta sulle voci finché non chiudi la barra. Vale nel Dettaglio, in Home e in tutte le altre pagine con la barra.
- TV in diretta: i canali che finiscono di caricarsi non tolgono più il focus alla barra aperta.

## [0.21.12] - 2026-12-29

- Serie: con «Avvio automatico» spento nelle impostazioni ma acceso per una serie, sui titoli di coda compare subito «Prossimo episodio» e parte da solo. Prima compariva «Salta i titoli». Se per la serie scegli «no», non parte da solo nemmeno con l'interruttore generale acceso.
- Player: la scritta «Prossimo episodio · S9E269» sulla scheda con anteprima si legge intera anche quando il titolo dell'episodio è corto.
- Fonti: a sinistra tutti i fornitori (AnimeUnity, AnimeSaturn…), a destra le sorgenti di quello scelto. Si vedono tutti da subito, ognuno col suo caricamento e poi col numero di sorgenti trovate; chi non trova niente resta in elenco, attenuato. Se ne scegli uno che sta ancora cercando resti lì, e le sue sorgenti compaiono a destra quando arrivano. «Tutte» le mostra insieme. I filtri in alto, che uscivano tagliati, non ci sono più.
- Da «Continua a guardare» alla pagina del titolo non si passa più da una schermata nera: l'immagine che si vede (anche quella dell'anteprima in corso) resta finché non è pronto lo sfondo della pagina.
- Home: quando un'anteprima o un trailer si ferma, il video sfuma sull'immagine del titolo invece di passare dal nero.
- Serie: nel menu «Salto automatico» la voce si chiama «Titoli di coda e prossimo episodio».

## [0.21.11] - 2026-12-29

- «Continua a guardare»: tenendo premuto un titolo, «Continua con un'altra fonte» apre la selezione delle fonti, anche con una fonte salvata o una sorgente predefinita. Il film o l'episodio riprende dal punto in cui eri.

## [0.21.10] - 2026-12-28

- «In arrivo» mostra solo quello che è in corso o deve ancora iniziare. Prima ci restavano gli episodi già usciti, quelli del giorno prima e le partite finite.
- La riga «In onda ora» non c'è più. Le partite delle squadre preferite e le puntate delle serie che segui, mentre sono in corso, stanno all'inizio di «In arrivo» e poi spariscono. Per le puntate serve la guida TV, e OK apre il canale.
- Nuova riga «Nuovi episodi», dov'era «In onda ora»: solo gli episodi delle serie che segui usciti nelle ultime due settimane e non ancora visti.
- Un episodio segnato come visto a mano o su Nuvio non risulta più nuovo.
- Senza rete «In arrivo» tiene l'elenco di prima invece di svuotarsi.
- Righe: ← e → restano nella riga. Sull'ultima card → non passa più a una card di un'altra riga.
- Righe: su e giù arrivano sempre alla prima card, e la riga che lasci torna all'inizio. Vale in Home, Film, Serie, Dettaglio, Calendario, Cerca e Sport. Nel Dettaglio si arriva ancora sulla stagione scelta e sull'episodio in corso.
- Barra laterale: si apre sempre al primo ← dal bordo, col focus sulla voce della pagina aperta. Prima ← poteva finire su una card di un'altra riga; dai widget passava dalle righe; nel Dettaglio la barra si apriva senza focus, e durante il caricamento non si apriva.
- Film e Serie: tolta la card «Vedi tutto» in fondo alle righe, con la griglia che apriva.
- «Riproduci» e «Riprendi»: il menu di OK tenuto premuto, lo stesso dei tre puntini, si apre anche se il pulsante si aggiorna mentre tieni premuto.
- Icone nuove per «Ricomincia dall'inizio» e «Rimuovi dalla libreria».
- Testi: «Rimuovi» al posto di «Togli» ovunque.

## [0.21.9] - 2026-12-27

- Player: con «Avvio automatico» del prossimo episodio spento, il pulsante «Prossimo episodio» non compare più da solo alla fine, nemmeno con «Anteprima e titolo sul pulsante» acceso. Lo trovi aprendo i comandi; nei titoli di coda resta «Salta i titoli».
- Player: con «Avvio automatico» spento, il salto automatico dei titoli di coda funziona anche quando c'è un episodio dopo. Prima quell'interruttore non faceva niente.
- Salti: i ritardi scelti per una serie spostano solo i tempi incerti. Quelli segnati su un video lungo come il tuo restano come sono.
- Player: nuovo pulsante «Salti» negli episodi (o tieni premuto «Salta»). Dal punto in cui sei dici «La sigla finisce qui», «Il riassunto finisce qui» o «I titoli di coda iniziano qui», oppure sposti ogni tratto di un secondo con ← →. Vale per quell'episodio e per le fonti con la stessa durata; OK su un tratto lo riporta com'era.
- Salti: i tempi di TheIntroDB con una sola segnalazione non sostituiscono più quelli di IntroDB, riempiono solo quello che manca. Su One Piece 210 la sigla finiva a 171 secondi invece di 102.
- Salti: i titoli di coda di TheIntroDB valgono anche quando c'è una scena dopo i titoli, e si fermano prima della scena. Su Jujutsu Kaisen 3 «Prossimo episodio» compariva 44 secondi prima dei titoli.
- Anime: ogni tempo di AniSkip si riporta al tuo video secondo la durata del video su cui è stato segnato. Prima contava una durata sola per tutto l'episodio, e la sigla finale poteva slittare di una ventina di secondi.
- Salto automatico: se lo annulli con Indietro resta annullato anche quando arrivano i tempi di un'altra fonte, e il pulsante non ricomincia a riempirsi.

## [0.21.8] - 2026-12-26

- Salti: nuova fonte di tempi, [TheIntroDB](https://theintrodb.org), per gli episodi. Se i suoi tempi sono stati segnati su un video lungo come quello che guardi, vengono prima di quelli di IntroDB; altrimenti riempiono solo quello che manca. AniSkip completa gli anime come prima.
- Tolta la prova che cercava la sigla dall'audio degli episodi, con la sua voce nelle impostazioni.
- «Continua a guardare» e «Riproduci»: una sorgente predefinita che dà solo torrent ora parte da sola, dal punto in cui eri rimasto. Vale anche per il prossimo episodio. Prima si apriva l'elenco delle fonti. Se il torrent non parte o lo annulli, si torna all'elenco.
- «Continua a guardare»: tenendo premuto un titolo, «Disattiva riproduzione automatica» ferma l'anteprima che parte in alto e l'apertura del player da sola, solo per quel titolo. Per tutti i titoli resta l'interruttore nelle impostazioni.
- Sottotitoli: se li spegni in un film o in una serie restano spenti, anche negli altri episodi. Per riaverli in automatico basta sceglierne uno dal pannello.

## [0.21.7] - 2026-12-23

- Prova della sigla dall'audio: la lettura non si ferma più con «IllegalStateException». Android chiudeva il decoder tra il download di un pezzo e l'altro; ora l'audio si decodifica tutto insieme, a download finito.
- Prova della sigla dall'audio: se esci dal player a metà, la parte iniziale già letta resta e non si riscarica.

## [0.21.6] - 2026-12-23

- Prova, spenta di default: Impostazioni → Player → «Prova: cerca la sigla dall'audio». Per gli episodi in HLS confronta l'audio con quello del prossimo e mostra dove trova sigla e titoli di coda, accanto ai tempi usati ora. Non cambia i salti.

## [0.21.5] - 2026-12-23

- Serie: i ritardi dei salti valgono da subito. Prima, aspettando i tempi di AniSkip, il salto (anche automatico) usava per un po' quelli senza ritardo. «Ritardo prossimo episodio» ora vale anche quando non si conoscono i titoli di coda.
- Impostazioni → Player → «Salto automatico»: sigla e riassunto hanno ciascuno il suo interruttore. Chi aveva acceso quello unico li ritrova accesi tutti e due.
- Salto automatico: non salta più appena si entra nel tratto. Compare il pulsante, si riempie e alla fine salta; Indietro lo fa sparire e il tratto si guarda. Spostandosi il conto ricomincia, così sigla e riassunto si possono rivedere anche dalla barra.
- Film e serie: «Salto automatico» nel menu di «Riproduci» tenuto premuto lo accende o lo spegne solo per quel titolo (sigla, riassunto, titoli di coda). Finché non lo si sceglie vale quello delle impostazioni.

## [0.21.4] - 2026-12-23

- Player: per i flussi HLS le anteprime si preparano molto più in fretta. Il decoder resta aperto da un'immagine all'altra invece di riaprirsi ogni volta, e i pezzi si scaricano due alla volta.
- Player: l'ombra di «Salta» e «Prossimo episodio» è lunga quanto il pulsante. Prima si stringeva e si spostava di lato.

## [0.21.3] - 2026-12-23

- Player: le anteprime mentre scorri il video arrivano prima. Per i flussi HLS si scarica solo l'inizio di ogni pezzo, senza il tentativo che spesso andava a vuoto; intanto che arriva l'immagine giusta si vede quella più vicina già pronta.

## [0.21.2] - 2026-12-23

- Aggiornamenti: se l'installazione viene annullata, fallisce o non dà risposta, la barra non resta più ferma su «Installazione in corso»: ripropone l'aggiornamento o dice che non è riuscito. Durante l'installazione c'è anche «Chiudi».
- Impostazioni → Sistema: nuova voce «Riavvia l'app».

## [0.21.1] - 2026-12-22

- Player: le anteprime mentre scorri il video ora ci sono anche per i flussi HLS (es. AnimeUnity), prese dalla qualità più leggera. Se l'immagine non è ancora pronta compare subito il riquadro col tempo, e si riempie appena arriva.
- Sport: su e giù passano da una riga alla successiva senza saltare tra le partite e la classifica; tra le card si resta nella stessa colonna, e tornando su una riga si ritrova l'ultima card. Finite le giornate di una competizione, → va alla classifica e ← apre la barra laterale. Quando la pagina si aggiorna, scorrimento e focus restano dov'erano.
- Player: se il decoder della TV si blocca mentre si fanno le anteprime, il video riparte da solo dallo stesso punto, senza anteprime. Prima poteva restare fermo.

## [0.21.0] - 2026-12-22

- Sport: riga «Highlights» con gli ultimi video dei canali YouTube ufficiali dei campionati scelti, prima quelli della squadra preferita, e una ricerca su YouTube. OK su una partita finita mostra i suoi highlights; i canali restano in fondo all'elenco. I video si vedono nell'app, senza YouTube installato.
- Player: spostandosi avanti o indietro compare sopra la barra un'anteprima del punto in cui si arriva. Si spegne in Impostazioni → Player → «Anteprime mentre scorri il video». Solo per film ed episodi in un file unico fino al Full HD: non per torrent, HLS, 4K e HDR, né per l'On Demand del provider se l'abbonamento permette un solo flusso alla volta.
- TV in diretta: se il canale si interrompe l'app si riconnette da sola, fino a 8 tentativi con attese crescenti. Prima restava l'errore a schermo, anche dopo essere passati a un canale che funzionava.
- Guida TV: un download interrotto a metà non prende più il posto della guida che c'era; si riprova dopo mezz'ora invece di 12 ore. Ogni guida (del provider e aggiuntiva) si aggiorna per conto suo.
- IPTV: server di riserva per l'account Xtream (Impostazioni → IPTV, o dal telefono). Se il principale non risponde si passa al successivo, per canali, guida, film e serie.
- Sport: tra i canali di una partita viene per primo quello guardato l'ultima volta (almeno un minuto) per la stessa partita, o per la stessa squadra in quella competizione.

## [0.20.10] - 2026-12-21

- Player: spostandosi avanti o indietro a comandi chiusi, «Salta intro» (e gli altri salti) e «Prossimo episodio» salgono sopra la barra di avanzamento invece di coprirla, e tornano giù quando sparisce.
- Player: chiudendo un pannello (sottotitoli, audio, episodi, fonti), con Indietro o scegliendo una voce, il focus torna sul pulsante da cui lo si era aperto, non su Play/Pausa.
- Player: «Fonti» apre l'elenco in un pannello sopra il video, che continua. La fonte in uso è segnata; scegliendone un'altra il player passa a quella dallo stesso punto. Per un torrent il video si ferma mentre si prepara; annullando o se non parte si riprende quello di prima.
- Player: passando al prossimo episodio non si riparte più dal punto ereditato dall'anteprima dell'hero.
- Barra laterale: «Liquid Glass» ora è sempre vetro. Con i pannelli «Scuri» restava la fascia sfumata, e il vetro era solo una copia sfocata dello sfondo: chiusa ora è limpida, con i bordi in luce, e si smeriglia aprendosi.
- Barra laterale: nuova scelta «Liquid Glass scuro». Lo stile non dipende più da quello dei pannelli; chi l'aveva già in vetro mantiene il tono che vedeva.
- Impostazioni: le voci con più valori aprono un elenco, con quello attuale segnato, invece di cambiare a ogni pressione (stile della barra laterale, timer dei salti, zoom, sottotitoli, trailer, salvaschermo, margini…).

## [0.20.9] - 2026-12-21

- Dettaglio di film e serie: in fondo la riga «Contenuti simili», come in ron1n-tv: i consigli di TMDB (o i titoli simili, se TMDB non ha consigli). OK apre il loro dettaglio.
- Player: «Durata dei salti» ora è quello che si intendeva, cioè la durata dell'animazione dei pulsanti. Impostazioni → Player → «Timer di «Salta» e «Prossimo episodio»»: 5, 8, 10, 15 o 20 secondi (predefinito 8 per tutti e due; prima «Prossimo episodio» ne durava 10). Le frecce ← → tornano a saltare sempre di 10 secondi e l'opzione dei secondi è stata tolta.
- Barra laterale: nuova opzione Impostazioni → Aspetto → «Stile della barra laterale». Con «Liquid Glass» la barra è una capsula di vetro staccata dal bordo, chiara o scura come lo stile dei pannelli, con le voci a pillola; «Scura sfumata» è quella di prima (resta la predefinita).
- All'avvio dell'app, un'animazione col logo di ron1n: il marchio entra con un piccolo rimbalzo, un taglio di luce lo attraversa e la schermata si dissolve sulla home, che intanto si prepara (circa 1,3 s, nessun ritardo all'apertura).
- Barra degli aggiornamenti più bassa: meno spazio sopra e sotto, titolo e pulsanti un po' più piccoli, sempre centrati.
- «Prossimo episodio» con anteprima: il pulsante si riempie di bianco durante il conto alla rovescia come quello semplice (prima solo una barra in basso), con titolo e scritte che si scuriscono.
- Carosello di Film, Serie e Home: il contorno del focus sui pallini (e il pulsante ingrandito) non è più tagliato a sinistra: il blocco di testo ha più margine e i pallini non ne escono.
- Impostazioni: etichette riscritte in italiano e in inglese, più chiare e uniformi («Avvio automatico», «Margini di sicurezza dello schermo», «Cerca aggiornamenti», «Add-on» in inglese…). Nel Player le voci sono riordinate per argomento: comandi, «Sottotitoli» (dimensione, colore e stile in una tendina), salto automatico, timer dei pulsanti e «Prossimo episodio» (avvio automatico e anteprima in una tendina).

## [0.20.8] - 2026-12-21

- Solo IPTV (nessun addon o plugin che dia fonti): «Riproduci» si attiva appena il provider ha una fonte On Demand e la fa partire subito, senza la selezione delle fonti: l'unica che c'è o, se sono più di una, quella con la risoluzione più alta. Così anche gli episodi della lista. «Riproduci manualmente» (Riproduci tenuto premuto o ⋮) apre la selezione come prima.
- IPTV: gli elenchi On Demand del provider (film e serie) si scaricano in sottofondo dalla home, una volta al giorno: con un provider lento la prima ricerca di fonti non aspetta minuti.
- Player: nuova opzione in Impostazioni → Player, «“Prossimo episodio” con anteprima e titolo». Accesa, il pulsante mostra l'immagine dell'episodio, «Prossimo episodio · S1E2» e il titolo; il conto alla rovescia è la barra sul bordo in basso.
- Episodi visti: dai titoli di coda (o negli ultimi minuti, se non si conoscono) l'episodio conta come visto, anche sotto il 90% e anche su Nuvio. Prima, passando al prossimo episodio o uscendo ai titoli, restava «da vedere».
- Episodi visti: chi finisce un episodio va anche tra i «visti» senza limite, non solo nella lista delle ultime 60 voci, da cui gli episodi più vecchi uscivano tornando «da vedere». Così anche gli episodi finiti che arrivano da Nuvio.
- «Rimuovi da Continua a guardare» non toglie più il segno di visto all'episodio finito.

## [0.20.7] - 2026-12-21

- Calcio: la partita in corso della squadra del cuore mostra risultato e minuto nel widget e nella pagina Sport, invece di restare sull'orario d'inizio. Oltre ai tabelloni del mese (che ESPN aggiorna in ritardo) si legge quello del giorno, e per una partita iniziata da meno di 3 ore ma ancora «da giocare» stato e punteggio vengono dal riepilogo dell'evento. La pagina Sport aperta si aggiorna da sola (ogni 5 minuti con una partita in corso).
- Player: la durata dei salti con ← → (e coi tasti avanti / indietro del telecomando) si sceglie in Impostazioni → Player → «Durata dei salti»: 5, 10, 15, 30 o 60 secondi (prima sempre 10).
- Configurazione guidata: i pulsanti dei dialoghi (conferme, nome, città, tasto Home) non sono più tagliati a destra quando hanno il focus; le scelte vanno su due righe invece di troncarsi e hanno più margine per l'ingrandimento del focus.
- Configurazione guidata: account Nuvio e lista IPTV hanno un passo ciascuno e vanno configurati; per andare avanti senza bisogna confermarlo. Il link IPTV si incolla dal telefono (QR) o si scrive col telecomando. «Salta» al primo passo c'è solo se Nuvio e IPTV sono già a posto; riaperta dalle Impostazioni, Indietro dal primo passo la chiude.
- Pannello web dal telefono: solo la lista IPTV (tolti profilo, addon e repository di plugin, che si gestiscono dalla TV o arrivano da Nuvio).
- IPTV: basta il link M3U del fornitore. Da un link come `http://server.com/get.php?username=…&password=…&type=m3u_plus&output=ts` si prendono server (schema, host e porta), utente e password e si configura l'account Xtream (con guida, film e serie); il resto del link si scarta. Anche un link così salvato prima diventa l'account Xtream.
- Barra degli aggiornamenti: scritte e pulsanti al centro della fascia in verticale (prima stavano in basso).
- Icona e banner con nomi nuovi e dichiarati anche sull'activity della home, così Fire TV (che li tiene in cache) mostra l'icona di ron1n invece di quella vecchia.

## [0.20.6] - 2026-12-21

- Aggiornamenti: la versione installata si legge da Android invece che da una costante copiata nel codice al momento della compilazione. Con una build incrementale la costante poteva restare quella di prima, e l'app proponeva di aggiornare alla versione che aveva già.

## [0.20.5] - 2026-12-20

- «Forza tasto Home» (prima «Fix tasto Home (Fire TV)»): ora c'è su tutte le TV, nella configurazione guidata e in Impostazioni → Sistema, con un interruttore nell'app. Col servizio di accessibilità acceso il tasto Home riporta a ron1n tvOS anche su Google TV e Android TV, non solo su Fire TV. Nelle Impostazioni OK accende e spegne, tenuto premuto spiega come attivare il servizio.
- Film e Serie TV: logo, trama e pulsanti del carosello non escono più dal bordo alto sulle TV che tagliano i bordi (o con lo zoom sopra il 100%); se serve il logo si rimpicciolisce.
- Barra degli aggiornamenti: scritte e pulsanti stanno nell'area sicura in alto e «Installa» / «Più tardi» col focus non sono più tagliati.
- Riaccendere «Forza tasto Home» col servizio di accessibilità spento non chiude più l'app: il dialogo che spiega come attivarlo mette il focus su «Apri Accessibilità».

## [0.20.4] - 2026-12-19

- Logo di ron1n: icona dell'app e banner della TV col samurai di ron1n-tv; in cima alla barra laterale il marchio, e aperta anche «ron1n tvOS» nel carattere del logo di ron1n-tv (Chakra Petch).
- Serie: un terzo ritardo, «Ritardo riassunto», nel menu di «Riproduci» e nel ⋮ del dettaglio. Finché non lo si sceglie segue quello dell'intro, come prima.
- Widget sport (tutti gli stili tranne il classico, che già lo faceva): chiuso mostra la partita in corso col risultato al posto della prossima; con più partite in corso le mostra una alla volta ogni 5 secondi. Le righe piccole sotto hanno il punteggio delle partite in corso o finite.
- README con badge, release, funzionalità e screenshot dall'emulatore.

## [0.20.3] - 2026-12-19

- Player, comandi «A sinistra»: il primo pulsante è Play/Pausa, poi gli altri.
- Aggiornamenti: si controllano ogni volta che si torna alla home (al più una volta al minuto), non più solo all'avvio.

## [0.20.2] - 2026-12-19

- Widget delle sorgenti più piccolo: con un dispositivo solo un quadrato piccolo (82 dp, prima 121) invece di mezzo widget.
- «Continua a guardare»: l'icona della fonte salvata in alto a sinistra più piccola e non più tagliata in basso.

## [0.20.1] - 2026-12-19

- Riquadri dei dispositivi HDMI: solo il logo sul colore del tipo, uguale in tutto il riquadro (prima in alto si vedeva una fascia di un altro colore); col focus il logo non sale più ma si ingrandisce, e compaiono nome e porta. PS5 con la nuova immagine (logo PlayStation sulle palme) a tutto riquadro.
- Icona del Wi-Fi: l'arco più grande non è più tagliato in alto.
- Saluto della home più grande e un po' più in basso.
- Player: due stili dei comandi (Impostazioni → Player → «Comandi del player»). «A sinistra, tempo a destra» (predefinito): la capsula a sinistra e il tempo trascorso / durata a destra sotto la barra, come all'inizio. «Al centro, tempi nel vetro»: la capsula al centro con trascorso e rimanente alla fine del vetro. In tutti e due la capsula è larga quanto i pulsanti, senza spazi vuoti (prima i lati si allargavano per tenere Play al centro).
- Serie: due ritardi separati nel menu di «Riproduci» (e ⋮ nel dettaglio), «Ritardo intro» per sigla e riassunto e «Ritardo prossimo episodio» per i titoli di coda e il pulsante «Prossimo episodio». Il ritardo unico di prima vale per tutti e due finché non se ne cambia uno.

## [0.20.0] - 2026-12-19

- Widget delle sorgenti: con più dispositivi diventa un rettangolo di vetro con tre quadrati per riga, tra cui ci si sposta col focus (logo al centro; col focus sale e compaiono nome e porta). Con un dispositivo solo resta il quadrato.
- Accanto all'orologio: l'icona della rete, con le tacche del Wi-Fi accese secondo il segnale e il colore che va dal verde al rosso (azzurra col cavo, grigia e barrata senza rete; OK apre le impostazioni Wi-Fi), e un pulsante che apre le Impostazioni della Fire TV.
- Widget meteo allargato: → lo richiude e porta il focus sulla memoria (prima la memoria era nascosta e → non andava da nessuna parte).

## [0.19.9] - 2026-12-19

- Home: l'orologio in alto a destra in un widget Liquid Glass, largo quanto i quadrati di meteo e memoria e alto la metà, con le cifre un po' più grandi.

## [0.19.8] - 2026-12-19

- Widget dei dispositivi HDMI: senza focus il logo sta al centro e non ci sono scritte; col focus il logo sale e compaiono nome e porta.
- Widget sport: chiuso ha la stessa altezza in ogni stile (anche il classico), così cambiando stile la colonna non si sposta. «Squadra del cuore» sotto mostra solo la partita, quando e dove (come la card «In arrivo»), senza la classifica e la partita successiva; «Fasce» con una partita in meno sotto per stare nella stessa altezza.

## [0.19.7] - 2026-12-19

- Widget dei dispositivi HDMI: immagini quadrate che riempiono il riquadro. PlayStation 5 e PlayStation 4 con il logo PlayStation intero (prima la PS5 era un logo largo tagliato), la Switch con il simbolo dei Joy-Con, il PC con il logo Windows; gli altri tipi per ora con il colore del marchio e l'icona.

## [0.19.6] - 2026-12-19

- On Demand: trova più film del provider IPTV. I nomi si confrontano anche senza spazi («WALL·E», «Wall-E» e «WallE» sono lo stesso titolo) e, se il provider ha messo un id TMDB sbagliato, vale il titolo con lo stesso anno.
- Barra degli aggiornamenti: le scritte centrate in verticale (sopra c'era quasi il doppio dello spazio che sotto), anche durante il download.
- Fonti: scorrendo i filtri in orizzontale quelli col focus non si disegnano più sopra il pulsante di ricarica e sopra i vicini (ingranditi ma non più «alzati»).

## [0.19.5] - 2026-12-19

- Widget dei dispositivi HDMI: se non c'è niente collegato non si vede. Sulle TV MediaTek le porte vuote risultano «in standby»: ora un ingresso in standby compare solo se il dispositivo è nell'elenco CEC attuale, non per un messaggio rimasto nella cronologia (la Switch staccata giorni fa restava sull'HDMI 3).

## [0.19.4] - 2026-12-19

- Home: niente più blocchi (ANR) e rallentamenti. A ogni aggiornamento della home i titoli delle 60 righe dei cataloghi ricalcolavano ciascuno da capo l'elenco dei cataloghi accesi (oltre 130 con Recommendr), rileggendo per ogni catalogo quelli spenti: circa un milione di stringhe per volta nel thread principale, fino a 10 secondi di interfaccia ferma. Ora si calcola una volta sola.
- Sincronizzazione Nuvio fuori dal thread principale; «Continua a guardare» non ridecodifica più tutta la lista a ogni lettura (l'import dei progressi la rileggeva per ognuna delle centinaia di voci).
- Guida TV: il database in modalità WAL, così mentre si scarica la guida nuova la home legge quella di prima invece di aspettare; il programma in onda dei preferiti si legge in un altro thread.
- Sentinella del thread principale: se l'interfaccia resta ferma oltre 0,7 s scrive nel log dove si trova.
- Player: la capsula dei comandi larga quanto basta, con il tempo trascorso e quello che manca dentro il vetro, sotto i pulsanti.
- Widget meteo: si allarga in orizzontale (domani e i due giorni dopo accanto alla temperatura), con le scritte leggibili anche sul vetro chiaro col focus.
- Widget: più robusti (focus e ingrandimento non si sovrascrivono; un ingresso HDMI illeggibile non svuota l'elenco; gli avvisi HDMI a raffica letti una volta sola).

## [0.19.3] - 2026-12-19

- Dispositivi HDMI: qualunque dispositivo, non solo i tre con la foto. Si riconoscono PS5, PS4, Xbox, Switch, PC, Mac, Apple TV, Shield, Chromecast/Google TV, Fire TV, decoder (Sky, Tivùsat), Blu-ray/DVD e soundbar/amplificatori dal nome CEC o dell'ingresso e dal produttore; Switch, PS5 e PC con la foto, gli altri con il colore del marchio e l'icona del tipo. Tenendo premuto il quadrato: «Tipo di dispositivo» (cambia l'immagine), «Rinomina», «Automatico (dall'HDMI)».
- Player: la capsula dei comandi a tutta larghezza come la barra; il tempo trascorso e quello che manca sotto il Play.
- Widget meteo: si allarga (da solo col focus o con OK, Impostazioni → Widget → «Allarga il widget meteo») con luogo, massima e minima, domani e i due giorni dopo.
- Widget calcio: tenendo premuto si sceglie lo stile; meno bianco al centro (vetro velato e righe col centro scuro).
- Hero delle partite: i due loghi grandi con i nomi e in mezzo l'ora (o il risultato, in rosso in diretta), le ultime cinque di ciascuna squadra (V N P colorati), posizione e punti in classifica di entrambe e due notizie (ESPN).

## [0.19.2] - 2026-12-19

- Widget dei dispositivi HDMI: sotto il calcio un quadrato per ogni dispositivo collegato (due per riga), che compare e sparisce da solo quando lo si collega o stacca. Che dispositivo è (Switch, PlayStation, Xbox, PC, Apple TV, Shield…) si capisce dal nome dell'ingresso e, con il permesso DUMP dato via adb, dal registro HDMI-CEC (nome e produttore per porta); per Switch, PS5 e PC c'è l'immagine del dispositivo, per gli altri l'icona e il nome. In standby il quadrato è attenuato. OK passa a quell'ingresso (sulla Fire TV in una schermata propria col TvView, come tvOS-Launcher).
- Widget calcio: si allarga da solo sulle prossime partite poco dopo aver preso il focus, con un'animazione morbida dell'altezza; Impostazioni → Widget → «Allarga il widget calcio»: da solo (col focus) o con OK.
- Hero delle partite in «In arrivo»: sfondo con i colori delle due squadre come la card, competizione, giorno, ora e stadio, il conto alla rovescia (o risultato e minuto in diretta, o il finale) e la classifica delle squadre preferite.
- Dettaglio: pulsante ⋮ in fondo alla fila che apre lo stesso menu di «Riproduci» tenuto premuto.
- Icone: «Segna come non visto» con l'occhio barrato; «Rimuovi da Continua a guardare» (e «Rimuovi» degli addon) con il cerchio col meno.
- Impostazioni → Player → «Salti automatici» a tendina: «Salta l'inizio (sigla e riassunto)» e «Salta la fine (titoli di coda)», ciascuno per sé.

## [0.19.1] - 2026-12-19

- Guida TV ridisegnata: a sinistra i canali con numero, logo e programma in onda con la barra dell'avanzamento; il canale scelto sta al centro, allargato, con la fila dei suoi programmi (in onda e dopo) da scorrere con ← →. A destra il dettaglio: logo, canale e LIVE, titolo e sottotitolo, orari con l'avanzamento, trama, divieto · paese · anno · genere, regia e cast; sullo sfondo l'immagine del programma. ↑ ↓ cambiano canale, ↑ dal primo porta alle categorie (in alto), OK guarda, OK tenuto premuto aggiunge ai preferiti; un programma futuro dice a che ora inizia. Senza preferiti si parte da tutti i canali.
- Guida XMLTV più ricca: oltre al titolo si salvano sottotitolo, trama, immagine, categorie, anno, paese, divieto, regia e cast (la guida si riscarica una volta); la guida breve Xtream porta anche la trama.
- Player in diretta: OK apre i canali sopra il video (sfumati a sinistra, il canale scelto al centro con il logo bianco e il programma in onda) e accanto «Guida TV»: ↑ ↓ scorrono, OK cambia canale, → e OK aprono la guida.

## [0.19.0] - 2026-12-19

- Impostazioni → Trailer e salvaschermo: «Anteprima dell'episodio nell'hero» (l'episodio di «Continua a guardare» che riparte nello sfondo, ora indipendente dai trailer) e «Passa al player dopo 10 s di anteprima».
- Loghi: si saltano quelli SVG di TMDB, che non si disegnano (WALL·E restava senza logo, su Nuvio no); senza loghi su TMDB si usa quello di Cinemeta (metahub) per l'id IMDb, come Nuvio.

## [0.18.9] - 2026-12-19

- Configurazione guidata rifatta a passi, come in tvOS-Launcher: benvenuto (in più lingue), nome, aspetto (Liquid Glass chiaro, scuro o pannelli scuri, si vede subito), meteo (posizione o città cercata), calcio (campionati, poi squadre del cuore con le preferite in cima), Nuvio, contenuti dal telefono (IPTV, addon, plugin con lo stato), tasto Home (su Fire TV lo stato del servizio di accessibilità e come accenderlo), fine. Pagine con titolo e sottotitolo al centro, scelte in pillole di vetro con ✓, puntini dell'avanzamento, scorrimento tra le pagine e Indietro per tornare al passo prima; «Salta» dal primo.
- Player: il pannello dei sottotitoli (e quello degli episodi) ritaglia davvero la lista ai suoi bordi: uno ScrollView si ritaglia solo se lo fa il contenitore, che non lo faceva, e scorrendo la lista usciva sotto le regolazioni.

## [0.18.8] - 2026-12-18

- Fonti come Nuvio: sotto la qualità il peso del file (`behaviorHints.videoSize` degli addon, il peso scritto dal plugin o nel testo della fonte; per l'On Demand stimato da bitrate e durata). Tutte le righe di dettaglio (prima al più 4), le ripetute una volta sola.
- On Demand (IPTV): risoluzione esatta, codec, 10 bit, HDR10/HLG, fps, contenitore, audio (codec, canali, lingua), bitrate e durata, quando il provider li dà.
- Plugin: la loro descrizione così com'è, senza riaccodare qualità e lingua che contiene già (le righe uscivano doppie); seeder e peer dei torrent quando ci sono.

## [0.18.7] - 2026-12-18

- Fonti: ogni plugin ha fino a 60 s per rispondere (prima 20 s). Le fonti compaiono man mano, quindi gli altri non aspettano; DualSync per Avengers: Infinity War risponde dopo circa 43 s e prima veniva scartato.
- Player: il tasto ⏮ «Episodio precedente» sta a sinistra di Play, speculare a ⏭.

## [0.18.6] - 2026-12-18

- Fonti: con una sorgente predefinita la prima ricerca interroga solo quel plugin (una parentesi mancante li faceva partire tutti, e la ricerca completa subito dopo li rilanciava: con il motore dei plugin carico il doppio, i più lenti scadevano dopo 20 s senza fonti). Un plugin che non risponde in tempo ora lo dice nel registro.
- Player: nel pannello dei sottotitoli lista e regolazioni (ritardo, dimensione, colore, sfondo) scorrono insieme e restano dentro il pannello; con tanti sottotitoli la lista scorreva sotto le regolazioni e finiva tutto sovrapposto.
- Barra degli aggiornamenti in Liquid Glass: il download la riempie con un vetro più chiaro e un filo di luce sul fronte, al posto del blu pieno.

## [0.18.5] - 2026-12-18

- Salti: si resta sui tempi forniti da IntroDB e AniSkip. Si spostano da soli solo con una differenza certa (la sigla di IntroDB, segnata su questa versione, contro quella di AniSkip); la sola differenza di durata sposta soltanto la sigla finale, dalla fine. Su One Piece 229 la sigla finiva 23 secondi prima del dovuto.
- Serie: nuovo «Ritardo salti» nel menu di «Riproduci» tenuto premuto, insieme alla sorgente predefinita: da −30 a +30 secondi, applicato a intro, riassunto e titoli di quella serie.
- «Prossimo episodio» senza tempi della sigla finale torna negli ultimi 90 s anche per gli anime.
- Home di sistema (ADR 0041): ron1n tvOS torna a essere la home. Sulla Fire TV il tasto Home riporta qui appena è acceso il servizio di accessibilità «ron1n tvOS · tasto Home», senza altri interruttori.
- Widget calcio: OK lo allarga sulle prossime 7 partite (squadre, orario o risultato, competizione e giorno; la preferita in oro, le dirette in rosso); OK di nuovo apre la pagina Sport, Indietro o spostarsi lo richiudono. Con il focus sui widget il trailer e l'anteprima dell'hero si fermano (prima li nascondevano).
- Hero: un titolo degli addon (solo id IMDb) il cui abbinamento a TMDB veniva annullato o falliva, ad esempio spostandosi mentre partiva il trailer, restava per sempre senza logo, dati e trama. Ora si ricorda solo una risposta vera e si riprova.
- Fonti di un film: a sinistra, sotto il logo, generi, durata, uscita, voti e trama (come per gli episodi delle serie).
- Fonti: scorrendo i filtri a destra non finiscono più sopra il pulsante di ricarica e il cerchio di caricamento.
- Torrent: caricamento a tutto schermo come Nuvio, col logo grigio che si colora da sinistra man mano (peer e velocità sotto); il player riprende dallo stesso punto e finisce di colorarlo col buffer. Indietro annulla.
- «Continua a guardare»: una fonte torrent ha sempre l'icona 🧲.
- Schermo: l'interfaccia chiede la frequenza più alta disponibile alla stessa risoluzione (120 Hz dove la TV la offre; il player resta sulla frequenza del video).
- Impostazioni → Film e Serie (nuova sezione): per ciascuna pagina il carosello (spostato da Aspetto) e i cataloghi degli addon raggruppati per addon, da accendere e spegnere (OK) e riordinare (tenendo premuto), con il ripristino; come le righe della Home.
- Aspetto: «Stile dei pannelli» con tre scelte, Liquid Glass chiaro (il predefinito, quello di prima), Liquid Glass scuro (lo stesso vetro velato di nero) e Pannelli scuri; via rifrazione, bordo e tinta da regolare una per una.
- Player: nella lista degli episodi ogni riga ha l'immagine dell'episodio (sfocata se non visto, con «Sfoca le anteprime non viste») e il numero.
- Sottotitoli: oltre alla dimensione si scelgono colore (bianco, giallo, ciano, verde, grigio chiaro) e sfondo (contorno, ombra, riquadro trasparente o pieno), nel pannello Sottotitoli del player (← →) e in Impostazioni → Player.
- Impostazioni → Addon: sotto ogni addon i servizi a cui è collegato (TMDB, Trakt, MDBList, RPDB, Real-Debrid, AllDebrid, Premiumize, TorBox e altri), letti dalla configurazione nell'indirizzo e dal nome; badge verde se la chiave c'è e l'addon risponde, rosso se manca o l'addon non risponde. Un addon senza servizi che non risponde mostra «Non risponde» in rosso.
- Player: tasto ⏮ «Episodio precedente» accanto a ⏭ (lo stesso della stagione o l'ultimo della precedente); parte con la fonte predefinita o apre le fonti.

## [0.18.4] - 2026-12-18

- Anime: i tempi di AniSkip (sigla, riassunto, sigla finale) si riportano al video in riproduzione, che spesso è un'altra versione: su One Piece 228 (1415 s invece dei 1440 s di AniSkip) «Salta riassunto» compariva 25 secondi in ritardo e restava oltre la fine del riassunto.
- Anime: senza i tempi della sigla finale, «Prossimo episodio» compare negli ultimi 2:10 invece che negli ultimi 90 s (arrivava a sigla già iniziata).

## [0.18.3] - 2026-12-18

Pagina Sport per giornate e popup dei canali più rapido (ADR 0040).

- Sport: una sezione per ogni competizione scelta nelle impostazioni (prima compariva solo la Serie A: le altre non avevano partite nelle tre settimane mostrate). Ognuna mostra solo la giornata o il turno attuale; ← e → sulle partite passano a quelli precedenti e successivi, con risultati e orari («‹ Giornata · ven 18 – dom 20 dic ›»). Partite di mese precedente, corrente e successivo.
- Sport: le partite col focus non si tagliano più sul bordo sinistro.
- Partite: mentre si cercano i canali la schermata si sfoca e gira un cerchio (prima, dopo OK, non succedeva nulla per un po'). La ricerca è più rapida: nomi dei canali già pronti e guida letta solo attorno al calcio d'inizio.
- Popup dei canali: prima i programmi della guida, poi i canali della squadra del cuore (o di casa) e poi dell'altra, ciascuno dalla qualità più alta; senza la scritta «canale della squadra»; con il logo del canale al posto dell'icona.
- Home: con l'anteprima di «Continua a guardare» in corso nell'hero, OK (o i 10 secondi) apre il player a tutto schermo dallo stesso punto, tenendo a schermo l'ultimo fotogramma finché parte il video: niente più schermata di caricamento col logo.

## [0.18.2] - 2026-12-18

Pagina Sport rifatta e canali delle partite (ADR 0039).

- Sport: a destra la classifica del campionato della squadra del cuore (la sua riga in oro, in vista); a sinistra la prima riga è della squadra del cuore (le prossime partite in card, tre per volta), poi per ogni campionato l'elenco delle partite con l'etichetta della data («OGGI», «DOMANI», «DOM 20 DIC», il minuto in rosso se in corso, «FINALE»).
- Partite: OK apre i canali dove vederla. Dalla guida TV, i programmi in onda al calcio d'inizio con le squadre nel titolo (anche le partite in chiaro), riportati ai canali della lista; dalla lista IPTV, i canali delle squadre a più qualità («Napoli HD», «Napoli SD»), quelli di una competizione («Champions Napoli HD») solo per le partite di quella competizione. Prima la guida con entrambe le squadre, poi la qualità più alta. OK su un canale lo apre.
- «In arrivo» e Calendario: le partite della squadra del cuore, tra gli episodi nell'ordine dei giorni; nel mese il giorno della partita ha il bordo oro.
- Home: i widget col focus (memoria, calcio) non si tagliano più a destra e in basso.
- Barra degli aggiornamenti: da bordo a bordo, senza spazi ai lati e in alto; il download la riempie tutta da sinistra, in blu con il testo bianco sempre leggibile (prima bianco, e il testo cambiava colore a ogni disegno e lampeggiava).
- «Continua a guardare»: l'anteprima non va più a tutto schermo se nel frattempo il focus si è spostato (es. sulla barra degli aggiornamenti).
- «Continua a guardare»: l'icona della fonte salvata è solo l'icona, senza il cerchio scuro dietro.

## [0.18.1] - 2026-12-18

Widget calcio della Home ripensato (ADR 0038): più informazioni e i colori delle squadre, soprattutto per le preferite.

- Cinque stili, da Impostazioni → Widget → Stile del widget calcio:
  - «Squadra del cuore» (predefinito): la partita della preferita sui colori delle due squadre, loghi grandi, ora o risultato e minuto; sotto posizione e punti in classifica e la partita successiva.
  - «Fasce»: come le card della pagina Sport (squadre su fasce colorate, data e stadio), poi due partite compatte; le preferite in oro.
  - «Tabellone a colori»: tre partite su pillole con i colori delle squadre; bordo oro per le preferite, rosso con il minuto per le dirette.
  - «Locandina»: logo grande della preferita sul suo colore, conto alla rovescia o risultato, avversario, posizione, punti e V/N/P.
  - «Classico»: l'elenco di prima.
- Negli stili nuovi OK apre la pagina Sport e OK tenuto premuto aggiorna le partite.

## [0.18.0] - 2026-12-18

Home senza carosello, Film e Serie come la Home (ADR 0036), pagina Sport (ADR 0037), zoom dell'interfaccia, correzioni di hero, dettaglio e fonti.

- Home: niente carosello, la prima riga è «Continua a guardare» con l'hero sopra; saluto più in alto, più spazio per l'hero (trama di 4 righe).
- Home: su e giù tra le righe si resta nella colonna della card col focus (prima si tornava sempre alla prima), anche con le card allargate; le righe come «Continua a guardare» non lasciano più la prima card sotto la barra laterale.
- Home: fino a 60 righe di cataloghi (prima 30: con i 102 cataloghi di Recommendr alcune righe restavano fuori).
- Home: all'avvio gli aggiornamenti delle righe si raccolgono in uno solo per fotogramma (prima ogni riga ricaricava tutta la Home: per qualche secondo immagini assenti e tasti ignorati, ← non apriva la barra).
- Film e Serie: sono la Home con il carosello in alto e i cataloghi di quel tipo sotto; trailer e card che si allargano come in Home, «Vedi tutto» in fondo alle righe. Il carosello si sceglie in Impostazioni → Aspetto (in tendenza su TMDB o un catalogo di un addon). Niente più «Riproduci» su schermo nero né tagliato: segnaposto finché i titoli non arrivano.
- Carosello: i pallini prendono il focus e con ← → cambiano titolo (i pulsanti non lo scorrono più); «Altre info» diventa i tre puntini (menu del titolo); il trailer non viene più interrotto e fatto ripartire a ogni aggiornamento dei dati, si vede una volta sola e poi torna l'immagine; trama che scorre più lenta.
- Hero: in caricamento solo i segnaposto (niente nome o durata che compaiono e poi cambiano); il logo compare quando è caricato, e se non si carica c'è il nome. Tolte le righe del tempo rimasto e di stagione/episodio.
- «Continua a guardare»: sfondo della serie (non l'immagine dell'episodio); per un episodio la trama è quella dell'episodio, preceduta dal suo nome; al posto del trailer si vede l'episodio stesso dal punto in cui eri (anche le playlist HLS senza estensione, come nel player) e si ferma se ti sposti; dopo 10 secondi senza tasti va a tutto schermo nel player, senza passare dalla schermata delle fonti. Nella card stagione ed episodio restano visibili anche col focus e in alto a sinistra c'è la fonte salvata (l'emoji del fornitore, es. 🏮 AnimeUnity, o le iniziali).
- «In arrivo»: «Nuovo» è un'etichetta in alto a destra; in basso sempre stagione, episodio e data.
- Righe: più spazio tra una riga e il titolo della successiva e tra il titolo e le card.
- Dettaglio: dalla Home il logo resta fermo dov'era (prima scattava a sinistra e poi a destra); da «Continua a guardare» → Dettagli stesso passaggio senza schermata nera; scendendo dalla stagione si arriva all'episodio in corso o al prossimo anche la prima volta (prima al primo); un solo ← dal pulsante più a sinistra apre la barra (prima due).
- Fonti: la card col focus non perde più bordi e angoli; le fonti che arrivano non ricostruiscono più la lista (la card col focus tremolava e il focus poteva passare a un'altra fonte).
- Barra laterale come ron1n-tv: aperta, la sfumatura si allunga ben oltre le voci e la voce col focus è una fascia attaccata al bordo che sfuma a destra (prima una pillola arrotondata).
- Sport (ADR 0037): la voce della barra apre la pagina (prima «in arrivo»). In apertura la griglia delle partite in corso e in arrivo con i colori delle squadre, poi le squadre seguite, i risultati e la classifica.
- Calcio: ESPN non accetta più gli intervalli di giorni e il widget restava vuoto («Nessuna partita in programma»); ora si chiedono il mese corrente e il successivo.
- Impostazioni → Home → Cataloghi degli addon: una tendina per addon, con l'interruttore di tutti i suoi cataloghi e di ciascuno (prima 131 righe di seguito).
- Giro col telecomando su tutte le pagine (`tools/esplora.py`, ora anche Sport):
  - Film e Serie: arrivando i cataloghi le righe non si ricostruiscono più tutte (restava una card col bordo bianco del focus sotto la barra); l'ultima card visibile, allargata, non esce più dal bordo destro.
  - TV e Sport: le righe a metà in alto e in basso sfumano invece di essere tagliate di netto.
  - Fonti: tra i segnaposto e le prime fonti il pannello non resta più vuoto per un attimo.
- Impostazioni → Aspetto: «Zoom dell'interfaccia» (90-130%) ingrandisce card, testi e loghi in tutta l'app.

## [0.17.0] - 2026-12-18

Allineamento a ron1n-tv di Home, Film e Serie (ADR 0035), impostazioni semplificate, componenti tagliati.

- Home: una riga per ogni catalogo degli addon, tutte accese finché non se ne spegne qualcuna (prima solo le prime 6: i cataloghi di un addon aggiunto dopo, come Recommendr, non comparivano). Titoli come ron1n-tv: «Popolari - Film», «Novità - Serie». Fino a 30 righe.
- Cataloghi: un parametro obbligatorio con opzioni prende la prima, come Nuvio («Novità» di Cinemeta compare); esclusi quelli che chiedono la ricerca o id da passare («Last videos», «Search») e quelli con `showInHome: false`.
- Addon: i manifest si riscaricano ogni 12 ore (prima una volta sola: cataloghi nuovi o cambiati non arrivavano mai); la Home li aggiorna per prima cosa.
- Film e Serie: come in ron1n-tv, hero in alto e i cataloghi degli addon di quel tipo (prima sezioni fisse di TMDB); «Vedi tutto» apre il catalogo completo a pagine; il focus parte dalla prima riga in alto; trama e logo dell'hero dal dettaglio.
- Home: tolte le righe «Film/Serie in tendenza» di TMDB, che duplicavano i cataloghi.
- Impostazioni: 10 sezioni invece di 12. Via «Rapide» (solo doppioni; «Sincronizza ora» di Nuvio è in Account), Liquid Glass dentro Aspetto, Info dentro Sistema, righe e cataloghi in una sezione Home; «Contenuti» diventa «Account»; tolti «Sfondo» (non si vedeva più) e il pannello web doppione; etichette degli addon corrette.
- Tagli: nelle pagine che scorrono (dettaglio, calendario, impostazioni) l'elemento col focus resta a 48 dp dal bordo (prima cast e date finivano contro il fondo dello schermo); episodi del dettaglio allineati al titolo della sezione.
- Home: lo sfondo non si scarica più (cartelle e Reddit) dato che non si vede.

## [0.16.0] - 2026-12-18

Giro completo dell'app col telecomando: mappa dei flussi e degli stati del player in `docs/flussi.md`, nuovo `tools/esplora.py` (al posto di `a11y_test.py`, che usava percorsi superati).

- Player: «Fonti», la scelta di un episodio dal pannello e la fonte predefinita che non parte facevano crashare l'app (si tornava alla Home); succedeva anche passando al prossimo episodio senza fonte pronta né predefinita. Ora aprono la selezione fonti.
- TV: senza account IPTV c'è «Configura IPTV», che apre Impostazioni → IPTV (prima solo un messaggio); → non porta più il focus sulla lista vuota.
- Impostazioni → IPTV e Configurazione guidata: «Non configurata» al posto del messaggio della schermata TV («aggiungilo in Impostazioni → IPTV», troncato).
- Elenchi (Applicazioni, Film/Serie, Cerca, TV, righe della Home): una lista vuota non prende più il focus.
- Home: la trama dell'hero che scorre sfuma in alto e in basso invece di tagliare le righe a metà.

## [0.15.8] - 2026-12-18

- «Continua a guardare» riparte subito dalla fonte usata l'ultima volta (prima rifaceva ogni volta la ricerca, anche 20-30 s). Se l'indirizzo è scaduto si cerca nella fonte predefinita, nella stessa schermata; senza predefinita si apre la lista delle fonti.
- Player: l'ora in alto a destra è senza vetro e più grande, con «Finisce alle» sotto; il tempo trascorso e quello rimanente («-19:43») stanno dentro la capsula dei comandi, ai due lati (Play resta al centro).
- Player: «Salta i titoli» non compare più insieme a «Prossimo episodio» (resta «Vai alla scena dopo i titoli» se c'è la scena).
- Player: i salti (intro, riassunto, titoli) sono sempre precisi: col fotogramma chiave successivo si atterrava anche qualche secondo dopo la fine del riassunto (One Piece S7).

## [0.15.7] - 2026-12-18

- Home: resta solo il template moderno (barra a sinistra, hero, widget a destra); tolti i layout Cinema, Widget e Scena e la loro scelta in Impostazioni (ADR 0034). Ordine e righe nascoste della home restano.
- Player: resta solo lo stile Liquid Glass; tolto lo stile Apple TV e la sua scelta in Impostazioni (ADR 0034).

## [0.15.6] - 2026-12-18

- Prossimo episodio: premendo il pulsante (o a fine conto alla rovescia) il prossimo episodio parte davvero, nella stessa schermata del player. Prima il player (`singleTop`) riceveva solo un onNewIntent e si chiudeva: si tornava alla Home. Indietro, dopo il passaggio, non riporta più alla selezione fonti dell'episodio di prima.
- Prossimo episodio: il pulsante compare all'inizio dei titoli di coda (o negli ultimi 90 s / 6% se non si conoscono), anche a comandi chiusi e anche senza fonte già pronta, e prende il focus; con il focus il riempimento finito non resta più bianco senza partire. Il conto alla rovescia parte se c'è una fonte pronta o una predefinita; altrimenti OK apre la selezione fonti. Indietro lo nasconde, i comandi lo rimostrano.
- Salta riassunto: AniSkip ora riempie anche il riassunto (e i titoli) che IntroDB non ha, non solo quando manca l'intro; se il riassunto parte subito dopo l'intro il salto è preciso e non lo scavalca. Il salto automatico non salta più i titoli quando c'è un episodio dopo.
- Player: «Salta» e «Prossimo» si ingrandiscono verso l'interno (non escono più dai margini); ←/→ passano dall'uno all'altro anche a comandi chiusi. Aprendo i comandi il focus va su Play e non sulla barra (prima ←/→ spostavano il video). Il titolo degli episodi è la serie con «S1 E2» sotto (prima ripetuto). Pannelli audio/sottotitoli: righe col focus non più tagliate.
- Fonti: la trama a sinistra non finisce più sotto il pannello; il focus va sulla prima fonte appena arriva (prima la schermata restava senza focus fino a fine ricerca).
- Focus: gli elenchi a scorrimento (righe della Home, filtri delle fonti, pannelli, menu) non prendono più il focus da vuoti, quando il focus spariva.
- Layout: tutte le schermate con la barra laterale partono alla stessa distanza dalle icone (Film/Serie, Cerca, Dettaglio, Calendario, Applicazioni, TV); nell'hero di Film e Serie titolo, dati e pulsanti sono allineati. Calendario: giorni e card allineati al titolo, spunta sulla vista attiva (Elenco/Mese). Applicazioni: la griglia parte sotto il titolo e l'icona col focus non è più tagliata.
- Home: due righe con lo stesso nome (es. «New» di Cinemeta per film e serie) si distinguono con «Film»/«Serie».
- Barra degli aggiornamenti: raggiungibile con ↑ dalle Impostazioni; ← e → non escono più dalla barra verso le card. La barra è un rettangolo senza bordi né angoli tondi; durante il download si riempie di bianco da sinistra (testo scuro sopra la parte piena), al posto della barretta tonda.
- Cerca: la griglia dei risultati parte alla x del campo di ricerca.
- Player, scena dopo i titoli: nei titoli seguiti da una scena (IntroDB) il pulsante è «Vai alla scena dopo i titoli» e porta all'inizio della scena, preciso; durante la scena non compare più «Salta i titoli» (la saltava) e il conto alla rovescia del prossimo episodio non parte prima della scena (a fine file si passa da soli).

## [0.15.5] - 2026-12-17

- Una sola schermata di caricamento: da «Continua a guardare», dalla scheda dell'episodio e passando al prossimo episodio, se c'è una fonte predefinita (o già pronta) la selezione fonti non compare più: si apre subito il player con il suo caricamento (sfondo e logo che pulsa, al centro, senza spostamenti) che cerca solo nella fonte predefinita e parte. Se non c'è o non parte, si apre la lista delle fonti. Il pulsante «Fonti» del player riapre la selezione dell'episodio che sta andando.
- Prossimo episodio: con la fonte già pronta parte subito; con una fonte predefinita la cerca nel caricamento; altrimenti selezione fonti. Il pulsante compare durante il conto alla rovescia e, con i comandi aperti, solo verso la fine dell'episodio.
- Player, «Salta»/«Prossimo»: col focus diventano bianchi e restano ingranditi; a comandi chiusi il focus resta sul pulsante finché dura il tratto (se si perde lo si riprende); con i comandi aperti dalla barra si sale sul pulsante (↑) e si torna giù (↓), e tra «Salta» e «Prossimo» ci si sposta con ←/→.
- Player: il menu dei comandi è largo quanto serve (senza spazio vuoto), con Play/Pausa sempre al centro.

## [0.15.4] - 2026-12-17

- Player, «Salta intro» → «Salta riassunto»: il salto cadeva sul fotogramma chiave prima del punto (es. 123,5 s invece di 125 s): si restava nell'intro e il riassunto, che parte proprio a 125 s, non compariva mai. Ora il salto va al primo fotogramma chiave dopo la fine del tratto, e due tratti consecutivi non lasciano più un vuoto.
- Caricamento (da «Continua a guardare», dalla scheda dell'episodio con fonte predefinita e passando al prossimo episodio): il logo parte da dov'era e va al centro, poi pulsa sullo sfondo; nel passaggio dal player non c'è dissolvenza, lo sfondo con il logo c'è subito.
- Home, «Continua a guardare»: lo sfondo dell'hero è l'immagine dell'episodio, non quella della serie.

## [0.15.3] - 2026-12-17

- Player, flusso dei pulsanti: il contenuto parte con il player nascosto e senza focus; quando compare «Salta intro» (liquid glass che si riempie di bianco) il focus si sposta su di lui e resta fino alla fine del tratto; a seguire «Salta riassunto», poi titoli di coda e scena post-credit, tutti con lo stesso stile e funzione. Aprendo il player mentre il pulsante è in focus, il focus resta sul pulsante; da lì ↑/↓ portano nel player e di nuovo sul pulsante (niente più lampi bianchi).
- Player: durante il seek a comandi nascosti la barra di avanzamento appare senza pallino.
- Dettaglio: il logo parte già nella posizione e nella misura che aveva nell'hero e il dettaglio si dispone attorno a lui, senza spostamenti.
- «Continua a guardare» e scheda dell'episodio: se il titolo ha una fonte predefinita si salta la schermata delle fonti: appare subito il caricamento (logo che pulsa, nella posizione del logo di prima) e si cerca solo in quella fonte; se non c'è o non parte, compare la lista. Senza predefinita «Continua a guardare» apre la selezione fonti.

## [0.15.2] - 2026-12-17

- Player, «Salta» e «Prossimo episodio»: finito il riempimento, con il focus restano bianchi; appena il focus si sposta tornano liquid. Con uno dei due in focus, ↑/↓ lasciano il focus lì (si mostrano solo i comandi).
- Player: il pallino alla fine della barra è bianco. Spostandosi (←/→) a comandi nascosti compare anche la barra di avanzamento, insieme alle icone dei 10 secondi.
- Prossimo episodio: il pulsante c'è durante il conto alla rovescia e ogni volta che i comandi sono aperti; Indietro lo nasconde (la rimostra l'apertura dei comandi); click = prossimo episodio, tenuto premuto = selezione fonte del prossimo. Segue il flusso delle fonti (fonte già pronta → partenza immediata col loader del player; altrimenti fonte predefinita o selezione) e Indietro non torna più alla selezione dell'episodio di prima.
- «Continua a guardare» passa dalla selezione fonti: con la fonte predefinita parte da sola col loader, altrimenti si sceglie; riprende dal punto salvato.
- Dettaglio serie: scendendo alle card degli episodi il focus va sull'episodio in corso o sul prossimo da guardare (anche se la riga è scorsa e non si vede), non sul primo.
- Dettaglio: lo sfondo resta quello visto nell'hero e il passaggio dalla Home è immediato (logo che si sposta, resto che scompare, segnaposto), senza dissolvenza incrociata.
- Home: tornando dal player/dettaglio il focus su «Continua a guardare» non si riprende due volte (le card non si ricostruiscono se i dati non cambiano).

## [0.15.1] - 2026-12-17

- Player: la barra di avanzamento torna a tre livelli (capsula liquid glass, buffer grigio, progresso bianco) e, quando è selezionata, ha un cerchio liquid glass alla fine del tratto visto.
- Player: «Salta» parte come liquid glass e si riempie di bianco col testo nero. «Prossimo episodio» è ora un pulsante dello stesso stile e sopra i comandi come «Salta» (a destra): si riempie in 10 secondi e parte, OK lo avvia subito. Se due tratti si sovrappongono vale quello iniziato dopo (il riassunto non resta nascosto sotto l'intro).
- Player: la ricerca in anticipo della fonte del prossimo episodio parte 15 secondi dopo l'inizio (una sola richiesta mirata), non solo negli ultimi 6 minuti.
- Player: l'orologio sta in una capsula di liquid glass larga quanto serve; il log (`Player: salto:`) riporta quale tratto è in corso.
- «Continua a guardare»: la barra di progresso è in evidenza dentro la card (con binario), staccata dal bordo, così si vede anche con la card in focus.
- Passaggio tra schermate: dissolvenza di durata fissa uguale per tutte (entra 280 ms, esce 220 ms). Aprendo un dettaglio dalla Home il logo si sposta alla sua nuova posizione mentre il resto sfuma e compaiono i segnaposto.

## [0.15.0] - 2026-12-17

- Player: la barra di avanzamento ha solo due strati: il tratto in buffer, grigio, e il progresso vero in liquid glass dinamico (niente capsula esterna né strato bianco).
- Player: il menu è al centro; Play/Pausa in mezzo, a destra prossimo episodio, sottotitoli e audio, a sinistra tutti gli altri comandi; il tempo sta sotto Play/Pausa. L'orologio in alto a destra è più grande.
- Player: le icone dei salti di 10 secondi sono senza vetro e più vicine al centro.
- Player: «Salta» in focus resta vetro e si ingrandisce soltanto (non diventa bianco).
- Prossimo episodio: si cerca in anticipo solo nella fonte preferita del titolo (se c'è) o, come ripiego, in quella in riproduzione, con una richiesta mirata invece di interrogare tutte le fonti. Il pulsante «Prossimo» è sempre disponibile e, se non c'è una fonte pronta, apre direttamente la selezione fonte del prossimo episodio (prima passava dalla home); la card con il conto alla rovescia parte solo con una fonte pronta.
- Passaggio al dettaglio delle fonti: il logo già caricato si sposta dalla posizione che aveva nel dettaglio a quella nuova, e i segnaposto luccicano (filtri, righe, trama dell'episodio) finché non arriva tutto, senza lasciare il vuoto tra le due schermate.
- Home, «Continua a guardare»: con la card in focus, al posto del trailer riprende lo streaming una decina di secondi prima del punto in cui eri (senza audio se il trailer è muto); se non parte, il trailer. Il titolo sulla card si nasconde in focus, la barra di avanzamento resta; OK avvia il player.
- La barra degli aggiornamenti non sta più sopra i contenuti: si prende il suo spazio in alto e spinge giù il resto (Home e Impostazioni).

## [0.14.4] - 2026-12-17

- Player: «Salta intro/riassunto/titoli» parte da una base bianca e, avanzando, diventa liquid glass dinamico (testo scuro sul bianco, chiaro sul vetro). A comandi chiusi sta in basso a sinistra e prende subito il focus (ingrandito); quando si aprono i comandi sale sopra il titolo invece di coprirlo e resta raggiungibile col telecomando.
- Player: la barra di avanzamento è una capsula di liquid glass dinamico che segue il video.
- Home: con il trailer in riproduzione tutto il vetro (barra, pulsanti, popup) segue il video con la sfocatura live (stesso interruttore del player). Nelle altre schermate il fondo del vetro è un'immagine ferma, quindi resta com'è.

## [0.14.3] - 2026-12-17

- Nuvio, tutto sincronizzato: con l'account collegato non ci sono più addon preinstallati (Cinemeta, OpenSubtitles, TMDB): la TV ha solo quelli che hai su Nuvio. L'ordine di addon e repository di plugin è quello di Nuvio e si rispecchia nelle Impostazioni; gli addon e i repository spenti su Nuvio restano installati ma spenti.
- Interruttori degli addon e dei repository di plugin: con Nuvio collegato un click scrive su Nuvio (cambia solo quella voce) e lo switch si muove solo quando Nuvio conferma; nel frattempo la riga è attenuata e non si può ripremere. Se Nuvio non conferma, non cambia nulla e compare un avviso. Nel gruppo di ogni repository c'è un nuovo interruttore «Repository attivo»; quelli dei singoli plugin restano solo sulla TV (Nuvio non li ha).
- Senza account Nuvio tutto resta come prima (preinstallati compresi).

## [0.14.2] - 2026-12-17

- Nuvio: la TV è davvero lo specchio dell'account: gli addon e i repository di plugin che su Nuvio non ci sono più si tolgono anche se erano stati aggiunti qui a mano (prima si toglievano solo quelli arrivati da una sincronizzazione). Se Nuvio non ne ha nessuno non si tocca nulla; gli addon predefiniti restano. Il log (`Nuvio:`) dice quanti sono stati tolti.

## [0.14.1] - 2026-12-17

- «Prossimo episodio» corretto per le serie con la numerazione assoluta (One Piece su TMDB ha la stagione 7 numerata 196–228): ora si guardano gli episodi veri della stagione e si passa alla successiva solo a fine stagione (prima saltava alla stagione 8). Vale per la Home, il dettaglio e la card del player.
- «Continua a guardare»: se si rimuove una voce non ritorna più alla sincronizzazione successiva (finché non la si guarda di nuovo); un progresso in sospeso rimosso si toglie anche da Nuvio, i «visti» restano. Come in Nuvio, una voce è «in sospeso» appena c'è un progresso (prima serviva almeno 2 minuti).
- Cataloghi della Home: i consigli (Recommendr: «Per te» e le righe tematiche) vengono prima degli altri e quindi sono tra i primi 6 accesi; il log (`Cataloghi:`) elenca gli addon e i cataloghi accesi.

## [0.14.0] - 2026-12-17

- Nuvio: si sceglie il profilo dell'account (Impostazioni → Contenuti → Profilo Nuvio) da cui leggere e su cui scrivere progressi, libreria, addon e plugin; i profili che usano gli addon/plugin del principale li ereditano. Il log dice quanti progressi arrivano e quanti si scartano.
- «Sincronizza ora» tra le impostazioni rapide; sincronizzazione anche all'avvio e al ritorno in Home (ogni 5 minuti al massimo).
- Con Nuvio collegato, addon e plugin si gestiscono solo in Nuvio (la TV li scarica); il pannello web locale resta per IPTV.
- Home: «Continua a guardare» mostra uno scheletro mentre arriva la sincronizzazione (al più 4 secondi).
- Player: i pulsanti «Salta» restano visibili per tutto il tratto (prima sparivano dopo pochi secondi) e stanno sopra la barra dei comandi. L'animazione ora riempie lo sfondo del pulsante di bianco da sinistra, col testo che diventa scuro sopra la parte coperta.
- Player: la card del prossimo episodio, se mancano i titoli di coda, compare negli ultimi 90 secondi o nell'ultimo 6%.
- Player: la sfocatura del vetro segue il video di continuo (frequenza adattiva, rallenta da sola se il video perde fotogrammi); interruttore in Impostazioni → Player.
- Dettaglio serie: bollino «visto» (cerchio bianco con spunta) anche per gli episodi segnati a mano; anteprime non viste con la sfocatura morbida di Nuvio.
- Fonti: a sinistra la trama e il voto dell'episodio al posto del genere e del conteggio delle fonti.
- Barra laterale: nera con il bordo destro sfumato.
- Impostazioni: nella colonna delle sezioni solo quella scelta è in bianco, le altre restano grigie; gli interruttori non ripartono più dall'animazione quando si cambia un'altra impostazione.
- Home: le righe dei consigli diventano i cataloghi degli addon installati (nome · addon · tipo), fino a 12; si accendono, si spengono e si riordinano da Impostazioni → Home → «Cataloghi degli addon» (predefinite le prime 6). Niente più righe duplicate.
- Widget Calcio: la prima riga è sempre la prossima partita della squadra preferita (Napoli di default), anche se in una competizione non scelta; le altre sono dei campionati scelti. Si leggono i prossimi 21 giorni, non solo la giornata in corso.
- Calendario: il focus parte dalla prima card anche dopo l'arrivo dei dati; il log (`Calendario:`) dice quante serie, episodi e film.
- Home: lo sfondo del carosello è alto quanto il trailer; si va al titolo dopo con «destra» sull'ultimo pulsante e al titolo prima con «sinistra» sul primo.

## [0.13.2] - 2026-12-17

- Calendario: frecce del mese al posto dell'icona di scambio; nel mese il focus parte sul giorno di oggi.

## [0.13.1] - 2026-12-17

- Home: la voce «Calendario» della barra laterale apre davvero il calendario (mostrava ancora «presto disponibile»).

## [0.13.0] - 2026-12-17

- Calendario (icona in barra): le uscite dei prossimi mesi — episodi delle serie che segui (libreria e «Continua a guardare»), film della libreria e film in arrivo al cinema in Italia. Due viste: elenco per giorni (Oggi, Domani…) e mese; la scelta resta salvata. OK su una card apre il dettaglio.
- Home: la riga «In arrivo» comprende anche i film della libreria che stanno per uscire.

## [0.12.5] - 2026-12-17

- Dettaglio: «segna precedenti come visti» (e «stagione vista») ora vale per tutte le stagioni e tutti gli episodi: i visti stanno in un insieme a parte, senza il limite di 60 voci di «Continua a guardare».
- Nuvio: gli episodi finiti su Nuvio (fino a 1000 progressi) diventano tutti «visti» anche qui, e «Continua a guardare» riparte dall'ultimo episodio visto su Nuvio.

## [0.12.4] - 2026-12-17

- Fonti: torna il filtro «Tutte» (non veniva creato); le card e il pulsante di ricarica non si tagliano più ai bordi quando prendono il focus.

## [0.12.3] - 2026-12-17

- Player: il tipo di flusso si riconosce anche senza estensione nell'URL (come in Nuvio, sondando i primi byte): la sorgente predefinita (es. vixcloud, HLS) ora parte.
- Home: il trailer del carosello non è più coperto dal vetro sfocato del banner.

## [0.12.2] - 2026-12-17

- Home: fondo nero puro (senza sfondo del tema dietro) così la sfumatura dell'immagine si fonde con la barra laterale nera, senza stacchi.

## [0.12.1] - 2026-12-17

- Fonti: se parte la sorgente predefinita la lista si costruisce comunque (prima restava vuota: mancava «Tutte»); se la sorgente predefinita non parte, si torna alla lista. Il logo torna anche da «Continua a guardare». Nessuna barra laterale nella schermata delle fonti.

## [0.12.0] - 2026-12-17

- Home: barra laterale tutta nera, sfondo del carosello a destra (fondo nero a sinistra), trailer nello stesso riquadro e senza immagine sotto; il trailer non viene più interrotto dal carosello né dal salvaschermo. Hero su tre righe (tipo/generi/durata; data/divieto/voti; trama che scorre da sola). Carosello configurabile (tendenza, film, serie, libreria, consigli) in Impostazioni → Aspetto.
- Dettaglio: trama sempre visibile e non selezionabile, meno spazio verticale, card episodi più in alto; scendendo dalla stagione si arriva all'episodio in corso. Popup della stagione (vista/non vista, precedenti, nascondi l'etichetta «Stagione») e dell'episodio (anche riproduci manualmente). Opzione per sfocare le anteprime non viste.
- Sorgente predefinita per titolo: «Riproduci» prova prima solo quella; si imposta dalla lista delle fonti (tenendo premuto) e «Riproduci manualmente» la ignora. Fonti: lista che non «balla», titolo dell'episodio, fonte predefinita per prima con filtro «Preferita», pulsante di ricarica non tagliato, titolo delle fonti dei plugin come in Nuvio.
- On Demand: ripiego sul numero assoluto dell'episodio (One Piece) e sul nome del provider.
- Plugin: i 429 (AnimeUnity) si riprovano dopo l'attesa indicata.
- Impostazioni: elenchi a tendina (righe della home, repository di plugin e loro plugin) e veri interruttori; tutte le finestre di sistema sono ora popup in Liquid Glass con checkbox nostri.
- Player: «Salta riassunto».
- Widget: il riquadro bianco del focus non viene più tagliato agli angoli.

## [0.11.5] - 2026-12-17

- Sfondo del carosello della home come in Nuvio (a destra, sfumato a sinistra e in basso); il trailer ha la stessa sfumatura, niente più bordo.
- Player: le proporzioni funzionano davvero (Adatta, Riempi, Ritaglia, Larghezza, Altezza); il riempimento dei pulsanti «Salta» è continuo.
- Popup delle card come in Nuvio: dettagli, libreria, visto / non visto; in «Continua a guardare» anche ricomincia dall'inizio. Popup degli episodi (tenendo premuto): riproduci, ricomincia, episodio visto, stagione vista, precedenti visti.
- Pulsanti dell'hero di Film e Serie non più tagliati; widget calcio con i nomi delle squadre leggibili.

## [0.11.4] - 2026-12-17

- Player: proporzioni del video come in Nuvio (Adatta, Riempi, Ritaglia, Larghezza, Altezza) con l'icona per cambiarle; prima il video riempiva lo schermo deformato.
- Fonti dei plugin: risultati ricordati per 10 minuti e fonte del prossimo episodio cercata solo negli ultimi minuti: niente più raffiche di richieste che facevano rispondere 429 alla mappatura di AnimeUnity (One Piece).

## [0.11.3] - 2026-12-17

- Trailer: estrazione e riproduzione prese da Nuvio (ExoPlayer, niente più WebView di YouTube).
- Via la cornice nera: margini di sicurezza più larghi nei layout invece del rimpicciolimento (opzione in Sistema, 100% di base).
- Sfondo della home come in Nuvio: immagine in alto a destra che sfuma a sinistra e in basso.
- Barra laterale: larghezza di prima, padding uguale a sinistra e a destra.
- Continua a guardare: nome nascosto sulla card col focus e, sotto il logo, stagione, episodio e minuti rimasti.
- Dettaglio: più spazio per le card degli episodi e copertine delle stagioni al posto dei pulsanti quando ci sono.

## [0.11.2] - 2026-12-17

- Margine di sicurezza (Impostazioni → Sistema, 92% di base) contro i bordi tagliati dalle TV; barra laterale in tutte le pagine tranne le impostazioni, più stretta; widget ancora più piccoli.
- «Salta intro» e gli altri salti a sinistra, con il bordo che si riempie e poi sparisce; sfocatura del player meno pesante.
- Widget sport: campionati attivabili e squadre preferite scelte da elenco (Napoli compreso).
- Fonti: «On Demand» al posto di «Xtream», con risoluzione, codec e audio come le altre.
- Film e Serie con l'hero identico alla home; hero anche su «Continua a guardare»; nome nascosto sulle card estese; salvaschermo con trama completa.
- Log del trailer per capire perché non parte.

## [0.11.1] - 2026-12-17

- Fix: il player non partiva (ritardo audio).
- Widget quadrati (meteo, memoria che libera RAM) e rettangolare (sport: prima la prossima della preferita); si nascondono col trailer.
- Dettaglio: tre righe sotto il logo con trama scorrevole, card episodi più piccole; su/giù al primo elemento da sinistra.
- Film e Serie con il layout della home; trailer anche sul carosello; salvaschermo con logo, voti e trama.
- Fonti: riquadro a parte, pulsante di ricarica; Xtream con le info come le altre fonti.
- Impostazioni raggruppate (Widget, Trailer e salvaschermo, righe della home); popup card senza sposta/nascondi; sidebar più stretta.

## [0.11.0] - 2026-12-17

Rifiniture da Nuvio.

- Aggiornamenti: barra in alto con Installa / Più tardi e caricamento del download; «Controlla aggiornamenti ora» in Impostazioni → Info.
- Navigazione su/giù per colonna (mai al primo elemento); Film e Serie a griglie per catalogo e genere con «Vedi tutto».
- Segnaposto che luccicano al posto dei testi (home, dettaglio, fonti); fonti con righe in caricamento.
- Barra laterale a tutta altezza con sfocatura finale; impostazioni senza pillole; «Altre info» solo icona; scala UI ridotta (1440 dp) contro i pannelli tagliati; widget sempre visibili (opzione).
- Card che si aprono dopo un attimo di focus; popup in vetro al tenere premuto; trailer nello sfondo (player incorporato di YouTube); salvaschermo come Nuvio.
- Player: caricamento con sfondo e logo animato, icona dei salti, info TMDB/IMDb in pausa, sfocatura del fotogramma reale, pannelli da sinistra, sottotitoli esterni con ritardo e dimensione, ritardo audio (anche dalle fonti).
- Continua a guardare sincronizzato con Nuvio (lettura e scrittura).
- Pannello web con le pagine di Nuvio (addon, repository di plugin, profilo, IPTV); gestione addon e plugin come in Nuvio; configurazione guidata al primo avvio.

## [0.10.0] - 2026-12-17

Account Nuvio (ADR 0033).

- Impostazioni → Contenuti → Account Nuvio: si collega l'account con un codice da `nuvio.tv/link` (come l'app Nuvio) e da lì addon, repository di plugin e libreria arrivano da soli, senza configurarli due volte. Sincronizza all'apertura della home (al più ogni ora) o a richiesta; sola lettura.

## [0.9.0] - 2026-12-17

Ridisegno: grafica Apple con Liquid Glass, contenuti e player come Nuvio (ADR 0032).

- Home: colonna di icone sempre visibile che si allarga col focus; carosello col logo del titolo; scendendo lo sfondo segue il titolo col focus con logo, dati e trama; locandine senza cornici, focus che si allarga (Nuvio) o si ingrandisce (Apple TV), a scelta.
- Riga dei dati come Nuvio: tipo, generi, durata, data di uscita, divieto, voti IMDb (da Cinemeta) e TMDB.
- Dettaglio come Nuvio: sfondo pieno, logo, Riproduci, libreria, visto, trailer, regia, paese; episodi e cast senza riquadri.
- Fonti: pannello di vetro con i filtri per fornitore.
- Player in due stili (Nuvio con capsula di vetro, Apple TV), «Finisce alle», «Stai guardando» in pausa, audio e sottotitoli in un pannello laterale.
- Vetro più marcato e che prende i colori di ciò che ha dietro; widget e impostazioni nello stesso stile.
- Carattere a scelta: Inter (default), Manrope, Outfit o di sistema.
- Serie come Nuvio: «Riproduci S1 E1» o «Riprendi» sull'episodio giusto, stato (In corso, Conclusa), card episodio grandi con trama, voto, data e visto; lo sfondo segue l'episodio col focus e la stagione scelta; valutazioni degli episodi a riquadri colorati.
- Player: pannello degli episodi della stagione; nella diretta OK apre la lista dei canali con il programma in onda e quello dopo.
- Impostazioni rapide in cima alle impostazioni; file di sync esportabile e importabile da chiavetta USB.
- Ricerca, cataloghi, TV e tutte le app nello stesso stile (senza cornici di vetro sui contenuti).

## [0.8.0] - 2026-12-17

Righe in home, guida a 7 giorni, canali nella ricerca, AniSkip.

- Home: righe «Canali preferiti», «In onda ora» e «In arrivo» (nuovi episodi e prossime uscite delle serie in libreria, da TMDB).
- Guida XMLTV a 7 giorni (quella del provider o un XMLTV extra dalle impostazioni), salvata in SQLite e letta in streaming; «ora/dopo» e «In onda ora» ne usano i dati.
- La ricerca mostra anche i canali IPTV.
- AniSkip: intro e titoli di coda degli anime quando IntroDB non ha dati.

## [0.7.0] - 2026-12-16

Fase 6, torrent (ADR 0022).

- Le fonti torrent degli addon (Torrentio…) si avviano come un link normale: motore torrent dietro l'interfaccia `TorrentEngine` (per ora il motore di Nuvio, piano B previsto dall'ADR), download dei pezzi in ordine e server http locale verso ExoPlayer.
- Cache su disco fino a 2 GB, svuotata uscendo dal player; upload senza limiti mentre si guarda.
- Overlay di caricamento con peer e velocità; dopo 30 secondi chiede se aspettare o cambiare fonte.
- Ordine delle fonti: italiano, qualità, link diretti prima dei torrent.

## [0.6.0] - 2026-12-16

Fase 5, libreria, impostazioni e sync (ADR 0031).

- Continua a guardare con dati veri: dopo 2 minuti, fino al 90%, episodio dopo per le serie finite; OK riprende subito.
- Libreria: film e serie preferiti dal dettaglio, riga in home.
- Impostazioni → Player: salto automatico di intro e titoli, prossimo episodio automatico.
- File di sync JSON e log dal telefono (Impostazioni → Sistema → Backup): senza credenziali Xtream.

## [0.5.0] - 2026-12-16

Fase 4, IPTV.

- Account Xtream o playlist M3U dal telefono (QR) in Impostazioni → IPTV; la password resta solo sulla TV.
- Pagina TV: categorie e canali, programma in onda e successivo, preferiti (OK tenuto premuto).
- Player live: su e giù cambiano canale, OK mostra il programma.
- Il VOD del provider compare tra le fonti dei titoli (per id TMDB o titolo e anno), con un indice su disco al posto dell'elenco in memoria.
- Traffico `http` consentito (i provider IPTV non usano https).

## [0.4.0] - 2026-12-16

Fase 3, player.

- Salto di intro, recap e titoli da IntroDB: pulsante «Salta» e OK per saltare.
- Prossimo episodio: la fonte si cerca in anticipo (stesso addon e qualità), scheda con conto alla rovescia di 10 s, OK per partire subito, Indietro per annullare; passa da solo anche a fine episodio.
- Sottotitoli da OpenSubtitles (addon preinstallato) e dai plugin, in italiano e inglese.
- Le playlist HLS date come `data:` o senza estensione partono (tipo di flusso dedotto dall'indirizzo).

## [0.3.0] - 2026-12-16

Fase 2, contenuti; avvio della Fase 3 (player).

- Client TMDB in italiano (titoli, trame, immagini, cast, stagioni, episodi) e client del protocollo addon Stremio (manifest, catalogo, fonti), nel modulo `core`, con test.
- Home: righe «Film in tendenza» e «Serie in tendenza» da TMDB, con copia su disco; il banner usa i titoli veri.
- Pagina dettaglio: locandina, trama, cast, stagioni ed episodi.
- La chiave TMDB si legge da `local.properties` o dalla variabile `TMDB_API_KEY`; senza chiave le righe restano nascoste.
- Fonti: tutti gli addon insieme con 10 s di limite, lista che si riempie e ordinata (italiano, qualità); Riproduci ed episodi aprono le fonti.
- Player ExoPlayer con decoder ffmpeg (DTS, TrueHD, E-AC3): audio italiano o sottotitoli italiani, ←/→ ∓10 s, scelta di audio e sottotitoli, posizione salvata.
- Addon dal telefono: QR + pagina servita dalla TV (ADR 0030); sezione Contenuti nelle impostazioni con elenco e rimozione.
- Plugin QuickJS compatibili Nuvio (repository PriSynx, EasyStreams…): stessi URL di ron1n-tv; fonti insieme a quelle degli addon, con intestazioni http passate al player.
- Corretti: crash del server «dal telefono» su Android 11, righe doppie e focus che saltava nelle impostazioni, IPv4 per prima nelle connessioni.
- Righe di consigli da un addon come Recommendr («Per te» e i primi cataloghi tematici), con copia su disco; il dettaglio abbina l'id IMDb a TMDB.
- Film, Serie e Cerca dalla barra: griglie popolari a pagine e ricerca su TMDB.

## [0.2.0] - 2026-12-16

Fase 1, home in stile Apple TV (ADR 0028).

- Meno zoom: tutto è disegnato su una tela di 1280 dp, quindi su Fire TV testi e riquadri sono più piccoli e non vanno più a capo.
- Banner da bordo a bordo che sfuma nello sfondo, come la Top Shelf.
- La barra a sinistra è nascosta: si apre con ← sul bordo e si chiude con →, Indietro o scegliendo una voce.
- Saluto, orologio e widget stanno sopra il banner e spariscono quando si scende nelle righe.
- La riga col focus sale in cima; le righe scorrono fino al bordo dello schermo.
- Impostazioni a due livelli come in tvOS-Launcher: sezioni a sinistra, opzioni a destra (ADR 0029).
- Liquid Glass di default come nel launcher, con rifrazione, luce sul bordo e tinta regolabili.
- Barra con le voci di ron1n-tv (Film, Serie, TV, Sport, Calendario, Cerca) più Applicazioni.
- Corretti i tagli: la voce col focus ingrandito non viene più tagliata nei lati; Impostazioni si raggiunge dalla barra; su e giù nelle impostazioni non escono dalle opzioni.
- Pagina Applicazioni sullo sfondo della home, dentro l'area sicura.
- `tools/a11y_test.py`: prova di accessibilità sulla TV.

## [0.1.0] - 2026-12-16

Fase 0, fondamenta.

- Progetto Gradle con i moduli `app`, `core`, `plugins`, `torrent`, `iptv`, solo `armeabi-v7a`.
- L'app si registra come home: schermo vuoto con orologio, tipo di TV e versione.
- Profilo del dispositivo (Fire OS / Google TV / Android TV, modello, Android, RAM, codec video, passthrough audio) scritto in testa al log.
- Log locale degli ultimi 3 giorni, con i crash.
- Aggiornamento dall'app: all'avvio controlla l'ultima release su GitHub e propone di installarla.
- CI a ogni PR, release firmata a ogni tag, issue automatica alle release di tvOS-Launcher e ron1n-tv.
- Italiano di default, inglese di riserva.
