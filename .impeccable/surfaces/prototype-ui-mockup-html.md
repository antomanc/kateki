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

THESIS: The day as an editorial list: what is left on top, one two-line row per meal (title and kcal; time and P·C·F), everything else (ingredients, grams, targets, presets, corrections) unfolds in place when asked. Refuses the macro dashboard of rings, cards and badges on every row, and refuses decorative accent colour.

OWN-WORLD: Neutral charcoal scale in dark (#111214 canvas, #1A1C1F card, #23262B input pill and chips) with a 1px top hairline rgba(255,255,255,.07) on raised surfaces instead of shadows; paper scale in light (#F4F4F2 / #FFFFFF). No accent hue: the kcal bar is ivory (#E5E7EB) or charcoal in greyscale steps per meal, the send button is high-contrast white on dark (black on light). Colour only for the three macros, slightly desaturated. Figtree for text, JetBrains Mono for the meta line, tabular figures. Radii 24 for the hero, 20 for rows, full pill for dock and chips; photos are 40dp squircles with a 1px edge.

STORY: The user sees remaining kcal and protein at a glance, types or dictates a meal and watches it settle into the timeline, taps one chip to answer a question, and opens a meal only to correct it.

FIRST VIEWPORT: Header with "Oggi" and the date, gear on the right. Hero: remaining kcal at 48sp, "884 / 2 300 kcal" under it, segmented greyscale bar (one segment per meal), one compact macro line. Below, meal rows left-aligned with no time column. Input dock pinned at the bottom over a soft fade; on focus it offers usual meals as chips. At 720dp: hero open plus "Abituali" on the left, "Diario · N pasti" on the right.

FORM: grounded direction "Material con carattere v2", third of three in the round-3 scale; seed:347344eba9070fc6. Signature interaction: things unfold in place instead of navigating: the summary unfolds into macro bars and targets, a meal row unfolds into its ingredients and macros, and a bar segment and its meal light up together from either side.

FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, DESIGN.md, and every shipping raster carrying its provenance
