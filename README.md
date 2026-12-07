<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/hero-sumi.png">
  <img src="docs/images/hero-washi.png" alt="Kateki: log a meal in three seconds. Calories from food tables, not guesses. The day screen and an opened meal on two phones.">
</picture>

<p align="center">
  <b>An open-source calorie counter and macro tracker for Android.</b><br>
  Type, say or photograph what you ate. Kateki splits it into foods and grams, looks each one up in real food tables, and does the maths on your phone. Every number stays editable, and your diary never leaves the device.
</p>

<p align="center">
  <a href="https://antomanc.github.io/stats/"><img alt="Downloads" src="https://img.shields.io/endpoint?url=https://antomanc.github.io/stats/badges/kateki.json&style=flat-square"></a>
  <a href="LICENSE"><img alt="License: GPL-3.0" src="https://img.shields.io/badge/license-GPL--3.0-1C1B18?style=flat-square"></a>
  <img alt="Android 14+" src="https://img.shields.io/badge/Android-14%2B-1C1B18?style=flat-square">
  <img alt="Kotlin and Jetpack Compose" src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-1C1B18?style=flat-square">
  <img alt="No account, no tracking" src="https://img.shields.io/badge/no%20account-no%20tracking-A4452C?style=flat-square">
</p>

<p align="center">
  <a href="#get-started"><b>Get started</b></a> · <a href="#features">Features</a> · <a href="#privacy">Privacy</a> · <a href="#faq">FAQ</a> · <a href="#contributing">Contributing</a>
</p>

---

## Why Kateki

**Fast enough to actually use.** Logging a meal takes about three seconds: a phrase like "pasta with pesto, one bowl", a dictated sentence, a photo of the plate, a barcode, or one tap on a meal you eat often. The widget and the launcher shortcuts open straight into it.

**Numbers you can check.** Most AI food loggers ask a model for the calories and show you whatever it says. In Kateki the model names the foods and estimates the grams; calories and macros come from food composition tables (USDA FoodData Central, curated plant-based staples, Open Food Facts for packaged products), totals are computed in Kotlin and checked against the Atwater factors, and every ingredient shows where its numbers came from. When no table has a food, the model's own values are used and marked as an estimate.

**Yours.** No account, no subscription, no ads, no analytics. You bring your own AI key (Claude, Gemini, OpenAI, OpenRouter or any OpenAI-compatible server, self-hosted included), and the diary lives on your phone.

## A quick tour

<table>
  <tr>
    <td width="33%" valign="top">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/log_sumi.png">
        <img src="docs/screenshots/log_washi.png" alt="Typing a meal into the dock">
      </picture>
      <p><b>Log it your way.</b> Type, dictate, photograph or scan. The meal appears at once and fills in when the estimate is ready; offline, it waits in a queue.</p>
    </td>
    <td width="33%" valign="top">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/meal_sumi.png">
        <img src="docs/screenshots/meal_washi.png" alt="A meal opened, with the gram ruler on the pasta">
      </picture>
      <p><b>Fix it to the gram.</b> Each ingredient shows its grams, raw or cooked state and source. Drag the ruler, swipe away the oil, or correct in words.</p>
    </td>
    <td width="33%" valign="top">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/portions_sumi.png">
        <img src="docs/screenshots/portions_washi.png" alt="Splitting a batch into four servings">
      </picture>
      <p><b>Cook once, log all week.</b> Split a pot into servings or by weight; your portion is saved for the next days. Repeat any meal with one tap.</p>
    </td>
  </tr>
</table>

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/more-sumi.png">
  <img src="docs/images/more-washi.png" alt="Left: the two-pane layout on an unfolded foldable, hero and usual meals beside the diary. Right: the home screen widget in its 4x2 and one-row sizes, with buttons to write, dictate or open the camera.">
</picture>

**Watch the trend, not the scale.** The Trend tab turns morning weigh-ins into a smoothed trend line you can scrub day by day, estimates what you actually burn (TDEE) from your log and your weight, and, in a guided plan, proposes new targets each week for you to apply. One plan holds the goal (lose, maintain or gain at a share of body weight a week), the macros derived from it and an optional training and rest split, and weigh-ins sync with Health Connect, so a smart scale fills the log for you.

Made for phones and foldables (a bottom bar on the cover screen, a rail and a two-pane diary on the inner one), with a home screen widget, a light theme on warm paper and a dark one on charcoal, in English, Italian, Spanish, French, German and Brazilian Portuguese.

## How an estimate works

```mermaid
flowchart LR
    A["Your words, voice or photo"] --> B["Call 1: Read<br/>foods, grams, USDA queries"]
    B --> C["On-device lookup (Kotlin)<br/>SQLite FTS5 · Open Food Facts"]
    C --> D["Call 2: Match (low effort)<br/>picks candidate index"]
    D --> E["Kotlin computes totals<br/>and checks Atwater"]
    E --> F["Your diary, editable"]
```

1. The model gets your meal, your diet profile ("vegan, unsweetened soy milk") and the portions Kateki has learned from your past corrections.
2. Call 1 lists each food with its grams, raw/cooked state and a USDA-style search query (no provider tool calls, so every AI endpoint works the same). Kateki searches the on-device food database and Open Food Facts for all items in parallel, and a short second call picks each food's candidate by index. Kateki reads the values from that row itself, so a number the model copies wrong never reaches your diary.
3. Kateki computes every total from grams and per-100 g values. Impossible values are rejected, unconvertible raw/cooked mismatches are guarded, and estimated or packaged items are checked against the Atwater factors.
4. If one detail would change the numbers (soy or oat drink?), the meal asks you inline with both answers precomputed: one tap, no tokens.

Barcodes skip the model entirely and go straight to Open Food Facts. For the full architecture, FTS5 ranking design, and benchmark results on NutriBench and Nutrition5k (96% grounded in food tables, 0 Atwater violations, ~$0.002/meal), see [`docs/estimation-pipeline.md`](docs/estimation-pipeline.md).

## Features

- Logging by text, system dictation, photo or barcode, plus usual meals, repeat and batch portions
- Grounded estimates: food database on the device (SQLite full-text search), Open Food Facts, deterministic totals
- Editable ingredients: gram ruler, source badges, swipe to remove, refine in words
- Nutrients beyond the macros from the food tables: fiber, sugars, fats, salt, minerals and vitamins for every meal, with how much of it the tables cover
- A weekly nutrient panel on the trend tab: averages over your complete days against EFSA references for your sex and age, what to look at first, and the supplements you take on a schedule
- One tap copies your last 14 days as Markdown (meals, targets, weight trend, nutrients to watch) to paste into ChatGPT, Claude or Gemini for coaching
- Learns your typical portions from the corrections you make
- Diet profiles (omnivore, vegetarian, vegan, pescatarian) with free-text notes
- One calorie plan: a goal with its projected date, macros derived from it, training days that get more and rest days less over the same week, the day as an ink progress bar, browsing past days and copying yesterday
- Weight trend: morning weigh-ins smoothed into a trend line, an estimated daily expenditure (TDEE) from your log, and a weekly check-in that proposes the next step
- Offline queue, estimated automatically when the network is back
- Home screen widget and launcher shortcuts (write, dictate, camera)
- Optional Health Connect sync: meals written out, weight read and written
- Backup and restore of the whole notebook as one zip (API keys never included)
- Light and dark themes, English, Italian, Spanish, French, German and Brazilian Portuguese, compact and two-pane layouts

## Privacy

| What | Where it goes |
| --- | --- |
| Your diary, photos, usual meals, learned portions, settings | Stay on the phone (Room database, app-private files) |
| The meal you log (text or photo) | Only to the AI provider you chose, with your key |
| Barcodes and packaged-product searches | Open Food Facts |
| Logged meals, if you turn it on | Health Connect on the phone (written, never read) |
| Weigh-ins, if you turn it on | Health Connect on the phone (Kateki writes yours and reads the last 90 days from your scale or other apps) |
| API keys | Encrypted with the Android Keystore, never in logs or backups |

There is no Kateki server, account or telemetry.

## Install

Kateki needs Android 14 or newer.

<p>
  <a href="https://github.com/antomanc/kateki/releases/latest"><img alt="Get it on GitHub" src="https://img.shields.io/github/v/release/antomanc/kateki?include_prereleases&label=GitHub%20release&style=flat-square&color=1C1B18"></a>
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/antomanc/kateki"><img alt="Get it on Obtainium" src="https://img.shields.io/badge/Obtainium-add%20Kateki-A4452C?style=flat-square"></a>
</p>

**From GitHub:** download `kateki-<version>.apk` from the [latest release](https://github.com/antomanc/kateki/releases/latest) and open it. This is a preview build, so releases are marked as pre-releases. Each release has a `SHA256SUMS` file for checking the download.

**With automatic updates:** [add Kateki to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/antomanc/kateki), or add `https://github.com/antomanc/kateki` in [Obtainium](https://github.com/ImranR98/Obtainium) yourself. Turn on pre-releases while Kateki is in preview.

There is no Play Store or F-Droid release yet.

## Get started

Open Settings, choose a provider, paste your API key and log your first meal. What a meal costs depends on the model you pick (the eval reports it per meal). Barcodes, usual meals and edits cost nothing.

To build from source instead, you need a JDK 17+ and the Android SDK:

```sh
git clone https://github.com/antomanc/kateki.git
cd kateki
./gradlew installDebug        # with a phone or emulator connected
```

## FAQ

<details>
<summary><b>Is it free?</b></summary>

Yes. Kateki is free and open source under the GPL-3.0. The only cost is what your AI provider bills to your key for estimates.
</details>

<details>
<summary><b>Can I use it without an AI key?</b></summary>

Partly: barcode scans, usual meals, repeat, portions and manual edits work without one. Estimating a typed, spoken or photographed meal needs a provider. A self-hosted OpenAI-compatible server works too.
</details>

<details>
<summary><b>How accurate is it?</b></summary>

As accurate as the grams. The calories per gram come from food tables, so the remaining error is mostly portion size, which you can correct with the ruler and which Kateki learns over time. The repository has an evaluation harness that runs the real estimator on weighed meals and public datasets (NutriBench, Nutrition5k) and reports calorie error, grounding rate, cost and latency: see [`eval/README.md`](eval/README.md).
</details>

<details>
<summary><b>How is it different from MyFitnessPal, Cronometer, MacroFactor or Cal AI?</b></summary>

Kateki is a small, open-source alternative focused on logging quickly with numbers you can trace: no account, no subscription, your own AI key, and data that stays on the device. It has an adaptive TDEE from your weight trend, but no social features or recipe library.
</details>

<details>
<summary><b>Which AI providers can I use?</b></summary>

Claude (Anthropic), Gemini, OpenAI, OpenRouter, or any OpenAI-compatible server, self-hosted included. You paste your own key in Settings; it is encrypted with the Android Keystore and left out of logs and backups.
</details>

<details>
<summary><b>Does it work without Google Play Services?</b></summary>

Kateki does not call Google Play Services. Barcode scanning uses ML Kit's bundled model, which ships inside the app. Dictation uses whichever speech recognition service you chose in Android settings, so it needs one installed. It has not been tested on a de-Googled phone yet: reports are welcome in the [issues](https://github.com/antomanc/kateki/issues).
</details>

<details>
<summary><b>Does it sync with Health Connect?</b></summary>

Optionally. Kateki can write logged meals to Health Connect, and write and read weigh-ins, so a smart scale that syncs to Health Connect fills the weight log.
</details>

<details>
<summary><b>Is there an iPhone or web version?</b></summary>

No, Kateki is Android only.
</details>

<details>
<summary><b>What does the name mean?</b></summary>

糧記: *kate* (糧, nourishment) and *ki* (記, record). It is a sibling of [Ameki](https://github.com/antomanc/ameki), a weather app, and [Tameki](https://github.com/antomanc/tameki), an expense notebook.
</details>

## Roadmap

Next, tracked in the [issues](https://github.com/antomanc/kateki/issues): a one-tap summary to paste into an AI coach. Ideas and bug reports are welcome there.

## Contributing

```sh
./scripts/verify.sh           # ktlint + detekt, unit tests, screenshot tests, debug build
```

- [`SPEC.md`](SPEC.md): product and technical specification; [`DESIGN.md`](DESIGN.md): the visual system
- [`docs/estimation-pipeline.md`](docs/estimation-pipeline.md): the two-call grounded estimation architecture, FTS5 ranking, and NutriBench/Nutrition5k eval results
- [`AGENTS.md`](AGENTS.md): rules for contributors and coding agents; [`llms.txt`](llms.txt): a summary for language models
- [`eval/README.md`](eval/README.md): measuring and improving the estimator

The pictures in this README are screenshot tests too (`ReadmeScreenshotTest`), so they always show the current UI; `uv run scripts/readme_images.py` rebuilds the banner.

## Sibling apps

Kateki has two sibling apps by the same author. They are also local-first, need no account and are licensed under GPL-3.0.

- [Ameki](https://github.com/antomanc/ameki): weather on the home screen, with widgets, hourly charts and a ten-day forecast.
- [Tameki](https://github.com/antomanc/tameki): expenses and subscriptions, with what is left to spend this month and the costs worth cutting.

## License

GNU General Public License, version 3: see [LICENSE](LICENSE). [LICENSE-EXCEPTION.md](LICENSE-EXCEPTION.md) adds the permission needed to link Kateki with Google Play services, ML Kit and AndroidX.
