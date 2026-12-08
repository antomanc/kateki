---
name: Kateki
description: A nutrition notebook in ink on paper. One numeral, one bar, a quiet list.
colors:
  washi-paper: "#F6F3EC"
  washi-sheet: "#FFFFFF"
  washi-field: "#EFECE4"
  washi-ink: "#1C1B18"
  washi-ink-muted: "#6E695F"
  washi-stone: "#7A756B"
  washi-fill: "#E8E2D5"
  washi-hairline: "rgba(28,27,24,.09)"
  washi-rule: "rgba(28,27,24,.15)"
  washi-track: "rgba(28,27,24,.10)"
  washi-accent: "#A4452C"
  washi-protein: "#3F5C7E"
  washi-carbs: "#8C6A1F"
  washi-fat: "#9C4A34"
  sumi-charcoal: "#141311"
  sumi-sheet: "#1E1C19"
  sumi-field: "#1E1C19"
  sumi-ink: "#EFECE6"
  sumi-ink-muted: "#9C968B"
  sumi-fill: "#2C2925"
  sumi-hairline: "rgba(239,236,230,.09)"
  sumi-rule: "rgba(239,236,230,.17)"
  sumi-track: "rgba(239,236,230,.12)"
  sumi-accent: "#D9876C"
  sumi-protein: "#93A9C4"
  sumi-carbs: "#C9AC6A"
  sumi-fat: "#CF8A72"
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

Kateki means "record of nourishment", and the screen behaves like one page of a well-kept notebook: ink on paper in daylight (Washi), warm off-white on charcoal at night (Sumi). Each day has one large serif numeral for what is left, one segmented ink bar for what was eaten, and a list of meals separated by hairlines. Nothing is boxed. Hierarchy comes from type size, ink weight and space.

Density is low at rest, and detail appears on request. A meal row shows a title, kcal, time and P·C·F. Tapping it opens a bottom sheet with ingredients, grams, cooking state, data source and corrections. Colour carries meaning only: three earth tones for the macros and one warm accent for selection.

Motion is calm and critically damped. Numbers settle into place, bars ease to their width, and the sheet rises without overshoot.

**Key Characteristics:**
- One serif numeral dominates the day; everything else is small and quiet.
- Hairlines and space instead of cards, rings or shadows on content.
- Earth-tone macros (indigo, ochre, rust) and a single warm accent for "this one".
- Warm neutrals in both themes; no cold blue-grey, no pure black.
- Progressive disclosure: the sheet holds the detail, the list stays light.

## Colors

Warm paper and ink in two temperatures, with earth pigments for the macros and one vermilion-brown accent.

### Primary
- **Washi Ink / Sumi Off-white** (washi-ink, sumi-ink): all primary text, the numeral, the filled bar segments, the send button. In Washi it is a warm near-black; in Sumi it is a warm off-white.

### Secondary
- **Seal Vermilion** (washi-accent, sumi-accent): selection only. It marks the highlighted bar segment for the open or tapped meal, the ruler markers (GramRuler, WeightRuler), the gram chip or meal time being edited, the check beside the chosen row of a single-choice list, and the filled "Aggiungi agli abituali" star. Outside the page it marks the undo in a toast, the listening mic, the text cursor and selection handles. Values, buttons, chart points, targets and warnings are ink or stone.

### Tertiary
- **Indigo, Ochre, Rust** (protein, carbs, fat in each theme): only on the macro letters and on the 2px macro underlines. They never fill surfaces.

### Neutral
- **Washi Paper / Sumi Charcoal** (washi-paper, sumi-charcoal): the page ground.
- **Sheet** (washi-sheet, sumi-sheet): bottom sheets and suggestion chips, the only layer above the ground.
- **Field** (washi-field, sumi-field): the input dock and inline text fields; in Washi a shade darker than the paper, in Sumi the same as the sheet.
- **Muted Ink** (washi-ink-muted, sumi-ink-muted): meta lines, units ("kcal rimaste"), badges, placeholders.
- **Stone** (washi-stone): hint values inside the switch ("−5P"). Washi stone fails 4.5:1 on paper, so it is never used for small body text. Muted Ink is the small-text tone.
- **Warm Stone Fill** (washi-fill, sumi-fill): the active segment of the switch and the selected gram chip.
- **Hairline / Rule / Track**: row dividers (hairline), outlines of the switch, badges and dock (rule), and the empty part of the bar and macro underlines (track).

### Named Rules
**The One Seal Rule.** The accent marks exactly one thing at a time: the selected meal and its segment, or the ruler's current value. If two things are accented, one of them is wrong.

**The Pigment Rule.** Macro colours tint letters and 2px lines only. A macro colour never fills an area larger than an underline.

**The Warm Neutral Rule.** Every neutral leans warm in both themes. A cool grey or blue-black is off-world.

## Typography

**Display Font:** Newsreader (with Georgia, serif)
**Body Font:** Inter (with system-ui, sans-serif)
**Label/Mono Font:** JetBrains Mono (with ui-monospace)

**Character:** A literary, optical-size serif for numbers and names, paired with a neutral sans for working text and a mono for small figures. The serif carries the voice; the sans and the mono stay out of the way and keep numbers aligned.

### Hierarchy
- **Display** (300, 80px, 0.9; 64px in the 720dp pane): remaining kcal only. Optical size 72, tabular figures.
- **Headline** (300, 40px, 1): the meal total inside the sheet.
- **Title Italic** (italic 400, 26px, 1): page names "Oggi" and "Diario", and the title of every sheet that is a tool (the camera, the macro closer, the plan, onboarding, the nutrients). Section Italic (20px) names "Abituali".
- **Title** (400, 21px, 1.25): the sheet's meal name. Upright means content the user wrote; italic means the app's own pages and tools.
- **Row Title** (400, 17px, 1.3, text-wrap pretty): meal names in the list. Their kcal is Newsreader at 19px, right-aligned.
- **Body** (400, 14.5px, 1.3): ingredient names and the correction field. The dock input is 16px (Input).
- **Small** (400, 13px, 1.35): units beside numerals, toasts, suggestion chips.
- **Label** (mono 400, 11.5px, tabular): time and P·C·F meta, the date, "948 / 2.300 kcal", hero macro values, gram chips, ruler labels.
- **Badge** (mono 500, 9.5px, 0.06em, uppercase): CRUDO / COTTO and CREA / USDA / Stima. It appears only on ingredient rows inside the sheet.

### Named Rules
**The Single Numeral Rule.** Only one number on screen uses Display. Every other number steps down to Headline or the row kcal size.

**The Tabular Rule.** Every figure uses tabular numerals and Italian grouping ("1.352", "2.300"), so values that update live never jitter.

## Layout

At 360dp the screen is a single column. It holds the header (54px), the hero, the bar, the macro row, and the meal list with 22px gutters; rows have 10px inner padding inside a 12px list inset. All four demo meals fit above the floating dock. The dock floats 12px from the edges over a 60px fade into the ground.

Three tabs, Diario, Andamento and Impostazioni, sit in a navigation bar at the bottom below 600dp and in a 104px rail on the left from 600dp up. Diario is home and the only tab with the dock.

At 720dp (unfolded foldable) the rail takes the left edge and the rest splits 45/55 with one vertical hairline. The left pane holds the header, the hero (numeral at 64px), the bar, the macros and "Abituali" (quick-add rows with a round + button). The right pane holds "Diario · N pasti", the meal list, and the dock. The bottom sheet opens over the right pane only.

Rhythm is built from 14px vertical steps. Meal rows use the grid "text, 36px photo, 46px kcal", so the left and right edges stay straight whether or not a row has a photo.

## Elevation & Depth

Content is flat. Depth exists only for things that float over the page: the dock (1px rule ring plus a soft 0 8px 24px shade), the bottom sheet (1px top rule plus 0 −12px 36px shade over a warm scrim), and the toast. Rows, the hero and the macros never get a shadow or a box.

### Shadow Vocabulary
- **Float** (`box-shadow: 0 0 0 1px var(--rule2), 0 8px 24px var(--shade)`): the input dock.
- **Sheet** (`box-shadow: 0 -12px 36px var(--shade)`): the meal detail sheet, together with `border-top: 1px solid var(--rule2)`.

### Named Rules
**The Paper Rule.** Anything that is part of the page lies flat on it. Only tools that float over the page (dock, sheet, toast) cast a shadow.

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
- **Style:** no container. A row title and a right-aligned kcal on the first line, then a Label meta line with time and P·C·F (the macro letters in their pigments). Rows are separated by hairlines. A row whose macros are all zero shows only the time.
- **Selected:** a faint accent wash (12px corners) on the row, and the matching bar segment turns Seal Vermilion while the other segments drop to 30% opacity.

### Ink Bar and Macro Row
- **Bar:** 3.5px tall on a visible track, with one ink segment per meal and 3px gaps. Widths ease over 0.9s.
- **Macros:** three equal columns, "P 31/140" in Label size. Each has a 2px track underline filled in its pigment.

### Bottom Sheet (Meal Detail)
- **Shape:** 22px top corners, Sheet colour, drag handle, 1px top rule. Dragging down more than 90px closes it.
- **Contents:** Title, time and ingredient count, the Headline total with P·C·F, then ingredient rows. Each row shows the name, badges, a gram chip and its kcal.
- **Remove:** swipe a row left to remove it, with "Annulla" in the toast. Cooking oil is always its own row.
- **Footer:** "Aggiungi agli abituali" (a star that fills in the accent) and the "Correggi a parole…" pill field.

### GramRuler (Signature)
- **Behaviour:** tapping an ingredient unfolds a horizontal canvas ruler. Ticks mark every 1g, 5g and 10g, labels every 10g, and a haptic fires every 10g. The edges fade out with a mask and the marker is Seal Vermilion. It responds to drag with inertia, the wheel, and the arrow keys (Shift for 10g).
- **Live updates:** the ingredient kcal, the meal total, the hero numeral and the bar all recompute while dragging. On release, a toast confirms "Ricorderò N g per …".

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
- **Style:** uppercase Badge type in Muted Ink, inside a 1px rule ring with 4px corners. It never uses colour.

## Do's and Don'ts

### Do:
- **Do** keep remaining kcal as the only Display numeral (80px at 360dp, 64px at 720dp), with its unit on the same baseline.
- **Do** separate list items with hairlines (rgba(28,27,24,.08) / rgba(239,236,230,.09)) and space, never with containers.
- **Do** use cubic-bezier(.22,1,.36,1) for every state change, and ease numbers into their new value instead of swapping them.
- **Do** keep macro pigments on letters and 2px lines only.
- **Do** keep small text at Muted Ink or darker, so it holds 4.5:1 in both themes.

### Don't:
- **Don't** put meals, the hero or the macros in cards, rings or boxed tiles.
- **Don't** give the navigation bar a surface colour, elevation or a vermilion indicator; selection there is ink on stone.
- **Don't** use bounce or overshoot easing anywhere.
- **Don't** use pure black (#000) or cool blue-grey neutrals in Sumi.
- **Don't** use a solid ink pill for an answer chip; the clarification is a light segmented switch.
- **Don't** add eyebrow or kicker labels above headings; the badges belong only to ingredient rows.
