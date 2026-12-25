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

On a tie, the earlier achievement stays the record. Within one workout, the heaviest weight is shown with the most reps done at it.

**Personal records on the workout summary** compare the workout with saved workouts that *started before it*. Equalling a record is not a new record. An exercise with no earlier qualifying set never reports a record, so a first session doesn't fill the summary with "records". A workout logged later never hides a record that an earlier workout set at the time.

**The exercise History tab** shows all-time records and, once there are at least two workouts, a per-workout chart of the best estimated 1RM or the heaviest weight. Points are evenly spaced by workout, so two workouts on the same date remain separately selectable; TalkBack offers Previous and Next workout actions. The estimate chart is available only when at least two workouts have a set of 12 reps or fewer. Exercises with no qualifying set show no records card.

## Last-time values in the logger

Each set row shows the matching log from the **most recent other saved workout with a completed set for that exercise** as muted placeholder text in its empty fields. If an exercise appears more than once in a workout, its second entry today pairs with its second entry last time (or the first entry, if last time had only one). Rows are paired by position among sets of the same kind (warmup or working) and side: the first working set with the first working set, the left warmup with the left warmup, and so on. If sidedness changed since last time, left and right sets pair with last time's unsided sets, and an unsided set pairs with last time's left sets. Myo components get no placeholder.

A placeholder is only a hint until you log the row. **Tapping ✓ (or swiping, or pressing Log set) accepts the hints in that row's empty fields as today's values**, so repeating last time's set takes one tap. A value you typed always wins, an invalid entry blocks logging instead of being replaced, and only the actuals are taken, never last time's effort rating. The keypad's +2.5 and −2.5 keys also start from the hint in an empty field. Nothing is written before you log, a row with neither a value nor a hint cannot be logged, and **Log all sets** appears only once every value is entered. Unchecking the set keeps the accepted values, ready to edit. While the field is empty, TalkBack reads it as "last time …" after the field's label.

## Add-weight cue

When every completed working set in that last workout had a rep-range target, reached its top and carried weight, the logger shows "Last time every set reached the top of its rep range. Consider adding weight." It disappears once a working set is logged, or once the first working set already holds more weight than its match from last time. It never suggests a specific amount, because plate and dumbbell increments vary by gym. With no rep-range targets there is no cue.

## Plate calculator

Available from an exercise's menu in a workout when one of its equipment options is a loadable bar: a barbell, an EZ, trap, axle, Buffalo, cambered, Marrs, safety squat or Swiss bar, or a Smith machine. Fixed-weight bars, T-bar rows, tib and wrist bars and the cable Smith machine functional trainer are excluded. It uses the lifter's unit:

- **kg plates:** 25, 20, 15, 10, 5, 2.5, 1.25. **Bars:** 20, 15, 10.
- **lb plates:** 45, 35, 25, 10, 5, 2.5. **Bars:** 45, 35, 25, 15.

Each side is filled from the heaviest plate down without going over the target, with unlimited plates of each size. When the plates can't make the exact total, the sheet shows the closest lower load. The field starts from the current unfinished working set's weight, or last time's matching weight, or the last logged working set. Nothing from the calculator is saved or logged.

Smith machine bars vary in weight and the sheet doesn't model that; pick the closest bar.
