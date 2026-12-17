# Adaptive expenditure

Kateki estimates average expenditure over recent days. The result depends on the accuracy of the diary. Systematically missing food and changes in expenditure can produce identical observations.

## Evidence and design choices

[Hall and Chow](https://pmc.ncbi.nlm.nih.gov/articles/PMC3127505/) studied the inverse problem of estimating changes in intake from repeated weights. Fluid shifts after dietary transitions and short measurement periods limited precision. Their confidence intervals do not transfer directly to expenditure inferred from a food diary.

[MacroFactor's version notes](https://help.macrofactorapp.com/en/articles/74-expenditure-version) describe a four-day weekly minimum for V3. Its [partial logging guidance](https://help.macrofactorapp.com/en/articles/241-what-is-partial-logging) explains why a partial log can distort the estimate for weeks. The published product guidance does not establish a universal cutoff or disclose a complete estimator.

Kateki keeps its existing directional energy costs and ten-day phase adjustment. The chart uses EWMA. The solver fits raw daily weights with Huber regression to avoid passing the lag of a smoothed chart into energy balance. It first estimates the direction, then subtracts the cumulative energy deviation from each weight before refitting. Each morning corresponds to food consumed through the previous evening. This assumes a roughly constant expenditure in the fitted interval.

A blank or excluded day adds zero **deviation** from the observed mean. It contributes no observation to weekly averages. A confirmed fast contributes zero **intake**. An estimated day keeps its logged energy and reduces trust in the window. An unusual day with missing food benefits from an approximate entry before marking it estimated. Missing high-intake days can otherwise still bias expenditure downward.

The reference is the profile estimate or, if unavailable, the plan budget. The latter can bias a preliminary estimate toward the goal. The observation share grows with weights and span, falls with median absolute residual and estimated days, and includes a missing-day variance term proportional to missing count divided by squared span. Its scale factors and the automatic low-intake threshold are heuristics. The confidence label describes data quality. It has no calibrated probability interpretation.

On interruption, the displayed value is reconstructed from previous eligible weigh-ins using the current reference and available diary history. It can change with edits. It is not a stored historical measurement. A paused estimate cannot independently trigger a new check-in. See [the specification](../SPEC.md) for gates and review options.

## Synthetic check

A local comparison against the previous model bundled in the eval distribution used 500 simulated 28-day cuts per scenario. The validation run reset Java Random to seed 19377 for each scenario. Starting tissue weight was 75 kg, expenditure 2500 kcal/day, prior 2500 plus a Gaussian error with SD 300. For each of 29 mornings the water offset was 0.65 times the previous offset plus Gaussian noise with SD 0.32 kg, starting at zero. Daily intake was 2100 plus Gaussian noise with SD 220 kcal, with integer truncation. Tissue change was (intake − 2500) / 7700 kg. On the first 28 days, the incomplete scenarios drew an independent uniform random number after intake and hid or replaced the log when below 0.18.

| Scenario | Paired windows | Previous MAE (kcal/day) | New MAE (kcal/day) |
| --- | ---: | ---: | ---: |
| Complete | 500 | 103.3 | 97.0 |
| Missing at random | 488 | 110.4 | 98.8 |
| Partial logs of 1000 kcal | 488 | 204.7 | 98.8 |

The new model paused in 12 windows in each incomplete scenario and all 500 with a final ten-day gap. Paused windows are excluded from both columns. The identical incomplete results follow from every simulated partial log falling below the automatic threshold. Larger partial totals need manual review. These synthetic cuts share assumptions with the estimator and cannot establish accuracy in people, during bulks or when missingness depends on actual intake.
