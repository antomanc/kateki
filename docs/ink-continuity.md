# Kateki · Ink continuity

Native Android review, 13 December 2026. Baseline: `f50b006`. **38/40** after five critique → correction → retest rounds.

Method: design review only (detector not applicable, native platform). This is a reviewer’s assessment using Impeccable’s ten Nielsen heuristics, not an automated grade, a user study or a device performance score. All ten apply to this task-oriented interface.

## What moved, and what stayed put

The most visible difference was in the meal planner. While a request was in flight, the sheet grew and shrank around its contents, moving the target buttons before the next tap. The writing surface now has a fixed top edge, a scrollable middle and a composer at the foot.

| 360dp Washi fixture | Input | Waiting | Error | Ready | Custom target | Range |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Before | 914 | 1234 | 1038 | 291 | 291 | **943 px** |
| After | 177 | 177 | 177 | 177 | 177 | **0 px** |

These are y coordinates, not timings. In each `app/src/test/screenshots/planner_{input,planning,error,ready,custom}_360_washi.png` at 1080 × 2400, read the first solid run of white sheet paper (≥48 px) at x=756. Compare `f50b006` with `1d33187`. At 3 px/dp the former range was about 314 dp. A separate Compose test checks the actual target and send bounds and field edge during state changes. Multiline text, explicit expansion, opening the keyboard and swiping a sheet are supposed to change the layout.

## Review ledger

| Pass | Score | Finding and change | Checked again |
| --- | ---: | --- | --- |
| 1 · `6aa20fd` | 29 → 32 | Meal edits could leave the old hit map behind. Over-budget portions displaced the last segment. Compute the painted and tappable intervals together, keep the kcal unit anchored and expose one current dock action. | Edits, excess, mirrored reduced motion, dictation and IME. Fifteen clock samples from 1,000 through zero to −1,052 kept the unit edge and next row fixed. |
| 2 · `6885dba` | 32 → 34 | Checks and signed hints moved the answers. Measure their slot, stack long translations and give the controls 48dp. Turn pages with one live subtree. Keep focus visible and honor system motion and accessibility timeout changes. | Reversals, five rapid page switches, reduced motion mid-turn, German at 160%, short-window keyboard calculations. Retuned spacing after the fourth demo meal slipped below the dock. |
| 3 · `423e165` | 34 → 37 | Backup was buried behind provider settings. Index mounted sections, teach a local entry first and stabilize calendar and weekly chart geometry. Adjust the quiet pigments in both themes. | Index → Backup → Theme at 140%, eight dates in a 249dp pane, fifteen weekly chart samples. All 72 tested opaque ink/background pairs reach 4.5:1. This is not a blanket contrast claim for composites. |
| 4 · `83dd612` | 37 → 37 | A transparent lookup message was still announced when idle. Expose only current status, reserve the guidance and controls, and draw a registration guide for labels without changing capture. | At 320dp and 150% text, five scan-state changes kept the frame and shutter bounds fixed. Reviewed intermediate motion frames. The full gallery still showed clipped background numerals under tall forms. |
| 5 · `e0ea98b` | 37 → 38 | Anchor the planner across requests, silence Send during dictation, leave only the heading above full-height forms, and budget separately for system bars. | Replayed waiting/error/reply, keyboard action and inset tests. Reviewed the 29 affected renders again after recording the final goldens in `1d33187`. |

Scores in order: status, match to the task, control, consistency, error prevention, recognition, efficiency, aesthetics, recovery, help. Each is out of four.

| Revision | Status | Match | Control | Consistency | Prevention | Recognition | Efficiency | Aesthetics | Recovery | Help |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Baseline | 3 | 3 | 3 | 3 | 2 | 3 | 3 | 3 | 3 | 3 |
| 1 | 4 | 3 | 3 | 3 | 4 | 3 | 3 | 3 | 3 | 3 |
| 2 | 4 | 3 | 3 | 4 | 4 | 3 | 3 | 3 | 4 | 3 |
| 3 | 4 | 4 | 4 | 4 | 4 | 4 | 3 | 3 | 4 | 3 |
| 4 | 4 | 4 | 4 | 4 | 4 | 4 | 3 | 3 | 4 | 3 |
| 5 | 4 | 4 | 4 | 4 | 4 | 4 | 3 | 4 | 4 | 3 |

The notebook’s strongest moment is still the measured correction: the digit rolls and the ink follows the portion, without displacing adjacent controls. The index removes the need to remember the order of settings. Two points remain: seven separate chart days can be narrower than a 48dp target on the cover display, and first-time users must still understand technical provider choices. Test one-handed day selection and a first offline entry with new users before raising those scores.

## Reproduction and limits

Run `scripts/verify.sh`. The final run passed: 792 string keys in six languages, ktlint, detekt, 875 tests (none skipped or failed), Roborazzi verification and the debug build. The visual review covered 182 app and widget goldens plus 18 README captures, with compact 360×800dp and expanded 720×840dp examples in Washi and Sumi. The five derived README previews were regenerated. Use `InkContinuityTest`, `InkControlsTest`, `NotebookInteractionTest`, `CameraContinuityTest` and `MealPlannerScreenshotTest` for the targeted checks.

Synthetic data only. Goldens hold motion still; the interaction checks also advance Compose’s clock. No handset or emulator was connected. Before release, test real keyboard insets, TalkBack traversal, predictive back, live camera framing and fold/unfold continuity. Profile frame times on a device. These checks do not establish zero shift across every possible configuration or a frame-rate improvement.
