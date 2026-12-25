# Splits and templates

A **template** is one workout to repeat: exercises with their sets, reps and rest. A **split** is seven days, each with a template or rest. That is all there is to planning. Programs, with their cycles, drafts and activation, were removed in 0.23.0, because a split already did what people used them for.

## Where they are

**Workout → Templates → Browse** opens one page: your splits, your templates, and the ready-made splits you have not added.

- **New split:** tap a day, then the template for it. The next day is chosen by itself. Without a name it is called after its days, such as "Push / Pull / Legs".
- **Use split** on a ready-made one adds its templates and the split. From then on it is yours to edit.
- **Edit split** also holds **Delete split**. Its templates stay, and Undo brings the split back.
- Deleting a template turns its days into rest. A split with no training days left goes with it. Undo puts all of it back.

**Up next** on Workout follows the split somebody just made or added, and after that the split their last workout belongs to. It moves on when a workout is done, not when a day passes. `UpNext.kt` decides it.

## Programs from older versions

On the first start after the update, and when an older backup is restored, `ProgramsAsSplits.kt` turns every saved program into a split and its days into templates:

- The program that was active becomes the first split, and its next workout is up next.
- Targets that change from week to week cannot be kept as targets. The first week it is not skipped is used, and every week is written into the exercise's note, with reps in reserve and rest where it differs. So are sets that ask for different reps. Weeks that ask for the same share a line.
- A program longer than seven days gives up its rest days first. If it is still too long, the rest becomes a second split, "Name 2". Each of them starts over by itself.
- An unfinished program draft is converted like a saved one. Unsaved changes to a saved program become a second split, "Name (draft)".
- Deload weeks and the gym of a day have no place in a template and are not carried over.
- An exercise that every week skips is left out. A day with more than 100 exercises becomes more than one template.
- The program itself stays in the data and in backups, marked as converted, so deleting its split does not bring it back.
- Workouts in History keep their names, sets and the identity of the program they came from.

The models and their reader stay in `features/programs` so that old data and old backups can always be opened.
