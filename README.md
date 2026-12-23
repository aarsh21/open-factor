# Open Factor

**A free, open-source workout and food log for Android.**

Open Factor helps you log your gym sessions without the clutter. Pick an exercise, watch how it's done, write down your weight and reps, and save your workout. That's it. No required account, no subscription, no ads.

> **Open Factor is in beta.** It works well for everyday logging, but expect a few rough edges. Your [feedback and bug reports](https://github.com/aarsh21/open-factor/issues) help make it better.

[**⬇️ Download the latest version**](https://github.com/aarsh21/open-factor/releases/latest/download/open-factor.apk) · [What's new in 0.21.0](docs/open-factor/releases/v0.21.0.md)

[![Open Factor in 49 seconds: log a set, watch the exercise, see your week](docs/media/open-factor-intro-poster.jpg)](docs/media/open-factor-intro.mp4)

**▶ [Watch the 49-second intro](docs/media/open-factor-intro.mp4)**

## What you can do with it

- **Start in under a minute.** Pick training, food or both, tap the days you can train, and a ready-made week is waiting. Connect Health Connect on the way, if you use it. Every question can be skipped.
- **Log your workouts quickly.** Type your weight and reps on a built-in number pad made for the gym, then swipe a set to mark it done (or swipe the other way to delete it). Each empty set shows what you lifted last time: **one tap logs it again**, or press +2.5 to beat it. A plate calculator tells you what to load on the bar.
- **Learn every exercise.** Search more than 1,300 exercises. Many come with demonstration videos from several camera angles, photos, step-by-step instructions, and a body map showing which muscles they work.
- **Follow a plan.** Start from a ready-made weekly routine (Upper/Lower, Push/Pull/Legs, Bro split or Full body), build your own templates, or set up a longer program.
- **Swap exercises on the fly.** Machine taken? Pick a similar exercise for the same muscles, using the equipment your gym actually has.
- **Keep notes.** Leave yourself reminders on an exercise, like seat height or grip, and see what you wrote last time.
- **Know what's next.** The home screen picks the next workout in your rotation and starts it with one tap.
- **Log what you eat, if you want to.** Turn on the food log to count meals with Indian food in mind: about 1,860 everyday foods and dishes from every state and union territory, under their Hindi, regional and local-script names, measured in rotis and katoris, plus thousands of packets sold in India. Scan a barcode, and if the app doesn't know it, copy the label once and it will. Logged something under the wrong meal? Hold it and drag it over. It works offline, every number names its source, and [the limits are written down](docs/open-factor/FOOD-DATA.md).
- **Get a calorie goal that fits you.** Lose, stay or gain: say how you spend your days, pull the line to the weight you want, pick a pace, and see your calories, protein and the date you’d get there. Every part of the sum is shown, [with its source and its limits](docs/open-factor/CALORIE-GOALS.md). Or type your own number, or have none.
- **Log a whole meal with AI, with your own key.** Photograph your plate or write “2 rotis, dal and a katori of rice”, check the list and log it. Tell it once that your roti is millet and it remembers. If a barcode isn’t known, photograph the pack and the label is copied for you to check. Works with OpenAI, Claude, Gemini, OpenRouter, OpenCode Go, Grok, Mistral and others, or your own server. It is off until you add a key. Your photo goes straight to the provider you picked, and [this page says exactly what is sent and kept](docs/open-factor/AI-LOGGING.md).
- **Rest timer.** A big countdown starts by your thumb after each set, with optional notifications.
- **See your progress.** Personal records when you finish a workout, estimated one-rep max and strength charts for every exercise, workout history, a weekly calendar, charts of which muscles you've trained, body weight trends, step counts and progress photos.
- **Connect to Health Connect.** Bring in your weight, body fat and daily steps from other health apps. If you turn it on, Open Factor also shares your finished workouts, and the food you log with its calories, protein, carbs, fat and the other nutrients it knows. Each has its own switch, and Open Factor only ever changes or removes records it wrote itself.
- **Make it yours.** Light or dark mode, five color themes, kilograms or pounds.
- **Updates itself when you say so.** Open Factor looks for a new version on GitHub once a day, shows what it brings and installs it when you tap. You can turn the looking off.
- **Local by default.** Log offline without signing up. Export a full backup and restore it on another phone, or opt into syncing completed workouts with a server you control.

> **Good to know:** Exercise videos stream over the internet the first time you watch them, and recently watched videos are kept for a while afterwards. By default they only start streaming by themselves on Wi‑Fi or other unmetered networks; in **Settings → Exercise videos**, choose **Fast start on Wi‑Fi** to preload the beginning of visible guides on unmetered connections. Choose **Tap to play** to avoid automatic downloads or **Always** to allow automatic mobile streaming. Reading a meal with AI needs a connection, too. Everything else (logging, photos, instructions and muscle maps) works without one.

## Optional self-hosting

Open Factor can sync finished workouts across Android devices. A [small Go server](backend/server/README.md) uses one SQLite volume and serves only the sync API and health checks. It doesn't require the exercise video service. An [optional Compose overlay](backend/server/README.md#run-sync-and-rustfs-as-one-compose-project) runs the video API and RustFS alongside Sync.

```sh
cd backend/server
docker compose up -d --build
docker compose exec server openfactor user add athlete
```

Put [HTTPS in front of the service](backend/server/README.md), then use **Sign in to sync** on first launch or **Settings → Server & sync** later. **Get started** skips sign-in. Sign in to download your history. If the phone already has finished workouts, choose **Sync my workouts** to share them. Manage devices from the same screen. The server URL is for the app, not a browser. Sync is new in 0.12.0, so back up first.

The server operator can read synced sessions, including notes. Active workouts, photos, body measurements, Health Connect data, templates and settings stay local. Edits and deletions sync too, so **keep independent backups**. See the [sync guide](docs/open-factor/SYNC.md).

## How to install

Open Factor isn't on the Google Play Store yet, so you install it directly:

1. On your Android phone, tap [**Download the latest version**](https://github.com/aarsh21/open-factor/releases/latest/download/open-factor.apk).
2. Open the downloaded file (`open-factor.apk`).
3. If Android asks, allow your browser or file app to **install unknown apps**. This is normal for apps from outside the Play Store.
4. Tap **Install**, then open Open Factor and follow the short setup.

You'll need **Android 8.0 or newer**.

### Updating

Install the new version over the old one the same way, and your workouts are kept. To be safe, save a backup first under **Settings → Back up and export** and keep the file somewhere outside the app.

## Need help or found a bug?

[Open an issue](https://github.com/aarsh21/open-factor/issues) and tell us what happened. It helps to include your phone model, your Android version and the Open Factor version (shown in Settings). Please don't attach your backup file or progress photos, since issues are public.

## What's next

- **Better Indian food data**, if the National Institute of Nutrition lets us use its tables.
- **A smoother app overall:** polishing the everyday experience based on your feedback.
- **More platforms:** iOS, wearables and other integrations.

## Support Open Factor

Open Factor is free and will stay free, with no ads. If it helps your training and you'd like to support its development, you can donate directly by UPI:

**UPI ID: `padiaaarsh@okicici`**

<img src="docs/media/upi-donate.png" alt="Scan to donate to Open Factor by UPI (padiaaarsh@okicici)" width="200">

Scan the code with any UPI app (Google Pay, PhonePe, Paytm, BHIM) or enter the UPI ID. Every contribution is appreciated, and starring the project on GitHub or sharing it with a gym friend helps too.

## Thank you

- **[Jeff Nippard](https://www.youtube.com/@JeffNippard)**: a huge thank you for the exercise demonstration videos. They make it much easier to learn each movement with good form.
- **Everkinetic** for exercise illustrations, and **Vercel / basement.studio** for the Geist Sans and Geist Serif fonts.

See [CREDITS.md](CREDITS.md) for full details.

## Current contributors

- [aarsh21](https://github.com/aarsh21) — creator and maintainer.
- [Rash419](https://github.com/Rash419) — contributor.

This list refers to the current Open Factor project. GitHub's automatically generated contributor graph also includes inherited repository history, which is preserved.

## For developers

Open Factor is a native Android app written in Kotlin with Jetpack Compose. Build instructions, media packaging and release details are in [docs/open-factor/BUILDING.md](docs/open-factor/BUILDING.md). If you'd like to contribute, see [CONTRIBUTING.md](CONTRIBUTING.md).

## License

The app's code is free and open source under the [MIT License](LICENSE). Exercise videos, photos and other media are not covered by that license. They belong to their original owners.
