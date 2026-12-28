# 0048. In arrivo e Nuovi episodi

Stato: Accettato. Completa [0024](0024-continua-preferiti-in-arrivo.md) e toglie la riga «In onda ora» della [0023](0023-iptv.md).

## Contesto
«In arrivo» mescolava uscite future, episodi già usciti e partite iniziate. Lo stato era deciso quando si scaricavano i dati (ogni 6 ore), quindi restava indietro.

## Decisione
- La riga di ogni evento si decide quando si mostra, con l'ora della TV (`HomeSchedule`), e si ricontrolla ogni minuto circa.
- **In arrivo**: quello che deve iniziare. Senza un orario (film ed episodi) vale fino a mezzanotte del suo giorno.
- **In corso**: in testa a «In arrivo», le partite delle squadre preferite finché ESPN le dà in corso (al più 3 ore; 2 dall'inizio se lo stato non arriva) e gli episodi seguiti mentre il loro programma è in onda.
- **Nuovi episodi**: usciti da meno di 14 giorni, di serie seguite, né visti né iniziati. Una card per serie, con il più recente.
- La riga «In onda ora» è tolta; «Nuovi episodi» ne prende il posto, anche in un ordine già salvato. I canali preferiti restano nella loro riga, senza il programma.

## Conseguenze
- TMDB dà solo il giorno: l'orario di una puntata viene dalla guida TV, cercando il nome della serie. Senza guida, o con un nome diverso, la puntata non risulta mai in corso.
- Un episodio uscito secondo TMDB può non avere ancora una fonte.
