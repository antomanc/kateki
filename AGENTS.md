# Kateki

Android nutrition notebook: Kotlin, Jetpack Compose, local-first, bring-your-own AI key. Read only what your task touches: `SPEC.md` (§2 UI, §3 features, §4 persistence, §5 `:core:ai`, §7 scope), `DESIGN.md` + `prototype/ui-mockup.html` (Sumi & Washi visual rules), `eval/README.md` (benchmarks), `docs/mcp-sync.md` (self-hosted MCP & sync), and `docs/releasing.md` (releases & R8 smoke test).

Package root & applicationId: `dev.antomanc.kateki` (debug suffix `.debug`). Toolchain: Gradle 9.9, AGP 9.5, Kotlin 2.5, Compose BOM 2026.11, Room 3 (KSP) on bundled SQLite, DataStore; compileSdk 37.2, targetSdk 37, minSdk 34. Versions live in `gradle/libs.versions.toml`; module setup lives in `build-logic/`. Prefer current stable APIs over deprecated ones: warnings are errors.

## Scope

Work on the milestone or task the user asked for (`SPEC.md` §7) and stop at its boundary. Live free-form estimation runs on `AgentMealEstimationEngine` (`FakeMealEstimationEngine` remains for tests).

## Modules

| Module | Kind | Owns | Depends on |
| --- | --- | --- | --- |
| `core:model` | pure JVM | Domain models, nutrition & Atwater math, micronutrients, metabolic trend, phases & guardrails, macro closer ranker, meal planner contracts | — |
| `core:ai` | pure JVM | `LlmClient` adapters, `MealEstimationEngine`, `MealPlannerEngine`, `AtwaterValidator`, `ClarificationGate`, prompts | `core:model` |
| `core:nutrition` | pure JVM | Bundled SQLite FTS5 `nutrition_core.db` reader & staples, Open Food Facts client | `core:model` |
| `core:sync` | pure JVM | `SyncSnapshotV1`, inbox commands/receipts, fingerprint & overlay engine, backup v7 importer | `core:model` |
| `core:data` | Android lib | Room (`kateki.db`), repositories, backup/restore JSON, planner drafts DataStore, API/sync token stores, Health Connect & opt-in MCP sync | `core:model`, `core:nutrition`, `core:sync` |
| `app` | application | Compose shell (`ui/app/`, `ui/diary/`, `ui/trend/`, `ui/settings/`, `ui/plan/`, `ui/camera/`, `ui/shared/`), ViewModels, `MealEstimator`/WorkManager queue, Glance widget, Android 16+ AppFunctions, launcher/share entrypoints | all `core:*` |
| `mcp` | pure JVM | Self-hosted Ktor MCP Streamable HTTP server & Snapshot+Inbox store (`docs/mcp-sync.md`) | `core:model`, `core:nutrition`, `core:sync` |
| `eval` | pure JVM | `./gradlew :eval:run` harness against golden sets (`eval/README.md`) | `core:model`, `core:ai`, `core:nutrition` |

UI reaches AI only through `MealEstimationEngine` / `MealPlannerEngine` and domain models; wire DTOs, Ktor, and prompt text stay inside `core:ai`.

## UI

- Build screens with custom primitives in `app/src/main/kotlin/dev/antomanc/kateki/ui/components/` and follow `DESIGN.md`; avoid Material visible chrome (`TopAppBar`, `FloatingActionButton`, `ElevatedCard`, `OutlinedTextField`, `Slider`) except `NavigationBar`/`NavigationRail` restyled in `KatekiNavigation`.
- Model mutually exclusive UI state with explicit sealed types (no parallel booleans or nullable ids). Route all tab toasts and undo actions through `ActiveToast` and `ui/shared/ToastHost`.
- Visual tokens come from `ThemeTokens` (Washi light, Sumi dark; never `#000000`). Use 2dp/4dp spacing, hairlines and whitespace over drop shadows/cards, `InkButton`/`PressScale` on tappable surfaces, bundled fonts (`res/font/`: Newsreader, Inter, JetBrains Mono), `fontFeatureSettings = "tnum"` on numeric text, and the shared no-bounce spring or `(0.22, 1, 0.36, 1)` easing (instant under `LocalReducedMotion`).
- Strings live in `app/src/main/res/values/strings.xml` plus `values-it`, `values-es`, `values-fr`, `values-de`, and `values-pt-rBR` with identical keys and format arguments (`python3 scripts/check_strings.py`).
- The Glance widget uses `ThemeTokens` and `HeroLine` bitmaps for custom fonts (`WidgetScreenshotTest`).
- Intentional visual changes require `./gradlew recordRoborazziDebug` (covering `360×800dp` and `720×840dp` in Washi & Sumi with `LocalReducedMotion = true`), inspecting the PNGs, and naming changed goldens; for small changes verify only the affected screen's goldens instead of the full suite. When the day screen, meal sheet, or widget changes visibly, also run `ReadmeScreenshotTest` outputs through `uv run scripts/readme_images.py`.

## AI and data

- Non-macro nutrients come only from curated rows, `nutrition_core.db`, or Open Food Facts labels (never AI; missing is unknown, never zero; prompts never carry nutrients; `NutrientIntake` tracks energy coverage).
- Meal and day totals are computed in Kotlin from `MealItem` rows (`grams / 100.0 * per_100g`), `remaining = target - consumed`, ignoring LLM totals.
- Diary estimation runs through `MealEstimator` (2–3 non-tool LLM calls + parallel local lookup, 240s socket timeout → `ERROR`, connect failure → offline queue, impossible values fail instead of dropping, added fats as `is_added_fat = true` rows). Every `MealEstimate` passes `AtwaterValidator` and `ClarificationGate` before saving.
- `user_food_memory` stores only scanned packaged products (`off_*`, no `usual_grams` in prompts). Planner drafts stay per-date in `MealPlanDraftRepository` (outside Room/backups), and planner context photos are deleted right after use.
- Backups exclude API keys, Health Connect switches, and AppFunctions switches; schema changes bump `BackupService.VERSION` and remain backwards-compatible.
- Meal photos are private WebPs under `filesDir/meal_photos/` (`MealPhotoStore.import`, never persisted `content:` URIs). API keys live in Keystore storage; never log keys, auth headers, prompts, or photos.
- `nutrition_core.db` is generated via `uv run scripts/build_nutrition_db.py` (never hand-edit the binary). Room schema changes bump the DB version, add a migration, commit `core/data/schemas/` JSON, and test under Robolectric.
- Health Connect sync details (`NutritionSync.kt`, `WeightSync.kt`, `health_pending` deferral) live in `core/data/src/main/kotlin/dev/antomanc/kateki/core/data/health/NutritionSync.kt` and `WeightSync.kt`.
- Eval rules (never commit real golden sets, read keys from env vars, tune on `--split=dev` only): read `eval/README.md`. After changing prompts, schemas, or FTS5 scoring, run `./gradlew :eval:run` when configured and report `MAE_kcal` and `Grounding_Rate_%` deltas.

## Checks & code

- Scale checks to the change: for small, focused edits run `./gradlew ktlintCheck detekt` (or `ktlintFormat`) plus the targeted test class/module (`--tests ...`); run the full `scripts/verify.sh` (`check_strings.py`, `check_agent_docs.py`, `ktlintCheck detekt`, `testDebugUnitTest`, `verifyRoborazziDebug`, `assembleDebug`) only for larger or cross-module changes and before releases. Limited RAM: run one Gradle build at a time per checkout.
- Run `./gradlew ktlintFormat` to fix style; detekt 2 loads Compose rules and any rule override in `config/detekt/detekt.yml` or `.editorconfig` must state its reason.
- If a test contradicts the task, stop and report it; never weaken assertions, skip tests, or re-record snapshots just to get green without an intended visual change.
- ViewModels expose a single `StateFlow<XxxUiState>` and function events, staying under 500 lines (move repository work to helpers like `DayEdits`). Handle errors explicitly, propagate `CancellationException`, leave no `TODO` stubs or commented-out blocks, and prefer small, single-task commits (using an independent `code-review` or fresh-context review when a diff is non-trivial).
