#!/usr/bin/env python3
"""Synthetic years of training and food, as the private files of a DISPOSABLE Open Factor install.

Everything is generated: no real person's log, photos or keys. It builds on generate_workout_fixture.py,
adds meals, own foods, saved meals, a gym, templates, body measurements and pictures, and writes the data
the way the app keeps it: a small snapshot, archives of a few weeks of workouts and one archive of food per month.
"""
import argparse
import csv
from datetime import date, datetime, time, timedelta
import hashlib
import io
import json
from pathlib import Path
import random
import sys
from xml.sax.saxutils import escape

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'tooling'))
from generate_workout_fixture import generate  # noqa: E402
from storage_snapshot import checksum  # noqa: E402

ASSETS = ROOT / 'openfactor/app/src/main/assets'
NUTRIENTS = ['kcal', 'protein', 'carbs', 'fat', 'fibre', 'sugars', 'satfat', 'sodium', 'calcium', 'iron']
KINDS = {'table': 'TABLE', 'analysed': 'ANALYSED', 'labels': 'LABELS', 'published recipe': 'PUBLISHED_RECIPE', 'recipe': 'RECIPE', 'maker': 'MAKER'}
SIZES = {
    # workouts, days of food, own foods, saved meals, templates, photo days
    'new': (6, 7, 3, 1, 2, 0),
    'year': (180, 365, 40, 8, 6, 6),
    'years': (2_000, 1_095, 300, 40, 24, 16),
}


def serving(food, rng):
    label, grams = food['measure']
    return dict(foodId=food['id'], name=food['name'], kind=food['kind'], cite=food['cite'], per100=food['per100'],
                grams=round(grams * rng.choice([1, 1, 1, 2, .5]), 2), measure=[label, grams])


def nutrition(days, own, saved, end, rng):
    with (ASSETS / 'foods/catalog.tsv').open(encoding='utf-8', newline='') as table:
        rows = [row for row in csv.DictReader(table, delimiter='\t', quoting=csv.QUOTE_NONE) if row['measures'] and row['kind'] in KINDS]
    foods = []
    for row in rows:
        label, grams = row['measures'].split(';')[0].rsplit('=', 1)
        foods.append(dict(id=row['id'], name=row['name'], kind=KINDS[row['kind']], cite=row['cite'],
                          per100=[float(row[n]) if row[n] else None for n in NUTRIENTS], measure=(label, float(grams))))
    # People eat a few dozen things most days and something else now and then.
    usual, entries = rng.sample(foods, 60), []
    for back in range(days - 1, -1, -1):
        day = end - timedelta(days=back)
        for meal, hour, count in (('BREAKFAST', 8, 2), ('LUNCH', 13, 3), ('SNACKS', 17, 1), ('DINNER', 20, 3)):
            if back == 0 and meal in ('SNACKS', 'DINNER'):
                continue
            for index in range(count):
                at = int(datetime.combine(day, time(hour, index)).timestamp() * 1_000)
                food = rng.choice(usual) if rng.random() < .85 else rng.choice(foods)
                entries.append(serving(food, rng) | dict(id=f'food-{back}-{meal}-{index}', date=str(day), meal=meal, loggedAt=at))
    mine = [dict(id=f'own-{n}', name=f'Synthetic {rng.choice(foods)["name"]} {n}'[:110], kind='CUSTOM', per100=rng.choice(foods)['per100'],
                 measures=[['bowl', 180]], updatedAt=n + 1) for n in range(own)]
    meals = [dict(id=f'meal-{n}', name=f'Synthetic tiffin {n}', updatedAt=n + 1, items=[serving(rng.choice(usual), rng) for _ in range(4)])
             for n in range(saved)]
    return dict(entries=entries, foods=mine, meals=meals, goals=dict(kcal=2200, protein=120))


def pictures(count, end, folder, rng):
    """Photos the size a phone takes, made of soft coloured noise: one per pose and day."""
    if not count:
        return []
    from PIL import Image  # Only the photo pages need Pillow.
    folder.mkdir(parents=True, exist_ok=True)
    grain = Image.effect_noise((3024, 4032), 18)
    records = []
    for index in range(count):
        photos = {}
        for pose in ('front', 'side', 'back'):
            soft = Image.frombytes('RGB', (24, 32), rng.randbytes(24 * 32 * 3)).resize((3024, 4032), Image.Resampling.BICUBIC)
            image = io.BytesIO()
            Image.blend(soft, Image.merge('RGB', (grain,) * 3), .2).save(image, 'JPEG', quality=88)
            photos[pose] = hashlib.sha256(image.getvalue()).hexdigest()
            (folder / photos[pose]).write_bytes(image.getvalue())
        records.append(dict(id=f'photos-{index}', date=str(end - timedelta(days=index * 14)), photos=photos, notes=''))
    return records


def archive(folder, records):
    """Archives are named after what is in them, which is how the app knows one is undamaged."""
    content = json.dumps(records, ensure_ascii=False, separators=(',', ':')).encode()
    name = hashlib.sha256(content).hexdigest()
    (folder / f'{name}.json').write_bytes(content)
    return name


def preferences(values):
    lines = ["<?xml version='1.0' encoding='utf-8' standalone='yes' ?>", '<map>']
    for name, value in values.items():
        if isinstance(value, bool):
            lines.append(f'    <boolean name="{name}" value="{str(value).lower()}" />')
        else:
            lines.append(f'    <string name="{name}">{escape(value)}</string>')
    return '\n'.join(lines + ['</map>', ''])


def build(size, end, seed=21):
    workouts, days, own, saved, templates, photo_days = SIZES[size]
    rng = random.Random(seed)
    catalog = json.loads((ASSETS / 'catalog.json').read_text())
    data = generate(catalog, workouts=workouts, seed=seed, end_date=end - timedelta(days=1))
    data['nutrition'] = nutrition(days, own, saved, end, rng)
    equipment = json.loads((ASSETS / 'equipment.json').read_text())['uuidIndex']
    data['gyms'] = [dict(id='synthetic-gym', name='Everything gym', equipmentIds=[k for k, v in equipment.items() if v.get('type') == 'equipment'])]
    ids = [entry['exerciseId'] for workout in data['history'][:12] for entry in workout['exercises']]
    data['routines'] = [dict(id=f'template-{n}', name=f'Synthetic template {n + 1}', exerciseIds=ids[n:n + 6]) for n in range(templates)]
    data['bodyMeasurements'] = [dict(id=f'body-{n}', date=str(end - timedelta(days=n * 14)), centimeters=dict(waist=84.0, chest=101.5),
                                     visualBodyFatPercent=17.0) for n in range(min(120, workouts // 5))]
    data['preferences'] |= dict(foodTracking=True, videoStreaming='TAP_TO_PLAY')
    return data, photo_days, rng


def divided(workouts, size=32):
    """Newest first, whole files counted from the oldest: how HistoryPieces lays a long history out."""
    newest = len(workouts) % size
    return [part for part in [workouts[:newest], *(workouts[at:at + size] for at in range(newest, len(workouts), size))] if part]


def write(output, size, end, version, one_file=False):
    if output.exists():
        raise SystemExit(f'{output} already exists')
    data, photo_days, rng = build(size, end)
    prefs = output / 'shared_prefs'
    prefs.mkdir(parents=True)
    data['progressPhotos'] = pictures(photo_days, end, output / 'no_backup/progress-photos', rng)
    workouts, eaten = data.pop('history'), data['nutrition'].pop('entries')
    archives = output / 'files/workout-history' / hashlib.sha256(b'open_factor').hexdigest()
    archives.mkdir(parents=True)
    months = {}
    for entry in eaten:
        months.setdefault(entry['date'][:7], []).append(entry)
    pieces = [archive(archives, part) for part in ([workouts] if one_file else divided(workouts))]
    food = {month: archive(archives, own) for month, own in months.items()}
    data |= dict(history=[], storageHistory=pieces[0] if len(pieces) == 1 else pieces, storageFood=food)
    if len(pieces) > 1:
        data['storageHistoryChecksum'] = checksum(pieces)
    data['nutrition']['entries'] = []
    (prefs / 'open_factor.xml').write_text(preferences(dict(data=json.dumps(data, ensure_ascii=False, separators=(',', ':')))), encoding='utf-8')
    (output / 'today').write_text(f'{end}\n')  # The emulator's clock is set to it, whenever this is used.
    # Nothing one-off in the way of a journey: no sign-in invitation, release notes, update look-up or permission question.
    (prefs / 'sync-welcome.xml').write_text(preferences(dict(decided=True)))
    (prefs / 'app-updates.xml').write_text(preferences(dict(looks=False, seen=version)))
    (prefs / 'notification-permission.xml').write_text(preferences(dict(requested=True)))
    print(f'{output}: {len(workouts):,} workouts, {len(eaten):,} foods eaten, '
          f'{len(data["nutrition"]["foods"])} own foods, {len(data["progressPhotos"]) * 3} photos')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--size', choices=SIZES, default='years')
    parser.add_argument('--end-date', type=date.fromisoformat, default=date.today())
    parser.add_argument('--version', default='99.0.0', help='The version whose release notes count as read')
    parser.add_argument('--one-file', action='store_true', help='All workouts in one archive, which is all that versions before 0.23 can read')
    args = parser.parse_args()
    write(args.output, args.size, args.end_date, args.version, args.one_file)


if __name__ == '__main__':
    main()
