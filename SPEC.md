# Kateki — Technical & Product Specification (v0.1)

**Package:** `dev.antomanc.kateki` (debug suffix `.debug`)
**License:** GPL-3.0 with a linking exception for Google Play services, ML Kit and AndroidX (`LICENSE-EXCEPTION.md`). Open source, BYOK, local-first.
**Philosophy:** Calm, on-device Android nutrition notebook (sibling to *Ameki* and *Tameki*). Sub-3-second meal logging, zero accounts, zero paywalls, zero bloat.

Name: 糧記 — *kate* (nourishment, fuel) + *ki* (record, diary).

---

## 1. Platform & Technical Baseline

- **Stack:** Kotlin, Jetpack Compose, Coroutines/Flow, Room (SQLite), Ktor Client, CameraX, ML Kit Barcode Scanning, Health Connect (Android 14+ system API).
- **SDK:** `minSdk = 34` (Android 14+), `compileSdk = 37`, `targetSdk = 37` (same toolchain as Ameki and Tameki: AGP 9.x, Kotlin 2.x).
- **Localization:** Full `values/strings.xml` (English, default) and `values-it/strings.xml` (Italian) from Day 1. Zero hardcoded UI strings. AI responses follow the language of user input.
- **Responsive Layout (Foldable-aware):** Built with `WindowSizeClass`:
  - Compact (`360dp` narrow cover screen, single-hand use): single vertical column, all primary interactions reachable in the lower half.
  - Expanded (`720dp+` unfolded inner display): 2-pane split (`38%` left sticky summary + input dock, `62%` right meal timeline) or centered `maxWidth = 540.dp` sheet.
- **Private Media Storage:** Meal photos are resized (max `1024px` long edge) and compressed to WebP (~80–120 KB) in `context.filesDir/meal_photos/`. Never written to MediaStore/Gallery.
- **Voice Input:** Native Android `SpeechRecognizer` streaming live text into the input pill (provider-agnostic, zero extra cost). `MealInput` retains an optional `audioUri: String?` field for future native-audio providers.

---

## 2. Visual & Interaction Design System ("Precision Instrument" AMOLED)

### 2.1 Color Tokens (`ThemeTokens.kt`)

Pure AMOLED monochrome hierarchy relying on hairline borders rather than drop shadows:

- `BgCanvas`: `#000000`
- `BgSurface`: `#0D0D0F` (cards, bottom sheets)
- `BgElevated`: `#16161A` (input dock, interactive chips)
- `BorderSubtle`: `#12FFFFFF` (7% white, `0.5.dp`–`1.dp`)
- `BorderInteractive`: `#1AFFFFFF` (10% white)
- `TextPrimary`: `#F5F5F7`
- `TextSecondary`: `#8E8E93`
- `TextTertiary`: `#52525B`
- **Semantic Macro Accents (only non-monochrome pixels):**
  - `MacroProtein`: `#38BDF8` (Ice Cyan)
  - `MacroCarbs`: `#F59E0B` (Warm Amber)
  - `MacroFat`: `#FB7185` (Muted Rose)
  - `StatusError`: `#EF4444`

### 2.2 Typography

- **Display & UI:** `Inter` or `Geist` (`Medium` / `SemiBold`, `-0.02em` tracking on headings and hero numbers).
- **Numeric & Micro-labels:** `Geist Mono` or `JetBrains Mono` for uppercase labels (`KCAL`, `PRO`, `CARB`, `FAT`), timestamps (`13:20`), and weights (`140g`).
- **Mandatory:** `fontFeatureSettings = "tnum"` on every numeric text composable so digits never jitter during animation.

### 2.3 Motion, Haptics & 5 Custom Primitives (`ui/components/`)

No default Material 3 chrome (`TopAppBar`, `NavigationBar`, `FloatingActionButton`, `ElevatedCard`, `OutlinedTextField`, `Slider`). Build 5 custom primitives:

1. `SurfaceCard`: `#0D0D0F` fill, `16.dp` radius, `1.dp` `BorderSubtle`.
2. `PressScale`: `clickable(indication = null)` paired with spring scale-down (`0.97f`, `dampingRatio = 0.75f`, `stiffness = 500f`) + subtle haptic tick (`HapticFeedbackType.TextHandleMove`).
3. `OdometerNumber`: vertical per-digit rolling animation (`dampingRatio = 0.82f`, `stiffness = 420f`) for kcal and macro totals.
4. `GramRuler`: custom `Canvas` horizontal tick ruler replacing M3 `Slider` for editing ingredient grams; inertial scroll + haptic tick every `10g`.
5. `InputDock`: floating pill anchored to the bottom edge over a vertical `#000000 -> transparent` scrim, synchronized 1:1 with keyboard via `imePadding()`. Contains text input, voice button (`SpeechRecognizer`), and camera/barcode button.

---

## 3. Single-Screen UX & Flows (v0.1)

### 3.1 Main Day Screen

- **Minimal Header:** Left day selector (`Today` / `Oggi` + prev/next arrows & horizontal swipe across days); right single subtle gear icon for Settings.
- **Calorie & Macro Hero:** Large `48.sp` tabular consumed/remaining kcal figure (`OdometerNumber`), thin `4.dp` progress bar, and 3 compact inline bars for `P / C / F` (`current / target g`).
- **Meal Timeline:** Chronological list of `SurfaceCard` entries:
  - Left `44.dp` rounded WebP thumbnail (if photo exists), meal title, right-aligned kcal, subtitle in mono (`P · C · F` and timestamp).
  - **Optimistic UI:** Submitting immediately inserts a `PENDING` card with spring entrance, blurred thumbnail, and monochrome shimmer; user can close the app while WorkManager/coroutine completes estimation.
  - **Non-blocking Clarification Chip:** If triggered by the deterministic gate, a subtle inline row renders inside the card (e.g., `Cooking oil? [+1 tbsp] [+2 tbsp] [None]`). Tapping applies precomputed deltas in 0 ms and 0 tokens, animates the odometer, and dismisses the chip.

### 3.2 Meal Detail Bottom Sheet (Tap Meal Card)

- Itemized ingredient list showing name, weight (`grams`), `weight_state` badge (`RAW`/`COOKED`), source badge (`Preset`/`CREA`/`USDA`/`OFF`/`Est`), and kcal.
- Tap any ingredient → inline `GramRuler` adjusts grams with instant deterministic macro recalculation in Kotlin.
- Swipe-to-delete any ingredient (primary UX for removing estimated cooking oil/butter).
- Quick actions: **Save as Preset** (1 tap) and **Conversational Refine** input (e.g., *"it was chicken breast, not thigh"*).

### 3.3 Unified Camera & Barcode Sheet

- Single CameraX sheet running live ML Kit barcode detection alongside photo capture.
- Barcode detected → immediate Open Food Facts lookup (0 LLM tokens, editable serving size).
- Photo captured → attaches compressed WebP to `InputDock` so user can either hit Send immediately or add a 3–5 word note/voice dictation (*"deep bowl, 1 tbsp olive oil"*).

### 3.4 Settings Sheet

- **BYOK Provider Config:** Gemini, Anthropic, OpenAI, OpenRouter, and **Custom OpenAI-compatible Endpoint** (custom `baseUrl`, `model`, optional `apiKey` — supports self-hosted bridges/local servers).
- **Secrets:** API keys stored exclusively via Android Keystore-backed encryption.
- **Targets:** Manual daily kcal + P/C/F targets (v0.1).
- **Health Connect:** Single write-only toggle syncing logged `NutritionRecord` entries.
- **Diet profile:** `diet_profile` (`OMNIVORE | VEGETARIAN | VEGAN | PESCATARIAN`, default `OMNIVORE`) as a light radio selector, plus optional `diet_notes`, one line of free text (e.g. *"latte di soia senza zuccheri, yogurt di soia, olio EVO"*). First launch offers the same choice as one skippable screen. Both values live in DataStore preferences and feed `MealEstimationEngine` (§5.3).

---

## 4. Data Architecture

### 4.1 Room Database (`kateki.db`)

All v0.1 and v0.2 tables are defined from Day 1 to avoid disruptive schema churn:

- `meals`: `id`, `timestamp_ms`, `date_key` (`YYYY-MM-DD`), `title`, `photo_uri`, `raw_input`, `status` (`PENDING | READY | ERROR`), `error_message`, `clarification_json`, `clarification_resolved`.
- `meal_items`: `id`, `meal_id` (FK cascade), `name`, `food_db_id` (nullable), `grams`, `weight_state` (`RAW | COOKED | AS_SERVED`), `kcal_per_100g`, `protein_per_100g`, `carbs_per_100g`, `fat_per_100g`, `is_added_fat`, `source` (`PRESET | CREA | USDA | CURATED | OFF | AI_ESTIMATE`).
- `food_presets`: `id`, `alias`, `items_json`, `usage_count`, `last_used_ms`.
- `user_food_memory`: `id`, `canonical_key`, `preferred_name`, `typical_grams`, `weight_state`, `food_db_id`, `macros_per_100g_json`, `correction_count`, `updated_ms`.
- *(v0.2-ready)* `weight_logs`: `date_key` (PK), `weight_kg`, `timestamp_ms`.
- *(v0.2-ready)* `daily_targets`: `date_key` (PK), `kcal`, `protein_g`, `carbs_g`, `fat_g`, `source` (`MANUAL | ADAPTIVE_TDEE`).

### 4.2 Read-Only Nutrition Core (`assets/nutrition_core.db`)

- Generated reproducibly via `scripts/build_nutrition_db.py` (never manually edited binary).
- Combines **CREA** (official Italian food composition tables) and **USDA Foundation / SR Legacy** into an FTS5-indexed SQLite DB (~2–4 MB).
- CREA is thin on modern plant-based staples, so the script also merges `scripts/data/plant_based_staples.json`, a small curated file (values from USDA or verified labels, source cited per row, `source = CURATED`). It covers at least: tofu (plain, smoked, silken), tempeh, seitan, textured soy protein, soy yogurt (plain and Greek-style), plant drinks (soy, oat, almond; unsweetened and sweetened), nutritional yeast, pea and soy protein powder, hummus, peanut and almond butter, vegan pesto, and dried vs cooked legumes (chickpeas, lentils, beans) with an explicit `yield_factor` on each pair.
- Schema: `foods(id, name_en, name_it, category, weight_state, kcal_100g, protein_100g, carbs_100g, fat_100g, fiber_100g, yield_factor, diet_class, source)` + `foods_fts` virtual table (unicode61 tokenizer, diacritics removed). `diet_class` is the narrowest profile that allows the food: `PLANT` (all profiles), `VEGETARIAN` (dairy, eggs, honey), `PESCATARIAN` (fish and seafood), `OMNIVORE` (meat). The script assigns it from the source category and the curated file.

---

## 5. Meal Estimation Engine (Bounded 2-Turn Agentic Loop)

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
2. **Turn 1 — Multimodal Decomposition & Parallel Tool Dispatch:**
   - Input: compressed WebP photo (optional) + text/transcribed voice + top 15 `user_food_memory`/`food_presets` entries injected in system prompt.
   - Model decomposes the meal into discrete ingredients (always separating cooking fats/oils/sauces as independent items) and emits **one parallel batch** of local tool calls:
     - `search_user_memory(queries: List<String>)` — Room lookup (<5 ms).
     - `search_nutrition_db(queries: List<String>, weightStateHint: String?)` — local FTS5 lookup returning top 5 verified CREA/USDA/CURATED candidates with `id`, `weight_state`, `diet_class`, and macros/100g (<15 ms). Ranking is diet-aware (§5.3).
     - `search_branded_off(query: String)` — invoked *only* when an explicit commercial brand/packaged product is detected (~250 ms).
   - Hard cap: if the model emits no tool calls, proceed directly to validation; **never exceed 2 LLM turns**.
3. **Turn 2 — Grounding, Portion Calibration & Structured Output:**
   - Model inspects returned verified rows, selects exact `food_db_id` matches (falling back to AI estimates only when no verified candidate fits), and outputs strict JSON:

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
- **Atwater Validator:** For every item, compute `expectedKcal = 4 * P + 4 * C + 9 * F`. Reject/flag corrupted OFF or AI entries where `P + C + F > 102g` per 100g; if `abs(kcal - expectedKcal) / max(kcal, 1) > 0.15` on an `AI_ESTIMATE` or `OFF` item, normalize kcal to `expectedKcal`.
- **Zero LLM Arithmetic:** Meal totals and daily totals are computed strictly in Kotlin (`grams / 100.0 * per_100g`).
- **Anti-Spam Clarification Gate:** Discard `clarification` silently if all items originate from `PRESET`/`user_food_memory`, if `options.size !in 2..3`, or if it is too small to matter: keep it only when the spread between its options is at least 120 kcal **or** at least 5 g protein (a soy vs oat drink barely moves kcal but changes protein a lot). Options that fall outside the active `diet_profile` are dropped first.
- **Correction Learning Loop:** Every user edit via `GramRuler`, item deletion, or clarification tap updates `user_food_memory` asynchronously so personal portions converge over time.

### 5.3 Diet Profile

`diet_profile` and `diet_notes` (§3.4) shape estimation at three points:

- **Prompt prior (Turn 1 and Turn 2):** the system prompt states the profile and the notes. Ambiguous items resolve to the version the profile allows unless the user explicitly says otherwise. With `VEGAN`: *"caffè macchiato"* → soy drink, *"yogurt greco"* → Greek-style soy yogurt, *"pesto"* → vegan pesto without cheese, *"ragù"* or *"burger"* → soy, legumes or seitan, cooking fat → plant oil, never butter. `VEGETARIAN` and `PESCATARIAN` apply the same rule to meat (and, for vegetarians, fish).
- **FTS5 ranking:** candidates whose `diet_class` the profile allows are boosted; the others are demoted and flagged `diet_conflict: true`, not removed, so a food the user names explicitly still grounds.
- **Clarifications:** never ask what the profile already answers (no *"Butter or oil?"* for `VEGAN`). Ask what changes the macros instead: *"Soy or oat drink?"*, *"Olive oil? [0] [1 tbsp] [2 tbsp]"*.

The `:eval` golden set includes meals logged under `VEGAN`, and metrics are reported per profile.

---

## 6. Evaluation Harness (`:eval` JVM Module)

- Dataset: `eval/golden_meals.json` containing 20–30 real weighed meals (photo path, text note, ground-truth grams/kcal/macros, expected raw/cooked state).
- CLI command: `./gradlew :eval:run --args="--provider=gemini --model=gemini-2.5-flash"`
- Metrics reported:
  - `MAE_kcal` and `MAPE_%`
  - `Grounding_Rate_%` (items resolved to `PRESET`/`CREA`/`USDA`/`CURATED`/`OFF`)
  - `RawCooked_Accuracy_%`
  - `Atwater_Violations`
  - `Latency_p50_ms` / `Latency_p95_ms` and estimated USD/meal

---

## 7. Milestones & Scope Boundaries

- **Milestone 0 — UI/UX Prototype (Mocked Engine):** Full AMOLED Precision Instrument design system, 5 custom primitives, Main Day Screen, Meal Detail Bottom Sheet + `GramRuler`, `FakeMealEstimationEngine` (1.2s optimistic shimmer + clarification chip demo; mock meals and keyword table are realistic plant-based meals, with the `VEGAN` prior applied to ambiguous words), diet profile selector in Settings, EN + IT strings, Roborazzi snapshots at `360dp` and `720dp`. Installable APK to validate feel on real hardware before networking.
- **Milestone 1 — Local Data & Grounding Core:** Room DB, `scripts/build_nutrition_db.py` with `plant_based_staples.json`, `nutrition_core.db` FTS5 search with `diet_class` ranking, `user_food_memory` + presets, Atwater validator, deterministic calculator, unit tests.
- **Milestone 2 — BYOK Agent, Camera/Barcode & Health Connect:** Ktor `LlmClient` adapters (Gemini, Anthropic, OpenAI-compatible/custom endpoint), bounded 2-turn `MealEstimationEngine`, CameraX + ML Kit barcode + OFF client, native `SpeechRecognizer`, Health Connect write-only toggle, `:eval` harness.
- **Out of Scope for v0.1 (Reserved for v0.2):** Weight logging UI, Adaptive TDEE engine (MacroFactor-style expenditure solver), weekly analytics/trend charts.
