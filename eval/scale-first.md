# Scale-first diary: what changed and how to check it

The reference is `74bc86bcee62844ffe4a06ce0382021a6bbdc9b2` on
`t3/fixes-and-improvements`. The branch already displayed quantities, grouped
meals, scheduled future meals and previewed portion changes. This work keeps
those affordances. It makes the quantities actionable.

## Try it with fictional food

| Start | Action | Check |
| --- | --- | --- |
| Empty diary, no key | Enter `125 g tofu`, pause, tap a database row (not Send). | Review preparation, grams and kcal **before** choosing. One tap commits that row. Undo should remove it. Switch diets or change the text during search; no stale item should be accepted. |
| Two distinct scanned labels called Tofu and Oats | Enter `125,5 g Tofu + 40 g Oats`. | One joint preview shows the meal and remaining energy. Send once. No model or guessed density. Ambiguous names, partial lists, ml and photos must not get a local-total badge. |
| A meal with those two items | Correct with `Tofu 115 g + 35 g Oats`. | Totals change, the rows and their other nutrients do not. Unknown instructions still take the normal refinement path. |
| Tomorrow's scheduled meal | Open Weigh. Step through the ingredients, tare, return and move to a new meal. | Distinguish the amount to add from the running scale reading. Starting a new meal resets the scale. The walkthrough must not change any diary entry. |
| A grounded plan | Pin an ingredient, change the target, inspect the fit. | Compare the starting and proposed values with each requested range. Applying a local fit never changes the pinned grams; an unreachable target must not look like a hit. |
| A partly logged week | Pick protein in Trend, then select a day. | Protein uses grams and the average of complete days, not the kcal budget. A partial day is not a zero. Return to that day's diary to fix it. |

**Workflow comparison, not a speed test.** [MacroFactor Describe](https://help.macrofactorapp.com/en/articles/216-log-foods-with-describe)
documents a search and a second confirmation after typing. In this narrower
case of two uniquely matched saved labels, Kateki previews as you type and takes
one Send. For arbitrary text the workflows are not equivalent. [Cronometer](https://support.cronometer.com/hc/en-us/articles/360019003171-Mobile-Edit-Diary-Entries)
documents per-entry editing and meal actions. Kateki keeps individual gram
editing and accepts one correction for several uniquely named ingredients.
These are comparisons of documented paths, not measured competitor latency,
food coverage, or claims that other shortcuts do not exist.

## Deterministic results

No real diary, photo, account, API key, network response or production-model
request is involved. Both revisions use the same test code, inputs and JVM
flags. A case fitting all requested targets means at most 7% kcal and 6 g per
macro, as defined by `MealPlanNumbers`. Errors are against synthetic targets,
not against laboratory food analysis.

| Workload | Original | Changed |
| --- | ---: | ---: |
| Portion targets within tolerance (1,000) | 951 | 1,000 |
| Mean absolute energy error, kcal | 1.909 | 0.281 |
| Mean absolute error per requested macro, g | 1.514 | 0.010 |
| Fit only, p50 / p95, µs | 9.246 / 76.718 | 1.884 / 14.439 |
| Exact two-label text accepted locally (1,000) | 0 | 1,000 |
| Local shortcut check only, p50 / p95, µs | 0.165 / 0.283 | 5.355 / 37.132 |
| Misfiled kJ with fibre (5), mean absolute kcal error per 100 g | 36 | 0 |
| Synthetic remembered-serving reply (100), provider calls | 100 | 0 |
| Same replay: both correct food IDs / total | 100/100 | 100/100 |
| Same replay: mean kcal / summed absolute gram error per meal | 33.74 / 25.0 | 0 / 0 |
| Provider outage (100), failed requests to log a meal | 100 | 0 |

- **Fit:** seed 1627, four nutritional profiles, varied initial weights. Every
  fifth case is unpinned; otherwise one item is pinned. Targets use other
  integer weights between 0.6× and 1.7× the free portions, hence reachable by
  construction. Each run checks pinned rows and rejects worsening drift. This
  is not a sample of arbitrary requests or a guarantee of feasibility.
- **Labels:** a fresh four-product in-memory catalogue per lookup. A local
  miss was cheaper than doing the new work. The original implementation
  declined all 1,000 cases; its gram and energy errors are undefined, not
  zero. All changed matches preserved both product IDs, with zero gram and
  kcal error. This excludes storage, keyboard, network and rendering time.
- **Energy:** 10 g protein, 20 g carbs and 0 g fat; supplied fibre increases
  from 0 to 40 g in 10 g steps. The test deliberately passes kJ as kcal.
- **Replay:** the real agent receives a scripted response with the right
  labels but fixed 100 g and 40 g servings, or a deterministic error. The
  typed first weight varies from 50.5 to 149.5 g. The original engine accepts
  the wrong amount or fails. The new path never needs that provider. These
  numbers cannot predict error rates, token costs or savings for live models.
- **Timing:** Linux cloud host, JDK 21, HotSpot, fixed 256 MiB heap,
  `-Xbatch -XX:ActiveProcessorCount=2`. Five fresh processes per revision,
  interleaved original then changed. Each process warmed up on five batches
  before timing 1,000 individual operations with the Kotlin monotonic clock.
  Table shows the median of each process quantile. Timings are noisy:
  fit p50 ranged from 7.8 to 73.5 µs before and 1.9 to 14.3 µs after. The
  timed harness compiled the relevant Kotlin sources directly (the HTTP
  adapters are unused); the Gradle task below runs the same workload with
  the normal modules. Repeat on a quiet host. This is not a device benchmark.

## Reproduce

From the repository root on the changed revision, with the project toolchain:

```sh
./gradlew :eval:benchmarkWorkbench
# Install only the measurement harness in a detached baseline worktree.
before="$(mktemp -d)/before"
git worktree add --detach "$before" 74bc86bcee62844ffe4a06ce0382021a6bbdc9b2
src=eval/src/main/kotlin/dev/antomanc/kateki/eval
cp eval/build.gradle.kts "$before/eval/"
cp "$src/WorkbenchBenchmark.kt" "$src/ScaleReplay.kt" "$before/$src/"
for trial in 1 2 3 4 5; do
  (cd "$before" && ./gradlew -q :eval:benchmarkWorkbench)
  ./gradlew -q :eval:benchmarkWorkbench
done
```

For regression coverage run `scripts/verify.sh`. Roborazzi checks rendered
states in the light and dark themes at 360 and 720 dp with motion disabled.
It cannot measure frame pacing, TalkBack speech, real keyboard insets,
fold transitions, battery or camera capture. Those still need device tests.
