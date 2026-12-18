# 0041. ron1n tvOS come home di sistema

Stato: Accettato (sostituisce la scelta del 2026-12-16 di lasciare la home a tvOS-Launcher)

## Contesto
Dal 2026-12-16 l'app conviveva con tvOS-Launcher, che restava la home: il filtro HOME era tolto e il fix del tasto Home spento.
Ora ron1n tvOS fa da home.

## Decisione
- `HomeActivity` torna con il filtro `MAIN` + `HOME` + `DEFAULT` (ADR 0008): sulle TV Android che lasciano scegliere la home la
  si può impostare come predefinita.
- Sulla Fire TV il tasto Home apre sempre la home di Amazon: lo riporta qui `HomeFixService` (ADR 0007). L'interruttore è il
  servizio di accessibilità stesso; l'impostazione `homeFix` non conta più (era salvata spenta e avrebbe tenuto spento il fix).
- Sulla Fire TV va acceso il nostro servizio al posto di quello di tvOS-Launcher (`PowerService`), altrimenti i due si
  contendono il tasto Home:
  `adb shell settings put secure enabled_accessibility_services it.ron1n.tvos/it.ron1n.tvos.firetv.HomeFixService`.

## Conseguenze
- Il tasto Home porta sempre a ron1n tvOS; le Impostazioni di Fire OS restano raggiungibili (la finestra di passaggio è riconosciuta).
- Togliendo il servizio di tvOS-Launcher si perde anche quello che faceva in più (es. all'accensione).
