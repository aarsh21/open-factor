<a href="https://aarsh21.github.io/open-factor/"><img src="docs/media/open-factor-poster.jpg" alt="Open Factor on a phone, beside the words: Open Factor. Track workouts and calories in one app."></a>

# Open Factor

**Track workouts and calories in one app.**

Open Factor is free for Android and works offline. No ads, no subscription, no account.

[**Download**](https://github.com/aarsh21/open-factor/releases/latest/download/open-factor.apk) &nbsp;·&nbsp; [Website](https://aarsh21.github.io/open-factor/) &nbsp;·&nbsp; [Video, 70 seconds](docs/media/open-factor.mp4) &nbsp;·&nbsp; [What’s new in 0.27.0](docs/open-factor/releases/v0.27.0.md)

<img src="docs/media/screens.webp" alt="Five screens: a number pad with plus 2.5, a finished workout with three personal records, 40 sets this week, a day of food at 1,264 kcal, and a search for roti typed in Gujarati">

## Train with a plan

Choose your training days and get a weekly plan, or build your own. Repeat a workout from history to see the weights you used that day, warm-ups included. The rest timer starts by itself, and the plate calculator shows what goes on the bar.

- **1,345 exercises,** with instructions and the muscles worked. 619 have video.
- **Share a template** with a friend. They can put it straight into their split.
- **Swap an exercise** for something similar when a machine is taken.
- **Track your progress:** personal records, estimated one-rep max, sets per week and per muscle, body weight and progress photos.

## Track Indian food

1,861 foods and dishes, measured in rotis, katoris and glasses. Search in Indian languages: *roti*, *phulka* and *રોટલી* find the same thing. You can also scan thousands of packets sold in India.

- **Set your goal weight** and see when you could reach it, with the calories and protein for each day. [How it’s calculated](docs/open-factor/CALORIE-GOALS.md).
- **Log a meal from a photo** or a sentence. Requires your own AI key.
- **Share a day of food** as a picture. Pick a design and preview exactly what goes out.
- **Sources for every number.** Estimates are marked. [Where the numbers come from](docs/open-factor/FOOD-DATA.md).

You can leave the food log off.

To try the app with sample workouts and meals, turn on **Larp mode** in Settings. Turn it off or restart the app to return to your own data.

## Your data

Your log stays on your phone. You choose whether to share your data with one of these:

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
