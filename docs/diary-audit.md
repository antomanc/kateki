# Diario e aggiunta cibi · audit della beta.2

L’obiettivo è completare un pranzo con una mano, capire subito cosa cambia nei totali e poter tornare indietro. Il riferimento è il [flusso di registrazione di MacroFactor](https://help.macrofactorapp.com/en/articles/215-how-to-log-food-in-macrofactor), in particolare la distinzione tra aggiungere al piatto e registrare il pasto.

## Problemi e scelte

| Priorità | Caso osservato | Modifica e criterio di verifica |
| --- | --- | --- |
| Alta | Due cibi registrati insieme apparivano separati. | Il piatto assegna un gruppo alle voci. La conferma produce un unico blocco e ogni voce resta modificabile. |
| Alta | Il + di un pranzo trasmetteva solo l’ora. | Il + e Aggiungi conservano l’identità del pasto anche dopo Indietro e ripresa del piatto. Cambiare l’ora crea una destinazione distinta. Due pasti delle 13 restano distinguibili. |
| Alta | La stima IA salvava subito e poteva chiudere un piatto già iniziato. | La stima entra nel piatto. Si possono correggere le quantità ed eliminare alimenti. Solo Registra scrive nel diario. Una risposta tardiva non entra in un altro piatto. |
| Alta | Mancavano i macro aggregati. I totali del piatto potevano differire di un’unità dopo il salvataggio. | Somma delle voci arrotondate con le stesse regole del diario, anche durante l’anteprima. Una stima con più ingredienti rimane una voce. |
| Alta | La tastiera nascondeva l’ultima quantità e la barra di navigazione cambiava l’altezza del contenuto. | Editor ancorato sopra la tastiera con nome e kcal. La barra resta montata e lo spazio che occupa viene sottratto agli inset. Verificare su dispositivo con tastiera e navigazione gestuale. |
| Media | Ripetere un alimento richiedeva una ricerca o il salvataggio manuale. | Ultima quantità per alimento nei 14 giorni che terminano nella data aperta. Prima tre alimenti recenti, poi quelli più frequenti. Quattro risultati visibili e fino a dodici espandendo. |
| Media | “2 arance” non aveva un peso locale. | Conversione visibile e modificabile su righe USDA specifiche. Arancia media 131 g, banana media 118 g, uovo grande 50 g. Nessuna conversione generica per altri prodotti. [Pesi di riferimento della frutta USDA](https://ers.usda.gov/sites/default/files/_laserfiche/publications/40920/44516_aer772ap2.pdf#page=6). |
| Media | Rapido e Componi richiedevano una spiegazione. | Le azioni indicano direttamente cosa fanno. Le icone distinguono il completamento dei macro dalla proposta IA. |
| Media | La selezione toccava testo e foto. Copia/Sposta era troncato. | Margini interni costanti, separazione tra le righe, spunta visibile e più spazio per il comando lungo. |

## Seconda passata visiva

La prima variante portava Aggiungi fuori da Altro ma aggiungeva un’altra riga nel pannello singolo. La versione successiva usa la stessa azione primaria a sinistra per pasto singolo e gruppo. Nella ricerca il campo numerico si apre sotto il risultato per lasciare leggibile il nome anche sullo schermo stretto.

## Percorsi da provare sul telefono

1. Aprire il + del pranzo, aggiungere un recente e registrare. Sono tre tocchi se l’alimento è già visibile. Annullare e verificare il pranzo originale.
2. Cercare “2 arance”, cambiare da pezzi a grammi, aggiungere al piatto. Stimare anche un secondo cibo. Correggerlo e controllare i totali prima e dopo Registra.
3. In modalità con ingredienti, modificare l’ultima voce, chiudere la tastiera con il gesto di sistema e ripetere sullo schermo interno. Verificare che il campo e la conferma restino raggiungibili.
4. Con TalkBack e testo ingrandito controllare ordine di lettura, pulsanti del pasto e modifica della quantità.

I conteggi sono percorsi previsti. Non sono stati misurati tempi di esecuzione o prestazioni comparative. Gli screenshot statici non verificano il movimento della tastiera. La revisione riguarda Diario, aggiunta, ricerca e destinazioni collegate.

## Compatibilità e verifiche

I pasti separati delle versioni precedenti rimangono tali. Quando disponibile, «Unisci al pasto delle …» consente di correggerli. La stima nel piatto richiede rete e va ritentata se offline. La bozza del pianificatore resta disponibile dopo il passaggio al piatto.

Schermate Roborazzi aggiornate, raggruppate per nome prima dei suffissi di dimensione e tema (81 file)

`camera_denied`, `camera_not_found`, `camera_reading_label`, `camera_scanning_label`, `composer`, `day`, `day_check_in`, `day_grouped`, `day_phase`, `day_training`, `history`, `listening`, `local_search`, `meal_nutrients`, `meal_sheet_ruler`, `meal_split`, `meal_time`, `orange_count`, `pending`, `photo_draft`, `planner_entry_draft`, `prelogged`, `quantity`, `queued_failed`, `quick_add_legumes`, `sitting_sheet`, `sitting_time`, `timeline_select`, `toast`, `toast_sheet`, `toast_undo`, `transfer_item`, `transfer_meal`, `weigh`, `weighed`.
