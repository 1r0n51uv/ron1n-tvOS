# 0012. Seguire le novità dei fork

Stato: Ritirato il 2026-12-22

Il controllo giornaliero non c'è più: tvOS-Launcher non è più su GitHub e ron1n-tv è fermo. ron1n tvOS va avanti da sola. Sotto resta la decisione com'era.

## Decisione
Una GitHub Action in ron1n-tvOS controlla ogni giorno se tvOS-Launcher o ron1n-tv hanno pubblicato una **nuova release**. Se sì, apre una issue con le note di rilascio e il link al confronto, etichettata `da-valutare`.

## Conseguenze
- Si copiano idee e codice a mano, decidendo caso per caso. Niente merge automatici.
- Le novità sui rami senza release non arrivano: è una scelta per avere meno rumore.
