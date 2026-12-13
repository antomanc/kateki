# `:eval`: measuring the estimator

`./gradlew :eval:run` sends golden meals through the same `AgentMealEstimationEngine` the app uses (same prompts, `nutrition_core.db`, live Open Food Facts) and compares each estimate with the truth. It starts cold: no personal memory, no presets. Run `./gradlew :eval:run --args=--help` for every flag.

## Comparing current models

Set the provider key in the environment outside the command line, and agree on a spend limit first. Choose the **same** public development set, sample, and repeat count for both runs; write separate reports. For example, after importing NutriBench:

```sh
./gradlew :eval:run --args="--provider=gemini --model=gemini-4-hydrogen --golden=eval/sets/nutribench/nutribench.json --split=dev --sample=20 --repeat=3 --out=eval/build/hydrogen-dev.json"
./gradlew :eval:run --args="--provider=openai --model=gpt-6-luna --golden=eval/sets/nutribench/nutribench.json --split=dev --sample=20 --repeat=3 --out=eval/build/luna-dev.json"
```

For photos, run the same comparison on the separately imported Nutrition5k set. If testing a split, compare a given main model alone with the **same** main model plus `--fast-model=<id>`; keep the provider and all other arguments fixed. Compare completed cases and failures as well as errors, grounding, and latency. To estimate token charges, pass the current provider rates with the flags below. Gemini reports generated text and thinking separately; Kateki counts both as output for cost estimation and separates cached input. The estimate is not an invoice.

The [documented model options](../docs/ai-models.md) are not results. No paid inference or new estimator-accuracy benchmark was run for the preset refresh; earlier benchmark reports retain the exact models and configurations originally used.

## Golden sets

A set is a JSON file in the format of [`golden_meals.example.json`](golden_meals.example.json); photos are relative to the file. Sets live in `eval/sets/` and `eval/golden_meals.json`, all ignored by Git.

| Set | How to get it | Input | Truth |
| --- | --- | --- | --- |
| `mine` | your meals, see below | what you typed or photographed | weighed, corrected in the app |
| `nutribench` | `uv run scripts/eval_import.py nutribench` | text, quantities in grams or words | national food tables (CC BY-NC-SA 4.0) |
| `nutribench-vegan` | `uv run scripts/eval_import.py nutribench-vegan` | plant-only NutriBench text, run under the VEGAN profile | national food tables (CC BY-NC-SA 4.0) |
| `nutrition5k` | `uv run scripts/eval_import.py nutrition5k` | overhead photo only | weighed per ingredient, USDA values (CC BY 4.0) |

The public sets take their values from food tables, as Kateki's database does, so they mostly measure how a meal is split into items and portions. Only your own meals measure the whole thing, Italian dishes and your habits included.

### Your own meals, from the phone

1. Log the meal as you always do, text or photo, without the weighed grams in the text.
2. Weigh what you eat. When the estimate is ready, open the meal and set each item to the weighed grams with the ruler; add or fix items in words ("aggiungi 10 g di olio").
3. Export a backup from Settings and copy the zip to the computer.
4. `uv run scripts/eval_import.py kateki path/to/backup.zip` lists the meals; pick the weighed ones (or pass `--from`/`--to` if you weighed everything in a period). Check the keywords it writes: each must be a word the estimate will use for that item.

## Metrics

`MAE_kcal` and `MAPE_%` (kcal per meal), macro MAE in grams, `Grounding_Rate_%` (items with values from a table or Open Food Facts rather than the model), `RawCooked_Accuracy_%` and `Grams_MAPE_%` (on the items the truth lists), `Atwater_Violations` (should stay 0), `Kcal_Spread_%` (run-to-run noise, with `--repeat`), latency p50/p95, tokens and USD per meal (`--price-in`/`--price-out`, USD per million tokens). With `--fast-model` the text-only calls go to that model as in the app; its tokens are also shown apart (`Fast_tokens_in/out`) and billed with `--fast-price-in`/`--fast-price-out`. Reported overall, per set and per dietary profile; every case's items are in `eval/build/eval-report.json`.

## Optimizing against the eval

For a person or a coding agent tuning prompts (`core/ai/src/main/resources/prompts/`), output schemas (`Schemas.kt`), the lookup (`FoodLookup.kt`), grounding, or FTS5 ranking (`core/nutrition`):

- **Fixed:** the golden sets, `scripts/eval_import.py`, the metrics and the rest of `eval/`. Changing how the score is computed is not an improvement.
- **Tune on `--split=dev`.** `--split=holdout` (a fixed 30 % of each set) is run once at the end, to confirm; never tune against its numbers.
- **Noise first.** Run the baseline with `--repeat=3` and read `Kcal_Spread_%`: a change in `MAPE_%` smaller than that is noise. Use `--sample=N` for cheap iterations, then confirm on the full dev split.
- **Read the cases, not only the table.** `KATEKI_EVAL_TRACE=<new folder>` writes one file per meal with both calls: what the model was asked and what it answered. A few tiny meals (a 2 kcal side of spinach) swing `MAPE_%` by hundreds of points; check the median error and `MAE_kcal` before trusting a change in it.
- **Objective:** lower `MAPE_%` (your own set weighs most), while `Grounding_Rate_%` does not drop, `Atwater_Violations` stays 0, and latency and USD per meal stay within 20 % of the baseline.
- **One change per run.** Record each attempt (change, command, metrics) in the commit message or a notes file, keep what wins, revert what does not. See [`docs/estimation-pipeline.md`](../docs/estimation-pipeline.md) for the recorded pipeline architecture, optimization log, and benchmark progression on NutriBench and Nutrition5k.
- **Budget:** every run spends the key owner's money (meals × repeats × about 2 calls). Agree on a cap before starting.
- `scripts/verify.sh` still passes after every kept change.

### Offline lookup benchmark

Run `./gradlew :eval:benchmarkLookup` on an idle machine. It uses six English/Italian query pairs, the
agent’s 30-row pool, a vegan profile and the bundled database. After 20 warm-ups, it reports p50/p95
for 100 passes with a new connection per pass and 100 on a reused connection. Each pass checks all
rows, their order and micronutrients against the first lookup. The operating system may cache the file
in both modes. These timings exclude the model, Open Food Facts and the UI.

Local JVM run on 2026-12-12 with the same harness on the original nutrition library
(`a92a488`) and the bounded lookup cache. Values are medians of three JVM runs per
version, interleaved in the order AB, BA, AB. Each cell covers the six-food batch.

| Connection | Original p50 | Updated p50 | Original p95 | Updated p95 |
| --- | ---: | ---: | ---: | ---: |
| New | 8.407 ms | 8.871 ms | 11.797 ms | 11.943 ms |
| Reused, same foods | 8.049 ms | 0.175 ms | 12.625 ms | 0.974 ms |

Fresh lookups were slightly slower in this run. Reuse depends on traffic fitting the 48-entry
cache. All six ordered hashes matched. A separate comparison queried all 7,463 rows in ID
order by English name and Italian name where available, rotating profiles and using the
row’s weight state. The ordered results including nutrients had the same SHA-256 digest.
This checks for ranking regressions. It cannot establish the accuracy of a model's choices.

For the offline scale, portion-fit and provider-failure workloads, see [Scale-first measurements](scale-first.md).
