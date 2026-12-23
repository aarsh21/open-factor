# Local progress photos

The retained `source/07-photos` capture shows a date, Front/Side/Back slots,
Save, dismiss, and delete controls. The body-data tour also shows the photo-entry
destination. Attachment selection, source saving, populated history, and deletion
outcomes were not captured. The local behavior below is an adaptation, not a
claim of recovered source Save semantics.

The editor uses a compact bottom sheet with a centered date and title, labeled
square slots, dashed empty borders, and Save below the slots. Populated slots
show replacement and removal controls. Previews fit the original image without
cropping it. The date header opens a separate date input with calendar selection.

The tour shows Photos over the Levels page around 100 seconds and dismissal
to that same page around 107.5 seconds. Local quick-log photo and measurement
sheets keep their calling screen behind them and return there on dismissal.
History edits keep Body data behind them and return to that history. Save still
opens local Body data history; the source Save destination is unobserved.

## Where photos are logged

The Dashboard has one line, **Progress photos**, with the day of the last one. It
and + → Photos both open Body data → Photos. No photo is shown on the Dashboard.
Customize dashboard turns the line off.

On that page **Today** stands first with a place for Front, Side and Back. An empty
place opens the camera for that pose. The photo is saved to today's record as soon as
it is taken, and Undo takes out only that photo. Leaving the camera without a photo
changes nothing and leaves nothing open. If saving fails, the camera's file is kept
and **Try again** saves it; only **Discard photo** lets it go. A pose hidden in Data visibility has no place.

The sheet is for everything else: a saved day's date, notes, replacements and
deletion, and, from the button at the top of the page, photos from the library or
for another day. In the sheet nothing changes until Save.

## Record and storage policy

Each record needs at least one of the three views. Same-day records coexist by
stable ID. Reopening permits a date change, replacement, individual-slot removal,
full-image viewing, and confirmed record deletion. Save applies edits. Close,
Back, an outside tap, or a downward sheet drag discards unsaved changes.
Cancelling the Android camera or document picker does not change a slot. Optional notes are saved with the record, included in complete backups and restored on edit. Older photo records without notes remain readable.

Data visibility hides individual editor slots, not saved photos. Hidden slots
keep their hashes when another slot or the date changes. History and complete
backups still include every saved pose and its original bytes. Visible slots keep
their three-column size. If all slots are hidden, the editor explains the setting
and still permits a date-only edit of an existing record. These responsive
layouts are local adaptations; the hidden-slot source layout is unobserved.

Opening the page or the sheet never launches the camera. The native
camera writes a full-resolution image into a narrowly shared private cache URI;
returning with a successful capture imports those exact bytes into private photo
storage. In the sheet, each visible pose has a camera
action; its options menu can choose or replace an existing image through the
Android document picker, or remove an attachment. Cancel leaves saved records
unchanged. Without a camera, the page says so and the library remains. The app
declares the camera permission for its barcode scanner, so Android asks for it here
too. No storage permission is requested.

Temporary captures are separate from permanent originals. Cancellation, failed
image validation and a successful import remove the temporary file. Pending
capture identity, ready state and its selected pose survive activity recreation.
An interrupted import can replay from the retained camera output; that output
is consumed only after the reference reaches the saved record, or the sheet's saveable state.
Hidden poses cannot be selected for capture. Files left
by an interrupted process expire after one day when another capture begins.
The camera receives access only to its temporary output URI. Original images
are never saved to the public gallery by Open Factor.

Editing or cropping the image itself, comparison tools, charts, and trend or
visual-fat calculations are not implemented.

Attachments are copied into the app's private `noBackupFilesDir/progress-photos`
directory, named by SHA-256. Records contain hashes, not document URIs or source
paths. Reopening therefore does not need a retained URI permission or the source
file. Original bytes, orientation metadata, and other embedded metadata are
preserved. Nothing is added to the public gallery, and no Internet or storage
permission is requested. Exercise assets are untouched.

Removing a slot takes effect on Save. Cancelling an edit retains its saved
images. Unreferenced imports are cleaned when leaving or opening a photo editor;
replaced/deleted images are removed after the record update succeeds. A shared
image remains while any saved record references it. Process interruption can
leave an unreferenced private import until the next editor cleanup. Saved
records and their files remain durable.

## Complete JSON backup

Export backup includes photo records and a `photoAssets` object mapping hashes
to Base64 original bytes. Image bytes stream to the chosen document instead of
collecting every attachment in memory. The normal private app-data JSON contains
only references. Backups include original image metadata and can contain
sensitive images, so the UI tells the user to keep the exported file private.

Restore stages and verifies every attachment, hash, image, and record before
showing confirmation. Missing, corrupt, duplicate, unreferenced, or invalid
attachments reject the whole backup without changing saved training or photos.
Confirmation installs verified images before replacing app data; Cancel removes
the staged copies. Restoring an older backup without photos removes current
photo records and their unreferenced private files, after the explicit warning.

Local safety limits are 20 MiB and 100 megapixels per image, 1 GiB of JSON backup
text, and a bounded metadata allocation budget. These are implementation limits,
not source restrictions. Export applies the same metadata budget as restore and
rejects an oversized backup rather than writing one the app cannot reopen.

## Reproduce the checks

Build from `openfactor/` with `:app:testDebugUnitTest`, `:app:lintDebug`,
`:app:assembleDebug`, and `:app:assembleDebugAndroidTest`. Install both APKs on an
explicitly disposable emulator, then run the Android tests and the photo smoke:

```sh
adb -s emulator-5582 shell am instrument -w \
  org.openfactor.app.test/androidx.test.runner.AndroidJUnitRunner
python tooling/android_photo_sheet_smoke.py --serial emulator-5582 \
  --output .amp/in/artifacts/photo-sheet/ui
```

The older `android_progress_photos_smoke.py` still requires an empty photo
history. It now opens Change photo date, types the date and uses Apply date.
Its final shortcut-dismissal check expects the Dashboard caller, then reopens
Body data to check the saved photo history.

The photo-sheet smoke preserves existing photos. It checks the compact square
slots, invalid dates, picker Cancel, three attachments, full-image reopen after
source deletion, replacement, removal, and all four dismissal paths. The flow
also checks draft recreation at 1.3× text, complete native export and restore,
rejected invalid backups, confirmation Cancel, deletion, and process restart.
Quick-log photo and Full Body checks cover caller return from Settings, Workout,
Exercises, and Dashboard. Both editors exercise Close, Back, outside taps, and
handle drags. Full Body outside taps require a reachable 48 dp strip below
system insets at normal and 1.3× text size.
The script leaves one synthetic photo record and restores prior network and
font settings. Existing training, weights, measurements, and original private
photo bytes remain unchanged. Keep app data, screenshots, and private source
evidence out of Git.

## Remaining source parity

The exact source pose icons are not bundled; the empty slots use a standard
Material person icon. Source attachment selection, populated history, source
save and deletion outcomes, and same-day policy remain unobserved. Local date
dialogs, typography, responsive spacing, privacy copy, and populated-slot actions
are adaptations. Native camera capture is a local addition. Crop, comparison, and trend or
visual-fat calculations are not implemented or inferred.
