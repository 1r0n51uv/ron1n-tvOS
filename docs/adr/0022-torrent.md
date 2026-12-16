# 0022. Torrent con libtorrent4j

Stato: Accettato

## Contesto
In ron1n-tv il torrent passa da `lib-nuvio-engine` (.aar chiuso, dentro c'è libtorrent) con ~1.000 righe Kotlin in `core/torrent/`.

## Decisione
- Motore **libtorrent4j** (libtorrent open source) dietro un'interfaccia nostra `TorrentEngine`, nel modulo `torrent`.
- Un **server http locale** passa i pezzi, scaricati in ordine, a ExoPlayer come un normale link.
- Cache su **disco interno fino a 2 GB**, circa **64 MB di RAM**; si cancella **uscendo dal player**.
- Ordine delle fonti: **audio italiano**, poi **4K**, poi **numero di peer**. Le fonti che la TV non sa decodificare (ADR 0007) vanno in fondo. OK su un titolo fa partire la migliore.
- Overlay di caricamento con percentuale, peer e velocità. Se dopo **30 secondi** non parte, **chiede** se aspettare o cambiare fonte.
- **Upload senza limiti** mentre guardi, fermato quando esci dal player.

## Conseguenze
- Se libtorrent4j dà problemi su Fire TV, si prova l'engine di Nuvio cambiando solo l'implementazione di `TorrentEngine`.
- Riferimenti da ron1n-tv: `core/torrent/` (TorrentService, TorrentCache, TorrentSettings), `ui/screens/player/TorrentOverlay.kt`.

## Scelta del motore (aggiunta del 2026-12-16)
Per chiudere la fase si è usato **il motore di Nuvio** (`lib-nuvio-engine-android`, lo stesso di ron1n-tv) dietro `TorrentEngine`, cioè il piano B qui sopra: scarica i pezzi in ordine e offre già il server http locale, e ha le librerie native anche per 32 bit. Un'implementazione con libtorrent4j resta possibile cambiando solo `NuvioTorrentEngine`. Provato su emulatore con un film libero (Big Buck Bunny): parte in pochi secondi, memoria 150 MB in riproduzione.
