# 0009. Sync con un file JSON

Stato: Accettato

## Decisione
Un file `ron1n-backup.json` con versione dello schema, che contiene: addon e repository di plugin, playlist IPTV (senza password), impostazioni, preferiti, Continua a guardare, layout della home.

- **Le password non vanno nel file** (es. Xtream): su un'altra TV si reinseriscono.
- Si salva e si carica dalla memoria della TV o da USB, e con un **QR** che apre una pagina sul telefono (server http locale) per scaricarlo o caricarlo.

## Conseguenze
- Il formato è pensato per diventare un "provider di sync": più avanti Trakt, un Gist o un cloud si aggiungono senza rifare il modello.
- Lo stesso server locale col QR serve anche per aggiungere addon e playlist dal telefono.
