# 0042. «Forza tasto Home» su tutte le TV

Stato: Accettato (estende ADR 0041)

## Contesto
Il fix del tasto Home (ADR 0007, 0041) lavorava solo su Fire TV. Su Google TV e su molte Android TV la home di sistema
non si può cambiare dalle impostazioni, quindi il tasto Home apriva il launcher di Google invece di ron1n tvOS.
L'unico interruttore era il servizio di accessibilità, senza un'opzione nell'app.

## Decisione
- Nuova impostazione `forceHome` («Forza tasto Home», accesa di base), in configurazione guidata e in Impostazioni → Sistema,
  su tutte le TV. Si usa un campo nuovo e non `homeFix`, che è salvato spento sulle installazioni vecchie.
- `HomeFixService` lavora se il servizio è acceso in Accessibilità **e** `forceHome` è acceso. Riconosce come home di sistema:
  la `HomeActivity` di Amazon (come prima), le activity che rispondono a `MAIN` + `HOME` sul dispositivo (tranne la nostra,
  il selettore di Android e la home di ripiego di Impostazioni) e la schermata principale dei launcher Google noti
  (launcherx, tvlauncher, leanbacklauncher).
- Fuori da Fire TV la configurazione guidata offre anche «Scegli l'app Home predefinita», dove la TV lo permette.

## Conseguenze
- Il tasto Home porta a ron1n tvOS anche su Google TV, dopo un attimo in cui si vede la home di sistema.
- Le altre schermate del launcher (es. la dashboard di Google TV) non vengono toccate.
- Il servizio va comunque acceso una volta a mano (o via adb): un'app non può accenderlo da sola.
