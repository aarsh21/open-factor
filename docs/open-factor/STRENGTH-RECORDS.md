# Strength records, last-time values and plate calculator

These are Open Factor policies. They are not recovered source behaviour and make no claims about strength, recovery or readiness. Everything is calculated from saved workout history when a screen needs it; nothing new is stored, so backups, restore and the saved schema are unchanged.

Code: [`StrengthRecords.kt`](../../openfactor/core/src/main/kotlin/org/openfactor/app/features/training/StrengthRecords.kt), [`PlateMath.kt`](../../openfactor/core/src/main/kotlin/org/openfactor/app/features/training/PlateMath.kt), UI in [`features/training/`](../../openfactor/app/src/main/java/org/openfactor/app/features/training/).

## Which sets count

A set counts toward records and progress only when it is **completed**, **not a warmup**, **not a Myo component**, and has a **weight above zero and at least one rep**. Bodyweight-only and assisted sets (no added weight) never count. Left and right logs each count as their own set.

## Records

For each exercise, three records are kept:

| Record | Value |
| --- | --- |
| Estimated 1RM | Epley: `weight × (1 + reps / 30)`. A single is its own estimate. Sets of more than 12 reps produce no estimate. |
| Heaviest weight | The largest weight lifted for any number of reps. |
| Best set volume | The largest `weight × reps` in one set. |

On a tie, the earlier achievement stays the record.

**Personal records on the workout summary** compare the workout with saved workouts that *started before it*. Equalling a record is not a new record. An exercise with no earlier qualifying set never reports a record, so a first session doesn't fill the summary with "records". A workout logged later never hides a record that an earlier workout set at the time.

**The exercise History tab** shows all-time records and, once there are at least two workouts, a per-workout chart of the best estimated 1RM or the heaviest weight. The estimate chart is available only when at least two workouts have a set of 12 reps or fewer.

## Last-time values in the logger

Each set row shows the matching log from the **most recent other saved workout with a completed set for that exercise** as faint placeholder text in its empty fields. Rows are paired by position among sets of the same kind (warmup or working) and side: the first working set with the first working set, the left warmup with the left warmup, and so on. Myo components get no placeholder.

A placeholder is only a hint. It is never written into the set, and an empty row still cannot be logged. TalkBack reads it as "last time …" after the field's label.

## Add-weight cue

When every completed working set in that last workout had a rep-range target and reached its top, the logger shows "Last time every set reached the top of its rep range. Consider adding weight." It disappears once a working set is logged. It never suggests a specific amount, because plate and dumbbell increments vary by gym. With no rep-range targets there is no cue.

## Plate calculator

Available from an exercise's menu in a workout when its equipment uses a bar (barbell, an EZ, trap or specialty bar, or a Smith machine). It uses the lifter's unit:

- **kg plates:** 25, 20, 15, 10, 5, 2.5, 1.25. **Bars:** 20, 15, 10.
- **lb plates:** 45, 35, 25, 10, 5, 2.5. **Bars:** 45, 35, 25, 15.

Each side is filled from the heaviest plate down without going over the target, with unlimited plates of each size. When the plates can't make the exact total, the sheet shows the closest lower load. The field starts from the current unfinished working set's weight, or last time's matching weight, or the last logged working set. Nothing from the calculator is saved or logged.

Smith machine bars vary in weight and the sheet doesn't model that; pick the closest bar.
