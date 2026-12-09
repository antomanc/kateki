# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Users

People who count macros: they track protein, carbs, fat and calories every day, care about hitting a protein target and about their energy expenditure (TDEE), and look at the numbers daily, the way MacroFactor users do. They log several times a day, often with the plate in front of them, one-handed on a phone (a foldable is the reference device: narrow cover screen and unfolded inner screen).

## Product Purpose

Kateki (糧記, *kate* "nourishment" + *ki* "record") is a nutrition notebook that makes logging a meal take under three seconds by text, voice, photo or barcode, and returns calorie and macro estimates grounded in verified food tables instead of LLM guesswork. Success: the user logs every meal because it is faster than skipping it, and trusts the daily numbers enough to act on them.

## Positioning

Estimates are grounded, not guessed: an LLM decomposes the meal and estimates portions, but every food is matched to CREA, USDA or Open Food Facts rows, totals are computed deterministically on the device, and every figure stays editable to the gram. Local-first, bring-your-own AI key, no account, no paywall, open source (GPL-3.0).

## Operating Context

- Logging happens at meal time: type or dictate a short phrase, snap the plate, or scan a packaged product's barcode. The app can be closed while the estimate finishes.
- Reviewing happens in passing: remaining kcal and protein for the day, a glance at one meal's ingredients, a correction ("it was breast, not thigh", or dragging grams).
- Italian food culture is first-class (CREA tables, Italian dishes and phrasing); English and Italian UI from day one, then Spanish, French, German and Brazilian Portuguese.

## Capabilities and Constraints

- v0.1: day screen with daily totals vs manual kcal/P/C/F targets, meal timeline with pending estimates, meal detail with per-ingredient grams, source and raw/cooked state, inline clarification chips, presets, camera + barcode, voice dictation, BYOK provider settings (Gemini, Anthropic, OpenAI, OpenRouter, custom OpenAI-compatible endpoint), Health Connect write.
- v0.2: zip backup and restore, offline estimation queue, repeat and batch portions, home screen widget and launcher shortcuts, three-tab navigation, weight log with EWMA trend and adaptive TDEE, science-based phase & guidance system (Inverse/Linear/Mini-cut, Dynamic Maintenance, Lean/Moderate Bulk, Diet Breaks, hormonal & metabolic guardrails, weekly biofeedback & check-in ritual, phase archive), Health Connect meals & weight sync, Open Food Facts cache & label scan, micronutrients & supplements, macro closer, meal planner, and AI coach export.
- Android 14+, Kotlin + Jetpack Compose. Full technical spec in `SPEC.md`.
- Visual world: Sumi & Washi, recorded in `DESIGN.md` (the AMOLED "precision instrument" draft in SPEC §2 was rejected as too harsh).

## Brand Commitments

- Name: Kateki, part of a naming series with Ameki and Tameki, but with its own visual identity: it does not reuse their typeface, palette or look.
- Light and dark themes, following the system. Dark is not pure AMOLED black: the user found it hard on the eyes.

## Evidence on Hand

No real users, testimonials, screenshots or food photos yet. Sample meals in mockups are synthetic. Nutrition figures come from public tables (CREA, USDA, Open Food Facts) once the database exists.

## Product Principles

1. Logging speed beats completeness: a meal saved in three seconds and refined later is better than a perfect form.
2. Numbers are earned: every figure traces to a table row or a visible estimate, and the user can correct it in place.
3. Ask only when it matters: a clarification appears only when the answer moves the day by a meaningful amount, and it costs one tap.
4. The daily state reads at a glance: remaining kcal and macros are legible in one look, on the cover screen, one-handed.
5. Calm means high signal, not silence: keep `Diario` fast and uncluttered for sub-3s logging, while giving `Andamento`, phase setup, and weekly check-ins rich visual clarity and honest science-based coaching.
