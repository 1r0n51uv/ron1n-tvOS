# 0035. Righe della Home e pagine Film e Serie dai cataloghi degli addon

Stato: Accettato

## Contesto
Le differenze più grandi da ron1n-tv (il riferimento, fork di Nuvio) erano nella Home e nelle pagine Film e Serie. In ron1n-tv
ogni catalogo di ogni addon è una riga della Home, e Film e Serie sono la Home stessa con i soli cataloghi di quel tipo. Qui invece
la Home accendeva solo i primi 6 cataloghi (quelli di un addon aggiunto dopo, come Recommendr, restavano spenti), i manifest
non si aggiornavano mai e Film e Serie erano sezioni fisse di TMDB.

## Decisione
- **Home**: una riga per ogni catalogo degli addon attivi, tutte accese finché non se ne spegne qualcuna (si ricordano quelle
  spente, non quelle accese). Escluse solo quelle che il manifest esclude (`showInHome: false`) o che chiedono un parametro
  senza valori (ricerca, id da passare); un parametro obbligatorio con opzioni prende la prima (es. «New» di Cinemeta → l'anno
  più recente), come Nuvio. Fino a 30 righe.
- **Titoli** come ron1n-tv: nome in italiano e tipo, «Popolari - Film»; se due addon hanno lo stesso titolo si aggiunge l'addon.
- **Film e Serie**: hero in alto e sotto i cataloghi degli addon di quel tipo, nell'ordine delle righe; «Vedi tutto» apre il
  catalogo completo a pagine (`skip`). Il dettaglio di un titolo degli addon si trova da TMDB tramite l'id IMDb.
  (Dalla 0.21.10 «Vedi tutto» e la griglia non ci sono più: le righe mostrano i primi 30 titoli.)
- **Manifest** riscaricati ogni 12 ore e subito quando cambia il modo di leggerli (`AddonManifest.SCHEMA`); la Home li
  aggiorna per prima cosa. (Dalla 0.23.1 la Home li rilegge ogni 10 minuti, Film e Serie a ogni apertura: le categorie accese su
  ron1n Metadata non comparivano per 12 ore.)
- Tolte dalla Home le righe «Film/Serie in tendenza» di TMDB: duplicavano i cataloghi.

## Conseguenze
- Un addon nuovo o aggiornato (es. Recommendr) compare in Home senza toccare le impostazioni.
- Film e Serie mostrano quello che danno gli addon installati: senza addon con cataloghi di quel tipo la pagina lo dice.
