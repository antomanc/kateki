# Adaptive energy expenditure

Kateki estimates total daily energy expenditure (TDEE) in kcal/day from food logs and weigh-ins. Open **Trend** and tap **?** next to expenditure for the model’s standard deviation and recent step adjustment. The weekly check-in proposes targets for your phase. You choose whether to apply them.

## When the diary has gaps

In **Trend → Review diary**, select one of the last 28 completed days. A correction updates the estimate, weekly averages and nutrient coverage without deleting meals. **Automatic** clears the override.

| Day | What to do | How the filter treats it |
| --- | --- | --- |
| Empty | Leave blank unless you fasted | Unknown intake |
| Missing dinner | Mark incomplete, even if breakfast and lunch added up to a normal day | Unknown intake, meals stay visible |
| Unusual restaurant meal | Add a rough entry first, then mark the day estimated | Recorded total with extra uncertainty |
| Confirmed low intake | Mark complete | Recorded total |
| Intentional fast | Confirm fasting on an empty day | Known zero intake |

Automatic review flags totals below the greater of 500 kcal and 60% of the daily target. This is a heuristic. A missing meal can easily pass that threshold. Days that are missing precisely because intake was unusual can bias any estimate based on the observed days.

## What changes the estimate

The [extended Kalman filter](../core/model/src/main/kotlin/dev/antomanc/kateki/core/model/ExpenditureFilter.kt) reconstructs up to 84 days of daily states locally. The chart retains a separate six-day half-life EWMA. The filter uses the last recorded weight on each date as a morning observation, so today’s meals and meals after the latest weigh-in cannot change the fitted energy balance.

| State | Daily prediction |
| --- | --- |
| Tissue mass in kg | Add (intake − baseline expenditure − activity adjustment) / energy density |
| Baseline expenditure in kcal/day | Random walk with 24 kcal/day process SD per daily step |
| Transient mass in kg | Retain 70% of yesterday’s fluctuation and add process noise |

The observation is tissue plus transient mass. The initial expenditure comes from the profile or the current budget, with a 400 kcal/day prior SD. The budget fallback can bias early estimates toward the goal. The filter propagates the full covariance through the local derivative of the tissue equation. Median absolute deviation of weight changes sets transient noise. Large innovations increase measurement variance, limiting the influence of a single unusual reading. After phase changes and diet breaks the existing ten-day adjustment blends the result toward pre-transition expenditure.

**Energy density.** With a valid body fat percentage, the model uses a local approximation based on [Hall’s analysis of Forbes’ curve](https://www.nature.com/articles/0803720) and [Chow and Hall’s tissue energy densities](https://pmc.ncbi.nlm.nih.gov/articles/PMC2376751/). For fat mass F in kg, density is (9400 F + 1800 × 10.4) / (F + 10.4) kcal/kg. F is current estimated tissue mass times the supplied fat fraction. The fraction stays fixed until edited. This approximation cannot measure lean mass gain. Without body fat, the fallback is 7,700 kcal/kg in deficit and 5,500 in surplus. Phase planning retains its directional constants.

**Missing data.** With no weigh-in the filter predicts only. Unknown intake uses the paired interval’s mean with 850 kcal SD. Estimated entries use the greater of 450 kcal or 30% of intake, regular logs use 60 kcal and a confirmed fast contributes no intake variance. These are engineering choices. Uncertainty reported by the model describes baseline expenditure before phase blending. It omits systematic errors in logging, the walking coefficient and body composition. It is not a calibrated clinical confidence interval. [Hall and Chow](https://pmc.ncbi.nlm.nih.gov/articles/PMC3127505/) studied the related inverse problem of estimating intake changes and documented the limitations of short windows and fluid shifts.

**Coverage.** A fit requires four logged days in the last week, three weigh-ins spanning at least seven days, a reading within three days and at least five logged days covering 60% of the paired interval within 28 days. A week without food logs or more than seven days between weigh-ins starts a new segment. The app can reconstruct a previous estimate from up to 56 days back for display while paused and as a prior on return. A held value does not trigger a new check-in.

**Walking.** Enable the separate steps switch in Settings → Sync & integrations. Android supplies [daily aggregates](https://developer.android.com/health-and-fitness/health-connect/aggregate-data) for 28 finished days. At least 14 positive totals and four in the last paired week are required. The model uses differences from the median, multiplied by starting kg and 0.0004 kcal/kg/step, capped at ±300 kcal/day. The prediction uses each day’s change and the output adds the recent seven-day mean adjustment. Missing step days contribute no adjustment. Counts stay in memory on the device. A server using the same model without steps may produce a different estimate.

## Reproduce the comparison

Run from the repository root. No AI key, network dataset or personal logs are required.

```sh
./gradlew :core:model:test --tests '*ExpenditureMonteCarloTest' --rerun --info
```

[ExpenditureMonteCarloTest](../core/model/src/test/kotlin/dev/antomanc/kateki/core/model/ExpenditureMonteCarloTest.kt) runs 200 histories per scenario using Java Random seed 72841, separate from tuning seed 19377. Each run simulates 56 days, correlated scale noise, varying daily intake and a noisy prior. The previous [Huber solver](../core/model/src/test/kotlin/dev/antomanc/kateki/core/model/HuberBaseline.kt) uses the final 28 days. The new system can use all 56, plus body fat in the cut and step data in the walking scenario. The comparison evaluates the complete systems, so improvements cannot be attributed solely to the filter.

Mean absolute error in kcal/day on paired final-day estimates, rounded to the nearest unit.

| Simulation | Paired histories | Previous | Adaptive |
| --- | ---: | ---: | ---: |
| Cut | 200 | 109 | 53 |
| Bulk | 200 | 77 | 50 |
| Maintenance | 200 | 88 | 54 |
| Abrupt plateau | 200 | 111 | 118 |
| Diet break with 1.2 kg fluid shift | 200 | 40 | 34 |
| Partial days of 900 kcal | 195 | 101 | 55 |
| Walking increases by 6,000 steps | 200 | 164 | 53 |

All 200 histories ending in a ten-day vacation gap and five partial histories paused. They are excluded from both error columns. The plateau simulation drops expenditure by 250 kcal/day for the final three weeks. The filter’s stability costs responsiveness here. The walking simulation assumes a response close to the built-in coefficient, and the partial entries all fall below the automatic threshold. These scenarios test behavior under known assumptions. They do not establish accuracy in people or superiority to commercial systems.
