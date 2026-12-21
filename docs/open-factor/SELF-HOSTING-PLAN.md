# Open Factor self-hosting plan: Go server, native Android app

**Historical proposal, not installation instructions.** The implementation uses SQLite on both ends, Android’s built-in SQLite API instead of Room, and a single API-only container rather than a separate PostgreSQL service. See the [current sync guide](SYNC.md) and [server setup](../../backend/server/README.md).

## What we're building

Open Factor still works on a phone with no account. For people who want their training history on more than one device, Settings gains an optional **Connect to my server** action. The server can run on a home machine, NAS or VPS.

**The first release is ready when this works:**

1. Connect two Android phones to the same account.
2. Put phone A in airplane mode, log a workout, finish it and restart the app. The workout is still there.
3. Reconnect A. Let the server save the workout, but interrupt the response so A has to try again.
4. Open phone B. It shows one workout, with the right exercise order, sets, weights, reps and notes. A reports that it has synced.
5. Turn off the server. Both phones can still read history and start another workout.

That test matters more than live updates. It proves the app can handle a bad connection without losing or duplicating training.

## Who does what?

```text
Phone A                    Your server                   Phone B
Kotlin app  <--- HTTPS ---> Go API <--- HTTPS ---> Kotlin app
    |                         |                        |
Local SQLite              PostgreSQL              Local SQLite
```

| Part | Responsibility |
| --- | --- |
| Android app | Screens, timers, Health Connect, notifications and saving on the phone. No server call to log a set. |
| Existing Kotlin `openfactor/core` | Workout rules, progression, calculations and personal records. Keep one implementation of these rules. |
| Go server | Check identity, validate incoming records, save changes, prevent duplicates and tell each device what changed. It does not run Kotlin or recalculate workouts. |
| PostgreSQL | Keep the shared history, account and device information, record versions and a list of changes. |
| Existing `backend/media/` | Continue serving exercise videos independently. No video service or private media pack required to run sync. |

**Why Go:** one small deployable program, straightforward HTTP support and no JVM required on the host. The trade-off is that Go cannot directly reuse the Kotlin models. We'll define a small, versioned description of what crosses the network and test both languages against the same examples.

**Why PostgreSQL:** it can save a workout, its new version and the receipt for an upload together, even when two phones send updates at once. It costs us a second container. Support one server database initially, not two. Android uses Room, a Kotlin-friendly way to work with SQLite on the phone.

## What syncs in the first release?

| Included | Stays on the phone for now |
| --- | --- |
| Finished workouts, including later edits and deletions | Active workouts, rest timers, drafts and unfinished edits |
| Ordered exercises, sets, notes, timestamps, units in canonical form and recorded metrics | Programs, routines, gym profiles, settings and calculated charts |
| Exercise identifiers and enough descriptive information to read a workout without its original catalog | Full custom exercise library, exercise media and video cache |
| Existing history and future completed workouts after confirmation | Progress photos, body measurements, Health Connect imports and credentials |

Use one record per finished workout, including its ordered sets. Don't send each keystroke, every set separately or the full app backup. Include a display-name fallback for custom or unavailable exercises. Preserve references to routines, gyms and programs without requiring them to exist on the other phone. A missing reference must not make history unreadable.

**Sync is not a backup.** A deliberate deletion can reach every device. Keep the current complete backup and recovery tools. A new phone gets the synced history, not a complete clone of the original phone.

## What the user sees

- **Local mode:** no new onboarding step, login prompt or requests to a sync server. Existing video behavior is independent.
- **Connect:** enter an HTTPS address, sign in, then review the server name, account and counts of local and remote workouts. Explain that workout notes are included and the server operator can read synced data. Nothing uploads before confirmation.
- **First connection:** offer to combine existing histories. Match by stable workout ID. Identical copies appear once; different versions of the same ID go to review. Never treat a missing workout on a new phone as a deletion. If either side has records, recommend a backup before combining.
- **Everyday use:** keep status in Settings, for example “Last synced 10:32”, “3 workouts waiting” or “Sign in again”. Offer **Sync now**. Never put a network spinner over the logger. A failed local save still gets the existing urgent warning.
- **Disconnect:** stop jobs, remove local credentials, revoke the device session when reachable and keep the local history. Warn about unsent edits and explain that server data remains. A different server or account always requires a new preview and consent; never forward an old queue to it.

## Build in six milestones

Each milestone ends with a demonstration. Keep the feature disabled by default until the last one passes.

### 1. Agree on what a workout looks like over the network

- Add `contracts/sync/v1/` with an OpenAPI document (the list of requests and responses) and synthetic examples. Keep this independent of the existing backup schema.
- Start from `Workout`, `SessionExercise` and `LoggedSet` in `openfactor/core`. Preserve existing IDs. Specify kilograms, meters, seconds, timestamp precision, missing versus zero values, and the order of exercises and sets.
- Include warmups, supersets, paired sides, drop sets, custom exercises, notes, pauses and older imported workouts. Decide how to handle missing or duplicate legacy IDs before enabling import. Never guess that two sessions are identical because their timestamps match.
- Define supported versions and size limits. An older client must not overwrite a record it cannot fully understand. Show an update message instead.

**Demo:** Kotlin exports a realistic finished workout, Go validates and returns its representation, and Kotlin reads it back with the same meaningful fields and IDs. Tests also reject private fields outside the allowed list.

### 2. Get a private Go server running

- Create `backend/server/` with a Go module, `cmd/openfactor/` for the executable, `internal/` packages for HTTP, accounts, sync and storage, and numbered SQL migrations for database upgrades.
- Use Go's `net/http`, `pgx` for PostgreSQL, explicit SQL and a migration tool such as Goose. Start with one service. No separate task queue, Redis or WebSocket server.
- Add a Compose file for the Go service and PostgreSQL with a persistent volume. Keep the database off public ports. Supply health checks, a sample configuration without secrets and HTTPS reverse-proxy instructions.
- Create the first user interactively from the server console. No default password, public signup or publicly claimable first account. Hash passwords with Argon2id, rate-limit sign-in, issue revocable device sessions and store only token hashes on the server. Protect phone credentials using Android Keystore.
- Identify the account from the authenticated session, never a user ID supplied in an upload. Keep tokens, notes and workout bodies out of logs.

**Demo:** start from a clean directory, create an account, sign in and restart both containers. The account survives. Revoking a phone blocks its next request. A second account cannot read or change the first account's records, even with a known workout ID.

### 3. Prove sync works before touching real phone data

Implement the protocol in the [technical notes](#technical-notes-for-implementation) below. Use two simulated phones and a real temporary PostgreSQL database. Build the retry, deletion and conflict paths now rather than adding them after users connect.

**Demo:** run the airplane-mode scenario with simulated phones. Also test two writes at once, a response lost after saving, a device offline during deletion, and a download interrupted between pages. Neither device silently overwrites the other.

### 4. Make the Android save path safe for sync

Today `WorkoutStore` saves a compact snapshot in SharedPreferences and `WorkoutHistoryArchive` keeps history in separate checksummed files. Simply adding a second database for pending uploads risks a crash between saving the workout and queuing it.

- Add a Room-backed storage adapter under `openfactor/app` behind the existing core persistence boundary. Keep the non-history app state as a compact snapshot initially. Store finished workouts by ID, plus pending uploads, sync position and conflicts in the same local database. Leave photo files in their current private storage.
- Save a changed workout, related app state (such as clearing the active session) and its pending upload in **one transaction**: either all changes stick or none do. Only queue uploads for a connected, consenting account. Keep typed edits coalesced; do not scan or rewrite history on every digit.
- Migrate on a copy first. Compare IDs, counts, set order, active session, photo references and a decoded backup before switching. Preserve existing checkpoints, recovery originals and their referenced files. If recovery is pending, storage is full or verification fails, keep the old store active and sync off. Never upload an empty fallback as a deletion.
- Keep one authoritative store after switching. A rollback after new writes must export the current data or migrate it back, not silently reopen a stale pre-migration copy. Preserve the existing `loadActive()` fast path and save-failure behavior.

**Demo:** upgrade a populated install, kill the app during migration and retry. Finish offline, force-stop, reopen and confirm both the workout and its pending upload survived. Repeat with low disk space, a damaged archive and a complete backup restore. Run local mode independently of the server.

### 5. Connect the Android app

- Add the Settings flow above. Bind sync state to server identity, account and device. Check server compatibility before uploading.
- Run one sync job at a time per connection. Trigger it after finishing or editing history, when the app returns to the foreground and on manual refresh. Use WorkManager for network-aware retries with increasing delays. Android may defer background work; don't promise immediate delivery while the app is closed.
- Apply downloads through the same serialized mutation path as local changes. Never replace `AppData` from a network response, overwrite a live draft or requeue a downloaded change as a new local edit. Recheck the connection identity before applying a late response.
- Pause sync during backup restore. Invalidate old jobs, keep pending changes available for review, and compare the restored history with the server before resuming. A restore is not a request to wipe the server.

**Demo:** run the opening test on two Android devices. Then edit the same workout on both while offline, resolve the disagreement, disconnect one phone and verify that its next workout stays local.

### 6. Make it safe to operate and release

- Publish versioned Docker images for AMD64 and ARM64. Test on a clean Linux host and an ARM home-server device. Document prerequisites, HTTPS setup, first account, updates, recovery and where data lives. Target `docker compose up -d` after configuration.
- Provide a PostgreSQL backup command, off-host encrypted backup guidance and a tested restore procedure. After restoring an older server backup, change the sync generation so phones reconcile rather than trusting outdated download positions. Test an upgrade and recovery from a failed migration.
- Run the existing Android core, consumer, device, offline-recovery and portability suites. Compare logging latency and history opening against the same build conditions before sync, using the existing 2,000-workout fixture. Check network traces for accidental uploads and measure idle server memory rather than advertising untested hardware requirements.
- Pilot with disposable data, then a small opt-in beta with backups. If sync fails, disable network jobs without disabling local training or dropping pending changes.

**Release gate:** a new operator can install, pair, back up, upgrade and restore using only the guide. Both phones pass the opening test. No duplicate workouts, silent conflict losses, cross-account access or regressions in local recovery are acceptable.

## Technical notes for implementation

### The first API

| Request | Meaning |
| --- | --- |
| `GET /healthz` and `GET /readyz` | Is the process alive? Can it serve requests against the database? |
| `GET /v1/info` | Identify this server and supported sync versions. |
| `POST /v1/sessions` | Sign in and register this device. |
| `GET /v1/sessions`, `DELETE /v1/sessions/{id}` | List or revoke the current account's devices. |
| `GET /v1/sync/summary` | Preview history counts and sync generation before combining data. |
| `POST /v1/sync/push` | Send a bounded batch of saved changes and get a result for each. |
| `GET /v1/sync/pull?after=…&limit=…` | Download the next page of changes since the last saved position. |

### Four rules that prevent lost workouts

1. **Give each change a receipt.** The phone keeps a durable to-send list (an *outbox*). Every entry has a unique operation ID, workout ID, last known version and either the new workout or an explicit delete. Retry the same entry unchanged until acknowledged. If another edit happens meanwhile, queue it behind the first. A reply only clears the exact entry it acknowledges.
2. **Save once, even if asked twice.** In one PostgreSQL transaction, check the account and operation ID, compare the expected workout version, save the new version, append a change and record the result. A repeated operation returns the original result; reject reuse with different content. Keep a deletion marker so an offline phone cannot accidentally bring a deleted workout back.
3. **Use a bookmark, not the phone clock.** The server gives each account an ordered list of changes. Serialize changes per account with a locked counter so a later commit cannot skip an earlier one. The phone saves each downloaded page and its new bookmark (*cursor*) together. Never advance it from an upload response. Start with retained history and deletion markers; require a fresh comparison if a bookmark becomes invalid.
4. **Keep both sides of a disagreement.** Different workout IDs sync independently. If both phones edit version 4 of the same workout, the first accepted edit becomes version 5. Keep the other edit locally and offer **Use server version** or **Keep my edit** after showing both. The chosen edit must still pass a version check. Treat delete-versus-edit the same way. No automatic merging of individual sets in v1.

### After the first release

Add routines and custom exercises next, then programs and gym profiles. Treat body data, Health Connect imports and private photos as separate opt-ins with their own privacy and recovery tests. Add QR pairing or live change notifications only after the basic sync path is reliable. Live notifications should tell clients to pull changes, never replace the saved bookmark.

### Existing references

- [Native architecture and persistence guarantees](ARCHITECTURE.md)
- [Backup formats and recovery behavior](DATA-PORTABILITY.md)
- [Performance tests and large datasets](PERFORMANCE.md)
- [Exercise video service](../../backend/media/README.md)
