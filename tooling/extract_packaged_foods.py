#!/usr/bin/env python3
"""Write the packaged food file from Open Food Facts rows sold in India.

Open Food Facts is community typed, so only rows with all four main values that pass the energy and sum
checks are kept. --check applies the same rules to the committed file and needs no download.
"""
import argparse
import re
import sys
import unicodedata

from extract_food_sources import off_nutrients, off_rows
from food_tables import ASSETS, FOODS, MAIN, NUTRIENTS, energy_gap, number, problems, read_table, rows, text, write_table

HEAD = ('barcode', 'name', 'brand', 'pack', 'unit', 'serving') + NUTRIENTS
TARGET = ASSETS / 'foods/packaged.tsv'
# Above 3 g of sodium in 100 g only salt, seasoning, pickles and the like are possible; elsewhere it is a unit slip.
SODIUM_LIMIT = 3000
SALTY = re.compile(r'salt|namak|masala|magic|pickle|achar|sauce|soya?\b|soup|chow|podi|chutney|paste|electro|rehydration|aam pa|jalani|'
                   r'manchurian|raita|thokku|peri|spice|season|pizza mix|hot and sour|knorr', re.I)
# 100 g of a dry food holds close to 100 g of food. Far less means the label's one serving was typed in as 100 g.
DRY_SOLIDS = 62
DRY = re.compile(r'\b(biscuits?|cookies?|chips|wafers?|namkeen|bhujia|sev|mixture|khakhra|chakli|papad|rusk|crackers?|puffs?|crusties|nachos|popcorn|'
                 r'(pea|wal|hazel)?nuts?|almonds?|cashews?|pista|pistachios?|makhana|seeds?|oats|muesli|granola|flakes|cereal|vermicell?i|'
                 r'noodles|spaghetti|macaroni|flour|atta|besan|maida|sooji|rava|rice|dal|chana|chocolates?|cacao|bars?|laddoos?|brittle|toffee|'
                 r'cand(y|ies)|whey|isolate|gainer|protein powder|pre-?workout|premix|coffee mix|malt|sugar|jaggery|honey|dates|ghee|oil|'
                 r'(peanut|almond|cashew) butter|mustard seeds)\b', re.I)
MOIST = re.compile(r'ice ?cream|kulfi|sundae|cone\b|milk|shake|smoothie|sauce|ketchup|yogh?urt|curd|paneer|tofu|pickle|chutney|thecha|\bdips?\b|spread|'
                   r'dressing|mayo|cheese|bread|\bpav\b|pizza|kulcha|sandwich|cooked|soup|batter|dhokla|momo|sausage|patty|cutlet|tikki|shotz|frozen|bao\b|'
                   r'roll|samosa|cake|brownie|makhani|palak|pakoda|pulao|(lemon|fried) rice|khichdi|butter masala|curry|konjac|shirataki|shrikhand|'
                   r'drink|juice|fizzy|coulis|cream|mozzarella|pesto|dough|creatine|magnum|klondike|minus 30|mustard$|honey mustard|chill?i oil|sardine|tuna|chicken|pork|fish|olive|fudge|dinshaw|baskin|havmor|kwality|\bnic\b|apples', re.I)
SMALL_WORDS = {'And', 'With', 'Of', 'In', 'The', 'For', 'Ki', 'Ka', 'Ke'}


def clean(value, limit):
    value = ''.join(c for c in unicodedata.normalize('NFC', value) if unicodedata.category(c)[0] not in 'CS' or c in '+')
    value = re.sub(r'\s+', ' ', value.replace('&quot;', '').replace('&amp;', '&')).strip(' -,.')
    if value.isupper() or value.islower():
        value = ' '.join(w if w in SMALL_WORDS and i else w for i, w in enumerate(value.title().split()))
        value = re.sub(r"'S\b", "'s", value)
        value = ' '.join(w.lower() if w in SMALL_WORDS and i else w for i, w in enumerate(value.split()))
    return value[:limit].strip()


def unlikely_salt(product):
    return (number(product['sodium']) or 0) > SODIUM_LIMIT and not SALTY.search(f"{product['name']} {product['brand']}")


def one_serving_as_100(product):
    if product['unit'] != 'g':
        return False
    label, serving = f"{product['name']} {product['brand']}", number(product['serving']) or 0
    solids = sum(number(product[k]) or 0 for k in ('protein', 'carbs', 'fat', 'fibre'))
    if solids >= DRY_SOLIDS or serving > 100 or MOIST.search(label):
        return False
    return bool(DRY.search(product['name'])) or 8 <= serving <= 60 and .8 <= solids / serving <= 1.03


def shape(row):
    n = off_nutrients(row)
    name, brand = clean(row['product_name'], 70), clean(row['brands'].split(',')[0], 30)
    letters = sum(c.isalpha() for c in name)
    code = row['code'].strip()
    if letters < 3 or not re.fullmatch(r'\d{8,14}', code) or problems(n) or (n['sodium'] or 0) > 40000:
        return None
    pack = re.sub(r'\s+', ' ', row['quantity']).strip().lower()[:16].strip()
    liquid = re.search(r'\d\s*(ml|l|ltr|litres?|liters?)\b', f"{row['quantity']} {row['serving_size']}", re.I)
    serving = number(row['serving_quantity']) if re.fullmatch(r'[\d.]+', row['serving_quantity'] or '') else None
    product = {'barcode': code, 'name': name, 'brand': brand, 'pack': pack, 'unit': 'ml' if liquid else 'g',
            'serving': text(serving) if serving and 1 <= serving <= 750 else '', **{k: text(n[k], k) for k in NUTRIENTS}}
    # A slip in one detail does not spoil the rest of the label, but it must not be shown either.
    return {**product, 'sodium': ''} if unlikely_salt(product) else product


def extract(path):
    kept, seen = [], set()
    wrong = {cells[0] for _, cells in rows(FOODS / 'packaged-errors.txt')}
    ordered = sorted(off_rows(path), key=lambda r: (-int(float(r['unique_scans_n'] or 0)), -int(r['last_modified_t'] or 0), r['code']))
    for row in ordered:
        if re.search('nutrition|energy|value-over', row['data_quality_errors_tags'] or ''):
            continue
        product = shape(row)
        if product and product['barcode'] not in wrong and not one_serving_as_100(product):
            mark = (product['name'].casefold(), product['brand'].casefold(), product['kcal'], product['unit'])
            if mark not in seen:
                seen.add(mark)
                kept.append(product)
    return kept


def check(products):
    errors, codes = [], set()
    for product in products:
        n = {**{k: number(product[k]) for k in NUTRIENTS}, 'alcohol': None}
        # An alcohol value is not carried, so drinks above the range are re-checked against their own label only.
        found = [p for p in problems(n) if not p.startswith('energy')]
        if product['barcode'] in codes or not product['name']:
            found.append('repeated barcode or empty name')
        if energy_gap(n) and n['protein'] + n['carbs'] + n['fat'] > 12:
            found.append('energy does not match')
        if unlikely_salt(product):
            found.append('more sodium than such a food can hold')
        if one_serving_as_100(product):
            found.append('a dry food this light is one serving typed in as 100 g')
        codes.add(product['barcode'])
        errors += [f"{product['barcode']}: {f}" for f in found]
    return errors


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--off', help='tab separated Open Food Facts rows sold in India')
    parser.add_argument('--check', action='store_true')
    options = parser.parse_args()
    if not options.check:
        write_table(TARGET, HEAD, extract(options.off))
    products = read_table(TARGET)
    errors = check(products)
    if errors:
        sys.exit('\n'.join(errors[:40]))
    full = sum(all(p[k] for k in MAIN) and bool(p['serving']) for p in products)
    print(f'{len(products)} packaged foods, {full} with a serving size, {sum(p["unit"] == "ml" for p in products)} by volume')


if __name__ == '__main__':
    main()
