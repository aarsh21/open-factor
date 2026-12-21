"""Add a timed evidence column beside the two uncut Android recordings (Pillow + FFmpeg)."""
import argparse
import json
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[2]
FONT = ROOT / 'openfactor/app/src/main/res/font/geist_sans.ttf'
PAPER, INK, GREY = '#f4f3ef', '#141516', '#565858'
ACCENT, PASS = '#c93d19', '#087153'
PHONES = (920, 1408)


def stages(report):
    clock = report['timeline']
    data = report['offline']
    if any(report[key] != data for key in ('reopened', 'afterUpload', 'server', 'phoneA', 'phoneB')):
        raise ValueError('Evidence mismatch')
    workout = f"{data['weightKg']} kg × {data['reps']}"
    return [
        (0, 'Setup', 'Two phones.\nOne account.', 'Both histories start empty.\nOnly the sync link to A is cut.', 'Empty history', 'Empty history'),
        (clock['secondPhoneEmpty'], 'Log offline', 'Barbell bench\npress', f'Phone A logs {workout}.\nPhone B stays empty.', 'Server unreachable', 'No workouts'),
        (clock['savedWithZeroRemoteRows'], 'Local save', 'Saved on A.', 'The server still has zero workouts\nand zero upload receipts.', 'Saved locally', 'No workouts'),
        (clock['forceStopped'], 'Process death', 'Force-stop.\nThen relaunch.', 'Android stops the app process.\nThe sync link is still down.', 'Restarting offline', 'No workouts'),
        (clock['reopenedOffline'], 'Recovery', 'Still there.', f"The new process reads {workout}\nfrom storage. One upload is pending.", 'Saved locally', 'No workouts'),
        (clock['endpointRestored'], 'Reconnect', 'Sync again.', 'Restore the connection to A.\nThen pull the workout on B.', 'Reconnected', 'Receiving next'),
        (clock['bothPhonesShowingWorkout'], 'Verified', 'Same set.\nBoth phones.', f'{workout} on A, B and the server.\nBoth IDs and timestamps match.', 'Matched', 'Matched'),
    ]


def panel(report, index, stage, folder):
    _, label, title, caption, left, right = stage
    image = Image.new('RGBA', (1920, 1080), PAPER)
    draw = ImageDraw.Draw(image)
    accent = PASS if label == 'Verified' else ACCENT

    def text(x, y, value, size=26, weight=500, color=INK, anchor='lt'):
        font = ImageFont.truetype(str(FONT), size)
        font.set_variation_by_axes([weight])
        for line in value.splitlines():
            draw.text((x, y), line, font=font, fill=color, anchor=anchor)
            y += round(size * (1.32 if size < 40 else 1.06))

    for i in range(3):
        draw.rounded_rectangle((80 + i * 14, 79 - (i % 2) * 8, 89 + i * 14, 107 + (i % 2) * 8), 4, INK)
    text(136, 78, 'Open Factor', 37, 650)
    text(809, 85, 'SYNC TEST    /    ANDROID 15', 21, 570, GREY, 'rt')
    draw.line((80, 153, 809, 153), '#c8c8c3', 2)
    text(80, 246, f'0{index + 1}     /     {label.upper()}', 26, 630, accent)
    text(76, 316, title, 89, 615)
    text(80, 548, caption, 36, 440, GREY)
    clock = report['timeline']
    saved = stage[0] >= clock['savedWithZeroRemoteRows']
    restarted = stage[0] >= clock['reopenedOffline']
    info = report['offline']
    records = '0 workouts' if not saved else ('1 workout   /   1 receipt' if label == 'Verified' else '0 workouts   /   0 receipts')
    if label == 'Reconnect':
        records = 'Sync in progress'
    details = [
        ('GO  /  SQLITE', records),
        ('PROCESS A', f"{report['pidBefore']}  →  {report['pidAfter']}" if restarted else report['pidBefore'] if label != 'Process death' else 'Stopped'),
        ('ID PREFIXES', f"{info['id'][:8]}   /   {info['setId'][:8]}" if saved else 'Awaiting workout'),
    ]
    for i, (key, value) in enumerate(details):
        y = 737 + i * 69
        draw.line((80, y, 809, y), '#cfceca', 2)
        text(80, y + 23, key, 22, 580, GREY)
        text(809, y + 21, value, 27, 570, INK, 'rt')
    text(80, 993, 'Two emulator captures   /   Local TLS server   /   Synthetic data', 22, 490, GREY)
    for x, name, status in zip(PHONES, 'AB', (left, right)):
        text(x, 43, f'PHONE {name}', 24, 650)
        text(x + 432, 43, status, 24, 570, accent if name == 'A' or label == 'Verified' else GREY, 'rt')
        draw.rounded_rectangle((x - 4, 90, x + 435, 1033), 34, INK)
        draw.rounded_rectangle((x, 94, x + 431, 1029), 30, (0, 0, 0, 0))
    image.save(folder / f'{index}.png')


def render(folder):
    for role in ('restart', 'B'):
        if 'OK (1 test)' not in (folder / f'{role}.log').read_text():
            raise ValueError(f'Incomplete instrumentation run: {role}')
    report = json.loads((folder / 'evidence.json').read_text())
    end = report['timeline']['verified'] - .2
    timeline = stages(report)
    with TemporaryDirectory() as tmp:
        sequence = Path(tmp) / 'frames.txt'
        with sequence.open('w') as out:
            for i, stage in enumerate(timeline):
                panel(report, i, stage, sequence.parent)
                stop = timeline[i + 1][0] if i + 1 < len(timeline) else end
                out.write(f"file '{i}.png'\nduration {stop - stage[0]:.3f}\n")
            out.write(f"file '{len(timeline)-1}.png'\n")
        filters = [f'color=white:s=1920x1080:r=25:d={end}[base]']
        for i, x in enumerate(PHONES):
            offset = report['secondRecorderOffset'] if i else 0
            filters.append(f'[{i}:v]setpts=PTS-STARTPTS+{offset}/TB,scale=432:936:flags=lanczos[phone{i}]')
            filters.append(f'[{"a" if i else "base"}][phone{i}]overlay={x}:94[{"ab" if i else "a"}]')
        filters.extend(['[ab][2:v]overlay=0:0[layout]', 'color=0xca4018:s=1920x6:r=25[progress]',
                        f'[layout][progress]overlay=x=\'W*(t/{end}-1)\':y=H-h:shortest=1'])
        subprocess.run(['ffmpeg', '-hide_banner', '-loglevel', 'error', '-y', '-filter_complex_threads', '3',
                        '-i', folder / 'A.mp4', '-i', folder / 'B.mp4', '-f', 'concat', '-i', sequence,
                        '-filter_complex', ';'.join(filters), '-t', str(end), '-an', '-c:v', 'libx264', '-threads', '4',
                        '-pix_fmt', 'yuv420p', '-crf', '16', '-preset', 'fast', '-movflags', '+faststart',
                        folder / 'open-factor-sync.mp4'], check=True)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('recording', type=Path)
    render(parser.parse_args().recording)
