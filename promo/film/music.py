"""The film's music, written out and synthesised here, so nothing is borrowed.

D major, 100 beats a minute. A five-note tune on a small wooden bar, electric piano, bass and drums.
Chords change with the scenes in cues.json. sound.py mixes this under the sounds of the app.
"""
import numpy as np

RATE, BEAT, TAU = 48000, .6, 2 * np.pi

# From second, chord tones, bass note. Notes are numbered as on a MIDI keyboard: 62 is D4.
CHORDS = [
    (0, (57, 62, 64, 66), 38), (2.4, (57, 59, 64, 69), 33), (3.6, (57, 62, 66, 71), 35), (6, (59, 62, 66, 69), 43),
    (8.4, (57, 62, 66, 69), 42), (10.8, (57, 61, 64, 69), 45), (13.2, (57, 62, 64, 69), 45), (14.4, (57, 62, 66, 71), 35),
    (16.8, (59, 62, 66, 69), 43), (19.2, (59, 62, 66, 67), 40), (21.6, (57, 62, 64, 69), 45), (24, (62, 64, 66, 69), 38),
    (26.4, (62, 66, 69, 71), 43), (28.8, (62, 66, 69, 71), 35), (31.2, (61, 64, 69, 71), 45), (33.6, (59, 62, 66, 69), 43),
    (36, (59, 62, 64, 67), 36), (38.4, (59, 62, 66, 69), 43), (40.8, (57, 62, 64, 69), 45), (43.2, (59, 62, 66, 67), 40),
    (45.6, (), 33), (46.8, (62, 64, 66, 69), 38), (49.2, (62, 66, 69, 71), 43), (51.6, (61, 64, 69, 71), 45),
    (52.8, (62, 66, 69, 71), 35), (55.2, (61, 64, 69, 73), 37), (57.6, (62, 64, 66, 69), 38), (60, (59, 62, 66, 69), 43),
    (62.4, (59, 62, 66, 71), 35), (63, (57, 61, 64, 69), 33), (63.6, (59, 62, 67, 71), 43), (64.2, (57, 62, 66, 74), 38),
    (66, (57, 62, 64, 66), 38), (70.2, (), 38),
]
TUNE = [(0, 69), (.5, 71), (1, 74), (2, 78), (3, 76)]
TURN = [(0, 71), (.5, 74), (1, 76), (2, 81), (3, 78)]
REPLY = [(0, 78), (.5, 76), (1, 74), (2, 71), (3, 69)]
# Where each phrase starts, how loud, and whether a higher bar doubles it.
LEAD = [(0, TUNE, .7, 0), (6, REPLY, .62, 0), (12, [(0, 78), (1, 76), (2, 74), (3, 76)], .5, 0), (16.8, REPLY, .5, 0),
        (19.2, TUNE, .66, 0), (21.6, TURN, .8, 0), (24, TUNE, 1, 1), (26.4, TURN, 1, 1), (28.8, REPLY, .72, 0), (31.2, TUNE, .72, 0),
        (36, REPLY, .62, 0), (40.8, REPLY, .55, 0), (43.2, [(0, 71), (2, 78)], .5, 0),
        (46.8, [(0, 74), (1, 78), (2, 81), (3, 86)], .85, 0), (49.2, TURN, 1, 1), (52.8, REPLY, .7, 0),
        (55.2, [(0, 73), (1, 76), (2, 81), (3, 85)], .75, 0), (57.6, TUNE, 1, 1), (60, TURN, .8, 0),
        (66, [(0, 69), (.5, 71), (1, 74), (2, 81), (4, 74), (4.04, 78), (4.08, 81)], .95, 0)]


def pitch(note):
    return 440 * 2 ** ((note - 69) / 12)


def ticks(seconds):
    return np.arange(round(seconds * RATE)) / RATE


def soft(sound, attack=.002, release=.02):
    a, r = min(len(sound), round(attack * RATE)), min(len(sound), round(release * RATE))
    sound[:a] *= np.linspace(0, 1, a)
    sound[len(sound) - r:] *= np.linspace(1, 0, r)
    return sound


def passes(x, low=None, high=None, order=2):
    """Keep what is between two frequencies."""
    size = 1 << (len(x) + 4096).bit_length()
    f = np.fft.rfftfreq(size, 1 / RATE)
    gain = np.ones(len(f))
    if low:
        gain *= (f / low) ** order / (1 + (f / low) ** order)
    if high:
        gain *= 1 / (1 + (f / high) ** order)
    return np.fft.irfft(np.fft.rfft(x, size, axis=0) * (gain if x.ndim == 1 else gain[:, None]), axis=0)[:len(x)]


def add(bus, at, sound, gain=1., pan=0.):
    start = round(at * RATE)
    sound = sound[:max(0, len(bus) - start)]
    bus[start:start + len(sound)] += gain * sound[:, None] * np.sqrt([1 - pan, 1 + pan])


def bar(rng, note, seconds=1.7):
    """A wooden bar struck with a soft mallet."""
    t, f = ticks(seconds), pitch(note)
    sound = np.sin(TAU * f * t) * np.exp(-t / .5) + .3 * np.sin(TAU * f * 1.004 * t) * np.exp(-t / .42)
    sound += .3 * np.sin(TAU * f * 3.93 * t) * np.exp(-t / .13) + .11 * np.sin(TAU * f * 9.2 * t) * np.exp(-t / .04)
    felt = rng.standard_normal(len(t)) * np.exp(-t / .004)
    return soft(sound + .1 * passes(felt, 600, 5000), .0015, .2)


def piano(note, seconds, force):
    """Electric piano: a sine bent by another, brightest as it is struck."""
    t, f = ticks(seconds + .25), pitch(note)
    bend = force * (1.8 * np.exp(-t / .25) + .4)
    sound = np.sin(TAU * f * t + bend * np.sin(TAU * f * t)) * np.exp(-t / 1.3)
    sound += .09 * np.sin(TAU * f * 14 * t) * np.exp(-t / .05)
    return soft(sound, .003, .25)


def pad(note, seconds):
    t, f = ticks(seconds + .7), pitch(note)
    sound = sum(np.sin(TAU * f * k * d * t + k) / k ** 1.8 for k in (1, 2, 3, 4) for d in (.9975, 1.0028))
    return soft(sound, .45, .7)


def bass(note, seconds, slide=0):
    t = ticks(seconds)
    f = pitch(note) * 2 ** (-slide / 12 * np.exp(-t / .03))
    turn = TAU * np.cumsum(f) / RATE
    sound = np.sin(turn) + .24 * np.sin(2 * turn) + .13 * np.sin(3 * turn) + .05 * np.sin(5 * turn)
    return soft(np.tanh(1.5 * sound * (.55 + .45 * np.exp(-t / .18))), .004, .05)


def kick():
    t = ticks(.36)
    turn = TAU * (52 * t + 105 * .032 * (1 - np.exp(-t / .032)))
    return soft(np.tanh(1.7 * np.sin(turn) * np.exp(-t / .12)) + .16 * np.sin(TAU * 1900 * t) * np.exp(-t / .003), .0006, .05)


def clap(rng):
    t = ticks(.3)
    body = sum(np.where(t >= d, np.exp(-(t - d).clip(0) / k), 0) for d, k in ((0, .005), (.010, .005), (.021, .075)))
    return soft(passes(rng.standard_normal(len(t)) * body, 850, 5200), .0005)


def hat(rng, length=.028):
    t = ticks(length * 6)
    return soft(passes(rng.standard_normal(len(t)), 7200, 15000, 4) * np.exp(-t / length), .0005)


def rim():
    t = ticks(.09)
    return soft(np.sin(TAU * 1720 * t) * np.exp(-t / .009) + .7 * np.sin(TAU * 530 * t) * np.exp(-t / .016), .0004)


def tom(note):
    t = ticks(.42)
    turn = TAU * (pitch(note) * t + 40 * .03 * (1 - np.exp(-t / .03)))
    return soft(np.sin(turn) * np.exp(-t / .13), .001)


def level(t, points):
    return np.interp(t, *zip(*points))


def compose(length):
    rng, n = np.random.default_rng(11), round(length * RATE)
    lead, keys, low, drums, air, kicks = *(np.zeros((n, 2)) for _ in range(5)), []
    clock = np.arange(n) / RATE

    for at, phrase, loud, octave in LEAD:
        for beat, note in phrase:
            gain = loud * (1 if beat % 1 == 0 else .78)
            add(lead, at + beat * BEAT, bar(rng, note), .2 * gain, -.12)
            if octave:
                add(lead, at + beat * BEAT, bar(rng, note + 12), .085 * gain, .3)

    for (at, notes, root), (end, *_) in zip(CHORDS, CHORDS[1:]):
        span = end - at
        for i, note in enumerate(notes):
            add(air, at, pad(note, span), .02, (i - 1.5) * .45)
        # Chords, off the beat. The quiet places hold one instead.
        held = at < 3.6 or at in (43.2, 45.6) or at >= 60
        stabs = [(0, span)] if held else [(b * BEAT, d) for b, d in ((0, .72), (1.5, .42), (2.5, .8)) if b * BEAT < span]
        for beat, seconds in stabs:
            for i, note in enumerate(notes):
                force = .62 if held else (1 if beat else .85)
                add(keys, at + beat + i * .006, piano(note, seconds, force), .058 * (1.1 if held else 1), (i - 1.5) * .3)
        # Bass
        if at < 3.6:
            continue
        if held:
            add(low, at, bass(root, min(span, 3.2)), .16 if at != 45.6 else .12)
            continue
        for beat, step, seconds in ((0, 0, .4), (.75, 0, .2), (1.5, 12 if root < 41 else -5, .3), (2.5, 0, .42), (3.5, 7 if root < 41 else 2, .24)):
            if beat * BEAT < span:
                add(low, at + beat * BEAT, bass(root + step, seconds, 2 if beat == 1.5 else 0), .2)

    # Drums. Each part: from, until, then which pieces play.
    parts = [(3.6, 8.4, "k"), (8.4, 13.2, "kch"), (14.4, 19.2, "krh"), (19.2, 23.4, "krhs"), (24, 33, "kchs"), (33.6, 42.6, "kchs"),
             (46.8, 52.8, "kchs"), (52.8, 57, "kch"), (57.6, 61.8, "kchs")]
    beat_drum, hand, wood = kick(), clap(rng), rim()
    shut, open_hat, shaker = ([hat(rng, long) for _ in range(6)] for long in (.022, .055, .014))
    for start, end, pieces in parts:
        for step in range(round((end - start) / (BEAT / 4))):
            at, spot = start + step * BEAT / 4, step % 16
            swing = .012 if step % 2 else 0
            if spot in (0, 8) or spot == 6:
                add(drums, at, beat_drum, .19 if spot != 6 else .11)
                kicks.append((at, 1 if spot != 6 else .5))
            if "c" in pieces and spot in (4, 12):
                add(drums, at, hand, .19, .06)
            if "r" in pieces and spot in (4, 11):
                add(drums, at, wood, .055, -.3)
            if "h" in pieces and step % 2 == 0:
                add(drums, at, (open_hat if spot % 4 == 2 else shut)[step // 2 % 6], .12 if spot % 4 == 2 else .075, .22)
            if "s" in pieces and step % 2:
                add(drums, at + swing, shaker[step // 2 % 6], .045, -.42)
    # A turn into the next part, and a wash as it lands.
    for at in (8.4, 14.4, 33.6, 57.6):
        for i, note in enumerate((50, 47, 43)):
            add(drums, at - BEAT * (.75 - .25 * i), tom(note), .1, (i - 1) * .4)
    for at, loud in ((24, 1), (46.8, 1.15), (57.6, .7)):
        t = ticks(2.6)
        for pan in (-.6, .6):
            add(drums, at, soft(passes(rng.standard_normal(len(t)), 3800, 13000) * np.exp(-t / .75), .002), .1 * loud, pan)
        kicks.append((at, 1))
    # The four words, each struck.
    for i, at in enumerate((62.4, 63, 63.6, 64.2)):
        add(drums, at, beat_drum, .22)
        add(drums, at, hand, .17)

    # The electric piano starts behind a door that opens towards 24, and again after the photograph.
    door = level(clock, [(0, .3), (3.6, .15), (14.4, .4), (24, 1), (42.6, .9), (43.4, .1), (46.7, .1), (46.8, 1), (62, 1), (66, .45)])
    keys = passes(keys, high=950) * (1 - door)[:, None] + passes(keys, high=9000) * door[:, None]
    low = passes(low, high=1100)
    # The kick makes room for itself.
    room = np.ones(n)
    for at, deep in kicks:
        i = round(at * RATE)
        t = ticks(.42)[:n - i]
        room[i:i + len(t)] = np.minimum(room[i:i + len(t)], 1 - .34 * deep * np.exp(-t / .1) * np.minimum(1, t / .004))
    # The tune answers itself from side to side.
    echo, gap = lead.copy(), round(.45 * RATE)
    for turn in range(1, 5):
        back = np.zeros_like(lead)
        back[gap * turn:] = lead[:n - gap * turn, ::-1 if turn % 2 else 1]
        echo += passes(back, 300, 3200) * .3 ** turn
    # One hall for everything but the bass.
    t = ticks(1.9)
    send = echo * .5 + keys * .32 + air * .5 + drums * .07
    wet = np.zeros_like(lead)
    size = 1 << (n + len(t)).bit_length()
    for side in range(2):
        tail = passes(rng.standard_normal(len(t)), 260, 5200) * np.exp(-t / .36) * np.minimum(1, t / .02)
        tail /= np.linalg.norm(tail)
        late = round(.025 * RATE)
        heard = np.fft.irfft(np.fft.rfft(send[:, side], size) * np.fft.rfft(tail, size))[:n]
        wet[late:, side] = heard[:n - late]
    return echo + (keys + low + air + wet * .75) * room[:, None] + drums
