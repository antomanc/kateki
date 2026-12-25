# Kateki MCP Server & Self-Hosted Agent Sync

Kateki stays **local-first, offline-capable, and zero-account**. On top of that, power users can optionally run a self-hosted **Kateki MCP server** (`:mcp` module) on their own machine (e.g. a home server over Tailscale) so external personal AI agents (Claude Code, voice/chat assistants, custom coaching agents) can read Kateki's full nutrition context, search grounded food tables, fit portions deterministically, and queue diary updates back to the phone.

> This guide tracks `main`. Use matching builds of the server and Android app for meal batches, label nutrients, shared memory and activity. Check `phoneCapabilities` in `get_context` before using new features on an existing installation.

## Example conversation

> “Check my remaining calories and protein for tomorrow. Leave my planned dinner alone. Fit a lunch with 150 g tofu, rice and olive oil. Show me the gram amounts before saving.”

1. The assistant starts with `get_context`, then reads `get_day` for tomorrow and `get_coach_context` when needed. The latter reports the server’s adaptive expenditure estimate, diary coverage and phase.
2. It looks up foods with `search_foods`, pins the tofu and uses `fit_portions` to adjust the rice and oil.
3. After your requested approval, an assistant with write access can call `queue_meal`. The phone validates the command when it syncs. Ask the assistant to check `get_sync_status` for an applied receipt.

Approval in this example is an instruction to the assistant. The protocol allows a write-enabled client to submit changes directly. For advice alone, configure `KATEKI_MCP_READONLY_TOKEN` and give that token to the assistant. A read-only client can still access sensitive diary data.

## Expenditure in coach context

The `metabolism` object includes `estimator` (currently `ekf`), `validIntakeDays`, `weighInCount` and `confidence`. With sufficient data it also includes `estimatedTdeeKcal`, `densityKcalPerKg` and `modelSdKcal`. If updates pause, `heldTdeeKcal` may be present instead. Treat it as historical. The standard deviation describes the model before phase adjustment and excludes systematic logging error.

Meal estimates waiting for confirmation appear as `PENDING` in snapshot V1. Their proposed ingredients, title and clarification stay on the phone. Confirm the estimate in Kateki to include it in synced nutrition totals.

Diary review choices and profile body fat sync with the plan. The server runs the [same filter](adaptive-expenditure.md) over up to 84 days with 28-day coverage checks, independently of the 1–28 days requested for display. Health Connect step counts stay on the phone, so its estimate may differ even at the same sync time. Check-in history can include prior local estimates.

## Quick start

Install Git and a current Docker with Compose v2 or newer. Start Docker, then run these commands on Linux, macOS or Windows with WSL and Docker integration.

```sh
git clone --depth 1 https://github.com/antomanc/kateki.git
cd kateki
./mcp/start
```

The first build downloads Java and Gradle inside Docker and can take several minutes. The command waits for a healthy server, prints its local endpoint and leaves it running. It creates private, random tokens in `mcp/.env` only if that file is missing. Open it locally in an editor. Keep the two values separate and out of chat, URLs and logs.

1. **Agent on this computer** — Choose Streamable HTTP, enter `http://127.0.0.1:8787/mcp` and use the value of `KATEKI_MCP_TOKEN` as the bearer token. For a client with custom headers, set `Authorization` to `Bearer <token>`. Try asking it to search for “cocomero”. Food search works before phone pairing.
2. **Phone or remote agent** — Use a private HTTPS reverse proxy. With both devices on your Tailscale network, run `tailscale serve --bg --https=8461 http://127.0.0.1:8787` on the server. Use the HTTPS URL it prints. A remote agent needs the same URL with `/mcp` appended.
3. **Kateki on Android** — In Settings → Agent Sync (MCP), enter the HTTPS base URL including the port, without `/mcp` or `/sync`. Enter the value of `KATEKI_SYNC_TOKEN`, enable sync and check that the first sync succeeds. The phone remains the source of truth.

### Manage the server

Run from the repository root. Updating the Android APK leaves your server unchanged.

```sh
docker compose -f mcp/docker-compose.yml ps
docker compose -f mcp/docker-compose.yml logs --tail 50
docker compose -f mcp/docker-compose.yml stop
./mcp/start                     # start again with existing credentials and data
git pull --ff-only && ./mcp/start  # update code and food catalog together
```

The host port binds to loopback. If 8787 is busy, add `KATEKI_HOST_PORT=8790` to `mcp/.env` after the first run, rerun `./mcp/start` and adjust the local URL and proxy target. Check `http://127.0.0.1:8787/health` on the chosen port. For HTTP 401, check which token you copied. Browser clients may also need `KATEKI_ALLOWED_ORIGINS` in [the configuration](../mcp/.env.example).

Keep the same Compose project and its named volume mounted at `/state`. Back up that volume while stopped and keep a separate secure copy of `mcp/.env`. Removing volumes with `down -v` deletes server state. For a custom deployment, rebuild [the Docker image](../mcp/Dockerfile) from the repository root and keep your existing credentials and state mount.

## Design Principles

- **Phone is the sole Source of Truth.** No multi-master bidirectional Room sync, no CRDTs, no conflict-prone background database merges. If the server is offline or removed, the Android app continues unchanged.
- **Snapshot + Durable Inbox (asymmetric sync).** The phone uploads a clean, versioned snapshot (`SyncSnapshotV1`, without photos, API keys, or private system switches) and pulls immutable, validated commands from a server inbox.
- **Atomic snapshot + receipts.** `PUT /sync/snapshot` carries both the latest snapshot and the receipts for applied/rejected/conflicted inbox commands in one transaction, eliminating ghost meals and double-counting.
- **Zero LLM arithmetic, real grounding.** The `:mcp` server runs on pure JVM modules (`:core:model`, `:core:nutrition`, `:core:sync`) using the exact same `nutrition_core.db` FTS5 diet-aware search, Open Food Facts client, `WeightConversion`, `PortionFit`, `AtwaterCheck`, `MetabolicEngine`, `Guardrails`, and `NutritionCalculator` as the Android app.
- **Simulation isolation.** Booting `:mcp` from an exported `kateki-backup.zip` / `kateki-backup.json` (`--backup=...`) runs in an explicit simulation namespace so experimental commands never leak into a live phone's inbox.
- **HTTPS + separated credentials.** Android requires HTTPS for non-local hosts (e.g. `tailscale serve` terminating TLS in front of Ktor bound to `127.0.0.1`). Sync (`/sync/*`) and MCP (`/mcp`) use separate Bearer tokens so an AI agent cannot forge snapshots or acknowledge its own commands.

## Architecture Overview

```
External AI Agent (Claude Code / voice / chat)
        │  MCP Streamable HTTP (POST /mcp, Bearer KATEKI_MCP_TOKEN)
        ▼
┌────────────────────────────────────────────────────────┐
│  Kateki MCP Server (:mcp, Ktor CIO on 127.0.0.1:8787)  │
│  ├─ :core:nutrition (nutrition_core.db FTS5 + OFF)     │
│  ├─ :core:model (PortionFit, AtwaterCheck, Coach)      │
│  ├─ :core:sync (SyncSnapshotV1, Commands, Overlay)     │
│  └─ SQLite state DB (snapshot + durable inbox/receipts)│
└────────────────────────────────────────────────────────┘
        ▲  HTTPS via Tailscale / reverse proxy
        │  PUT /sync/snapshot (snapshot + receipts)
        │  GET /sync/inbox    (pending commands)
        │  Bearer KATEKI_SYNC_TOKEN
┌────────────────────────────────────────────────────────┐
│  Kateki Android App (:app + :core:data)                │
│  ├─ Opt-in Remote Sync in Settings (off by default)    │
│  ├─ Keystore-encrypted sync token (never in backups)   │
│  └─ Room DB (kateki.db v9 + sync_receipts table)       │
└────────────────────────────────────────────────────────┘
```

## Sync Protocol (`:core:sync`)

### Snapshot & Monotonic Versioning

`SyncSnapshotV1` carries:
- `schemaVersion = 1`
- `deviceId` (opaque random UUID generated on device, never in backups)
- `syncEpoch` (UUID bumped on backup restore or re-pairing; invalidates stale inbox commands)
- `snapshotRevision` (strictly increasing `Long` within an epoch; server rejects stale revisions with `409 Conflict`)
- `capturedAt` (ISO-8601 instant) and `zoneId` (device timezone used for `+7` pre-logging window and day calculations)
- Clean domain snapshot: `settings` (diet preferences, plan settings, supplements — never AI keys/baseUrl or Health Connect/AppFunctions switches), `meals` (each with opaque string `id` and canonical SHA-256 `fingerprint`, without local photo URIs or raw user prompts), `presets`, `foodMemory`, `weightLogs`, `planBudgets`, `dayKinds`, `phases`, `checkInLogs`.
- `receipts`: all newly recorded command receipts (`commandId`, `status`: `APPLIED | REJECTED | CONFLICT`, `resolvedMealId?`, `message?`, `processedAt`).

### Commands & Optimistic Concurrency

Every write command has a server-assigned `commandId` (UUID), an optional caller-supplied `idempotencyKey` (prevents duplicate queueing on client retries/timeouts), `syncEpoch`, and `createdAt`:

1. `QueueMeal`: logs a `READY` meal on `date` (`<= today + 7` in phone's timezone) with resolved `items` (preserving exact per-100g values, source provenance, weight state, and verified micronutrients) and optional `groupId`.
2. `ReplaceMeal`: atomically replaces a target meal — either a pending `commandId` still in the inbox, or a synced `mealId` guarded by `expectedDate` and `expectedFingerprint`. On mismatch, the phone records a terminal `CONFLICT` receipt without mutating the diary. Only `READY` meals can be replaced.
3. `DeleteMeal`: deletes a pending `commandId` or a synced `mealId` guarded by `expectedDate` and `expectedFingerprint` (`CONFLICT` on mismatch). Only `READY` meals can be deleted.
4. `SetDayKind`: sets `date` to `TRAINING` or `REST`.
5. `QueueWeight`: logs a weigh-in for `date` with explicit `measuredAt` epoch milliseconds (preserving chronological ordering with Health Connect `WeightSync`).

6. `MealBatch` applies a group in one Room transaction. The server requires `meal_batch_v1` in the phone snapshot. A stale target rejects the entire group. Never emulate this with delete followed by queue.
7. `Memory` updates one explicit alias, preference or pantry item after checking its previous value. Requires `agent_memory_v1`.

Keep the same key and arguments when retrying a timed-out request. The server compares the tool name and recursively sorted JSON arguments within the active pairing. A different request with the same key returns `IDEMPOTENCY_CONFLICT`. Read the receipt before choosing a new key. Keys from older builds without an intent digest are conservatively rejected.

The foreground app waits on authenticated `GET /sync/signal` and fetches the inbox on a change. The signal carries no diary data. Closing the app ends the wait. Periodic WorkManager sync and manual sync remain available. On a server without this route, sync runs on resume and through those fallback paths.

### Virtual Overlay on Reads

When an agent queues a meal and immediately asks *"what macros are left for dinner?"* before the phone has pulled the inbox, the server applies unacknowledged pending commands on top of the latest `SyncSnapshotV1` using the shared pure `SyncOverlay.apply(...)` function and recomputes totals via `NutritionCalculator`. Overlaid meals are tagged `pendingSync: true` so the agent knows what is confirmed on-device vs awaiting phone sync.

## MCP Tools (`POST /mcp`, Streamable HTTP)

| Tool | Kind | Description |
| --- | --- | --- |
| `get_context` | Read | Start here for local time, targets, phase, preferences, conflicts, available tools and phone capabilities. Pass `include_coach: true` (and optional `coach_days`, `include_markdown`) for adaptive TDEE, EWMA weight, guardrails, watch nutrients and recent daily logs. |
| `get_day` | Read | Targets (including training/rest split), logged & overlaid meals (with `mealId`, `fingerprint`, `pendingSync`), and remaining kcal/macros for a date (`YYYY-MM-DD`, up to `today + 7`). |
| `get_report` | Read | Summarize up to 366 finished days. Set `compare` for the preceding period. |
| `solve_alternatives` | Preview | Deterministic portion solver with realistic default portion bounds (explicit bounds override; clamped items are flagged). Pass `original` to compare ingredient substitutions, or omit `original` to fit additions against remaining day budgets (up to 28 days). No writes. |
| `get_shopping_list` | Read | Aggregate upcoming diary meals by food and weight state. Deduct explicitly recorded, unexpired quantities. |
| `get_pantry_and_presets` | Read | Usual portions, presets, scanned products and saved custom foods. Explicit records are under `memory`. Derived suggestions are separate under `observedHabits`. |
| `search_foods` | Grounding | Search local foods, presets and saved products by name or barcode. Pass `query` or up to 12 `queries` at once. |
| `lookup_off` | Grounding | Open Food Facts lookup by barcode or search query. |
| `fit_portions` | Preview | Deterministic portion solver (`PortionFit`) that adjusts unpinned grams to hit target kcal/macros, returning original vs fitted grams and tolerance hit count. No writes. |
| `get_sync_status` | Read | Reports snapshot freshness (`capturedAt`, `simulationMode`), pending inbox count, and command receipt status (`QUEUED`, `DELIVERED`, `APPLIED`, `REJECTED`, `CONFLICT`, `CANCELLED`, `resolvedMealId`). |
| `optimize_day` | Write (previewable) | Jointly adjust portions across a day's planned (or all) READY meals to meet kcal range, minimum/target protein, macro caps, and fiber bounds with minimal portion changes and realistic default bounds. `preview: true` returns per-meal diffs and before/after day totals; omitting `preview` applies atomically (reversible with `undo`). |
| `adjust_meal` | Write (previewable) | Change quantities by index (`set_grams`) or fit a single READY meal to meal/day kcal, protein, macro, and fiber targets/constraints with optional pins and realistic default bounds. Returns diff, clamped flags, and projected totals. |
| `edit_meal` | Write (previewable) | Simulate or submit one or more meal additions, edits, or deletions atomically. |
| `queue_meal` | Write (previewable) | Validates and queues a meal (today or pre-logged up to `+7` days). Grounded refs (`db:`, `preset:`, `mem:`, `off:`) resolve server-side with micronutrients and `WeightConversion`; `AI_ESTIMATE` items pass `AtwaterCheck` and never carry micronutrients. |
| `add_meal_items` | Write (previewable) | Append one or more `items` to a READY meal using `meal_id` or pending `command_id` and `expected_fingerprint` from `get_day`. Accepts `preview` and `idempotency_key`. Keeps the date, time, title and group. |
| `delete_or_replace_meal` | Write (previewable) | Deletes or replaces a pending inbox command (`command_id`) or a synced `READY` meal (`meal_id` + `expected_date` + `expected_fingerprint`). |
| `manage_memory` | Write (previewable) | Save or forget a named alias, preference or pantry item. |
| `undo` | Write (previewable) | Reverse a confirmed meal operation or batch within 30 days when the resulting meals are unchanged. |
| `set_day_kind` | Write (previewable) | Sets a date to `TRAINING` or `REST`. |
| `queue_weight` | Write (previewable) | Queues a weigh-in with explicit `measured_at` timestamp. |

> Backward-compatible aliases `plan_days`, `find_substitutions`, and `get_coach_context` remain accepted by the server dispatcher even though `tools/list` exposes the streamlined surface above. Every tool description is prefixed with `[READ]`, `[PREVIEW — no writes]`, or `[WRITE — supports preview=true]`.

### Editing and simulation

Read `get_day` for the current IDs and fingerprints. The `hours` array groups indices into the chronological `meals` list. Two meals in the same hour keep separate identities. Use the indices of the specific meal’s `items` array for ingredient edits.

```json
{
  "preview": true,
  "idempotency_key": "breakfast-2026-12-20-1",
  "changes": [{
    "operation": "edit",
    "meal_id": "5001",
    "expected_fingerprint": "copy from get_day",
    "set_grams": {"0": 80},
    "remove_indices": [1],
    "items": [{"ref": "db:usda_167765", "grams": 100}]
  }]
}
```

Indices refer to the original rows. Appends happen last, followed by optional `reorder` (a permutation of `0..N-1` over the post-edit items). Supply `time`, `date` or `title` to change them. Use `operation: "add"` with date, time, title and items for a new meal. A delete needs an ID and current fingerprint. Check the projected day totals, then omit `preview` to submit. All write tools accept previews with a write-enabled token. Pending server edits can return `APPLIED_IN_INBOX`. Check the underlying pending command for phone acceptance. On conflict, refresh the diary and reassess the request.

Use `undo` with `command_id` for one confirmed meal operation, or `last_ten_minutes: true` for a recent group. This spans all clients sharing the token. Check the scope before submitting. Overlapping edits, unsupported actions and missing receipts can prevent a group undo. Restoring deleted foods creates a new meal ID without a photo. History is scoped to the current pairing. In Settings, expand Activity under Agent sync to review the last 20 commands. For a conflicting meal edit, compare the phone entry with the agent proposal. The phone keeps its version. Ask the assistant to read the latest fingerprint and preview a corrected edit before trying again.

### Nutrients and plans

Request `{"nutrient_catalog":true}` from `get_context` to discover units. For day totals, request `{"nutrients":["fiber","iron"]}`, `["all"]` for full coverage or `[]` to omit the breakdown. Fiber is the default. Each amount includes only known rows. Check `knownItems`, `totalItems`, `complete` and `energyCoverage` (0–1) before interpreting a partial sum. Unknown amounts are null. Search hits carry per-100 g values. A report excludes incomplete days using Kateki’s intake review rules and requires three complete days. Its food totals exclude supplements. Paired weight and energy correlations describe observations only.

For `plan_days` and `find_substitutions`, omit `alternatives` to reuse recent catalog meals or individual ingredients. Suggestions use local catalog references and skip meals with unresolved ingredients. To specify candidates for `plan_days`, start with candidates from `search_foods`, check dietary notes and pass the alternatives as ingredient lists.

```json
{
  "days": 2,
  "reserve_kcal": 300,
  "target_kcal": 60,
  "alternatives": [[{"ref":"db:usda_167765","grams":150,"min_grams":100,"max_grams":250,"step_grams":25}]]
}
```

Each day is evaluated independently against existing entries. The solver searches a bounded set of portions. Inspect `unmet` and `withinTolerance` before using a result. A miss does not prove that no solution exists. Use `edit_meal` to schedule selected portions through day +7. Shopping lists draw from logged plans. Pass `date` and `days` to `get_shopping_list` to select an upcoming window, defaulting to the rest of today. For example, `manage_memory` with `{"section":"pantry","name":"Rice","value":"foodKey from get_day","grams":500,"package_grams":250,"expires":"2027-01-15"}` records stock. Only explicit updates change stock. Aliases use a search term as their value and can supply default grams. A typed weight takes precedence.

### Short agent workflows

- For a quick check, call `get_day` with `{"summary_only":true}` (or add `"include_meals":false` for a minimal budget-only check). This omits fingerprints, `hours`, and ingredients. `eaten` includes ready meals through the phone's local time, `planned` includes later meals. Timing is inferred from the diary time, so it cannot confirm that someone actually ate a meal. Per-meal `timing` is separate from processing `status` and `pendingSync`. The top-level `pendingSync` totals overlap the two time groups. Never add them again.
- Use `remaining` for the budget left now and `remainingAfterPlanned` for the budget after all logged meals. Older clients should migrate from `consumed` to `eaten`. In full responses `consumed` now excludes later meals today. For future dates it retains the pre-log total and `consumedIncludesPlanned` is true. Coach history excludes later meals today too.
- To edit, use the full `get_day` response. Copy the fingerprint and either `mealId` or pending `commandId`. For example, call `adjust_meal` with the following arguments, replacing the example identifiers.

```json
{
  "meal_id": "5001",
  "expected_fingerprint": "sha256:…",
  "target_day_kcal": 2000,
  "pinned_indices": [1],
  "idempotency_key": "dinner-edit-1"
}
```

The solver changes only that meal, counting all other ready meals including plans. Use `target_kcal` instead for a meal target, or `"set_grams":{"0":125}` without pins to set one or more exact quantities. Indices start at zero and distinguish duplicate foods. Use `add_meal_items` to append or `edit_meal` to change several ingredients. With `preview:true` nothing is queued. A stale fingerprint or infeasible fit fails without writing. Each new edit needs a fresh idempotency key. A retry reuses the original command. Check `get_sync_status` for final phone acceptance. If a pending meal was edited in place, `pendingCommandId` identifies the entry to edit next.

### Food search and attribution

`search_foods` accepts `{"queries":["tofu","biscotti secchi"],"limit":3}`. Batch results follow input order, including duplicates. Catalog hits retain `nameEn` and the stable database ref. A machine-translated Italian label sets `nameTranslated: true`. A synonym that explains a match appears as `matchedAlias`. Use the full name and weight state when checking a result. Deploy the server and its version 4 nutrition asset together. The default limit per query is 3 for batches and 8 for single queries. `confidence` measures name token coverage or an exact barcode match, never nutritional accuracy. Check low matches before logging. With `off_fallback:true`, up to three distinct weak queries go to Open Food Facts in parallel with a 2.5-second timeout. The default keeps queries local. A missing match or a timeout leaves local results available.

To reuse user-supplied macros, pass an item like this to `queue_meal` or a replacement.

```json
{
  "ref": "ai", "name": "Soy granules", "grams": 50,
  "kcal_per_100g": 340, "protein_per_100g": 50, "carbs_per_100g": 26, "fat_per_100g": 4,
  "source": {"type": "label", "barcode": "1234567890123", "note": "Dry weight"},
  "save_to_pantry": true
}
```

`source.type` may be `label`, `web`, `off` or `estimate`. Optional fields are `barcode`, `note` and `url`. This attribution appears as `provenance` in detailed reads. The server never fetches the URL. Saving adds a reusable `custom:` ref to search and `get_pantry_and_presets.customFoods`, and subsequent logs matching the same barcode or name+macros automatically reuse that `custom:` ref without creating duplicates. On a phone advertising `label_nutrients_v1`, any `source.type=label` item (with or without `label_nutrients_per_100g`) records `USER_LABEL`; never infer micronutrient numbers. Unverified AI macros remain `AI_ESTIMATE`. Search hits, `lookup_off`, and `get_pantry_and_presets` omit `nutrientsPer100g` by default (pass `nutrients: ["fiber"]` or `["all"]` to include them). `get_sync_status` defaults to `recent_limit: 5` (pass `0..20`). Android backup v10 includes explicit memory and saved custom products received at sync. Unsaved attribution remains on the server. Keep server and phone current before recording transcriptions.

## Running the Server

### Environment Variables

| Variable | Required | Description |
| --- | --- | --- |
| `KATEKI_MCP_TOKEN` | Yes (or read-only token) | Bearer token for MCP clients with full read + write access on `/mcp`. |
| `KATEKI_MCP_READONLY_TOKEN` | No | Optional Bearer token for read-only MCP clients (write tools return an authorization error). |
| `KATEKI_SYNC_TOKEN` | Yes (live mode) | Separate Bearer token used exclusively by the Android app on `/sync/*`. |
| `KATEKI_NUTRITION_DB` | No | Path to `nutrition_core.db` (defaults to `core/data/src/main/assets/nutrition_core.db`). |
| `KATEKI_STATE_DB` | No | Path to persistent SQLite state DB (defaults to `./kateki_mcp_state.db`). |
| `KATEKI_BIND_HOST` | No | Bind host (default `127.0.0.1`). |
| `KATEKI_PORT` | No | Listen port (default `8787`). |
| `KATEKI_ALLOWED_ORIGINS` | No | Comma-separated allowed `Origin` headers for browser-based MCP clients (non-browser clients without `Origin` are allowed; unrecognized `Origin` headers are rejected with `403`). |
| `KATEKI_MCP_DIAGNOSTICS` | No | Set to `true` for up to 100 in-memory events over one hour. Query `get_sync_status` with `diagnostics:true` using a write token. Includes tool, duration, bytes, retry flag, code and command ID. |
| `KATEKI_BACKUP_FILE` | No | Optional `kateki-backup.zip` or `kateki-backup.json` path to run in isolated **simulation mode**. |

### Local Run (Simulation or Live)

```bash
# Simulation mode from an exported Kateki backup (isolated state):
KATEKI_MCP_TOKEN=dev-mcp-secret \
  ./gradlew :mcp:run --args="--backup=/path/to/kateki-backup.zip"

# Live mode (paired with Kateki Android app):
KATEKI_MCP_TOKEN=your-mcp-secret \
KATEKI_SYNC_TOKEN=your-sync-secret \
  ./gradlew :mcp:run
```
