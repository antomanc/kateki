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
