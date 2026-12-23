# 0046. Tempi della sigla dall'audio

Stato: In prova

## Contesto
IntroDB e AniSkip hanno i tempi segnati spesso su un'altra versione del video, e per molti episodi mancano. Il ritardo manuale (ADR 0020) è uno solo per serie: non basta se lo scarto cambia da un episodio all'altro. Intro Skipper, per Jellyfin, confronta l'audio degli episodi: la parte che si ripete è la sigla.

## Decisione
- Lo stesso metodo, sulla TV e senza server: `AudioPrint` (in `core`) riduce l'audio a un numero di 32 bit ogni 0,12 secondi, `AudioMatch` cerca il tratto più simile tra due episodi, tra 20 secondi e tre minuti e mezzo. Codice nostro, senza la libreria Chromaprint.
- Si leggono i primi 8 minuti e gli ultimi 6 di questo episodio e del prossimo (`SoundTimes`). Le impronte restano nella cache, così all'episodio dopo ne serve una sola.
- Solo HLS: `HlsPieces` sa già scaricarne e decifrarne i pezzi. Se la playlist ha l'audio a parte si legge solo quello, altrimenti la qualità più leggera.
- Lavora a bassa priorità, un pezzo per volta, in pausa o con almeno 20 secondi di buffer.
- L'audio di ogni pezzo si mette da parte ancora compresso, e si decodifica solo a tratto completo: Android 11 chiude un decoder che resta con dell'audio in sospeso per 3 secondi, e sulla TV un pezzo ne impiega 4 o 5.
- **Per ora è una prova**: spenta di default (Impostazioni → Player), mostra i tempi trovati accanto a quelli usati e quanto è costato. Non cambia i salti.

## Conseguenze
- Il riassunto non si trova: cambia a ogni episodio. I titoli di coda si trovano solo se hanno una musica che si ripete.
- Da misurare sulla TV: precisione, dati scaricati e tempo. Da questo dipende se collegarla ai salti.
