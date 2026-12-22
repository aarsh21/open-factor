#!/usr/bin/env python3
"""Write the product file from openfactor/foods/products.txt, values copied by hand from makers' own labels.

Every row names the page it was read from. Figures stay in the source table as printed, per 100 or per serving,
and are converted here. --check validates the table and compares the committed file without writing it.
"""
import argparse
import datetime
import re
import sys
from urllib.parse import urlsplit

from food_tables import ASSETS, FOODS, NUTRIENTS, problems, read_table, rows, text, write_table

SOURCE = FOODS / 'products.txt'
TARGET = ASSETS / 'foods/products.tsv'
HEAD = ('barcode', 'name', 'brand', 'pack', 'unit', 'serving') + NUTRIENTS + ('source', 'checked')
CELLS = ('barcode', 'name', 'brand', 'pack', 'unit', 'serving', 'per') + NUTRIENTS + ('url', 'date', 'note')
KJ_PER_KCAL = 4.184
MOST_MILLIGRAMS = {'sodium': 40000, 'calcium': 4000, 'iron': 200}
FIRST_DATE = datetime.date(2026, 12, 1)
# Calorie databases are copied from elsewhere, so they are never a source for a label.
DATABASES = ('fatsecret', 'myfitnesspal', 'healthifyme', 'nutritionix', 'openfoodfacts', 'calorieking', 'snapcalorie',
             'eatthismuch', 'nutritionvalue', 'fitelo', 'tarladalal', 'wikipedia')


def figure(value, name):
    """A printed number, or None for a blank. Energy may be printed in kilojoules only."""
    match = re.fullmatch(r'(\d+(?:\.\d+)?)(kJ)?', value)
    if not value:
        return None
    if not match or (match[2] and name != 'kcal'):
        raise ValueError(f'{name} is not a printed number: {value}')
    return float(match[1]) / (KJ_PER_KCAL if match[2] else 1)


def barcode_is_valid(code):
    """GS1 check digit, which catches most misread digits."""
    if not re.fullmatch(r'\d{8}|\d{12,14}', code):
        return False
    return sum(int(digit) * (3 if place % 2 else 1) for place, digit in enumerate(reversed(code))) % 10 == 0


def words(*parts):
    return ' '.join(re.findall(r'\w+', ' '.join(parts).casefold()))


def nutrients(row):
    """Values per 100 g or ml from the printed ones, still None where the label is silent."""
    per = figure(row['per'], 'per')
    if not per:
        raise ValueError('per is missing or zero')
    values = {name: figure(row[name], name) for name in NUTRIENTS}
    return {name: None if value is None else value * 100 / per for name, value in values.items()}


def source_problems(row):
    found, link = [], urlsplit(row['url'])
    if link.scheme != 'https' or '.' not in link.netloc or len(link.path) < 2 or link.query or link.fragment:
        found.append('source must be a plain https page')
    if any(name in link.netloc for name in DATABASES):
        found.append('source is a calorie database, not a label')
    try:
        day = datetime.date.fromisoformat(row['date'])
        if not FIRST_DATE <= day <= max(datetime.date.today(), FIRST_DATE + datetime.timedelta(days=31)):
            found.append('date read is out of range')
    except ValueError:
        found.append('date read is not a date')
    return found


def shape_problems(row):
    found = []
    if len(re.findall(r'\w', row['name'])) < 3 or not row['brand']:
        found.append('name or brand missing')
    if len(row['name']) > 70 or any('\t' in value for value in row.values()):
        found.append('name too long or tab in a cell')
    if row['barcode'] and not barcode_is_valid(row['barcode']):
        found.append('barcode fails its check digit')
    if row['unit'] not in ('g', 'ml'):
        found.append('unit must be g or ml')
    if row['pack'] and not re.fullmatch(r'\d+(\.\d+)? (g|kg|ml|l)', row['pack']):
        found.append(f"pack is not a size: {row['pack']}")
    serving = figure(row['serving'], 'serving')
    if serving is not None and not 1 <= serving <= 750:
        found.append('serving size out of range')
    return found


def value_problems(row):
    n = nutrients(row)
    found = problems({**n, 'alcohol': None})
    found += [f'{name} is too high for milligrams' for name, most in MOST_MILLIGRAMS.items() if (n[name] or 0) > most]
    if float(row['per']) != 100 and row['serving'] != row['per']:
        found.append('per must be 100 or the serving size')
    return found


def check(row):
    found = []
    for test in (shape_problems, value_problems, source_problems):
        try:
            found += test(row)
        except ValueError as error:
            found.append(str(error))
    return found


def product(row):
    n, link = nutrients(row), urlsplit(row['url'])
    return {**{name: row[name] for name in HEAD[:6]}, **{name: text(n[name], name) for name in NUTRIENTS},
            'source': link.netloc.removeprefix('www.') + link.path, 'checked': row['date']}


def load(lines):
    """Products and every error, from (line number, cells) pairs."""
    products, errors, codes, names = [], [], {}, {}
    for number, cells in lines:
        if len(cells) != len(CELLS):
            errors.append(f'line {number}: {len(cells)} columns, expected {len(CELLS)}')
            continue
        row = dict(zip(CELLS, cells))
        found = check(row)
        for seen, key, label in ((codes, row['barcode'], 'barcode'), (names, words(row['brand'], row['name'], row['pack']), 'product')):
            if key and seen.setdefault(key, number) != number:
                found.append(f'{label} repeats line {seen[key]}')
        errors += [f"line {number}, {row['brand']} {row['name']}: {problem}" for problem in found]
        if not found:
            products.append(product(row))
    return products, errors


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true', help='compare the committed file instead of writing it')
    options = parser.parse_args()
    products, errors = load(rows(SOURCE))
    if errors:
        sys.exit('\n'.join(errors[:40]))
    if not options.check:
        write_table(TARGET, HEAD, products)
    elif not TARGET.exists() or read_table(TARGET) != products:
        sys.exit(f'{TARGET.name} is out of date: run python3 tooling/build_product_labels.py')
    print(f'{len(products)} products from {len({p["brand"] for p in products})} brands, '
          f'{sum(bool(p["serving"]) for p in products)} with a serving size, {sum(bool(p["barcode"]) for p in products)} with a barcode')


if __name__ == '__main__':
    main()
