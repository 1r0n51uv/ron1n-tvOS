# Fase 6: Torrent

**Obiettivo**: una fonte torrent da un addon si guarda come un link normale.

ADR: 0022.

## Da dove copiare (ron1n-tv)
- `core/torrent/` (TorrentService, TorrentCache, TorrentSettings, TorrentMagnet): solo la logica intorno al motore.
- `ui/screens/player/TorrentOverlay.kt` come idea per l'overlay.

## Step
1. Interfaccia `TorrentEngine` in `core`; implementazione libtorrent4j nel modulo `torrent`.
2. Download sequenziale dei pezzi del file scelto, server http locale verso ExoPlayer.
3. Cache su disco fino a 2 GB, ~64 MB di RAM, cancellata all'uscita dal player; upload senza limiti finché si guarda.
4. Ordine fonti: italiano, 4K, peer; in fondo le fonti che la TV non decodifica. OK fa partire la migliore.
5. Overlay con percentuale, peer, velocità; dopo 30 s chiede se aspettare o cambiare fonte.

## Fatto quando
- Un film da un addon torrent parte in meno di 30 secondi con una fonte sana.
- Uscendo dal player la sessione si chiude e la cache si svuota.
- Memoria in riproduzione torrent 4K sotto 300 MB.

## Rischio
libtorrent4j su Fire TV a 32 bit: se dà problemi, si prova l'engine di Nuvio dietro la stessa interfaccia.

## Nota sull'ordine
Il torrent è stato spostato **per ultimo** su richiesta (2026-12-16). Prima di questa fase le fonti torrent degli addon compaiono nella lista ma vengono nascoste o segnate "non disponibili"; il resto dell'app (addon, plugin, player, IPTV, libreria) funziona con link diretti.
