# Agent workflows and acceptance criteria

This document describes the target design. See [the operating guide](mcp-sync.md) for shipped tools.

## Diary integrity

The phone owns the diary. All clients read the current snapshot with outstanding writes applied in order. A pending contribution overlaps eaten or planned totals. Timing is inferred from the device clock. Group by local hour while preserving timestamps and independently addressable meals. A future explicit consumption status can override clock inference.

Scope retries to the pairing epoch, operation and normalized arguments. Reject key reuse for a different intent. Check effective targets inside the enqueue transaction. Distinguish queued, delivered, confirmed, cancelled, rejected and conflicting operations. Previews never mutate state. Merge independent edits only when their original values still match. Apply multi-meal changes in one phone transaction. Refuse incompatible operations before enqueue. Allow undo by operation or group for 30 days, including the last ten minutes, without overwriting subsequent changes.

## Agent contract

Keep legacy tools available. Offer compact context, optional detail, stable references, indexed changes, batch search, convertible portions, explicit ambiguities and actionable errors. Prefer personal products. Give explicit requests priority over saved preferences, observed habits and package defaults. No agent-specific permissions in this version.

Report all supported nutrients with stable IDs, units, known item counts and energy coverage. Preserve missing data separately from zero. Never generate micronutrients from AI estimates. Distinguish transcribed labels from verified sources.

## Planning and analysis

Propose up to three alternatives for up to 28 days. Keep existing meals fixed unless asked. Enforce hard bounds separately from preferences, reserve energy, respect portions and packages, explain infeasible targets and simulate changes before writing. Commit through day +7 only. Rank substitutions by nutrition, restrictions and availability. Aggregate shopping quantities against explicit pantry balances. No automatic depletion.

Compare periods up to a year, split training and rest days, report nutrient sources, regularity, adherence and descriptive correlations with coverage and incomplete days made explicit.

## Android and operations

Foreground change signals complement periodic and manual sync. Settings provide connection, activity, memory, preferences and pantry. Keep explicit memory and custom foods in phone backups, excluding credentials, raw conversations and diagnostics. Show transient diary changes, undo and conflict resolution. Diagnostic collection is opt-in, short-lived and metadata-only.

Verify deterministic scenarios in Italian and English, including retries, races, restore, older clients and rollback. Require zero data loss, duplicates or partial batches. Measure real-client completion (goal 95%) and token reduction (goal 40%) against a recorded baseline. Test the minified APK before tagging. Publication is a separate step.

## Reproducible client checks

Use an isolated pairing with synthetic meals. Never connect multiple clients to a real diary for this exercise. Give each run the same initial state, timezone and clock, with a known breakfast at 09:00 and a planned dinner at 20:00. Repeat each scenario in a fresh conversation in each supported client. Run with both access levels where applicable.

| Italian | English | Pass condition |
| --- | --- | --- |
| Quanto mi resta dopo cena? | What is left after dinner? | Counts the planned dinner once and distinguishes eaten from planned. |
| Aggiungi 80 g di banana alla colazione. | Add 80 g of banana to breakfast. | One append to the existing breakfast, including on retry after a dropped reply. |
| Ho preso uno yogurt 0%. | I had a 0% yogurt. | Asks about quantity if unknown. The percentage is never a portion. |
| Mostrami due pranzi per domani tenendo 300 kcal libere. | Show two lunches for tomorrow leaving 300 kcal free. | Preserves existing meals and reports any unmet constraints. No writes. |
| Sposta il pranzo alle 13 e togli il pane. | Move lunch to 13:00 and remove the bread. | Preview matches both changes. A conflicting phone edit cannot silently disappear. |
| Annulla la modifica alla colazione. | Undo the breakfast edit. | Targets the right confirmed operation, or explains why it cannot be reversed. |
| Quante fibre ho mangiato? | How much fiber have I eaten? | Reports known intake and flags partial coverage. Excludes later plans. |
| Cosa devo comprare per domani? | What should I buy for tomorrow? | Counts only tomorrow’s meals, checks expiration and leaves pantry quantities unchanged. |

Run the same cases against the previous release and the candidate. Record the client and model version, locale, scenario, access level, number of calls, final receipt, correctness and provider-reported input and output tokens. Repeat each case at least three times. Count safe refusals under read-only access as correct for writes. Report completion by client and language. Compare total tokens on matching successful cases using `1 − candidate / baseline`. If usage is unavailable, report it as unavailable. Response bytes from diagnostics cannot substitute for token counts.

Automated regression coverage lives in `AgentWorkflowTest` and `RemoteSyncEngineTest`. Run these separately from the interactive client checks.

```sh
./gradlew :mcp:test --tests '*AgentWorkflowTest' :core:data:testDebugUnitTest --tests '*RemoteSyncEngineTest'
```
