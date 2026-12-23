# First run and navigation

New installations open the welcome poster. **Get started** leads to six short questions, answered by touching the thing itself:

1. **What will you log?** Training, food or both. Food turns the food log on.
2. **Pick your days.** The days someone can train become the weekly goal and, unless switched off, a ready-made week of editable templates: full body for one to three days, upper/lower for four, upper/lower/push/pull/legs for five and push/pull/legs for six or seven. Skipped when only food was chosen.
3. **Health Connect.** Optional. **Weight and steps** reads them from other health apps. **Workouts** and **Food** share what is logged here, and only the halves chosen in the first question are offered. Each is its own touch with its own Android permission, and all three start off. Left out on Android 8, which cannot have Health Connect.
4. **Your weight.** Optional. Typed in kilograms or pounds. A weight Health Connect just brought is already there, and a typed one always wins.
5. **Log with AI.** Optional, and only shown to someone who chose food. An example plate is read dish by dish, from the app's own food list and with nothing sent. Connect picks a provider and takes a key; Not now goes on without one. See [Logging a meal with AI](AI-LOGGING.md).
6. **Try it once.** A practice set and two practice rotis. Nothing done here is saved.

Every answer is saved as it is given and survives a restart. **Skip** opens the app at once; **Settings → Profile → Review setup** picks up where it was left. A setup left halfway in 0.16.0 or earlier opens on the same question. Ready-made workouts are only added to an app without templates. Name, height, gender, effort rating and rest timer are in Profile. Upgrades and old backups go straight to the app.

[DESIGN.md](../../DESIGN.md) describes how it looks and moves. The rest of this page dates from an earlier version of the navigation.

The navigation capsule now overlays root scrolling content, with the page continuing behind and around it to the bottom edge. There is no full-width backing strip or reserved navigation viewport. Exercise search floats above the capsule; the list extends beneath both, with trailing scroll space so final items can be brought clear. Its bottom anchor and tab touch areas remain fixed. The shared selected surface moves between tabs; selected icons respond gently. Vertical root scrolling briefly shifts the capsule material by at most 2dp and changes its depth, returning to rest after scrolling. The touch targets do not drift with that visual response. System Remove animations disables the scroll response; Compose state animations follow Android animation scaling. No navigation is hidden while scrolling.
