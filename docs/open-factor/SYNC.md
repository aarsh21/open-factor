# Sync your workout history

**You can skip this entirely.** On Android the logger, timer, history and backups do not depend on a server. Use sync to keep finished workouts on more than one Android device. Sync is new in 0.12.0; back up first.

## Connect a phone

1. [Start the server](../../backend/server/README.md), create your user from its console, and put it behind an HTTPS address that your phone trusts. No default account exists.
2. In the Android app, **Settings → Back up and export** to a safe location. Repeat on any other phone you want to connect. This is separate from the analysis export.
3. On first launch, use **Sign in to sync**, or choose **Get started** and return later through **Settings → Server & sync**. Check the displayed server before typing credentials. Choose **Change** for another server, or enter the hostname (not a URL ending in `/v1`) if the address is blank. Enter your username and password. If there are no finished workouts on the phone, sign-in immediately downloads your history and enables sync for future workouts.
4. If the phone already has finished workouts, check the account, server and counts. Choose **Sync my workouts** to share them and sync future workouts, or **Cancel sign-in** to keep them local. Nothing from your existing history uploads before confirmation. Repeat on your other phone. Different workout IDs are kept, even when the timestamps match. The same ID with different contents needs review.
5. In **Server & sync → Devices**, review connected phones and revoke lost devices. The server is API-only. A 404 at `/` is intentional; look for a 200 at `/readyz` to check availability.

The app starts without a suggested server unless it is built with `-PopenfactorSyncServer=https://your-host`. The address is editable, and no request is made until you sign in. Choosing another server clears the password. Active workouts, saved drafts and recovery take priority over a sign-in invitation.

The operator can read the workouts, exercise names, timestamps, metrics and notes. This isn't end-to-end encryption. Trust the server and its HTTPS proxy. Photos, health imports, body measurements, preferences, plans, templates, active sessions and drafts are not shared. The server is not a video host.

## If something goes wrong

- **Offline:** keep logging. Completed changes wait on the device. Android schedules background uploads when a network is available. Open the app or tap **Sync now** to fetch changes from other devices; Android may delay background work.
- **Workout too large:** the workout stays on the phone, pending. Shorten its notes to retry it. Other uploads and downloads can continue.
- **Conflicting changes:** in **Server & sync**, open the workout under **Needs review**. Choose the copy to keep. If a copy is a deletion, choosing it removes the workout across connected devices. A workout being edited must be saved or closed before a conflicting download can be installed.
- **Disconnect:** local history stays on the phone. Queued server operations are discarded; remote data isn't erased. If offline, revoke the old session from another device. Connecting to another account will offer to upload the local history to that account, so review the destination carefully.
- **Lost device:** revoke its session from another connected phone. This stops future access but cannot wipe copies already on that device.
- **Restoring a backup:** restoring replaces local data and pauses the existing connection. Reconnect and review the merge before resuming. Missing records in a backup are not deletion requests. See [recovery and portability](DATA-PORTABILITY.md). Take separate server backups too. A server restore requires `reset-generation` as described in the [operator guide](../../backend/server/README.md).
- **Partial reps missing on the other phone:** the server is older than the app. Everything else keeps syncing and the partials stay on the phone that logged them. Update the server; workouts edited after that carry them. Partial reps are only taken out on other phones when somebody took them out: a phone that never received them does not say they are gone.
- **Session expired or server restored:** disconnect and sign in again. Don't clear app storage or reinstall to troubleshoot. If a local save fails, address the storage warning before retrying sync.

## How it works

The [v1 API](../../contracts/sync/v1/README.md) is intentionally separate from full backup JSON. It sends one finished workout as a unit, preserving ordered sets, related IDs and a fallback exercise name. Each accepted change has a version, unique operation ID and an account-specific position. Retrying a lost response returns the same result. The Go process has one SQLite connection, bounded JSON work, indexed changes, deletion markers and one password derivation at a time. Keep the volume on local disk and use one replica. There is no background broker.

Standalone installs retain their existing storage path. At first merge Android verifies a round trip of the existing snapshot, then switches the authoritative snapshot pointer to platform SQLite. It reuses the immutable checksummed history archives instead of copying every historical set into a second schema. The pointer and pending changes commit together. The outbox freezes the exact operation before sending; edits made in flight are separately queued. The session token is encrypted with an Android Keystore key and kept outside backups. Signing out keeps the SQLite-backed local data; it does not revert to an old checkpoint. Export a current backup before downgrading the app.

WorkManager can upload without constructing a second workout engine. Downloads run through the live `WorkoutCommands` owner. Each page commits history and its cursor together. A late response can't install into a different session. There is no always-connected socket, and app data is never replaced wholesale from a network response.

## Verify a change

Server prerequisites: Go 1.25+, CGO compiler, GNU Make and Python 3. Android prerequisites: [Android build tools](BUILDING.md) and a **disposable** running emulator. The optional live test also needs OpenSSL. Set `ANDROID_HOME` and `JAVA_HOME` first.

```sh
make -C backend/server lint test race smoke
python3 -I tooling/verify_android_architecture.py
./openfactor/gradlew -p openfactor :core:test :coreConsumer:test :app:testDebugUnitTest :app:lintDebug -PopenfactorMediaMode=source
# Replace the sample serial with your disposable emulator's serial.
python3 tooling/android_sync_smoke.py emulator-5554
```

The live test uses the verification app ID, an isolated temporary SQLite server, synthetic credentials, a one-run TLS certificate and an ADB reverse port. It exercises the actual sign-in and review screens, checks that consent precedes upload, simulates two device sessions and a lost response, resolves a delete/edit conflict, checks active workout preservation and disconnects. It never contacts a deployed server. `SyncStorageTest` separately exercises restart, late edits, failed download commits, account boundaries and disconnect. The server smoke test checks online backup and restore as well as log privacy.

### Two-emulator recording

Use two unlocked API 35 emulators **without** the verification package. The recorder refuses physical devices and existing verification installs. It installs both APKs, grants test permissions and removes those installations at the end. Use synthetic devices without notifications or personal information: the screen recordings include the launcher during process death.

```sh
./openfactor/gradlew -p openfactor :app:assembleDebug :app:assembleDebugAndroidTest \
  -PopenfactorMediaMode=source -PopenfactorVerificationBuild=true --max-workers=2
python3 -IB tooling/sync_proof/record.py emulator-5554 emulator-5556 /tmp/sync-run
# Optional: install Pillow and FFmpeg with libx264, then create a captioned side-by-side MP4.
python3 tooling/sync_proof/render.py /tmp/sync-run
```

The output directory must not exist. `A.mp4` and `B.mp4` are raw Android screen recordings. `evidence.json` records times in seconds from recorder A, the verification APK hash, process IDs, and workout/set identifiers and values read back from each Android store and the temporary Go database. The first instrumentation log ends in process death **by design**. Both surviving tests must pass and the command must exit successfully.

The test removes only A’s ADB reverse tunnel, **not** device-wide networking. It confirms zero records and receipts after saving and after force-stop/relaunch, requires one pending change, restores the tunnel and verifies one server record at version 1 and one operation receipt. B starts empty and fetches using **Sync now**. The comparison includes start and finish times, not just the visible weight and reps. This exercises production sync code with temporary TLS trust in the test process, not the public deployment.
