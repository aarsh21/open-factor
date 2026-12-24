# The film

[`docs/media/open-factor.mp4`](../../docs/media/open-factor.mp4): 70 seconds, 1080p at 60 frames a second. It is a web page with a clock. `render.mjs` asks the page for every sixtieth of a second, photographs it, and joins the pictures with the sound. `cues.json` says when everything happens; `music.py` plays the score and `sound.py` adds the taps on top.

```sh
npm install --no-save playwright-core && pip install numpy   # once, plus ffmpeg and Chromium
CHROME=/path/to/chrome node promo/film/render.mjs            # the film, its poster and the site's share picture
CHROME=/path/to/chrome node promo/film/render.mjs 4.5 13.4   # only these seconds, as stills
```

The app on the phone is recorded, not drawn. The recordings show small exercise photos that belong to their owners, so they are not in Git. To make them again, use a throwaway emulator (1080 × 2400) filled by `DemoDataSeed`, slow the app's animations five times, record, and speed the recordings up five times to 60 frames a second. Put them in `takes/`:

| Take | What happens |
| --- | --- |
| `start` | Start Pull on the first page |
| `plan` | First run, Pick your days: Tuesday, then Saturday |
| `tick` | Two sets ticked, the third swiped |
| `rest`, `plates` | A set ticked and the rest counting down; the plate calculator, 70 to 117.5 kg |
| `library` | Exercises: Upper Back, then a scroll |
| `finish` | Finish, and the summary |
| `history`, `muscles` | Bench press, Muscles to History; the dashboard scrolled to the body map |
| `type`, `addfood`, `backday` | રોટલી typed, added, and back to the day |
| `photo`, `read`, `logged` | A plate photographed with a note, the foods arriving (sped up two and a half times, not five), and Log |

The meal is read by a real AI model. It took 25 seconds, and the film skips most of the wait. The camera of the emulator was pointed at [this public domain photo](https://commons.wikimedia.org/wiki/File:Gujarati_Thali_with_Rotlo,_Kadhi,_Olo,_Gol.jpg), with more table added above and below it.

The frame numbers in `TAKES_A` to `TAKES_E` belong to these recordings. New ones need new numbers.
