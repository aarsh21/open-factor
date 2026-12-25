# Contributing to Open Factor

Open Factor is a native Android workout app. Its application and Gradle project live in `openfactor/`; the optional exercise-media service lives in `backend/media/`. The self-hosted Go sync API is in `backend/server/`. Start there with `make help`, `make dev` or `make watch`. Run `make lint test race smoke` before submitting server changes. See [sync verification](docs/open-factor/SYNC.md) for the Android ↔ Go integration test.

## Before changing code

- Read [DESIGN.md](DESIGN.md) before UI work, and the document for your feature in `docs/open-factor/`. `releases/` and `reviews/` there are records of their day, not instructions.
- Keep changes focused. Explain the problem, behavior changes, and known limitations.
- Preserve users' saved training and backup compatibility. Never replace real data with synthetic records without explicit consent.
- Keep imported reference media, signing credentials, private captures, and generated build output out of Git.
- Preserve the license and the attribution in [CREDITS.md](CREDITS.md). Code is MIT; media licenses are separate.

## Organize by feature

Keep implementation and tests close to their owners. Name files for a responsibility (`SyncLedger`, `ProgramTargetSetRow`, `push_store`), not an overflow bucket (`Utils2`, `PartB`). Prefer fewer than 300 lines. Above 450, extract a cohesive feature, state transition, or test fixture instead of compressing lines.

## Build and test

Use JDK 17 and Android SDK Platform 36. From the repository root:

```sh
python3 tooling/check.py   # a second: design, wording, architecture, file size, release facts, agent text
./openfactor/gradlew -p openfactor :core:test :coreConsumer:test :app:assembleDebug :app:testDebugUnitTest :app:lintDebug -PopenfactorMediaMode=source
./openfactor/gradlew -p openfactor :app:connectedDebugAndroidTest -PopenfactorMediaMode=source
python3 -m unittest discover -s tooling -p 'test_*.py'
```

Keep reusable product behavior in the JVM `:core` module, without Android/Compose dependencies. See [native architecture and acceptance contracts](docs/open-factor/ARCHITECTURE.md).

Source mode is reproducible without private media. Static-media packaging has separate checks described in [media packaging](docs/open-factor/MEDIA-PACKAGING.md). Backend commands are documented in [backend/media/README.md](backend/media/README.md).

CI builds the app once and splits the device tests over several emulators; [BUILDING.md](docs/open-factor/BUILDING.md#build-and-test-on-android) shows how to run one of those parts.

CI also runs pinned Desloppify mechanical scans, strict Kotlin unused-import validation, and focused Python import/undefined-name checks. Desloppify findings remain advisory; a successful scan does not mean every warning is resolved. See [code-health setup, policy, and limitations](docs/open-factor/CODE-HEALTH.md) for local commands and evidence artifacts.

Test data generation and performance checks are documented in [PERFORMANCE.md](docs/open-factor/PERFORMANCE.md). Use a disposable emulator; backup restoration replaces the destination's data.

## Pull requests and reports

Describe the change and tests actually run, including failures or skipped checks. UI changes should include native screenshots or recordings and enlarged-text checks. Performance changes should state dataset size, device/build conditions, and measured scope rather than claim universal smoothness. Storage changes need migration, restart, backup, and recovery checks.

Bug reports should include app version, Android/device version, reproduction steps, expected/actual behavior, and relevant logs with personal data removed. Discuss large product or architecture changes before submitting them.
