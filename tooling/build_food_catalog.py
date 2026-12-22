#!/usr/bin/env python3
"""Build the bundled food catalog from openfactor/foods. Everything it reads is committed.

--check rebuilds in memory and fails when the bundled files differ or any food breaks a rule.
"""
import argparse
import re
import sys
import unicodedata

from food_tables import (ASSETS, COLUMNS, FOODS, MAIN, NUTRIENTS, SOURCES, nutrients, problems, read_table, rows, text)

HEAD = ('id', 'name', 'hindi', 'aliases', 'category', 'region', 'state', 'kind', 'cite', 'source') + NUTRIENTS + (
    'added_fat', 'added_fat_kind', 'measures', 'prominence', 'recipe', 'note')
FATS = {'oil': 'oil', 'mustard_oil': 'oil', 'groundnut_oil': 'oil', 'coconut_oil': 'oil', 'sesame_oil': 'oil',
        'olive_oil': 'oil', 'ghee': 'ghee', 'butter': 'butter'}
# An unknown vitamin or mineral is reported as unknown unless the ingredients lacking it are a trace of the dish.
UNKNOWN_SHARE = 0.04
# Water left in a dish of each kind, per cent. A recipe outside its range has a wrong amount or a wrong yield.
MOISTURE = {'Dals': (58, 95), 'Breads': (16, 50), 'Breakfast': (28, 88), 'Rice': (52, 92), 'Vegetable dishes': (52, 92),
            'Paneer': (50, 82), 'Chicken': (50, 85), 'Mutton': (48, 85), 'Fish': (45, 88), 'Eggs': (50, 82), 'Pork': (55, 80),
            'Beef': (45, 78), 'Soups': (80, 97), 'Meat dishes': (45, 90), 'Snacks': (1, 88), 'Indo-Chinese': (52, 82), 'Curd dishes': (75, 92), 'Condiments': (5, 92),
            'Sweets': (3, 82), 'Drinks': (72, 98), 'Salads': (80, 96),
            'Eating out': (40, 75), 'Dry fruit & nuts': (2, 10),
            # Cards for something cooks make first and then use in other cards.
            'Dairy': (15, 82), 'Flours': (4, 15), 'Pulses': (4, 20)}


class Catalog:
    def __init__(self):
        self.errors = []
        self.records = {record['cite']: record for record in read_table(SOURCES / 'records.tsv')}
        self.sets = {cells[0]: '|'.join(cells[1:]) for _, cells in rows(FOODS / 'measures.txt')}
        self.excuses = {cells[0]: cells[1] for _, cells in rows(FOODS / 'exceptions.txt')}
        self.used_excuses = set()
        self.notes = {cells[0]: cells[1] for _, cells in rows(FOODS / 'notes.txt')}
        self.popular = [cells[0] for _, cells in rows(FOODS / 'popular.txt')]
        self.singles = {}
        self.foods = []

    def fail(self, food, message):
        self.errors.append(f'{food}: {message}')

    def measures(self, key, value):
        unknown = [part for part in value.split(';') if part.startswith('@') and part[1:] not in self.sets]
        if unknown:
            self.fail(key, f'no shared measures {unknown}')
        value = ';'.join(self.sets.get(part[1:], '') if part.startswith('@') else part for part in value.split(';'))
        for part in value.split(';') if value else ():
            label, _, grams = part.rpartition('=')
            if not label or not 0 < float(grams) < 1500:
                self.fail(key, f'bad measure {part!r}')
        return value

    def add(self, key, cells, n, **extra):
        name, hindi, aliases, category, region, state, measures = cells
        found = problems(n)
        if found and key in self.excuses:
            self.used_excuses.add(key)
        elif found:
            self.fail(key, '; '.join(found))
        prominence = 0
        if key in self.popular:
            prominence = max(20, 100 - self.popular.index(key) // 2)
        self.foods.append({
            'id': 'of:' + key, 'name': name, 'hindi': hindi, 'aliases': aliases, 'category': category, 'region': region,
            'state': state, 'measures': self.measures(key, measures), 'prominence': prominence, 'note': self.notes.get(key, ''), **extra,
            **{k: text(n[k], k) for k in NUTRIENTS}})

    def record(self, key, cite):
        stand_in = cite.startswith('~')
        parts = cite.lstrip('~').split(';')
        if stand_in and key not in self.notes:
            self.fail(key, 'counted as another food, which needs a note in notes.txt')
        if parts[0] not in self.records:
            self.fail(key, f'no source record {parts[0]}')
            return None, None
        record = self.records[parts[0]]
        n, source = nutrients(record), f"{'Stand-in from ' if stand_in else ''}{record['dataset']}: {record['name']}"
        for part in parts[1:]:
            what, borrowed = part.split('=', 1)
            other = self.records[borrowed]
            n.update({k: nutrients(other)[k] for k in {'minerals': ('calcium', 'iron'), 'fibre': ('fibre',)}[what]})
            source += f". {'Fibre' if what == 'fibre' else 'Calcium and iron'} from {other['dataset']} {other['id']}, {other['name']}"
        if record['fibre_method'] == 'NSP':
            source += '. Fibre measured as NSP, which reads lower than labels'
        elif n['fibre'] is None:
            source += '. Fibre not known'
        return record, (n, source)

    def add_singles(self):
        for _, (key, cite, name, hindi, aliases, category, state, measures) in rows(FOODS / 'foods.txt'):
            record, found = self.record(key, cite)
            if record:
                n, source = found
                self.singles[key] = (name, n)
                kind = 'stand-in' if cite.startswith('~') else {'Open Food Facts': 'labels', 'Branded': 'maker'}.get(record['dataset'], 'table')
                self.add(key, (name, hindi, aliases, category, '', state, measures), n, kind=kind, cite=record['id'], source=source)

    def add_published_dishes(self):
        for _, (cite, name, hindi, aliases, category, region, measures, kind) in rows(FOODS / 'dishes-cofid.txt'):
            record, found = self.record(cite, cite)
            if record:
                n, source = found
                self.add(cite.replace(':', '-'), (name, hindi, aliases, category, region, 'cooked', measures), n,
                         kind='analysed' if kind == 'analysed' else 'published recipe', cite=cite, source=source)

    def add_recipes(self):
        waiting = []
        for path in sorted((FOODS / 'recipes').glob('*.txt')):
            for number, cells in rows(path):
                if len(cells) != 8:
                    self.fail(f'{path.name}:{number}', f'{len(cells)} columns, expected 8')
                    continue
                key, name, hindi, aliases, category, region, measures, card = cells
                ingredients, _, cooked = card.partition('>')
                parts = [(k, float(g)) for k, g in (item.split() for item in ingredients.split(','))]
                waiting.append((key, (name, hindi, aliases, category, region, 'cooked', measures), parts, float(cooked)))
        # A card may use another card, such as khoa in a peda. The other one is worked out, and listed, first.
        while waiting:
            ready = [card for card in waiting if all(k in self.singles for k, _ in card[2])]
            if not ready:
                for key, _, parts, _ in waiting:
                    self.fail(key, 'unknown ingredient ' + ', '.join(k for k, _ in parts if k not in self.singles))
                return
            waiting = [card for card in waiting if card not in ready]
            for card in ready:
                self.recipe(*card)

    def recipe(self, key, cells, parts, cooked):
        raw, n = sum(g for _, g in parts), {}
        for nutrient in COLUMNS:
            missing = sum(g for k, g in parts if self.singles[k][1][nutrient] is None)
            total = sum((self.singles[k][1][nutrient] or 0) * g for k, g in parts)
            n[nutrient] = None if nutrient not in MAIN and missing > UNKNOWN_SHARE * raw else total / cooked
        # The app only has the rounded numbers, so a card that uses this one starts from them too.
        self.singles[key] = (cells[0], {k: None if n[k] is None else float(text(n[k], k)) for k in COLUMNS})
        water = 100 - n['protein'] - n['carbs'] - n['fat'] - 100 * sum(g for k, g in parts if k == 'salt') / cooked
        low, high = MOISTURE[cells[3]]
        if not low <= water <= high:
            self.fail(key, f'{water:.0f}% water is outside {low}-{high}% for {cells[3]}')
        fats = [(FATS[k], g) for k, g in parts if k in FATS]
        kinds = sorted(dict.fromkeys(kind for kind, _ in fats), key=lambda kind: -sum(g for k, g in fats if k == kind))
        self.add(key, cells, n, kind='recipe', cite='of:' + key, source='Worked out from the recipe card',
                 added_fat=text(100 * sum(g for _, g in fats) / cooked) if fats else '', added_fat_kind=' and '.join(kinds),
                 recipe=';'.join(f'{k}={text(g)}' for k, g in parts) + f'>{text(cooked)}')

    def finish(self):
        seen = {}
        for food in self.foods:
            for column in ('id', 'name'):
                mark = (column, food[column].casefold())
                if mark in seen:
                    self.fail(food['id'], f'same {column} as {seen[mark]}')
                seen[mark] = food['id']
            for word in re.findall(r'[^\W\d_]+', f"{food['name']} {food['hindi']} {food['aliases']}"):
                scripts = {unicodedata.name(letter, '?').split()[0] for letter in word}
                if len(scripts) > 1:
                    self.fail(food['id'], f'{word} mixes {" and ".join(sorted(scripts))} letters')
            if any('\t' in str(value) or '\n' in str(value) for value in food.values()):
                self.fail(food['id'], 'tab or line break in a value')
        ids = {food['id'][3:] for food in self.foods}
        for key in [*self.popular, *self.excuses, *self.notes]:
            if key not in ids:
                self.fail(key, 'listed but not in the catalog')
        for key in set(self.excuses) - self.used_excuses:
            self.fail(key, 'has an exception it no longer needs')
        return self

    def build(self):
        self.add_singles()
        self.add_published_dishes()
        self.add_recipes()
        return self.finish()

    def rendered(self):
        body = ['\t'.join(HEAD)] + ['\t'.join(str(food.get(k, '')) for k in HEAD) for food in self.foods]
        words = [' '.join(cells) for _, cells in rows(FOODS / 'words.txt')]
        return {'foods/catalog.tsv': '\n'.join(body) + '\n', 'foods/words.txt': '\n'.join(words) + '\n'}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true')
    options = parser.parse_args()
    catalog = Catalog().build()
    if catalog.errors:
        sys.exit('\n'.join(catalog.errors))
    for name, content in catalog.rendered().items():
        path = ASSETS / name
        if options.check:
            if not path.is_file() or path.read_text('utf-8') != content:
                sys.exit(f'{name} is out of date: run tooling/build_food_catalog.py')
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(content, 'utf-8')
    kinds = {}
    for food in catalog.foods:
        kinds[food['kind']] = kinds.get(food['kind'], 0) + 1
    print(f'{len(catalog.foods)} foods:', ', '.join(f'{count} {kind}' for kind, count in sorted(kinds.items())))


if __name__ == '__main__':
    main()
