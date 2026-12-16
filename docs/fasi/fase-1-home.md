# Fase 1: Home

**Obiettivo**: la home ibrida usabile tutti i giorni come launcher, ancora senza contenuti veri.

ADR: 0008, 0013, 0014, 0015.

## Da dove copiare (tvOS-Launcher)
- Dock e app: `MainActivity.java`, `AllAppsOverlay.java`.
- Sorgenti HDMI: `Sources.java`, `Inputs.java`, `SourcePlayerActivity.java`, immagini in `assets/sources/`.
- Fix tasto Home Fire TV: `PowerService.java`.
- Meteo: `Weather.java`, `WeatherView.java`, `WeatherIcons.java`.
- Calcio: blocco partite di `HomeDashboard.java` (leghe europee, Napoli).
- Sfondi: `CustomMedia.java` (cartella, Reddit), vetro precotto in `Ui.java` / `SceneHome.java`.

## Step
1. Home come `RecyclerView` verticale di **moduli riga**; un layout è una lista ordinata di moduli.
2. Banner in alto con carosello (dati finti per ora), orologio piccolo.
3. Dock delle app e "Altre app".
4. Widget Meteo, Sorgenti, Calcio con azione diretta al clic e cache su disco con aggiornamento in background.
5. Sfondi: fisso, cartella, Reddit. Due stili superficie: vetro precotto e pannelli scuri.
6. Tieni premuto OK su una riga: sposta o nascondi; ordine salvato.
7. 2-3 layout ibridi selezionabili in Impostazioni → Aspetto.
8. Fix tasto Home su Fire TV, attivo solo con `DeviceProfile` Fire OS.

## Fatto quando
- La home appare in meno di 2 secondi dall'accensione, anche senza rete (dalla copia salvata).
- Sorgenti cambia ingresso HDMI; meteo e calcio si aggiornano da soli.
- Si possono provare i layout e sceglierne uno.
- Memoria a riposo sotto 150 MB.

## Dopo l'MVP
Pannello rapido, salvaschermo, nascondi/rinomina app, sfondi video, temi.
