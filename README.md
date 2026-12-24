<a href="https://aarsh21.github.io/open-factor/"><img src="docs/media/open-factor-poster.jpg" alt="Open Factor on a phone, beside the words: Open Factor. Your workouts and your food, in one free app."></a>

# Open Factor

**Your workouts and your food, in one free app.**

Open Factor is an Android app for people who train. It replaces your gym notebook and your calorie counter: plan your week, log your workouts, track what you eat and see your progress. There are no ads, no subscription and no account, and it works offline.

[**Download**](https://github.com/aarsh21/open-factor/releases/latest/download/open-factor.apk) &nbsp;·&nbsp; [Website](https://aarsh21.github.io/open-factor/) &nbsp;·&nbsp; [Video, 70 seconds](docs/media/open-factor.mp4) &nbsp;·&nbsp; [What’s new in 0.22.0](docs/open-factor/releases/v0.22.0.md)

<img src="docs/media/screens.webp" alt="Five screens: a number pad with plus 2.5, a finished workout with three personal records, 40 sets this week, a day of food at 1,264 kcal, and a search for roti typed in Gujarati">

## Train with a plan

Pick the days you can train and get a ready-made week, or build your own templates and programs. Open Factor shows what’s next, and every set is filled in with what you did last time. Tap the tick or swipe to log it, or press +2.5 first. The rest timer starts by itself, and the plate calculator shows what goes on the bar.

- **1,345 exercises,** with instructions and a map of the muscles they work. 619 have video.
- **Swap an exercise** for something similar when a machine is taken.
- **Progress:** personal records, estimated one-rep max, sets per week and per muscle, body weight and progress photos.

## Track what you eat

1,861 everyday foods and dishes from every state and union territory of India, measured in rotis, katoris and glasses. Search by any name: *roti*, *phulka* and *રોટલી* find the same thing. The list is on your phone, along with thousands of packets sold in India that you can scan.

- **A calorie goal with a date on it.** Choose the weight you want and see when you would reach it, with the calories and protein for each day. [Every part of the sum is shown](docs/open-factor/CALORIE-GOALS.md). Or type your own, or have none.
- **Log from a photo or a sentence,** with your own AI key. You check the list before it is logged.
- **Sources for every number.** Estimates are marked, and [the limits are written down](docs/open-factor/FOOD-DATA.md).

You can leave the food log off.

## Your data

There is no account. What you log stays on your phone unless you turn on one of these:

- **Health Connect:** bring in weight and steps, share workouts and food. Each has its own switch.
- **Your own sync server.** [It’s small](backend/server/README.md), and [the sync guide](docs/open-factor/SYNC.md) says what is shared and what never is.
- **Reading meals with your own AI key.** [This page says exactly what is sent](docs/open-factor/AI-LOGGING.md).

You can back up everything to one file and restore it on another phone.

Exercise videos need a connection the first time you watch them, and the app looks for a new version once a day. You choose when videos may use mobile data, and you can turn the daily check off.

## Install

You need **Android 8.0 or newer**. Open Factor isn’t on the Play Store yet.

1. On your phone, [**download the app**](https://github.com/aarsh21/open-factor/releases/latest/download/open-factor.apk).
2. Open `open-factor.apk`. If Android asks, allow your browser to install apps.
3. Tap **Install**.

When there’s a new version, the app shows what it brings and installs it when you tap. Your log is kept. It’s still a good habit to save a copy now and then: **Settings → Back up and export**.

> **Open Factor is in beta.** It’s good for everyday use, with a few rough edges. [Tell us about them](https://github.com/aarsh21/open-factor/issues), with your phone model, Android version and app version. Issues are public, so leave out your backup and your photos.

## What’s next

Better Indian food data, if the National Institute of Nutrition lets us use its tables. A smoother app, from what you tell us. Then iOS and watches.

## Support the project

Open Factor is free and will stay free. If it helps you, you can give any amount by UPI to **`padiaaarsh@okicici`**, star the project, or tell a friend at the gym.

<img src="docs/media/upi-donate.png" alt="A code to give to Open Factor by UPI, padiaaarsh@okicici" width="160">

## Building it

Kotlin and Jetpack Compose, in [`openfactor/`](openfactor). Start with [building](docs/open-factor/BUILDING.md), [contributing](CONTRIBUTING.md) and [the design rules](DESIGN.md). The website is in [`site/`](site) and the video in [`promo/film/`](promo/film).

## Credits

**[Jeff Nippard](https://www.youtube.com/@JeffNippard)**, for the exercise videos. **Everkinetic**, for exercise drawings. **Vercel** and **basement.studio**, for Geist. The full list is in [CREDITS.md](CREDITS.md).

Made by [aarsh21](https://github.com/aarsh21) and [Rash419](https://github.com/Rash419). GitHub’s contributor graph also counts history this project inherited.

## Licence

The code is [MIT](LICENSE). Exercise videos, photos and other media aren’t covered by it and belong to their owners.
