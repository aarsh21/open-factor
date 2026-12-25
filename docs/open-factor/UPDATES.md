# Updates

Open Factor can update itself from this repository's [releases](https://github.com/aarsh21/open-factor/releases). The code is in `features/update`.

## What is sent

Once a day while the app is open, or when someone opens **Settings → What's new**, it asks GitHub for the address of the newest release. If that is newer, it also reads two small files of that release: `artifact.json` (size and checksum) and `whats-new.json` (what changed). The app itself is downloaded only after a tap on **Update**.

These are ordinary downloads. GitHub sees the phone's internet address, as with any website. No account, version, device name or anything from the log is sent. **Look for new versions** on the same page turns the daily look off; looking by hand still works. After a look that failed, the next one by itself waits three hours.

## What is checked

1. The size and SHA-256 of the file against `artifact.json` of the same release. A file that differs is deleted.
2. That it is Open Factor, newer than this one, and signed with the same key. A file whose signature cannot be read is refused.
3. Android checks the signature again, asks the person, and installs it. The app never installs anything by itself.

A copy signed with another key, such as a debug build or a fork, can't be replaced by our release. It never looks, and shows only its own notes.

## When it speaks up

- Once per version, at most once in three days, on a root page, never during a workout. After **Not now**, a dot on Settings and one row at its top remain.
- The page after an update shows everything since the version last opened. A new installation shows nothing.
- An unfinished download is kept in the app's cache and continued. It is deleted the first time the updated app looks again.
- **Try again** after a failed download first asks which version is out now, in case that one was withdrawn or replaced.

## Not covered

- [Nightly releases](RELEASING.md#nightly-releases). The app never offers one. A nightly itself is offered the next stable version.
- A release that has been taken back: the app never goes to an older version.
- Android closes the app when it installs an update. A workout in progress is saved and continues when it is opened again.
