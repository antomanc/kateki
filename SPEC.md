# Kateki — Technical & Product Specification (v0.2)

**Package:** `dev.antomanc.kateki` (debug suffix `.debug`)
**License:** GPL-3.0 with a linking exception for Google Play services, ML Kit and AndroidX (`LICENSE-EXCEPTION.md`). Open source, BYOK, local-first.
**Philosophy:** Calm, on-device Android nutrition notebook (sibling to *Ameki* and *Tameki*). Sub-3-second meal logging, zero accounts, zero paywalls, zero bloat.

Name: 糧記 — *kate* (nourishment, fuel) + *ki* (record, diary).

---

## 1. Platform & Technical Baseline

- **Stack:** Kotlin, Jetpack Compose, Coroutines/Flow, Room (SQLite), Ktor Client, CameraX, ML Kit Barcode Scanning, Health Connect (Android 14+ system API).
- **SDK:** `minSdk = 34` (Android 14+), `compileSdk = 37`, `targetSdk = 37` (same toolchain as Ameki and Tameki: AGP 9.x, Kotlin 2.x).
- **Localization:** six locales with the same keys: English (`values/`, default), Italian (`values-it`), Spanish (`values-es`), French (`values-fr`), German (`values-de`) and Brazilian Portuguese (`values-pt-rBR`). Zero hardcoded UI strings; `scripts/check_strings.py` checks the keys and format arguments agree. AI responses follow the language of user input.
- **UI packages and state:** `ui/app/` (the shell: tabs, `AppOverlay`), `ui/diary/`, `ui/trend/`, `ui/settings/`, `ui/plan/` (plan sheet, onboarding), `ui/camera/`, `ui/shared/` (`AppMessage`, `Toast`, `ToastHost`, form fields), `ui/components/` (§2.3). What can be in one of several states is a sealed type with one value at a time: `MealState` for a meal's lifecycle, `DayOverlay` (nothing, the camera with its `BarcodeScanState`, or one meal's sheet with at most one `MealPanel`), `ComposerState`, `AppOverlay`, `CameraState`, `OnboardingState`, `BackupState`, `SupplementEditorState`, `FoodMemoryEditState`.
- **Responsive Layout (Foldable-aware):** Built with `WindowSizeClass`:
  - Compact (`360dp` narrow cover screen, single-hand use): single vertical column, all primary interactions reachable in the lower half.
  - Expanded (`720dp+` unfolded inner display): 2-pane split: `40%` left sticky summary + `Abituali`, `60%` right meal timeline + input dock (§2.4).
- **Private Media Storage:** Meal photos are resized (max `1024px` long edge) and compressed to WebP (~80–120 KB) in `context.filesDir/meal_photos/`. Never written to MediaStore/Gallery.
- **Voice Input:** Native Android `SpeechRecognizer` streaming live text into the input pill (provider-agnostic, zero extra cost). `MealInput` retains an optional `audioUri: String?` field for future native-audio providers.

---

## 2. Visual & Interaction Design System ("Sumi & Washi")

The visual reference is `DESIGN.md` (tokens, rules, components) and the interactive prototype `prototype/ui-mockup.html`. This section is the implementation contract for `ThemeTokens.kt`; where the two disagree, update both. Ink on paper in light (Washi), warm off-white on charcoal in dark (Sumi). No cards, no rings, no pure black.

### 2.1 Color Tokens (`ThemeTokens.kt`)

| Token | Washi (light, default) | Sumi (dark) | Use |
| --- | --- | --- | --- |
| `canvas` | `#F6F3EC` | `#141311` | screen ground |
| `field` | `#EFECE4` | `#1E1C19` | input dock, inline text fields |
| `sheet` | `#FFFFFF` | `#1E1C19` | bottom sheets, suggestion chips |
| `ink` | `#1C1B18` | `#EFECE6` | primary text, numerals, bar segments, send button |
| `inkSecondary` | `#6E695F` | `#9C968B` | meta, units, badges, placeholders (≥ 4.5:1 on canvas and sheet) |
| `hairline` | `rgba(28,27,24,0.09)` | `rgba(239,236,230,0.09)` | list dividers, pane divider |
| `rule` | `rgba(28,27,24,0.15)` | `rgba(239,236,230,0.17)` | outlines of switch, badges, dock, + buttons |
| `track` | `rgba(28,27,24,0.10)` | `rgba(239,236,230,0.12)` | empty part of the ink bar and macro underlines |
| `fill` | `#E8E2D5` | `#2C2925` | active switch segment, selected gram chip |
| `accent` | `#A4452C` | `#D9876C` | selection only: highlighted bar segment, ruler marker, the value being edited, single-choice check, saved star; also toast undo and the listening mic |
| `protein` | `#3F5C7E` (indigo) | `#93A9C4` | macro letter + 2 dp underline |
| `carbs` | `#8C6A1F` (ochre) | `#C9AC6A` | macro letter + 2 dp underline |
| `fat` | `#9C4A34` (rust) | `#CF8A72` | macro letter + 2 dp underline |
| `error` | `#9C3A2A` | `#E59A86` | swipe-to-delete background tint, error text |

Macro colours tint letters and 2 dp lines only, never areas. The accent marks exactly one thing at a time.

### 2.2 Typography

- **Newsreader** (serif, bundled `.ttf`): Light 300 for the remaining-kcal numeral (`80.sp` compact, `64.sp` expanded) and the sheet total (`40.sp`); Regular 400 for meal titles (`17.sp`) and row kcal (`19.sp`); Italic 400 for page and section names `Oggi` / `Diario` (`26.sp`) and `Abituali` (`20.sp`).
- **Inter** (bundled): all UI text: questions, inputs (`16.sp`), ingredient names (`14.5.sp`), buttons, toasts.
- **JetBrains Mono** (bundled): micro-labels: meal meta line (`07:45 · 15 P · 42 C · 8 F`), date, `948 / 2.300 kcal`, macro values, source and state badges (`9.5.sp`, uppercase), gram chips, ruler labels.
- **Mandatory:** `fontFeatureSettings = "tnum"` on every text that shows a number, so digits never jitter while animating. Numbers use the locale's grouping (`1.352` in Italian, `1,352` in English).

### 2.3 Motion, Haptics & Custom Primitives (`ui/components/`)

No default Material 3 chrome (`TopAppBar`, `FloatingActionButton`, `ElevatedCard`, `OutlinedTextField`, `Slider`); Material 3 supplies only theming plumbing and behaviour. The one exception is navigation: `NavigationBar` and `NavigationRail` are used, restyled in Washi and Sumi (§2.4). Motion is critically damped everywhere: `spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 450f)`, no overshoot, no bounce. Tweens, where a spring does not fit, use `CubicBezierEasing(0.22f, 1f, 0.36f, 1f)`.

1. `PressScale`: `clickable(indication = null)` with a scale-down to `0.97f` on the no-bounce spring and a light haptic (`HapticFeedbackType.TextHandleMove`).
2. `OdometerNumber`: per-digit vertical roll on the no-bounce spring, tabular figures, locale grouping.
3. `InkProgressBar`: `3.5.dp` tall segmented bar, one ink segment per meal, `3.dp` gaps, visible `track`; when a meal is selected its segment turns `accent` and the others drop to 30 % alpha.
4. `MacroRow`: three equal columns (`weight(1f)`, fixed gap), `P 31/140` in mono, each with a `2.dp` underline in its earth tone; the row spans exactly the ink bar's width.
5. `GramRuler`: `Canvas` horizontal ruler replacing `Slider`; ticks every 1 g, labels every 10 g, snaps to 10 g steps on release (1 g precision with the arrow keys), haptic tick per 10 g step, inertial fling; recomputes item, meal and day totals on every frame.
6. `InputDock`: floating `field`-coloured pill over a soft vertical scrim (`canvas` → transparent), moved 1:1 with the keyboard by `imePadding()`; text input, mic (simulated dictation in M0), camera (placeholder sheet in M0), and a send button that grows in on the no-bounce spring when there is text.

### 2.4 Layout

- **Navigation:** three tabs, `Diario` (home), `Andamento` and `Impostazioni`. Below the medium width class (`< 600dp`) a Material 3 `NavigationBar` sits at the bottom; from `600dp` up a `NavigationRail` (`104.dp`, wide enough for the longest label) sits at the left. Both are restyled: `canvas` background, a hairline instead of elevation, a `fill` pill as the indicator, `ink` for the selected tab and `inkSecondary` for the others, labels in the mono label face. The bar steps aside while the keyboard is up, so the dock rides the keyboard. The `InputDock` appears only on `Diario`.
- **Compact (`< 600dp`, 360dp cover screen):** header (italic `Oggi`, date, prev/next), frameless hero (numeral with `kcal rimaste` on its baseline, `948 / 2.300 kcal` right-aligned above the bar, `InkProgressBar`, `MacroRow`), meal list, `InputDock`. `22.dp` side gutters; the bar, the macro row and the meal kcal column share the same right edge. All four demo meals are visible above the dock.
- **Expanded (`≥ 600dp`, 720dp inner screen):** next to the rail, a 45 % left pane (header, hero, quiet `Abituali` list with hairlines and round `+` buttons, no subtitle) and 55 % right pane (`Diario · N pasti`, meal list, `InputDock`), separated by one vertical hairline. Sheets open over the right pane.
- **Meal row:** no container; grid `text | 36.dp photo | 46.dp kcal`; photo is a `6.dp`-radius square, top-aligned with the title; a meal whose macros all round to zero shows only its time; a clarification is one line with a light segmented switch.

---

## 3. Screens & Flows

### 3.1 Main Day Screen

- **Minimal Header:** day selector (`Today` / `Oggi` + prev/next arrows and horizontal swipe across days, never past today; tapping the title jumps back to today). With the training split on, a small mono `Allenamento` / `Riposo` label flips the viewed day in one tap (a per-day pick in `day_kinds`). Tapping `/ 2.300 kcal` under the hero opens the plan sheet (§3.4); on a check-in day the check-in card sits under the hero.
- **Calorie & Macro Hero:** frameless remaining-kcal numeral (`OdometerNumber`, Newsreader Light `80.sp`) with `kcal rimaste` on its baseline, `consumed / target kcal` right-aligned, `InkProgressBar`, `MacroRow` (§2.3).
- **Macro closer:** on today, tapping the macros opens a sheet that ranks the user's usuals, learned foods and staples from `nutrition_core.db` against what is left of the chosen macro (`MacroCloser`, 0 tokens) and logs one in a tap. Everything offered passes the diet filter: a usual or learned food whose diet class the nutrition core does not know is left out. Nothing marks the macros as tappable at rest, so once meals are logged on 3 of the previous 7 days, today's hero shows a one-line tip under them until the closer is first opened or the tip is dismissed (`knowsMacroCloser`; not in backups, so a restore may show it once more).
- **Programma pasto (meal planner):** on today only, a quiet ruled pill under the macros (`Programma pasto`, or `Bozza pasto · 550 kcal` once a draft exists) opens a sheet that plans a meal before it is eaten; the macro closer links to it too, and the dock is unchanged. The target is `Libero` (no number), `Resto` (what is left of today, kcal and macros) or `Target` (kcal plus optional P/C/F; a macro left empty follows the day's proportions as a suggestion); it opens on `Resto` when what is left is at most 45 % of the day's kcal, otherwise `Libero`. A turn carries words (typed or dictated), an optional photo (a fridge, a pack: context for that turn only, deleted once sent, never the logged meal's photo) and any number of scanned barcodes (Open Food Facts, the cache, or a label read into `off_cache`; unlocked, so the planner chooses how much of the pack goes in). The answer is a grounded plan with a one or two line note, what the day keeps after it, the nutrients line, and ingredient rows with the `GramRuler` (a settled ruler pins the item), a lock, and swipe-to-delete (the name joins the exclusions, pinned or not; undo restores both). A new target never calls the AI: the plan says it was made for the old target until `Ricalcola`. Refinements remember the session's earlier requests. `Registra nel diario` logs the plan as a `READY` meal today at the current time, drops the draft and closes the sheet, undoable from the toast; the star keeps it among the usuals and leaves the sheet open; `Ricomincia` (shown once the draft holds something) starts over. Nothing in the planner teaches `user_food_memory`: its grams are a plan, not a correction.
- **Meal Timeline:** Chronological list of uncontained rows separated by hairlines (§2.4):
  - Meal title, optional `36.dp` WebP photo, right-aligned kcal; mono meta line with time and `P · C · F` (zero macros hidden). Tapping a row selects it and highlights its bar segment.
  - **Optimistic UI:** Submitting immediately inserts a `PENDING` row (title in `inkSecondary`, `stimo…`, shimmering kcal placeholder) on the no-bounce spring. Without a network (or with the user's own server down) the meal becomes `QUEUED` (`in attesa di rete`) and a WorkManager job with a network constraint estimates every queued meal when the connection is back; a process killed mid-estimate puts its meals back in the queue at the next start. A provider that is reached but does not answer within 240 s per call is not a network problem: the meal ends in `ERROR` (`troppo lenta`), because queueing would pay for the same slow call again at every reconnection. A connection that cannot be opened at all stays offline. The queue gives each meal 8 minutes of its worker's 10, ending in `ERROR` beyond them, and a worker stopped mid-estimate puts the meal back in the queue. Tapping a queued or failed meal retries it now.
  - **Copy yesterday:** an empty day whose previous day has ready meals offers to copy them, undoable from the toast.
  - **Non-blocking Clarification Chip:** If triggered by the deterministic gate, a single inline line renders under the meal: the question plus a light segmented switch (e.g., `Bevanda di soia o avena? [✓ Soia] [Avena −5P]`). Tapping applies precomputed deltas in 0 ms and 0 tokens, animates the odometer, and dismisses the chip.

### 3.2 Meal Detail Bottom Sheet (Tap Meal Card)

- Itemized ingredient list (editable only through the ruler, swipe-to-delete and the Refine field: there is no manual food search) showing name, weight (`grams`), `weight_state` badge (`RAW`/`COOKED`), source badge (`Preset`/`CREA`/`USDA`/`OFF`/`Est`), and kcal.
- **Nutrients:** under the total, one mono line with fibre, sugars, saturated fat and salt (sodium × 2.5); tapping it unfolds every nutrient the meal's foods report, grouped (carbs, fats, minerals, vitamins, other), and, when AI estimates are part of the meal, the share of its kcal the tables cover. A meal with no reported nutrient shows no line.
- Tap any ingredient → inline `GramRuler` adjusts grams with instant deterministic macro recalculation in Kotlin.
- Swipe-to-delete any ingredient (primary UX for removing estimated cooking oil/butter).
- Quick actions: **Save as Preset** (1 tap), **Repeat** (the same meal again today, now), **Portions** and an icon-only **Delete**, all undoable from the toast, plus the **Conversational Refine** input (e.g., *"it was chicken breast, not thigh"*).
- **Portions (batch cooking):** the meal was the whole pot or tray. Split it by equal servings (2–20) or by weighing the batch and your portion; the meal becomes your portion (items scaled to whole grams) and that portion is saved as a usual for the next days.

### 3.3 Unified Camera & Barcode Sheet

- Single CameraX sheet running live ML Kit barcode detection alongside photo capture.
- Barcode detected → immediate Open Food Facts lookup (0 LLM tokens, editable serving size).
- Photo captured → attaches compressed WebP to `InputDock` so user can either hit Send immediately or add a 3–5 word note/voice dictation (*"deep bowl, 1 tbsp olive oil"*).
- Barcode unknown to Open Food Facts → the sheet offers to photograph its nutrition label: one multimodal call reads it, the product is kept in `off_cache` so the next scan resolves offline, and it is logged at its serving.
- **Gallery:** a quiet icon left of the shutter (a matching space on the right keeps the shutter centred) opens the system photo picker. The picture is copied into `filesDir/meal_photos/` as the same WebP (upright, long edge ≤ 1024 px) and goes where the shutter's photo would, the label included. A picture that cannot be read shows the photo-failed toast.
- **Share to Kateki:** `MainActivity` accepts `ACTION_SEND` of `image/*` and `text/plain` (`ShareLaunch`). The shared picture is copied in the same way, the words (trimmed, at most 500 characters) join what is typed, and the `Diario` tab opens on today with nothing on top and the dock focused, so the user can add a note and send. A shared picture replaces an unsent one.

### 3.4 Plan and Andamento (Trend Tab)

**The plan** is one place for the calorie goal; every number is derived from it: goal → kcal → macros → each day's split.

- **Mode:** `Guidato` (collaborative: the weekly check-in proposes, the user applies) or `Manuale` (the user writes kcal and protein; fat follows the style until typed, carbs take the rest).
- **Body profile** (optional, asked in onboarding): sex (`Uomo` / `Donna` / `Preferisco non dirlo`, the last using the average Mifflin constant −78), year of birth, height, activity (`Sedentaria` 1.2, `Leggera` 1.375, `Moderata` 1.55, `Alta` 1.725, a weekly average). Mifflin-St Jeor × activity gives the starting expenditure, and the preliminary adaptive estimate blends with it.
- **Goal:** `Perdere` / `Mantenere` / `Aumentare` at 0.25, 0.5 or 0.75 % of body weight a week (shown in kg and with a projected date), with an optional target weight; reaching it makes the next check-in propose maintenance.
- **Macros:** protein 1.6–2.2 g per kg of trend weight; fat by style (`Bilanciato` 30 %, `Meno carboidrati` 40 %, `Meno grassi` 20 % of kcal), at least 0.6 g/kg; carbs by difference.
- **Training split:** training days get +10, +15 or +20 % (mostly carbs) and rest days less, so the week's total stays the plan's. Any day flips from the diary header.
- **Safety:** kcal never under resting energy nor 1,200; loss at most 1 %/week; gain above 0.5 %/week and a target under BMI 18.5 show a quiet line (they warn, they do not block).
- **Versions:** each change is a budget effective from today (`plan_budgets`), so past days keep the targets they had.
- **Weekly check-in** (guided mode): on the chosen weekday (default Monday) one card in `Diario` (today) and at the top of `Andamento` proposes the average day from the adaptive expenditure, at most ±250 kcal from the current one. `Applica` saves it as a new version; `Tieni così` (or `OK` when nothing changes) closes it. It waits until answered. Before the estimate is ready the plan summary says what it still needs (*"Check-in lunedì: servono ancora 2 pesate e 3 giorni registrati"*).
- **Onboarding:** three skippable steps (weight and body, goal, diet) and a result (*"2.050 kcal · P 135 · 72 kg verso il 29 gen"*), then `Scegli il modello AI` or `Inizia subito`. Without a body the plan starts manual at 2,000 kcal.
- **Plan sheet:** opened from the hero's target or the plan summary in `Andamento`; holds mode, goal, macros, body (with the expenditure line), training split and check-in day.

**Andamento** shows, top to bottom:

- **Plan summary:** today's kcal and kind of day, the goal and its projected date, the next check-in; tapping it opens the plan sheet. The check-in card follows when due.
- **Weigh-in:** a `0.1 kg` ruler starting at the last weight and a `Registra peso` button (`Aggiorna peso` with *"Oggi: 74,8 kg"* once today is logged); the weigh-in always lands on today. Header shows the `Peso di tendenza` (EWMA, 6-day half-life), the weekly rate and the last scale reading.
- **Weight curve:** the EWMA line over the raw weigh-ins (dots). A readout above it shows one day's scale and trend weight: the latest by default, or the day picked by tapping or sliding sideways on the chart (a haptic tick per day; the pick stays after lifting, and vertical drags still scroll).
- **Consumo stimato:** expenditure solved from the trend's slope against logged intake (Huber-weighted), with a confidence label (`Stima iniziale` / `Calibrato`) and a `?` that explains it. Only complete days count: today's unfinished intake and days under 40 % of that day's target or 500 kcal are left out. Before there is one, the profile's estimate shows instead.
- **Last 7 days:** average kcal and macros, adherence as `91% del piano` (against each day's own target), and one bar per day with a dashed line at its target, ending yesterday.
- **Nutrienti:** the same complete days as *Last 7 days*, each nutrient's daily average from the food plus the supplements taken on those days (`NutrientPanel`, `core:model`), against the references in `NutrientReferences`: EFSA's dietary reference values for adults (PRI, else AI) by the profile's sex and age, the higher of the two without a sex, more zinc for vegan and vegetarian diets; saturated fat under WHO's 10 % of the energy eaten, total sugars under the EU reference intake of 90 g (WHO's limit is for free sugars, which the tables do not report), sodium under 2 g, caffeine under 400 mg. EFSA's upper levels (some on supplements only: magnesium, folic acid; copper's from its 0.07 mg/kg safe intake at the trend weight) show as a quiet note. Folic acid from a supplement counts 1.7 times toward folate (DFE) and as itself against the upper level. Vitamin A (EFSA counts retinol equivalents, the tables retinol activity equivalents), niacin, EPA, DHA, mono- and polyunsaturated fat, cholesterol and alcohol have no reference and show as plain amounts. A nutrient whose foods carry under 70 % of the week's kcal reads *"dati insufficienti (N%)"* unless a supplement adds it. The section lists at most five to look at (over an upper level, then over a limit, then under two thirds of a target, furthest first), or *"Tutto nel range questa settimana"* (or, when the tables cover too little to rate anything, a line that says so), then `Tutti i nutrienti`, a sheet with every nutrient by group and the sources. Under three complete days it only says how many are missing.
- **Copia per il tuo coach AI:** the tab's last row copies the last 14 days as Markdown (`CoachSummary`, `core:model`) for pasting into any AI assistant: the person (sex, age, height, activity, diet and its notes, goal), the trend weight and expenditure, one table row per day (kcal and macros against that day's targets, training or rest, weigh-in), the last seven days' averages and the nutrients to watch, the active supplements, and each day's ready meals with their time and kcal. English, so every model reads it the same way; meal titles stay as written. Nothing leaves the phone until the person pastes it; Android confirms the copy, and the clip is marked sensitive so the confirmation hides its health data. The trend and nutrients are computed for the date of the tap. Free text (titles, notes, supplement names) becomes one escaped line of bounded length, an upper-level warning shows the level and what it counts (supplements alone for some), and past 100 meals the oldest meal lines are left out while every daily row stays. Issue #2's sync, MCP server and AppFunctions are not built.
- Coming back to the tab re-reads the clock (the window follows midnight) and syncs Health Connect weights.

### 3.5 Settings Tab

- **BYOK Provider Config:** once a provider is set up it shows as one row (provider and model) that expands on tap. Gemini, Anthropic, OpenAI, OpenRouter, and **Custom OpenAI-compatible Endpoint** (custom `baseUrl`, `model`, optional `apiKey` — supports self-hosted bridges/local servers).
- **Secrets:** API keys stored exclusively via Android Keystore-backed encryption.
- **Health Connect:** two switches. *Meals* writes each ready meal as one `NutritionRecord` (write-only): kcal, macros, and every nutrient the record has a field for when items reporting it carry at least 70 % of the meal's kcal (a partial sum would read as low). Meals that gain nutrients from the backfill are written again. *Weight* reads and writes `WeightRecord`: it reads the last 90 days of weigh-ins written by other apps and scales (each time the app comes to the foreground and when `Andamento` opens: Health Connect refuses reads from the background), skips the records Kateki wrote, and on a day with two weigh-ins keeps the later one; weigh-ins logged in Kateki are written with client record id `weight-<date>`. A revoked permission turns its switch off; a refusal while the permissions are still granted only skips that sync.
- **Supplements:** under the diet profile. Each has a name, nutrient amounts per day taken and the weekdays (none means every day); it counts in the nutrient panel from the day it was added. A new dose or schedule starts today and ends the old one yesterday, and removing one stops it from today, so past weeks keep what was taken; ended ones are dropped once the panel's week no longer sees them. They live in DataStore (JSON) and in the backup, never in meals or Health Connect.
- **Learned portions:** after the usuals, and only when there are any, the `user_food_memory` rows (most corrected first): name, typical grams and the raw or cooked state. Each can be set by hand (1–3000 g; it then counts as at least one correction, so it reaches the prompt) or forgotten, undoable from the toast with its counts intact.
- **Theme:** `System` / `Washi` (light) / `Sumi` (dark).
- **Backup:** export the whole notebook as one zip through the system file picker, and restore it (replacing everything, after an inline confirmation). Format in §4.3.
- **Diet profile:** `diet_profile` (`OMNIVORE | VEGETARIAN | VEGAN | PESCATARIAN`; default `VEGAN` in Milestone 0, whose mock data is plant-based) as a light radio selector, plus optional `diet_notes`, one line of free text (e.g. *"latte di soia senza zuccheri, yogurt di soia, olio EVO"*). First launch offers the same choice as an onboarding step (§3.4). Both values live in DataStore preferences and feed `MealEstimationEngine` (§5.3).

### 3.6 Home Screen Widget & Shortcuts

- **Widget (Glance):** 4×2 by default, resizable down to one row. The hero line (remaining kcal in Newsreader with its unit on the baseline, drawn as tinted masks because widgets cannot load app fonts), the ink bar with one segment per meal, the macro row, and a field-coloured pill with write, dictate (from 290dp wide) and camera. Anywhere else opens the day. It follows the app's theme (`System` uses the launcher's day/night), updates on every change while the app runs, and a worker turns it to the new day at midnight. Android 15+ pickers get a generated preview.
- **Launcher shortcuts:** write, dictate, camera (dynamic, so they always target the installed package). Shortcuts and the widget's pill open the `Diario` tab on today with nothing on top, then the dock focuses the field, starts dictation or opens the camera sheet.

---

## 4. Data Architecture

### 4.1 Room Database (`kateki.db`)

All v0.1 and v0.2 tables are defined from Day 1 to avoid disruptive schema churn:

- `meals`: `id`, `timestamp_ms`, `date_key` (`YYYY-MM-DD`), `title`, `photo_uri`, `raw_input`, `status` (`PENDING | QUEUED | READY | ERROR`), `error_message`, `clarification_json`, `clarification_resolved`.
- `meal_items`: `id`, `meal_id` (FK cascade), `position` (display order), `name`, `food_db_id` (nullable), `grams`, `weight_state` (`RAW | COOKED | AS_SERVED`), `kcal_per_100g`, `protein_per_100g`, `carbs_per_100g`, `fat_per_100g`, `is_added_fat`, `source` (`PRESET | CREA | USDA | CURATED | OFF | AI_ESTIMATE`), `nutrients_per_100g` (version 4: JSON of nutrient key to amount; a missing key is unknown, never zero; null only on rows from before version 4, which the backfill fills at the next start from `food_db_id`, restated for the item's weight state). Preset items, `user_food_memory` values and clarification options carry the same `nutrients` field.
- `food_presets`: `id`, `alias`, `items_json`, `usage_count`, `last_used_ms`, `photo_uri`. The usuals list is ordered by `usage_count`, then `last_used_ms`.
- `user_food_memory`: `id`, `canonical_key`, `preferred_name`, `typical_grams`, `weight_state`, `food_db_id`, `macros_per_100g_json`, `correction_count`, `updated_ms`.
- `weight_logs`: `date_key` (PK), `weight_kg`, `timestamp_ms` (one weigh-in per day; the later one wins).
- `plan_budgets` (version 3): `effective_from` (PK, `YYYY-MM-DD`; `2000-01-01` for the first), `kcal`, `protein_g`, `carbs_g`, `fat_g` (the average day), `training_enabled`, `training_days` (ISO numbers, `1,3,5`), `training_bonus_pct`, `origin` (`SETUP | MANUAL | CHECK_IN`). A day uses the latest version on or before it.
- `day_kinds` (version 3): `date_key` (PK), `kind` (`TRAINING | REST`); a day flipped against the split's schedule.
- `off_cache` (version 2): Open Food Facts products by `barcode`, kept 30 days, so a product scanned before resolves offline. Version 4 keeps the label's nutrients as JSON (`nutrients_per_100g`) instead of the fibre column. A product read from its own label has the category `Label` and is kept when Open Food Facts does not know the code.
- `health_pending` (version 5): `kind` (`MEAL | WEIGHT`), `key` (meal id or ISO date). A Health Connect write or delete refused while the service was unavailable; replayed against the current local state each time the app comes to the foreground, and cleared when the switch is turned off or the permission is gone.

Room 3 runs on the bundled SQLite driver (the same SQLite, with FTS5, on every device); the exported schema lives in `core/data/schemas/`. Settings (theme, diet profile and notes, the plan's mode, body profile, goal, macro choices and check-in day, the Health Connect switches) live in DataStore preferences. The meal planner's draft (§3.1: target, scanned products, exclusions, the session's requests, the plan and the target it was made for) is JSON in its own preferences file (`meal_plan_draft.preferences_pb`, `MealPlanDraftRepository`), outside Room and its schema versions; it belongs to one date and is ignored once the date rolls over. Version 3 replaced `daily_targets`: the migration turns the old targets (from the preferences) into the first budget, an old training set into the bonus with the same weekly total, an old weight goal into a guided plan, and each old override into a day kind.

### 4.2 Read-Only Nutrition Core (`assets/nutrition_core.db`)

- Generated reproducibly via `uv run scripts/build_nutrition_db.py` (never manually edited binary). USDA inputs are pinned by SHA-256 (Foundation Foods 2026-04-30, SR Legacy 2018-04), so a rebuild is byte-identical; foods without energy and macros, baby food, restaurant and branded subsets are skipped.
- Combines **CREA** (official Italian food composition tables) and **USDA Foundation / SR Legacy** into an FTS5-indexed SQLite DB (~2–4 MB).
- CREA is thin on modern plant-based staples, so the script also merges `scripts/data/plant_based_staples.json`, a small curated file (values from USDA or verified labels, source cited per row, `source = CURATED`). It covers at least: tofu (plain, smoked, silken), tempeh, seitan, textured soy protein, plain soy yogurt, plant drinks (soy, oat, almond; unsweetened and sweetened), nutritional yeast, pea and soy protein powder, hummus, peanut and almond butter, vegan pesto, dried vs cooked legumes (chickpeas, lentils, beans) with an explicit `yield_factor` on each pair, red lentil and chickpea pasta (dry), a mozzarella-style plant cheese and a pea-protein burger.
- USDA rows carry no Italian name, so `scripts/data/usda_italian_names.json` adds one to the common foods (values stay USDA's). The CREA table is an optional input (`--crea file.csv`, format in the script's docstring) and is not merged yet.
- `yield_factor` is cooked grams per raw gram, derived from the energy of a raw/cooked pair (cooking moves water, not energy), and set on both rows of the pair.
- Schema (version 2): `foods(id, name_en, name_it, category, weight_state, kcal_100g, protein_100g, carbs_100g, fat_100g, yield_factor, diet_class, source)` + `foods_fts` virtual table (unicode61 tokenizer, diacritics removed) + `nutrients(code, key, unit)` + `food_nutrients(food, nutrient, amount)`, one row per value the source reports (a missing row is unknown).
- **Nutrients:** 34, the ones USDA reports for most common foods (over 85 % of the rows with an Italian name): fibre, sugars; saturated, mono- and polyunsaturated fat, ALA, EPA, DHA, cholesterol; sodium, potassium, calcium, iron, magnesium, phosphorus, zinc, copper, manganese, selenium; vitamins A (RAE), C, D, E, K, B1, B2, B3, B5, B6, folate (DFE), B12, choline; caffeine, alcohol. Trans fats and iodine are left out (too few values). Keys and units match `Nutrient` in `core:model`. Curated rows with a branded label take the label's nutrients; plain plant drinks, soy yogurt and nutritional yeast are the unfortified products (no B12 or vitamin D), each with a `_fortified` row. Open Food Facts labels add theirs (grams converted to each unit; sodium from salt when missing). AI estimates carry none, and prompts never see nutrients. `diet_class` is the narrowest profile that allows the food: `PLANT` (all profiles), `VEGETARIAN` (dairy, eggs, honey), `PESCATARIAN` (fish and seafood), `OMNIVORE` (meat). The script assigns it from the source category and the curated file.

### 4.3 Backup (`kateki-backup-<date>.zip`)

- `kateki-backup.json` (`format = "kateki-backup"`, `version = 5`): app version, export time, settings (with the plan and the supplements), meals with their items (and their nutrients) and what was typed, presets, learned portions, plan budgets, day kinds and the weight log. Versions 1 to 4 still restore, converted as the Room migration does; items from versions 1 to 3 carry no nutrients until the backfill, which runs right after the restore, and a backup before version 5 leaves the phone's supplements as they are. A backup with a supplement this version cannot read is refused before anything changes. Photos sit in `photos/` and the JSON refers to them by that path.
- Never in a backup: API keys and the Health Connect switches (they need this device's permission), and the meal planner's draft (it belongs to today on this device).
- Restore refuses foreign files and newer versions, ignores zip entries that would leave `photos/`, and replaces meals, presets, memories and settings in one transaction. Meals that were `PENDING` or `QUEUED` come back as `ERROR`, ready to retry.

---

## 5. Meal Estimation Engine (Read, Look Up, Match: Two Calls)

All AI logic lives in `:core:ai` behind a single interface:

```kotlin
interface MealEstimationEngine {
    suspend fun estimate(input: MealInput): Result<MealEstimate>
    suspend fun refine(current: MealEstimate, instruction: String): Result<MealEstimate>
}
```

### 5.1 Execution Flow

1. **Fast-Path (0 LLM calls):**
   - Barcode present → query Open Food Facts API → validate via Atwater check → return immediately.
   - Exact preset alias match → load from `food_presets` → return immediately.
2. **Call 1 — Read the meal** (multimodal, JSON schema, no tools):
   - Input: compressed WebP photo (optional) + text/transcribed voice + top 15 `user_food_memory` entries (with refs) and the diet profile in the system prompt.
   - The model lists every food as an item (cooking fats, oils and sauces always separate, `is_added_fat = true`) with: display `name`, an English `search` query written the way USDA names foods ("rice white long-grain cooked"), `brand` when a packaged product is named, `ref` when it is one of this person's foods (or, when refining, a current item), `weight_state`, `portion_reasoning`, `grams`, its own `per_100g` estimate (the fallback), and at most one clarification.
3. **Lookup (Kotlin, 0 LLM calls):** every item without a ref that grounds is looked up in parallel: `nutrition_core.db` by its `search` query and by its name (diet-aware ranking, §5.3, up to 10 candidates: the query's best 6, up to 2 further rows of its 30-row pool in the item's state between 0.8× and 1.25× the model's own kcal estimate, so "chocolate milk" written for milk chocolate still offers the candy, and the name's best 2), this person's foods and saved-meal items by shared words, and Open Food Facts when the item names a brand. Each candidate is registered under the ref the model will see (`db:`, `mem:`, `preset:`, `off:`). Items and clarification options asking for the same food share one lookup.
4. **Call 2 — Match** (text only, JSON schema, low reasoning effort where the model accepts it): the model gets each item with its own estimate and its numbered candidates (with `convertible: true` when raw↔cooked conversion is available), and returns the 0-based `choice` index per item, or `-1` when no candidate is the same food. An out-of-bounds choice is dropped, and an unconvertible RAW↔COOKED mismatch with a large kcal gap falls back to the model's estimate. Text-only Call 1 also runs at low reasoning effort (photos keep full effort), and a text answer completely unrelated to a long input, or one with fewer than half as many items as the weights the text states (at least three), is retried once; the second answer replaces the first only when no worse, and a meal that still looks misread fails instead of being saved short. With nothing to match (all items tied to personal foods, or no candidates at all) Call 2 is skipped.
   - The model never sees tools, so every provider behaves the same; adapters that cannot enforce a JSON schema write it into the system prompt instead.
   - The JSON the two calls return, after grounding, becomes items like these:

```json
{
  "meal_title": "Pasta al pesto con parmigiano",
  "items": [
    {
      "raw_name": "Pasta di semola cotta",
      "food_db_id": "crea_001234",
      "source": "CREA",
      "weight_state": "COOKED",
      "portion_reasoning": "26cm flat plate ~60% full, ~2cm mound height",
      "estimated_grams": 190,
      "per_100g": { "kcal": 158, "p": 5.5, "c": 31.0, "f": 0.9 },
      "is_added_fat": false,
      "confidence": 0.86
    },
    {
      "raw_name": "Olio extravergine di oliva (condimento)",
      "food_db_id": "crea_009001",
      "source": "CREA",
      "weight_state": "AS_SERVED",
      "portion_reasoning": "Visible glossy coating on pasta",
      "estimated_grams": 10,
      "per_100g": { "kcal": 899, "p": 0.0, "c": 0.0, "f": 99.9 },
      "is_added_fat": true,
      "confidence": 0.55
    }
  ],
  "clarification": {
    "question": "Extra oil or pesto?",
    "max_kcal_swing": 150,
    "options": [
      { "label": "Light", "kcal_delta": -70, "p_delta": 0.0, "c_delta": 0.0, "f_delta": -7.8 },
      { "label": "Generous", "kcal_delta": 110, "p_delta": 1.0, "c_delta": 1.0, "f_delta": 11.5 }
    ]
  }
}
```

### 5.2 Deterministic Post-Processing & Guardrails (Kotlin)

- **`RAW` vs `COOKED` Rule:** Photos default to `COOKED`/`AS_SERVED`; text weights without cooking qualifiers (e.g., *"100g pasta"*, *"150g pollo"*) default to `RAW`. If matched DB item has opposite state and a valid `yield_factor`, Kotlin converts deterministically.
- **Atwater Validator:** For every item, compute `expectedKcal = 4 * P + 4 * C + 9 * F`. Reject corrupted OFF or AI entries where `P + C + F > 102g` per 100g; an AI estimate above that or above 950 kcal per 100 g on a portion over 100 g holds the whole portion's values and is scaled back to 100 g as soon as the answer is read, so lookup, matching and the raw/cooked guard all see per-100 g values; energy still above 950 becomes the macros' Atwater energy. A rejected item fails the estimate (the meal's `ERROR` state) rather than vanishing from the meal, and a clarification option with a rejected item is dropped (the whole clarification, if it is the current option); if `abs(kcal - expectedKcal) / max(kcal, 1) > 0.15` on an `AI_ESTIMATE` item, normalize kcal to `expectedKcal`. An `OFF` item is a printed label: its kcal stays when it lies between `0.85 × (4 P + 9 F)` (carbs may be polyols or sweeteners worth almost nothing) and `1.15 × (expectedKcal + 2 × fibre + 7 × alcohol)`; fibre and alcohol count only up to what 100 g leave beside the macros; outside that range, kilojoules typed as kilocalories (`kcal / 4.184` within 15 % of `expectedKcal`, and itself inside the range, so a second check changes nothing) are converted back, and anything else becomes `expectedKcal`.
- **Zero LLM Arithmetic:** Meal totals and daily totals are computed strictly in Kotlin (`grams / 100.0 * per_100g`).
- **Zero-Drift Rounding:** each meal's displayed total is `round(sum of its items)`; the day's consumed kcal (and each macro) is `meals.sumOf { it.totalKcalRounded }`, never the rounded sum of raw values, and `remaining = target - consumed`. What the list shows always adds up to the hero.
- **Anti-Spam Clarification Gate:** Discard `clarification` silently if all items originate from `PRESET`/`user_food_memory`, if `options.size !in 2..3`, or if it is too small to matter: keep it only when the spread between its options is at least 120 kcal **or** at least 5 g protein (a soy vs oat drink barely moves kcal but changes protein a lot). Options that fall outside the active `diet_profile` are dropped first.
- **Correction Learning Loop:** Every user edit via `GramRuler`, item deletion, or clarification tap updates `user_food_memory` asynchronously so personal portions converge over time: the first correction sets `typical_grams`, the next ones average in, and from the fourth on each weighs a quarter. A deletion counts as 0 g, and only once its undo window has closed.
- **Pantry:** a product logged from its barcode or label also becomes one of the person's foods (`user_food_memory`, no correction counted, at its pack portion; a food already learned stays as it is), so typing or photographing it later grounds to its label, offline, ahead of the generic table row: it is a candidate whenever its name shares a word with the item, among the 200 foods with the most corrections (then the most recent), and reaches the first prompt only among the top 15. The first correction replaces the pack portion. A product the diet profile rules out is logged but not kept, so the profile's own version still wins when the food is typed later.

### 5.3 Diet Profile

`diet_profile` and `diet_notes` (§3.5) shape estimation at three points:

- **Prompt prior (Call 1):** the system prompt states the profile and the notes. Ambiguous items resolve to the version the profile allows unless the user explicitly says otherwise. With `VEGAN`: *"caffè macchiato"* → soy drink, *"yogurt greco"* → Greek-style soy yogurt, *"pesto"* → vegan pesto without cheese, *"ragù"* or *"burger"* → soy, legumes or seitan, cooking fat → plant oil, never butter. `VEGETARIAN` and `PESCATARIAN` apply the same rule to meat (and, for vegetarians, fish).
- **FTS5 ranking:** candidates whose `diet_class` the profile allows are boosted; the others are demoted and flagged `diet_conflict: true`, not removed, so a food the user names explicitly still grounds.
- **Clarifications:** never ask what the profile already answers (no *"Butter or oil?"* for `VEGAN`). Ask what changes the macros instead: *"Soy or oat drink?"*, *"Olive oil? [0] [1 tbsp] [2 tbsp]"*.

The `:eval` golden set includes meals logged under `VEGAN`, and metrics are reported per profile.

### 5.4 Meal Planner Engine

`MealPlannerEngine.plan(MealPlanRequest): MealPlanProposal` (`AgentMealPlannerEngine`, behind `ConfiguredMealPlannerEngine` on the user's provider) reuses the estimate's lookup and matching, in up to three calls:

1. **Plan** (main model, multimodal, JSON schema, no tools): the system prompt holds the diet profile and notes, the top 15 `user_food_memory` entries and up to 10 usuals as ideas; the request holds the day (targets, consumed, remaining, today's ready meals with their macros), the target's numbers (required, plus suggested macros for a custom kcal), the scanned products and the current plan's items (registered under `scan:` and `item:` refs, so the model doses against their exact values and they ground with no lookup), the exclusions, the last 6 requests and this turn's words. The model answers items, grams and a short note; ingredients still to be cooked are dosed `RAW`.
2. **Match** (fast model): every other item is looked up and matched as in §5.1.
3. **Recalibrate** (fast model, low effort, only when the grounded totals miss a required number: kcal beyond 7 % or a macro beyond 6 g): moves only unpinned grams; kept only when it lands closer, and a failed call keeps the grounded plan.

Pinned items keep their exact grams and come back if the model drops them, unless excluded; items tied to a current one keep its id. Every item passes `AtwaterValidator`; totals are Kotlin's. The draft and its proposal never reach Room until `Registra nel diario`.

---

## 6. Evaluation Harness (`:eval` JVM Module)

- Dataset: `eval/golden_meals.json` containing 20–30 real weighed meals (photo path, text note, ground-truth grams/kcal/macros, expected raw/cooked state). Each meal carries its dietary profile, optional diet notes and language; expected items are matched by keyword against estimated item names. The file and `eval/photos/` stay out of Git (they are the user's meals); `eval/golden_meals.example.json` documents the format with illustrative, unweighed numbers. `scripts/eval_import.py` builds further sets in `eval/sets/` from NutriBench v2 (text), Nutrition5k (photos) and Kateki backups (the user's weighed meals); `--golden` takes several, and results are also reported per set. A fixed 30 % of each set is the holdout split (`--split`), `--repeat` measures run-to-run noise, and `eval/README.md` sets the rules for optimizing against the eval.
- CLI command: `./gradlew :eval:run --args="--provider=gemini --model=gemini-3.8-flash"`. The key comes from `KATEKI_API_KEY` or the provider's usual variable (`GEMINI_API_KEY`, `ANTHROPIC_API_KEY`, `OPENAI_API_KEY`, `OPENROUTER_API_KEY`). Meals run one at a time through `AgentMealEstimationEngine` with the committed `nutrition_core.db`, live Open Food Facts and no personal memory or presets. Results print as a table (overall and per profile) and land in `eval/build/eval-report.json` with every case's items.
- Metrics reported:
  - `MAE_kcal` and `MAPE_%`
  - `Grounding_Rate_%` (items resolved to `PRESET`/`CREA`/`USDA`/`CURATED`/`OFF`)
  - `RawCooked_Accuracy_%`
  - `Atwater_Violations`
  - `Latency_p50_ms` / `Latency_p95_ms` and estimated USD/meal (`--price-in`, `--price-out`, optional `--price-cached`, USD per million tokens; unknown when the provider does not report usage)
  - Also: macro MAE in grams, `Grams_MAPE_%` on matched items, failed meals, tokens per meal. Error metrics count only meals that were estimated.

---

## 7. Milestones & Scope Boundaries

- **Milestone 0 — UI/UX Prototype (Mocked Engine):** Sumi & Washi design system (§2), the six custom primitives, Main Day Screen, Meal Detail Bottom Sheet + `GramRuler`, `FakeMealEstimationEngine` (1.2s optimistic shimmer + clarification chip demo; mock meals and keyword table are realistic plant-based meals, with the `VEGAN` prior applied to ambiguous words), Settings sheet (theme, diet profile + notes, manual targets; BYOK and Health Connect shown as M2 placeholders), EN + IT strings, Roborazzi snapshots in Washi and Sumi at `360dp` and `720dp`, plus the meal sheet with `GramRuler` and the `PENDING` state. Gates: ktlint, detekt, unit tests, Roborazzi verify, `assembleDebug`. Installable APK to validate feel on real hardware before networking.
- **Milestone 1 — Local Data & Grounding Core:** Room DB, `scripts/build_nutrition_db.py` with `plant_based_staples.json`, `nutrition_core.db` FTS5 search with `diet_class` ranking, `user_food_memory` + presets, Atwater validator, deterministic calculator, unit tests.
- **Milestone 2 — BYOK Agent, Camera/Barcode & Health Connect:** Ktor `LlmClient` adapters (Gemini, Anthropic, OpenAI-compatible/custom endpoint), bounded 2-turn `MealEstimationEngine`, CameraX + ML Kit barcode + OFF client, native `SpeechRecognizer`, Health Connect write-only toggle, `:eval` harness.
- **v0.2 (in progress):** built: whole-notebook backup and restore, the offline estimation queue, repeat and batch portions, the home screen widget and launcher shortcuts, the three-tab navigation, day navigation and copy-yesterday, the weight log with the EWMA trend, adaptive TDEE, the plan (profile, goal, derived macros, training split, versioned budgets, weekly check-in, onboarding), Health Connect weight sync, the Open Food Facts cache, nutrients beyond the macros (data, backfill, meal sheet, Health Connect, the weekly nutrient panel with supplements), the coach export (Markdown of the last 14 days to the clipboard), nutrition-label scan for unknown barcodes into the local cache, the zero-token macro closer, gallery pick and Share to Kateki, the learned portions in settings, and the meal planner (`Programma pasto`, §3.1, §5.4). Every meal is estimated by the agent (no local estimator, no manual food search). Open GitHub issues track the rest.
