<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/hero-sumi.png">
  <img src="docs/images/hero-washi.png" alt="Kateki on Android. The Trend and Today screens show an active cut, weight history and the remaining meal budget.">
</picture>

<p align="center">
  <b>Adaptive nutrition coaching for Android, with an open MCP server.</b><br>
  Estimate daily energy expenditure from your meals and weigh-ins. Review a new target each week. Connect an AI assistant to plan meals, fit portions and update your diary through a server you control.<br><br>
  <a href="https://github.com/antomanc/kateki/releases/latest"><b>Download signed APK</b></a> · <a href="https://kateki.antomanc.com/">Website</a> · <a href="#real-reproducible-benchmarks">Benchmarks</a> · <a href="#get-started">Try offline without a key</a>
</p>

<p align="center">
  <a href="https://antomanc.github.io/stats/"><img alt="Release asset downloads, including checksums" src="https://img.shields.io/endpoint?url=https://antomanc.github.io/stats/badges/kateki.json&style=flat-square"></a>
  <a href="https://github.com/antomanc/kateki/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/antomanc/kateki?label=release&style=flat-square&color=1C1B18"></a>
  <a href="LICENSE"><img alt="License: GPL-3.0" src="https://img.shields.io/badge/license-GPL--3.0-1C1B18?style=flat-square"></a>
  <img alt="Android 14+" src="https://img.shields.io/badge/Android-14%2B-1C1B18?style=flat-square">
  <img alt="No account, no tracking" src="https://img.shields.io/badge/no%20account-no%20tracking-A4452C?style=flat-square">
</p>

<p align="center">
  <a href="#install"><b>Install</b></a> · <a href="#adaptive-expenditure">Adaptive TDEE</a> · <a href="#your-assistant-in-kateki">MCP</a> · <a href="#real-reproducible-benchmarks">Benchmarks</a> · <a href="#a-quick-tour">Tour</a> · <a href="#how-an-estimate-works">How it works</a> · <a href="#features">Features</a> · <a href="#privacy">Privacy</a> · <a href="#faq">FAQ</a>
</p>

---

## Adaptive expenditure

**How much energy am I using each day?** Kateki estimates your total daily energy expenditure (TDEE) on your phone. The estimate feeds a weekly check-in for cutting, maintaining or gaining weight. You see the proposed calories and macros before deciding whether to apply them.

- **Separate scale noise from tissue change.** An extended Kalman filter tracks tissue weight, temporary fluctuations and expenditure together. A body fat estimate, if available, changes the energy cost of weight change. Optional Health Connect steps account for changes in walking.
- **Keep a messy week useful.** Open **Trend → Review diary** to mark a partial day, confirm an unusually low intake, record a fast or flag a rough estimate. An empty day is unknown. If coverage drops too far, updates pause.
- **See what supports the number.** Tap **?** beside expenditure for model uncertainty and the step adjustment. The model cannot detect every missing meal. Review your diary before changing targets.

[How the filter works and where it struggles](docs/adaptive-expenditure.md) · [Monte Carlo tests](core/model/src/test/kotlin/dev/antomanc/kateki/core/model/ExpenditureMonteCarloTest.kt)

## Your assistant in Kateki

> “Check my targets for tomorrow. Plan a lunch around 150 g of tofu. Adjust the rice and oil to fit, show me the portions, then wait for my approval.”

Connect a compatible AI assistant through **Model Context Protocol (MCP)**. The optional self-hosted server gives it access to the latest synced diary, phase, estimated expenditure, nutrients and saved foods. Kateki’s portion solver handles the arithmetic. An assistant with write access can queue meals up to seven days ahead, adjust portions, replace or delete meals, record weight and set training or rest days.

| Ask your assistant | What happens |
| --- | --- |
| “How reliable is my estimate this week?” | `get_coach_context` returns the estimate when available, confidence, coverage and phase. |
| “Keep the tofu fixed and fit the rest of lunch.” | `search_foods` and `fit_portions` turn food references and targets into gram quantities. |
| “Save lunch for tomorrow. Did my phone accept it?” | `queue_meal` submits a command. `get_sync_status` distinguishes pending, applied, rejected and conflicting changes. |

The phone validates changes on sync. Write access allows commands without a separate confirmation screen. Use a read-only token for advice alone. The Android app works independently of the server.

[Connect an assistant with Docker and HTTPS](docs/mcp-sync.md#quick-start) · [Explore the MCP tools](docs/mcp-sync.md)

## Food logging

Type, dictate, photograph or scan a meal. Search weighed foods offline, split recipes by serving or weight, and inspect each ingredient’s source. With your own AI provider, Kateki identifies foods and portions, looks up nutrition data and totals the meal in Kotlin. No account or subscription required.

## Real, reproducible benchmarks

Almost no calorie tracker publishes reproducible accuracy benchmarks. Kateki ships an open evaluation harness (`./gradlew :eval:run`) against [NutriBench](https://huggingface.co/datasets/dongx1997/NutriBench) and [Nutrition5k](https://github.com/google-research-datasets/Nutrition5k), plus deterministic benchmarks for its portion solver and on-device food search.

| Benchmark | Measured Result | Scope & Details |
| --- | --- | --- |
| **[Adaptive TDEE](docs/adaptive-expenditure.md)** · 1,600 synthetic histories | **54 kcal/day** maintenance MAE · **118 kcal/day** after an abrupt expenditure drop | Eight simulated scenarios. Lower error than the previous solver in six of seven scored scenarios. All 200 vacation cases paused. Real-world accuracy remains unverified. |
| **[AI Meal Estimation](docs/estimation-pipeline.md)** *(NutriBench + Nutrition5k)* | **97.3% grounded** · **0 Atwater errors**<br>**90.4 kcal** dev MAE · **81.9 kcal** photo MAE<br>**31.5 kcal** (9.8% medAPE) plant-based | 105 dev meals (64 text + 41 overhead photos), v4 with SubQ Savant 1.4, **105/105 completed**, **~$0.002/meal** (up from 0% grounding with naive tool+schema calls). Untouched 35-meal holdout (v2): **57.9 kcal MAE** (42.4 kcal NutriBench), **95.7% grounded**. |
| **[Portion Solver & Scale-First](eval/scale-first.md)** *(1,000 synthetic cases)* | **1,000 / 1,000** targets hit *(up from 951)*<br>**0.281 kcal** MAE · **0.010 g** macro MAE<br>**1.9 µs** median · **0 API calls** for saved labels | Reachable targets within 7% kcal and 6 g per requested macro while preserving pinned foods. Also verifies 1,000/1,000 exact weighed saved-label entries resolve locally, even during provider outages. |
| **[On-Device FTS5 Search](docs/estimation-pipeline.md#3-replacing-bm25-with-tiered-fts5--lexical-ranking)** *(88 common staples)* | **41 → 64** top-1 · **65 → 82** top-5<br>**< 20 ms** average lookup latency | Tiered SQLite FTS5 relaxation + lexical ranking with English/Italian plural stemming, head-segment scoring, and raw/cooked hints. 100% offline. |

> Run the estimator eval against any provider or local model yourself: see [`eval/README.md`](eval/README.md) and [`docs/estimation-pipeline.md`](docs/estimation-pipeline.md).

## A quick tour

https://github.com/user-attachments/assets/daa45567-bb28-41d3-a963-e4d370474186

<table>
  <tr>
    <td width="33%" valign="top">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/log_sumi.png">
        <img src="docs/screenshots/log_washi.png" alt="Typing a meal into the dock with an inline clarification chip">
      </picture>
      <p><b>Log in three seconds.</b> Type, dictate, photograph, scan, or pick an offline USDA match. Inline 1-tap clarifications appear only when an ambiguity meaningfully moves your day.</p>
    </td>
    <td width="33%" valign="top">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/meal_sumi.png">
        <img src="docs/screenshots/meal_washi.png" alt="A meal opened, showing ingredient quantities, sources and macros">
      </picture>
      <p><b>Verify &amp; fix to the gram.</b> Every ingredient shows its source (<code>USDA</code>, <code>CREA</code>, <code>OFF</code>) and raw/cooked state. Tap a quantity to type its replacement or refine in words.</p>
    </td>
    <td width="33%" valign="top">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/trend_sumi.png">
        <img src="docs/screenshots/trend_washi.png" alt="Trend tab showing an active inverse cut phase, progress timeline, guardrails, and weight trend chart">
      </picture>
      <p><b>Adaptive TDEE &amp; diet phases.</b> Weight trend, Kalman expenditure estimate, phase progress timeline, Diet Breaks, 7 metabolic guardrails, and a 30-second weekly check-in.</p>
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
      <p><b>Plan before you cook.</b> Tell <em>Plan a meal</em> what is in your fridge, snap a photo, or scan a barcode. Pin an ingredient (like 150 g tofu) and let the solver dose the rest against today’s or next week’s remaining macros.</p>
    </td>
    <td width="50%" valign="top">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/portions_sumi.png">
        <img src="docs/screenshots/portions_washi.png" alt="Splitting a cooked batch into equal servings or by weight">
      </picture>
      <p><b>Batch prep &amp; pre-logging.</b> Pre-log up to 7 days ahead (with a <em>Weigh</em> scale walkthrough and tare), or split a cooked pot into equal servings or by weight and save your share to Usuals.</p>
    </td>
  </tr>
</table>

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/more-sumi.png">
  <img src="docs/images/more-washi.png" alt="Left: the two-pane layout on an unfolded foldable, hero and usual meals beside the diary. Right: the home screen widget in its 4x2 and one-row sizes, with buttons to write, dictate or open the camera.">
</picture>

Built natively in Kotlin & Jetpack Compose for phones and foldables (bottom bar on cover screens, navigation rail and 2-pane layouts from 600 dp up), with Glance home screen widgets, light (*Washi*) and dark (*Sumi*) themes, and six languages: English, Italian, Spanish, French, German, and Brazilian Portuguese.

## How an estimate works

**Zero-token fast paths:** typing a weight and one food (for example *125 g tofu*) surfaces on-device SQLite matches in under 20 ms — tap a result to log that exact row without calling any model. Scanned products and single verified usuals also resolve locally when typed with weights (e.g. *125 g Tofu Verde + Oats 42.5 g*, marked **On device · no AI**), and the same syntax edits named ingredients in an open meal. Barcodes go straight to Open Food Facts (cached 30 days).

For free-form descriptions or plate photos:

```mermaid
flowchart LR
    A["Words, voice or photo"] --> B["Call 1: Read<br/>items, grams, USDA queries"]
    B --> C["Parallel Lookup (Kotlin)<br/>SQLite FTS5 · Saved labels · OFF"]
    C --> D["Call 2: Match (low effort)<br/>picks candidate index"]
    D --> E["Kotlin computes totals<br/>yield conversion · Atwater check"]
    E --> F["Diary meal (editable)"]
```

1. **Call 1 — Read** parses your meal into discrete items (cooking oils, butter, and dressings always separate with `is_added_fat = true`), with grams, raw/cooked state, and a USDA-style query. No provider tool calls are required, so Gemini, Claude, OpenAI, OpenRouter, and self-hosted models behave identically.
2. **Parallel On-Device Lookup** searches the bundled SQLite FTS5 food table, your saved scanned labels, and Open Food Facts concurrently.
3. **Call 2 — Match** runs at low reasoning effort and picks each item's matching candidate by integer index. Kateki reads the nutrition row itself, so hallucinated calories never reach your diary.
4. **Kotlin Math & Guardrails** converts raw↔cooked yields, computes every item and day total from `grams / 100 × per_100g`, validates Atwater consistency, and attaches an inline one-tap clarification only when one ambiguity moves the meal meaningfully (0 ms, 0 tokens).

For the full architecture, FTS5 ranking design, and benchmark tables, see [`docs/estimation-pipeline.md`](docs/estimation-pipeline.md).

## Features

- **Fast logging:** text, dictation, plate photo, gallery pick, Share to Kateki, on-device barcode scan (with nutrition-label photo fallback), offline weighed search, usual meals, repeat, batch portions, and peer meal sittings
- **Grounded nutrition:** on-device SQLite FTS5 database (USDA + curated plant-based staples), Open Food Facts cache, deterministic Kotlin totals, direct quantity editing, and conversational refine (*"it was breast, not thigh"*)
- **Pre-logging, Meal Planner & Macro Closer:** navigate up to 7 days ahead to pre-log meals, toggle Training/Rest days, follow the *Weigh* cooking walkthrough with cumulative scale & tare, use *Plan a meal* with pinned ingredients and live tradeoff previews, or tap the hero macros for the 0-token *Macro Closer*
- **Science-based phases & adaptive TDEE:** Kalman expenditure model, optional step adjustment, Inverse/Linear/Mini-cut, Dynamic Maintenance, Lean/Moderate Bulk, first-class Diet Breaks, 3-level hormonal & metabolic guardrails, weekly biofeedback, 30-second weekly check-in ritual, interactive weekly kcal/macro explorer, and phase archive
- **34 micronutrients & AI coach export:** per-meal and weekly nutrient averages against EFSA references (with scheduled supplements), plus one-tap 14-day Markdown export for any AI coach
- **Self-hosted MCP server & Agent Sync (opt-in):** run `:mcp` via Docker or Gradle to expose Kateki's nutrition engine (`nutrition_core.db` FTS5, Open Food Facts, `PortionFit`, `AtwaterCheck`, `CoachSummary` with up to 28 diary days) over MCP Streamable HTTP (`POST /mcp`). External agents can inspect your context, plan tomorrow or the rest of today, fit exact grams, and queue/replace/delete meals via a conflict-checked Snapshot + Inbox sync — phone stays the sole Source of Truth ([`docs/mcp-sync.md`](docs/mcp-sync.md))
- **Android-first integrations:** Glance home screen widgets (4×2 and 1-row), launcher shortcuts, optional Health Connect sync (meals written with deferred mirroring for future pre-logged days; weight synced two-way, steps read locally), and opt-in Android 16 AppFunctions for on-device assistants such as Gemini
- **Offline & private:** WorkManager offline estimation queue, Android Keystore-encrypted API keys, full zip backup & restore (keys and device switches excluded), 6 languages, Washi & Sumi themes, zero Google Play Services

## Privacy

| What | Where it goes |
| --- | --- |
| Your diary, photos, usual meals, saved scanned products, phases, settings | Stored locally by default. Opt-in sharing is listed below. |
| Search-as-you-type results, weighed label shortcuts, and exact gram corrections | Local only; these paths never call an AI provider |
| Estimates and meal plans that need AI | Your chosen provider receives text/photo, dietary context, and relevant stored food details; see [How an estimate works](#how-an-estimate-works) |
| Optional 14-day coach export | Copied to the clipboard; only paste it where you intend to share it |
| Optional Agent Sync (MCP), if you turn it on | Syncs a photo-free, key-free snapshot and validated meal commands exclusively with your own self-hosted HTTPS server (Keystore-encrypted token) |
| Barcodes and packaged-product searches | Open Food Facts (cached locally for 30 days) |
| Logged meals, if you turn it on | Health Connect on the phone (written once the meal's day arrives, never read) |
| Steps, if you turn them on | Daily Health Connect totals for the last 28 completed days, kept in memory on the phone and excluded from MCP sync and backups |
| Weigh-ins, if you turn it on | Health Connect on the phone (written and read for the last 90 days) |
| Update checks (GitHub build only) | Manual or opt-in daily checks use GitHub’s public releases API. No diary, key, or tracking token |
| API keys | Encrypted with the Android Keystore, never in logs or backups |

There is no Kateki server, account, or telemetry. See [`PRIVACY_POLICY.md`](PRIVACY_POLICY.md).

## Install

Kateki requires **Android 14+**.

<p>
  <a href="https://github.com/antomanc/kateki/releases/latest"><img alt="Download APK from GitHub" src="https://img.shields.io/github/v/release/antomanc/kateki?label=Download%20APK&style=flat-square&color=1C1B18"></a>
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/antomanc/kateki"><img alt="Get it on Obtainium" src="https://img.shields.io/badge/Obtainium-auto--updates-A4452C?style=flat-square"></a>
</p>

- **Direct APK:** download `kateki-<version>.apk` from the [latest release](https://github.com/antomanc/kateki/releases/latest) (each release includes `SHA256SUMS`) or from [kateki.antomanc.com](https://kateki.antomanc.com/#install).
- **In-app updates (GitHub APKs from v1.5.0):** open **Settings → About & updates** to check manually or enable daily stable checks. Review release notes, skip a version, or download the verified APK. [How verification works](docs/releasing.md#update-channels).
- **Already using Obtainium?** Leave in-app checks off and [add Kateki to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/antomanc/kateki) in one tap, or paste `https://github.com/antomanc/kateki` into [Obtainium](https://github.com/ImranR98/Obtainium).

### Optional MCP server

With Docker Compose running, clone this repository and run `./mcp/start` from its root (Linux, macOS or WSL). This generates separate agent and phone credentials and starts the server on localhost. No Android SDK or AI key is required. [Connect your agent and phone](docs/mcp-sync.md#quick-start).

## Get started

Try it immediately without an API key: type **125 g tofu** into Today, tap a matching food from the local database, and tap its amount to edit it. You can also enter **4 oz tofu**. In Settings, choose kg or lb for weight, cm or ft/in for height, and g or oz for food independently.

For natural-language meals, plate photos, and AI meal planning, open **Settings → AI model** and configure a provider:

- **Cloud providers:** Gemini (including its free tier), OpenAI, Anthropic, or OpenRouter. New Gemini and OpenAI setups suggest `gemini-4-hydrogen` and `gpt-6-luna`; see [`docs/ai-models.md`](docs/ai-models.md) for model choices and optional fast/vision splits.
- **Self-hosted / local:** pick **Custom OpenAI-compatible** and point it at Ollama, llama.cpp, vLLM, or your own bridge.
- **Zero-token paths:** local database selections, weighed saved labels, usual meals, repeat, batch portions, gram edits, and the Macro Closer use **0 tokens**.

To build from source (JDK 21 + Android SDK):

```sh
git clone https://github.com/antomanc/kateki.git
cd kateki
./gradlew installDebug        # with a phone or emulator connected
```

## FAQ

<details>
<summary><b>Is it free?</b></summary>

Yes. Kateki is 100% free and open source under GPL-3.0. Local logging, barcodes, adaptive TDEE, diet phases, and gram edits cost nothing. Optional third-party AI providers bill your own key (typically ~$0.002/meal, or free on Gemini's free tier / local Ollama).
</details>

<details>
<summary><b>Can I use it without an AI key?</b></summary>

Yes for on-device food selection, exact weighed saved foods, barcode lookups, usual meals, repeat, batch portions, pre-logging, the Macro Closer, weight tracking, adaptive TDEE, and gram edits. Free-form descriptions, plate photos, label-photo OCR, and AI meal plans use your chosen AI provider (cloud or self-hosted).
</details>

<details>
<summary><b>How accurate is it?</b></summary>

Every grounded item uses real USDA/Open Food Facts values and deterministic Kotlin math (0 Atwater errors). A model can still misidentify a food, weight, or preparation — review the selected row and grams. See our [reproducible NutriBench &amp; Nutrition5k benchmarks](docs/estimation-pipeline.md) and [`eval/README.md`](eval/README.md).
</details>

<details>
<summary><b>How is it different from MacroFactor, MyFitnessPal, Cronometer, or Cal AI?</b></summary>

Kateki combines fast natural-language/photo logging with grounded food-table math and adaptive TDEE &amp; phase coaching — without accounts, subscriptions, ads, or cloud lock-in.
</details>

<details>
<summary><b>Does it work without Google Play Services?</b></summary>

Yes. Zero Google Play Services or proprietary binary blobs. Barcode scanning uses pure open-source ZXing on-device. Dictation uses whichever speech recognition service is configured in Android settings.
</details>

<details>
<summary><b>Does it sync with Health Connect?</b></summary>

Optionally. Kateki can write logged meals to Health Connect (holding future pre-logged meals locally until their day arrives) and sync weigh-ins both ways, so a smart scale connected to Health Connect feeds your weight trend automatically. A separate switch lets the model use daily step totals locally.
</details>

<details>
<summary><b>Is there an iOS or web version?</b></summary>

No, Kateki is native Android only (Kotlin &amp; Jetpack Compose).
</details>

<details>
<summary><b>What does the name mean?</b></summary>

糧記: *kate* (糧, nourishment) and *ki* (記, record). It is a sibling of [Ameki](https://github.com/antomanc/ameki) (weather) and [Tameki](https://github.com/antomanc/tameki) (expenses &amp; subscriptions).
</details>

## Contributing & feedback

If Kateki is useful to you, a [star on GitHub](https://github.com/antomanc/kateki) helps others find it. For bugs, [open an issue](https://github.com/antomanc/kateki/issues) with your app version and a fictional example instead of private diary data.

```sh
./scripts/verify.sh           # strings, ktlint + detekt, unit tests, Roborazzi screenshots, debug build
```

- [`SPEC.md`](SPEC.md): product and technical specification; [`DESIGN.md`](DESIGN.md): the *Sumi & Washi* visual system
- [`docs/estimation-pipeline.md`](docs/estimation-pipeline.md): two-call grounded estimation architecture, FTS5 ranking, and NutriBench/Nutrition5k eval results
- [`docs/adaptive-expenditure.md`](docs/adaptive-expenditure.md) explains the Kalman model, uncertainty and reproducible simulations.
- [`docs/mcp-sync.md`](docs/mcp-sync.md): self-hosted MCP Streamable HTTP server (`:mcp`), Docker + Tailscale setup, and Snapshot + Inbox sync protocol
- [`AGENTS.md`](AGENTS.md): contributor & coding-agent conventions; [`llms.txt`](llms.txt): compact summary for language models
- [`eval/README.md`](eval/README.md): measuring and improving the estimator

All screenshots in this README are Roborazzi goldens (`ReadmeScreenshotTest`), so they stay in sync with the UI; `uv run scripts/readme_images.py` rebuilds the banners.

## Sibling apps

Two other local-first, GPL-3.0 Android apps by the same author (no accounts, no ads):

- [Ameki](https://github.com/antomanc/ameki): weather on the home screen, with Material You widgets, hourly charts, and a ten-day forecast.
- [Tameki](https://github.com/antomanc/tameki): expenses and subscriptions, with what is left to spend this month and the costs worth cutting.

## License

GNU General Public License, version 3: see [LICENSE](LICENSE). [LICENSE-EXCEPTION.md](LICENSE-EXCEPTION.md) adds the permission needed to link Kateki with AndroidX and Kotlin libraries.
