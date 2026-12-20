# Kateki MCP Server & Self-Hosted Agent Sync

Kateki stays **local-first, offline-capable, and zero-account**. On top of that, power users can optionally run a self-hosted **Kateki MCP server** (`:mcp` module) on their own machine (e.g. a home server over Tailscale) so external personal AI agents (Claude Code, voice/chat assistants, custom coaching agents) can read Kateki's full nutrition context, search grounded food tables, fit portions deterministically, and queue diary updates back to the phone.

## Example conversation

> “Check my remaining calories and protein for tomorrow. Leave my planned dinner alone. Fit a lunch with 150 g tofu, rice and olive oil. Show me the gram amounts before saving.”

1. The assistant checks `get_sync_status` for freshness, then reads `get_day` and `get_coach_context`. The latter reports the server’s adaptive expenditure estimate, diary coverage and phase.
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

### Virtual Overlay on Reads

When an agent queues a meal and immediately asks *"what macros are left for dinner?"* before the phone has pulled the inbox, the server applies unacknowledged pending commands on top of the latest `SyncSnapshotV1` using the shared pure `SyncOverlay.apply(...)` function and recomputes totals via `NutritionCalculator`. Overlaid meals are tagged `pendingSync: true` so the agent knows what is confirmed on-device vs awaiting phone sync.

## MCP Tools (`POST /mcp`, Streamable HTTP)

| Tool | Kind | Description |
| --- | --- | --- |
| `get_day` | Read | Targets (including training/rest split), logged & overlaid meals (with `mealId`, `fingerprint`, `pendingSync`), and remaining kcal/macros for a date (`YYYY-MM-DD`, up to `today + 7`). |
| `get_coach_context` | Read | Structured 7-day diary (override with `days`, 1–28) & adaptive metabolic context (active phase, EWMA weight, adaptive TDEE, adherence, biofeedback, guardrails, weekly micronutrients, supplements, diet profile/notes) with Markdown only when `include_markdown: true`. |
| `get_pantry_and_presets` | Read | Usual portions, presets, scanned products and saved custom foods. These are habits, never a stock count. |
| `search_foods` | Grounding | Search local foods, presets and saved products by name or barcode. Pass `query` or up to 12 `queries` at once. |
| `lookup_off` | Grounding | Open Food Facts lookup by barcode or search query. |
| `fit_portions` | Math | Deterministic portion solver (`PortionFit`) that adjusts unpinned grams to hit target kcal/macros, returning original vs fitted grams and tolerance hit count. |
| `queue_meal` | Write | Validates and queues a meal (today or pre-logged up to `+7` days). Grounded refs (`db:`, `preset:`, `mem:`, `off:`) resolve server-side with micronutrients and `WeightConversion`; `AI_ESTIMATE` items pass `AtwaterCheck` and never carry micronutrients. |
| `add_meal_items` | Write | Append one or more `items` to a READY meal using `meal_id` or pending `command_id` and `expected_fingerprint` from `get_day`. Accepts `preview` and `idempotency_key`. Use food references or AI items without a new source attribution. Keeps the date, time, title and group. |
| `adjust_meal` | Write | Change quantities by index or fit a meal to a meal/day kcal target with optional pins. Returns a diff and projected totals. |
| `delete_or_replace_meal` | Write | Deletes or replaces a pending inbox command (`command_id`) or a synced `READY` meal (`meal_id` + `expected_date` + `expected_fingerprint`). |
| `set_day_kind` | Write | Sets a date to `TRAINING` or `REST`. |
| `queue_weight` | Write | Queues a weigh-in with explicit `measured_at` timestamp. |
| `get_sync_status` | Read | Reports snapshot freshness (`capturedAt`, `simulationMode`), pending inbox count, and command receipt status (`QUEUED`, `APPLIED`, `REJECTED`, `CONFLICT`, `resolvedMealId`). |

### Short agent workflows

- For a quick check, call `get_day` with `{"summary_only":true}`. This omits fingerprints and ingredients. `eaten` includes ready meals through the phone's local time, `planned` includes later meals. Timing is inferred from the diary time, so it cannot confirm that someone actually ate a meal. Per-meal `timing` is separate from processing `status` and `pendingSync`. The top-level `pendingSync` totals overlap the two time groups. Never add them again.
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

The solver changes only that meal, counting all other ready meals including plans. Use `target_kcal` instead for a meal target, or `"set_grams":{"0":125}` without pins to set one or more exact quantities. Indices start at zero and distinguish duplicate foods. Use `delete_or_replace_meal` to add or remove ingredients. With `preview:true` nothing is queued. A stale fingerprint or infeasible fit fails without writing. Each new edit needs a fresh idempotency key. A retry reuses the original command. Check `get_sync_status` for final phone acceptance. If a pending meal was edited in place, `pendingCommandId` identifies the entry to edit next.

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

`source.type` may be `label`, `web`, `off` or `estimate`. Optional fields are `barcode`, `note` and `url`. This attribution appears as `provenance` in detailed reads. The server never fetches the URL. Saving adds a reusable `custom:` ref to search and `get_pantry_and_presets.customFoods`. Attribution and saved foods live in the MCP state database within the current sync epoch. The phone receives only the opaque food key and unverified macro row, with no invented micronutrients. These entries stay separate from Android's scanned product memory and attribution is outside phone backups.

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
