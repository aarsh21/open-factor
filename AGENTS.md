# Working on Open Factor

Open Factor is a free, offline-first Android app for training and food, built with Kotlin and Jetpack Compose in `openfactor/`. This file is for anyone changing it, people and coding agents alike.

**Every screen must look and feel like the ones already shipped since 0.13.** The bar is a senior designer with twenty years of taste: bold where it is seen, quiet where it is used, and simple all the way through. "It works" is half the job.

[DESIGN.md](DESIGN.md) holds the full rules. Before touching any UI, read its *The page is the surface*, *The everyday loop*, *Food* and *Touch* sections. When sources disagree, this order wins:

1. what the owner asks for now
2. this file
3. those four sections of DESIGN.md
4. the shipped code, including every value in `AppMotion.kt`, `Palette.kt` and `AppTypography.kt`
5. older text in DESIGN.md, PRODUCT.md and `.impeccable/`, much of which describes earlier versions

## The look

- **No cards.** Content sits on the page, grouped by type size, space and at most one hairline (`Rule`). No outlined boxes, no rounded containers around content, no fill on a fill.
- **A fill means one of three things:** press me, type here, or I float above the page. Any other fill goes. The colour plane below is the one exception.
- **One colour plane per screen, edge to edge, drawn from the person's own data**: the next workout, the week, the day's energy. Training uses `OF.accent`, food uses `OF.food`. The plane is flat colour: no gradients, no decorative shapes, no coloured panel with nothing to say.
- **The number is the headline.** Set the answer to the screen's question huge, with tabular figures and a small unit beside it. Make one thing very big and leave the rest calm; five medium things make a dull page.
- **One loud action per screen**, and it is the next thing the person would do. Everything else is a `QuietAction` or text.
- **Rows are plain** and run to both screen edges, with text on the 18dp gutter. Icons are bare, without circles or wells behind them.
- **What cannot be done is not shown.** No greyed-out buttons, no "coming soon".
- **Colour comes from palette roles**, never hex values in a screen. It has to work in all five palettes, dark and light.
- **Geist Serif** is for page titles, posters and empty pages. Everything else, numbers and buttons included, is Geist Sans.

## The words

- **No tip text.** No how-to paragraph, hint line or caption under a title. If a control needs explaining, redesign the control. Help lives in Settings → Help & support.
- **No guesses.** The food page shows what was eaten and nothing else. No "Usual at…", no predicted or suggested foods. Recent foods wait in search.
- **No scolding and no cheering.** Going over a goal is a fact: no red, no streaks, no praise.
- **Sentence case everywhere.** Never capital-letter labels or Title Case Buttons.
- **Dates are spoken:** Today, Yesterday, Sun 20 Dec. People pick a date, they never type its digits.
- Buttons name the act: "Start Push", "Log set". Count correctly ("1 set", "2 sets") and group numbers for the phone's locale.
- Never invent a number. An unknown value is shown as missing, never as zero.
- An empty page gets one line in the display face, one short sentence on why it is empty and at most one action (`EmptyContent`). Where the page still has something to show, such as an empty food day, it gets no text at all.

## The feel

Decide by how often it happens:

| How often | Motion |
| --- | --- |
| A hundred times a session: typing, logging, switching exercises | None. Colour settles, nothing travels |
| Many times a day: tabs, chips, presses | Barely there: .97 press, one pill that slides |
| Now and then: sheets, docks, undo | A short move from where it belongs and back the same way |
| Once: first run, finishing a workout | Go wild. This is where delight belongs |

- Entering and leaving use `EaseOut`, moving across the screen uses `EaseInOut`, clocks and holds are linear. Never ease-in. Under 300ms, or up to 500ms for sheets and docks. Leaving is faster than arriving.
- Anything a finger can change its mind about uses a spring that keeps its speed when retargeted. Drags follow the finger exactly, a flick counts, and edges resist instead of stopping dead.
- Nothing grows from zero size. Where text crosses a moving colour edge, clip two copies at the edge instead of cross-fading.
- With Remove animations on, travel stops. Colour, countdowns and holds still work.
- **Logging a set or a food must be felt.** Use `LocalFeel` with a `Touch`, after the save succeeds. Each vibration keeps its one meaning.
- Repeating last time costs one tap. Removing something offers Undo. Losing real work takes a hold.
- Touch targets are at least 48dp, and gestures always have a button or an accessibility action that does the same.

The motion rules come from Emil Kowalski's [design skills](https://github.com/emilkowalski/skills), translated from the web to Compose. Read `emil-design-eng` there before designing motion.

## How to design a screen here

1. **Look at the running app first**, with realistic data. Code does not show you what is wrong with a screen.
2. Write down the one question the screen answers. That answer is the big number or name.
3. Choose the one action that comes next. That is the loud button.
4. Find the shape hiding in the data (a week, a day, a set) and draw it edge to edge. Do not reach for a stock chart or a tile grid.
5. Take away every box, label, icon and sentence the screen survives without. Then look again.
6. For a rare moment, make one picture that changes instead of a stack of forms. The first run is two planes that part into the days of a week, carry a number and take the first set.
7. Build from the shared parts below. If you need a new part, add it to `features/ui` and use it everywhere it fits.
8. If you change one screen's pattern, look for the same pattern on the others. The app should have one voice.

Be bold with layout and scale, and strict about simplicity. When a change is safe but forgettable, try again. When it is striking but slower to use, simplify it.

### Copy from these

Paths are under `openfactor/app/src/main/java/org/openfactor/app/`.

| For | Look at |
| --- | --- |
| A poster and the loud action | `features/workout/home/WorkoutPoster.kt` |
| A reward | `features/workout/SummaryHero.kt` |
| A week drawn as bars | `features/training/DayColumns.kt`, `features/templates/TemplateWeekStrip.kt` |
| A day's total as a ribbon | `features/nutrition/FoodDayHero.kt` |
| Plain sections and rows | `features/nutrition/FoodDayScreen.kt` |
| Dense numbers without boxes | `features/workout/session/SetRow.kt` |
| A countdown by the thumb | `features/workout/session/RestDock.kt` |
| A first-time experience | `features/onboarding/` |

| Need | Use |
| --- | --- |
| Buttons | `PrimaryAction`, `QuietAction`, `RoundAction`, `HoldToConfirm` |
| Choices | `ChoiceChip`, `SegmentedChoice`, `PreferenceSwitch` |
| Typing | `InputField`, `BigNumberField`, `NumberLine` |
| Big type | `BigNumber`, `Figure`, `FitText`, `PosterTitle` |
| Structure | `PageHeading`, `SectionTitle`, `OpenRows`, `Rule`, `Modifier.bleed`, `StepBar`, `EmptyContent` |
| Motion and touch | `AppMotion`, `pressFeedback`, `actionRow`, `arrival`, `settleSize`, `itemMotion`, `LocalFeel` |

Do not use Material's `Card`, `OutlinedButton` or segmented buttons. A few older composables still have "Card" in their names; they do not draw one.

### Traps already paid for

- **Back:** write `BackHandler { back() }`. `BackHandler(onBack = ::back)` with a local function keeps an old copy, and Back once skipped the whole setup because of it.
- **Bleed:** `Surface` and `animateContentSize` clip. Put `Modifier.bleed` on or outside them, or stripes stop at the gutter.
- **Colour planes:** provide `LocalContentColor`, or icons turn black on black. Clip a plane to its part of the page, or it leaks past the button when large text makes the page scroll.
- **Fitting text:** use `FitText`. The library's auto-sizer fell to its smallest size.
- **Invisible drawing:** a `Spacer` with only a minimum height can measure to zero and draw nothing.
- **Empty fields:** an empty value needs a visible fill, or nobody knows where to type.
- **Cursor:** when a field opens with a value in it, put the cursor after the value.
- **Typing speed:** a keystroke or clock tick must not recompose the page. Read moving values while drawing, and pass stable callbacks. `RecompositionBudgetTest` checks this.
- **Vibration:** Compose's own confirm haptic does nothing on older Android versions. `LocalFeel` works on all of them.

## Before you call it done

Look at every screen you changed, on a device or emulator, and fix what you see:

- dark and light, plus one other palette
- a 320×640 phone and a large one, with the keyboard open where there is one
- text at 1×, 1.35× and 2×: nothing cut off, overlapping or broken mid-word
- right to left (`adb shell cmd locale set-app-locales org.openfactor.app --locales ar`, Android 13 and later)
- empty, one item, and a lot of items
- animations on, watched slowed down or frame by frame, then with Remove animations on
- Back, rotation and coming back to the app halfway through

`DemoDataSeed` fills an emulator with weeks of realistic data. It replaces what the app holds, so never run it on a phone someone uses.

Then prove it:

```sh
cd openfactor
./gradlew :core:test :coreConsumer:test :app:testDebugUnitTest :app:lintDebug -PopenfactorMediaMode=source
./gradlew :app:connectedDebugAndroidTest -PopenfactorMediaMode=source
cd ..
python3 -I tooling/verify_android_architecture.py
python3 -I tooling/verify_source_size.py
```

- Add or update a device journey test for what the person does, not only for the code behind it.
- For a visible change, show screenshots or a short video with animations on. Say plainly what was not checked.
- Source files stay under 450 lines, and new app code goes under `features/` or `navigation/`. CI also runs ktlint 1.5.0 for unused imports.
- Update DESIGN.md in the same change when a rule or shared part changes. When the owner rejects something, record it here so it does not come back.
