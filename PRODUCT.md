# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Users

People who count macros: they track protein, carbs, fat and calories every day, care about hitting a protein target and about their energy expenditure (TDEE), and look at the numbers daily, the way MacroFactor users do. They log several times a day, often with the plate in front of them, one-handed on a phone (a foldable is the reference device: narrow cover screen and unfolded inner screen).

## Product Purpose

Kateki (糧記, *kate* "nourishment" + *ki* "record") is a nutrition notebook that aims for under three seconds to capture a meal by text, voice, photo or barcode. Capture and completion are separate: estimates can take longer. Success: the user logs every meal because it is faster than skipping it, and trusts the daily numbers enough to act on them.

## Positioning

Match foods to USDA, curated staples and Open Food Facts where possible. Optional AI identifies foods and estimates portions; it can be wrong. Totals are computed on the device and each portion stays editable. Local-first, bring-your-own AI key, no account, no paywall, open source (GPL-3.0).

## Operating Context

- Logging happens at meal time: type or dictate a short phrase, snap the plate, or scan a packaged product's barcode. The app can be closed while the estimate finishes.
- Reviewing happens in passing: remaining kcal and protein for the day, a glance at one meal's ingredients, a correction ("it was breast, not thigh", or dragging grams).
- Italian dishes and phrasing are first-class; English and Italian UI from day one, then Spanish, French, German and Brazilian Portuguese.

## Capabilities and Constraints

- v0.1: day screen with daily totals vs manual kcal/P/C/F targets, meal timeline with pending estimates, meal detail with per-ingredient grams, source and raw/cooked state, inline clarification chips, presets, camera + barcode, voice dictation, BYOK provider settings (Gemini, Anthropic, OpenAI, OpenRouter, custom OpenAI-compatible endpoint), Health Connect write.
- v0.2: zip backup and restore, offline estimation queue, repeat and batch portions, home screen widget and launcher shortcuts, three-tab navigation, weight log with EWMA trend and adaptive TDEE, science-based phase & guidance system (Inverse/Linear/Mini-cut, Dynamic Maintenance, Lean/Moderate Bulk, Diet Breaks, hormonal & metabolic guardrails, weekly biofeedback & check-in ritual, phase archive), Health Connect meals & weight sync, Open Food Facts cache & label scan, micronutrients & supplements, macro closer, meal planner, and AI coach export.
- Android 14+, Kotlin + Jetpack Compose. Full technical spec in `SPEC.md`.
- Visual world: Sumi & Washi, recorded in `DESIGN.md` (the AMOLED "precision instrument" draft in SPEC §2 was rejected as too harsh).

## Brand Commitments

- Name: Kateki, part of a naming series with Ameki and Tameki, but with its own visual identity: it does not reuse their typeface, palette or look.
- Light and dark themes, following the system. Dark is not pure AMOLED black: the user found it hard on the eyes.

## Evidence on Hand

Use the actual app screenshots in `docs/screenshots` with fictional meals. The landing page’s pasta image is illustrative; its ruler scales a sample 800 g, 1,200 kcal recipe, not a nutritional assessment of the photograph. For algorithm and meal evaluation, see `eval/scale-first.md` and `docs/estimation-pipeline.md`. Don’t present release-asset downloads as unique users.

## Discovery decisions

- **Try before installing.** A plate and an adjustable weight explain the batch workflow without an APK, account or key. Follow with real screens and scope each benchmark; keep methods one interaction away. No claims of improved conversion without measurement.
- **Hand off to the right device.** A desktop QR opens the same installation instructions on a phone. An explicit APK request checks the public stable release, with a direct GitHub release page for inspection or fallback. No third-party requests on page load.
- **Invite, never interrupt.** A permanent project link in About lets people choose to star the repository. No prompt over a meal, usage counters, incentives or inference from a click.
- **Respect the installer.** GitHub builds can check daily if invited to. WorkManager survives process death without polling on every app launch. Download and installation remain separate decisions. Other distributions keep their own update channel.

## Product Principles

1. Logging speed beats completeness: a meal saved in three seconds and refined later is better than a perfect form.
2. Numbers are earned: every figure traces to a table row or a visible estimate, and the user can correct it in place.
3. Ask only when it matters: a clarification appears only when the answer moves the day by a meaningful amount, and it costs one tap.
4. The daily state reads at a glance: remaining kcal and macros are legible in one look, on the cover screen, one-handed.
5. Calm means high signal, not silence: keep `Diario` fast and uncluttered for sub-3s logging, while giving `Andamento`, phase setup, and weekly check-ins rich visual clarity and honest science-based coaching.
