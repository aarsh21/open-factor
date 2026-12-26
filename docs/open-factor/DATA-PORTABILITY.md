# Scoped export, data visibility, and offline help

**Settings → Back up and export** saves everything in one file: finished workouts
and one in progress, templates, splits and your own exercises; the food log,
your own foods, meals, notes and goals; weight, measurements and steps; original
progress photos; and every setting. **Restore backup** puts all of it back, on
this phone or another. The file is not encrypted. It never holds a sync sign-in
or an AI key.

`BackupCompletenessTest` keeps it whole. It fails when anything saved is missing
from the backup fixture, and the round trip fails when the backup forgets it.
Workouts and foods are written and read one record at a time, so years of them
fit: 2,000 workouts, 12,000 foods and 48 photos are part of the device tests.

**Choose what to include** on the same page writes part of the data, for reading
elsewhere or for another phone. That document has
`format: open-factor-scoped-export` and `formatVersion: 1`, but no
`schemaVersion`, so nothing can take it for a whole backup. Neither filters
saved records by visibility.

## Restoring a part adds, and never empties the app

Restore backup opens such a file as a list of what is in it. **Choose what to
restore** opens the same list for a whole backup, or for a recovery export.
`AppData.restoring` adds the ticked parts in one save, with one Undo:

- A record that is only in the app stays. One that is only in the file is added.
- A record with the same id becomes what it is in the file. The page counts these
  as replaced before anything happens.
- Notes a file leaves out, a goal it does not set and settings it does not name
  stay as they are in the app.
- A workout or template brings the exercises somebody made for it. Without them
  in the file, it keeps their names.
- Photos are only added. A pose that has a picture keeps it.
- Food notes are only added too. A setting the file's version did not have stays.
- A finished workout whose correction is still open is left alone.
- Steps stay within the last 30 days, and a day never loses steps.
- What is in the file and is not taken, such as those photos and older steps, is
  named on the page: somebody may delete the file after reading it.
- A workout in progress and drafts are not touched. With sync on, what was added
  goes up like any other change. Replacing the app still disconnects sync.

Food is written by name for people. Since 0.26 each food record also has
`record`, itself exactly as a backup holds it. Files from before that are put
together from what is readable: the numbers and amounts are right, a recipe comes
back as a food of its own, and logged food counts as an estimate because the file
does not say where its numbers came from. Such a record has no id, so it is told by its
date, meal, moment and name: it never stands beside the one it came from, whichever
file is restored first. Programs from before 0.23 come back as splits. Workout notes, sets by exercise and sets
by muscle need the finished workouts in the same file.

## Recovered controls do not establish executed outcomes

The retained private `feature-tour/indexed/13-data-support.mp4` shows Reset
Tutorials around 8 seconds, Quick export around 26 seconds, Custom export
around 34 seconds, Data visibility around 47 seconds, default body metrics and
photo controls around 52 seconds, and the Period control around 67 seconds.
The retained `phone-media-extraction-2026-10-22/export-options.xml` independently
contains the Quick/Granular tabs, Last 7 Days, and the Quick inclusion summary.
The source export, reset, and visibility save outcomes are unobserved in that
recording. No source phone or account was changed for this implementation.

The retained ARM64 `libapp.so` has SHA-256
`870dbb392efa8658b565303f8a83ffff470115cf79a52535f83ba138876a12b6`.
Its `ExportTimeFrame` references 142430 through 142435 and code at
`0xe1c4a0..0xe1c6c8` establish six labels in order: Last 7 Days, Last 14 Days,
Last 30 Days, This Month, Last Month, and All Time. `ExportMetric` references
142439 through 142466 establish category labels and workout/diet tags, not
successful output contents. Diet-only categories have no local tracking model
and are not offered.

The body visibility builder at `0xf8a86c` groups Scale weight and Visual Body
Fat as defaults, followed by photos, circumference fields, and ratios. The
callback at `0xf8c044` says default metrics cannot be toggled off and suggests
Dashboard customization instead. The local model enforces that rule even when
an imported hidden-key set names a default field. The recorded Period control
was off, but that does not establish its default. Local `showPeriod = false`
is an inactive compatibility policy. Period tracking and ratio views remain
unavailable.

Private evidence and disassembly stay outside Git. Source media is not bundled
or published with this report.

## The analysis format has explicit local policies

`ScopedDataExport.document` writes only selected payload categories. Dated body
records keep their calendar date. Completed history uses each workout's start
date in the recorded device time zone. Boundaries are inclusive:

- Last 7, 14, and 30 Days include today and the preceding 6, 13, and 29 dates.
- This Month starts on the first day and ends today.
- Last Month covers the entire previous calendar month.
- All Time includes every saved date, including future-dated records.

Library and settings categories are current snapshots, not historical versions.
The page starts with everything chosen and All time. **Save to a file** opens
Android's native Save dialog. Cancel or Back does not write an analysis document or
change app records.

Local category mappings are:

| Category | Local contents |
| --- | --- |
| Finished workouts | Dated history, without notes |
| Workout notes | Dated workout and entry notes |
| Sets by exercise | Saved set actuals and targets, not calculated estimates |
| Sets by muscle | Catalog muscle labels and completed, non-warmup set IDs |
| Templates and splits, Your own exercises | Saved definitions |
| Food log | Date, meal, food, amount and every nutrient by name; one nobody stated is `null`, never zero |
| Your own foods and meals | Names, brand, barcode, measures, ingredients and nutrients per 100 g or ml |
| Food goals | Calories, protein, carbs, fat and daily steps; one that is not set is `null`, never zero |
| Weight | Dated weight and scale body fat |
| Measurements | Dated circumference and visual body fat records |
| Steps | The days Health Connect has read, at most the last 30 |
| Profile | Display name, gender, height and weekly workout goal; no setup drafts |
| Workout settings, Exercise settings, Gym equipment | As they are now |

Photos, a workout in progress and unsaved drafts are only in the full backup.

## Unreadable storage is preserved, exportable and restorable

When saved data cannot be read, the exact original snapshot strings are kept as
recovery originals before anything new is saved. If a complete earlier
checkpoint is readable, it is loaded and the notice says recent changes may be
missing. If only a workout history archive is unreadable (it is usually shared
by the saved snapshot and its checkpoint), settings, programs, body data, the
workouts in the other archives and all other records still load. The notice then
says that history could not be read. The app never starts empty over data it could partly read.

While recovery originals exist, workout-history pruning and photo cleanup are
paused, because an original may reference any archive or photo. **Export
original** writes a ZIP. It holds each `original-<sha256>.json`, the
`history/<sha256>.json` archives and the stored photos (`photos/<sha256>`). The
document is opened in truncate mode, and a failed write deletes the partial
document. Only a successfully closed export retires the originals it contains.
Originals preserved after that export stay. **Continue** only hides the notice.
Settings keeps **Export recovery originals** and offers **Discard recovery
originals** behind a confirmation. Once no originals remain, pruning and photo
cleanup resume.

**Restore backup** accepts this ZIP as well as complete JSON backups. It
restores the most recent original whose workout history is present and matches
its checksum. It never restores a damaged history as an empty one. Photos come
from the export, or from this device when an older export did not include them.
Photo references found in neither are dropped. The normal replacement
confirmation still applies. The complete JSON backup format is unchanged.

`WorkoutStore.loadActive()` is a cheap, read-only lookup of the in-progress
workout for receivers. It parses only the primary snapshot's metadata, or the
startup checkpoint's when the primary is unreadable. It never reads the history
archive, writes the checkpoint or flags recovery.

Staging left by a process that died during a restore (`photo-restore/<id>/`) or
a photo attach (`progress-photos/import-*.tmp`) is removed when the photo store
is created. Staging still in use in the same process is never removed.

## Visibility and tutorial dismissal survive complete backup

`Preferences.dataVisibility` contains `hiddenBodyMetrics` and `showPeriod`.
The toggleable keys are the 18 existing `BodyMeasurement.key` values and
`frontPhoto`, `sidePhoto`, and `backPhoto`. `weight`, `bodyFat`, and
`visualBodyFat` always remain visible. Unknown hidden keys reject the backup
before replacement. Legacy schema-1 backups without visibility decode to all
body fields visible. There is no historical migration or schema-version bump.

Consumers filter presentation only. Existing hidden values, photos, saved
Dashboard choices, history, charts, and exports remain intact. Complete backups
retain visibility preferences and original photo attachments.

`Preferences.dismissedTutorials` defaults to an empty set in legacy backups.
The dashboard uses this set for the food invitation. Older backups can still
contain `bodyCharts`. Charts open directly, and their help icon opens About
body charts on request. Viewing help does not change saved preferences.

Knowledge Base & Support works offline. Searchable articles cover complete
backup, replacement restore, scoped exports, visibility, raw charts, workout
logging, file failures, and safe issue reporting. The articles explain this
build's behavior and limits. They do not promise a source support service.

## Validation

The JVM regression covers independently expected category membership, inclusive
leap-year boundaries for all six scopes, local-time workout boundaries, active
versus inactive programs, asymmetric saved actuals, separate notes, unavailable
categories, and explicit complete-backup rejection. Visibility and tutorial
dismissal round-trip through the existing schema, and legacy defaults remain
covered. The existing Android photo-storage regression now restores onto an
empty store and checks hidden preferences, dismissal, restart, and original
attachment bytes.

The guarded combined build passed 57 JVM tests, lint, app assembly, and Android
test APK assembly in 1 minute 20 seconds. It includes the real Settings route
and Body visibility/tutorial consumers. The app APK SHA-256 is
`fd0ae993d7156d56a8c76dd6ff5bcd313b11834266f763234c50c36945f99f37`.
Build logs, eight test reports, and lint results remain in the locally excluded
`.amp/in/artifacts/` directory.

Allocated emulator-5582 acceptance passed with independently expected Quick and
Granular contents. Asymmetric fixtures place records immediately outside and
on both boundaries, retain a saved 0% value, and distinguish the active program
from another saved program. Native checks also passed scoped-file rejection,
hidden measurement and original-byte retention, tutorial dismissal/reopening,
reset and cancellation, and complete SAF backup restoration onto an empty store
followed by process restart. Three distinct synthetic originals ensure photo
checks are not vacuous when incoming records have no photos. The extended
`ProgressPhotoStorageTest` passed separately on Android.

This DocumentsUI version has no separate Cancel or Navigate up action. Back
returns cancellation both before and after a filename edit; neither case saves
a file or changes app records. Reset confirmation has a separate Cancel action,
which also passed. Normal and 1.3x captures were inspected for export selection,
visibility, tutorial review/reset, and offline help with search/no-results.
Additional scrolled captures confirm final switches, instructions, and reset
notes remain reachable above the preserved floating navigation.

The first setup attempt used the wrong installed APK after Android rejected a
different debug certificate. Validation copies were re-signed with the retained
emulator key without uninstalling. Harness corrections use synchronous verified
private-file copies and inspect the disabled button's action node, not its
enabled text child. No app behavior correction was needed during acceptance.
The native app APK SHA-256 is
`fae851e2454840606839515f15a29c80a662665fbbe7b677ade69d6a46397e6d`.

The exact incoming 33,004-byte preference XML and all 12 private original files
were restored byte-for-byte. Font scale is 1.0, Wi-Fi and mobile data are off,
and the original private Body APK was reinstated with SHA-256
`012bddd60a38615df9e183f174f5c1485d3dc06bbc4a7f0da2d20989c63ce34d`.
The app is stopped and the emulator lease is explicitly released. Native logs,
inspected captures, `result.json`, and `handoff.json` stay in locally excluded
artifacts. No source media or private backup is published. Changes are locally
committed and unpushed; the parent owns combined integration.
