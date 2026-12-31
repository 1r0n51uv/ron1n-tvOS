# 0056. Dopo ogni pressione di Home si ricontrolla chi è davanti

Stato: Accettato (estende ADR 0042)

## Contesto
Sulla TV di riferimento, il 2026-12-31 alle 19:11, il servizio era acceso e collegato ma non ha reagito alla home di Amazon,
comparsa dopo circa cinque secondi uscendo da una sorgente HDMI con poca memoria libera. Il servizio agiva solo sull'avviso di
finestra cambiata; con la home già davanti altre pressioni di Home non ne danno. Perché l'avviso sia mancato non è certo:
`notificationTimeout` a 50 ms consegna solo l'ultimo di più avvisi vicini, e può essere una causa.

## Decisione
- `notificationTimeout` a zero, così gli avvisi non si accorpano.
- Android annuncia ogni pressione di Home con `ACTION_CLOSE_SYSTEM_DIALOGS` (`reason=homekey`). Da lì, e quando ron1n tvOS non ha
  più schermate davanti, per 15 secondi si controlla ogni secondo quale app è davanti (`HomeWatch`), al più tre ritorni.
- Per saperlo serve `canRetrieveWindowContent`: si usa solo il nome del pacchetto della finestra attiva, letto fuori dal thread principale.
- Il ricontrollo si ferma se si aprono le Impostazioni della TV.
- Non si filtrano i tasti (`canRequestFilterKeyEvents`): ogni pressione del telecomando passerebbe dalla nostra app.

## Conseguenze
- Una pressione di Home sblocca sempre, anche se la home di sistema è già davanti.
- Il log scrive pressioni, finestre della home di sistema e decisioni.
