#!/usr/bin/env python3
"""Copy the source records the food catalog cites out of the published archives.

Run only when a citation changes. The archives stay outside the repository; the rows used are committed
under openfactor/foods/sources so that anyone can rebuild and check the catalog without downloading anything.
"""
import argparse
import csv
import json
import re
import statistics
import sys
import zipfile

from food_tables import COLUMNS, FOODS, NUTRIENTS, SOURCES, problems, rows, sheets, text, write_table

USDA_NUMBERS = {'kcal': ('208', '957', '958'), 'protein': ('203',), 'carbs': ('205',), 'fat': ('204',), 'fibre': ('291', '293'),
                'sugars': ('269', '269.3'), 'satfat': ('606',), 'sodium': ('307',), 'calcium': ('301',), 'iron': ('303',),
                'alcohol': ('221',), 'water': ('255',)}
COFID = {'protein': 9, 'carbs': 11, 'fat': 10, 'kcal': 12, 'sugars': 16, 'satfat': 27, 'alcohol': 23, 'water': 7}
COFID_MINERALS = {'sodium': 7, 'calcium': 9, 'iron': 12}
# Saturated fat and sugars sit in separate volumes of the Japanese table, so they stay unknown.
JAPAN = {'kcal': 6, 'water': 7, 'protein': 9, 'fat': 12, 'fibre': 18, 'carbs': 20, 'sodium': 23, 'calcium': 25, 'iron': 28, 'alcohol': 59}
OFF = {'kcal': 'energy-kcal_100g', 'protein': 'proteins_100g', 'carbs': 'carbohydrates_100g', 'fat': 'fat_100g',
       'fibre': 'fiber_100g', 'sugars': 'sugars_100g', 'satfat': 'saturated-fat_100g', 'sodium': 'sodium_100g',
       'calcium': 'calcium_100g', 'iron': 'iron_100g', 'alcohol': 'alcohol_100g'}
MILLIGRAMS = ('sodium', 'calcium', 'iron')


def citations():
    found = set()
    for name in ('foods.txt', 'dishes-cofid.txt'):
        for _, cells in rows(FOODS / name):
            for cell in cells[:2]:
                found |= {re.sub(r'^(minerals|fibre)=', '', part)
                          for part in cell.lstrip('~').split(';') if re.match(r'(minerals=|fibre=)?(usda|fndds|cofid|label|jp):', part)}
    return found


def load_json(path):
    archive = zipfile.ZipFile(path)
    return next(iter(json.loads(archive.read(next(n for n in archive.namelist() if n.endswith('.json')))).values()))


def extract_usda(paths, wanted):
    ids = {w[5:] for w in wanted if w.startswith('usda:') and not w.startswith('usda:=')}
    names = {w[6:] for w in wanted if w.startswith('usda:=')}
    codes = {w[6:] for w in wanted if w.startswith('fndds:')}
    found = {}
    for path in paths:
        for food in load_json(path):
            code = str(food.get('foodCode', ''))
            if code in codes:
                key = 'fndds:' + code
            elif str(food['fdcId']) in ids:
                key = f"usda:{food['fdcId']}"
            elif food['description'] in names and food.get('dataType') == 'SR Legacy':
                key = 'usda:=' + food['description']
            else:
                continue
            if key in found:
                sys.exit(f'{key} matches two records')
            amounts = {}
            for item in food['foodNutrients']:
                amounts.setdefault(str(item.get('nutrient', {}).get('number')), item.get('amount'))
            values = {n: next((amounts[c] for c in numbers if amounts.get(c) is not None), None)
                      for n, numbers in USDA_NUMBERS.items()}
            found[key] = {'cite': key, 'id': f"fndds:{code}" if code else f"usda:{food['fdcId']}", 'name': food['description'],
                          'dataset': food.get('dataType', ''), **{n: text(v, n) for n, v in values.items()}}
    return found


def cofid_value(cell):
    """CoFID writes 'Tr' for a trace and 'N' for present in an unknown amount; the second is not a zero."""
    cell = cell.strip().strip('()')
    return 0.0 if cell == 'Tr' else None if cell in ('', 'N') else float(cell)


def extract_cofid(path, wanted):
    book = sheets(path)
    minerals = {row[0]: row + [''] * 20 for row in book['1.4 Inorganics'][3:] if row}
    found = {}
    for row in book['1.3 Proximates'][3:]:
        row = row + [''] * 40
        key = 'cofid:' + row[0]
        if key not in wanted:
            continue
        values = {n: cofid_value(row[i]) for n, i in COFID.items()}
        values.update({n: cofid_value(minerals[row[0]][i]) for n, i in COFID_MINERALS.items()})
        values['fibre'] = cofid_value(row[25])
        method = 'AOAC'
        if values['fibre'] is None:
            values['fibre'], method = cofid_value(row[24]), 'NSP'
        if values['fibre'] is None:
            method = ''
        elif values['carbs'] is not None:
            # CoFID carbohydrate leaves fibre out. The app shows total carbohydrate everywhere.
            values['carbs'] += values['fibre']
        found[key] = {'cite': key, 'id': key, 'name': row[1], 'dataset': 'CoFID 2021', 'detail': row[2].replace('\t', ' '),
                      'fibre_method': method, **{n: text(v, n) for n, v in values.items()}}
    return found


def japan_value(cell):
    """The Japanese table writes 'Tr' for a trace, '(1.2)' for an estimate and '-' for not measured, which is not a zero."""
    cell = cell.strip().strip('()').rstrip('†').strip()
    return 0.0 if cell == 'Tr' else None if cell in ('', '-', '*') else float(cell)


def extract_japan(path, wanted):
    names = {cells[0]: cells[1] for _, cells in rows(SOURCES / 'japan-names.txt')}
    found = {}
    for row in sheets(path)['表全体'][12:]:
        key = 'jp:' + (row[1] if len(row) > 1 else '')
        if key in wanted:
            row = row + [''] * 80
            found[key] = {'cite': key, 'id': key, 'name': names[key], 'dataset': 'Standard Tables of Food Composition in Japan 2020',
                          'fibre_method': 'AOAC', 'detail': row[3].replace('\u3000', ' ').strip(),
                          **{n: text(japan_value(row[i]), n) for n, i in JAPAN.items()}}
    return found


def off_rows(path):
    csv.field_size_limit(10 ** 9)
    with open(path, encoding='utf-8', newline='') as stream:
        yield from csv.DictReader(stream, delimiter='\t')


def off_nutrients(row):
    values = {}
    for name, column in OFF.items():
        try:
            values[name] = float(row[column]) * (1000 if name in MILLIGRAMS else 1)
        except (TypeError, ValueError):
            values[name] = None
    return {**dict.fromkeys(COLUMNS), **values}


def bounds_ok(rules, n):
    names = {'p': 'protein', 'c': 'carbs', 'f': 'fat'}
    return all((n[names[r[0]]] > float(r[2:])) if r[1] == '>' else (n[names[r[0]]] < float(r[2:])) for r in rules.split())


def extract_labels(products, wanted):
    found = {}
    for _, (name, include, exclude, rules, basis) in rows(FOODS / 'labels.txt'):
        if 'label:' + name not in wanted:
            continue
        picked = {}
        for row in products:
            title = row['product_name']
            if not re.search(include, title, re.I) or re.search(exclude, title, re.I):
                continue
            n = off_nutrients(row)
            if any(n[k] is None for k in NUTRIENTS[:4]) or problems({**n, 'fibre': None, 'sugars': None, 'satfat': None}):
                continue
            if bounds_ok(rules, n):
                brand = row['brands'].split(',')[0].strip().lower() or row['code']
                picked[(brand, n['kcal'], n['protein'], n['carbs'], n['fat'])] = (row['code'], n)
        if len(picked) < 5:
            sys.exit(f'{name}: only {len(picked)} usable labels')
        values = {}
        for key in NUTRIENTS[:-1]:  # iron is almost never printed on Indian packs, so it stays unknown
            known = [n[key] for _, n in picked.values() if n[key] is not None]
            values[key] = statistics.median(known) if len(known) >= max(4, 0.35 * len(picked)) else None
        if basis == 'available' and values['fibre'] is not None:
            values['carbs'] += values['fibre']
        energy = sorted(n['kcal'] for _, n in picked.values())
        found['label:' + name] = {
            'cite': 'label:' + name, 'id': 'label:' + name.replace(' ', '-'), 'name': f'Median of {len(picked)} Indian pack labels',
            'dataset': 'Open Food Facts', **{n: text(v, n) for n, v in values.items()},
            'detail': f'middle half {energy[len(energy) // 4]:.0f}-{energy[len(energy) * 3 // 4]:.0f} kcal; barcodes '
                      + ' '.join(sorted(code for code, _ in picked.values()))}
    return found


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--usda', nargs='+', required=True, help='SR Legacy, Foundation and FNDDS JSON zips')
    parser.add_argument('--cofid', required=True, help='CoFID 2021 workbook')
    parser.add_argument('--japan', required=True, help='Standard Tables of Food Composition in Japan 2020, main workbook')
    parser.add_argument('--off', required=True, help='tab separated Open Food Facts rows sold in India')
    options = parser.parse_args()
    wanted = citations()
    found = extract_usda(options.usda, wanted)
    found.update(extract_cofid(options.cofid, wanted))
    found.update(extract_japan(options.japan, wanted))
    found.update(extract_labels(list(off_rows(options.off)), wanted))
    lost = sorted(wanted - set(found))
    if lost:
        sys.exit('No source record for:\n' + '\n'.join(lost))
    head = ('cite', 'id', 'dataset', 'name') + COLUMNS + ('fibre_method', 'detail')
    write_table(SOURCES / 'records.tsv', head, [found[key] for key in sorted(found)])
    print(f'{len(found)} source records written')


if __name__ == '__main__':
    main()
