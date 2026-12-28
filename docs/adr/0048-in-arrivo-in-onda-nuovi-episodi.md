# 0048. In arrivo, In onda ora, Nuovi episodi

Stato: Accettato. Completa [0024](0024-continua-preferiti-in-arrivo.md).

## Contesto
«In arrivo» mescolava uscite future, episodi già usciti e partite iniziate. Lo stato era deciso quando si scaricavano i dati (ogni 6 ore), quindi restava indietro.

## Decisione
- La riga di ogni evento si decide quando si mostra, con l'ora della TV (`HomeSchedule`), e si ricontrolla ogni minuto circa.
- **In arrivo**: quello che deve iniziare. Senza un orario (film ed episodi) vale fino a mezzanotte del suo giorno.
- **In onda ora**: le partite delle squadre preferite finché ESPN le dà in corso (al più 3 ore; 2 dall'inizio se lo stato non arriva) e gli episodi seguiti mentre il loro programma è in onda.
- **Nuovi episodi**: usciti da meno di 14 giorni, di serie seguite, né visti né iniziati. Una card per serie, con il più recente.
- Con episodi nuovi, «Nuovi episodi» prende il posto dei canali preferiti in «In onda ora». Gli eventi in corso restano visibili sopra. Le due righe si spostano e si nascondono insieme.

## Conseguenze
- TMDB dà solo il giorno: l'orario di una puntata viene dalla guida TV, cercando il nome della serie. Senza guida, o con un nome diverso, la puntata non passa da «In onda ora».
- Un episodio uscito secondo TMDB può non avere ancora una fonte.
