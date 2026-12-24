The app opens sooner and answers sooner. Nothing looks or works differently.

## What is faster

- **Opening the app.** In our test with years of workouts and food, it was ready to use in less than half the time, and its first page was on the screen more than a third sooner. With less data you gain less.
- **Finishing a workout** and **opening a past one** hold up the screen for a much shorter moment, tested with 2,000 workouts.
- **Starting a workout, logging a set and logging a food** respond sooner.
- The app needs less memory, so Android can keep it ready for longer.

Scrolling, typing and changing tabs were already quick and feel the same. These are measurements on an Android emulator; a phone will differ. The numbers, and how to repeat them, are in [Performance](../PERFORMANCE.md#against-the-published-0221-2026-12-25).

## How your history is kept

Workouts are now kept on the phone in small files instead of one large one, so saving a workout no longer rewrites years of training. Your existing history opens as it is and moves over the first time a workout changes. Each of these files is kept twice, so a damaged one is read from its copy and repaired. Backups are the same as before, in both directions, and restoring one now writes every file afresh, so it also repairs files that were damaged.

## Before you update

Package `org.openfactor.app`, Android 8.0 or newer. No new permissions.

**Save a backup and keep it somewhere private before updating.** Install the new version over the old one. Don't uninstall first: that removes your workouts and photos.

Testing used Android emulators with made-up data, not a physical phone.
