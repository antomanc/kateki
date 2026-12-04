---
version: 2
slug: "prototype-ui-mockup-html"
primary_target: "prototype/ui-mockup.html"
related_targets: []
---

# Day screen

Scope: the main day screen of the Android app (Compose), prototyped in HTML first, plus the meal detail sheet. Mode: operate.
Audience: macro counters logging several meals a day, one-handed, often on a foldable's cover screen. Task: see what is left today, log a meal in under three seconds, answer a clarification with one tap, correct grams when needed.
Constraint from the user: minimal at rest, every function reachable on request (progressive disclosure). Light by default, dark never pure black.

## Direction contract

THESIS: The day as a page in an ink notebook: one large serif numeral for what is left, a segmented ink bar for what was eaten, and a quiet list of meals ruled by hairlines. No cards, no rings, no boxes; detail (ingredients, grams, sources, corrections) lives in one bottom sheet opened from the meal.

OWN-WORLD: Sumi & Washi. Washi light: paper #F6F3EC, raised #FBF9F4, ink #1C1B18. Sumi dark: warm charcoal #141311, raised #1E1C19, off-white #EFECE6, stone #9C968B, hairlines rgba(239,236,230,.09). Earth-tone macros (indigo, ochre, rust), one warm accent used only for selection. Newsreader for numerals and titles, Zen Kaku Gothic New for UI text, tabular figures. Motion is critically damped, cubic-bezier(.22,1,.36,1), never bouncy.

STORY: The user reads 1.352 kcal left and the three macro underlines in one glance, types or dictates a meal and watches the numeral settle, answers "soia o avena?" with a whisper-light switch, and opens a meal to drag grams on the ruler while the day updates live.

FIRST VIEWPORT: Italic "Oggi" with the date, day arrows and gear. Numeral 1.352 at 80px with "kcal rimaste" on its baseline, "948 / 2.300 kcal" right-aligned above a 3.5px segmented ink bar, then P / C / F in an even row with 2px earth-tone underlines. All four meal rows visible above the floating dock at 360dp. At 720dp: left 40% pane with hero and "Abituali", right 60% pane with "Diario · 4 pasti", meals and the dock, split by one vertical hairline.

FORM: pinned by the user ("Direction chosen: 1 · Sumi & Washi", with exact palette, bar, macro row, switch, photo, motion, 720dp split and sheet specified point by point); seed: none (pinned). Signature interaction: a meal and its bar segment light up together in the warm accent, and the GramRuler recomputes ingredient, meal and day in real time.

FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, DESIGN.md, and every shipping raster carrying its provenance
