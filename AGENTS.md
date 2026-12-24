# Working on Open Factor

A free, offline-first Android app for training and food: Kotlin and Compose, in `openfactor/`.

**Every screen must look and feel like the ones shipped since 0.13:** bold, tasteful and simple, as if a senior designer made it. Before any UI work, read *The page is the surface*, *The everyday loop*, *Food* and *Touch* in [DESIGN.md](DESIGN.md). They win over older text there and in PRODUCT.md. What the owner asks for now wins over everything.

## Always

- **No cards**, outlines or boxes around content. Group with type size, space and at most one hairline. A fill means press me, type here, or I float above the page.
- **One flat colour plane per screen**, edge to edge, drawn from the person's own data. Training is `OF.accent`, food is `OF.food`. No hex values in screens.
- **One huge number or name** that answers the screen's question. Everything else stays calm.
- **One loud action per screen.** What cannot be done is not shown, never greyed out.
- **No tip text**, hints or captions under titles. If a control needs explaining, redesign it.
- **Plain words**, for someone who has never heard of a model, an API or a provider. A company's name belongs on the page where it is connected, never where food is logged.
- **Easy to find is not in your face.** Something done now and then, like progress photos, is one quiet line that opens its own page. Backing out leaves nothing open: no sheet behind a camera, no draft to close.
- **What a person changes, changes everywhere they can see it**, at once, with Undo. Never leave a page showing the old value.
- **No guesses.** The food page shows only what was eaten. An unknown value is shown as missing, never as zero.
- **The website and video advertise the app.** Introduce it first: its name, what it is, who it is for. Never lead with a small feature like one-tap logging; the owner called that ridiculous. Keep the page short on text: a heading and at most one line per section. No slogans, wordplay or cartoon art either: the owner called that cringe. The reference is t3.codes; see *The website and the film* in DESIGN.md.
- **No scolding, streaks or praise.** Sentence case. Dates are spoken: Today, Yesterday, Sun 20 Dec.
- **Motion by frequency:** none for logging and typing, small for tabs and sheets, go wild only for rare moments such as the first run or a finished workout. Respect Remove animations.
- **Logging a set or food vibrates** (`LocalFeel`), after the save succeeds. Removing offers Undo.

## How

1. Look at the running app with real-looking data first.
2. Copy the feel of `WorkoutPoster`, `FoodDayHero`, `DayColumns`, `SetRow` and `features/onboarding`. Build from `features/ui` and `AppMotion`, not Material's `Card`, `OutlinedButton` or segmented buttons.
3. Remove everything the screen survives without. If it is safe but forgettable, try again. If it is striking but slower to use, simplify it.
4. For motion, follow Emil Kowalski's [design skills](https://github.com/emilkowalski/skills).

## Before calling it done

- Look at it in dark and light, at 320×640 and on a large phone, at 1× and 2× text, right to left, with the keyboard open, empty and full, and with animations on and off.
- Test what the person does with a device journey, and run the [build checks](docs/open-factor/BUILDING.md), `tooling/verify_android_architecture.py` and `tooling/verify_source_size.py`.
- Show screenshots or a video, and say what was not checked.
- For a release, add its changes to the top of `app/src/main/assets/whats-new.json`: a title of a few words, one short sentence, nothing technical.
- Update DESIGN.md when a rule changes. When the owner rejects something, add it here.
