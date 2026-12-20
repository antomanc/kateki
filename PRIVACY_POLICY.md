# Privacy Policy — Kateki

Kateki is a local-first, open-source (GPL-3.0) Android application. It has no user accounts, no developer-run backend servers, no analytics, no crash-reporting SDKs, and no advertising or tracking libraries.

## Data stored on your device

All meal logs, ingredients, meal photos, body-weight entries, nutrition phases, check-ins, supplements, and settings are stored locally on your device in Kateki's private storage (SQLite, DataStore, and private app files). API keys are encrypted using Android Keystore.

## Optional network requests

These requests go to external services, which can see ordinary connection details such as IP addresses. Their own policies apply:

- **AI meal estimation & meal planning (BYOK):** When you configure an AI provider and submit a meal or planning request, your meal text, optional meal photo, dietary preference/notes, and relevant food candidates are sent directly from your device to the provider you chose (Google Gemini, Anthropic Claude, OpenAI, OpenRouter, or your own OpenAI-compatible/local server). Kateki never proxies or logs these requests. Refer to your chosen provider's privacy policy for how they handle API traffic.
- **Food and barcode lookup:** Kateki can send product search terms or a barcode to [Open Food Facts](https://world.openfoodfacts.org/) and cache the result locally. Scanning a nutrition label with AI uses your configured provider.
- **GitHub release builds:** Optional stable update checks contact GitHub’s public API. Automatic checks are off by default. Switch them off at any time under **Settings → About & updates**. Manual checks do not enable periodic checks. Downloading an APK contacts GitHub and its release asset host only when requested. No diary content, AI credentials, installation ID or analytics are sent. Update preferences and metadata are local to this installation.
- **Project links:** Opening release notes or the optional star link hands the URL to another app. Kateki cannot see your GitHub account or whether you gave a star.
- **Coach export:** Copying a report puts the selected summary on the Android clipboard, not on a server. Review it before sharing.
- **Self-hosted Agent Sync (MCP, optional):** Disabled by default. If you enable **Settings → Agent sync (MCP)** and configure your own HTTPS server and Keystore-encrypted sync token, Kateki uploads a structured nutrition snapshot (meals, presets, scanned products, plan, diary completeness choices, phases, check-ins, weight log, dietary preferences, user-defined aliases, saved custom labels and optional pantry records — never photos, raw prompts, AI API keys, or system integration switches) to your server and pulls validated meal, weight, day type and memory commands back to your phone. The server keeps the snapshot, command history and receipts on your own storage. Undo can use meal history for 30 days. Optional diagnostic events stay in server memory for up to an hour. Personal backups include explicit agent memory and saved products after sync. No developer-run server is involved.

## Optional Android Health Connect integration

Health Connect sync is disabled by default. If you enable it in Settings:

- **Meals:** Kateki writes logged meals to Health Connect as `NutritionRecord` entries (and removes them if you delete a meal).
- **Body weight:** Kateki writes your weigh-ins to Health Connect and reads body-weight records from the last 90 days to update your weight trend.
- **Steps:** With separate read permission, Kateki retrieves daily totals for the previous 28 completed days while the app is in the foreground. It uses them in memory to adjust estimated expenditure. Step counts are excluded from backups, AI requests and Agent Sync.

Imported weigh-ins become part of your local weight log. They can appear in backups, coach exports and optional Agent Sync. Derived expenditure values may reflect walking activity, including values saved in check-in history. Connected assistants may send tool results to their providers. Choose a server and assistant you trust.

## Backups & deletion

Exported diary backups exclude API keys and system integration switches. You can delete all data at any time by clearing the app's storage or uninstalling Kateki.

## Contact

Questions or privacy reports can be opened at https://github.com/antomanc/kateki/issues.
