# Grounded Meal Estimation Pipeline & Eval Research

Kateki estimates meals from free text, voice transcriptions, or photos using a bring-your-own-key (BYOK) LLM, then looks up foods in USDA FoodData Central, curated staples and Open Food Facts. Kotlin computes the totals. Unmatched foods can use estimated macros, with micronutrients left unknown.

This note documents how the pipeline works, why we replaced provider tool calling with a two-call **Read → Lookup → Match** design, how we fixed FTS5 food search and grounding edge cases, and the measured results on [NutriBench](https://huggingface.co/datasets/dongx1997/NutriBench) and [Nutrition5k](https://github.com/google-research-datasets/Nutrition5k).

## Review before logging

Quick-Add stages the estimate on the plate. Estimates completed outside the plate, including WorkManager retries, are saved as `REVIEW`. The proposal survives a restart and stays out of consumed totals, food history and Health Connect. Tapping the diary entry opens review. Confirmation creates a ready meal with the reviewed items.

The model may propose one question with two or three options. After grounding and dietary filtering, the alternatives must differ by at least 120 kcal or 5 g of protein. When the added fat changes, a 40 kcal spread also qualifies. This is a product threshold, not a measured improvement in estimation accuracy. The benchmark results below predate this change.

A cooking-fat question can target an existing row or use the index just past the last ingredient to offer an optional addition. Zero grams means absence. Choosing it removes the added row. Manual changes to unrelated ingredients survive answer changes.

## Architecture: Read → Lookup → Match

```mermaid
flowchart LR
    A["Text, voice, or photo"] --> B["Call 1: Read<br/>items, state, grams,<br/>USDA search query"]
    B --> C["Parallel Lookup (Kotlin)<br/>SQLite FTS5 + FoodRanking<br/>Personal memory · OFF"]
    C --> D["Call 2: Match (text, low effort)<br/>pick 0-based candidate index<br/>or -1 for fallback"]
    D --> E["Grounder + AtwaterValidator<br/>yield conversion · Kotlin math"]
    E --> F["Review portions and optional clarification"]
    F -->|Confirm| G["Diary meal (editable)"]
```

- **Fast paths (0 LLM calls):** barcode scans go straight to Open Food Facts; typing the exact name of a saved meal logs it locally.
- **Call 1 — Read** ([`read.md`](../core/ai/src/main/resources/prompts/read.md), [`PlanSchema`](../core/ai/src/main/kotlin/dev/antomanc/kateki/core/ai/agent/Schemas.kt)): reads the meal into discrete items (cooking oils, butter, dressings and sauces always separate with `is_added_fat = true`), each with a display name, an English USDA-style `search` query (`"rice white long-grain cooked"`), optional `brand`, `weight_state` (`RAW`, `COOKED`, `AS_SERVED`), `grams`, and the model's own `per_100g` fallback. Text-only meals run at `reasoning_effort = "low"` (where supported); photos keep full reasoning effort.
- **Parallel Lookup (0 LLM calls)** ([`FoodLookup.kt`](../core/ai/src/main/kotlin/dev/antomanc/kateki/core/ai/agent/FoodLookup.kt)): Kotlin searches `nutrition_core.db` (by `search` and by `name`), personal food memory, saved-meal items, and Open Food Facts (when `brand` is set) concurrently. Every candidate is registered in `FoodRegistry` on the device.
- **Call 2 — Match** ([`match.md`](../core/ai/src/main/resources/prompts/match.md), [`MatchSchema`](../core/ai/src/main/kotlin/dev/antomanc/kateki/core/ai/agent/Schemas.kt)): text-only at `reasoning_effort = "low"`. Each item's candidates are numbered `0..N-1` (no opaque database IDs in the prompt), with `convertible: true` only when the row has a raw↔cooked yield factor. The model returns an integer `choice` (`-1` if none is the same food). Skipped entirely when all items already resolve to personal foods or have no candidates.
- **Grounding & validation** ([`Grounding.kt`](../core/ai/src/main/kotlin/dev/antomanc/kateki/core/ai/agent/Grounding.kt), [`AtwaterValidator`](../core/ai/src/main/kotlin/dev/antomanc/kateki/core/ai/AtwaterValidator.kt)): Kotlin reads per-100 g values from `FoodRegistry` (never trusting numbers copied by the model), converts raw↔cooked via `WeightConversion` when a yield factor exists, blocks unconvertible raw↔cooked mismatches whose energy density diverges by >1.5×, checks Atwater consistency, and computes every item and day total locally.

Neither call uses provider tool calling, so Anthropic, Gemini, OpenAI, OpenRouter, and self-hosted OpenAI-compatible servers behave identically. When a custom endpoint does not support strict `json_schema`, the adapter appends the schema to the system prompt automatically.

## Key Engineering Findings

### 1. Why we dropped provider tool calling
The original design used a 2-turn agentic loop with function tools (`search_nutrition_db`, `search_user_memory`, `search_branded_off`) and a response JSON schema. On reasoning models (such as SubQ Savant 1.4), combining tools and `response_format: json_schema` caused the model to skip tool calls and answer from memory (**0% grounding**). Removing the schema on turn 1 recovered grounding to 78%, but tool-calling semantics still varied across providers and long final answers occasionally dropped items. Moving lookup orchestration into Kotlin made grounding deterministic, parallel, and provider-agnostic.

### 2. Socket timeouts on reasoning models
Ktor's OkHttp engine defaults to a 10-second socket read timeout. Reasoning models think in silence before emitting the first byte, so 30 of 105 eval meals failed with a network error until `socketTimeoutMillis` was aligned with `requestTimeoutMillis` (120 s) in [`Http.kt`](../core/ai/src/main/kotlin/dev/antomanc/kateki/core/ai/llm/Http.kt). Adding a single 1.5 s retry on transient HTTP `502/503/504` eliminated sporadic provider failures.

### 3. Replacing BM25 with tiered FTS5 + lexical ranking
SQLite FTS5's `bm25()` rewards short names, so `"apple"` ranked `"Strudel, apple"` ahead of `"Apples, raw"` and `"egg"` ranked `"Eggnog"` and `"Eggplant"` ahead of `"Egg, whole, raw, fresh"`. In [`NutritionCore.kt`](../core/nutrition/src/main/kotlin/dev/antomanc/kateki/core/nutrition/NutritionCore.kt) and [`FoodRanking.kt`](../core/nutrition/src/main/kotlin/dev/antomanc/kateki/core/nutrition/FoodRanking.kt):

- FTS5 fetches a wide pool (up to 400 rows) using **tiered relaxation**:
  1. All singularized/expanded terms (`eggs scrambled` → `egg scrambled`).
  2. Drop state/cooking modifiers (`raw`, `cooked`, `roasted`, `braised`, etc.) before falling back to `OR`, so generic words never flood the 400-row cap and hide plain foods (`parsley raw` → `Parsley, fresh`, `egg white cooked` → `Egg, white, raw, fresh`).
  3. Head-first prefix relaxation (`cheese cottage whole milk` → `cheese cottage`).
  4. `OR` fallback over core terms only.
- `FoodRanking` orders the pool by whole-word coverage (with English/Italian plural stemming), head-segment position in USDA `"Head, qualifier"` names, penalties for unrequested processed/organ/rendered-fat terms and ALL-CAPS brands, staple/curated bonuses, and state hints. On 88 common foods with a known target row, top-1 accuracy rose from **41 → 64** and top-5 from **65 → 82**, while keeping average search latency under 20 ms.

### 4. Integer candidate choices and RAW↔COOKED grounding guards
Inspecting per-meal traces (`KATEKI_EVAL_TRACE`) revealed two subtle failure modes:
- **Opaque ID typos:** asking Call 2 to copy strings like `"db:usda_169124"` occasionally dropped digits (`"db:usda_124"`), silently falling back to an ungrounded estimate. Switching to 0-based integer `choice` indices eliminated ID typos and reduced Call 2 tokens.
- **Unconvertible RAW↔COOKED rows:** `match.md` initially stated that the app always converts raw and cooked states. When Match picked a dry/raw grain without a `yield_factor` (e.g. dry yellow rice mix at 343 kcal/100 g) for a `COOKED` item, `Grounder` silently applied raw calories to cooked grams. Exposing `convertible: true` only when `yield_factor != null` and guarding against unconvertible RAW↔COOKED mismatches with >1.5× kcal divergence closed this gap.
- **Prepared dishes vs. raw staples & stated-weight conservation:** clarifying in `read.md` that ready-to-eat/jarred dishes (`instant noodles`, `baby food`, `soups`) and cooked volume measures (`a cup of cooked pasta`) are `COOKED`/`AS_SERVED` rather than `RAW`, and that splitting a weighed dish must conserve its stated weight, cut NutriBench MAPE in half.
- **Timeouts are not offline (v3):** a provider timeout used to be a network failure, so the app put the meal in its offline queue, which retried it at every reconnection: a meal too long for the limit was paid for again and again. Timeouts now end in `ERROR`, the limit is 240 s, and a queued meal gets 8 of its worker's 10 minutes.
- **Per-portion values and vanishing items (v3):** an unmatched item whose `per_100g` held the whole portion (more than 900 kcal or 102 g of macros per 100 g) was rejected by `AtwaterValidator` and silently dropped from the meal. Such values (above 950 kcal, leaving room for fats listed at 902, or 102 g of macros per 100 g) are scaled back to 100 g as soon as the answer is read, before lookup and matching use them; values still impossible fail the estimate.
- **Energy-close candidates (v3):** `"chocolate milk"` written for milk chocolate returned six chocolate drinks while the candy sat further down the pool. The lookup takes 30 rows and adds up to two in the item's state between 0.8× and 1.25× the model's own kcal estimate.
- **Incomplete-read retry (v3):** a text stating at least three weights that comes back with fewer than half as many items is read once more, and fails if the second answer is no better. On the 192 traced NutriBench reads it fired once, on a made-up answer, and never on a good read.
- **Hallucination retry guard:** on long text inputs (≥4 food words), if Call 1 returns a meal with virtually no lexical overlap with the user's words, Call 1 is retried once (zero cost on normal meals).

## Benchmark Results

All tuning was performed strictly on `--split=dev` (105 meals: 64 NutriBench text meals + 41 Nutrition5k overhead photos) using SubQ Savant 1.4 (`subq-savant-1.4`). `--split=holdout` (35 meals: 16 NutriBench + 19 Nutrition5k) was kept untouched during iteration and run once to confirm each milestone.

### Dev split (105 meals, tuning set)

| Stage | Completed | ALL MAPE_% | ALL MAE_kcal | NutriBench MAPE / MAE | Nutrition5k MAE / Grams MAPE | Grounding_% | Latency p50 / p95 | Output tokens | USD/meal |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Original (timeout fixed) | 105/105* | 63.1 | 114.0 | — | — | 0.0 | — | — | — |
| Tools, no schema on turn 1 | 96/105 | 57.7 | 119.0 | — | — | 78.0 | 20.5 s / — | 3 076 | — |
| 2-call Read→Match v1 | 98/105 | 51.3 | 105.3 | 50.1 / 117.9 | 87.0 / 52.2 % | 92.8 | 47.6 s / 108.9 s | 4 208 | $0.0023 |
| 2-call v2 | 103/105 | 34.1 | 91.7 | 22.7 / 97.5 | 82.0 / 46.0 % | 96.1 | 31.8 s / 62.2 s | 3 129 | $0.0019 |
| v2 with nutrients, 2 runs (2026-12-07 baseline) | 194/210 | 31.5 | 75.3 | 22.3 / 69.9 | 83.6 / 41.6 % | 95.9 | 68.9 s / 176.5 s | 2 876 | $0.0017 |
| v3: 240 s timeout, energy-close candidates | **104/105** | 34.3 | 90.9 | **21.5** / 99.0 | **78.1 / 41.0 %** | 95.6 | 69.1 s / 203.1 s | 3 362 | $0.0021 |
| **v4: plant-based prompt examples, no assumed plate, vegan staples (current)** | **105/105** | 37.9 | 90.4 | **22.4** / 95.9 | 81.9 / 46.4 % | 97.3 | 61.1 s / 201.1 s | 3 422 | — |

*\*Before the socket timeout fix, 30/105 meals failed with network timeouts. Atwater violations stayed `0` across all runs.*

The 2026-12-07 rows ran with `--parallel=8` on a day the provider was about twice as slow as before (a single match call alone took 10–14 s), so their latencies compare with each other, not with the earlier rows. The baseline lost 15 of 210 meals to the 120 s timeout, nearly all long Italian NutriBench meals (9–21 items, 6–8k output tokens); v3 completes them, and those hard meals now count in its MAE, which is why the overall columns look worse. On the 101 meals both runs completed, v3 moves NutriBench grounding from 90.0 to 93.0 %, its median APE from 8.1 to 7.6 % and its MAE from 68.1 to 70.1 kcal, and Nutrition5k MAE from 84.0 to 78.5 kcal (within photo noise, `Kcal_Spread_%` 16.7), for 9 % more tokens.

### Holdout split (35 meals, single confirmation run per milestone)

| Stage | Completed | ALL MAPE_% | ALL MAE_kcal | NutriBench MAE | Nutrition5k Grams MAPE / medAPE (30 common) | Grounding_% | USD/meal |
| --- | --- | --- | --- | --- | --- | --- | --- |
| Original (timeout fixed) | 32/35 | 36.2 | 82.7 | 43.9 | 28.4 % / 51.1 % | 0.0 | $0.0006 |
| 2-call Read→Match v1 | 33/35 | 23.8 | 51.6 | 46.7 | 33.1 % / 31.7 % | 92.4 | $0.0022 |
| 2-call v2 | 35/35 | 35.6 | 57.9 | 42.4 | 29.4 % / 28.1 % | 95.7 | $0.0016 |
| **v3 (current)** | **35/35** | **31.1** | 87.7 | 104.7 | 33.5 % / — | **96.3** | $0.0017 |

On the 35-meal holdout, v2 improves completion (35/35), grounding (95.7%, with 97.3% on NutriBench), photo gram accuracy (29.4% Grams MAPE, 28.1% median APE), NutriBench MAE (42.4 kcal), and cost ($0.0016/meal, −27%). Mean holdout kcal error is noisier on the 19-photo subset due to 1–2 single-photo outliers; we keep the single holdout run as reported rather than tuning against it.

The v3 holdout's NutriBench MAE comes from one read: a seven-food meal returned its first food alone (136 kcal against 950), which did not happen again in three reruns; without that meal the other 15 average 57 kcal. That read is what the incomplete-read retry, added after this run, now catches (see below).

### v4: a vegan-first estimator (2026-12-08)

The app's main user is vegan, and no set measured the vegan prior until `nutribench-vegan` (40 NutriBench meals a keyword filter finds plant-only, read through by hand, run under the VEGAN profile, `uv run scripts/eval_import.py nutribench-vegan`). After these runs its ids were aligned with the `nutribench` split, so the one meal both sets sample sits on the same side of it; the runs below used the earlier ids. One run per configuration: SubQ Savant 1.4 answered the same meal identically on two runs often enough that `--repeat=2` mostly doubled the cost; photo noise was measured by running the new code twice on Nutrition5k instead.

| Dev split, SubQ Savant 1.4 | nutribench-vegan (27) MAE / median APE / grounding | NutriBench (64) MAE / MAPE / grounding | Nutrition5k (41) MAE / median APE / Grams MAPE | Failed | Latency p50 |
| --- | --- | --- | --- | --- | --- |
| Baseline (v3) | 37.4 / 10.4 % / 87.8 % | 97.0 / 25.5 % / 96.6 % | 76.6 / 30.6 % / 38.1 % | 5 of 132 | 69.8 s |
| v4 | **31.5 / 9.8 % / 90.4 %** | **95.9 / 22.4 % / 97.8 %** | 81.9 / 30.7 % / 46.4 % | 0 of 132 | 58.1 s |
| v4, second Nutrition5k run | | | 83.6 / 33.6 % / 40.4 % | 1 of 41 | 49.3 s |

On the 24 vegan meals both runs completed, MAE moved from 37.4 to 31.9 kcal and median APE from 10.4 to 7.1 %. What changed: the read and match prompts teach the USDA query style with plant foods instead of animal ones (examples steer the model), the vegan prior covers milk on its own and cheese, and the database gained legume pasta, a plant cheese, a pea-protein burger and Italian names for lupini, chickpea flour, polenta and other plant staples. Clarification questions rose from 5 to 11 of 132 meals ("Are the beans cooked or dry?", "Regular or zero-sugar cola?").

The photo prompt no longer assumes a 26–28 cm dinner plate: the model judges the plate, bowl or container from what else is in the frame, because a fixed size misreads every smaller plate. On Nutrition5k, where every photo shows the same cafeteria plates, the two v4 runs average 85.7 kcal MAE on the 38 meals all three runs completed, against 78.5 for the single baseline run: about 9 % worse, at the edge of the photo noise (the historical baseline ranged 78–84). This is the cost of not assuming a plate on a set where the assumption always holds; the user's own plates are the set that can tell whether it pays off.

`subq-snap-latest` cannot be the fast model: SubQ answers chat completions for it with HTTP 400.

## What We Tried and Dropped

- **`reasoning_effort = "low"` on photo reads:** improved speed and accuracy on text-only meals, but degraded visual portion estimation on Nutrition5k. Kept only for text-only Call 1 and Call 2 (Match).
- **Household-measure estimation for photos:** asking the model to estimate photo portions in cups/spoons before converting to grams performed worse than plate-diameter + area + height + density reasoning.
- **3× median-of-reads voting on photos:** reduced photo MAE slightly (~84 → ~80 kcal) at 3× cost and latency — not worth the tradeoff for interactive logging.
- **Explicit low-weight leafy-green examples in the photo prompt:** anchored Savant ~13% too low across all photo portions (including dense items like almonds and eggs). Removed.

## Reproducing the Eval

See [`eval/README.md`](../eval/README.md) for importing datasets (`nutribench`, `nutrition5k`, or your own weighed Kateki backups). Run the real engine against any supported provider:

```sh
KATEKI_API_KEY=... ./gradlew :eval:run --args="\
  --provider=openai --model=subq-savant-1.4 --base-url=https://api.subq.ai/v1 \
  --golden=eval/sets/nutribench/nutribench.json,eval/sets/nutrition5k/nutrition5k.json \
  --split=dev --parallel=8"
```

Set `KATEKI_EVAL_TRACE=/tmp/kateki-trace` to write one file per meal containing both LLM calls (prompt, candidates, and raw response) for error analysis.
