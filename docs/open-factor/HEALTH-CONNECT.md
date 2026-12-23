# Health Connect

Open Factor does two separate things with Health Connect: it **reads** weight, scale body fat and steps, and, only if you turn it on, it **shares** the food you log. Each has its own switch and its own Android permissions. Allowing one never turns on the other.

Open Factor reads weight, scale body fat and daily steps from the device's Health Connect store. Settings → Health Connect has one primary action, and the first run has a page of its own (see [First run](ONBOARDING.md)). In Settings it is **Connect Health Connect** before access is allowed, and **Sync now** afterward. Android's own consent screen opens directly. Allowing access continues immediately into a real provider read and a durable local save; a second transfer tap or an extra confirmation dialog is not required.

The access icon opens Android's Health Connect settings. Denial, partial grants, provider unavailability and save failures have explicit states. Health Connect is built into Android 14 and newer. Android 9–13 need the provider app; Android 8 can run Open Factor but cannot use Health Connect. The setup action opens the provider's Google Play listing when installation or an update is required.

## In the first run

The Health Connect page offers up to three choices, each off until touched: **Weight and steps**, **Workouts** and **Food**. The last two appear for the halves someone chose to log. Skipping them, refusing access or leaving halfway never holds up setup.

| Situation | What the page does |
| --- | --- |
| Available | Touching a choice opens Android's consent for that choice only |
| Allowed and saved | The plane fills and shows the newest weight and steps. Consent alone does not fill it |
| Only a part allowed | Shows what came, says what is off, and touching it asks for the rest |
| Nothing from the last 30 days | Says it is connected and that nothing was found |
| Refused | Says so. Touching it asks again. After two refusals Android no longer shows the question, so its settings open instead; access given there connects on return |
| Reading or saving failed | Says which. Touching it tries again without another consent |
| Android 9–13 without the provider | One choice that opens Google Play. Sharing appears once it is installed |
| Android 8 | The page is left out |
| Already connected, from Review setup | Shows the last saved readings at once |
| App closed by Android during consent | Opens on the same page and finishes connecting |

## Read categories

| Category | Provider operation | Local result |
| --- | --- | --- |
| Weight | Paged `WeightRecord` reads | Dated scale readings and weight charts |
| Scale body fat | Paged `BodyFatRecord` reads, when weight access is also allowed | Body-fat percentage on the matching dated scale reading |
| Steps | `aggregateGroupByPeriod` and paged `StepsRecord` reads | Dated step snapshot and dashboard steps |

Reading requests only `READ_WEIGHT`, `READ_BODY_FAT` and `READ_STEPS`. Partial access still syncs the allowed useful categories: weight can sync without body-fat permission, and steps can sync without weight permission. Body fat alone cannot create a fictitious weight reading. The app does not prompt again merely because another category was declined; the access icon lets the user change that choice.

Each sync checks live grants before reading. The normal window is the last 30 calendar days including today, within Health Connect's default historical access. No extra history or background-read permission is requested.

## Mapping and persistence

Each reading is dated by its own recorded zone offset, falling back to the device time zone only when the provider has no offset. A later device time-zone change therefore cannot move an already imported reading to another date. The provider read range is widened by two days on each side so offset-dated readings at the window edges are seen. Readings whose own date falls outside the 30-day window are dropped. For each calendar date, the latest valid external-origin weight is selected. Zero or unusable weights cannot replace a valid sample or break the whole sync. Scale body fat uses the latest available reading on that date and retains the existing one-decimal rounding policy. A fat-only date does not create a weight record. Imported records retain a Health Connect source marker.

Manual weight dates take priority. Each imported reading's local ID is derived from its provider record ID (`healthconnect:<id>`). Readings without one fall back to their origin, instant and value. Re-importing the same provider reading replaces the earlier copy, including a copy that an older version filed under a different date. It never duplicates a reading the user edited into their own entry. Older imports without a provider-derived ID are upgraded to one the next time their date is synced. A repeated import of a reading without such an ID updates the imported date while retaining its local ID.

Deleting an imported reading records a tombstone in `HealthConnectSyncState.deletedWeights` so the next sync cannot bring it back. Provider-derived IDs suppress exactly that reading, so a newer reading from the same source on that date still imports. Tombstones for readings imported before provider IDs were kept suppress that source's date instead. Tombstones survive syncs and complete backups. Older backups without the field decode with no tombstones. A sync discards tombstones dated more than two days before its window, since no sync can read them again. Deleting a manual reading is unchanged. Workouts, photos and body measurements are unaffected. The weight merge and the dated step snapshot are saved in one app-store update, after all selected provider reads succeed. A failed or revoked read cannot produce a partially saved snapshot.

Steps start with Health Connect’s daily aggregate and source priority. Open Factor also reads paged step intervals locally to check for overlapping apps such as Fitbit and Samsung Health. Where intervals overlap it estimates the highest concurrent step rate, assuming steps are evenly spread within each record. Solo intervals still count. This check can lower but never raise the provider total, and skips days with incomplete raw coverage. Only the daily totals are saved. No hard-coded source package filter excludes phone or wearable data, including newer device-specific step origins. An absent aggregate is an unknown reading; it is not turned into an invented zero. A provider-returned zero remains a valid reading.

The dashboard shows actual daily steps in an interactive 7/30-day bar chart with date selection, observed-day total/average/best values and a sync timestamp. Unknown dates are gaps; a measured zero has a distinct mark.

`AppData.healthConnect` stores `HealthConnectSyncState`: the last successful sync time, its date range, granted categories at that sync, weight-reading count, `dailySteps` and the `deletedWeights` tombstones. It is part of complete backups and survives process recreation. It records a dated successful snapshot, not a promise that access is still granted now.

## Foreground refresh

After an explicit successful connection, `HealthConnectForegroundSync` refreshes once on every foreground visit, even if the last successful sync was seconds ago. Pause cancels an in-flight read and resets the visit gate; resume can retry. Recomposition cannot launch another read in the same visit. It never opens a permission prompt, schedules a background worker or writes readings to the health provider.

Opening the explicit Health Connect panel in Settings suppresses the foreground controller, so it cannot compete with the panel's sync. Leaving the app cancels an in-flight read; returning can retry that interrupted attempt. Revocation or a provider error keeps the last successful data and timestamp unchanged. The panel's explicit Sync action provides visible recovery.

## Sharing workouts and food

The first run offers sharing, and Settings → Health Connect has two switches, **Share workouts** and **Share food**. Both are off by default, and each asks Android for one permission of its own: `WRITE_EXERCISE` or `WRITE_NUTRITION`. Open Factor does not ask to read workouts or nutrition from other apps. The food switch is there once the food log is on.

**A workout** becomes one `ExerciseSessionRecord` when you finish it: its name, start time and length. The length is the one Open Factor shows, so time spent paused comes off the end. It is strength training when a completed set has reps or weight. If there is only time or distance it could be a run or a plank, so it goes in as "other workout". Some things are left out on purpose:

- **Calories burned.** Open Factor does not measure them and will not guess.
- **Exercises, sets, reps and weights.** Health Connect wants a start and end time for each set. Open Factor does not record those times, so any it sent would be made up.
- **Your notes.** They are personal.

Workouts with no completed set or no known length are not shared.

**A food** becomes one `NutritionRecord` with its name, meal type, energy, protein, carbohydrate and fat, and fibre, sugar, saturated fat, sodium, calcium and iron when the food gives them. **A nutrient the food does not know is left unset, never written as zero.** A quick entry with only calories shares only calories. A food logged on its own day carries the time it was logged; one filled in later carries the usual hour of its meal.

Both follow the same rules:

| Situation | What happens |
| --- | --- |
| Logged before sharing was on | Not shared. Sharing starts with today. **Share N earlier workouts too** (or foods) sends the rest, only when tapped |
| Edited, removed or brought back with Undo | The record is replaced, deleted or added again |
| Backup restored, history downloaded from your server, or synced twice | Records follow what is in the app. Nothing is written twice |
| Sharing turned off | Nothing more is written. What was shared stays, and **Remove them from Health Connect** deletes it |
| Permission taken away | Sharing pauses and the panel says so. What is saved in the app is not affected |
| Provider missing, busy or failing | Everything is saved here first. Sharing tries again after the next change or when you come back to the app |
| App uninstalled or its storage cleared, then sharing turned on again | Records this app wrote before are cleared first, then today's are written |

If you use the same Open Factor server on two phones and share workouts from both, each phone writes to its own Health Connect. An app that collects from both phones may then show a workout twice, so share from one.

If the app had to open an earlier or incomplete copy of the log, missing entries are not deletions. They stay protected across restarts, even after the recovery notice is dismissed or the originals are exported. A record seen again follows ordinary edits and removals. A successful replacement restore reconciles the whole log. Hiding the Food tab does not change sharing permissions or hide the controls for an existing share.

Records use the ID `open-factor:workout:<id>` or `open-factor:food:<entry>` in `clientRecordId` with a rising `clientRecordVersion`, so Health Connect itself replaces an earlier copy. Health Connect lets an app change or delete only records it wrote, and Open Factor asks for nothing else.

`ShareLedger` remembers what was shared, as a mark for each item, with one ledger for workouts and one for food. It lives in the device's no-backup storage because it describes this device's Health Connect, not the person's data. A mark is written as pending before the record is sent, so a crash in between leads to a repeat of the same record and not to a lost one. `HealthSharer` does the work one change at a time, in batches of 500, while the app is open. There is no background worker, so something saved seconds before the app is closed is shared on the next visit.

## Privacy

Health readings stay in Open Factor's device-local store and backups. Shared workouts and food go only to Health Connect on the same phone, where the person decides which apps may read them. None of it is sent to the exercise video service. The application has Internet access for exercise demonstrations; the older statement that Open Factor has no Internet permission is obsolete. Revoking Health Connect access does not delete records already imported into Open Factor, and Open Factor never changes or deletes records that other apps wrote.

The earlier export helper for body readings remains pure compatibility code, with unit coverage. The app does not call it.

## Verification

Unit coverage checks partial grants, paged scale reads, aggregate step requests without origin filtering, missing versus zero readings, live revocation, failed combined reads, manual-data precedence, stable IDs, backup round trips and malformed snapshots. They also cover recorded-offset dating across a device time-zone change, provider-ID re-import replacement, deletion tombstones (`HealthConnectDeletedWeightTest`) and their backward-compatible decoding. Foreground gate tests cover initial consent, panel exclusion, repeated recomposition, recent-snapshot refresh on a new visit and cancellation/retry boundaries.

`HealthReadingTest` covers asking, refusing, partly allowing, retrying, a failed read or save, a missing provider and an answer that arrives after the app was closed. `HealthStepJourneyTest` shows the first-run page in each of those states on a device.

`HealthConnectProviderTest.oneButtonUiImportMatchesExternalProviderAndSurvivesReload` is an opt-in integration test. It requires a separate fixture app or the official Health Connect Toolbox to write known records to the **real Android Health Connect provider**, then the normal Open Factor Connect button and Android permission UI to import them. The test first asserts that this visible one-button flow already saved the external-origin reading and daily steps. It then reads the actual provider again and verifies idempotent persistence through a new store instance. It does not inject an app-local success result or present synthetic fixture records as a person's real health history.

Root's isolated `healthFixture` module is not a production app dependency. With the app and test APKs installed, an example targeted runner invocation is:

```sh
adb shell am instrument -w \
  -e class org.openfactor.app.HealthConnectProviderTest \
  -e healthProviderFixture true \
  -e healthFixtureOrigin org.openfactor.healthfixture \
  -e healthFixtureDate YYYY-MM-DD \
  -e healthFixtureWeightKg 72.6 \
  -e healthFixtureBodyFat 19.0 \
  -e healthFixtureSteps 4321 \
  org.openfactor.app.test/androidx.test.runner.AndroidJUnitRunner
```

Use the device's fixture date in place of `YYYY-MM-DD`, and complete native consent plus the one-button import first. Normal source CI skips this opt-in test when no provider fixture is supplied. Unit tests or an unavailable-provider state alone are not evidence that a real provider transfer succeeded. Final release evidence must state which provider and device configuration were actually exercised.

`FoodSharingTest`, `WorkoutSharingTest`, `FoodSharerTest` and `WorkoutSharerTest` cover the plan and the writer: edits, removals, undo, restore, unknown values, partial and revoked access, crashes between steps and repeated syncs. `FoodSharingProviderTest` and `WorkoutSharingProviderTest` run the same writer against the **real** provider: they write more than 600 records, edit, delete, restore and repeat them, and check that nothing is there twice. They are opt-in, need Android 14 or newer, and remove what they wrote:

```sh
adb shell pm grant org.openfactor.app android.permission.health.WRITE_NUTRITION
adb shell pm grant org.openfactor.app android.permission.health.WRITE_EXERCISE
adb shell am instrument -w \
  -e class org.openfactor.app.FoodSharingProviderTest,org.openfactor.app.WorkoutSharingProviderTest \
  -e healthFoodSharing true -e healthWorkoutSharing true \
  org.openfactor.app.test/androidx.test.runner.AndroidJUnitRunner
```

The `healthFixture` app also has **Read today's food** and **Read today's workouts**, which show what another app sees once it may read them.

Implementation follows the official [Health Connect setup and permissions guide](https://developer.android.com/health-and-fitness/health-connect/get-started), [aggregate-data guide](https://developer.android.com/health-and-fitness/health-connect/aggregate-data), and [Health Connect Toolbox testing guide](https://developer.android.com/health-and-fitness/health-connect/test/health-connect-toolbox).
