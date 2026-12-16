# Diario e flussi collegati · critica di progetto

Ho raggruppato 209 immagini Roborazzi in 88 scenari. La valutazione è euristica e si riferisce ai flussi rappresentati. Le varianti dello stesso flusso condividono il voto. I test statici non misurano il tempo per registrare un pasto, la fluidità a tastiera aperta o l’uso con TalkBack.

Le dieci cifre seguono le euristiche di Nielsen in ordine, da 0 a 4 ciascuna. Si leggono come stato, linguaggio, controllo, coerenza, prevenzione, riconoscibilità, efficienza, essenzialità, recupero e aiuto.

| Flusso | H1–H10 | /40 | Riscontro |
|---|---|---:|---|
| Diario | `4444344333` | 36 | Ora e totale dello stesso pasto sulla stessa riga. I minuti esatti restano accanto al cibo. I titoli lunghi occupano due righe. |
| Selezione e modifica | `4444444333` | 37 | Selezione per riga o gruppo, destinazione e orario espliciti. La verifica della tastiera reale resta aperta. |
| Rete e conferme | `4444343343` | 36 | Gli stati in attesa, offline e di errore si distinguono. Le azioni reversibili offrono Annulla. |
| Ricerca e piatto | `4444344433` | 37 | Risultati locali, recenti e quantità visibili. Il filtro senza esito si può rimuovere. Il conteggio per pezzo copre solo prodotti supportati. |
| Stima e acquisizione | `4444443433` | 37 | Lo scheletro anticipa il risultato. Il piatto resta visibile e il salvataggio aspetta la conclusione della richiesta. |
| Fotocamera | `4434443344` | 37 | Guida di inquadratura e stati distinti per scansione, permessi e ricerca. La simulazione non misura la velocità di messa a fuoco. |
| Pasto e ingredienti | `4444444333` | 37 | Le azioni restano sotto gli ingredienti, con modifica diretta e controllo dell’orario. Le schede molto lunghe richiedono scorrimento. |
| Suggerimenti e pianificazione | `4444343343` | 36 | Le alternative dipendono dal budget e la preparazione ha uno stato visibile. I dettagli nutrizionali rendono denso il risultato. |
| Primo avvio | `4444433434` | 37 | Le unità regionali si leggono senza tre scelte iniziali. Le opzioni restano modificabili. |
| Piano e fasi | `4444434334` | 37 | Scelta, configurazione e previsione separano decisioni diverse. La proiezione richiede lettura attenta. |
| Andamento e peso | `4444343434` | 37 | Lettura della curva, stato dei dati e check-in sono distinti. I dettagli dei nutrienti sono più densi sullo schermo stretto. |
| Preferenze | `4444344333` | 36 | Le famiglie di nutrienti sostituiscono la griglia di pulsanti. Durante la modifica si apre la famiglia del primo nutriente salvato. |
| Configurazione e servizi | `4434443344` | 37 | Configurazione e riepilogo IA separati. I servizi esterni richiedono comunque conoscenza del fornitore. |
| Widget | `4434443433` | 36 | Budget e progressi sono visibili nelle due dimensioni. Il controllo completo avviene nell’app. |

## Iterazioni

1. Ho sostituito l’attesa testuale con righe animate, mantenendo visibili piatto e annullamento. Ho ridotto le scelte iniziali e corretto il recupero dei filtri vuoti.
2. La prima versione con un riquadro per pasto interrompeva la sequenza delle ore. Il riferimento MacroFactor ha motivato l’asse continuo, i tasti di inserimento contestuali e il riepilogo del gruppo.
3. A 360 dp alcune quantità rimanevano da sole in terza riga. Ho compattato i macro degli alimenti lasciando più spazio ai totali. Le catture di pranzo, attesa ed errore scorrono ora al punto interessato. Nella cattura della quantità si legge il valore nel pannello fisso, ma la riga originale resta fuori schermo.

## Scenari per flusso

- **Diario** — `day`, `day_check_in`, `day_grouped`, `day_phase`, `day_tomorrow`, `day_training`, `first_local`, `prelogged`, `timeline_hours`, `week_selected`
- **Selezione e modifica** — `quantity`, `timeline_select`, `transfer_item`, `transfer_meal`
- **Rete e conferme** — `pending`, `queued_failed`, `toast`, `toast_sheet`, `toast_undo`
- **Ricerca e piatto** — `composer`, `empty_filter`, `history`, `local_search`, `orange_count`, `quick_add_legumes`
- **Stima e acquisizione** — `estimating`, `estimating_plate`, `listening`, `photo_draft`
- **Fotocamera** — `camera_denied`, `camera_not_found`, `camera_reading_label`, `camera_scanning_label`
- **Pasto e ingredienti** — `meal_nutrients`, `meal_sheet_ruler`, `meal_split`, `meal_time`, `sitting_sheet`, `sitting_time`
- **Suggerimenti e pianificazione** — `macro_closer`, `macro_closer_carbs`, `macro_closer_closed`, `planner_custom`, `planner_entry_draft`, `planner_error`, `planner_fit`, `planner_input`, `planner_planning`, `planner_ready`
- **Primo avvio** — `onboarding`, `onboarding_goal`, `onboarding_imperial`, `onboarding_result`
- **Piano e fasi** — `diet_break_plan`, `milestone_recap`, `phase_setup_choose`, `phase_setup_configure`, `phase_setup_preview`, `plan`, `plan_manual`, `plan_training`
- **Andamento e peso** — `checkin_ledger`, `checkin_proposal`, `nutrient_sheet`, `trend`, `trend_check_in`, `trend_nutrients`, `trend_nutrients_waiting`, `trend_phase_break`, `trend_phase_cut`, `trend_phase_maint`, `trend_scrub`, `weigh`, `weighed`
- **Preferenze** — `settings`, `settings_diary`, `settings_memory`, `settings_memory_expanded`, `settings_supplements`
- **Configurazione e servizi** — `settings_ai`, `settings_ai_custom`, `settings_ai_summary`, `settings_backup`, `settings_health`, `settings_other_apps`, `settings_release`
- **Widget** — `widget_4x1`, `widget_4x2`

## Immagini aggiornate

141 file in `app/src/test/screenshots/`. Sono state rigenerate anche le cinque immagini in `docs/images/` per il README.

- `camera_denied_360_sumi.png`
- `camera_denied_360_washi.png`
- `camera_denied_720_sumi.png`
- `camera_denied_720_washi.png`
- `camera_not_found_360_sumi.png`
- `camera_not_found_360_washi.png`
- `camera_not_found_720_sumi.png`
- `camera_not_found_720_washi.png`
- `camera_reading_label_360_sumi.png`
- `camera_reading_label_360_washi.png`
- `camera_reading_label_720_sumi.png`
- `camera_reading_label_720_washi.png`
- `camera_scanning_label_360_sumi.png`
- `camera_scanning_label_360_washi.png`
- `camera_scanning_label_720_sumi.png`
- `camera_scanning_label_720_washi.png`
- `composer_360_sumi.png`
- `composer_360_washi.png`
- `day_360_sumi.png`
- `day_360_washi.png`
- `day_720_sumi.png`
- `day_720_washi.png`
- `day_check_in_360_sumi.png`
- `day_check_in_360_washi.png`
- `day_check_in_720_washi.png`
- `day_grouped_360_sumi.png`
- `day_grouped_360_washi.png`
- `day_grouped_720_sumi.png`
- `day_grouped_720_washi.png`
- `day_phase_360_sumi.png`
- `day_phase_360_washi.png`
- `day_tomorrow_360_sumi.png`
- `day_tomorrow_360_washi.png`
- `day_training_360_sumi.png`
- `day_training_360_washi.png`
- `empty_filter_360_washi.png`
- `estimating_360_sumi.png`
- `estimating_360_washi.png`
- `estimating_720_sumi.png`
- `estimating_plate_360_washi.png`
- `first_local_360_washi.png`
- `history_360_washi.png`
- `history_720_sumi.png`
- `listening_360_sumi.png`
- `listening_360_washi.png`
- `local_search_360_sumi.png`
- `macro_closer_360_sumi.png`
- `macro_closer_360_washi.png`
- `macro_closer_720_sumi.png`
- `macro_closer_720_washi.png`
- `macro_closer_carbs_360_washi.png`
- `macro_closer_closed_360_sumi.png`
- `macro_closer_closed_360_washi.png`
- `meal_nutrients_360_sumi.png`
- `meal_nutrients_360_washi.png`
- `meal_nutrients_720_sumi.png`
- `meal_nutrients_720_washi.png`
- `meal_sheet_ruler_360_sumi.png`
- `meal_sheet_ruler_360_washi.png`
- `meal_sheet_ruler_720_washi.png`
- `meal_split_360_sumi.png`
- `meal_split_360_washi.png`
- `meal_time_360_sumi.png`
- `meal_time_360_washi.png`
- `meal_time_720_sumi.png`
- `meal_time_720_washi.png`
- `onboarding_360_sumi.png`
- `onboarding_360_washi.png`
- `onboarding_720_sumi.png`
- `onboarding_720_washi.png`
- `onboarding_imperial_360_washi.png`
- `orange_count_360_washi.png`
- `pending_360_sumi.png`
- `pending_360_washi.png`
- `photo_draft_360_sumi.png`
- `photo_draft_360_washi.png`
- `plan_720_sumi.png`
- `plan_720_washi.png`
- `planner_custom_360_sumi.png`
- `planner_custom_360_washi.png`
- `planner_custom_720_sumi.png`
- `planner_custom_720_washi.png`
- `planner_entry_draft_360_washi.png`
- `planner_error_360_washi.png`
- `planner_fit_360_washi.png`
- `planner_fit_720_sumi.png`
- `planner_input_360_sumi.png`
- `planner_input_360_washi.png`
- `planner_input_720_sumi.png`
- `planner_input_720_washi.png`
- `planner_planning_360_washi.png`
- `planner_ready_360_sumi.png`
- `planner_ready_360_washi.png`
- `planner_ready_720_sumi.png`
- `planner_ready_720_washi.png`
- `prelogged_360_sumi.png`
- `prelogged_360_washi.png`
- `prelogged_720_sumi.png`
- `prelogged_720_washi.png`
- `quantity_360_sumi.png`
- `queued_failed_360_sumi.png`
- `queued_failed_360_washi.png`
- `quick_add_legumes_360_sumi.png`
- `quick_add_legumes_360_washi.png`
- `quick_add_legumes_720_washi.png`
- `settings_ai_360_sumi.png`
- `settings_ai_360_washi.png`
- `settings_ai_custom_360_washi.png`
- `settings_ai_summary_360_washi.png`
- `settings_supplements_360_sumi.png`
- `settings_supplements_360_washi.png`
- `settings_supplements_720_sumi.png`
- `settings_supplements_720_washi.png`
- `sitting_sheet_360_sumi.png`
- `sitting_sheet_360_washi.png`
- `sitting_sheet_720_sumi.png`
- `sitting_sheet_720_washi.png`
- `sitting_time_360_sumi.png`
- `sitting_time_360_washi.png`
- `sitting_time_720_sumi.png`
- `sitting_time_720_washi.png`
- `timeline_hours_360_sumi.png`
- `timeline_hours_360_washi.png`
- `timeline_select_360_sumi.png`
- `timeline_select_360_washi.png`
- `toast_360_sumi.png`
- `toast_sheet_360_washi.png`
- `toast_sheet_720_washi.png`
- `toast_undo_360_washi.png`
- `transfer_item_360_sumi.png`
- `transfer_item_360_washi.png`
- `transfer_item_720_sumi.png`
- `transfer_item_720_washi.png`
- `transfer_meal_360_sumi.png`
- `transfer_meal_360_washi.png`
- `transfer_meal_720_sumi.png`
- `transfer_meal_720_washi.png`
- `weigh_360_washi.png`
- `weigh_720_sumi.png`
- `weighed_360_washi.png`
- `weighed_720_sumi.png`
