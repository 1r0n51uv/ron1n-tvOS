# 0057. Il Debug ADB resta acceso per il pannello di casa

Stato: Accettato (estende ADR 0051)

## Contesto
Home Assistant vede la TV e le manda i titoli via ADB. La Fire TV a volte spegne da sola il Debug ADB: il 2027-01-01 la TV accesa dal
pannello rifiutava la connessione, risultava spenta e il titolo non partiva.

## Decisione
- `AdbKeeper` controlla il Debug ADB all'avvio dell'app, quando si accende lo schermo, tornando alla home e quando l'impostazione
  cambia, anche ad app chiusa. Se è spento lo riaccende; se sulla Fire TV è acceso ma la porta rifiuta, lo spegne e lo riaccende.
- Solo con il pannello di casa collegato e «Tieni acceso il Debug ADB» acceso, in Impostazioni → Sistema.
- Serve `WRITE_SECURE_SETTINGS`, lo stesso permesso di ADR 0055.
- Al più quattro tentativi ogni dieci minuti.

## Conseguenze
- ADB resta raggiungibile dalla rete di casa. Un computer nuovo va comunque autorizzato sulla TV.
- Per tenerlo spento si spegne l'opzione: spento solo dalle Opzioni sviluppatore, tornerebbe acceso.
