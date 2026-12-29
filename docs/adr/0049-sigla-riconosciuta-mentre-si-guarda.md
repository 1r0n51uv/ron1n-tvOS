# 0049. Sigla riconosciuta mentre si guarda

Stato: Accettato (sperimentale, spento di base)

## Contesto
Nessun database copre bene le serie che si guardano qui, e dove i tempi mancano o sono di un altro montaggio restano i ritardi a mano. La prova della 0.21.6 ([0046](0046-tempi-dall-audio.md)) leggeva a parte l'audio di due episodi: 7–8 minuti l'uno, scartata.

## Decisione
- Si ascolta l'audio che il player sta già riproducendo: `ListeningAudioSink` avvolge il sink di ExoPlayer e passa i campioni decodificati, col loro tempo, a `ThemeListener`. Niente download né decoder in più.
- Dell'audio restano solo dei numeri (`HeardAudio`: 32 bit ogni 62 ms, Haitsma e Kalker).
- **Sigla indicata:** dal pannello «Salti» si sceglie «La sigla inizia qui» e poi «La sigla finisce qui». Vale anche ogni correzione della sigla. `ThemeStore` la salva per serie, fino a 8 per serie, perché le sigle cambiano.
- **Riconoscimento:** ogni secondo si confrontano gli ultimi 4,5, 6 o 8 secondi con ogni punto delle sigle della serie. Se combacia con un punto solo si sa dove finisce. Se due punti si somigliano (un ritornello) si aspetta di sentirne di più.
- **Ricerca automatica (a parte, sperimentale):** nella prima metà dell'episodio si cerca un tratto di 20–210 s uguale in uno degli ultimi 3 episodi ascoltati. Vale solo se in tutti e due si è sentito anche il seguito, se no non si sa dove finisce.
- La sigla riconosciuta prende il posto di quella delle fonti, senza ritardi. Le correzioni dell'episodio restano davanti a tutto.

## Conseguenze
- «Salta» compare qualche secondo dopo l'inizio della sigla, non subito.
- Dolby e DTS passano alla TV compressi e non si possono ascoltare. Un'impostazione li fa decodificare all'app: si perde l'elaborazione Dolby della TV.
- La ricerca automatica ha bisogno di due episodi con la sigla sentita per intero: si salta da sola dal terzo.
- Riassunti e titoli di coda restano fuori: i primi cambiano ogni volta, sui secondi un errore farebbe partire l'episodio dopo.
- Le sigle imparate restano sulla TV: non vanno nel sync.
