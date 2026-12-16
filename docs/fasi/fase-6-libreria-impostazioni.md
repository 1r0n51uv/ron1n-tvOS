# Fase 6: Continua a guardare, impostazioni, sync

**Obiettivo**: chiudere l'MVP: la libreria personale, le impostazioni ordinate, il backup.

ADR: 0009, 0024, 0025.

## Da dove copiare
- ron1n-tv: idee da `ui/screens/home/HomeViewModelContinueWatching.kt` (solo le regole, è lungo 3.600 righe) e `ui/screens/settings/RonQuickSettings.kt`.
- tvOS-Launcher: barra laterale di `SettingsActivity.java`.

## Step
1. Continua a guardare: entra dopo 2 minuti, esce oltre il 90%; per le serie l'episodio successivo. Riprendere apre subito il player.
2. Preferiti (film, serie, canali) e In arrivo (nuovi episodi delle serie seguite, da TMDB).
3. Impostazioni: rapide in alto, sezioni laterali Aspetto, Contenuti, Player, IPTV, Sistema.
4. File di sync JSON: esporta e importa da memoria/USB e via QR dal telefono; senza password.
5. Log via QR da Impostazioni → Sistema.
6. Scelta del layout definitivo della home (nuovo ADR che sostituisce le varianti di 0013).

## Fatto quando
- Su una TV appena installata, importando il file si ritrovano addon, plugin, playlist, preferiti e layout.
- Le misure di memoria di tutte le fasi sono ancora rispettate.
- Si usa l'app una settimana al posto di tvOS-Launcher e ron1n-tv senza tornare indietro.
