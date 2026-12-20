# Kateki — Technical & Product Specification (v0.2)

**Package:** `dev.antomanc.kateki` (debug suffix `.debug`)
**License:** GPL-3.0 with a linking exception for AndroidX and Kotlin libraries (`LICENSE-EXCEPTION.md`). Open source, BYOK, local-first, zero proprietary blobs.
**Philosophy:** Calm, on-device Android nutrition notebook (sibling to *Ameki* and *Tameki*). Sub-3-second meal logging, zero accounts, zero paywalls, zero bloat.

Name: 糧記 — *kate* (nourishment, fuel) + *ki* (record, diary).

---

## 1. Platform & Technical Baseline

- **Stack:** Kotlin, Jetpack Compose, Coroutines/Flow, Room (SQLite), Ktor Client, CameraX, ZXing Barcode Scanning (pure FOSS, on-device), Health Connect (Android 14+ system API).
- **SDK:** `minSdk = 34` (Android 14+), `compileSdk = 37`, `targetSdk = 37` (same toolchain as Ameki and Tameki: AGP 9.x, Kotlin 2.x).
- **Localization:** six locales with the same keys: English (`values/`, default), Italian (`values-it`), Spanish (`values-es`), French (`values-fr`), German (`values-de`) and Brazilian Portuguese (`values-pt-rBR`). Zero hardcoded UI strings; `scripts/check_strings.py` checks the keys and format arguments agree. AI responses follow the language of user input.
- **UI packages and state:** `ui/app/` (the shell: tabs, `AppOverlay`), `ui/diary/`, `ui/trend/`, `ui/settings/`, `ui/plan/` (plan sheet, phase setup, weekly check-in ritual, diet break, milestone, onboarding), `ui/camera/`, `ui/shared/` (`AppMessage`, `Toast`, `ToastHost`, form fields), `ui/components/` (§2.3). What can be in one of several states is a sealed type with one value at a time: `MealState` for a meal's lifecycle, `DayOverlay` (nothing, the camera with its `BarcodeScanState`, the unified Food Sheet with at most one `MealPanel`, the unified *What to eat* sheet switching between `MacroCloser` and `MealPlanner`, or `MealTransfer`), `ComposerState`, `AppOverlay`, `CameraState`, `OnboardingState`, `BackupState`, `SupplementEditorState`, `PhaseSetupState`, `CheckInRitualState`, `PhaseHeroState`.
- **Responsive Layout (Foldable-aware):** Built with `WindowSizeClass`:
  - Compact (`360dp` narrow cover screen, single-hand use): single vertical column, all primary interactions reachable in the lower half.
  - Expanded (`720dp+` unfolded inner display): 2-pane split: `40%` left sticky summary + `Abituali`, `60%` right meal timeline + input dock (§2.4).
- **Private Media Storage:** Meal photos are resized (max `1024px` long edge) and compressed to WebP (~80–120 KB) in `context.filesDir/meal_photos/`. Never written to MediaStore/Gallery.
- **Voice Input:** Native Android `SpeechRecognizer` streaming live text into the input pill (provider-agnostic, zero extra cost). `MealInput` retains an optional `audioUri: String?` field for future native-audio providers.

---

## 2. Visual & Interaction Design System ("Sumi & Washi")

The visual reference is `DESIGN.md` (tokens, rules, components) and the interactive prototype `prototype/ui-mockup.html`. This section is the implementation contract for `ThemeTokens.kt`; where the two disagree, update both. Ink on paper in light (Washi), warm off-white on charcoal in dark (Sumi). No cards, no rings, no pure black.

### 2.1 Color Tokens (`ThemeTokens.kt`)

| Token | Washi (light, default) | Sumi · Seiboku (dark) | Use |
| --- | --- | --- | --- |
| `canvas` | `#F6F3EC` | `#16191F` | screen ground |
| `field` | `#EFECE4` | `#262B35` | input dock, inline text fields |
| `sheet` | `#FFFFFF` | `#1F232B` | bottom sheets, suggestion chips |
| `ink` | `#1C1B18` | `#EFECE4` | primary text, numerals, bar segments, send button (`primaryButton` `#EAE4D7` in Sumi) |
| `inkSecondary` | `#635F55` | `#A5ADBE` | meta, units, badges, placeholders (≥ 4.5:1 on opaque canvas, sheet, field and fill) |
| `hairline` | `rgba(28,27,24,0.09)` | `rgba(218,225,240,0.12)` | list dividers, pane divider |
| `rule` | `rgba(28,27,24,0.15)` | `rgba(218,225,240,0.22)` | outlines of switch, badges, dock, + buttons |
| `track` | `rgba(28,27,24,0.10)` | `rgba(218,225,240,0.14)` | empty part of the ink bar and macro underlines |
| `fill` | `#E8E2D5` | `#333A47` | active switch segment, selected gram chip |
| `accent` | `#A4452C` | `#EF8766` | selection, active ruler marker, toast undo, listening mic, one-time `HankoSeal` |
| `protein` | `#3F5C7E` (indigo) | `#8EB8E5` | macro letter + 2 dp underline |
| `carbs` | `#805F1D` (ochre) | `#DFBE72` | macro letter + 2 dp underline |
| `fat` | `#9C4A34` (rust) | `#E28E74` | macro letter + 2 dp underline |
| `error` | `#9C3A2A` | `#EB967F` | swipe-to-delete background tint, error text, Level 3 hard-floor numeral |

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
4. `MacroRow` names each macronutrient above consumed and target grams with a 4 dp progress track. Stack the three tracks when the pane is narrow or text is enlarged.
5. The inline quantity editor (`ExactGramsField`) selects the amount for immediate replacement — both inside the Food Sheet and directly on the hourly diary timeline via 1-tap gram chips. Tap its unit to switch `g` and `oz` just for this edit. The original amount is preserved until edited. Local weighed entries accept `g`, `gr`, `grammi`, `oz`, `lb` and `lbs`. `QuickHourGrid` (`06`–`23` + `:00`/`:15`/`:30`/`:45` + presets + 1-minute exact input) replaces the old drag-based time ruler for 1-tap hour changes.
6. `InkFullScreen`: full-viewport paper container with `PredictiveBackHandler`, `Motion.settle()` slide+fade, and `imePadding()` for full-screen workspaces (`QuickAddScreen`, *What to eat* / `MealIdeasSheetContent`, Onboarding, and multi-step `PlanFlowHost` flows), keeping `InkSheet` strictly for compact pickers and the Meal Inspector (`MealSheet`, `MealTransferSheet`, `QuickHourPicker`, `PlanSheet`, `GuardrailWhy`, `Camera`).
7. `FloatingQuickAddPill`: compact floating bottom bar on `Diario` (`+ Search or describe a meal…`, Mic, Camera) that launches `QuickAddScreen` at the current hour (or opens dictation/camera directly).
7. **Phase & Journey Primitives:** `StepSheet` (multi-step sheet scaffold with progress and horizontal slide), `PhaseTrajectoryChart` (dual-lane weight + weekly kcal trajectory with shared scrub, BMR line, under-BMR hatch, and morphing presets), `WeightCanvas` + `EnergyLane` (enriched trend chart with target line, projection cone, dynamic maintenance band, diet-break hatching, phase boundaries, range selector, and aligned kcal step lane), `PhaseTimeline` (weekly tick bar with current week, hatched breaks, and ghost next phase), `PhaseGlyph` (28dp shape sparkline per phase), `RateRuler` (%/week horizontal ruler, step 0.05), `LedgerTable` (tabular breakdown table), `SignalStrip` (8-week biofeedback shape strip `● ◐ ○ ·`), `MarginNote` (3-level guardrail callout with 2dp ink rule, action, and `Perché?`), `DayDots` (diet-break countdown), and `HankoSeal` (one-time vermilion phase completion stamp). Curves use **ink draw** (900ms path trim on `(0.22, 1, 0.36, 1)`, instant under `LocalReducedMotion`).

### 2.4 Layout

- **Navigation:** three tabs, `Diario` (home), `Andamento` and `Impostazioni`. Below the medium width class (`< 600dp`) a Material 3 `NavigationBar` sits at the bottom; from `600dp` up a `NavigationRail` (`104.dp`, wide enough for the longest label) sits at the left. Both are restyled: `canvas` background, a hairline instead of elevation, a `fill` pill as the indicator, `ink` for the selected tab and `inkSecondary` for the others, labels in the mono label face. The bar steps aside while the keyboard is up, so the dock rides the keyboard; on compact screens, diary sheets also cover the bar (keeping the day's remaining-kcal odometer peeking above the sheet) so sheet content never clips above the footer. The `InputDock` appears only on `Diario`.
- **Compact (`< 600dp`, 360dp cover screen):** header (italic `Oggi`, date, select toggle, prev/next), 7-day `WeekStrip` with logged-day dots, compact editorial hero (remaining kcal beside `consumed / target kcal ›`, `InkProgressBar`, `MacroRow`), overlaid `StickyBudgetBar` when scrolled past the hero (zero vertical layout shift), compact chronological meal ledger (hour axis with exact timestamps and a contextual `+`), and `FloatingQuickAddPill`. `22.dp` side gutters.
- **Expanded (`≥ 600dp`, 720dp inner screen):** next to the rail, both `Diario` and `Andamento` split 45/55 separated by one vertical hairline. In `Diario`: left pane holds header, `WeekStrip`, hero, quiet `Abituali`; right pane holds `Diario · N pasti`, chronological meal ledger, `FloatingQuickAddPill`; `QuickAddScreen` and sheets open over the right pane. In `Andamento`: left pane holds phase hero (`64sp`), `PhaseTimeline`, guardrails, weigh-in, and `SignalStrip`; right pane holds `WeightCanvas` (300dp) + `EnergyLane`, expenditure, last 7 days, nutrients, coach export, and past phases. Multi-step `StepSheet` flows (e.g. Phase Setup) place controls and live trajectory preview side by side.
- **Meal row:** no container; grid `text | optional 36.dp photo | kcal over grams`; photo is a `6.dp`-radius square, top-aligned with the title; a meal whose macros all round to zero keeps its time and grams; a clarification is one line with a light segmented switch.

---

## 3. Screens & Flows

### 3.1 Main Day Screen

- **Minimal Header:** day selector (`Today` / `Oggi`, `Tomorrow` / `Domani`, weekday + date; prev/next arrows and horizontal swipe across days up to **7 days ahead** for pre-logging; tapping the title jumps back to today). Alongside `Allenamento` / `Riposo` (when the training split is on, editable on any day including future ones), a quiet mono phase chip (`Cut · 6/14`, `Pausa · 5/14`, `Mant.`) opens `Andamento` on tap. Tapping `/ 2.300 kcal ›` under the hero (with a quiet trailing chevron signifier) opens the plan sheet (§3.4). On today's check-in day, a compact ruled pill (`Check-in pronto · 30 s`) sits beside `Cosa mangiare` under the macros (replacing the full-width card so meals stay visible at 360dp) and opens the 3-step check-in ritual sheet. Only Level 3 hard-floor guardrails appear in `Diario` (on today only); Levels 1–2 live in `Andamento` and the check-in ritual.
- **Calorie & Macro Hero:** frameless remaining-kcal numeral (`OdometerNumber`, Newsreader Light `40.sp`) with `kcal rimaste` on its baseline, `consumed / target kcal ›` right-aligned, `InkProgressBar`, and read-only `MacroRow` telemetry (§2.3).
- **Chronological Food Timeline, Food Icons & Unified Food Editor (`HourlyTimeline.kt`, `FoodIconView.kt`, `FoodEditorScreen.kt`):**
  - The vertical hour axis groups sittings by their starting hour, with one timestamp pill, aggregate totals and one 48 dp add target per hour. The combined meal can be edited, copied or moved together while its entries retain their timestamps and metadata. Earlier hours expand on demand. A free hour starts a plate at that hour; a sitting's `+` anchors the plate to its last entry time and primary ID. Meal/group titles appear as quiet italic labels in the hour header (no icon on headers) beside aggregate kcal and macros.
  - Every ingredient renders as a first-class food row with its canonical `FoodIcon` (87 Microsoft Fluent Emoji icons in MIT-licensed `Color` / `Ink` / `None` styles, mapped across all 7,463 `nutrition_core.db` rows via `scripts/data/food_icons_manifest.csv` and `scripts/data/food_icon_rules.csv`, Open Food Facts `categories_tags`, bilingual EN/IT stems, and user manual overrides).
  - Row display is customizable with a live row preview in Settings → *Diary & timeline*: icon style (`Color` / `Ink` / `None`) and toggles for per-food macros (`P · C · F`), and quantity. The pencil is always available outside selection mode.
  - **Unified Single-Food Editor (`FoodEditorScreen`, `InkFullScreen`):** shared by Diary and Quick-Add (`Save`, `Copy`, `Move`, `Remove` from Diary; `Add to plate` from Quick-Add). Tapping a row toggles that ingredient. The pencil opens the editor with the full quantity focused and selected and keyboard open. Tapping the quantity field inside the editor always selects all digits for immediate overwrite. Shows live *This food* and *Day after* dual-layer macro bars, unit switching (`g` / `oz` / natural pieces), time picker, expandable nutrients, *In meal ›* link to `MealSheet`, and a tappable icon opening the 87-icon picker grid (persisted per food key).
  - **Multi-select & Bulk Actions:** tap an ingredient or tap the meal label to select the entire hour. All 24 hours display one-tap move arrows that set the time to HH:00 and offer Undo. The diary enters multi-select mode with a `SelectionTopBar` (`N selected · All`) and a fixed `BulkSelectionBar` (`Time` via `QuickHourGrid`, `Copy/Move` batch transfer across days, `Usual`, and `Delete` with Undo).
- **Unified Full-Screen Quick-Add Session (`QuickAddScreen`, `InkFullScreen`):**
  - Opened from a free hour, any meal's `+` or the bottom `FloatingQuickAddPill` (which also displays a resumable `Piatto · N · X kcal` pill if the user backs out with staged items).
  - **Fixed Geometry & Compact Telemetry (`QuickAddTelemetryStrip`):** quiet header (`‹` + `Oggi · 20:00 ⌄` time picker), ~58dp paper-ground `Rimangono` strip (`1.352 kcal · 109 P · 129 C · 43 F` with 3dp dual-layer solid+hatched bars that preview staged plate impact live), and constant 48dp search bar. Only the list body changes between empty and search states (zero vertical shifts).
  - **Food history:** the empty field shows recent and frequent foods from the last 14 days, prioritizing the selected hour and adjacent hours. Typing searches all logged ingredients through the selected day, including synced items, with the latest portion per food and weight state. History and saved products rank exact names and whole words above prefixes and one long-word typo. A single-word catalog miss can retry one unambiguous spelling locally. Saved presets and two labeled meal ideas follow. The child screens preserve the plate and time when returning.
  - **Local Database Search + Plate Staging (`ALIMENTI`):** `LocalFoodQuery` parses weighed phrases (`"150 grammi di legumi"`, `"150g legumi"`, `"tofu 125,5g"`) and plain terms (`"legumi"` → 100g default) and recognizes household measures where a conversion is known. A glass of milk suggests about 200 ml, a tablespoon of oil 15 ml, a bread slice 35 g. Local multi-food suggestions require a unique match for every measured ingredient. `NutritionCore` includes a Tier-5 category browse fallback (`legumi`, `verdure`, `frutta`, `pesce`, `cereali`, etc.) when FTS returns zero rows. History, saved products and local results share a single ranked list with source labels, a preferred-result star, fixed AI and filter actions and a plate anchored above the keyboard. Tap a result to open the full-screen quantity editor with its value selected. Explicit weights and convertible counts or household measures stage directly. After adding a food, clear and focus search for the next one. Whole oranges, bananas and eggs support counts tied to specific USDA rows. Review estimates, scans and planner results in the plate. After an offline preview, retry or explicitly queue the input. Successful direct and queued estimates persist in `REVIEW` and contribute nothing to totals or Health Connect until confirmed. Review shows the source, editable ingredients, one optional clarification per estimate and a correction field. Answering updates only the affected ingredients. Confirmation resolves the question. Confirm once to save all entries in one sitting. An explicit time change detaches the plate from its original sitting.
- **Weigh mode:** the pre-logged day has an optional, read-only sequence of the ready ingredients, in meal order. The running scale reading resets on a meal boundary or manual tare; the amount to add and raw/cooked state are always separate. No inferred bowl weight, diary mutation or automatic health-sync write.
- **Meal ideas:** Quick-Add offers two actions for today and future dates.
  - **`Completa i macro` (`MacroCloser`, 0 tokens):** ranks the user's usuals and staples from `nutrition_core.db` against what is left of the chosen macro (`Proteine` / `Carboidrati` / `Grassi`) and stages one in a tap in Quick-Add. Everything offered passes the diet filter: a usual whose diet class the nutrition core does not know is left out.
  - **`Pasto con IA` (`MealPlanner`, AI):** plans a full meal before it is eaten. Drafts are stored per date in `MealPlanDraftRepository` (past drafts `< today` pruned automatically). The target is `Libero` (no number), `Resto` (what is left of the viewed day, kcal and macros) or `Target` (kcal plus optional P/C/F; a macro left empty follows the day's proportions as a suggestion); it opens on `Resto` when what is left is at most 45 % of the day's kcal, otherwise `Libero`. A turn carries words (typed or dictated), an optional photo (a fridge, a pack: context for that turn only, deleted once sent, never the logged meal's photo) and any number of scanned barcodes (Open Food Facts, the cache, or a label read into `off_cache`; unlocked, so the planner chooses how much of the pack goes in). The answer is a grounded plan with a one or two line note, what the day keeps after it, the nutrients line, and ingredient rows with the numeric quantity editor (committing a change pins the item), a lock, and swipe-to-delete (the name joins the exclusions, pinned or not; undo restores both). A new target never calls the AI: the plan says it was made for the old target until `Ricalcola`. Refinements remember the session's earlier requests. From Quick-Add the plan goes into the plate and the draft stays available. Outside Quick-Add, `Registra nel diario` logs the plan as a `READY` meal on the viewed day at the current time, drops that date's draft and closes the sheet, undoable from the toast; the star keeps it among the usuals and leaves the sheet open; `Ricomincia` (shown once the draft holds something) starts over.
- **Pre-logging (future days up to +7):** pre-logged meals are ordinary `READY` meals on future `date_key` rows (no separate planned status; seamlessly become today's diary at midnight; excluded from `Andamento`, TDEE, adherence, nutrients and `CoachSummary`, which read up to `today`). Proximity sitting auto-join is disabled on future days (manual `+ Aggiungi` and `Unisci a…` still work); copying/moving meals, sittings or individual ingredients across days uses the unified `Copia / Sposta` flow (`today + 7` cap forward, unbounded past); empty-day copy adapts its label (`Copia da oggi` on tomorrow, `Copia dal giorno prima` on other days); Health Connect mirroring defers future meal start times (including later today) in `health_pending` until the first foreground retry at or after the scheduled time.
- **Local fit:** when grams have to satisfy several constraints, try a bounded joint fit in tolerance units; compare with the proportional/greedy fallback. Only unpinned amounts can change. Preview target, starting value, proposed value and tolerance hit count before applying. On the model path, only reaching all requested tolerances can skip the optional recalibration call.
- **Meal Timeline:** Chronological list of uncontained rows separated by hairlines (§2.4):
  - Meal title, optional `36.dp` WebP photo, right-aligned kcal; mono meta line with time and `P · C · F` (zero macros hidden), total ingredient grams stacked under kcal. Today and past rows are modeless: tapping anywhere on a row opens the unified Food Sheet and highlights its bar segment (single-item meals auto-expand their details on open for 1-tap adjustment). Future pre-logged dates render their ready ingredients unfolded inline as a kitchen checklist (tapping an ingredient opens the unified Food Sheet directly on that item's details) and offer a sensitive clipboard copy of the day's quantities once all entries are ready. Equal foods with the same name and weight state are combined, keeping raw and cooked portions separate.
  - **Meal Sittings (Peer Grouping):** Each submission remains its own `Meal` row (photo, text, status, Health Connect record, retry and swipe-to-delete stay independent), linked into one sitting by an optional `group_id`. A 1-entry sitting renders identically to a standalone meal. When 2 or more entries share a `group_id`, they render as one peer block with no meal-slot label and no parent-child title hierarchy: a shared hour header with total energy and macros followed by individual rows with a photo or illustration, title and partial nutrition. Tapping the sitting header OR any ready peer row opens the same unified Food Sheet showing every entry and ingredient in that sitting (tapping a `Queued`/`Failed` entry still retries it directly). The `InkProgressBar` draws one segment per sitting; selecting the sitting or any entry inside it highlights that sitting's segment.
  - **Joining & Detaching:** On today, logging via the dock, barcode scan or usual chips within `30 min` of the latest sitting's last entry (and `≤ 75 min` from its start) joins that sitting by default unless the user dismisses the calm paper-and-ink target chip (`+ Nel pasto delle HH:MM ×`) above the dock to start a new meal; joining shows a toast (`Aggiunto al pasto delle HH:MM`) with a one-tap **Separa** action. Tapping `+ Aggiungi` inside the Food Sheet explicitly attaches the dock to that meal/sitting (even outside the time window or on a past day) until sent, dismissed or the day changes. Meal Planner logs, cross-day Copy/Move of meals or sittings, Copy yesterday, and past days without explicit `+ Aggiungi` never auto-group (single ingredients copied or moved into a chosen sitting on a target day join it via `group_id`).
  - **Optimistic UI:** Quick-Add shows a cancellable ingredient skeleton, keeps the plate visible and waits for review. Direct diary submissions outside Quick-Add insert a `PENDING` row (title in `inkSecondary`, shimmering macro and kcal placeholders) on the no-bounce spring. Without a network (or with the user's own server down) the meal becomes `QUEUED` (`in attesa di rete`) and a WorkManager job with a network constraint estimates every queued meal when the connection is back; a process killed mid-estimate puts its meals back in the queue at the next start. A provider that is reached but does not answer within 240 s per call is not a network problem: the meal ends in `ERROR` (`troppo lenta`), because queueing would pay for the same slow call again at every reconnection. A connection that cannot be opened at all stays offline. The queue gives each meal 8 minutes of its worker's 10, ending in `ERROR` beyond them, and a worker stopped mid-estimate puts the meal back in the queue. Tapping a queued or failed meal retries it now.
  - **Copy yesterday:** an empty day whose previous day has ready meals offers to copy them, undoable from the toast.
  - **Clarification:** A segmented choice in plate review shows the proposed answer and the difference for each alternative. Switching answers updates the affected ingredients locally. The choice stays editable until confirmation. Older diary meals with unresolved questions retain their inline control.

### 3.2 Unified Food Sheet & Copy / Move Sheet

- **Unified Food Sheet (standalone meal or multi-entry sitting):**
  - On compact displays (`< 600dp`), the sheet rises over the bottom `NavigationBar` while preserving the remaining-kcal odometer peek at the top so the live calorie budget stays visible during portion edits without clipping controls above the footer.
  - **Header:** single entry shows its title, tappable ruled time pill (`⏱ HH:MM`), and ingredient count; grouped sitting shows `Pasto`, tappable time-range pill (`⏱ HH:MM–HH:MM`, opening the inline `TimeRuler` to shift every entry preserving relative offsets and clamping at `23:59`), and entry count.
  - **Totals & Nutrients:** `OdometerNumber` kcal total with `P · C · F`, followed by a single collapsed `Nutrienti ›` row that unfolds every reported nutrient grouped by category (plus table energy coverage when AI estimates are present).
  - **Direct Ingredient Editing (Dark Cockpit):** every ingredient across standalone meals and multi-entry sittings is immediately visible and 1-tap editable in place (no hopping from a sitting sheet into a second entry sheet). Layer 1 shows only the name, quiet cooking-state text (`crudo`/`cotto`) when relevant, `STIMA` badge only on ungrounded AI estimates, a 1-tap outlined gram chip (`195 g` → opens exact numeric input immediately from any state), and kcal. Tapping an ingredient row opens its details (Layer 2) with live macro recalculation, nominal provenance (`CREA`/`USDA`/`OFF`/`Curato`/`Stima`), **Copy** (single-item Copy/Move), and **Remove**; swipe-to-delete remains available on every row.
  - **Multi-entry grouping & entry actions:** inside a grouped sitting, entries render under quiet entry subheaders (photo, title, time) with a per-entry `•••` menu holding entry-scoped actions: **Refine with AI** (activates the footer `RefineField` targeting that entry), **Split batch**, **Copy entry**, **Separate**, and **Delete**.
  - **Fixed Thumb-zone Footer Dock & AI Refine:**
    - Action buttons (`Save as Usual`, `Copy`, `More (•••)`, `Delete`, plus `+ Add` for grouped sittings) sit pinned in a **fixed bottom dock** directly above the sticky **Refine in words…** input (outside the scrollable ingredient list), so every primary meal action stays at the exact same thumb coordinate regardless of ingredient count. Tapping `More (•••)` expands secondary actions (`Add to this meal`, `Split batch`, `Join HH:MM`) inside the fixed dock.
  - **Split batch (`Dividi lotto`):** scales a whole pot/tray by equal servings (2–20) or by weighing the batch and your portion, saving the portion as a usual.
- **Unified Copy / Move Sheet (`Copia o sposta`):**
  - Hosted inside the same `InkSheet` (with `←` back to the unified Food Sheet): `Copy` / `Move` switch, navigable 7-day calendar strip (unbounded past, forward up to `today + 7`), optional destination picker (`Nuovo pasto` or existing sittings on the destination day) for single ingredients, and the `TimeRuler` time picker. Opening `Copy` from a past day pre-selects `today` at `now()`. Confirming stays on the viewed day, closes the sheet, and shows an undoable toast.

#### Interaction Cost Baseline & Targets (`Diario` & Food Sheet)

Measured in discrete user actions (taps / physical interactions), sheet or mode switches, and cognitive decision points (`M` — choosing between non-obvious targets or modes):

| Core Flow | Before (Baseline) | Target (After) |
| --- | --- | --- |
| 1. Log a free-form meal | Direct submission | Open search, estimate, review and confirm |
| 2. Adjust grams of a 1-item food | 2 taps (open sheet → tap row, or tiny right-edge amount tap), 1 sheet, 1 `M` | **1 tap** (tap amount → numeric input), 1 sheet, **0 `M`** |
| 3. Adjust an ingredient inside a multi-entry sitting | 3 taps (tap sitting → tap entry → tap ingredient), **2 sheet crossfades**, 2 `M` | **2 taps** (tap sitting/entry → tap ingredient), **1 sheet**, **0 `M`** |
| 4. Type exact grams of an ingredient | 3 taps (open sheet → tap row to expand → tap gram chip), 1 mode lock, 1 `M` | **2 taps** (open sheet → tap outlined gram chip directly), 0 mode locks, **0 `M`** |
| 5. Add a food to an existing sitting | Open meal and find add action | Tap the sitting’s +, add a visible food, confirm |
| 6. Choose what to eat next | Separate entry points | Open Quick-Add and choose the desired idea |

### 3.3 Unified Camera & Barcode Sheet

- Single CameraX sheet running live on-device ZXing barcode detection alongside photo capture.
- Barcode detected → Open Food Facts lookup (0 LLM tokens) → full-screen quantity editor. Confirmation logs to the diary or returns to the originating plate or planner. Cancelling leaves the destination unchanged. An explicit convertible dose in Quick-Add skips the editor.
- Photo captured → attaches compressed WebP to `InputDock` so user can either hit Send immediately or add a 3–5 word note/voice dictation (*"deep bowl, 1 tbsp olive oil"*).
- Barcode unknown to Open Food Facts → the sheet offers to photograph its nutrition label: one multimodal call reads it, the product is kept in `off_cache` so the next scan resolves offline, and the same quantity flow applies.
- **Gallery:** a quiet icon left of the shutter (a matching space on the right keeps the shutter centred) opens the system photo picker. The picture is copied into `filesDir/meal_photos/` as the same WebP (upright, long edge ≤ 1024 px) and goes where the shutter's photo would, the label included. A picture that cannot be read shows the photo-failed toast.
- **Share to Kateki:** `MainActivity` accepts `ACTION_SEND` of `image/*` and `text/plain` (`ShareLaunch`). The shared picture is copied in the same way, the words (trimmed, at most 500 characters) join what is typed, and the `Diario` tab opens on today with nothing on top and the dock focused, so the user can add a note and send. A shared picture replaces an unsent one.

### 3.4 Science-Based Phases, Plan and Andamento (Trend Tab)

**The plan** is built around an **Active Phase** (`phases`, archived in Room on completion so history and past metrics stay available for future charts and coaching); every number derives from it: active phase & strategy → weekly rate / maintenance band → daily kcal → phase-aware macros → training/rest split.

- **Mode:** `Guidato` (collaborative: weekly check-in ritual proposes adjustments and phase actions, user applies) or `Manuale` (user writes kcal, protein and optionally fat; carbs take the rest).
- **Body profile** (optional, asked in onboarding): sex (`Uomo` / `Donna` / `Preferisco non dirlo`, midpoint constant −78), year of birth, height, activity (`Sedentaria` 1.2, `Leggera` 1.375, `Moderata` 1.55, `Alta` 1.725), plus two optional lightweight fields: **training experience** (`Principiante` / `Intermedio` / `Avanzato`, calibrating lean bulk rates) and **estimated body fat %** (refining FFM-based protein and energy-availability guardrails when set; clean fallback to total weight and BMR when omitted).
- **Phases & strategies:**
  - **Cut:**
    - *Cut inverso (front-loaded / tapered):* starts steeper while fat mass, hormones and adherence are high, and linearly tapers down toward a gentler rate as progress advances (`p ∈ [0, 1]` from monotonic high-water trend-weight progress toward target weight, or elapsed active cut weeks if duration-based). Presets: *Gentile* `0.75 → 0.30 %/wk`, *Bilanciato* `0.90 → 0.35 %/wk` (default), *Deciso* `1.0 → 0.40 %/wk`, customizable via two `RateRuler`s up to `1.20 %/wk` initial. Finishes with a direct transition to Dynamic Maintenance (no prolonged "reverse diet" still in deficit).
    - *Cut lineare:* constant weekly rate (0.25–1.0 %/wk).
    - *Mini-cut:* focused 3–6 weeks at 0.75–1.0 %/wk.
  - **Mantenimento dinamico:** anchors a reference weight with a tolerance band (default `±1.0 %`, editable `±0.75 % / ±1.0 % / ±1.5 %`). Inside the band → daily target equals estimated TDEE; outside the band → weekly check-in applies a gentle proportional micro-correction (`±100–200 kcal`) until trend weight returns inside the band, then snaps back to TDEE. Anchor weight and band width are editable in place without ending the phase.
  - **Bulk:** *Lean bulk* calibrated by training experience (`0.35 %/wk` beginner, `0.25 %/wk` intermediate, `0.15 %/wk` advanced — ~5 % surplus per Helms et al. 2023) and *Bulk moderato* (up to `0.5 %/wk`, warning above experience threshold), with an optional ceiling weight.
  - **Pausa dalla dieta (Diet Break, first-class):** 1 or 2 weeks at estimated TDEE (extra kcal almost entirely in carbs) *inside* a Cut without resetting the cut's start weight or progress. Can be started manually, proposed by guardrails, or optionally pre-scheduled on long cuts (e.g. 1 week every 6 or 8 weeks, factored into projected completion). Activation clearly explains the expected `0.5–1.5 kg` glycogen/water bump and that adaptive TDEE ignores it.
- **Diary quality and expenditure.** In Trend, review the previous 28 finished days. Empty is unknown unless explicitly confirmed as fasting. Totals below the greater of 500 kcal and 60% of the daily target are flagged and excluded by default. Override as complete, incomplete, or estimated after adding missing food. Automatic restores the default. These choices persist in plan settings (backup v8, sync) and affect weekly averages and the nutrient panel. The diary itself stays intact.
- **Adaptive balance.** Replay up to 84 days through a three-state extended Kalman filter (tissue kg, baseline kcal/day, transient kg). Pair completed intake with the following morning. Unknown intake uses the paired mean with high variance. Estimated days have increased process noise. Apply eligibility gates within the last 28 days. Require 4 logged days in the past week, 60% coverage between measurements, at least 5 logged days, 3 weights over at least 7 days and a weight within 3 days. Restart after a week without food logs or more than 7 days between weights. While paused, replay up to 56 days of prior 28-day windows for display only. Thresholds and confidence labels are engineering heuristics, without clinical calibration.
- **Energy density & Metabolic Engine:** The expenditure filter uses a local Forbes partition with profile body fat and latent tissue mass. Without body fat it uses 7,700 kcal/kg in deficit and 5,500 in surplus. Phase planning retains directional constants. See [model and benchmarks](docs/adaptive-expenditure.md). During the first **7–10 days** after a phase change or diet-break transition (glycogen/water grace window), adaptive TDEE anchors strongly to pre-transition expenditure instead of reacting to water shifts (after a short or informal break of `≤ 10` days, the anchor uses the expenditure logged before the break started). Routine weekly check-in adjustments remain capped at `±250 kcal`, while phase transitions and diet-break entries/exits apply the full planned step immediately. On a routine check-in after a partial-logging week (`< 5` complete days) or an off-plan high-intake week on a cut (`≥ 110 %` 7-day adherence, or `≥ 2` of the last 3 days `≥ 15 %` over target), downward calorie cuts are held steady instead of punishing or cutting on transient water weight (never blocking a raise or taper relief). When `≥ 5` of the last 7 days on a cut were eaten near or above estimated expenditure (`≥ 92 %` TDEE and `≥ 8 %` over target), the check-in also offers to record that past week as a completed informal diet break (`reason = "informal"`), resetting continuous cut weeks and arming the transition grace window on return.
- **Phase-aware macros** (auto-suggested on phase switch with `AUTO · <PHASE>` badge, always editable with `Ripristina`):
  - *Cut:* protein elevated (`1.6–2.4 g/kg`, default `2.2 g/kg`, or `2.4–2.6 g/kg FFM` when BF% is known); fat protected at `≥ 0.65 g/kg` and `≥ 20 %` kcal (Whittaker & Wu 2021).
  - *Bulk / Maintenance:* protein default `1.8 g/kg` (Morton et al. 2018); surplus pushed primarily into carbs.
  - *Diet Break:* added kcal over the cut target go almost entirely into carbs while keeping protein and fat steady.
- **Science-based collaborative guardrails (3 levels)** & **Weekly Biofeedback:**
  - *Objective signals:* continuous cut duration excluding diet breaks (Level 1 at 10 wks, Level 2 Diet Break / exit proposal at 12 wks, strong Level 2 beyond 16 wks); cumulative weight loss `≥ 10 %` from phase start (Level 2 consolidation maintenance 4–8 wks); metabolic adaptation (adaptive TDEE drops `> 12 %` beyond weight-loss expectation); BMR & energy availability (under BMR tolerated with Level 1 note in early 3–4 wks of inverse cut, Level 2 warning beyond 4 wks; Level 3 hard floor at `1,200 kcal` or `25 kcal/kg FFM` male / `30 kcal/kg FFM` female when BF% is known); fat floor (Level 2 below `0.65 g/kg` or `20 %` kcal; Level 3 guided floor `0.5 g/kg`); bulk gaining above experience threshold for 2+ weeks or crossing ceiling weight.
  - *Weekly biofeedback* (optional, unselected by default in check-in Step 1, persisted in `check_in_logs`): 4 clean 3-state signals (**Energia**, **Sonno**, **Fame**, **Allenamento**) plus optional **Ciclo** when sex is `FEMALE` (IOC RED-S 2023). `≥ 2` critical signals for 2 consecutive weeks (or irregular/absent cycle) triggers a Level 2 check-in option to start a Diet Break or exit the cut.
  - *Escalation & dismissal:* Level 1 quiet note, Level 2 `MarginNote` (2dp ink rule, concrete action, `Perché?` sheet citing user numbers + source, `Ho capito` silences until severity worsens), Level 3 `MarginNote` + `error` on clamped numeral only (also visible in `Diario`).
- **Phase Setup (`StepSheet` 3 steps: `Scegli → Imposta → Anteprima`):** reused from Plan sheet (`Cambia fase`), Onboarding, and Milestone transitions. Live dual-lane `PhaseTrajectoryChart` (projected weight + cone above, weekly kcal steps + BMR dashed line + under-BMR hatch below) with shared weekly scrub and animated curve morphing; side by side on 720dp.
- **Weekly Check-in Ritual (`StepSheet` 3 steps, ~30 s):** (1) *Come è andata?* optional biofeedback (`Salta` always available); (2) *Il conto* (`LedgerTable` breaking down TDEE, phase rate, inverse-cut taper delta, adherence, and expected vs actual trend); (3) *La proposta* (odometer roll from old to new kcal/macros, plus actionable guardrail alternatives like Diet Break or Maintenance). Persists every completed check-in to `check_in_logs`.
- **Milestone (`Traguardo`):** when trend weight reaches target for ≥ 5 days or planned duration ends, the check-in becomes a 2-step completion ritual: `HankoSeal` vermilion stamp, ink-draw full phase curve, recap `LedgerTable` archived to `phases`, and Step 2 *Cosa viene ora* guided handoff (recommending Dynamic Maintenance after a cut).
- **Training split:** training days get +10, +15 or +20 % (mostly carbs) and rest days less, keeping the weekly total intact. Any day flips from the diary header.
- **Versions:** each change is a budget effective from today (`plan_budgets`), so past days keep the targets they had.
- **Plan sheet:** opened from the hero's target or the phase hero in `Andamento`; holds active phase module (`Cambia fase`, `Pausa dalla dieta`), today's kcal, phase-aware macros (`AUTO · <PHASE>` + `Ripristina`), body profile (with experience, optional BF%, and expenditure line), training split, and check-in day.

**Andamento** is the visual travel journal (single column at 360dp; 45/55 two-pane split at 720dp):

- **Phase hero & `PhaseTimeline`:** mono phase eyebrow (`CUT INVERSO · SETT. 6 DI ~14`), `64sp` Display numeral (`−3,4 kg di 7,0`, or `9 giorni` with `DayDots` during a diet break, or inside-band status during dynamic maintenance), weekly `PhaseTimeline` bar (completed weeks, hatched diet breaks, today, ghost next phase), current taper rate and next check-in. Tapping opens the Plan sheet (or active Check-in ritual when due).
- **Salvaguardie:** collapsed reassuring line (`5 salvaguardie in ordine ›`, expandable to inspect all 5 checks) when clear, or active `MarginNote` callouts with actions and `Perché?`.
- **Weigh-in:** tap the reading to type a value or use the 0.1 kg or 0.1 lb ruler starting at the last weight and `Registra peso` / `Aggiorna peso`. Header shows `Peso di tendenza` (EWMA, 6-day half-life), weekly rate, and last scale reading.
- **Curva del peso (`WeightCanvas` + `EnergyLane`):** range switcher (`4 sett / Fase / 6 mesi`), EWMA curve over raw weigh-ins, target line, projected trajectory + uncertainty cone, dynamic maintenance tonal band, diet-break hatched window (`assestamento`), phase boundary markers, and aligned 56dp `EnergyLane` (target kcal step + intake ticks) sharing the same scrub readout.
- **Come stai (`SignalStrip`):** 8-week biofeedback matrix (`●` good, `◐` moderate, `○` critical, `·` skipped) across Energy, Sleep, Hunger, Training (+ Cycle when relevant).
- **Consumo stimato:** Kalman expenditure estimate with transition grace-window anchoring, confidence label (`Stima iniziale` / `Calibrato`), and `?` explainer with model SD and step adjustment.
- **Last 7 days:** average kcal and macros, adherence as `91% del piano`, and one bar per day with a dashed line at its target, ending yesterday.
- **Nutrienti:** the same complete days as *Last 7 days*, each nutrient's daily average from food plus supplements (`NutrientPanel`, `core:model`) against EFSA / WHO / EU references (`NutrientReferences`).
- **Copia per il tuo coach AI:** copies the last 14 days as Markdown (`CoachSummary`, `core:model`), now including the active phase, strategy & progress, effective cut weeks, diet breaks, recent weekly biofeedback history, active guardrails, and completed phase history summary alongside profile, trend weight, TDEE, daily table, weekly nutrients, supplements, and meals.
- **Fasi passate:** archive of completed phases with their stamps and recap metrics.
- Coming back to the tab re-reads the clock and syncs Health Connect weights.

### 3.5 Settings Tab (2-Level Hub)

Settings is structured as a 2-level hub with thin-stroke `InkIcons` and live status subtitles, pushing smoothly into focused sub-pages (with `BackHandler` support):

- **Diary & appearance:**
  - *Diary & timeline* (`DiaryDisplayPreferences`, DataStore): live row preview, food icon style (`Color` / `Ink` / `None`), row toggles (`Macros P · C · F`, `Quantity`), and per-food manual icon overrides.
  - *Theme & units:* `System` / `Washi` / `Sumi` and independent body weight (`kg`/`lb`), height (`cm`/`ft·in`), and ingredient mass (`g`/`oz`) units.
- **Nutrition & pantry:**
  - *Diet & supplements:* diet profile, estimate notes, and scheduled supplements.
  - *Usuals & saved products:* saved usuals and collapsible `user_food_memory` (`off_*`) list.
- **AI & connections:**
  - *AI model:* BYOK provider config (Gemini, Anthropic, OpenAI, OpenRouter, Custom OpenAI-compatible) with Keystore-encrypted API key.
  - *Sync & integrations:* Health Connect (meals, weight and steps), on-device Android AppFunctions assistant, and optional self-hosted Agent Sync (MCP).
- **Data & app:**
  - *Backup & updates:* zip export/restore, GitHub release checker, and other apps by the author.

Details of each sub-page:

- **BYOK Provider Config:** once a provider is set up it shows as one row (provider and model) that expands on tap. Gemini, Anthropic, OpenAI, OpenRouter, and **Custom OpenAI-compatible Endpoint** (custom `baseUrl`, `model`, optional `apiKey` — supports self-hosted bridges/local servers).
- **Secrets:** API keys stored exclusively via Android Keystore-backed encryption.
- **Health Connect:** three independent switches. *Steps* reads daily aggregates covering up to 28 completed days in the foreground. Counts stay in memory and only modify the local estimate. *Meals* writes each ready meal as one `NutritionRecord` (write-only): kcal, macros, and every nutrient the record has a field for when items reporting it carry at least 70 % of the meal's kcal (a partial sum would read as low). Meals that gain nutrients from the backfill are written again. *Weight* reads and writes `WeightRecord`: it reads the last 90 days of weigh-ins written by other apps and scales (each time the app comes to the foreground and when `Andamento` opens: Health Connect refuses reads from the background), skips the records Kateki wrote, and on a day with two weigh-ins keeps the later one; weigh-ins logged in Kateki are written with client record id `weight-<date>`. A revoked permission turns its switch off; a refusal while the permissions are still granted only skips that sync.
- **Supplements:** under the diet profile. Each has a name, nutrient amounts per day taken and the weekdays (none means every day); it counts in the nutrient panel from the day it was added. A new dose or schedule starts today and ends the old one yesterday, and removing one stops it from today, so past weeks keep what was taken; ended ones are dropped once the panel's week no longer sees them. They live in DataStore (JSON) and in the backup, never in meals or Health Connect.
- **Saved products:** after the usuals, and only when there are any, a collapsible section (collapsed by default, showing count and expanding inline) listing the scanned/labeled packaged products in `user_food_memory` (`off_*`, most recent first): name, values per 100 g, and a forget action undoable from the toast. Ruler edits, item removals and clarifications never write to `user_food_memory`, and prompts never receive `usual_grams` (only `ref` and `per_100g` for exact label grounding).
- **Units of measure.** Onboarding and Settings offer independent body weight (kg, lb), height (cm, feet and whole inches), and ingredient mass (g, oz) choices. Fresh US installs default to lb, ft/in and oz. Canada defaults to lb, ft/in and g. Other regions and existing preferences start metric. Choices are stored locally in DataStore and survive restores. The database, coach export, backups and Health Connect keep metric values. Energy remains kcal and macro amounts remain grams.
- **Theme:** `System` / `Washi` (light) / `Sumi` (dark).
- **Agent Sync (MCP, optional):** off by default (`docs/mcp-sync.md`). When enabled with a user-hosted HTTPS server URL and a Keystore-encrypted Bearer token (`SyncTokenStore`, excluded from backups), uploads a clean photo-free `SyncSnapshotV1` alongside command receipts (`PUT /sync/snapshot`) and replays validated inbox commands (`GET /sync/inbox`) from the self-hosted `:mcp` server (QueueMeal, ReplaceMeal/DeleteMeal guarded by `expectedDate` + canonical SHA-256 fingerprint, SetDayKind, QueueWeight with `measuredAtMs`). Runs on foreground resume, debounced after local diary changes, manually from Settings, and periodically via WorkManager when online.
- **Backup:** export the whole notebook as one zip through the system file picker, and restore it (replacing everything, after an inline confirmation). Format in §4.3.
- **Diet profile:** `diet_profile` (`OMNIVORE | VEGETARIAN | VEGAN | PESCATARIAN`; default `VEGAN` in Milestone 0, whose mock data is plant-based) as a light radio selector, plus optional `diet_notes`, one line of free text (e.g. *"latte di soia senza zuccheri, yogurt di soia, olio EVO"*). First launch offers the same choice as an onboarding step (§3.4). Both values live in DataStore preferences and feed `MealEstimationEngine` (§5.3).

### 3.6 Home Screen Widget & Shortcuts

- **Widget (Glance):** 4×2 by default, resizable down to one row. The hero line (remaining kcal in Newsreader with its unit on the baseline, drawn as tinted masks because widgets cannot load app fonts), the ink bar with one segment per meal, the macro row, and a field-coloured pill with write, dictate (from 290dp wide) and camera. Anywhere else opens the day. It follows the app's theme (`System` uses the launcher's day/night), updates on every change while the app runs, and a worker turns it to the new day at midnight. Android 15+ pickers get a generated preview.
- **Launcher shortcuts:** write, dictate, camera (dynamic, so they always target the installed package). Shortcuts and the widget's pill open the `Diario` tab on today with nothing on top, then the dock focuses the field, starts dictation or opens the camera sheet.

---

## 4. Data Architecture

### 4.1 Room Database (`kateki.db`)

All v0.1 and v0.2 tables are defined from Day 1 to avoid disruptive schema churn:

- `meals`: `id`, `timestamp_ms`, `date_key` (`YYYY-MM-DD`), `title`, `photo_uri`, `raw_input`, `status` (`PENDING | QUEUED | REVIEW | READY | ERROR`), `error_message`, `clarification_json`, `clarification_resolved`, `group_id` (version 7: nullable opaque sitting id linking peer entries consumed together on the same day).
- `meal_items`: `id`, `meal_id` (FK cascade), `position` (display order), `name`, `food_db_id` (nullable), `grams`, `weight_state` (`RAW | COOKED | AS_SERVED`), `kcal_per_100g`, `protein_per_100g`, `carbs_per_100g`, `fat_per_100g`, `is_added_fat`, `source` (`PRESET | CREA | USDA | CURATED | OFF | AI_ESTIMATE`), `nutrients_per_100g` (version 4: JSON of nutrient key to amount; a missing key is unknown, never zero; null only on rows from before version 4, which the backfill fills at the next start from `food_db_id`, restated for the item's weight state). Preset items, `user_food_memory` values and clarification options carry the same `nutrients` field.
- `food_presets`: `id`, `alias`, `items_json`, `usage_count`, `last_used_ms`, `photo_uri`. The usuals list is ordered by `usage_count`, then `last_used_ms`.
- `user_food_memory`: `id`, `canonical_key`, `preferred_name`, `typical_grams`, `weight_state`, `food_db_id`, `macros_per_100g_json`, `correction_count`, `updated_ms`.
- `weight_logs`: `date_key` (PK), `weight_kg`, `timestamp_ms` (one weigh-in per day; the later one wins).
- `plan_budgets` (version 3): `effective_from` (PK, `YYYY-MM-DD`; `2000-01-01` for the first), `kcal`, `protein_g`, `carbs_g`, `fat_g` (the average day), `training_enabled`, `training_days` (ISO numbers, `1,3,5`), `training_bonus_pct`, `origin` (`SETUP | MANUAL | CHECK_IN`). A day uses the latest version on or before it.
- `day_kinds` (version 3): `date_key` (PK), `kind` (`TRAINING | REST`); a day flipped against the split's schedule.
- `off_cache` (version 2): Open Food Facts products by `barcode`, kept 30 days, so a product scanned before resolves offline. Version 4 keeps the label's nutrients as JSON (`nutrients_per_100g`) instead of the fibre column. A product read from its own label has the category `Label` and is kept when Open Food Facts does not know the code.
- `health_pending` (version 5): `kind` (`MEAL | WEIGHT`), `key` (meal id or ISO date). A future meal or a Health Connect write or delete refused while the service was unavailable; replayed against the current local state each time the app comes to the foreground, and cleared when the switch is turned off or the permission is gone.
- `phases` (version 6): `id`, `kind` (`CUT | MAINTAIN | BULK`), `strategy` (`INVERSE_CUT | LINEAR_CUT | MINI_CUT | DYNAMIC_MAINTENANCE | LEAN_BULK | MODERATE_BULK`), `start_date`, `end_date` (nullable while active), `start_weight_kg`, `end_weight_kg` (nullable), `target_weight_kg` (nullable), `planned_weeks` (nullable), `start_rate_pct`, `end_rate_pct`, `band_pct` (nullable, dynamic maintenance), `start_tdee_kcal` (nullable), `end_tdee_kcal` (nullable), `max_progress_ratio` (monotonic high-water mark for inverse cut), `scheduled_break_every_weeks` (nullable), `scheduled_break_weeks` (nullable), `diet_breaks_json` (list of started/completed diet breaks with start date, planned days, end date, pre-break kcal), `avg_adherence_pct` (nullable), `avg_kcal` (nullable), `close_reason` (nullable: `TARGET_REACHED | DURATION_ENDED | USER_CHANGED | GUARDRAIL_EXIT`). At most one row has `end_date IS NULL` (the active phase); closed rows form the phase archive.
- `check_in_logs` (version 6): `id`, `date_key`, `phase_id` (nullable), `trend_weight_kg` (nullable), `estimated_tdee_kcal` (nullable), `previous_kcal`, `proposed_kcal`, `applied_kcal`, `applied_protein_g`, `applied_carbs_g`, `applied_fat_g`, `decision` (`APPLIED | KEPT | DIET_BREAK | PHASE_CHANGE | MILESTONE_COMPLETE`), `energy` (nullable `GOOD | MODERATE | LOW`), `sleep` (nullable), `hunger` (nullable), `training` (nullable), `cycle` (nullable `REGULAR | IRREGULAR | ABSENT`), `guardrails_json` (snapshot of active guardrail codes & levels). Persisted for biofeedback history (`SignalStrip`), future analytics, and `CoachSummary`.
- `sync_receipts` (version 9): `command_id` (PK), `status` (`APPLIED | REJECTED | CONFLICT`), `resolved_meal_id` (nullable), `message` (nullable), `processed_at`, `uploaded`. Written atomically with inbox mutations from optional Agent Sync (MCP) so retries stay idempotent and receipts survive process death.

Room 3 runs on the bundled SQLite driver (the same SQLite, with FTS5, on every device); the exported schema lives in `core/data/schemas/`. Settings (theme, diet profile and notes, the plan's mode, body profile, goal, macro choices and check-in day, the Health Connect switches) live in DataStore preferences. The meal planner's draft (§3.1: target, scanned products, exclusions, the session's requests, the plan and the target it was made for) is JSON in its own preferences file (`meal_plan_draft.preferences_pb`, `MealPlanDraftRepository`), outside Room and its schema versions; it belongs to one date and is ignored once the date rolls over. Version 3 replaced `daily_targets`: the migration turns the old targets (from the preferences) into the first budget, an old training set into the bonus with the same weekly total, an old weight goal into a guided plan, and each old override into a day kind.

### 4.2 Read-Only Nutrition Core (`assets/nutrition_core.db`)

- Generated reproducibly via `uv run scripts/build_nutrition_db.py` (never manually edited binary). USDA inputs are pinned by SHA-256 (Foundation Foods 2026-04-30, SR Legacy 2018-04), so a rebuild is byte-identical; foods without energy and macros, baby food, restaurant and branded subsets are skipped.
- Uses **USDA Foundation / SR Legacy** plus curated foods in an FTS5-indexed SQLite database.
- CREA is thin on modern plant-based staples, so the script also merges `scripts/data/plant_based_staples.json`, a small curated file (values from USDA or verified labels, source cited per row, `source = CURATED`). It covers at least: tofu (plain, smoked, silken), tempeh, seitan, textured soy protein, plain soy yogurt, plant drinks (soy, oat, almond; unsweetened and sweetened), nutritional yeast, pea and soy protein powder, hummus, peanut and almond butter, vegan pesto, dried vs cooked legumes (chickpeas, lentils, beans) with an explicit `yield_factor` on each pair, red lentil and chickpea pasta (dry), a mozzarella-style plant cheese and a pea-protein burger.
- Hand-selected USDA staples use `scripts/data/usda_italian_names.json`. [Italian localization](docs/food-localization.md) supplies additional names and aliases after all nutritional fields, diet rules, pairings and icons are fixed. The CREA table is an optional input (`--crea file.csv`, format in the script's docstring) and is not merged yet.
- `yield_factor` is cooked grams per raw gram, derived from the energy of a raw/cooked pair (cooking moves water, not energy), and set on both rows of the pair.
- Schema (version 4): `foods(id, name_en, name_it, category, weight_state, kcal_100g, protein_100g, carbs_100g, fat_100g, yield_factor, diet_class, source, icon, staple, aliases_it)` + `foods_fts` virtual table (unicode61 tokenizer, diacritics removed) + `nutrients(code, key, unit)` + `food_nutrients(food, nutrient, amount)`, one row per value the source reports (a missing row is unknown).
- **Nutrients:** 34, the ones USDA reports for most common foods (over 85 % of the originally curated Italian rows): fibre, sugars; saturated, mono- and polyunsaturated fat, ALA, EPA, DHA, cholesterol; sodium, potassium, calcium, iron, magnesium, phosphorus, zinc, copper, manganese, selenium; vitamins A (RAE), C, D, E, K, B1, B2, B3, B5, B6, folate (DFE), B12, choline; caffeine, alcohol. Trans fats and iodine are left out (too few values). Keys and units match `Nutrient` in `core:model`. Curated rows with a branded label take the label's nutrients; plain plant drinks, soy yogurt and nutritional yeast are the unfortified products (no B12 or vitamin D), each with a `_fortified` row. Open Food Facts labels add theirs (grams converted to each unit; sodium from salt when missing). AI estimates carry none, and prompts never see nutrients. `diet_class` is the narrowest profile that allows the food: `PLANT` (all profiles), `VEGETARIAN` (dairy, eggs, honey), `PESCATARIAN` (fish and seafood), `OMNIVORE` (meat). The script assigns it from the source category and the curated file.

### 4.3 Backup (`kateki-backup-<date>.zip`)

- `kateki-backup.json` (`format = "kateki-backup"`, `version = 9`): app version, export time, settings (with the plan, optional experience & body fat %, dismissed guardrails, and supplements), meals with their items (and their nutrients), optional `groupId` (version 7) and what was typed, presets, learned portions, plan budgets, day kinds, `phases` (active + archive), `check_in_logs`, and the weight log. Versions 1 to 6 still restore, converted cleanly (v1–v5 without `phases` synthesize or leave phases empty cleanly, without `check_in_logs` default to empty, and v1–v6 without `groupId` default to standalone meals). A backup with a supplement this version cannot read is refused before anything changes. Photos sit in `photos/` and the JSON refers to them by that path.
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
   - For weighed text, check the full scanned catalogue and single-food presets for unique names. Use local values only if every entry resolves. An explicit tap on a compatible database result logs that row directly. Corrections can reweigh uniquely named existing ingredients (§3.1).
2. **Call 1 — Read the meal** (multimodal, JSON schema, no tools):
   - Input: compressed WebP photo (optional) + text/transcribed voice + top 15 `user_food_memory` entries (with refs) and the diet profile in the system prompt.
   - The model lists every food as an item (cooking fats, oils and sauces always separate, `is_added_fat = true`) with: display `name`, an English `search` query written the way USDA names foods ("rice white long-grain cooked"), `brand` when a packaged product is named, `ref` when it is one of this person's foods (or, when refining, a current item), `weight_state`, `portion_reasoning`, `grams`, its own `per_100g` estimate (the fallback), and at most one clarification.
3. **Lookup (Kotlin, 0 LLM calls):** every item without a ref that grounds is looked up in parallel: `nutrition_core.db` by its `search` query and by its name (diet-aware ranking, §5.3, up to 10 candidates: the query's best 6, up to 2 further rows of its 30-row pool in the item's state between 0.8× and 1.25× the model's own kcal estimate, so "chocolate milk" written for milk chocolate still offers the candy, and the name's best 2), this person's foods and saved-meal items by shared words, and Open Food Facts when the item names a brand. Each candidate is registered under the ref the model will see (`db:`, `mem:`, `preset:`, `off:`). Items and clarification options with the same search, name, brand and weight state share one lookup. A bounded in-memory cache on the read-only database reuses results for the same query, profile, state and limit.
4. **Call 2 — Match** (text only, JSON schema, low reasoning effort where the model accepts it): the model gets each item with its own estimate, brand when present and numbered candidates (with `convertible: true` when raw↔cooked conversion is available), and returns the 0-based `choice` index per item, or `-1` when no candidate is the same food. An out-of-bounds choice is dropped, and an unconvertible RAW↔COOKED mismatch with a large kcal gap falls back to the model's estimate. Text-only Call 1 also runs at low reasoning effort (photos keep full effort), and a text answer completely unrelated to a long input, or one with fewer than half as many items as the weights the text states (at least three), is retried once; the second answer replaces the first only when no worse, and a meal that still looks misread fails instead of being saved short. With nothing to match (all items tied to personal foods, or no candidates at all) Call 2 is skipped.
   - A malformed item or missing portion fails the estimate. A logged item must have positive grams. A clarification may still offer zero added fat. The model never sees tools, so every provider behaves the same; adapters that cannot enforce a JSON schema write it into the system prompt instead.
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
- **Anti-Spam Clarification Gate:** Discard `clarification` silently if all items originate from `PRESET`/`user_food_memory`, if `options.size !in 2..3`, or if it is too small to matter: keep it only when the spread between its options is at least 120 kcal (40 kcal when added fat varies) **or** at least 5 g protein (a soy vs oat drink barely moves kcal but changes protein a lot). Options that fall outside the active `diet_profile` are dropped first.
- **Local preferences.** Confirmed portions come from diary history. Explicitly preferred database results stay in local settings. Clarifications and edits never write to `user_food_memory`.
- **Pantry:** a product logged from its barcode or label also becomes one of the person's foods (`user_food_memory`, no correction counted, at its pack portion; a food already learned stays as it is), so typing or photographing it later grounds to its label, offline, ahead of the generic table row: it is a candidate whenever its name shares a word with the item, among the 200 foods with the most corrections (then the most recent), and reaches the first prompt only among the top 15. The first correction replaces the pack portion. A product the diet profile rules out is logged but not kept, so the profile's own version still wins when the food is typed later.

### 5.3 Diet Profile

`diet_profile` and `diet_notes` (§3.5) shape estimation at three points:

- **Prompt prior (Call 1):** the system prompt states the profile and the notes. Ambiguous items resolve to the version the profile allows unless the user explicitly says otherwise. With `VEGAN`: *"caffè macchiato"* → soy drink, *"yogurt greco"* → Greek-style soy yogurt, *"pesto"* → vegan pesto without cheese, *"ragù"* or *"burger"* → soy, legumes or seitan, cooking fat → plant oil, never butter. `VEGETARIAN` and `PESCATARIAN` apply the same rule to meat (and, for vegetarians, fish).
- **FTS5 ranking:** candidates whose `diet_class` the profile allows are boosted; the others are demoted and flagged `diet_conflict: true`, not removed, so a food the user names explicitly still grounds.
- **Clarifications:** never ask what the profile already answers (no *"Butter or oil?"* for `VEGAN`). Ask what changes the macros instead: *"Soy or oat drink?"*, *"Olive oil? [0] [1 tbsp] [2 tbsp]"*.

The `:eval` golden set includes meals logged under `VEGAN`, and metrics are reported per profile.

### 5.4 Meal Planner Engine

`MealPlannerEngine.plan(MealPlanRequest): MealPlanProposal` (`AgentMealPlannerEngine`, behind `ConfiguredMealPlannerEngine` on the user's provider) reuses the estimate's lookup and matching, in up to three calls:

1. **Plan** (main model, multimodal, JSON schema, no tools): the system prompt holds the diet profile and notes, the top 15 `user_food_memory` entries and up to 10 usuals as ideas; the request holds the day (targets, consumed, remaining, today's ready meals with their macros), an optional concise active-phase context line (e.g. cut → favor satiety/volume; diet break → carb-focused reload; lean bulk → easy-to-digest carb surplus), the target's numbers (required, plus suggested macros for a custom kcal), the scanned products and the current plan's items (registered under `scan:` and `item:` refs, so the model doses against their exact values and they ground with no lookup), the exclusions, the last 6 requests and this turn's words. The model answers items, grams and a short note; ingredients still to be cooked are dosed `RAW`.
2. **Match** (fast model): every other item is looked up and matched as in §5.1.
3. **Recalibrate** (fast model, low effort, only when the grounded totals miss a required number: kcal beyond 7 % or a macro beyond 6 g): moves only unpinned grams; kept only when it lands closer, and a failed call keeps the grounded plan.

Pinned items keep their exact grams and come back if the model drops them, unless excluded; items tied to a current one keep its id. Every item passes `AtwaterValidator`; totals are Kotlin's. The draft and its proposal never reach Room until `Registra nel diario`.

---

## 6. Evaluation Harness (`:eval` JVM Module)

- Dataset: `eval/golden_meals.json` containing 20–30 real weighed meals (photo path, text note, ground-truth grams/kcal/macros, expected raw/cooked state). Each meal carries its dietary profile, optional diet notes and language; expected items are matched by keyword against estimated item names. The file and `eval/photos/` stay out of Git (they are the user's meals); `eval/golden_meals.example.json` documents the format with illustrative, unweighed numbers. `scripts/eval_import.py` builds further sets in `eval/sets/` from NutriBench v2 (text), Nutrition5k (photos) and Kateki backups (the user's weighed meals); `--golden` takes several, and results are also reported per set. A fixed 30 % of each set is the holdout split (`--split`), `--repeat` measures run-to-run noise, and `eval/README.md` sets the rules for optimizing against the eval.
- CLI command: `./gradlew :eval:run --args="--provider=gemini --model=gemini-4-hydrogen"`. The key comes from `KATEKI_API_KEY` or the provider's usual variable (`GEMINI_API_KEY`, `ANTHROPIC_API_KEY`, `OPENAI_API_KEY`, `OPENROUTER_API_KEY`). Meals run one at a time through `AgentMealEstimationEngine` with the committed `nutrition_core.db`, live Open Food Facts and no personal memory or presets. Results print as a table (overall and per profile) and land in `eval/build/eval-report.json` with every case's items.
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
- **v0.2 (in progress):** built: whole-notebook backup and restore, the offline estimation queue, repeat and batch portions, the home screen widget and launcher shortcuts, the three-tab navigation, day navigation and copy-yesterday, the weight log with the EWMA trend, adaptive TDEE, the plan (profile, goal, derived macros, training split, versioned budgets, weekly check-in, onboarding), Health Connect weight sync, the Open Food Facts cache, nutrients beyond the macros (data, backfill, meal sheet, Health Connect, the weekly nutrient panel with supplements), the coach export (Markdown of the last 14 days to the clipboard), nutrition-label scan for unknown barcodes into the local cache, the zero-token macro closer, gallery pick and Share to Kateki, the learned portions in settings, and the meal planner (`Programma pasto`, §3.1, §5.4). Free-form estimates use the agent. Weighed entries can use verified local rows and exact saved foods (§3.1, §5.1). Open GitHub issues track the rest.
