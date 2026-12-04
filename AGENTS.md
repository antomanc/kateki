# AGENTS.md — Engineering Rules & Guardrails for Kateki

Read `SPEC.md` completely before writing code. This project prioritizes **SOTA AMOLED UI/UX** and **deterministic, verifiable calorie estimation**. Do not cut corners with boilerplate Material 3 screens or loose LLM glue.

Package root: `dev.antomanc.kateki`. Application id `dev.antomanc.kateki`, debug suffix `.debug`. Sibling apps with the same toolchain and conventions: `~/dev/ameki`, `~/dev/tameki` (look there for working Gradle, build-logic and Roborazzi setups before inventing new ones).

The machine has limited RAM: never run two Gradle builds at once in the same checkout.

---

## 1. Repository & Module Structure

Keep boundaries strict so UI, persistence, AI orchestration, and evaluation remain independently testable:

- `:core:model` — Pure Kotlin domain models (`Meal`, `MealItem`, `MealInput`, `MealEstimate`, `WeightState`, `Clarification`). Zero Android or networking imports.
- `:core:data` — Room database (`kateki.db`), FTS5 reader for `nutrition_core.db`, Open Food Facts client, encrypted API key store, Health Connect writer.
- `:core:ai` — `LlmClient` adapters (Gemini, Anthropic, OpenAI-compatible), bounded 2-turn `MealEstimationEngine`, Atwater validator, anti-spam clarification gate, prompt templates.
- `:app` — Jetpack Compose UI, ViewModels, `ThemeTokens`, custom primitives (`ui/components/`), CameraX/ML Kit barcode sheet, `SpeechRecognizer` wrapper, Roborazzi screenshot tests.
- `:eval` — Pure JVM CLI harness running `:core:ai` + `:core:data` (FTS5) against `golden_meals.json`.
- `scripts/build_nutrition_db.py` — Reproducible generator for `nutrition_core.db`.

**Dependency rules:**

- `:app` NEVER imports Ktor, JSON wire DTOs, or prompt strings.
- `:core:ai` NEVER imports Compose or Android UI classes.
- Never jump ahead of the milestone requested by the user.

---

## 2. Hard UI/UX Rules (Anti-Slop Guardrails)

1. **Banned Material 3 Chrome:** Do NOT use `TopAppBar`, `CenterAlignedTopAppBar`, `NavigationBar`, `FloatingActionButton`, `ElevatedCard`, `OutlinedTextField`, or `Slider` in user-facing screens. Use the 5 custom primitives in `:app/.../ui/components/` (`SurfaceCard`, `PressScale`, `OdometerNumber`, `GramRuler`, `InputDock`).
2. **No Hardcoded Visuals:** All colors must come from `ThemeTokens`. All spacing/padding must lie on the `4.dp` grid (`4, 8, 12, 16, 20, 24, 32`). No elevation shadows on AMOLED surfaces—use `BorderSubtle` / `BorderInteractive` hairlines.
3. **Typography Discipline:** Every numeric readout (kcal, macros, grams, timestamps) MUST apply `fontFeatureSettings = "tnum"`.
4. **Tactile Feel:** Interactive surfaces use `PressScale` (`indication = null`, spring scale `0.97f` + haptic tick), never grey Material ripples.
5. **Localization Parity (EN + IT):** Zero hardcoded user-facing strings in Kotlin/Compose. Every new key in `res/values/strings.xml` MUST be added simultaneously to `res/values-it/strings.xml`.
6. **Foldable Verification:** Every primary screen must render cleanly at both `360dp x 800dp` (narrow cover) and `720dp x 840dp` (unfolded) without horizontal overflow, stretched cards, or unreachable bottom actions.

---

## 3. Hard AI, Data & Security Rules

1. **Zero LLM Arithmetic:** Never persist or display totals returned by an LLM. Meal and daily totals MUST be computed deterministically in Kotlin from `MealItem` rows (`grams / 100.0 * per_100g`).
2. **Bounded Agent Loop:** `MealEstimationEngine` MUST cap execution at **2 LLM turns maximum**, execute tool calls in parallel (`coroutineScope { async { ... } }`), and enforce HTTP timeouts with graceful fallback to `ERROR` state (never infinite loading).
3. **Mandatory Validation:** Every `MealEstimate` (from LLM or Open Food Facts) MUST pass through `AtwaterValidator` and `ClarificationGate` before saving to Room.
4. **Strict Separation of Cooking Fats:** Prompts and JSON schemas must require oils, butter, and dressings to be emitted as separate `MealItem` rows with `is_added_fat = true`.
5. **Private Photos & Secrets:**
   - Compress meal photos to WebP in `filesDir/meal_photos/` (~80–120 KB). Never write to shared Gallery/MediaStore.
   - Store API keys in Android Keystore-backed encrypted storage. Never log API keys, auth headers, or raw user prompts/photos in Logcat.
6. **Reproducible Nutrition DB:** Never hand-edit `nutrition_core.db`. Any taxonomy, synonym, or yield-factor change belongs in `scripts/build_nutrition_db.py`.

---

## 4. Mandatory Verification Gate

Before marking any task complete, run these commands and ensure **zero errors/warnings**:

```bash
# 1. Static analysis & formatting
./gradlew ktlintCheck detekt

# 2. Unit tests (Atwater validator, FTS5 matching, clarification gate, ViewModels, EN/IT string parity)
./gradlew testDebugUnitTest

# 3. Visual regression snapshots (360dp cover + 720dp unfolded)
./gradlew verifyRoborazziDebug

# 4. Full debug APK build
./gradlew assembleDebug
```

- When intentionally changing UI layouts/components, run `./gradlew recordRoborazziDebug`, inspect the generated PNGs at both `360dp` and `720dp` for alignment/contrast/overflow defects, and mention the updated snapshots in your summary.
- When modifying prompts, tool schemas, or FTS5 scoring (Milestone 2+), also run `./gradlew :eval:run` (if a golden set and key are configured) and report `MAE_kcal` and `Grounding_Rate_%` deltas.
- If a test contradicts the task, stop and report the conflict. Never change an expected value, skip a test or re-record a snapshot just to get a green build.

---

## 5. Code Quality & Delivery Standards

- No `TODO` placeholders, commented-out blocks, or swallowed `catch (e: Exception) {}` in committed code.
- Prefer small, cohesive files and explicit state classes (`UiState` + sealed `UiEvent`) over god-ViewModels.
- Keep commits/PRs tightly scoped to a single milestone task. When asked for Milestone 0, do not add Ktor, Room, or real API networking unless explicitly requested.
