# 0033. Account Nuvio: addon, plugin e libreria non si gestiscono qui

Stato: Accettato

## Contesto
Addon, repository di plugin e libreria si configuravano due volte: in Nuvio e in ron1n-tvOS. Su richiesta (2026-12-17) la configurazione si fa solo in Nuvio e questa app la legge.

## Decisione
- **Login** con lo stesso flusso a codice di Nuvio TV: l'app chiede un codice (`start_device_login_session`), mostra QR e codice, l'utente li inserisce su `nuvio.tv/link` dal telefono, l'app scopre l'approvazione (`poll_tv_login_session`) e scambia il codice con la sessione (`tv-logins-exchange`). Il token si rinnova da solo (`/auth/v1/token`).
- **Sincronizzazione in sola lettura** dal backend Supabase di Nuvio: tabelle `addons` e `plugins` (profilo 1, dell'utente a cui il dispositivo è collegato, `get_sync_owner`) e libreria (`sync_pull_library`). All'avvio della home, al più una volta l'ora, e a richiesta da Impostazioni → Contenuti → Account Nuvio.
- **Cosa succede ai dati**: addon e repository di Nuvio si aggiungono qui; quelli che Nuvio ha tolto si tolgono qui, ma solo se erano venuti da Nuvio (l'app ricorda quali): quello aggiunto a mano resta. Gli elementi della libreria con id IMDb entrano nei preferiti (via TMDB, al massimo 80 nuovi per volta); non si tolgono mai. Addon e plugin disabilitati in Nuvio non si importano.
- **Non fa**: scrivere su Nuvio, sincronizzare i progressi di visione, i profili diversi dal primo, i cataloghi e le raccolte di Nuvio.
- **Configurazione di build**: `NUVIO_SUPABASE_URL` e `NUVIO_SUPABASE_ANON_KEY` (chiave pubblica «publishable», la stessa che sta dentro l'APK di Nuvio) da `local.properties` o dai secret della CI; mai in git. Senza, la riga non compare.
- La sessione sta nelle preferenze private dell'app, come la password Xtream. Non entra nel file di sync.

## Rischi
Il backend è di Nuvio: se cambia le funzioni o limita i client di terzi, il collegamento smette di funzionare (l'app continua con quello che ha già). Ogni errore di rete lascia i dati com'erano.
