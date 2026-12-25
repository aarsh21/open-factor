# Working on Open Factor

A free, offline-first Android app for training and food: Kotlin and Compose, in `openfactor/`.

**After every change, run `python3 tooling/check.py`.** It takes a second, covers design, wording, architecture, file size, release facts and this text, and says what to use instead.

## Before UI work

Read [DESIGN.md](DESIGN.md) and copy the screen most like yours. What the owner asks for now wins over everything.

Agents break these unless told, and no tool catches them:

- **One flat colour plane per screen,** edge to edge, drawn from the person's own data. Training is `OF.accent`, food is `OF.food`.
- **No tip text,** hints or captions under titles. If a control needs explaining, redesign it.
- **What cannot be done is not shown,** never greyed out.
- **An unknown value is shown as missing,** never as zero.
- **Dates are spoken:** Today, Yesterday, Sun 20 Dec.
- **Motion by frequency:** none for logging and typing, small for tabs and sheets, go wild only for rare moments.

The owner has also asked for these:

- **Easy to find is not in your face.** Something done now and then is one quiet line that opens its own page. Backing out leaves nothing open.
- **What a person changes, changes everywhere they can see it,** at once, with Undo.
- **A shared picture is one idea,** as big as it fits, drawn from their data. Detail is drawn, never more labels. Only Exercises, Receipt, Line-up and Bold name everything. New styles join old ones. The finished workout page stays as calm: one line per record, one comparison.

## Before calling it done

- Look at it with real-looking data: dark and light, 320×640 and a large phone, 1× and 2× text, right to left, keyboard open, empty and full, animations off.
- Test what the person does with a device journey, and run the [build checks](docs/open-factor/BUILDING.md).
- Show screenshots or a video, and say what was not checked.
- When the owner rejects something, add a rule to `tooling/verify_design_rules.py`. Write it here only if a tool cannot check it.
