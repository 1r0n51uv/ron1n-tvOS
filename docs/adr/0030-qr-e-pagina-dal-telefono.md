# 0030. QR e pagina sul telefono

Stato: Accettato (precisa ADR 0016)

## Contesto
Scrivere un indirizzo di addon, una playlist o una password con il telecomando è lento. ADR 0016 prevede l'aggiunta con URL o QR.

## Decisione
- La TV apre per qualche minuto un **piccolo server http** sulla rete di casa (`LocalServer` in `core`, senza dipendenze) e mostra un **QR** con il suo indirizzo. Il telefono apre la pagina, scrive l'indirizzo o sceglie il file e lo invia.
- Il QR si disegna con **ZXing core** (`com.google.zxing:core`, solo Java, ~500 KB): è l'unica dipendenza nuova.
- Il server vive solo finché la finestra con il QR è aperta; accetta corpi fino a 1 MB e non tiene nulla su disco.
- La stessa pagina serve per addon (Fase 2), playlist IPTV (Fase 4) e file di sync (Fase 5).

## Conseguenze
- Funziona solo se TV e telefono sono sulla stessa rete. Se non c'è rete, resta l'inserimento con la tastiera sullo schermo.
- Nessuna autenticazione: chi è sulla rete di casa e conosce la porta può inviare un indirizzo mentre la finestra è aperta. Per questo la finestra si chiude da sola dopo il primo invio riuscito.
