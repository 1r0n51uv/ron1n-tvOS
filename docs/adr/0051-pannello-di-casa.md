# 0051. Il pannello di casa vede cosa va in onda e fa partire un titolo

Stato: Accettato

## Contesto
Il tablet all'ingresso ([ron1n-home](https://github.com/1r0n51uv/ron1n-home)) comanda la casa con Home Assistant, che della Fire TV sa solo quale app è aperta e se sta riproducendo, non il titolo. Deve mostrare cosa si guarda, dare i comandi di base e far ripartire un titolo lasciato a metà.

## Decisione
- **Verso Home Assistant**: `HomePanelLink` manda a un webhook stato, titolo, episodio, immagine, posizione e durata quando cambiano, e ogni 30 secondi finché il player è aperto. L'indirizzo si incolla dal telefono (ADR 0030).
- **Comandi**: arrivano come tasti multimediali da Home Assistant, via ADB. Il player li esegue sempre, anche con i comandi aperti.
- **Avvio**: Home Assistant apre `HomeActivity` con l'extra `riproduci`, un id IMDb. Si riprende la voce di «Continua a guardare»; se non c'è si apre la scheda del titolo.
- Niente server sempre acceso sulla TV, e niente `MediaSession`: Home Assistant ne legge solo lo stato.

## Conseguenze
- L'indirizzo contiene un segreto: sta fuori dalle impostazioni, quindi dal backup, e non finisce nel log.
- `HomeActivity` è aperta alle altre app, come ogni home: l'extra accetta solo un id IMDb e non fa altro che aprire un titolo.
- Trailer, highlights e ingressi HDMI non si mandano.
- Senza una fonte salvata né una predefinita, all'avvio si apre la lista delle fonti: si sceglie dalla TV.
