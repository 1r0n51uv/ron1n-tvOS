# 0037. Pagina Sport: aspetto di ron1n-tv, dati del widget di tvOS-Launcher

Stato: Accettato

## Contesto
La voce Sport della barra diceva solo «in arrivo». ron1n-tv ha un hub sportivo molto ricco (guide dei canali, finestre,
classifiche, avvisi) legato alla sua TV in diretta; tvOS-Launcher ha un widget calcio leggero sui tabelloni pubblici di ESPN,
che qui c'è già (ADR 0015).

## Decisione
- **Dati**: quelli del widget (ESPN, competizioni europee, squadre preferite), con in più colori delle squadre, stadio e la
  classifica (`/apis/v2/sports/soccer/{lega}/standings`, in memoria 30 minuti).
- **Aspetto** di ron1n-tv: card della partita con competizione e «OGGI/DOMANI/minuto» in alto, le due squadre su fasce dei
  loro colori, ora e stadio sotto; sezioni per squadra seguita; classifica con le squadre seguite evidenziate.
- **Griglia prima**: la pagina si apre su una griglia di 4 colonne con le partite in corso e in arrivo, le seguite per prime;
  sotto le squadre seguite, i risultati delle ultime 48 ore e la classifica del loro campionato.
- Il canale TV di ESPN è quello degli Stati Uniti: non si mostra. OK su una partita apre un menu (TV, aggiorna).

## Conseguenze
- Nessun legame con l'IPTV per ora (niente «guarda la partita»): arriverà con la guida dei canali.
- ESPN dal dicembre 2026 rifiuta gli intervalli di giorni: si chiedono il mese corrente e il successivo.
