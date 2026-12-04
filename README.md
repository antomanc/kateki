# Kateki

糧記 — *kate* (nourishment) + *ki* (record). A calm, on-device Android nutrition notebook: log a meal in under three seconds by text, voice, photo or barcode, with calorie estimates grounded in verified food tables (CREA, USDA, Open Food Facts) instead of LLM guesswork.

Sibling of [Ameki](https://github.com/antomanc/ameki) and [Tameki](https://github.com/antomanc/tameki). Local-first, bring your own AI key, no account, no paywall.

**Status:** pre-alpha. Milestones 0, 1 and 2 are built: the day screen (360dp and the 720dp two-pane layout), the meal sheet with the gram ruler, and settings, in Washi (light) and Sumi (dark), Italian and English; meals, usuals, learned portions and settings persist on the device (Room, DataStore); a local FTS5 nutrition database (USDA FoodData Central plus curated plant-based staples, with Italian names) is searchable offline. Meals are estimated by a two-turn agent on your own key (Anthropic, Gemini, OpenAI, OpenRouter or any OpenAI-compatible endpoint) that grounds every item in that database or Open Food Facts; you can dictate with the system speech recognizer, scan a barcode, photograph a meal, and mirror meals to Health Connect (see `SPEC.md` §7).

```sh
./scripts/verify.sh              # lint, unit tests, screenshot tests, debug build
./gradlew installDebug           # on a connected device or emulator (API 34+)
```

To measure the estimator against meals you weighed, copy `eval/golden_meals.example.json` to `eval/golden_meals.json`, fill it with your own meals, and run:

```sh
ANTHROPIC_API_KEY=… ./gradlew :eval:run --args="--provider=anthropic --model=claude-opus-5-5"
```

Add `--price-in=… --price-out=…` (USD per million tokens) for a cost per meal. The report lands in `eval/build/eval-report.json`; `--args=--help` lists the flags.

- Product and technical spec: [`SPEC.md`](SPEC.md)
- Rules for contributors and coding agents: [`AGENTS.md`](AGENTS.md)

## License

GNU General Public License, version 3. See [LICENSE](LICENSE).
[LICENSE-EXCEPTION.md](LICENSE-EXCEPTION.md) adds the permission needed to link Kateki with Google
Play services, ML Kit and AndroidX.
