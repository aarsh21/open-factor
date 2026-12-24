# How Open Factor looks and feels

What a tool can check is not written here. `python3 tooling/check.py` holds the rules for boxes, outlines, colours, durations, vibration, dates, tone and wording, and says what to use instead. Values live in the code: `Palette.kt`, `AppTypography`, `AppMotion` and `Feel.kt`. What a finished screen does is in its code and its tests.

This is what is left: the judgement.

## The page is the surface

Content sits on the page. Type size, space and at most one hairline (`Rule`) group it.

1. **A fill means one of three things:** press me, type here, or I float above the page (sheets, the keypad, the rest dock, the navigation). If it means none of these, remove it.
2. **One colour plane per screen, drawn from the person's own data.** It runs from edge to edge: the workout on Workout, the week's columns on Dashboard, the day's ribbon on Food. Training is `OF.accent`, food is `OF.food`, so the two halves are told apart at a glance.
3. **The number is the headline.** The answer to the screen's question is set very large (`BigNumber`), or the name is (`PosterTitle`). Supporting numbers are `Figure`s.
4. **What cannot be done is not shown.** Move up is absent on the first row and Next is absent on the last page, not grey.
5. **Unknown is not zero.** A food without calories, a day nobody counted and bodyweight work without a volume say so or stay blank. A total that is missing a value has a plus sign.
6. **Dates are spoken** with `dayTitle`: Today, Yesterday, Sun 20 Dec.
7. **No tip text.** No caption under a title and no line that says how a control works. When something is missing or went wrong, one sentence says what it is.

Copy the feel of these: `WorkoutPoster` (a plane with one loud action), `DayColumns` (seven days as a picture), `FoodDayHero` (a day as a ribbon), `SetRow` (bare numbers under labels), `features/onboarding` (two planes that answer every question by moving).

## The everyday loop

1. **One loud action per screen,** and it is the next thing the person would do: *Start Push day* → *Log set* → *Finish workout* → *Done*. One `PrimaryAction`. Everything else is a `QuietAction` or text.
2. **Repeating last time costs one tap.** Typed values win.
3. **Losing work takes a hold** (`HoldToConfirm`). Anything smaller that is removed offers Undo.
4. **Finishing is the reward.** The rare moment gets the drawing and the vibration; opening the same thing from history does not.

## Motion

How often something happens decides how much it may move.

| What | How |
| --- | --- |
| Typing, logging a set or a food, switching exercises | No travel. Colour settles |
| Tabs, choices, sheets, Undo | Small, under 300ms, interruptible |
| The first run, a finished workout, a new version | Go wild, once |

With Remove animations, travel stops; colour, countdowns and holds still work (`LocalAppMotionEnabled`).

## Food

- **The day shows what was eaten and nothing else.** No guesses, no suggestions. Recent foods wait in search.
- **Going over a goal is a fact, not a failure.** Same colour, even words.
- **Nothing is eaten until it is accepted.** Numbers from a model say *AI estimate* wherever they are shown, in the log too.
- **Their word wins:** the kind and the weight the person wrote, never the everyday food nearest to it.
- **Nobody has to know how it works.** The company is named on the page where it is connected, and when an empty account has to be topped up.
- **Correcting a food** corrects today and the day it was opened from, with one Undo. Earlier days keep what was eaten.

## The website and the film

They sell the app; they are not a screen of it. The reference is [t3.codes](https://t3.codes): black, one tight sans, the real app on tilted phones.

- **Introduce the app before any feature:** its name, what it is, who it is for. Then train with a plan, track Indian food, set a goal weight, track progress. A small feature is a detail under one of these, never a heading beside them.
- **A heading and at most one short line** per section, or none when the picture says it.
- **Plain, confident copy.** No slogans, wordplay or one-word boasts. If a line would fit any other app, rewrite it.
- **Show it or let people use it,** with the app's own foods, colours and sums. No quotes, ratings or user counts.
