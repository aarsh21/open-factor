# Splits and templates

A **template** is one workout to repeat: exercises with their sets, reps and rest. A **split** is seven days, each with a template or rest. That is all there is to planning. Programs, with their cycles, drafts and activation, were removed in 0.23.0, because a split already did what people used them for.

## Where they are

**Workout → Templates → Browse** opens one page: your splits, your templates, and the ready-made splits you have not added.

- **New split:** tap a day, then the template for it. The next day is chosen by itself. Without a name it is called after its days, such as "Push / Pull / Legs".
- **Use split** on a ready-made one adds its templates and the split. From then on it is yours to edit.
- **Edit split** also holds **Delete split**. Its templates stay, and Undo brings the split back.
- Deleting a template turns its days into rest. A split with no training days left goes with it.

The first split is the one that **Up next** on Workout follows. It moves on when a workout is done, not when a day passes. `UpNext.kt` decides it.

## Programs from older versions

On the first start after the update, and when an older backup is restored, `ProgramsAsSplits.kt` turns every saved program into a split and its days into templates:

- The program that was active becomes the first split.
- Targets that change from week to week cannot be kept as targets. The first week it is not skipped is used, and every week is written into the exercise's note, as is reps in reserve.
- A program longer than seven days gives up its rest days first. If it is still too long, the rest becomes a second split, "Name 2".
- An unfinished program draft is converted like a saved one.
- The program itself stays in the data and in backups, marked as converted, so deleting its split does not bring it back.
- Workouts in History keep their names, sets and the identity of the program they came from.

The models and their reader stay in `features/programs` so that old data and old backups can always be opened.
