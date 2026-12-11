# Privacy Policy — Kateki

Kateki is a local-first, open-source (GPL-3.0) Android application. It has no user accounts, no developer-run backend servers, no analytics, no crash-reporting SDKs, and no advertising or tracking libraries.

## Data stored on your device

All meal logs, ingredients, meal photos, body-weight entries, nutrition phases, check-ins, supplements, and settings are stored locally on your device in Kateki's private storage (SQLite, DataStore, and private app files). API keys are encrypted using Android Keystore.

## Optional network requests you trigger

Kateki makes network requests only when you choose to use a feature that requires one:

- **AI meal estimation & meal planning (BYOK):** When you configure an AI provider and submit a meal or planning request, your meal text, optional meal photo, dietary preference/notes, and relevant food candidates are sent directly from your device to the provider you chose (Google Gemini, Anthropic Claude, OpenAI, OpenRouter, or your own OpenAI-compatible/local server). Kateki never proxies or logs these requests. Refer to your chosen provider's privacy policy for how they handle API traffic.
- **Barcode lookup (Open Food Facts):** When you scan a barcode, Kateki queries the public [Open Food Facts](https://world.openfoodfacts.org/) API with the barcode number to retrieve nutrition facts and caches the result locally.

## Optional Android Health Connect integration

Health Connect sync is disabled by default. If you enable it in Settings:

- **Meals:** Kateki writes logged meals to Health Connect as `NutritionRecord` entries (and removes them if you delete a meal).
- **Body weight:** Kateki writes your weigh-ins to Health Connect and reads body-weight records from the last 90 days to update your weight trend.

Kateki reads no other Health Connect data types and never sends Health Connect data to any third party.

## Backups & deletion

Exported JSON backups exclude API keys and system integration switches. You can delete all data at any time by clearing the app's storage or uninstalling Kateki.

## Contact

Questions or privacy reports can be opened at https://github.com/antomanc/kateki/issues.
