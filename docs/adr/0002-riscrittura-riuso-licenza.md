# 0002. Riscrittura da zero, riuso dai fork, GPL-3.0

Stato: Accettato

## Contesto
ron1n-tv (fork di NuvioPlusIPTV → NuvioTV) ha circa 490 mila righe Kotlin e più di 60 dipendenze: fa tutto, ma è pesante. tvOS-Launcher ha circa 70 mila righe Java senza dipendenze ed è leggero. ron1n-tv è GPL-3.0, tvOS-Launcher è Apache-2.0.

## Decisione
- Si riscrive **da zero** una sola app che prende le idee migliori da entrambi.
- Regola guida: **scrivere il meno possibile**. Si riusano servizi esistenti, librerie già scritte e codice dei fork.
- Licenza **GPL-3.0**, così si può copiare codice da tutti e due i fork.

## Conseguenze
- Un file copiato porta in testa un commento con il file e il commit d'origine.
- Il codice resta open source: chi distribuisce l'APK deve rendere disponibile il sorgente.
- Restano i crediti a NuvioMedia, homelessbrian e techgenius nel README e in Impostazioni → Info.
