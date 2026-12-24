# Performance and synthetic training data

## Measuring exercise browsing and video playback

Use a fresh, disposable verification installation with the static pack, its matching Android test APK and unmetered networking. The opt-in test seeds a completed onboarding state, opens Exercises, then visits Barbell Romanian Deadlift, Bent-Over Barbell Row and Cable Rope Triceps Pushdown three times. It streams from the configured media endpoint, not a local mock. It does not need a sync account.

```sh
adb shell am instrument -w -e ofGuideTiming true \
  -e ofBrowseMs 1200 -e ofFast true \
  -e class org.openfactor.app.GuidePerformanceTest \
  org.openfactor.app.verification.test/androidx.test.runner.AndroidJUnitRunner
adb logcat -d -s GuideTiming:I OpenFactorStartup:I
adb exec-out run-as org.openfactor.app.verification cat files/guide-0.png > guide-0.png
```

`library_ms` runs from selecting the tab until the real catalog count is visible to Compose. `frame_ms` runs from the exercise row’s semantic click until Media3’s first rendered video frame on the first camera. It does not count the static photo as playback or measure display scanout. `attached_ms` is when the instrument first observes the player in the view tree. `decoder_ms` is decoder initialization (−1 if it happened before attachment). `playing_ms` is when the instrument observes `isPlaying`; that can precede the first picture. Use `frame_ms` for comparisons. Pass 0 includes fresh network requests; passes 1–2 revisit the same clips with the disk cache available. Separate these groups and alternate builds on the same emulator. Compare `-e ofFast false` (default) with `-e ofFast true` (explicit unmetered preloading) at the same dwell time. `ofBrowseMs` is the time spent looking at a row before tapping. Set it to zero to test immediate taps. With Fast start, `prefix_bytes` records bytes already cached before tapping, capped at 262144. The log includes instrumentation overhead and the network varies. For a visual check, the test captures the three guides as `guide-0.png` through `guide-2.png` after measuring each first visit. `ExerciseAutoplayLifecycleTest` also checks playback, camera changes and the studio floor at both edges with `-e ofLiveMedia true`.

### First-frame check with player handoff

Using the test above on an API 35 emulator (828 × 1804 at 410 dpi), the order was previous → new default → Fast start → Fast start → new default → previous, reinstalling from scratch each time. Median tap-to-render results, in milliseconds:

| Mode | First visit (6) | Revisit (12) |
| --- | ---: | ---: |
| Previous verification APK | 1,051 | 434 |
| Prepare on tap (new default) | 522 | 434 |
| Prepare on tap + Fast start | 504 | 423 |

This is a small sample with live network variability. The first guide after a fresh install was still slower than subsequent guides. Five of six Fast start first visits had the full prefix in cache before the tap. The default gets most of the measured benefit without contacting the media service during browsing. These timings are not guarantees on physical phones, immediate taps or slow connections.

### Exercise picker and guide changes

- The normal catalog keeps its list identity when there are no custom exercises. Name ordering is available without building fuzzy-search documents, and the repository warms those documents after publishing the library. Cache lookups do not wait on another list’s index construction. Nonempty queries run off the UI thread.
- Opening Guide no longer scans workout history for personal records. That work runs when History is selected. The player keeps a poster **above** the Android video surface until a frame renders. Preloading from visible rows requires [explicit opt-in](MEDIA-PACKAGING.md#playback-and-cache).
- Shared row feedback uses the same pointer interaction as the native ripple, with no delay before activation and no change in hit bounds. Tab changes fade in place; depth changes retain directional and predictive back behavior. Android’s reduced-motion setting disables these transitions.

Before the player handoff and Fast start changes, in a small paired check using `isPlaying` on an API 35 emulator (828 × 1804 at 410 dpi), the median Exercises tab time was 1,932 → 1,095 ms (two fresh runs per build). Median player start was 787 → 879 ms on first visits and 558 → 585 ms on revisits (six and twelve observations per build, respectively). This shows a shorter wait to browse, **not** a playback speedup. Media delivery, device load and decoding vary. Do not use these samples as a production performance budget.

## Logging and scrolling pass, 2026-10-31

This pass targeted work a person feels while logging sets and scrolling tabs. Every number below is a host-JVM median from `PerformanceEvidenceTest` (run with `:app:testDebugUnitTest`; lines start with `PERF`). In each case the "before" figure comes from a replica of the replaced code in the same run. These are relative CPU costs, not Android frame times. The heavy data is 2,000 workouts, 2,000 weight readings, the real 1,345-exercise catalog and an 8-exercise × 5-set active workout.

| Problem (code-verified) | Before → after | Fix |
| --- | --- | --- |
| Every typed digit encoded the whole live snapshot and committed it synchronously on the main thread. The snapshot holds all weight readings, programs, gyms and so on, and the encoding was then parsed back up to three times. | 50 rapid edits: 50 main-thread commits → **1 background write**, 0 on the caller. Snapshot CPU per save: 7.2–9.1 ms → **1.6 ms** (114 KB). | `CoalescedSaver` and `WorkoutHistoryArchive` identity caches (see Storage safety, item 6). |
| The Exercises tab recomputed `performedIds` (a flatMap over all history) and two more sets on every shell recomposition. Scrolling any tab recomposed the shell on every scroll frame: `scrollEnergy` was read in composition by `LaunchedEffect(scrollEnergy, tab)` and passed by value to the bar. | Per scroll frame: 0.78 ms of set building → a remembered key check (**0.07 µs**). The shell no longer recomposes while scrolling. | `remember(data.history)` / `remember(data.exerciseDefaults)`. `scrollEnergy` is observed with `snapshotFlow`; the bar drift is an `Animatable` read only in `graphicsLayer`; the pill offset is read in the layout phase. |
| The 1-second `now` lived at the top of `WorkoutSession`, so every tick recomposed the session body and re-ran the effort-prompt scan. | Session-body recompositions per tick: 1 → **0** (once when rest ends). The effort-prompt scan: 27.8 µs → **1.6 µs** per recomposition. | `SessionClock.kt`: leaf `SessionElapsedText`/`RestCountdownText` plus a `derivedStateOf` resting flag. A first-match catalog map replaces the linear finds. |
| Each keystroke recomposed every `SetRow` of the exercise. Strong skipping compares captured unstable values by identity, and the callbacks captured the per-edit `SessionExercise`/`Workout` copies. | Rows recomposed per keystroke: all rows → **only the edited row** (device test below). | The callbacks capture ids. |
| The app shell (`OpenFactorApp` top scope and the window root) read the whole `AppData` and recomposed on each digit. | Shell recompositions per keystroke: 1 → **0** (device test below). | The shell reads `derivedStateOf` slices. Routes and dialogs read `data` in their own scopes. |
| `Exercise.title` compiled its regex on every call, in list rows and set rows. | 1.64 → **0.71 µs** per title. | Hoisted `Regex`. |
| DM Sans `Typeface` was parsed from the 240 KB asset 3× at theme start, plus once per `PageHeading` (34 call sites) on each screen entry. Each was a new family instance, which missed Compose's typeface cache. | Up to one parse per weight per process (4 total). | `dmSans()` process cache. |

`RecompositionBudgetTest` (instrumented; uses debug-only `RecompositionTrace` counters that are compiled out of release by `BuildConfig.DEBUG`) asserts the following:

- With a frozen Compose clock, four timer ticks recompose the clock but not `WorkoutSession`, any `SetRow` or the shell.
- Typing in one row recomposes only that row, never the shell, and the value reaches storage within the coalescing window.
- A typed value is in storage as soon as the activity pauses, and completion is immediately durable.
- Scrolling the Exercises tab does not recompose the shell. This check is skipped when system animations are off, because scroll energy then never changes.

These tests were compiled but not run in this pass. Run them on an emulator you own.

**Checked and left alone:**

- `ExerciseImage`: Coil 3 `AsyncImage` without an explicit size already decodes at the laid-out constraints (42–46 dp previews of 360×640 WebP frames).
- Release already uses R8 and resource shrinking. `androidx.profileinstaller` is already a transitive runtime dependency of Compose UI, and the release APK already contains the libraries' `assets/dexopt/baseline.prof`. An app-specific baseline profile needs a device-generated profile, so none was hand-written. There is a recorded one now, see [below](#the-apps-own-profile).
- At this baseline, library search ran in composition at 1.8 ms median / 2.8 ms max per keystroke on the JVM. The current picker ranks nonempty queries on a worker.
- At startup, `store.load()` decoded the history archive on the main thread: 84 ms on the JVM for 2,000 workouts / 6.1 MB. It has since moved off the main thread, and [the pass across the app](#across-the-app-2026-12-23) made it several times cheaper.
- Catalog loading already runs in the background in `Application.onCreate`, gated by `ReportDrawnWhen`.
- Lazy lists already have stable keys.
- `TemplateScreens.kt` and `Programs.kt` still contain linear catalog finds. They are not on a per-frame path, and other work is in flight there.

**Not measured in that pass:** physical-device frame timing (p50/p95 jank, Macrobenchmark), real fsync cost per commit, cold/warm startup time and release-build behavior were all out of scope for a device-free pass. [The later pass](#across-the-app-2026-12-23) covers launches and release builds on an emulator. Profile the keystroke and scroll paths on a mid-range phone with system tracing before claiming frame-time improvements.

Compose compiler stability reports can be generated with `-PopenfactorComposeReports=true` (written to `app/build/compose-reports`). They confirm that strong skipping is active: `SetRow` is `restartable skippable`, `LoggedSet` is stable, and `Preferences`/`List<SetMetric>` are compared by instance. This is why capturing ids rather than objects matters.

## Across the app, 2026-12-23

This pass timed the everyday journeys in a release build before and after, on the same emulator, with the same invented years of data: 2,000 workouts, 9,851 logged foods, 2,000 weigh-ins and pictures. The question was whether everything could become 20 times faster. It cannot: most taps were already answered within one or two frames, and most of what is left is Compose drawing the page. What did get much faster is what had to read or rewrite years of records.

### Before and after

Medians of 8 runs (lowest–highest), taken in turns: before, after, after, before. Android 15 emulator with 4 cores, `settled`, 0.21.0 against this pass, both with the original static pack. These are **not** the times of a phone: compare the columns, not the milliseconds. "Same" means the runs overlap or differ by less than 5%.

| What a person does | Measured | Before | After | |
| --- | --- | ---: | ---: | --- |
| Open the app, years of data | until usable | 1,116 ms (1,082–1,157) | 506 ms (470–540) | 2.2× faster |
| Open it again while it is still in memory | until usable | 730 ms (694–766) | 261 ms (238–293) | 2.8× faster |
| Finish a workout | screen stands still | 76 ms (63–149) | 15 ms (14–18) | 5.1× shorter |
| Open a past workout | screen stands still | 63 ms (51–111) | 17 ms (16–22) | 3.7× shorter |
| Start a workout | first response | 35 ms (34–56) | 14 ms (14–17) | 2.4× faster |
| Log a set | first response | 34 ms (32–43) | 22 ms (21–24) | 1.5× faster |
| Log a food | first response | 52 ms (51–54) | 30 ms (27–34) | 1.7× faster |
| Open food search | screen stands still | 34 ms (30–40) | 24 ms (23–32) | 1.4× shorter |
| Go back to a tab | main-thread work | 63–80 ms | 54–69 ms | 1.2× less |
| Scroll the dashboard | main-thread work | 317 ms (303–371) | 270 ms (264–282) | 1.2× less |
| Scroll workout history | main-thread work | 603 ms (582–620) | 551 ms (519–559) | 1.1× less |
| Type a set, open the keypad, type a search, scroll exercises, open an exercise, open and scroll photos, change the food day | all four | | | same |

With 4 cores nothing became slower. Memory after a launch: heap 192 → 108 MB, private memory 219 → 141 MB.

Other conditions, launch until usable:

| | Before | After | |
| --- | ---: | ---: | --- |
| New user | 645 ms (633–678) | 380 ms (325–401) | 1.7× faster |
| A year of data | 685 ms (485–710) | 395 ms (362–439) | 1.7× faster |
| Years of data, right after an update (nothing compiled) | 1,113 ms (1,064–1,180) | 591 ms (546–848) | 1.9× faster |
| Years of data, 2 cores instead of 4 | 1,178 ms (1,147–1,300) | 713 ms (704–861) | 1.7× faster |

With 2 cores the gains are the same or a little smaller: 4.1× for finishing a workout, 2.9× for opening a past one. Two steps measured slower there, by their longest frame: closing food search after logging (20 → 23 ms) and changing the food day (9 → 10.5 ms). With 4 cores both were the same, and the traces show the same number of redraws before and after, so the cause is not known. The first frame reaches the screen later than the "usable" point on this emulator, because it draws in software: 1,689 → 1,112 ms with years of data, 1,144 → 991 ms for a new user.

One hot path alone did reach the 20 times: finding an exercise by name went from 2.9 to 0.14 ms per query on the JVM. On the screen it changes nothing a person can see, because that search already ran beside the main thread and a letter was already answered within a frame. That is the difference between a fast function and a fast app.

### Against the published 0.22.1, 2026-12-25

The table above was measured before each file of workouts was kept twice and before the checkpoint was written while opening. So the final version was timed again against the 0.22.1 file from GitHub: the same emulator, data and order, 16 runs of each.

| What a person does | Measured | 0.22.1 | Now | |
| --- | --- | ---: | ---: | --- |
| Open the app | until usable | 1,005 ms (974–1,060) | 393 ms (375–431) | 2.6× faster |
| Open the app | first page on the screen | 1,593 ms (1,549–1,668) | 980 ms (948–994) | 1.6× faster |
| Open it again while it is still in memory | until usable | 602 ms (528–617) | 195 ms (191–216) | 3.1× faster |
| Finish a workout | screen stands still | 65 ms (55–155) | 15 ms (13–17) | 4.2× shorter |
| Open a past workout | screen stands still | 59 ms (53–85) | 19 ms (16–38) | 3.1× shorter |
| Start a workout | first response | 34 ms (31–40) | 15 ms (14–16) | 2.3× faster |
| Log a set | first response | 34 ms (29–49) | 22 ms (19–29) | 1.5× faster |
| Log a food | first response | 61 ms (55–70) | 38 ms (35–45) | 1.6× faster |
| Open food search | screen stands still | 35 ms (31–48) | 27 ms (24–35) | 1.3× shorter |
| Close food search after logging | screen stands still | 17.3 ms (16.3–19.7) | 18.5 ms (17.0–20.8) | 1.1× longer |
| Type a set, open the keypad, type a search, change the food day, open and scroll history | all but one | | | same; scrolling history takes 7% less main-thread work |

Heap after a launch: 197 → 109 MB. The code that keeps the copies got a few small corrections after these runs; none of them adds work to an ordinary save.

### What was slow, and what changed

| Where | What it did | Now |
| --- | --- | --- |
| Launch | Read years of records through `JSONObject` trees, one file after another | `RecordReader` reads records straight from the bytes, on all cores. Preferences are read from the moment the process starts |
| Launch | Drew a loading placeholder for a moment before the first page | The first frame waits for a real page, for at most 1.5 s |
| Finish or correct a workout | Rewrote the whole history: one 11 MB file | Rewrites one or two files of up to 32 workouts |
| Log a set or a food | Encoded every weigh-in, program and own food again to save one number | `SnapshotText` keeps the text of the parts that did not change |
| Open or start a workout, dashboard | Converted the date of every workout ever saved and searched all of them per exercise | Looks only at the days it needs |
| Search exercises | Compared the query with all 1,345 exercises | Looks up candidates by the parts of their words first. Same results in the same order |
| Search foods | Read all entries and own foods on the main thread as the page opened | Off the main thread |
| History rows | Read and searched the body drawing for every row | Divided once, then only coloured |
| Tab bar | Drew the whole bar again for every frame of the sliding pill | Two layers |

### Measuring it again

`:benchmark` is a separate app that drives a release build through the journeys in `Journey.kt` with Macrobenchmark and reads each action out of the system trace. The host scripts put the data in place, stop the clock at the same afternoon and choose how far Android has compiled the app. They **replace the app and its data**, and refuse anything but an emulator that allows `adb root`. The journeys log workouts and food, so they refuse to run when something else starts them.

```sh
python3 tooling/performance/fixture.py --output /tmp/years --size years --one-file
(cd openfactor && ./gradlew :benchmark:assembleDebug)
python3 tooling/performance/measure.py --serial emulator-5554 --fixture /tmp/years --apk before.apk --out b1.json
python3 tooling/performance/measure.py --serial emulator-5554 --fixture /tmp/years --apk after.apk --out a1.json
python3 tooling/performance/compare.py --before b1.json b2.json --after a1.json a2.json
```

Take turns between the two builds (before, after, after, before), build nothing meanwhile, and use signed release builds: a debug build says little about what a person feels. `compare.py` calls a difference one only when the middle halves of the runs don't overlap and it is at least 5%.

| Measurement | Meaning |
| --- | --- |
| `usableMs` | From the start of the launch until the app reports a page with its data and the exercise list |
| `…ResponseMs` | From the touch reaching the app until its next frame is ready |
| `…LongestFrameMs` | The longest single frame of the action |
| `…MainMs` | All the work of the main thread for the action |
| `…LateMs` | By how much its frames together missed 60 Hz |

Waiting for the render thread is left out, because an emulator draws in software. `--state updated` is the app right after an update, `night` after the first night on a charger, `settled` the most Android can ever compile.

### The app's own profile

`app/src/main/baseline-prof.txt` names the classes the journeys use, so Android compiles them in the first night after an update rather than after days of use. An APK from GitHub gets no cloud profile, so this is the only one it has. Record it again when the main pages change a lot:

```sh
(cd openfactor && ./gradlew :benchmark:assembleDebug :app:assembleRelease -PopenfactorReadableCode=true)  # then sign the APK
python3 tooling/performance/record_profile.py --serial emulator-5554 --fixture /tmp/years --apk readable.apk
```

### Left as it is

- **Weigh-ins stay in the snapshot.** 2,000 of them are most of its 195 KB, which Android parses as XML at every start. Moving them to a file of their own would shorten the launch a little more, and would be another change of the storage format.
- **Starting a workout** answers sooner, but its longest frame is still 35 ms: the whole logger is composed at once. Food search (24 ms) and Exercises (23 ms) are next.
- **Pages are built when they are opened.** Keeping the four tabs alive would make switching nearly free, at the price of memory and of work for pages nobody looks at.
- **Not measured:** a physical phone, the battery, 90 and 120 Hz screens, video, live AI requests and a sync server.

## 0.7.0 release hardening

The focused working-tree checks below were not the full CI matrix. The later full source CI exposed a large-backup OOM at a 192 MiB heap and a compact-screen import-entry failure. Release hardening streams workout JSON during export, decodes already-parsed backup metadata directly, and reserves the larger keyboard/navigation obstruction rather than both. The entry test verifies its real tap clears navigation, and a 320×560dp/1.4×-type layout test checks both actions and final-target scrolling. These fixes retain the dataset and safety assertions rather than enlarging the heap or skipping the checks. Final artifact and verification scope are recorded in [0.7.0 release notes](releases/v0.7.0.md).

## Changes in the initial working-tree pass

- Dashboard customization caches decoded draft state, option labels and metadata. Body-metric choices no longer construct chart series or traverse saved readings. Exercise search runs on a background dispatcher and reuses the library search index.
- Customization uses compact section cards, one Edit action per section, checkbox selection, and contextual reorder/remove menus instead of two arrow controls beside every row. Save applies the draft; Back discards it; the draft survives recreation.
- The Workout home weekly card emphasizes recorded working sets, labels its calendar range, and links the whole card to History. It has no invented progress percentage or decorative chart.
- Weekly/monthly summaries group workouts by date once. Exercise tiles share one count index instead of rescanning all recorded sets for each tile. History cards reuse the existing catalog map. Weight means use a sliding seven-calendar-day window instead of rescanning all readings for every date.
- Completed history lives outside the small synchronous live-workout snapshot. Unchanged history is not serialized or rewritten for every typed digit. Finishing a workout, including an optional template, is one durable update performed off the UI thread, with a visible saving state and retry error.
- The bounded backup metadata budget includes object overhead, not just file bytes. Its old 10,000,000-unit ceiling rejected the 2,000-workout fixture; a 64 MiB budget now supports this round trip while retaining node, depth, string/token and total-file checks. Large-backup preparation and export/reimport are device-tested. This does not make arbitrarily large fixtures importable.

These are specific bottleneck fixes, not a claim that every screen is universally fast. First load, the first legacy-history migration, history edits, and large full backup operations still scale with the amount of data. Physical-device frame pacing and release-build startup benchmarks remain separate work.

## Storage safety and compatibility

`WorkoutStore` writes compact live data to its existing private preferences. Nonempty history is stored as compact JSON arrays in `files/workout-history/<preferences-name-sha256>/<sha256>.json`, and food entries in one such file per month beside them. The small internal snapshot references them with `storageHistory` and `storageFood`.

A long history is divided into files of up to 32 workouts (`HistoryPieces`), newest first, so finishing a workout or correcting one rewrites one or two small files instead of years of training. `storageHistory` is then a list of digests, and `storageHistoryChecksum` is one digest over that list, so a list that lost an entry never passes for a shorter history. A history that fits one file is still referenced by a single digest, as every version since 0.7 reads it. A longer history that an earlier version kept in one file opens as it is and is divided the first time one of its workouts changes. Versions up to 0.22.1 cannot read the divided form, which matters only for a downgrade that keeps private data; Android does not allow one for a release. Exports and backups are unchanged.

1. What changed is written with Android `AtomicFile` before committing the referencing live snapshot. Unchanged pieces and months reuse their file. When the workouts change, each piece that is kept is read and checked first, together with its copy, and written again if it was damaged meanwhile, as the single file always was. Months of food are only checked when the app opens. Restoring a backup reuses nothing: it writes every file again. Because nothing rewrites the files of past years any more, each file of workouts has a copy in `<preferences-name-sha256>-copies`, written with it or, for a history from an earlier version, the first time its workouts change. It is read when the file itself is missing or damaged, and the next save then repairs the file. Where a file that the checkpoint shares can have no copy, the whole history is written once more in a file of its own, as versions up to 0.22.1 did. Neither ever stands in the way of saving: a save or a checkpoint that a nearly full phone refuses is tried again after everything that is only there for safety was removed, and it is written again with the next change of the workouts, or with the first save that finds more than 64 MB free. A write that was cut short before Android 11 leaves only the file's backup, which is read, exported and removed like the file itself.
2. Loads verify the checksum of every archive. Missing or damaged archives do not silently turn into empty history, and neither does a snapshot whose list of archives is empty or incomplete: `StorageRecoverySnapshot.salvage` puts together what is left: the newest readable settings, every workout and month of food that can still be read, and from the startup checkpoint what the newer snapshot lost. A complete checkpoint never hides newer records. It is used alone only when the newer snapshot cannot be read at all. A checkpoint from before a backup was restored is another history: it is never mixed in, and takes over only when no workout of the restored one can be read. Whichever of the two is not shown in full is kept for export. The originals are preserved.
3. Current and last-good checkpoint archives remain available. Obsolete unreferenced archives are pruned after a successful live commit; pruning is suppressed while preserved recovery payloads exist.
4. Recovery ZIPs retain exact original snapshot strings plus archived history bytes, including damaged bytes, for investigation. An export that cannot read one of the files, or cannot list them, fails, because the originals are removed once it succeeds. A recovery ZIP is not a normal restorable backup.
5. Old self-contained inline storage remains readable and migrates on the next save. Public exports/backups still include all history and contain no private archive references. An internal preferences snapshot alone is deliberately rejected as a restore backup.
6. Typed set values are the only deferred writes. An edit that changes only a set's weight, reps, assistance, duration or distance publishes immediately and is written on a worker at most `TYPED_SAVE_DELAY_MS` (250 ms) after the first digit of a burst. Each write stores the newest accepted state, so an older queued value can never overwrite a newer save. Everything else is committed before the UI publishes it, exactly as before: completion, set kind, RIR, adding or removing sets and exercises, finishing, restore and settings. Pending values are flushed on `MainActivity.onPause` and `WorkoutViewModel.onCleared`. They are also flushed by any synchronous save, such as completing the set. A failed deferred write stays pending and is retried. The only new exposure is that a hard crash or kill without `onPause` can lose at most the last 250 ms of typed digits for a set.
7. The snapshot read at a start becomes the last-good checkpoint before the app shows what was read (`WorkoutStore.load`). On a full phone that refuses the checkpoint, no archive and no photo is removed and the next save tries again. A snapshot or a switch to synced storage that Android could not write is undone in memory too, so nothing that was refused is opened or built upon. An interrupted connection to a sync server doesn't count as one until that switch is on disk.

Export a normal backup before moving an installation. Copying only `shared_prefs/open_factor.xml` is no longer a complete private-data copy. For disposable smoke tests, `tooling/storage_snapshot.py` resolves and verifies both inline and archived storage. Tools that replace an installation must preserve **all** its private files or use a disposable app; a raw XML-only restore is insufficient.

## Generate a large test backup

```sh
mkdir -p /tmp/open-factor-performance
python3 -I tooling/generate_workout_fixture.py \
  --output /tmp/open-factor-performance/synthetic-2000-workouts.json \
  --workouts 2000 --exercises 6 --sets 4 --seed 21 --end-date 2026-10-29
```

This creates 2,000 completed workouts, **48,000 working sets plus 12,000 warmups**, 2,000 dated weight readings, and a template. Exercises use real bundled catalog IDs; all training values and notes are explicitly synthetic. Generation is deterministic and refuses to overwrite an existing file. Limits prevent accidentally creating more than one million set rows.

The tool does **not** install, inject, or import anything. Use Settings → Restore backup in a **disposable test installation** to load the file. Restoration replaces the destination's saved data. Never load it into a personal installation without first exporting and verifying a full backup.

A generated 2,000-workout example was checked locally at `/tmp/open-factor-performance/synthetic-2000-workouts.json` (11,323,980 bytes). Generated personal/test backups stay out of Git.

## Isolated verification package

A signed release may reject a debug APK with `INSTALL_FAILED_UPDATE_INCOMPATIBLE`. Do not uninstall it to make a test pass. Use a separate package:

```sh
./openfactor/gradlew -p openfactor :app:assembleDebug \
  -PopenfactorMediaMode=source -PopenfactorVerificationBuild=true
```

This opt-in **debug-only** setting builds `org.openfactor.app.verification`, labeled Open Factor Verification, without changing the normal production package or release signing. It has separate data and can coexist with an installed release.

## Automated checks

```sh
python3 -I -m unittest discover -s tooling -p 'test_*.py' -v
./openfactor/gradlew -p openfactor :app:testDebugUnitTest :app:lintDebug \
  :app:assembleDebugAndroidTest -PopenfactorMediaMode=source

# Choose an emulator not owned by another automation session.
ANDROID_SERIAL=<disposable-emulator> ./openfactor/gradlew -p openfactor \
  :app:connectedDebugAndroidTest -PopenfactorVerificationBuild=true \
  -PopenfactorMediaMode=source \
  -Pandroid.testInstrumentationRunnerArguments.class=org.openfactor.app.LargeBackupTest,org.openfactor.app.ProgressPhotoStorageTest,org.openfactor.app.DashboardCustomizationTest,org.openfactor.app.WorkoutHistoryArchiveTest,org.openfactor.app.StorageRecoveryTest,org.openfactor.app.PreferenceStorageTest,org.openfactor.app.TemplateStorageTest,org.openfactor.app.TrainingFlowTest,org.openfactor.app.QuickWorkoutJourneyTest,org.openfactor.app.PastWorkoutEditJourneyTest,org.openfactor.app.RecompositionBudgetTest,org.openfactor.app.AdvancedLoggerStorageTest,org.openfactor.app.WorkoutEffortJourneyTest
```

`LargeTrainingDataTest` covers 5,000 workouts / 120,000 working sets, 20,000 weight readings, duplicate identities, future records, warmups, incomplete sets, compact backup round trips and metadata-only customization. Its timings are JVM diagnostics, not Android frame-time measurements. Device tests use an isolated 1,000-workout / 20,000-set store and verify that logger edits leave the history archive unchanged, as well as migration, pruning, missing/corrupt archives, startup recovery, and self-contained backup semantics. Timing thresholds are deliberately not CI assertions.

## Local verification, 2026-10-29

- Final normal-package source-mode debug and optimized unsigned release builds, Android-test compilation and lint completed. All **213 JVM tests passed with zero skips**, including the explicitly supplied workbook; lint had no errors and existing warnings remain. R8/resource shrinking completed for the release build, but that unsigned artifact was not installed or published.
- Seven Python fixture/resolver tests passed; all 26 Python tooling files parsed successfully.
- API 35: 18 focused customization/storage/training tests passed. Two additional existing UI-automation journeys could not run on that emulator because another session owned its automation connection (`UiAutomationService ... already registered`, then `DEVICE_IN_USE`). That session was left alone.
- The final separate API 26 run passed **28/28 focused tests**, including full first-workout logging/finish/history, saved-workout editing, native spreadsheet parsing/footer clearance, a 2,000-workout backup prepare/export/reimport round trip, bounded-reader rejection, progress-photo regressions, and concurrent store reads during archive pruning. Snapshot reads and pruning are serialized across store instances for the same preferences. The verification package, not the installed release, was used. The synthetic verification installation was disposable and removed before the final test run; no personal/release installation was uninstalled.
- On the API 35 debug emulator, the 1,000-workout test recorded five live saves at about **1.1–1.3 ms** with a **1,817-byte live snapshot**; the unchanged compact history archive was **2,424,031 bytes**. The initial archive save was about **319 ms**. These are sampled synchronous storage-operation durations on one emulator, not p95 frame times, physical-device results, or a measured old-APK/new-APK comparison.
- Native manual inspection covered Workout home and dashboard customization in dark theme on API 26. The supplied Outlift workbook was selected through the real Android document picker, previewed as three programs / 15 days, and cancelled. Matching with the actual catalog reported 44 source names, 33 requiring explicit choices; no full real-catalog Outlift append was claimed. The import footer clearance was corrected and device-tested. A Compose device test also checked the weekly card at 1.4 font scale in light theme.
- The generated JSON backup was then restored through the normal picker/confirmation flow **only into `org.openfactor.app.verification`**. A private-storage read verified all 2,000 workouts, 48,000 working sets, 12,000 warmups and 2,000 weight readings, with history archived. Workout home and a scrolling history were inspected natively. This is an operational large-data UI check, not a frame-time benchmark. Full accessibility certification, tablets, every locale and physical devices are not claimed.

Local XML/log/capture receipts are in ignored `inspection/performance-2026-10-29/`. They are working-tree checks, not a new published release's verification record.

## Repository cleanup scope

Removed 1,664 tracked legacy entries (71,093,391 file bytes, plus four empty gitlink folders): the unrelated upstream Compose/Android/iOS media-player targets, bundled player AARs and ratings assets, Stremio developer docs, root legacy Gradle configuration/wrapper, obsolete iOS/store/release scripts, and eleven legacy build/intake workflows. This includes the upstream auto-close/triage and strict PR-policy automation; old media-player issue forms and release links were replaced with Open Factor Android forms. The unreachable old `WorkoutScreen`/calendar implementation was removed from the active Android source.

Open Factor's Gradle project, media backend, active CI, catalog and licensed assets, release/verification tooling, tests, license, attribution and historical Open Factor evidence remain. Operator-supplied `.amp/` media and private inspection files were **not** purged. This is verified dead-target cleanup, not a claim that every unused symbol or local cache has been exhaustively eliminated.
