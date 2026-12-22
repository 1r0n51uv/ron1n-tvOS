# 0045. Highlights da una fonte sostituibile

Stato: Accettato

## Contesto
Gli highlights sono su YouTube, che cambia spesso le sue pagine e può rifiutare le richieste. NuTube, il client YouTube completo di NuvioPlusIPTV, porta migliaia di righe e un motore esterno: troppo per qualche riassunto. Si parte da YouTube, ma deve potersi cambiare.

## Decisione
- `ClipSource`: ultimi video di una competizione, ricerca, indirizzi da riprodurre. Pagina Sport, ricerca e player conoscono solo questa interfaccia.
- La fonte di oggi è `YouTubeClips`: feed pubblico dei canali ufficiali, ricerca del sito, riproduzione con lo stesso estrattore dei trailer. Nessun account, nessuna chiave.
- **Per cambiarla** si scrive un'altra `ClipSource` e la si sostituisce in `AppModule`.
- Un video è di una partita se il titolo ha le due squadre, è uscito entro quattro giorni e l'eventuale risultato nel titolo è quello giusto. Prima il canale ufficiale, poi la ricerca.
- Il player è a parte (`ClipPlayerActivity`): i video brevi non entrano in «Continua a guardare».

## Conseguenze
- Se YouTube cambia formato, gli highlights si fermano finché non si aggiorna la fonte; il resto della pagina Sport continua.
- Ligue 1 non ha un canale ufficiale in elenco: solo la ricerca.
- Alcuni video sono bloccati in Italia dal loro proprietario: l'app lo dice e non li riproduce.
- Elenco dei canali e lettura del feed adattati da NuvioPlusIPTV (GPL-3.0).
