---
name: Open Factor
description: Simple native workout logging in charcoal and white by default, five curated palettes, open pages without cards and floating navigation.
colors:
  primary: "#FFFFFF"
  on-primary: "#000000"
  background: "#131313"
  surface: "#202020"
  elevated: "#353535"
  muted: "#B8B8BC"
  line: "#414141"
  blue: "#3982FF"
  complete: "#91D8AD"
  purple: "#B794F4"
  error: "#FF9696"
  light-primary: "#202020"
  light-on-primary: "#FFFFFF"
  light-background: "#F5F5F5"
  light-surface: "#FFFFFF"
  light-elevated: "#E5E5E7"
  light-muted: "#55555B"
  light-line: "#DCDCE0"
  light-outline: "#8A8A90"
  light-complete: "#18785A"
  light-error: "#B3261E"
  navigation: "#1C1C1E"
  navigation-selected: "#393939"
  navigation-icon-muted: "#92969C"
  navigation-label-muted: "#A1A4AA"
  navigation-rim-top: "#414143"
  navigation-rim-bottom: "#414143"
  settings-background: "#0D0D0D"
  settings-group: "#1A1A1A"
  settings-border: "#272727"
  settings-divider: "#252525"
  settings-icon: "#343434"
  settings-muted: "#96999F"
typography:
  display:
    fontFamily: "Geist Serif, serif"
    fontSize: "32sp"
    fontWeight: 400
    lineHeight: "40sp"
    letterSpacing: "-0.6sp"
  headline:
    fontFamily: "Geist Serif, serif"
    fontSize: "40sp"
    fontWeight: 400
    lineHeight: "58sp"
    letterSpacing: "-0.6sp"
  title:
    fontFamily: "Geist Sans, sans-serif"
    fontSize: "20sp"
    fontWeight: 700
  body:
    fontFamily: "Geist Sans, sans-serif"
    fontWeight: 400
  label:
    fontFamily: "Geist Sans, sans-serif"
    fontSize: "12sp"
    lineHeight: "16sp"
rounded:
  control: "8dp"
  metric: "10dp"
  settings-icon: "12dp"
  settings-group: "14dp"
  surface: "18dp"
  capsule: "50%"
spacing:
  micro: "4dp"
  tight: "6dp"
  compact: "8dp"
  inline: "10dp"
  small: "12dp"
  medium: "14dp"
  inset: "16dp"
  page: "18dp"
  section: "24dp"
components:
  button-primary:
    backgroundColor: "{colors.primary}"
    textColor: "{colors.on-primary}"
    rounded: "{rounded.capsule}"
  button-primary-light:
    backgroundColor: "{colors.light-primary}"
    textColor: "{colors.light-on-primary}"
    rounded: "{rounded.capsule}"
  button-quiet:
    backgroundColor: "{colors.surface}"
    textColor: "{colors.primary}"
    rounded: "{rounded.capsule}"
  button-text:
    textColor: "{colors.primary}"
  round-action:
    textColor: "{colors.primary}"
    rounded: "{rounded.capsule}"
    size: "48dp"
  input-search:
    backgroundColor: "{colors.surface}"
    textColor: "{colors.primary}"
    rounded: "{rounded.capsule}"
  input-metric:
    textColor: "{colors.primary}"
    rounded: "{rounded.metric}"
  chip-selected:
    backgroundColor: "{colors.primary}"
    textColor: "{colors.on-primary}"
  navigation:
    backgroundColor: "{colors.navigation}"
    rounded: "{rounded.capsule}"
    height: "66dp"
    padding: "4dp"
  navigation-selected:
    backgroundColor: "{colors.navigation-selected}"
    textColor: "{colors.primary}"
    rounded: "{rounded.capsule}"
    height: "58dp"
---

# Design System: Open Factor

## Overview

Open Factor makes meaningful training features easy to use. The current direction pairs a quiet charcoal logger with original exercise photos, videos, instructions and anatomy. Guidance is directly reachable from discovery and the active set; it is a core capability rather than decoration. Start on Workout, choose an exercise, view its guide when needed, enter weight and reps, add warmups and finish into history. Page and section titles stand alone without explanatory captions.

The floating navigation and grouped Settings remain part of the existing system. Programs, body data, analytics and advanced logging remain available; the active program is visible on Workout and the default journey stays short. The current direction at the top of [PRODUCT.md](PRODUCT.md) and the [workouts contract](.impeccable/surfaces/workouts.md) supersedes the older MacroFactor parity brief. Historical parity differences are not release blockers for this direction.

**Key characteristics:**

- Charcoal tonal grouping, white foreground and restrained completion/error colors.
- Publicly bundled Geist Sans and Geist Serif, native Compose controls and scalable type; see the [typography decisions and native captures](docs/open-factor/TYPOGRAPHY.md).
- Original media, selectable human anatomy, a photo/progress exercise navigator and visible Finish.
- Device-local training, bundled static guidance, visible-guide muted playback over HTTPS and a bounded cache.

The 0.6.0 behavior update follows `QuickStart.kt`, `ProfileSetup.kt`, `ProfileEditor.kt`, `Settings.kt`, `ExerciseMedia.kt`, `ExercisePlaybackState.kt` and the catalog/search repositories. The [0.6.0 release evidence](docs/open-factor/releases/v0.6.0.md) records builds, tests, actual-provider import, playback and startup observations. Its native visual review covers an API35 phone in dark theme at normal and 1.35 font scale. Earlier captures remain evidence of their own checkpoints. This documentation pass did not run builds, device automation or an HTML/CSS detector. Physical-device performance, TalkBack operation, tablets, light theme and other locales remain outside that visual review.

The 0.6.1 extension follows `TemplateScreens.kt`, `TemplateData.kt`, `MainActivity.kt`, `HealthConnectPanel.kt`, `HealthConnectSyncCommitter.kt`, `Data.kt` and `ScopedDataExport.kt`. It preserves the recorded tokens, sidecar, palette, type and navigation motion. The [0.6.1 release evidence](docs/open-factor/releases/v0.6.1.md) and `inspection/release-evidence/v0.6.1/finish-review.md` record a ship disposition for candidate captures 01–19 on an API35 phone in dark theme at normal and 1.35 font scale. The finish review's sampled source and native captures establish this extension's checkpoint; they do not extend the earlier review's device or accessibility scope.

## The page is the surface

This section and *The everyday loop* come first. Where older text below disagrees, these win.

There are no cards. Content sits on the page, and things are grouped by type size, space and, at most, one hairline (`Rule`). Nothing is boxed to look important.

1. **A fill means one of three things:** press me (`PrimaryAction`, `QuietAction`, `ChoiceChip`), type here (`InputField`, search, a set value that is empty or being typed), or I float above the page (sheets, the keypad, the rest dock, the navigation). If a fill means none of these, remove it. Controls have no outlines.
2. **One colour plane per screen, drawn from the person's own data.** It runs from edge to edge: the workout poster on Workout, the week's columns on Dashboard, the day's ribbon on Food, the finished workout on the summary. The accent is used there and in small marks, not as decoration. Training planes use `accent`. Food has its own warm plane, `food`, so the two halves of the app are told apart at a glance.
3. **The number is the headline.** The answer to a screen's question is set very large (`BigNumber`) with tabular figures, and its unit sits small beside it. Supporting numbers are `Figure`s on the same baseline.
4. **Rows run past the margin.** Text starts on the 18dp gutter. Touch feedback, the logged-set stripe and charts reach both screen edges (`OpenRows`, `Modifier.bleed`).
5. **Sentence case everywhere.** No capital-letter labels.
6. **Dates are spoken.** Today, Yesterday, Sun 20 Dec. A date is chosen, never typed as digits.
7. **What cannot be done is not shown.** Move up is absent on the first row, not grey.

| Part | Where | What it is |
| --- | --- | --- |
| Poster | `WorkoutPoster.kt`, `SummaryHero.kt` | Accent plane with the workout's name in 92sp serif, its exercises as plain lines and the one loud action |
| Columns | `DayColumns.kt`, `TemplateWeekStrip.kt` | Seven bars that share the full width. An empty or rest day is a line on the floor |
| Ribbon | `FoodDayHero.kt` | The day's energy from edge to edge, one stretch per meal, with the rest of the goal as open track |
| Set table | `SetRow.kt` | Bare 22sp numbers under column labels. A value has a fill only while it is empty or being typed, so a number that is there stays bare; a logged set is a full-width stripe |
| Field | `InputField` | A tint of the text colour with the label inside. A mistake tints the field and says what is wrong |
| Welcome | `WelcomePoster.kt` | The first screen: the training plane, the food band and one way in. Signing in to a server is the quiet second choice |
| First run | `QuickStart.kt`, `SetupStage.kt` | The same two planes answer every question: they fill, part into the days of a week, carry real readings from Health Connect, hold a weight and end as the first workout and the day’s calories |
| Empty page | `EmptyContent` | A line in the display face, one sentence on why, and at most one action. No icon |
| Back up | `BackupScreen.kt` | One plane that says **Everything** and names what is in the file by count. The partial export is a quiet line under it |
| One number | `BigNumberField` | A weight or quick calories, typed at the size it will be read |
| Number line | `NumberLine` | Name on the left, figure on the right, for any form with many numbers |
| Steps | `StepBar` | One stretch per step of a short form |
| Fit | `FitText` | One line that gets smaller before it is cut, for narrow phones and large type |

## The everyday loop

1. **One loud action per screen.** Exactly one `PrimaryAction` (filled, pill) is visible at a time, and it is the next thing a lifter would do: *Start Push day* → *Log set* → *Finish workout* → *Done*. Everything else is a `QuietAction` (soft fill) or text. Nothing is shown disabled only to say it exists: **Log all sets** appears when it can work.
2. **Home answers "what do I do today?"** `UpNextPoster` names the next template in the rotation (`AppData.upNext()`), what it holds and when it was last done. With a workout open, that spot becomes the workout. Templates are one line until tapped, and their start buttons leave while a workout is open.
3. **Repeating last time costs one tap.** Hints accept on ✓, swipe or Log set, and ±2.5 steps from the hint. Typed values win; typos block. See [last-time values](docs/open-factor/STRENGTH-RECORDS.md#last-time-values-in-the-logger).
4. **Time lives by the thumb.** `RestDock` holds a 36sp tabular countdown, +30s and Skip at the bottom edge. While the keypad is open it shrinks to the compact pill, so the two never compete for the space.
5. **Finishing is the reward.** The rare moment gets the drawn tick; the numbers then compare with the last session of the same workout. Old workouts opened from history skip the ceremony.
6. **Losing work takes a hold.** Discard is a 900ms linear hold with a 200ms release. Assistive technology gets a plain button behind the same confirmation.

### Motion

| What | How | Why |
| --- | --- | --- |
| Typing, logging, switching exercises | No travel; colour settles in 150ms | Done a hundred times a session |
| Press | .97 scale, 100–150ms `EaseOut` | The control heard you |
| Tabs and segmented choices | One pill slides (`EaseInOut`); lit labels are a clipped duplicate, so text colour changes exactly at the pill's edge. Every label is centred in the full height, whatever its neighbour wraps to, so choosing one never moves it | Two cross-fades never line up |
| Parts of one page (`PageTabs`) | Each name is as wide as it needs to be and the pill stretches between them. It follows the finger that swipes the page, so tap and swipe are one movement | A name broken in two names nothing |
| A new version | The plane empties and fills as the file arrives; after the update the old number rolls into the new one, once | Rare, and the progress is the picture |
| Undo | Spring in, drag or flick down to dismiss, rubber-band upward | Leaves the way it came |
| Rest bar, hold to discard | Linear | They are clocks |

Movement on the interface stays under 300ms; sheets and docks may take up to 500ms. Nothing grows from zero. With **Remove animations**, travel stops, while colour, countdowns and holds still work.

Corners: 10dp for fields and photos, full pill for actions; planes, stripes and charts are square because they meet the screen edge. Content fades under the floating navigation (`ScrollEdgeFade`) instead of colliding with it. Counts are pluralised and volumes are grouped for the phone's locale ("4,353 kg").

## Food

Food is a tab, off until someone turns it on, and it never changes how training works.

- **Day.** The page title is the day. Below it, the energy so far in one large number, the ribbon, then protein, carbohydrate, fat and fibre. A total that is missing a value says so with a plus sign.
- **No guesses.** The day shows what was eaten and nothing else. Recent foods, each with its last amount, wait in search before a letter is typed; tapping one logs it, and Undo is offered.
- **Moving a food.** Hold it and it lifts; the meal under the finger floods with the food colour and the food in the hand says *To lunch*. Letting go over nothing new puts it back. No handles, no edit mode, and the same move is an action for a screen reader.
- **Goals are separate.** Calories, protein, carbs and fat each stand alone, in Settings → Food goals. One that is set shows beside what was eaten, with a thin bar; one that is not says nothing. On a narrow phone or with large text, several goals make the four numbers two by two.
- **A new weight, a new goal.** While losing or gaining, one quiet line offers it after 2 kg. It never changes by itself.
- **New food.** Search, amount, done. Home measures come first (katori, roti, glass) and grams are always there. `~` marks an estimate from a typical recipe.
- **Tone.** Going over a goal is a fact, not a failure: no red, no streaks, no praise. Goals are optional. One is worked out only from what someone said, shows its whole sum, and never goes where a doctor should ([CALORIE-GOALS.md](docs/open-factor/CALORIE-GOALS.md)).
- **Barcode.** The scanner is one tap from the Food page and from the empty search field. The camera fills the screen with one window and one sentence. A known packet goes straight to its amount. An unknown one offers **Photograph the pack** when a provider is connected, and New food with the number already filled in when it is not.
- **A meal at once.** With a provider connected, the camera also has a shutter and the search field takes a whole sentence. The wait and the answer are one page: the photo or the words stay on top, a stretch of food colour wanders the ribbon, and each food takes its place in it as it is recognised. The photo makes room; nothing jumps and nothing pretends to know how long it will take. No sparkles, no chat, no talk of intelligence.
- **Nothing is eaten until it is accepted.** The one loud button says how much it will log. A food the model doubts says *Not sure*, one without numbers says *Choose the food* and is not counted, and numbers from the model say *AI estimate* wherever they are shown, in the log too. See [AI-LOGGING.md](docs/open-factor/AI-LOGGING.md).
- **Their word wins.** A food goes by the kind and the weight the person wrote, never by the everyday one nearest to it. When the app does not know a word, the row keeps it and asks.
- **What a photo cannot show.** A note sits under the photo in the person's own words, in quotation marks, and touching it changes it. *Remember for every meal* is a switch beside it, not a page of settings.
- **A pack is two photos.** One camera page that never closes between them: the front lands small in the corner, the words change to *Nutrition table*, and that is the whole explanation. The photo of the table then stays pinned above the form, and opens to the edges when touched, so the numbers are checked against the pack and not against memory.
- **Connecting is pick, paste, done.** Providers are plain names in the display face. The chosen name stands on a stripe of food colour that leans while the key is tried and floods once it works. Who receives photos and words, and who charges for it, is said there, once.
- **Nobody has to know how it works.** While food is logged there are no company names, models or providers: *Reading*, *Read this meal*, *The key didn’t work*. The one exception is an empty account, which can only be topped up at the company it is with.
- **New food reads like a packet.** The form follows the printed label line by line, so eyes go down the pack and the screen together. Only the name and calories are needed.
- **Trust.** Every food names its source and record. Missing values are shown as missing, never as zero. See [FOOD-DATA.md](docs/open-factor/FOOD-DATA.md).

### Amounts and corrections

- Two numbers never stand side by side: "1 tray", "2 trays", "2 × 100 g". A measure someone called "1 tray" is a tray.
- Correcting a food corrects today and the day it was opened from, in the same save, with one Undo for all of it. Earlier days keep what was eaten.

## The website and the film

`site/` and `promo/film/` sell the app; they are not a screen of it. The owner's reference is [t3.codes](https://t3.codes): black, one tight sans, the real app on tilted phones, and headings that say what a person gets.

- **Introduce the app before any feature.** The first thing on the page and in the video is its name, what it is and who it is for. Then what a person gets: train with a plan, track Indian food, set a goal weight, track progress. A small feature, such as logging a set in one tap, is a detail under one of these, never a heading.
- **Plain, confident copy.** No slogans, wordplay, one-word boasts or cartoon art, and no serif headings. If a line would fit any other app, rewrite it.
- **The same words everywhere.** The page, the video, the README and the shared picture use the same line for the same thing, starting with “Track workouts and calories in one app.” Change one and change them all.
- **Few words.** The owner found 650 words on the page too many; it has about 300. A section gets its heading and at most one short line, or none when the picture or panel already says it. Details belong in the README.
- **Colour comes from the app:** blue for training, amber for food, green for done, on black. One coloured panel at a time.
- **Show it or let people use it.** Logging a set, counting rotis, searching a name and pulling a goal work on the page. Everything else is a picture of the real app.
- **Nothing is invented.** Colours, foods, exercises and the version are built from the app's own files, and the goal uses the app's own sum. No quotes, ratings or user counts.
- **The video shows how much the app does.** One feature to a scene, said in a few words, with the real app doing it beside them. A meal read from a photo is really read; only the wait is cut. Everything lands on the beat of its own music.
- **Panels and outlined buttons are fine here.** They are not in the app.
- **One entrance**, at the top. Nothing fades in on scroll. Typing, counting and searching do not move.

## Updates and what's new

- Settings → What's new says which version this is and what it brought. When a newer one is out, a dot sits on the way to Settings and one row waits at the top of it.
- The offer comes up by itself once per version, never twice within three days, never during a workout and only on a root page. Not now means not now.
- What's new comes once after an update, never on a new phone. A change has a title of a few words and one short sentence, about what the person can now do and not about how it was built.

## Exercise preview framing

Compact exercise previews fill their existing rounded frames with a centered crop, rather than fitting a narrow portrait inside a wider slot and exposing side gutters. The shared `ExerciseImage` applies this consistently to the exercise library, logger, workout/template composers, program editor, template lists and history summaries. Loading and missing photos use the theme's neutral raised surface, with an accessible exercise icon on failure. Transparent licensed line illustrations retain a white canvas for contrast. Full demonstration photos/videos keep their natural-aspect presentation; this thumbnail change does not crop the instructional guide or modify any source media.

## Colors

Frontmatter records the default Charcoal palette (dark, plus its `light-*` substitutions). Every color comes from a `PaletteColors` role in `Palette.kt`; `OpenFactorTheme` builds the Material scheme from it and provides it as `OF.palette`. `OF.top` and `OF.card` resolve to the surface; `OF.elevated` to surface variant; `OF.line`, `OF.complete`/`OF.onComplete` and `OF.accent` to palette roles (`OF.green`/`OF.blue` remain as aliases). Screens never write hex values; the only fixed colors left are media chrome over photos/video (speed capsule, camera rail), user-picked program/shortcut colors, the white canvas behind licensed line illustrations and the anatomy figures' own base tones. Dark is the default; Light and System are available. See [Color palettes](#color-palettes).

- **Primary:** white on dark surfaces, black ink on the primary action. In light mode the primary action becomes charcoal with white text. Use theme `primary` and `onPrimary` together.
- **Neutrals:** base charcoal, surface charcoal and raised charcoal create page, header and control layers. Muted gray carries secondary values; separator gray carries outlines and lines. Light mode substitutes the `light-*` values for those theme roles.
- **State and training:** `complete` marks completed controls (with `onComplete` checks) and an 8% completed-row wash; `error` is the validation color. Completion never relies on color alone (a check glyph), errors always carry text. Training `accent` draws charts and counters; it does not replace the neutral logging actions. In light mode completion is a deep green (`light-complete`) with white checks so it also reads as text on the page.
- **Navigation:** the shell, selected capsule, inactive icon/label tones, rim and plus button are palette roles. Navigation remains a dark material in light mode in every palette.

## Color palettes

`AppPalette` (Settings → Appearance → Color palette, stored as `preferences.palette`, missing or unknown ⇒ Charcoal, included in backups and the scoped Workout Settings export) selects one of five complete systems. Each defines every role in a dark and a light variant; the Light/Dark/System mode picks the variant. Taste over quantity: one action color per palette, neutrals tinted toward it, and completion/error hues chosen together.

| Palette | Intent | Dark: background / surface / elevated | Dark: primary · complete · error · accent | Light: background / surface | Light: primary · complete · error · accent | Nav material / plus |
| --- | --- | --- | --- | --- | --- | --- |
| **Charcoal** (default) | Neutral graphite, white ink; the shipped look | `#131313` / `#202020` / `#353535` | `#FFFFFF` · `#91D8AD` · `#FF9696` · `#3982FF` | `#F5F5F5` / `#FFFFFF` | `#202020` · `#18785A` · `#B3261E` · `#2A6FE8` | `#1C1C1E` / `#FFFFFF` |
| **Midnight** | Blue-black, cool periwinkle action | `#0A0D14` / `#141925` / `#232A3A` | `#9DB8FF` · `#72D7D0` · `#F59273` · `#6E97FF` | `#EEF1F7` / `#FFFFFF` | `#3451B2` · `#0B7366` · `#B93A12` · `#3366E6` | `#121725` / `#9DB8FF` |
| **Ember** | Warm graphite; amber for actions and finished sets | `#14120F` / `#211E1A` / `#37322C` | `#F5A54A` · `#FFC46B` · `#FF96B4` · `#F29A3D` | `#F6F2EC` / `#FFFDFA` | `#B0500C` · `#9A6200` · `#A3165E` · `#B5580C` | `#1E1B17` / `#F5A54A` |
| **Moss** | Green-grey neutrals, quiet sage action | `#0E1210` / `#18201B` / `#29332D` | `#CFE6C4` · `#87DFC1` · `#F7866A` · `#6CC7A4` | `#F0F3EF` / `#FFFFFF` | `#2F5A3A` · `#1F7A5E` · `#992317` · `#1F7F65` | `#161D19` / `#CFE6C4` |
| **Mono** | Pure black and white, highest contrast | `#000000` / `#121212` / `#262626` | `#FFFFFF` · `#FFFFFF` · `#FF8A80` · `#FFFFFF` | `#FAFAF8` / `#FFFFFF` | `#0A0A0A` · `#0A0A0A` · `#B00020` · `#0A0A0A` | `#121212` / `#FFFFFF` (white selected capsule) |

Role mapping: `background`→page; `surface`→quiet buttons, chips, search, sheets, dialogs (`surfaceContainer*`); `elevated`→wells, chips, tracks, incomplete set buttons (`surfaceVariant`, `primaryContainer`); `content`/`muted`→`onSurface`/`onSurfaceVariant`; `line`→dividers and chart keylines; `outline`→control boundaries; `primary`/`onPrimary`→primary actions, selected chips (`secondaryContainer`) and text buttons; `inverseSurface`/`inverseContent`→snackbars; `warning`/`onWarning`→caution panels; `highlight`/`highlightMid`/`highlightSoft`→the anatomy heat ramp and its legend. The anatomy figures stay dark artwork in both modes, so the ramp is shared by a palette's two variants (Charcoal: `#3982FF`/`#79ACFF`/`#B9D3FF`).

`PaletteContrastTest` checks every palette × variant × foreground/background pair the app paints: text roles ≥ 4.5:1 (content, muted, primary, complete and error on page/surface/elevated, on-colors on their fills, snackbar, warning, Settings, navigation labels) and icons/marks ≥ 3:1 (accent, Settings icon wells, navigation icons and plus). Completion and error also stay ≥ 8 OKLab ΔE apart under simulated deuteranopia and protanopia (Machado 2009) and ≥ 15 for normal vision; Charcoal dark keeps its shipped values (ΔE ≈ 4 under deuteranopia) and relies on the check glyph and written errors. Charcoal dark is asserted value-for-value against the shipped tokens; Charcoal light fixes the old dark `#414141` divider and a completion green that was unreadable as text on white.

`food` is the one role with a hue of its own: turmeric in Charcoal, Midnight and Moss, cardamom green in Ember (where the accent is already amber), and the accent itself in Mono. `onFood` is the ink on it, and `foodMark` is the darker shade for small marks on a light page.

Changing palette or mode cross-fades every role together in Oklab over `AppMotion.Palette` (250ms, `EaseOut`), starting from what is on screen if interrupted; settled frames are exact. With Remove animations it swaps on the next frame. The window background and system-bar icon appearance follow the palette's page tone. Each picker swatch is a live miniature (a heading, the training and food planes, a finished set and the action), uses the shared .97 press feedback and gains a 2dp ring in the content color with a 2dp gap around the miniature. `PaletteShotsTest` saves every palette in dark and light (session, home, dashboard, Settings, Appearance) to `files/design-shots` and measures the cross-fade.

## Typography

Geist Sans and Geist Serif are bundled as unmodified Android font resources under SIL OFL 1.1. `features/appearance/AppTypography.kt` owns every Material type role; Compose's font resolver caches the resource families. The source release, exact hashes and full license are bundled and verified by the APK tooling. No font download or platform-default fallback is required during ordinary offline use. Private MacroSans and the superseded DM Sans asset are not used.

- **Display:** root `PageHeading` uses genuine regular Geist Serif at 32sp/40sp with −0.6sp tracking on every tab, Settings included, directly on the page background. These are the restrained editorial accents; numbers, buttons, navigation and everyday logging stay sans. Shared headings still allow three lines and reserve room for actions.
- **Headline:** Material `headlineLarge`, `headlineMedium` and `headlineSmall` use Geist Sans for metric summaries and functional headings. The serif display family is not applied globally to large workout numbers.
- **Title:** exercise/section headings and detail/back headings use Geist Sans semibold. Primary-action and compact session titles use medium. The detail/back heading retains its compact 20sp size.
- **Body:** Geist Sans regular retains the Material body sizes and line heights. Numeric set fields use tabular figures so digit changes do not shift the logger's rhythm. Settings row titles retain 17sp.
- **Label:** every Material label role uses Geist Sans. Navigation retains 12sp/16sp, bold when selected and regular otherwise. Labels shrink within their fixed tab slots as before; logger column labels retain 12sp.

All 15 Material roles are assigned deliberately; small captions and dialogs no longer fall back to another UI family. Geist Sans supplies real variable weights from 100–900. Geist Serif's four upstream designs are shape variants, not a weight axis; the app uses its neutral Regular drawing without synthetic bold or italics. No decorative animation, global uppercase transform, or extra font selector is added. Font scaling remains native and is checked with mounted workout, home and Settings screens at 1×, 1.35× and 2×.

## Layout

The application is Kotlin/Jetpack Compose. Geometry uses dp and text uses sp. Primary screens fill the viewport and scroll vertically; common gutters are 18dp. `SectionTitle` (24sp) adds 24dp above and 14dp below. The observed spacing is a mixed scale, not a rigid grid. No tablet rearrangement or web breakpoint system is implemented here.

The shared Scaffold supplies system-bar insets. Root content takes the top inset and continues to the bottom edge behind floating navigation; non-root routes keep the Scaffold bottom inset and omit the pill. Navigation independently takes the bottom inset. Scrollable end clearance keeps final rows reachable: Workout uses 112dp. Root Exercises retains a bottom search overlay above the pill with a transparent surrounding row and list end clearance; its search treatment is distinct from the workout picker.

The first run uses safe-drawing and IME padding, a persistent Back/Skip header, one progress segment per question, and an anchored primary action. Its planes run edge to edge and take the height the words leave; with large text on a small phone the page scrolls instead. Profile uses a persistent Back/Save heading above its scrolling fields. Picker search is directly below its heading, followed by a horizontal filter row and results. Advanced gym/type/laterality/muscle options expand with Filters; Resistance and Favorites remain directly available. Picker IME padding applies to the viewport once, keeping search and results within the usable area.

The session is a full-height IME-aware column: compact header, fixed-height timer/rest row, the exercise navigator and a vertically scrolling selected-exercise body. The header's Finish remains outside the scrolling set list. The list has 18dp content padding. The navigator is a fixed 62dp strip of 48dp slots (44dp progress ring around a 34dp photo) with a 12dp leading inset, so seven exercises fit beside the 48dp Add exercise on a 411dp phone and an eighth peeks in; it contains no text, so its height is the same at every font scale. Set metrics use weighted columns rather than fixed field widths. `RoundAction` explicitly measures 48dp with a 24dp icon. These sizes do not certify every legacy target or every enlarged-type state.

## Elevation & Depth

Pages are flat. Sheets, the keypad and the rest dock use a tonal fill without an outline. The navigation shell alone adds native `graphicsLayer.shadowElevation`: 6dp at rest plus up to 3dp from scroll energy. Its 1dp vertical-gradient rim gives the shell an edge. These native elevation values are not CSS shadow measurements. Menus, dialogs, sheets, ripple and focus behavior remain Material defaults.

Navigation selection is one pill that slides between tabs and lights each label as its edge passes. Scroll energy affects shell translation by at most 2dp and width by at most 0.8%; the tab targets remain fixed. The root scroll-energy reset is 140ms. Android animation settings govern the native animation paths.

Screen changes use one depth-aware transition (`AppNavigation.kt`). Deeper routes push in from 1/12 of the width with a 190ms fade while the departing screen drifts 1/24 left and fades in 100ms; a tapped back mirrors it. Tabs and same-depth swaps fade through in place (100ms in, 70ms out) without delay, scale or sliding. The floating navigation rides the same transition, sinking away under pushed screens. Android 14+ predictive back scrubs the pop transition with the gesture (linear only while scrubbing, so half a swipe is half the travel) and cancelling returns the screen; programs keep their discard confirmation. In a workout, rest controls (countdown pill, +30s, Skip) cross-fade inside the fixed-height timer row, so completing a set never moves the sets; newly added sets settle in from 8dp above while existing and restored sets stay still; switching exercises is instant (the session body never fades or slides) and only an exercise new to the workout (added or swapped in) fades in. In the navigator, the selection indicator glides to the new exercise over `AppMotion.Quick` (100ms) `EaseOut`, including automatic superset/exercise advances; a logged set sweeps its ring segment in and a finished ring closes its gaps over `AppMotion.State` (150ms) `EaseOut`, with the done badge settling from 0.8 scale and full opacity; the Next exercise action settles in with `arrival` only when the exercise is finished in front of the person. The strip reads scroll and indicator positions in draw, so per-second clock ticks and scrolling never recompose it. Snackbars use the palette's inverse surface. User-ordered lists animate reorder and removal; search results update instantly. With Remove animations, screens swap without overlapping and nothing moves. `NavigationMotionTest` measures these at fixed clock times. The workout keypad enters by sliding up its own height with a fade over `AppMotion.Step` (190ms) `EaseOut` and leaves over `AppMotion.Quick` (100ms); moving focus between fields never replays it, Log set moves straight to the next unfinished set without closing it, keys acknowledge with an instant tint instead of a ripple, key presses use only the shared .97 press feedback plus a keyboard haptic tick, values change instantly, and Remove animations makes it appear and disappear without motion. A set-row swipe springs home critically damped (`StiffnessMediumLow`) from its release velocity; a log springs back while the row turns completed; a delete leaves at release speed (`StiffnessMedium`) and its slot then closes over `AppMotion.State` `EaseOut` while neighbours glide up; the commit colour arrives over `AppMotion.Quick`. With Remove animations the row does not travel: a tinted wash and a slight fade show progress and commits are instant.

## Touch

`Feel.kt` gives each vibration one meaning, the same for a set and a roti. Settings → Appearance → Touch turns them all off, and the phone's own touch setting always wins.

| Touch | When |
| --- | --- |
| Key | A keypad key or a step |
| Logged | A set or a food is saved. A light touch, then a firm one |
| Undone | It was taken back. The light half only |
| Found | The camera read a barcode, a meal was recognised, or a key works |
| Finished | The workout is finished |

It plays after the save succeeds, never on the press alone. Nothing vibrates for scrolling, opening a page or a mistake in a form.

## Shapes

`PrimaryAction` and `QuietAction` are pills; exercise images and numeric set fields use 10dp. `RoundAction`, search and navigation are capsules. Native buttons and chips retain their Material shapes when no override is supplied.

## Components

### Quick setup and workout home

The first run is one picture that keeps changing (`features/onboarding`). The welcome poster's two planes, training and food, stay on screen for all of it and answer each question by moving:

1. **What will you log?** Two halves, Training and Food. Touching one floods it with its colour; an unchosen half keeps a stripe of it on the edge.
2. **Pick your days.** The training plane parts into seven strips. Tap a day or draw across several. The ready-made week writes itself on the strips that stand: full body up to three days, upper/lower at four, push/pull/legs beyond. A switch leaves it out. The goal is the number of days, so it is never asked twice. Food-only people skip this one.
3. **Health Connect.** Three touches on one page. **Weight and steps** is the large plane on top: what comes in. **Workouts** and **Food** lie side by side under it, each in its own colour: what goes out, and only the halves someone logs. All three wait as stripes and flood when they are really on, never on consent alone. Once connected, the offer gives way to the person's own number, and the tops of the seven strips become their last seven days of steps. A day nobody counted adds nothing; a measured zero keeps a mark. While Android is asked or the readings are saved, the stripe leans out and waits. What went wrong is one line on the plane, and touching it tries again. Skipped where Health Connect cannot exist; a single plane where it still has to be installed.
4. **What’s your goal?** Three lines in the display face, only for someone who logs food. The food plane waits as a stripe and floods the one that is touched. *Not now* passes it by.
5. **Your weight.** The planes close into one with one number typed on it, already there if Health Connect had one. Optional, with units. With a goal it is **About you**: weight, height and age are three large numbers on the same plane.
6. **Daily steps.** The food plane is as wide as the steps are many. Drag anywhere; the number changes ink where the edge crosses it.
7. **The plan.** The plane's top edge is the weight over time: it slopes to the target and runs level from there. The edge is pulled, not a slider, and a faster pace makes it steeper. The title is the answer (*67 kg in March*), the huge number is the day's calories, and the sum is behind ⓘ. Tapping the number, or the pencil, types another one; then no pace is chosen, and choosing one goes back to the number worked out.
8. **Log with AI.** Only for someone who logs food. It shows the thing itself: a drawn thali on the food plane is read dish by dish: each dish turns to ink, its line appears and the total counts up. The numbers are the food list's own. **Connect** opens the provider page and *Not now* passes it by; once a key works, the page carries the provider's name.
9. **You’re set.** The answers, as the app will use them. The chosen days stand in the training plane’s top edge over the first workout; the line the weight will follow is the food plane’s top edge, over the day’s calories. Touching a plane opens that half. Nothing is taught and nothing is practised: a first run that ends in an exercise makes a new person do work that counts for nothing.

Finishing floods the window with the colour of the page that comes next. Everything is drawn by `SetupStage` with springs that keep their speed when retargeted, so a change of mind is one movement. Words cross-fade; letters change ink exactly where a plane's edge crosses them. With animations removed, every plane is simply in place.

Name, effort rating and rest live in Profile with working defaults and are not asked here. Height and gender are asked only when a goal needs them. Continue advances, Back preserves answers, and Skip opens the app with the raw draft and current step retained. Progress survives restart. Existing completed installations are not sent through it, and someone's own templates are never joined by ready-made ones.

Reading works the same in the first run and in Settings (`HealthReading`), and so does each share (`rememberShareChoice`). Neither page navigates by itself: a refusal, a failed read or a failed save says so in place, and Continue works in every state.

Profile holds name, body and training fields in one scrolling editor with explicit Save, validation and discard confirmation. Review setup reopens the first run’s questions. Imported weight can refresh an untouched baseline while preserving its original date; typed input wins, and an unchanged imported or historical value is not saved as a new manual reading. These are local profile controls, not account creation or a return to the historical gym/program setup rail.

Workout exposes Start workout or Resume workout first, a history header action, Programs and Templates. Starting opens exercise selection directly. A saved draft can be continued. The active program shows its name and up to four workout-day links when present. Template cards and recent history are conditional on actual saved data. Do not add explanatory captions beneath headings.

### Templates and starter splits

Templates uses Your templates / Starter splits segments. Your templates are the same one-line rows as on Workout, and each split is a week of seven bars. The four starter schedules are Upper / Lower / Push / Pull / Legs, Upper / Lower, Bro split and Full body; their exact workout/rest order is recorded in [PRODUCT.md](PRODUCT.md). A selected day shows its title, original target-muscle artwork in a horizontal row, exercise photos, counts and target summaries. Use split stays pinned below the scrolling preview and saves independent editable day copies. Saved workout days retain an Edit action and pinned Start named for the selected day; Rest is an explicit empty slot without Start. Compact selectable strips scroll horizontally when the available width cannot fit seven usable cells.

The full-width template composer reuses the shared heading, plain exercise rows, `InputField`s and anchored Save template action. Target muscles sit above the exercise count; each row has its original photo, title, target summary, target controls and reorder/remove menu. Expanded targets edit sets, supported rep ranges and rest seconds. Raw input survives recreation; invalid values block Save and changed input has discard protection. Add exercises opens the shared top-search picker with multi-selection, muscle shortcuts, Resistance, Favorites and expanded equipment/gym, type, laterality and muscle filters. Exercise titles open the existing guide, returning to the retained selection. A new workout keeps prescriptions visibly separate from blank performed values, and an active workout blocks another template start. This extension introduces no new visual tokens or motion rules.

### Buttons

`PrimaryAction` fills its width with a minimum 52dp height, a full pill and `titleMedium` text. It uses theme `primary`/`onPrimary`, including light mode. An optional 20dp leading icon has an 8dp text gap. Internal padding, disabled state, ripple and keyboard focus come from Material; no custom hover token is inferred.

`RoundAction` is a bare 24dp icon in a 48dp target with a supplied accessible description. `QuietAction` and `QuietButton` are the second choice on a page: a soft fill, no outline. Warmup and Add set are quiet actions side by side at 48dp minimum height. The session's compact header Finish button is enabled after at least one completed set and opens confirmation before saving. It remains directly visible as well as available in the overflow menu.

### Search, filters and media

The picker places the filled search capsule at the top with contextual Clear search and Done actions. Filters reveal optional controls; active selections stay visible. Root Exercises retains its separate bottom search overlay. Do not copy that root placement into the workout picker. The catalog/equipment snapshot loads once per process on a worker thread; shared search indexes preserve default ordering across visits, with at most four catalog indexes retained and fresh indexing after catalog changes. This supports responsive navigation without changing search placement or ranking semantics.

Exercise thumbnails use 8dp corners. Static/full media modes preserve original exercise photos and available instructions, anatomy and equipment art; source mode uses the limited licensed Everkinetic previews or a consistent fitness icon. Everkinetic previews have a white backing and Fit scaling. These fallback assets do not define the intended original-media experience. [ASSETS.md](docs/open-factor/ASSETS.md), [MEDIA-PACKAGING.md](docs/open-factor/MEDIA-PACKAGING.md) and [LICENSED-MEDIA.md](docs/open-factor/LICENSED-MEDIA.md) distinguish content ownership, modes and coverage.

### Exercise navigator and set rows

`WorkoutExerciseSelector` shows the whole workout at a glance: one circular exercise photo per exercise inside a segmented ring, one segment per working set (warm-ups excluded, `workoutExerciseProgress()`); completed segments use completion green, remaining ones 22% `onSurface`, and the current exercise's remaining segments brighten to 62% `onSurface` above a 16×3dp `onSurface` indicator capsule. That is the whole selected treatment: no filled block, and no name in the strip, because the header below names the exercise. A finished exercise closes its ring into one green circle, gets a 17dp green check badge cut out of the page background, and its photo dims to 55% when not selected. Superset members sit on a shared 8% `onSurface` capsule track (adjacent members join edge to edge). Long-pressing an item shows the full name in a plain tooltip. Long workouts scroll horizontally and reveal the current exercise instantly, keeping the previous one in view. Each item is a Tab with selected state and the description "Select <title>, <n> of <m>, <c> of <t> working sets complete[, superset with …]". Add exercise follows the strip. Under a finished exercise, a full-width primary "Next exercise" action (photo, label, two-line title, arrow) moves to the next unfinished exercise, wrapping to skipped ones (`upNextExercise`), through `selectExercise`. The selected exercise body sits on the page background. Its photo, title and Guide action open rich exercise guidance in a sheet above the current workout. Closing the sheet returns to the same selected exercise and values. Notes display when present, ordered by reach: pin "Pinned · every workout", list "Template · name", pencil "This workout", then clock "Last time · date" only while today's note is empty.

Each note is a 16dp icon, a one-line `labelMedium` label and `bodyMedium` text clamped to three lines (two for last time); tapping a clamped note reveals it, tapping a full note edits it. Last time is muted (78% `onSurfaceVariant`), never copied, and starts the editor empty with its text as placeholder. Notes present when the exercise appears render still; a newly written note opens its space over 180ms and settles in with `arrival`. Last time tracks the finger 1:1 toward the reading end, with rubber-band friction the other way and multi-touch ignored after the drag starts. A 0.11 dp/ms flick or a 40% drag commits: it leaves at release speed while fading, then its space collapses over 180ms; anything else springs home (critically damped, slight bounce only after a fast reversal). The close button takes the same 180ms ease-out exit. With Remove animations the swipe only fades, and dismissal is instant. Dismissal persists on that workout exercise.

Weight/reps exercises use the simple weight-and-reps fields; other exercise metric families use their actual required fields. Setup, Profile and Workout logging settings control the effort prompt after exercise completion. Set rows contain the set-options label, aligned numeric fields and a 48dp completion button. They do not contain an inline RIR field. Log all sets validates all unfinished rows before completing them atomically, then one optional effort sheet records reps left for the last working log. Done/Skip is durable and Rate last set supports correction. The sheet appears over the next exercise when the lifter moves on (or before the Finish confirmation), waits out rest after an automatic advance, closes the keypad first, and never stacks on another session sheet. Focusing a set field opens the workout keypad (Workout settings → Workout keypad, on by default; off restores the system decimal/number keyboard). Invalid values receive visible and semantic errors and cannot complete the set. The check is a 44dp circle. Completed controls turn green with black checks and the row receives an 8% green wash from edge to edge. Warmups display W, stay distinct from working-set numbers and remain addable alongside Add set.

The workout keypad is a 16dp-top-corner `surface` panel below the set list, so the list shrinks and scrolls the focused field above it rather than being covered. A 4×4 grid of 10dp keys (54dp tall, 48dp on short screens, max 560dp wide) holds elevated digits, background-tone functions and a `primary` Log set key: 1–3 / +step, 4–6 / −step, 7–9 / Next, decimal (load and distance only) / 0 / delete / Log set, under a muted unit label and a Hide keypad action. Steps are 2.5 kg or 5 lb, 1 rep, 5 seconds, 0.1 km/mi and 10 m/yd, clamped to each metric's valid minimum; holding a step repeats after 400ms, accelerating from 160ms to 60ms. A focused value is shown selected and the first key replaces it; a step keeps the result selected. Next walks the row, then the first field of the next unfinished row (warm-ups, sides and Myo components included) and becomes Done at the end. Log set runs the row's own completion path. Back, Hide keypad and taps outside fields close it; scrolling does not. Keys never take input focus, and fields keep their descriptions, errors and SetText action.

Set rows swipe (`SetRowSwipe.kt`). Toward the reading end logs the set through the row's own completion path (with the keypad on that row, exactly like its Log set: focus moves to the next unfinished set); toward the start deletes it without a dialog and a Long snackbar offers “Set 3 removed · Undo”, restoring the exact logical set (both sides, or one Myo component) at its position. Any later edit withdraws the offer; moving between exercises does not. Deleting clears focus so the keypad never sits under the snackbar. Swiping right never unlogs a completed set, and an invalid or already logged set only gives a short rubber-band pull (40dp reach) with a muted check and a gentle reject haptic. The row tracks the finger 1:1 until 40% of its width, then resists (rubber band, never past the edge); a 0.11 dp/ms flick (12dp minimum past slop) toward the side the row is on commits, and flicking back cancels. Vertical intent goes to the list, extra fingers are ignored, and taps on fields and buttons keep working. Behind the row a reveal grows from the edge it leaves: `surfaceVariant` with a scaling icon tinted toward `OF.green` (check) or `error` (trash), which fills to the full role colour with a black check or `onError` trash exactly at the commit point, with one light haptic tick on crossing and one on drawing back. The set menu's Remove Set keeps its confirmation. TalkBack gets Log set / Mark set incomplete and Delete set as custom actions on every control in the row. No hint or peek is shown.

The timer row and optional rest strip remain above the scrolling fields. Rest exposes +30s and Skip. Overflow menus retain targets/rest, notes, set kinds, supersets and other advanced choices. Finish confirms the completed-set count, optionally saves a template and opens the saved workout summary/history journey.

### Exercise swap

Swap exercise… opens a 95%-height Material sheet over the session: title, “Replacing …” line, a note when completed sets will stay behind, up to eight suggestion rows (8dp photo, two-line title, muscle · equipment, at most three capsule reason chips, trailing Guide) and a pinned quiet Search all exercises button. Guide cross-fades the same sheet to the shared exercise guide with a pinned Swap for … action, rather than stacking a second sheet. Results fade in once (Quick, EaseOut) without stagger; an empty result uses `EmptyContent` pointing to Search all. Template/program workouts confirm scope in a compact two-button dialog. After a commit the sheet slides away and the replacement block fades in place (State, EaseOut); all motion follows `LocalAppMotionEnabled`. A Long snackbar offers Undo.

### Exercise guide, video and anatomy

Discovery opens the exercise guide directly; exercise settings are a secondary header action. Guide, Muscles and History tabs keep media, anatomy and previous training accessible. The logger opens the same content in a closeable sheet rather than replacing its current set.

Original media fills the available width in a 9:16 portrait frame with Fit scaling; licensed preview fallback uses a square frame. The full frame scrolls naturally on short screens without added black side margins. The original photo remains the preview while video loads or is unavailable. A compact 1X/2.5X/5X, pause/play and replay capsule floats over the top, clear of the side camera rail; there is no seek bar. Camera thumbnails retain original view order.

A visible guide autoplays muted in the resumed app and loops one ordered playlist of available camera angles. Direct camera selection remains available. Scrolling the media offscreen, leaving the guide or backgrounding stops loading and releases the player; a deliberate pause remains paused on return. Errors keep the preview and show status with Retry immediately above the frame. Bundled clips take precedence; other clips use HTTPS and a 128 MiB least-recently-used cache. Cache storage is not a permanent offline library. These implemented paths do not certify server availability or every device codec.

The Muscles tab displays all targets in a noninteractive Primary/Secondary legend and original front/back figures side by side with simultaneous highlights. Male/Female remains the only segmented choice, with the saved profile supplying the initial figure. Preserve the original human figures and readable scale; generic fallback icons only describe unavailable source-mode assets.

### Navigation and grouped Settings

The navigation capsule has Dashboard, Workout, central plus, Food (or Exercises when food is off) and Exercises (or Settings) in five fixed slots. Workout is the initial destination. The plus opens a short list in the display face, everyday things first: Food, Photos, Weight, Measurements, each with the last thing logged beside it. The person can arrange it. The shell is 66dp high; its selected surface is 58dp with 4dp inset. Slot width is `(available width - 8dp) / 5`. The central button is 48dp. Shell width caps at 480dp with 12dp side padding and a 14dp bottom gap. Icons measure 26dp; destination controls use native tab selection semantics. Only the shell material responds to scroll; touch targets keep their anchor.

Settings is one open list under section headings: You, Training, Food, App, Data and About. Rows have a bare 25dp icon, no wells and no separators. Profile is the editable personal/training destination; Body data and Health Connect remain directly reachable. Workout logging retains effort rating, exercise advance, keep-screen-on and workout timer; Rest timer, equipment, library, history, units, shortcuts, appearance, backup and attribution remain useful destinations. Unavailable language/energy controls, the ineffective bodyweight-contribution toggle and the old setup ceremony are removed. Light mode substitutes theme surfaces. Existing Dashboard analytics, body-data editors, programs, history and other advanced routes retain their existing components; this refresh does not certify their visual parity or recast them as the default logging flow.

### Continuity and notifications

Active sessions are saved durably after changes and can be resumed after process recreation. Storage-recovery feedback and export preserve access to recoverable data rather than silently claiming a successful fresh load. Notifications are optional; on Android 13+ the app requests permission once an active workout exists, and denied permission does not block logging. Workout/rest notifications reopen the active session. Precise background timers depend on Android special access; force-stop suppresses alarms until reopening. These are state and recovery behaviors, not guarantees of uninterrupted delivery on every device.

## Do's and Don'ts

- **Do** keep the default journey focused on exercise selection, set entry, warmups and finishing.
- **Do** pair theme primary and on-primary colors and use the bundled public Geist font roles.
- **Do** preserve visible Finish, top picker search, the text-free exercise navigator and native IME handling.
- **Do** retain system insets, scroll end clearance, labeled actions and durable session state.
- **Do** keep original guidance prominent, keep active programs visible, and scope media coverage and build modes accurately.
- **Don't** add explanatory captions beneath page or section titles.
- **Don't** put content in a card, outline a control, or stack a fill on a fill.
- **Don't** spread the navigation rim gradient or Settings-specific palette across logging content.
- **Don't** restore exact MacroFactor parity as the current release criterion.
- **Don't** replace the intended original guidance with generic icons or confuse source-only fallback with a full content pack.
- **Don't** infer TalkBack, physical performance, tablet or universal large-font certification from source or screenshots.

## Review and correction in 0.5.2

Exercise history shares the recorded-set table with workout summaries, filling the content width and retaining actual metric families, warmups, unilateral/Myo components and RIR. Its dated workout header opens the saved workout. Edit workout opens an isolated durable draft, with explicit Save and discard confirmation; it never reuses the active workout. Name, date, notes, actuals, completion and effort are editable; set/exercise additions and removals remain reversible until Save. Invalid inputs block Save; stale saved records cannot be overwritten.

Progress photos are one line near the end of the Dashboard, with the day of the last one. Three large stretches there were too much for something done every few weeks. The line opens the Photos page, where Today stands first with a place for Front, Side and Back. An empty place opens the camera; the photo taken fills it and is saved, with Undo. Backing out of the camera leaves nothing open. The sheet is only for a day already saved and for photos from the library. The line can be turned off in Customize dashboard.

Dashboard uses Week/Month segments and calendar period arrows above its three counters; the repeated training bar chart is removed. Workload and its drilldown use the same selected range. Existing steps graphs are unchanged.
