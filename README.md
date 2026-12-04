# Kateki: AI calorie counter and macro tracker for Android

糧記, from *kate* (nourishment) and *ki* (record). Kateki is an open-source, local-first nutrition notebook for Android. You log a meal in about three seconds by typing, speaking, photographing the plate or scanning a barcode. An AI model running on your own API key splits the meal into foods and portions. The calories and macros come from food tables (USDA FoodData Central, curated plant-based staples with Italian names, Open Food Facts) and are computed on the phone, and every gram stays editable.

No account, no subscription, no ads, no analytics. The diary stays on your device.

<p>
  <img src="app/src/test/screenshots/day_360_washi.png" width="200" alt="Day screen: kcal left, ink progress bar, macros and the meal list">
  <img src="app/src/test/screenshots/meal_sheet_ruler_360_washi.png" width="200" alt="Meal detail with the gram ruler on one ingredient">
  <img src="app/src/test/screenshots/day_360_sumi.png" width="200" alt="Day screen in the dark Sumi theme">
</p>
<p>
  <img src="app/src/test/screenshots/widget_4x2_washi.png" width="300" alt="Home screen widget: kcal left, ink bar, macros and quick-log buttons">
</p>

## Features

- **Log in seconds.** Type or dictate a phrase ("pasta al pesto, 80 g"), photograph the plate, scan a barcode, or tap one of your usual meals. Launcher shortcuts and a home screen widget open straight into typing, dictation or the camera.
- **Estimates grounded in data.** A bounded two-turn agent names the foods and portions; each item is matched to a database row or an Open Food Facts product, totals are computed in Kotlin and checked against the Atwater factors, so the numbers on screen always add up.
- **Editable to the gram.** Every ingredient shows its grams, raw or cooked state and source. Drag the gram ruler, swipe away the oil, or correct in words ("it was chicken breast, not thigh").
- **Quick answers instead of wrong guesses.** When an item is ambiguous the meal shows a one-tap question ("soy or oat drink?") with both answers precomputed, at no token cost.
- **Learns your portions** from your corrections, and your usual meals from what you save.
- **Batch cooking.** Split a pot or a tray into equal servings or by weight; your portion is saved for the next days. Repeat any meal today with one tap.
- **Works offline.** The food database is on the phone (SQLite with full-text search); meals logged without a network wait in a queue and are estimated when it comes back.
- **Diet profiles:** omnivore, vegetarian, vegan, pescatarian, plus a line of notes ("unsweetened soy milk, EVO oil") that steers every estimate.
- **Bring your own AI:** Anthropic Claude, Google Gemini, OpenAI, OpenRouter or any OpenAI-compatible endpoint, self-hosted ones included. Keys are encrypted with the Android Keystore.
- **Health Connect** (optional, write-only) and **backup** of the whole notebook to one zip, restorable on another phone. API keys are never in it.
- **Made for phones and foldables:** a 360 dp cover-screen layout and a two-pane layout on the inner screen, light (Washi) and dark (Sumi) themes, English and Italian.

## Privacy

What leaves the phone: the meal text or photo, sent to the AI provider you configured with your key, and barcode or product searches, sent to Open Food Facts. With Health Connect on, meals are written to Health Connect on the device; Kateki never reads it. There is no Kateki server, account or telemetry.

## Status and install

Pre-alpha, with no release yet: build it from source. Kateki needs Android 14 or newer.

```sh
git clone https://github.com/antomanc/kateki.git
cd kateki
./gradlew installDebug           # with a device or emulator connected (JDK 17+, Android SDK 37)
```

Open Settings, pick a provider, paste your key, and log a meal.

## FAQ

**Is it free?** Yes, and open source under the GPL-3.0. The AI calls are billed by your provider to your key.

**Does it work without an AI key?** Barcode scans, usual meals, repeat and manual edits work without one. Estimating a typed, spoken or photographed meal needs a provider.

**How accurate are the estimates?** The repository includes an evaluation harness that runs the same estimator on weighed meals and public datasets (NutriBench, Nutrition5k) and reports calorie error, grounding rate, cost and latency. See [`eval/README.md`](eval/README.md).

**Is there an iOS or web version?** No, Android only.

**How does it compare to MyFitnessPal, Cronometer, MacroFactor or Cal AI?** Kateki is a smaller, open-source alternative focused on fast logging with grounded numbers: no account, no subscription, your own AI key, and data that stays on the device. It does not have a social feed, a recipe library or (yet) an adaptive TDEE.

## Development

```sh
./scripts/verify.sh              # ktlint + detekt, unit tests, screenshot tests, debug build
```

To measure the estimator against meals you weighed or public datasets:

```sh
uv run scripts/eval_import.py nutribench          # or nutrition5k, or kateki <backup.zip>
ANTHROPIC_API_KEY=… ./gradlew :eval:run --args="--provider=anthropic --model=claude-opus-5-5 --golden=eval/sets/nutribench/nutribench.json"
```

- Product and technical spec: [`SPEC.md`](SPEC.md); visual system: [`DESIGN.md`](DESIGN.md)
- Rules for contributors and coding agents: [`AGENTS.md`](AGENTS.md); a summary for language models: [`llms.txt`](llms.txt)
- Estimator evaluation: [`eval/README.md`](eval/README.md)

Kateki is a sibling of [Ameki](https://github.com/antomanc/ameki) and [Tameki](https://github.com/antomanc/tameki).

## License

GNU General Public License, version 3. See [LICENSE](LICENSE).
[LICENSE-EXCEPTION.md](LICENSE-EXCEPTION.md) adds the permission needed to link Kateki with Google
Play services, ML Kit and AndroidX.
