<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/hero-sumi.png">
  <img src="docs/images/hero-washi.png" alt="Kateki: log a meal in three seconds. Calories from food tables, not guesses. The day screen and an opened meal on two phones.">
</picture>

<p align="center">
  <b>An open-source, local-first AI calorie counter and adaptive TDEE coach for Android.</b><br>
  Type, say, photograph or scan what you ate. Kateki splits the meal into foods and grams, looks every item up in real food tables, and computes every total on your phone. Track your weight trend, adaptive expenditure, and diet phases without an account or a subscription.
</p>

<p align="center">
  <a href="https://antomanc.github.io/stats/"><img alt="Downloads" src="https://img.shields.io/endpoint?url=https://antomanc.github.io/stats/badges/kateki.json&style=flat-square"></a>
  <a href="https://github.com/antomanc/kateki/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/antomanc/kateki?label=release&style=flat-square&color=1C1B18"></a>
  <a href="LICENSE"><img alt="License: GPL-3.0" src="https://img.shields.io/badge/license-GPL--3.0-1C1B18?style=flat-square"></a>
  <img alt="Android 14+" src="https://img.shields.io/badge/Android-14%2B-1C1B18?style=flat-square">
  <img alt="No account, no tracking" src="https://img.shields.io/badge/no%20account-no%20tracking-A4452C?style=flat-square">
</p>

<p align="center">
  <a href="#install"><b>Install</b></a> · <a href="#get-started">Get started</a> · <a href="#features">Features</a> · <a href="#how-an-estimate-works">How it works</a> · <a href="#privacy">Privacy</a> · <a href="#faq">FAQ</a>
</p>

---

## Why Kateki

**Fast enough to actually stick with.** Logging a meal takes about three seconds: a short line like *"pasta with pesto, one bowl"*, dictation, a photo of the plate, a barcode, or one tap on a usual meal. You can also pre-log up to seven days ahead, open straight from the widget or launcher shortcuts, or share a photo straight into Kateki.

**Numbers you can check.** Most AI food loggers ask a model for calories and print whatever it guesses. In Kateki the model names the foods and estimates the grams; calories, macros, and 34 micronutrients come from real food composition tables (USDA FoodData Central, curated plant-based staples, Open Food Facts), totals are computed in Kotlin and checked against Atwater factors, and every ingredient shows its source. In our [NutriBench & Nutrition5k eval](docs/estimation-pipeline.md): **96% grounded in food tables, 0 Atwater violations, ~$0.002/meal**.

**Adaptive coaching, zero subscription.** The Trend tab smooths morning weigh-ins into an EWMA trend line, solves your real daily expenditure (TDEE) from your log, and runs science-based diet phases (Inverse Cut, Linear Cut, Mini-cut, Dynamic Maintenance, Lean/Moderate Bulk) with first-class Diet Breaks, 3-level metabolic guardrails, and a 30-second weekly check-in.

**Yours.** GPL-3.0. No account, no subscription, no ads, no analytics. Bring your own AI key (Gemini — including its free tier — Claude, OpenAI, OpenRouter, or any self-hosted OpenAI-compatible server), and your diary stays on your phone.

## A quick tour

https://github.com/user-attachments/assets/daa45567-bb28-41d3-a963-e4d370474186

<table>
  <tr>
    <td width="33%" valign="top">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/log_sumi.png">
        <img src="docs/screenshots/log_washi.png" alt="Typing a meal into the dock">
      </picture>
      <p><b>Log it your way.</b> Type, dictate, photograph or scan. The meal appears right away and fills in when the estimate lands; offline, it queues automatically.</p>
    </td>
    <td width="33%" valign="top">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/meal_sumi.png">
        <img src="docs/screenshots/meal_washi.png" alt="A meal opened, with the gram ruler on the pasta">
      </picture>
      <p><b>Fix it to the gram.</b> Tap a weight in the diary to see each ingredient or adjust a single food. Pre-logged meals show the full breakdown and let you copy quantities for the day.</p>
    </td>
    <td width="33%" valign="top">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/portions_sumi.png">
        <img src="docs/screenshots/portions_washi.png" alt="Splitting a batch into four servings">
      </picture>
      <p><b>Cook once, log all week.</b> Split a pot into equal servings or by weight; your portion is saved among your usuals for the next days.</p>
    </td>
  </tr>
</table>

<table>
  <tr>
    <td width="50%" valign="top">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/planner_sumi.png">
        <img src="docs/screenshots/planner_washi.png" alt="Plan a meal sheet showing a grounded tofu, rice and zucchini bowl">
      </picture>
      <p><b>Plan before you cook.</b> Tell <em>Plan a meal</em> what is in your fridge, snap a photo, or scan a barcode. It doses raw ingredients against what is left of today (or any upcoming day) and lets you lock grams on the ruler.</p>
    </td>
    <td width="50%" valign="top">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/trend_sumi.png">
        <img src="docs/screenshots/trend_washi.png" alt="Trend tab showing an active inverse cut phase, progress timeline, and weight trend chart">
      </picture>
      <p><b>Watch the trend, not the scale.</b> EWMA weight trend, adaptive TDEE, phase progress timeline, diet breaks, weekly biofeedback, and a 30-second weekly check-in that proposes updated targets.</p>
    </td>
  </tr>
</table>

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/more-sumi.png">
  <img src="docs/images/more-washi.png" alt="Left: the two-pane layout on an unfolded foldable, hero and usual meals beside the diary. Right: the home screen widget in its 4x2 and one-row sizes, with buttons to write, dictate or open the camera.">
</picture>

Built for phones and foldables (bottom bar on cover screens, navigation rail and 2-pane layouts from 600 dp up), with a Glance home screen widget, light (*Washi*) and dark (*Sumi*) themes, and six languages: English, Italian, Spanish, French, German, and Brazilian Portuguese.

## How an estimate works

**Before any model call:** typing a weight and one food (for example *125 g tofu*) can surface on-device database matches. Tap a result to log that exact row, not the Send arrow. If you have scanned a product or saved a single verified food as a usual, you can also use its exact name, e.g. *125 g Tofu Verde + Oats 42.5 g*. An **On device · no AI** preview means Send can use local values. In an open meal, the same syntax adjusts named ingredients without re-estimating the others. If a name is ambiguous or unknown, the preview stays hidden; ordinary Send may use your provider.

For descriptions or photos that need an estimate:

```mermaid
flowchart LR
    A["Your words, voice or photo"] --> B["Call 1: Read<br/>foods, grams, USDA queries"]
    B --> C["On-device lookup (Kotlin)<br/>SQLite FTS5 · Open Food Facts"]
    C --> D["Call 2: Match (low effort)<br/>picks candidate index"]
    D --> E["Kotlin computes totals<br/>and checks Atwater"]
    E --> F["Your diary, editable"]
```

1. Call 1 receives your meal, your diet profile (e.g. *"vegan, unsweetened soy milk"*), and any packaged products you previously scanned (for label values per 100 g; submitted grams take precedence when the food match is unambiguous).
2. Call 1 lists each food with its grams, raw/cooked state, and a USDA-style query. No provider tool calls are used, so every OpenAI-compatible or local model works the same way.
3. Kateki searches the on-device SQLite FTS5 food database and Open Food Facts for all items in parallel, then a cheap second call picks each item's matching candidate by index. Kateki reads the nutrition row itself, so hallucinated calories never reach your diary.
4. Kotlin computes every total from `grams / 100 × per_100g`, checks Atwater consistency, and attaches an inline one-tap clarification only when one ambiguity moves the meal meaningfully (0 ms, 0 tokens).

Barcodes skip the LLM entirely and resolve through Open Food Facts (with an offline cache, plus nutrition-label photo fallback for unknown barcodes). For the full architecture, FTS5 ranking design, and benchmark numbers, see [`docs/estimation-pipeline.md`](docs/estimation-pipeline.md).

## Features

- **Cook from tomorrow’s diary:** tap *Weigh* on a pre-logged day. Add the amount shown, check the cumulative scale reading, or tap *Tare* after resetting the physical scale. Each meal starts with a fresh bowl. This view never writes to the diary.
- **See the trade-off:** change a meal plan’s target to preview a local adjustment, compare amounts with targets, then apply or leave it alone. Pinned foods keep their weights.
- **Explore the week:** in Trend, tap kcal, protein, carbs or fat. Calories are compared with daily targets, macros with their average for complete days. Tap a bar to open that date; partial logs never lower an average.

- **Fast logging:** text, dictation, photo, gallery pick, Share to Kateki, barcode scan (with label scan fallback), usual meals, repeat, batch portions, and peer meal sittings
- **Grounded nutrition:** on-device SQLite FTS5 database (USDA + curated plant-based staples), Open Food Facts cache, deterministic Kotlin totals, inline gram ruler and conversational refine
- **Pre-logging & meal planning:** navigate up to 7 days ahead to pre-log meals, toggle Training/Rest days, open *Plan a meal* (per-day drafts), or tap the hero macros for the 0-token *Macro Closer*
- **Science-based phases & adaptive TDEE:** Inverse/Linear/Mini-cut, Dynamic Maintenance, Lean/Moderate Bulk, first-class Diet Breaks, 3-level hormonal & metabolic guardrails, optional weekly biofeedback, 3-step weekly check-in ritual, and phase archive
- **34 nutrients & coach export:** per-meal and weekly nutrient averages against EFSA references (with scheduled supplements), plus one-tap 14-day Markdown export for any AI coach
- **Android integrations:** Glance home screen widget, launcher shortcuts, optional Health Connect sync (meals written, deferring future pre-logged days until they arrive; weight synced two-way), and opt-in Android 16 AppFunctions for on-device assistants such as Gemini
- **Offline & private:** offline estimation queue via WorkManager, Keystore-encrypted API keys, full zip backup & restore (keys and device switches excluded), 6 languages, Washi & Sumi themes

## Privacy

| What | Where it goes |
| --- | --- |
| Your diary, photos, usual meals, saved scanned products, phases, settings | Stay on the phone (Room database, app-private files) |
| The search-as-you-type results, weighed label shortcut and exact gram corrections | Local only; these paths do not call the AI provider |
| Estimates and meal plans that need AI | Your chosen provider can receive text/photo, dietary context and relevant stored food details; see [How an estimate works](#how-an-estimate-works) |
| The optional 14-day coach export | Copied to the clipboard. Only paste it where you intend to share it. |
| Barcodes and packaged-product searches | Open Food Facts (cached locally for 30 days) |
| Logged meals, if you turn it on | Health Connect on the phone (written once the meal's day arrives, never read) |
| Weigh-ins, if you turn it on | Health Connect on the phone (written and read for the last 90 days) |
| API keys | Encrypted with the Android Keystore, never in logs or backups |

There is no Kateki server, account, or telemetry.

## Install

Kateki requires **Android 14+**.

<p>
  <a href="https://github.com/antomanc/kateki/releases/latest"><img alt="Get it on GitHub" src="https://img.shields.io/github/v/release/antomanc/kateki?label=Download%20APK&style=flat-square&color=1C1B18"></a>
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/antomanc/kateki"><img alt="Get it on Obtainium" src="https://img.shields.io/badge/Obtainium-auto--updates-A4452C?style=flat-square"></a>
</p>

- **Direct APK:** download `kateki-<version>.apk` from the [latest release](https://github.com/antomanc/kateki/releases/latest) (each release includes `SHA256SUMS`).
- **Automatic updates:** [add Kateki to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/antomanc/kateki) in one tap, or paste `https://github.com/antomanc/kateki` into [Obtainium](https://github.com/ImranR98/Obtainium).

## Get started

Try this first, without a key: type **125 g tofu** into Today, choose a local result and check its grams. You can undo that first entry. For free-form descriptions, photos and new plans, open **Settings → AI model** and configure a provider:

- **Free option (~30 seconds):** create a free API key in [Google AI Studio](https://aistudio.google.com/apikey), choose **Gemini**, and pick a Flash model.
- **Pay-as-you-go (~$0.20/month):** with Gemini Flash, Claude Haiku, GPT-4o mini, or [OpenRouter](https://openrouter.ai/), an estimated meal averages ~$0.002 — roughly 20 cents a month for 3 meals a day.
- **Self-hosted / local:** pick **Custom OpenAI-compatible** and point it at your own server (e.g. Ollama, llama.cpp, vLLM, or a local bridge).

Local database selections, usual meals, repeat, gram edits and the Macro Closer use **0 tokens**. Barcode lookup can require the network; reading a label photo uses AI.

To build from source, you need JDK 21 and the Android SDK:

```sh
git clone https://github.com/antomanc/kateki.git
cd kateki
./gradlew installDebug        # with a phone or emulator connected
```

## FAQ

<details>
<summary><b>Is it free?</b></summary>

Yes. Kateki is free and open source under the GPL-3.0. The only cost is whatever your AI provider bills to your own key for text/photo estimates (free on Gemini's free tier, or ~$0.002/meal on paid Flash/mini models).
</details>

<details>
<summary><b>Can I use it without an AI key?</b></summary>

Yes for on-device food selection, exact weighed saved foods, ordinary barcode lookups, usual meals, repeat, batch portions, pre-logging, the Macro Closer, weight tracking and gram edits. Estimating unrecognised descriptions or photos and generating a new meal plan need an AI provider (cloud or self-hosted).
</details>

<details>
<summary><b>How accurate is it?</b></summary>

As accurate as the portion weights. Calories and macros per 100 g come from real food composition tables (USDA, curated staples, Open Food Facts), not LLM guesses, and every ingredient can be adjusted to the gram on the ruler. The repo includes a reproducible evaluation harness against NutriBench and Nutrition5k: see [`eval/README.md`](eval/README.md) and [`docs/estimation-pipeline.md`](docs/estimation-pipeline.md).
</details>

<details>
<summary><b>How is it different from MacroFactor, MyFitnessPal, Cronometer, or Cal AI?</b></summary>

Kateki combines fast natural-language/photo logging with grounded food-table math and adaptive TDEE/phase coaching — without accounts, subscriptions, ads, or cloud lock-in. It stays intentionally focused on speed and clarity rather than social feeds or giant recipe libraries.
</details>

<details>
<summary><b>Does it work without Google Play Services?</b></summary>

Kateki is 100% free and open-source software with zero Google Play Services or proprietary binary blobs. Barcode scanning uses pure open-source ZXing on-device. Dictation uses whichever speech recognition service is configured in Android settings.
</details>

<details>
<summary><b>Does it sync with Health Connect?</b></summary>

Optionally. Kateki can write logged meals to Health Connect (holding future pre-logged meals locally until their day arrives) and sync weigh-ins both ways, so a smart scale connected to Health Connect fills your weight trend automatically.
</details>

<details>
<summary><b>Is there an iOS or web version?</b></summary>

No, Kateki is native Android only (Kotlin & Jetpack Compose).
</details>

<details>
<summary><b>What does the name mean?</b></summary>

糧記: *kate* (糧, nourishment) and *ki* (記, record). It is a sibling of [Ameki](https://github.com/antomanc/ameki) (weather) and [Tameki](https://github.com/antomanc/tameki) (expenses & subscriptions).
</details>

## Contributing & feedback

Ideas, bug reports, and pull requests are welcome in the [issues](https://github.com/antomanc/kateki/issues).

```sh
./scripts/verify.sh           # strings, ktlint + detekt, unit tests, Roborazzi screenshots, debug build
```

- [`SPEC.md`](SPEC.md): product and technical specification; [`DESIGN.md`](DESIGN.md): the *Sumi & Washi* visual system
- [`docs/estimation-pipeline.md`](docs/estimation-pipeline.md): two-call grounded estimation architecture, FTS5 ranking, and NutriBench/Nutrition5k eval results
- [`AGENTS.md`](AGENTS.md): contributor & coding-agent conventions; [`llms.txt`](llms.txt): compact summary for language models
- [`eval/README.md`](eval/README.md): measuring and improving the estimator

All screenshots in this README are Roborazzi goldens (`ReadmeScreenshotTest`), so they stay in sync with the UI; `uv run scripts/readme_images.py` rebuilds the banners.

## Sibling apps

Two other local-first, GPL-3.0 Android apps by the same author (no accounts, no ads):

- [Ameki](https://github.com/antomanc/ameki): weather on the home screen, with Material You widgets, hourly charts, and a ten-day forecast.
- [Tameki](https://github.com/antomanc/tameki): expenses and subscriptions, with what is left to spend this month and the costs worth cutting.

## License

GNU General Public License, version 3: see [LICENSE](LICENSE). [LICENSE-EXCEPTION.md](LICENSE-EXCEPTION.md) adds the permission needed to link Kateki with AndroidX and Kotlin libraries.
