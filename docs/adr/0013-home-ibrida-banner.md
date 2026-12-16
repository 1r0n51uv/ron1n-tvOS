# 0013. Home ibrida con banner e layout da provare

Stato: Accettato (layout definitivo da scegliere dopo la prova)

## Contesto
Il launcher ha una home con orologio grande, dock e widget; ron1n-tv una home con banner e righe di contenuti. Si vuole un ibrido.

## Decisione
- In alto un **banner** grande: un **carosello** di titoli consigliati quando sei in cima, che poi **segue il titolo selezionato** quando scendi nelle righe. Orologio piccolo.
- Nell'MVP il banner mostra **solo immagine** (backdrop e logo), nessun trailer automatico.
- Sotto: Continua a guardare, dock delle app, widget, Preferiti, In arrivo, cataloghi.
- Si costruiscono **più layout ibridi** (banner, dock e widget in ordini diversi) selezionabili in Impostazioni → Aspetto. Si provano sulla TV e poi si tiene **uno solo**.
- Le righe si **spostano e nascondono tenendo premuto OK**, come i widget del launcher. L'ordine va nel file di sync.

## Conseguenze
- La home è una `RecyclerView` verticale di "moduli riga": ogni layout è solo una lista ordinata di moduli, quindi provarne diversi costa poco.
- Quando si sceglie il layout definitivo, un nuovo ADR toglie gli altri.
