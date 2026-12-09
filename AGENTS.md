# Kateki

Android nutrition notebook: Kotlin, Jetpack Compose, local-first, bring-your-own AI key. Product and technical spec: `SPEC.md`. Visual system: Sumi & Washi, specified in SPEC §2 (tokens, fonts, motion, primitives, layout) and `DESIGN.md` (rules and component character), with `prototype/ui-mockup.html` as the interactive reference. Read the SPEC sections your task touches: §2 for any UI work, §4 for persistence, §5 for anything in `:core:ai`, §7 for milestone scope.

Package root and application id: `dev.antomanc.kateki`, debug suffix `.debug`.

Toolchain: Gradle 9.9 with AGP 9.5 (built-in Kotlin), Kotlin 2.5, Compose BOM 2026.11, Room 3 (KSP) on the bundled SQLite driver, DataStore; compileSdk 37.2, targetSdk 37, minSdk 34. Versions live only in `gradle/libs.versions.toml`; module setup lives in the `build-logic` convention plugins (`kateki.jvm.library`, `kateki.android.library`, `kateki.android.compose`, `kateki.android.application`). Prefer the current stable API over a deprecated one: warnings are errors.

## Scope

Work on the milestone the user asked for (SPEC §7) and stop at its boundary. Milestones 0, 1 and 2 are done: estimation runs on the BYOK agent (`AgentMealEstimationEngine`) for every meal, with no local estimator and no manual food search, and `FakeMealEstimationEngine` remains for tests. v0.2 work so far: backup and restore, the offline queue, repeat and portions, the widget and launcher shortcuts, the three tabs, day navigation, the weight trend with adaptive TDEE, the plan (body profile, goal, derived macros, training split, versioned budgets, weekly check-in, three-step onboarding), Health Connect weight sync, the Open Food Facts cache, nutrients beyond the macros in the data, the meal sheet, the trend tab's weekly panel with supplements, the coach export, the label scan for unknown barcodes (kept in the Open Food Facts cache), the zero-token macro closer (tap the hero's macros), gallery pick in the camera sheet and Share to Kateki (`ShareLaunch`), the learned portions in Settings, and the meal planner (`Programma pasto`, a sheet on today that plans a meal with `MealPlannerEngine` and logs it) (SPEC §3, §4, §5.4).

## Modules

| Module | Kind | Holds | May depend on |
| --- | --- | --- | --- |
| `core:model` | pure JVM | domain models (`Meal`, `MealItem`, `MealInput`, `MealEstimate`, `WeightState`, `Clarification`), nutrition math, nutrients beyond the macros (`Nutrient`, `Micronutrients`, `NutrientIntake`, `NutrientReferences`, `NutrientPanel`, `Supplement`), the coach export (`CoachSummary`), `MetabolicEngine` (weight trend, TDEE), the plan (`PlanSettings`, `PlanBudget`, `EnergyMath`, `MacroPlanner`, `CheckIns`), the macro closer's ranker (`MacroCloser`), the meal planner's domain (`MealPlanTarget`, `MealPlanDraft`, `MealPlanProposal`, `MealPlanRequest`) | nothing |
| `core:ai` | pure JVM | `LlmClient` adapters, `MealEstimationEngine`, `MealPlannerEngine` (`AgentMealPlannerEngine`, `FakeMealPlannerEngine`), `AtwaterValidator`, `ClarificationGate`, prompts | core:model |
| `core:data` | Android lib | Room (`kateki.db`), `PlanRepository` (versioned budgets, day kinds), `nutrition_core.db` asset install, `MealPlanDraftRepository` (today's planner draft, in its own DataStore file, outside Room and backups), API key store, Health Connect meal writer and weight sync | core:model, core:nutrition |
| `core:nutrition` | pure JVM | the food sources the agent grounds in: `nutrition_core.db` reader (FTS5 search, ranking, the macro closer's staples) on the bundled SQLite, Open Food Facts client | core:model |
| `app` | application | Compose UI (`ui/app/` the shell, one package per tab: `ui/diary/`, `ui/trend/`, `ui/settings/`; `ui/plan/`, `ui/camera/`, and `ui/shared/` for what tabs share), ViewModels, `ThemeTokens`, `ui/components/`, camera/barcode sheet, speech wrapper, `MealEstimator` and its WorkManager queue, the Glance widget, launcher shortcuts and `ACTION_SEND` (`platform/ShareLaunch`) | everything |
| `eval` | pure JVM | `./gradlew :eval:run` over `eval/golden_meals.json` (SPEC §6) | core:model, core:ai, core:nutrition |

The UI reaches AI only through `MealEstimationEngine` and domain models; wire DTOs, Ktor and prompt text stay inside `core:ai`.

## UI

- Screens are built from the primitives in `app/.../ui/components/` (SPEC §2.3: `PressScale`, `OdometerNumber`, `InkProgressBar`, `MacroRow`, `GramRuler`, `InputDock`) and follow `DESIGN.md`. Material 3 supplies theming and behaviour; its visible chrome (`TopAppBar`, `FloatingActionButton`, `ElevatedCard`, `OutlinedTextField`, `Slider`) each has a custom counterpart to use instead. Navigation is the exception: `KatekiNavigation` restyles M3's `NavigationBar` (compact) and `NavigationRail` (from 600dp) in Washi and Sumi (SPEC §2.4).
- UI state is explicit: what can be one of several things at a time is a sealed type holding only that case's data (`DayOverlay`, `CameraTarget`, `MealPlannerStatus`, `PlannerEntry`, `CloserSuggestions`, `BarcodeScanState`, `ComposerState`, `AppOverlay`, `CameraState`, `OnboardingState`, `BackupState`, `SupplementEditorState`, `FoodMemoryEditState`; `MealState` in `core:model`), never parallel booleans or nullable ids. A toast and the undo it offers travel together (`ActiveToast`); every tab shows its toasts through `ui/shared/ToastHost`.
- Colors come from `ThemeTokens` (Washi light, Sumi dark; never `#000000`). Spacing is a multiple of 2dp, mostly 4dp. Nothing on the page is boxed: rows are separated by hairlines; only the dock, sheets and toasts float.
- Fonts are bundled in `res/font/`: Newsreader for numerals and titles, Inter for UI text, JetBrains Mono for micro-labels.
- Motion uses the shared no-bounce spring (`Spring.DampingRatioNoBouncy`, `stiffness = 450f`) or the `(0.22, 1, 0.36, 1)` easing. Never a bouncy spring or overshoot.
- Numeric text (kcal, macros, grams, times) uses the shared tabular-figures style (`fontFeatureSettings = "tnum"`), so digits stay put while animating.
- Tappable surfaces use `PressScale`.
- Strings live in `res/values/strings.xml` (English) and in `values-it`, `values-es`, `values-fr`, `values-de` and `values-pt-rBR` with the same keys; a new string goes into all six, and `python3 scripts/check_strings.py` (no Gradle, under a second) confirms keys and format arguments agree.
- The widget (`app/.../widget/`) is Glance: colours still come from `ThemeTokens`, and text that needs the app's fonts is drawn to a bitmap mask and tinted (`HeroLine`). `WidgetScreenshotTest` renders it through `GlanceRemoteViews`, as a launcher does.
- The README's pictures are goldens too: `ReadmeScreenshotTest` writes English screenshots to `docs/screenshots/`, and `uv run scripts/readme_images.py` composes the banner, the foldable-and-widget picture and the social preview in `docs/images/` from them. Re-run both when the day screen, the meal sheet or the widget changes visibly.
- Every tab and sheet has a Roborazzi test at 360×800dp (cover display) and 720×840dp (inner display), in both Washi and Sumi. Goldens are committed in `app/src/test/screenshots/`. After an intended UI change run `./gradlew recordRoborazziDebug`, look at the PNGs before calling UI work done, and mention which ones changed. Tests render with `LocalReducedMotion = true` so infinite animations stay still.

## AI and data

- Nutrients beyond the macros come only from the tables and labels (`nutrition_core.db`, curated rows, Open Food Facts); an AI estimate knows none, and a missing nutrient is unknown, never zero. Totals say how much of the energy they cover (`NutrientIntake`), and prompts never carry nutrients.
- Meal and daily totals are computed in Kotlin from `MealItem` rows (`grams / 100.0 * per_100g`). Totals an LLM returns are ignored. Day totals are the sum of the rounded meal totals, and `remaining = target - consumed` (SPEC §5.2), so the list always adds up to the hero.
- Diary estimates go through `MealEstimator` (submit, retry, the offline queue), which knows what is in flight; the UI does not call the engine for new meals.
- A backup never holds API keys or the Health Connect switches. A change to its JSON bumps `BackupService.VERSION`, and restore keeps reading the older versions.
- `MealEstimationEngine` makes 2 LLM calls (3 when a text read looks wrong and is read once more): one reads the meal into items, Kotlin looks every item up in parallel, one picks each item's row among the candidates. Neither call uses provider tools. Every HTTP call has a timeout (240 s, socket included: reasoning models stay silent while they think) that ends in the meal's `ERROR` state, never in the offline queue (a connection that cannot be opened is offline and queued); a queued meal gets 8 of the worker's 10 minutes. An item whose values are impossible fails the estimate instead of being dropped.
- Every `MealEstimate`, from an LLM or Open Food Facts, passes `AtwaterValidator` and `ClarificationGate` before it is saved.
- The meal planner (`ui/diary/MealPlanner*`) keeps today's draft in `MealPlanDraftRepository`, never in Room or a backup. Its grams, scans and logged plans never teach `user_food_memory`, and its photo is context for one turn: deleted once sent, replaced, removed or left, never the logged meal's photo.
- Oils, butter and dressings are separate `MealItem` rows with `is_added_fat = true`, in prompts and JSON schemas alike.
- Meal photos are WebP files in `filesDir/meal_photos/`, private to the app; a gallery or shared picture is copied in (`MealPhotoStore.import`), never referenced by its `content:` URI. API keys live in Keystore-backed storage. Logs carry no keys, auth headers, prompts or photos.
- `nutrition_core.db` (in `core/data/src/main/assets/`) is generated by `uv run scripts/build_nutrition_db.py` from pinned USDA downloads (cached in `scripts/.cache/`) and `scripts/data/*.json`; change those and regenerate, never the binary. `NutritionCoreTest` runs against the committed file.
- With the meals switch on, Health Connect mirrors each `READY` meal as one `NutritionRecord` (client record id `meal-<id>`) and deletes it when the meal is deleted or leaves `READY`. With the weight switch on, `SyncedWeightRepository` writes Kateki's weigh-ins (client record id `weight-<date>`) and reads the last 90 days of other apps' `WeightRecord`s each time the app comes to the foreground and when the trend tab opens (Health Connect refuses background reads, so a refusal turns the switch off only when the permission is really gone); the later weigh-in of a day wins. A write or delete refused while Health Connect is unavailable waits in `health_pending` and is replayed on the next foreground (`PendingHealthChanges`). Weight is the only thing Kateki reads from Health Connect.
- Golden sets (`eval/golden_meals.json`, `eval/sets/`) stay out of Git: the user's own meals, or public datasets imported by `scripts/eval_import.py` under their own licenses. `eval/golden_meals.example.json` shows the format and its numbers are not measurements. The eval reads the key from an environment variable, never from a flag. `eval/README.md` has the sets, the metrics and the rules for optimizing against them (tune on `--split=dev`, never on holdout).
- A Room schema change bumps the database version, adds a migration, and commits the exported JSON in `core/data/schemas/`.
- Room tests run under Robolectric: Room reads SQLite exception messages to resolve upserts, and the android.jar stubs drop them.

## Checks

- `scripts/verify.sh` runs `check_strings.py`, then the four gates in order: `ktlintCheck detekt`, `testDebugUnitTest` (every module, JVM ones included), `verifyRoborazziDebug`, `assembleDebug`. Run it before calling work done. `scripts/verify.sh --quick` (strings, lint, and the tests of `core:model`, `core:ai`, `core:nutrition`, `eval`) is the fast loop while working, not a substitute.
- ktlint runs as the pinned CLI (`./gradlew ktlintFormat` fixes style) and detekt 2 on top of its defaults; both load the Compose rules (`io.nlopez.compose.rules`). Each deviation in `config/detekt/detekt.yml` and `.editorconfig` carries its reason; add the reason when you add one.
- After changing prompts, tool schemas or FTS5 scoring, run `./gradlew :eval:run` when a golden set and a key are configured, and report the `MAE_kcal` and `Grounding_Rate_%` deltas.
- If a test contradicts the task, stop and report the conflict. Never change an expected value, skip a test or re-record a snapshot just to get a green build.
- The machine has limited RAM: one Gradle build at a time per checkout.

## Code

- A ViewModel exposes one `StateFlow<XxxUiState>` and takes events as functions. Each tab has its own (`DayViewModel`, `TrendViewModel`, `SettingsViewModel`); keep a ViewModel under 500 lines by moving repository work into a helper such as `DayEdits`.
- Catch an exception only where you handle it, and let `CancellationException` propagate.
- Committed code is finished code: no `TODO` stubs or commented-out blocks.
- Commit small, one task per commit, with clear messages.
