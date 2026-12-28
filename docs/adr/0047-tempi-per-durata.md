# 0047. Tempi dei salti scelti per durata del video

Stato: Accettato

## Contesto
IntroDB non dice su quale versione del video sono segnati i tempi, e per gli episodi recenti di One Piece spesso non ne ha. La ricerca della sigla nell'audio è stata scartata ([0046](0046-tempi-dall-audio.md)).

## Decisione
- Si aggiunge **TheIntroDB** (`api.theintrodb.org/v4/media`, senza chiave), solo per gli episodi. La risposta dice la durata del video su cui sono segnati i tempi.
- Durata uguale (entro 3 s): i suoi tempi vengono prima di IntroDB. Durata diversa: riempiono solo i tipi che mancano, spostati come quelli di AniSkip.
- Si scartano le segnalazioni uniche con confidenza sotto 0,7, e i titoli di coda nella prima metà del video.
- Una segnalazione sola riempie soltanto, anche a durata uguale (One Piece 210: sigla fino a 171 s, per IntroDB 102). *(0.21.9)*
- Se IntroDB conosce una scena dopo i titoli, i titoli si fermano dove inizia la scena. *(0.21.9; prima restavano quelli di IntroDB, e su Jujutsu Kaisen 3 iniziavano 44 s prima)*
- AniSkip dà la durata del video per ogni tratto: ciascuno si sposta secondo la sua. *(0.21.9)*

## Conseguenze
- I ritardi per serie spostano solo i tempi incerti: quelli senza durata, di una durata diversa o già spostati. *(0.21.9)*
- Una durata uguale non garantisce lo stesso montaggio (Attack on Titan 10: due sigle a 18 s di distanza, stessa durata). Per questi casi c'è la correzione dal player, salvata per episodio e durata del video; passa davanti a tutte le fonti. *(0.21.9)*
- Quasi tutti gli episodi provati hanno una versione sola: il vantaggio è sapere se è quella giusta, più che scegliere fra tante.
- Limiti del servizio: 30 richieste ogni 10 s e 5.000 al giorno per indirizzo; l'app ne fa una per episodio avviato.
- Non abbiamo trovato i termini d'uso dei dati.
