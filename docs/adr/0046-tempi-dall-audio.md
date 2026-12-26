# 0046. Tempi della sigla dall'audio

Stato: Scartato (tolto nella 0.21.8)

## Contesto
I tempi di IntroDB e AniSkip sono spesso segnati su un'altra versione del video. Nella 0.21.6 e 0.21.7 una prova cercava la sigla sulla TV, confrontando l'audio di due episodi come fa Intro Skipper per Jellyfin.

## Decisione
Tolta: non ha convinto chi la usa. Costava 7–8 minuti stimati di lettura per episodio (le fonti HLS non sempre hanno l'audio a parte) e non trova il riassunto, che cambia ogni volta. Si cercano invece altre fonti di tempi già pronti.

## Conseguenze
- Il codice resta nella storia di git, tag `v0.21.7` (`AudioPrint`, `SoundReader`, `SoundTimes`).
- Android 11 chiude un decoder audio che resta con dell'audio in sospeso per 3 secondi.
