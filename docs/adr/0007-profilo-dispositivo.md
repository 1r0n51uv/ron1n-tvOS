# 0007. Profilo dispositivo e fix Fire TV

Stato: Accettato

## Decisione
All'avvio un `DeviceProfile` (in `core`) riconosce il dispositivo: Fire OS / Google TV / Android TV, marca, modello, versione Android, RAM, codec video supportati (HEVC, HDR10, Dolby Vision) e audio (passthrough). Ogni fix specifico si attiva solo dove serve.

Primo fix: **tasto Home su Fire TV**, copiato da tvOS-Launcher (`PowerService.java`: `isStockHomeWindow`, `sendStockHomeBack`) e attivo solo su Fire OS.

## Conseguenze
- Il profilo si scrive nel log all'avvio, così ogni segnalazione dice su che TV è successa.
- Le fonti 4K che la TV non decodifica vanno in fondo alla lista (ADR 0022).

## TV di riferimento (letta via adb il 2026-12-16)
| Dato | Valore |
|---|---|
| Produttore | Amazon (Fire TV) |
| Modello | `AFTBR92D74` |
| Android | 11 (API 30) |
| ABI | `armeabi-v7a`, `armeabi` (nessun 64 bit) |
| RAM | `MemTotal` 1.822.916 kB, circa 1,8 GB |

Conferma che la build solo `armeabi-v7a` è obbligatoria e che il budget di memoria (ADR 0001) va rispettato con margine: la RAM reale è un po' sotto i 2 GB nominali.
