# Creare un tema per KTM DashOS

Da **0.4.35**, Galaxy e Global possono importare temi del cruscotto senza aggiornare o rifirmare l'APK. I temi cambiano l'aspetto in orizzontale, non la telemetria, i dati dei Trip o il comportamento delle spie. Retro 7 ha un effetto di azzeramento e un feedback tattile dedicati al Trip, senza cambiare quali dati vengono azzerati. In verticale si vede il Classico, anche se hai scelto un altro tema per il cruscotto orizzontale.

## Prova in tre passaggi

1. Scarica [Rally Blu](themes/rally-blu.json) e fanne una copia. Aprila in un editor di testo (ad esempio Blocco note) e cambia il valore di `name` e un colore.
2. Salva il file con estensione `.json` e codifica UTF-8. Copialo sul telefono, ad esempio in Download.
3. A moto ferma, tieni premuto **OBD per 2 s**, poi apri **Manutenzione > Tema cruscotto > Gestisci temi > Importa tema** e seleziona il file. Il tema viene attivato subito. Per tornare indietro, seleziona **Classico**.

Puoi salvare fino a 11 temi personali, tra quelli importati e quelli creati nell'app. Sostituire un tema personale con lo stesso nome richiede conferma. Non puoi sovrascrivere o eliminare i temi di serie.

## Personalizzare i colori nell'app (0.4.37)

1. Seleziona un tema e apri **Tema cruscotto > Gestisci temi > Impostazioni giorno/notte**.
2. Scegli **Modifica colori Giorno** oppure **Modifica colori Notte**. Seleziona un elemento dall'elenco e usa il selettore oppure digita un valore esadecimale `#RRGGBB`. L'anteprima usa dati simulati. Il contrasto basso genera un avviso, ma non impedisce il salvataggio.
3. **Salva palette** aggiorna solo la variante aperta se il tema è personale. Per un tema di serie, chiede un nome e crea una copia con entrambe le palette. **Salva tema con nome**, in **Gestisci temi**, duplica sempre entrambe le palette. **Predefinito** ripristina i colori della variante aperta; **Annulla** scarta la modifica.

Il comando **Giorno / Notte** vale per tutti i temi. Tocca di nuovo il pulsante selezionato per riattivare l'ultima modalità automatica. Puoi usare gli orari personalizzati o il sensore di luce (se disponibile). Con gli orari puoi anche attivare **Usa Notte in galleria**: di notte il sensore non forza mai Giorno. Se la custodia copre il sensore, lascia Galleria disattivata.

## Formato 1

I campi obbligatori sono `schema: 1` e `name` (1–32 caratteri). Il resto è facoltativo e usa i valori di Rilievo 3D. Il file va compilato come un singolo oggetto JSON, senza chiavi estranee, con un limite di 8 KiB. Non supporta script, immagini, URL o altre risorse esterne.

- `style`: `"relief"` (predefinito), `"classic"` o `"retro7"`. I temi esistenti senza questo campo continuano a usare Rilievo 3D.
- `tachometer`: `"hook"` per l'uncino o `"straight"` per una barra orizzontale. Questo campo e le coordinate di `layout` si applicano allo stile `relief`; Classico e Retro 7 conservano la loro geometria.
- `colors`: valori esadecimali opachi nel formato `#RRGGBB`. `background` è lo sfondo; `panelTop` e `panelBottom` danno rilievo ai riquadri; `accent` colora contagiri e unità km/h; `gear` colora le marce; `track` colora i tasselli spenti; `speed` colora solo le cifre della velocità ed è bianco se omesso. `readouts` colora temperatura, batteria e orario. Scegli colori ben contrastati: DashOS mostra un avviso nell’editor se il contrasto è basso, senza bloccare il tema.
- `layout`: posizioni e misure sulla griglia orizzontale 880 × 360 interna al cruscotto. I valori sono interi, non millimetri né pixel fisici.

| Campo | Valore base | Intervallo | Effetto |
| --- | ---: | --- | --- |
| `speedX` | 455 | 433–477 | Centro della velocità; l'unità mantiene un proprio punto fisso. |
| `rpmX` | 204 | 173–228 | Centro della lettura numerica dei giri. |
| `gearX` | 779 | 744–799 | Centro del riquadro marcia. |
| `speedSize` | 141 | 105–150 | Dimensione massima delle cifre della velocità; può essere ridotta per riservare spazio a tutte e tre le cifre. |
| `gearSize` | 94 | 70–105 | Dimensione della marcia. |
| `segments` | 36 | 24–48 | Numero dei tasselli. |
| `lean` | 12 | 5–24 | Inclinazione del tratto ascendente a bassi giri (solo con l'uncino). |

La prova più utile: apri **Modalità demo** da Manutenzione e controlla che velocità e unità siano leggibili con due e tre cifre. Non è necessario collegare la moto.
