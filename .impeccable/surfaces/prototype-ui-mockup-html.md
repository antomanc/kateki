---
version: 1
slug: "prototype-ui-mockup-html"
primary_target: "prototype/ui-mockup.html"
related_targets: []
---

# Day screen

Scope: the main day screen of the Android app (Compose), prototyped in HTML first. Mode: operate.
Audience: macro counters logging several meals a day, one-handed, often on a foldable's cover screen. Task: see what is left today, log a meal in under three seconds, answer a clarification with one tap, correct grams when needed.
Constraint from the user: minimal at rest, every function reachable on request (progressive disclosure). Light and dark, never pure black.

## Direction contract

THESIS: The day as one quiet line: what is left, a bar made of today's meals, and a time column of meals. Everything else (macros per meal, ingredients, grams, presets, corrections) unfolds in place when asked. Refuses the macro dashboard of rings, cards and badges on every row.

OWN-WORLD: Warm grey ground (#F6F5F2 light, #1E1F22 dark), tonal surfaces without borders (#FFFFFF / #27282C), sage as the only accent (#2F6B5A / #8FD3BB) for the kcal bar, timeline dots and send. Macro inks (blue, amber, rose) appear only where macros are shown. Figtree throughout, tabular figures. Radii 20 for surfaces, full pill for the input dock and chips.

STORY: The user sees remaining kcal and protein at a glance, types or dictates a meal and watches it settle into the timeline, taps one chip to answer a question, and opens a meal only to correct it.

FIRST VIEWPORT: Header with "Oggi" and the date, gear on the right. Summary surface: remaining kcal at 48sp, segmented kcal bar (one segment per meal), one compact macro line "P 39/140 · C 127/260 · F 24/75". Below, the timeline: time column, sage dots on a hairline, meal title and kcal only. Input dock pinned at the bottom with mic and camera; it is the primary action.

FORM: grounded direction "Material con carattere v2", third of three in the round-3 scale; seed:347344eba9070fc6. Signature interaction: things unfold in place instead of navigating: the summary unfolds into macro bars and targets, a meal row unfolds into its ingredients and macros, and tapping a bar segment highlights its meal.

FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, DESIGN.md, and every shipping raster carrying its provenance
