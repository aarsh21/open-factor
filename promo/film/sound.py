"""Render the film's sound: the app being used, over the music in music.py.

    python3 sound.py out.wav seconds
"""
import json
from pathlib import Path
import sys
import wave

import numpy as np

from music import compose

RATE = 48000
BEAT = 60 / 100
TAU = 2 * np.pi
FOLEY, MUSIC = .3, 1.  # how loud the app is, and the music


def frames(seconds):
    return round(RATE * seconds)


def time(seconds):
    return np.arange(frames(seconds)) / RATE


def put(track, at, sound, gain=1., pan=0.):
    start = frames(at)
    lo, hi = max(0, -start), min(len(sound), len(track) - start)
    if lo >= hi:
        return
    x = sound[lo:hi]
    if x.ndim == 1:
        x = x[:, None] * np.sqrt([1 - pan, 1 + pan])
    track[start + lo:start + hi] += gain * x


def ramp(x):
    x = np.clip(x, 0, 1)
    return x * x * (3 - 2 * x)


def filtered(x, response):
    # Leave space between the tail and attack in the circular transform.
    size = 1 << (len(x) + 8191).bit_length()
    f = np.fft.rfftfreq(size, 1 / RATE)
    return np.fft.irfft(np.fft.rfft(x, size) * response(f))[:len(x)]


def band(rng, t, low, high):
    # A strip of noise, with the same energy at each width.
    x = filtered(rng.standard_normal(len(t)), lambda f:
                 (1 - 1 / (1 + (f / low)**4)) / (1 + (f / high)**4))
    return x / max(x.std(), 1e-9)


def contact(rng, size=1., decay=.035, grit=.3, resonance=None):
    """Short knock. The small, stiff parts stop moving first."""
    t = time(decay * 7)
    # Only tune the main shell resonance. The edge still changes with size.
    modes = [(291 * size, .6, 1.3), (resonance or 727 * size, .72, 1),
             (1631 * size, .41, 2), (3120 * size, .19, 3.8)]
    shell = sum(level * np.sin(TAU * freq * t) * np.exp(-loss * t / decay)
                for freq, level, loss in modes)
    surface = band(rng, t, 920, 6400) * np.exp(-t / .005)
    surface += .41 * band(rng, t, 1850, 7800) * np.exp(-t / (.48 * decay))
    return (shell + grit * surface) * ramp(t / .001) * ramp((t[-1] - t) / .004)


def slide(rng, seconds, bright=1.):
    """A moving edge. Crossfade from the soft scrape to the fine one."""
    t = time(seconds)
    u = ramp(t / seconds)
    cloth = band(rng, t, 140, 650 * bright)
    paper = band(rng, t, 720, 3900 * bright)
    return ((1 - u) * cloth + .63 * u * paper) * (4 * u * (1 - u))**1.5


def friction(rng, span):
    """Finger on the line. The scrape narrows and rises as it moves up."""
    t = time(span)
    u = ramp(t / span)
    rub = np.zeros(len(t))
    for step in range(9):
        center = 330 * 1.31**step
        rub += band(rng, t, .8 * center, 1.18 * center) * np.exp(-((8*u - step)/.96)**2)
    return rub * (4 * u * (1 - u))**.5 * (1 - .48 * u)


def touch(track, rng, cue, run, photo, gap=1.):
    at, kind = cue['at'], cue['kind']
    # A is shared by the tap, tick and drag cues. Both runs of food share D.
    a, d = 880., 587.33
    if kind == 'tap':
        put(track, at, contact(rng, .87, .024, resonance=a / 2), .14, .1)
    elif kind == 'tick':
        put(track, at, contact(rng, 1., .056, resonance=a), .21)
        put(track, at + .021, contact(rng, 1.71, .014, resonance=a * 2), .09, .18)
    elif kind == 'key':
        put(track, at, contact(rng, rng.uniform(1.5, 1.9), .012, .58, d * 2), .103)
        put(track, at + .046, contact(rng, .9, .009, resonance=d), .035)
    elif kind == 'shutter':
        # Curtain, latch, then the quieter return.
        put(track, at, contact(rng, .82, .021, .95, d), .18)
        put(track, at + .009, slide(rng, .075, 1.5), .082, -.23)
        put(track, at + .032, contact(rng, 1.82, .011, .75, d * 2), .14)
        put(track, at + .108, contact(rng, .64, .029, .8, d), .17, .23)
    elif kind == 'finish':
        put(track, at, contact(rng, .41, .105, resonance=d / 2), .26)
        put(track, at - .43 - BEAT / 2, slide(rng, .43, 1.9)[::-1], .078)
        for pan in (-.7, .7):
            put(track, at, slide(rng, 1.36), .089, pan)
    elif kind == 'land':
        size = .74 * 1.19**min(run, 5)
        put(track, at, contact(rng, size, .076, .16, d), .24, -.14 + .09 * min(4, run))
        if photo:
            # Each result spreads out a little further from the centre.
            width = .29 + .14 * min(run, 4)
            # Clear the next impact. Let the last one fan out fully.
            span = min(1.04, max(.08, gap - .075))
            for pan in (-width, width):
                put(track, at, slide(rng, span, 1.35), .103, pan)
    elif kind == 'drag':
        span = cue['until'] - at
        put(track, at, contact(rng, .86, .019, resonance=a / 2), .13)
        if span > .001:
            put(track, at, friction(rng, span), .082)
        put(track, cue['until'], contact(rng, 1.18, .036, resonance=a), .155)


def effects(length, scenes, touches):
    rng = np.random.default_rng(7)
    track = np.zeros((frames(length), 2))
    run, last = 0, -10
    for index, cue in enumerate(touches):
        at = cue['at']
        following = touches[index + 1:]
        gap = next((c['at'] - at for c in following if c['kind'] == 'land'), 2.)
        photo = scenes['photo'] <= at < scenes['goal']
        if cue['kind'] == 'land':
            run = run + 1 if at - last < 2 * BEAT else 0
            last = at
        touch(track, rng, cue, run, photo, gap)

    # A soft lift, paper sliding, then the five phones fanning out.
    for name, span, colour, level in [
        ('open', 1.55, .78, .069), ('plan', .52, 1.32, .056),
        ('log', .31, 1.7, .04), ('rest', .66, .7, .053),
        ('library', 1.05, 1.56, .06), ('stronger', .81, 1.2, .065),
        ('food', 1.16, .76, .093), ('search', .37, 1.27, .061),
        ('goal', .69, 1., .064), ('end', 1.3, .72, .091)
    ]:
        start = scenes[name] - (0 if name in ('open', 'end') else span * .4)
        put(track, start, slide(rng, span, colour), level)
    for i in range(5):
        put(track, scenes['themes'] + i * .104, slide(rng, .78, 1 + .1 * i),
            .045, (i - 2) * .39)
    for offset, pan in [(.38, .34), (1.47, -.28), (2.26, .22)]:
        put(track, scenes['library'] + offset, slide(rng, .48, 1.93), .052, pan)
    # The name lands and the sound of the room dies away.
    put(track, scenes['end'], contact(rng, .39, .23, .17, 293.665), .19)
    # One short stamp for each hard cut.
    for i in range(4):
        at = scenes['free'] + i * BEAT
        put(track, at, contact(rng, .48, .064, .43), .29)
        put(track, at + .007, slide(rng, .092, 1.8), .086)
    return track


def room(track):
    """A shared room with different reflections at the two ears."""
    rng = np.random.default_rng(31)
    t = time(1.6)
    size = 1 << (len(track) + len(t) - 2).bit_length()
    source = np.fft.rfft(track.mean(axis=1), size)
    for ch in range(2):
        ir = band(rng, t, 250, 4600) * np.exp(-4.6 * t) * ramp((t - .025) / .04)
        ir *= .21 / np.linalg.norm(ir)
        ir[frames(.025 + ch * .006)] += .14
        ir[frames(.071 - ch * .012)] += .09
        ir[frames(.147 + ch * .036)] += .066
        track[:, ch] += np.fft.irfft(source * np.fft.rfft(ir, size))[:len(track)]


def render(seconds, cues):
    scenes = {s['name']: s['at'] for s in cues['scenes']}
    touches = sorted(cues['touches'], key=lambda c: c['at'])
    length = cues['length']
    mix = effects(length, scenes, touches)
    room(mix)
    for ch in range(2):
        mix[:, ch] = filtered(mix[:, ch], lambda f: f**6 / (f**6 + 35**6))
    mix = FOLEY * np.tanh(4.78 * mix) + MUSIC * compose(length)
    mix = .84 * np.tanh(mix / .84)
    # Remove the small DC component left by the soft clipper.
    for ch in range(2):
        mix[:, ch] = filtered(mix[:, ch], lambda f: f**4 / (f**4 + 29**4))
    # Clear any room tail just before the flood and the first photo result.
    photo = next((c['at'] for c in touches if c['kind'] == 'land'
                  and scenes['photo'] <= c['at'] < scenes['goal']), None)
    for at in [photo] + [c['at'] for c in touches if c['kind'] == 'finish']:
        if at is None or not 0 <= at <= length:
            continue
        end = frames(at)
        start = max(0, end - frames(BEAT / 2))
        fade = min(start, frames(.065))
        mix[start - fade:start] *= ramp(np.linspace(1, 0, fade))[:, None]
        mix[start:end] = 0
        attack = mix[end:end + frames(.0005)]
        attack *= ramp(np.linspace(0, 1, len(attack)))[:, None]
    if not np.isfinite(mix).all():
        raise ValueError('Non-finite samples in the mix')
    out = np.zeros((frames(seconds), 2))
    put(out, 0, mix)
    n = min(len(mix), len(out))
    fade = min(n, frames(.055))
    out[:fade] *= ramp(np.linspace(0, 1, fade))[:, None]
    out[n - fade:n] *= ramp(np.linspace(1, 0, fade))[:, None]
    return out


if __name__ == '__main__':
    cues = json.loads(Path(__file__).with_name('cues.json').read_text())
    audio = render(float(sys.argv[2]), cues)
    with wave.open(sys.argv[1], 'wb') as file:
        file.setnchannels(2)
        file.setsampwidth(2)
        file.setframerate(RATE)
        file.writeframes(np.rint(audio * 32767).astype('<i2').tobytes())
