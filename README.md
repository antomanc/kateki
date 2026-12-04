# Kateki

糧記 — *kate* (nourishment) + *ki* (record). A calm, on-device Android nutrition notebook: log a meal in under three seconds by text, voice, photo or barcode, with calorie estimates grounded in verified food tables (CREA, USDA, Open Food Facts) instead of LLM guesswork.

Sibling of [Ameki](https://github.com/antomanc/ameki) and [Tameki](https://github.com/antomanc/tameki). Local-first, bring your own AI key, no account, no paywall.

**Status:** pre-alpha. Milestone 0 is built: the day screen (360dp and the 720dp two-pane layout), the meal sheet with the gram ruler, and settings, in Washi (light) and Sumi (dark), Italian and English, driven by a fake estimation engine and in-memory data. Real AI, storage and Health Connect come in later milestones (see `SPEC.md` §7).

```sh
./scripts/verify.sh              # lint, unit tests, screenshot tests, debug build
./gradlew installDebug           # on a connected device or emulator (API 34+)
```

- Product and technical spec: [`SPEC.md`](SPEC.md)
- Rules for contributors and coding agents: [`AGENTS.md`](AGENTS.md)

## License

GNU General Public License, version 3. See [LICENSE](LICENSE).
[LICENSE-EXCEPTION.md](LICENSE-EXCEPTION.md) adds the permission needed to link Kateki with Google
Play services, ML Kit and AndroidX.
