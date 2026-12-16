# 0026. Per ora convive con tvOS-Launcher

Stato: Accettato (modifica temporanea di ADR 0008)

## Contesto
Sulla Fire TV di riferimento gira tvOS-Launcher con il suo "Fix tasto Home": tratta come home di Amazon qualsiasi app che dichiara `HOME`, quindi anche la nostra, e la rimanda indietro dopo un secondo. Due home con due fix sulla stessa TV si combattono.

## Decisione (2026-12-16)
- Finché la nuova home non è pronta, **ron1n-tvOS si apre come app normale** e tvOS-Launcher resta la home.
- Il filtro `MAIN + HOME + DEFAULT` è tolto dal manifest; il fix del tasto Home (`HomeFixService`) è scritto ma **spento di default**.
- Indietro, in cima alla home, manda l'app dietro (`moveTaskToBack`) invece di non fare nulla.

## Conseguenze
- Per passare: si spegne il fix di tvOS-Launcher, si rimette il filtro `HOME`, si accende il fix in Impostazioni → Sistema e il servizio di accessibilità.
- Quando si passa, un nuovo ADR segna questo come "Superato".
