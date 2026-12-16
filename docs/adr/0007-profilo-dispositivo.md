# 0007. Profilo dispositivo e fix Fire TV

Stato: Accettato

## Decisione
All'avvio un `DeviceProfile` (in `core`) riconosce il dispositivo: Fire OS / Google TV / Android TV, marca, modello, versione Android, RAM, codec video supportati (HEVC, HDR10, Dolby Vision) e audio (passthrough). Ogni fix specifico si attiva solo dove serve.

Primo fix: **tasto Home su Fire TV**, copiato da tvOS-Launcher (`PowerService.java`: `isStockHomeWindow`, `sendStockHomeBack`) e attivo solo su Fire OS.

## Conseguenze
- Il profilo si scrive nel log all'avvio, così ogni segnalazione dice su che TV è successa.
- Le fonti 4K che la TV non decodifica vanno in fondo alla lista (ADR 0022).
- Da fare: raccogliere modello e versione Android della TV di casa e annotarli qui.
