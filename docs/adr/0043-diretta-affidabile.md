# 0043. Diretta che si riprende da sola, guida intera, server di riserva

Stato: Accettato

## Contesto
NuvioPlusIPTV 1.2.0 (2026-12-21) ha reso più solida la TV in diretta. In ron1n tvOS un canale che cadeva restava fermo sull'errore, una guida scaricata a metà sostituiva quella buona per 12 ore e un server Xtream giù voleva dire niente TV.

## Decisione
- **Riconnessione** (`LiveRetry`): fino a 8 tentativi, dopo 2, 4, 6, 8 e poi 10 secondi. Il conto riparte cambiando canale o dopo 20 secondi senza intoppi. Un flusso chiuso dal server vale come un'interruzione.
- **Guida** (`EpgStore.replace`): ogni indirizzo sostituisce solo i suoi programmi (colonna `src`) e solo se il file arriva fino a `</tv>`. Una guida interrotta si accetta se non fa perdere programmi. Se qualcosa manca si riprova dopo 30 minuti.
- **Server di riserva** (`HostFailover`): un interceptor sull'OkHttp di tutta l'app, che tocca solo gli indirizzi con le credenziali dell'account. Passa al server successivo se quello in uso non risponde o dà un errore 5xx. Al più 5 riserve.
- **Canale della partita** (`MatchMemory`): dopo un minuto di visione si ricorda per la partita e per la squadra in quella competizione.

## Conseguenze
- `HostFailover` è adattato da `livetv/data/XtreamHostRouting.kt` di NuvioPlusIPTV (GPL-3.0); i tempi di riconnessione da `LiveTvPlaybackController.kt`.
- Il database della guida passa alla versione 3: la guida si riscarica una volta.
- Le riserve non entrano nel file di sync, come le credenziali.
