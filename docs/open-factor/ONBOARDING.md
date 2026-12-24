# First run and navigation

New installations open the welcome poster. **Get started** leads to a few short questions, answered by touching the thing itself:

1. **What will you log?** Training, food or both. Both are chosen to begin with. Food turns the food log on.
2. **Pick your days.** The days someone can train become the weekly goal and, unless switched off, a ready-made week of editable templates: full body for one to three days, upper/lower for four, upper/lower/push/pull/legs for five and push/pull/legs for six or seven. Skipped when only food was chosen.
3. **Health Connect.** Optional. **Weight and steps** reads them from other health apps. **Workouts** and **Food** share what is logged here, and only the halves chosen in the first question are offered. Each is its own touch with its own Android permission, and all three start off. Left out on Android 8, which cannot have Health Connect.
4. **What's your goal?** Only for someone who chose food. Lose weight, stay as I am or gain weight. Not now goes on without a goal, and the two questions marked below are left out.
5. **Your weight.** Optional without a goal. Typed in kilograms or pounds. A weight Health Connect just brought is already there, and a typed one always wins. With a goal the page is **About you** and also asks height, age and woman, man or other, all needed for the sum.
6. **Daily steps.** *With a goal.* Drag across the page; it starts at 8,000. Below it, how the rest of the day is spent.
7. **The plan.** *With a goal.* The title says it: "67 kg in March". Pull the edge to another weight, pick a pace, and see how it adds up behind ⓘ. Tap the number to type your own calories instead. See [Calorie goals](CALORIE-GOALS.md).
8. **Log with AI.** Optional, and only shown to someone who chose food. An example plate is read dish by dish, from the app's own food list and with nothing sent. Connect picks a provider and takes a key; Not now goes on without one. See [Logging a meal with AI](AI-LOGGING.md).
9. **You're set.** What the answers came to: the first workout with its day and week, and the day's calories. With both halves, touching either one opens the app there. Nothing is logged.

Every answer is saved as it is given and survives a restart. **Skip** opens the app at once; **Settings → Profile → Review setup** picks up where it was left. A setup left halfway in 0.16.0 or earlier opens on the same question. Ready-made workouts are only added to an app without templates. Name, effort rating and rest timer are in Profile, and so are height and gender. The goal can be set or changed later from Food, with the same pages. Upgrades and old backups go straight to the app.

How it looks and moves is in `features/onboarding`; [DESIGN.md](../../DESIGN.md) has the rules behind it. The rest of this page dates from an earlier version of the navigation.

The navigation capsule now overlays root scrolling content, with the page continuing behind and around it to the bottom edge. There is no full-width backing strip or reserved navigation viewport. Exercise search floats above the capsule; the list extends beneath both, with trailing scroll space so final items can be brought clear. Its bottom anchor and tab touch areas remain fixed. The shared selected surface moves between tabs; selected icons respond gently. Vertical root scrolling briefly shifts the capsule material by at most 2dp and changes its depth, returning to rest after scrolling. The touch targets do not drift with that visual response. System Remove animations disables the scroll response; Compose state animations follow Android animation scaling. No navigation is hidden while scrolling.
