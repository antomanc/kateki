---
name: Kateki
description: A nutrition notebook in ink on paper — fast for today, rich for the journey.
colors:
  washi-paper: "#F6F3EC"
  washi-sheet: "#FFFFFF"
  washi-field: "#EFECE4"
  washi-ink: "#1C1B18"
  washi-ink-muted: "#635F55"
  washi-stone: "#686358"
  washi-fill: "#E8E2D5"
  washi-hairline: "rgba(28,27,24,.09)"
  washi-rule: "rgba(28,27,24,.15)"
  washi-track: "rgba(28,27,24,.10)"
  washi-accent: "#A4452C"
  washi-protein: "#3F5C7E"
  washi-carbs: "#805F1D"
  washi-fat: "#9C4A34"
  sumi-charcoal: "#16191F"
  sumi-sheet: "#1F232B"
  sumi-field: "#262B35"
  sumi-ink: "#EFECE4"
  sumi-ink-muted: "#A5ADBE"
  sumi-fill: "#333A47"
  sumi-hairline: "rgba(218,225,240,.12)"
  sumi-rule: "rgba(218,225,240,.22)"
  sumi-track: "rgba(218,225,240,.14)"
  sumi-accent: "#EF8766"
  sumi-protein: "#8EB8E5"
  sumi-carbs: "#DFBE72"
  sumi-fat: "#E28E74"
typography:
  display:
    fontFamily: "Newsreader, Georgia, serif"
    fontSize: "80px"
    fontWeight: 300
    lineHeight: 0.9
    letterSpacing: "-0.025em"
    fontFeature: "tnum"
    fontVariation: "opsz 72"
  display-wide:
    fontFamily: "Newsreader, Georgia, serif"
    fontSize: "64px"
    fontWeight: 300
    lineHeight: 0.9
    letterSpacing: "-0.025em"
    fontFeature: "tnum"
  headline:
    fontFamily: "Newsreader, Georgia, serif"
    fontSize: "40px"
    fontWeight: 300
    lineHeight: 1
    letterSpacing: "-0.02em"
  title-italic:
    fontFamily: "Newsreader, Georgia, serif"
    fontSize: "26px"
    fontWeight: 400
    lineHeight: 1
  section-italic:
    fontFamily: "Newsreader, Georgia, serif"
    fontSize: "20px"
    fontWeight: 400
    lineHeight: 1.2
  title:
    fontFamily: "Newsreader, Georgia, serif"
    fontSize: "21px"
    fontWeight: 400
    lineHeight: 1.25
    letterSpacing: "-0.01em"
  row-title:
    fontFamily: "Newsreader, Georgia, serif"
    fontSize: "17px"
    fontWeight: 400
    lineHeight: 1.3
    fontVariation: "opsz 18"
  row-kcal:
    fontFamily: "Newsreader, Georgia, serif"
    fontSize: "19px"
    fontWeight: 400
    lineHeight: 1.17
    fontFeature: "tnum"
  input:
    fontFamily: "Inter, system-ui, sans-serif"
    fontSize: "16px"
    fontWeight: 400
  body:
    fontFamily: "Inter, system-ui, sans-serif"
    fontSize: "14.5px"
    fontWeight: 400
    lineHeight: 1.3
  small:
    fontFamily: "Inter, system-ui, sans-serif"
    fontSize: "13px"
    fontWeight: 400
    lineHeight: 1.35
  label:
    fontFamily: "JetBrains Mono, ui-monospace, monospace"
    fontSize: "11.5px"
    fontWeight: 400
    lineHeight: 1.3
    fontFeature: "tnum"
  badge:
    fontFamily: "JetBrains Mono, ui-monospace, monospace"
    fontSize: "9.5px"
    fontWeight: 500
    letterSpacing: "0.06em"
rounded:
  hairline: "1px"
  tick: "2px"
  badge: "4px"
  photo: "6px"
  switch-inner: "7px"
  chip: "8px"
  switch: "9px"
  row: "12px"
  sheet: "22px"
  pill: "999px"
spacing:
  gutter: "22px"
  gutter-wide: "20px"
  row-y: "14px"
  row-x: "10px"
  stack: "14px"
components:
  dock:
    backgroundColor: "{colors.washi-field}"
    textColor: "{colors.washi-ink}"
    rounded: "{rounded.pill}"
    height: "56px"
    padding: "0 6px 0 20px"
  send-button:
    backgroundColor: "{colors.washi-ink}"
    textColor: "{colors.washi-paper}"
    rounded: "{rounded.pill}"
    size: "42px"
  switch-segment:
    textColor: "{colors.washi-ink-muted}"
    rounded: "{rounded.switch}"
    height: "24px"
    padding: "0 9px"
  switch-segment-active:
    backgroundColor: "{colors.washi-fill}"
    textColor: "{colors.washi-ink}"
  meal-row:
    rounded: "{rounded.row}"
    padding: "14px 10px"
    typography: "{typography.row-title}"
  source-badge:
    textColor: "{colors.washi-ink-muted}"
    typography: "{typography.badge}"
    rounded: "{rounded.badge}"
    padding: "2px 5px 1px"
  bottom-sheet:
    backgroundColor: "{colors.washi-sheet}"
    rounded: "{rounded.sheet}"
  gram-chip:
    backgroundColor: "{colors.washi-fill}"
    textColor: "{colors.washi-ink}"
    rounded: "{rounded.chip}"
    padding: "5px 9px"
---

# Design System: Kateki

## Overview

**Creative North Star: "The Ink Notebook"**

Kateki means "record of nourishment", and the screen behaves like a well-kept notebook and travel journal: ink on paper in daylight (Washi), warm off-white on charcoal at night (Sumi). Nothing on the page is trapped in Material cards or heavy boxes. Hierarchy comes from type size, ink weight, tonal washes on charts, and space.

**Calm means high signal with zero noise — never austerity, hidden controls, or guessing.** Each room of the app has a clear job:
- **Diario (Act)** combines sittings by start hour on a continuous vertical hour axis with contextual `+` triggers, quiet italic meal labels in hour headers (no header icons), and per-food rows showing canonical Microsoft Fluent Emoji food icons (`Color` / `Ink` / `None`, 87 icons mapped across `nutrition_core.db`, Open Food Facts, and per-food overrides) alongside configurable `P · C · F` macros, quantity, and a quick-edit pencil. Tapping a food row selects it and replaces the add targets with move arrows for all 24 hours. The pencil opens the unified full-screen `FoodEditorScreen` with the quantity focused and selected. Tapping the quantity field always selects all for immediate overwrite. Quick-Add shares the same `FoodEditorScreen`, keeps remaining targets above search, shows recent and frequent foods before presets, and stages everything into one plate with a single final confirmation. See [diary audit](docs/diary-audit.md).
- **Impostazioni (Organize):** a calm 2-level hub with thin-stroke `InkIcons` and live status subtitles, pushing into focused sub-pages instead of a single long scroll.
- **Andamento (Understand):** rich and visual. The user comes here specifically to read their multi-month journey — its own Display hero numeral, interactive weight & energy charts with tonal regions, visible phase progress, biofeedback trends, and proactive science-based guardrails.
- **Phase Setup & Check-in (Decide):** guided, tactile, transparent multi-step flows (`StepSheet`) where trajectories, numbers, and recommendations are felt before committing.

During an estimate, one sweep connects ingredient, portion and energy placeholders. Keep occupied space stable, leave cancellation available and announce indeterminate progress. With reduced motion all placeholders hold still.

Motion is critically damped and purposeful. Numbers settle into place, bars ease to their width, phase curves draw smoothly in ink, and sheets rise without overshoot.

**Key Characteristics:**
- One Display serif numeral anchors each primary tab (`Diario` for today's budget, `Andamento` for the active phase).
- Hairlines, space, and subtle tonal chart washes instead of Material cards, rings, or shadows on content.
- Earth-tone macros (indigo, ochre, rust) and a single warm vermilion accent for active selection — plus a one-time `HankoSeal` stamp when completing a phase.
- Warm Washi paper in daylight and crisp Seiboku (青墨) indigo-slate charcoal at night with warm Washi-ivory ink; no pure black.
- Clarity over minimalism: keep `Diario` light, while letting `Andamento`, guardrails, and coaching rituals surface the exact information the user needs without hiding it behind `?` icons.

## Colors

Warm paper and ink in two temperatures, with earth pigments for the macros and one vermilion-brown accent.

### Primary
- **Washi Ink / Sumi Off-white** (washi-ink, sumi-ink): all primary text, the numeral, the filled bar segments, the send button. In Washi it is a warm near-black; in Sumi it is a warm off-white.

### Secondary
- **Seal Vermilion** (washi-accent, sumi-accent): selection and ceremony. It marks the highlighted bar segment for the open or tapped meal, the ruler markers (`WeightRuler`, `RateRuler`), the gram chip or meal time being edited, the check beside the chosen row of a single-choice list, the filled "Aggiungi agli abituali" star, and the one-time `HankoSeal` stamp on phase completion. Outside the page it marks the undo in a toast, the listening mic, the text cursor and selection handles. Regular buttons, chart series, dock targeting chips, and normal warnings stay in ink or muted ink; `error` is reserved for destructive actions, errors, and clamped hard-floor numerals (Level 3 guardrails).

### Tertiary
- **Indigo, Ochre, Rust** (protein, carbs, fat in each theme): on the macro names and the 4 dp diary progress tracks. They never fill surfaces.

### Neutral
- **Washi Paper / Sumi Charcoal** (washi-paper, sumi-charcoal): the page ground.
- **Sheet** (washi-sheet, sumi-sheet): bottom sheets and suggestion chips, the only layer above the ground.
- **Field** (washi-field, sumi-field): the input dock and inline text fields; in Washi a shade darker than the paper, in Sumi the same as the sheet.
- **Muted Ink** (washi-ink-muted, sumi-ink-muted): meta lines, units ("kcal rimaste"), badges, placeholders.
- **Stone** (washi-stone): hint values inside the switch ("−5P"). Stone is the quietest foreground, tested to 4.5:1 even on the selected fill. Muted Ink is the small-text tone.
- **Warm Stone Fill** (washi-fill, sumi-fill): the active segment of the switch and the selected gram chip.
- **Hairline / Rule / Track**: row dividers (hairline), outlines of the switch, badges and dock (rule), and the empty part of the bar and macro underlines (track).

### Named Rules
**The One Seal Rule.** The accent marks at most one focal point on a surface (the selected meal and its segment, the ruler's active value, or the phase-completion `HankoSeal`). Never scatter vermilion across multiple competing widgets.

**The Pigment Rule.** Macro colours tint letters and 2px lines only (including chart target underlines). A macro colour never fills an area larger than an underline.

**The Paper & Ink Rule.** Washi leans warm paper; Sumi (Seiboku 青墨) uses deep pine-soot indigo-slate surfaces with four distinct elevation steps (`canvas` → `sheet` → `field` → `fill`) paired with warm Washi-ivory typography so dark mode stays crisp, legible, and unmistakably Kateki without muddy yellow shadows or pure black.

## Typography

**Display Font:** Newsreader (with Georgia, serif)
**Body Font:** Inter (with system-ui, sans-serif)
**Label/Mono Font:** JetBrains Mono (with ui-monospace)

**Character:** A literary, optical-size serif for numbers and names, paired with a neutral sans for working text and a mono for small figures. The serif carries the voice; the sans and the mono stay out of the way and keep numbers aligned.

### Hierarchy
- **Display** (300, 80px, 0.9; 64px in the 720dp pane and in `Andamento`): the primary tab hero numeral (`Diario` remaining kcal; `Andamento` active phase progress or countdown). Optical size 72, tabular figures.
- **Headline** (300, 40px, 1): the meal total inside the sheet, check-in target transitions, and milestone summary figures.
- **Title Italic** (italic 400, 26px, 1): page names ("Oggi", "Diario", "Andamento") and sheet titles. Section Italic (20px) names sections ("Abituali", "Come stai", "Il conto").
- **Title** (400, 21px, 1.25): the sheet's meal name and primary phase titles. Upright means user content or phase state; italic means the app's own pages and tools.
- **Row Title** (400, 17px, 1.3, text-wrap pretty): meal names in the list. Their kcal is Newsreader at 19px, right-aligned.
- **Body** (400, 14.5px, 1.3): ingredient names, explanations, and the correction field. The dock input is 16px (Input).
- **Small** (400, 13px, 1.35): units beside numerals, toasts, suggestion chips, guardrail explanations.
- **Label** (mono 400, 11.5px, tabular): time and P·C·F meta, the date, "948 / 2.300 kcal", hero macro values, gram chips, ruler labels, and concise phase orientation labels (`CUT INVERSO · SETT. 6 DI ~14`).
- **Badge** (mono 500, 9.5px, 0.06em, uppercase): exception provenance (`STIMA`) and contextual phase/macro markers (`AUTO · CUT`, `CONSIGLIATO`). Nominal table sources (`CREA`, `USDA`, `OFF`, `CURATO`) and cooking state appear quietly on demand instead of cluttering every ingredient row.

### Named Rules
**One Display per Tab.** Each primary tab gets at most one Display numeral (`Diario` for remaining kcal; `Andamento` for phase progress). Every other figure on that screen steps down to Headline or smaller.

**The Tabular Rule.** Every figure uses tabular numerals and locale-appropriate grouping ("1.352" in Italian, "1,352" in English), so values that update live never jitter.

## Layout

At 360dp the screen is a single column. It holds the header (54px), the hero, the bar, the macro row, and the meal list with 22px gutters; rows have 10px inner padding inside a 12px list inset. All four demo meals fit above the floating dock. The dock floats 12px from the edges over a 60px fade into the ground.

Three tabs, Diario, Andamento and Impostazioni, sit in a navigation bar at the bottom below 600dp and in a 104px rail on the left from 600dp up. Diario is home and the only tab with the dock.

At 720dp (unfolded foldable) the rail takes the left edge and the rest splits 45/55 with one vertical hairline across **both** `Diario` and `Andamento`:
- **`Diario`:** left pane holds header, `WeekStrip`, hero (`64px`), ink bar, macros, optional Check-in pill, and `Abituali`; right pane holds `Diario · N pasti`, chronological meal ledger, and floating dock. `QuickAddScreen` and sheets open over the right pane. On compact displays (`< 600dp`), diary sheets cover the bottom `NavigationBar` while preserving a top peek of the remaining-kcal odometer so controls never clip above the footer.
- **`Andamento`:** left pane holds the phase hero (`64px`), `PhaseTimeline`, guardrails, weigh-in ruler, and `SignalStrip` biofeedback; right pane holds the enlarged `WeightCanvas` (300dp) + `EnergyLane`, expenditure, last 7 days, nutrients, coach export, and past phases. Multi-step `StepSheet` flows (e.g. Phase Setup) place controls and live trajectory preview side by side on 720dp.

Rhythm is built from 14px vertical steps. Meal rows use the grid "text, optional 36px photo, kcal over grams", so the left and right edges stay straight whether or not a row has a photo.

## Elevation & Depth

Content is flat. Depth exists only for things that float over the page: the dock (1px rule ring plus a soft 0 8px 24px shade), the bottom sheet (1px top rule plus 0 −12px 36px shade over a warm scrim), and the toast. Rows, the hero and the macros never get a shadow or a box.

### Shadow Vocabulary
- **Float** (`box-shadow: 0 0 0 1px var(--rule2), 0 8px 24px var(--shade)`): the input dock.
- **Sheet** (`box-shadow: 0 -12px 36px var(--shade)`): the meal detail sheet, together with `border-top: 1px solid var(--rule2)`.

### Named Rules
**The Paper Rule.** Page content never sits inside Material cards or drop-shadow boxes; only floating tools (dock, sheet, toast) cast a shadow. Two intentional marks *on* the paper are part of the visual language:
1. **Tonal data surfaces on charts** (dynamic maintenance band in `track`, projection cone in `fill` at 40%, diet-break diagonal hatching in `rule`) — ink and wash directly on paper, never a container box.
2. **Margin notes (`MarginNote`)** — a 2dp vertical ink rule along the left margin for actionable guardrail notices, communicating hierarchy through structure and weight without boxing content or resorting to alarming red banners.

### Motion Signature
All springs are critically damped (`dampingRatio = NoBouncy`, `stiffness = 450f`) and tweens use `cubic-bezier(0.22, 1, 0.36, 1)`. For phase trajectories and milestone recaps, curves use **ink draw** (path trim over 900ms, same easing, no overshoot; instant under `LocalReducedMotion`).

## Interaction Rules

### Named Rules
**The Signifier Rule.** Calm never means invisible controls. Every interactive surface carries a consistent visual signifier (`›` on navigable telemetry such as `/ target kcal`, a 1px rule ring on tappable gram chips, an explicit pill or icon on actions). Never compensate for missing signifiers with inline coachmarks or tutorial lines (`CloserHint`, `sheet_hint`).

**The Dark-Cockpit / Layer Budget Rule.** Layer 1 displays primary decision data and *exceptions* only (`STIMA` for ungrounded AI estimates, Level 3 guardrails, active clarifications). Nominal provenance (`CREA`/`USDA`/`OFF`/`CURATO`), full micronutrient breakdowns, batch splitting, and grouping housekeeping live at Layer 2 on demand.

**The Single-Object Sheet & Viewport Rule.** Keep one canonical sheet per user-facing object: standalone meals and grouped sittings share one Food Sheet (every ingredient directly editable in place), and quick macro closers and AI meal composition share one *What to eat* (`Cosa mangiare`) sheet. On compact screens (`< 600dp`), diary sheets cover the bottom `NavigationBar` while keeping the remaining-kcal odometer peeking above the sheet handle so content and actions never clip above the footer.

**The Modeless Interaction Rule.** The same tap target always produces the same result; never split a diary row into divergent left/right tap modes on today or past days. When an automatic mode exists (the 30-minute sitting auto-join on `InputDock`), signal it calmly in paper-and-ink (never vermilion) with 1-tap dismiss on the chip and 1-tap `Separa` in the confirmation toast.

## Shapes

Corners are small and quiet. Bar segments and ruler marks have 1–2px corners. Badges have 4px corners and photos 6px, with a 1px inner edge. The switch is 9px with 7px segments, gram chips and icon-button hovers are 8px, and row highlights are 12px. The sheet's top corners are 22px. The dock, the send button, buttons and every text field (correction, keys, notes, numbers) are full pills. Photos are 36px squares, top-aligned with the title, and are full-bleed crops: never a round sticker inside a square.

## Components

### Input Dock
- **Character:** a floating pill resting on the paper.
- **Shape:** full pill, 56px tall, Field colour with the Float shadow.
- **Contents:** "Cosa hai mangiato?" placeholder, then mic and camera (44px touch targets).
- **Send:** when the field has text, a 42px ink circle grows in with the critically damped curve and replaces mic and camera. It never bounces.
- **On focus:** at 360dp, "Abituali" suggestion chips appear above the dock.

### Clarification Switch
- **Character:** whisper-light, one line.
- **Style:** the question in Muted Ink on the left. On the right, a 1px-ruled segmented switch with a 2px inset; the active segment has the Warm Stone Fill and an ink check, the other is muted with a stone delta ("Avena −5P").

### Meal Row
- **Style:** no container. A row title and a right-aligned kcal on the first line, then a Label meta line with time and P·C·F (the macro letters in their pigments). Rows are separated by hairlines. When macros round to zero, keep the time and portion visible. Total grams sit in Label under kcal on the same right edge. Today and past rows are modeless: tapping anywhere on a row opens the unified Food Sheet (1-item meals auto-expand `GramRuler`). Future pre-logged days keep their inline ingredient checklist unfolded for kitchen weighing, where tapping a row opens its ruler directly. Within a sitting, center the title, thumbnail and amounts on a shared axis in each 48dp minimum row.
- **Selected:** a faint accent wash (12px corners) on the row, and the matching bar segment turns Seal Vermilion while the other segments drop to 30% opacity.

### Ink Bar and Macro Row
- **Bar:** 3.5px tall on a visible track, with one ink segment per meal and 3px gaps. Widths ease over 0.9s.
- **Macros:** three equal columns, "P 31/140" in Label size, read-only telemetry. Each has a 2px track underline filled in its pigment.

### Bottom Sheet (Unified Food Sheet)
- **Shape:** 22px top corners, Sheet colour, drag handle, 1px top rule. Dragging down more than 96dp closes it. On compact screens, rises over the bottom `NavigationBar` while keeping the day's remaining-kcal odometer peeking at the top.
- **Contents:** Single meals and multi-entry sittings share one canonical sheet: title (or `Pasto` for grouped entries), tappable time pill (`HH:MM` or `HH:MM–HH:MM`), the Headline total with P·C·F, a single collapsed `Nutrienti ›` line, and directly editable ingredient rows (grouped under quiet entry subheaders with `•••` entry actions when a sitting holds multiple entries).
- **Ingredient Row (Dark Cockpit):** Layer 1 keeps each row clean — name, quiet cooking-state text (`crudo`/`cotto`) only when relevant, `STIMA` badge only for ungrounded AI estimates, an outlined tappable gram chip (1-tap exact numeric input at any time), and kcal. Tapping the row reveals P·C·F, nominal provenance (`CREA`/`USDA`/`OFF`/`CURATO`), `Copia`, and `Togli`. Swipe left still removes an ingredient with undo.
- **Footer** uses the same primary add button first for a single meal and a group. Save, transfer and delete stay available from the dock. Extra single-meal actions live under More.

### Meal ideas
- Two labeled rows inside Quick-Add offer macro suggestions and an AI meal plan. Both preserve the current plate and chosen time.

### Ingredient quantity

Tap the amount to select the entire number and bring up the decimal keyboard. Valid changes preview macros and totals immediately. Confirming or moving to the next ingredient saves the amount. Opening the details alone leaves the keyboard hidden.

### Navigation Bar and Rail
- **Character:** part of the page, not a toolbar over it. Material 3's bar and rail for their behaviour, none of their chrome.
- **Style:** Paper ground, a 1px hairline toward the content instead of elevation or tonal colour. The selected tab's icon sits on a Warm Stone Fill pill and it and its label are in Ink; the others are Muted Ink. Labels are mono Label type.
- **Keyboard:** the bar steps aside while the keyboard is up, so the dock rides the keyboard.

### Buttons
- **Primary:** an Ink pill with Paper text (Small, medium weight), 48dp tall. One per surface: the decision the surface exists for ("Applica", "Dividi e salva", "Scegli il modello AI").
- **Secondary:** the same pill outlined by the 1px rule, Ink text. Beside a primary, for the other answer ("Tieni così", "Annulla").
- **Text:** a bare Ink label with a 48dp touch height, for low-stakes actions in a row.
- **Icon commit:** the round Ink disc with a Paper arrow or check (send, rename, exact grams) is the primary button's compact form.
- None of them uses the accent. `InkButton` draws the first three.

### Choices
- **Few short options, one at a time:** the Clarification Switch, or equal-width pills when the options should fill the row for the thumb (rate, protein per kg). The chosen pill takes the Warm Stone Fill and Ink text inside the same 1px rule; the others are bare with Muted Ink text. Never a solid Ink pill.
- **Several on at once** (training days, supplement days): the same pills, each toggling its own fill.
- **On and off** (Health Connect): a two-segment Spento / Attivo switch rather than Material's Switch, on purpose, so every choice in Settings reads in the same light segmented language. TalkBack reads its two segments as radio buttons.
- **One of a list:** rows separated by hairlines, the chosen one marked by an accent check.

### Source Badge
- **Style:** uppercase Badge type in Muted Ink, inside a 1px rule ring with 4px corners. It never uses colour. Reserved on ingredient rows for exceptions (`STIMA`) and in coaching contexts (`AUTO · <PHASE>`, `CONSIGLIATO`); nominal database provenance lives at Layer 2 inside an expanded ingredient row.

## Do's and Don'ts

### Do:
- **Do** give each primary tab one clear Display numeral (`Diario` remaining kcal at 80px/64px; `Andamento` active phase progress at 64px), with its unit on the same baseline.
- **Do** separate list items with hairlines and space instead of Material cards, while using tonal washes on charts and 2dp left-rule `MarginNote` callouts when visual hierarchy genuinely helps the user.
- **Do** use `cubic-bezier(.22,1,.36,1)` and critically damped springs for every state change, odometer roll, and ink-draw curve.
- **Do** keep macro pigments on letters and 2px lines only.
- **Do** keep small text at Muted Ink or darker, so it holds 4.5:1 contrast in both themes.
- **Do** keep `Diario` calm, modeless, and uncluttered with clear signifiers (`›`, outlined gram chips), reserving inline richness for `Andamento`, Phase Setup, and Weekly Check-in.
- **Do** apply the Dark-Cockpit rule on food rows: surface exceptions (`STIMA`, guardrails) immediately and defer nominal provenance, nutrients, and secondary actions to Layer 2.

### Don't:
- **Don't** wrap meals, the hero, or sections in Material cards, rings, or elevated tiles.
- **Don't** remove visual signifiers to the point of needing inline coachmarks (`CloserHint`, `sheet_hint`).
- **Don't** hide important coaching or health guardrails behind tiny muted footnotes or `?` icons just to look "minimal".
- **Don't** split single meals and multi-entry sittings into separate detail sheets or split list rows into divergent left/right tap modes on today.
- **Don't** use vermilion on dock targeting chips or routine status indicators; reserve it for the active selection/ruler or `HankoSeal`.
- **Don't** use alarming red banners or nagging recurring popups for guardrails; escalate through structure (Level 1 quiet note → Level 2 actionable `MarginNote` → Level 3 `error` on the clamped limit numeral only).
- **Don't** give the navigation bar a surface colour, elevation, or a vermilion indicator; selection there is ink on stone.
- **Don't** use bounce or overshoot easing anywhere.
- **Don't** use pure black (#000) or muddy yellow-brown dark surfaces in Sumi.
- **Don't** use a solid ink pill for an answer chip; switches and choices use light rules with Warm Stone Fill on the active segment.
