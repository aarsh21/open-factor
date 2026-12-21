"""Shared shapes for the food catalog tools: nutrient columns, committed tables and the energy check."""
import re
import xml.etree.ElementTree as ElementTree
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
FOODS = ROOT / 'openfactor/foods'
SOURCES = FOODS / 'sources'
ASSETS = ROOT / 'openfactor/app/src/main/assets'

NUTRIENTS = ('kcal', 'protein', 'carbs', 'fat', 'fibre', 'sugars', 'satfat', 'sodium', 'calcium', 'iron')
MAIN = NUTRIENTS[:4]
EXTRA = ('alcohol', 'water')
COLUMNS = NUTRIENTS + EXTRA
DECIMALS = {'kcal': 1, 'sodium': 1, 'calcium': 1, 'iron': 2}

# Stated tolerance: 4/4/9 kcal per gram, 7 for alcohol, and 0-4 for fibre because tables differ on it.
ENERGY_SLACK_KCAL = 15
ENERGY_SLACK_SHARE = 0.12


def rows(path):
    """Lines of a hand-written table; '\\|' keeps a bar inside a column."""
    for number, line in enumerate(Path(path).read_text('utf-8').splitlines(), 1):
        if line.strip() and not line.startswith('#'):
            yield number, [cell.replace('\\|', '|').strip() for cell in re.split(r'(?<!\\)\|', line)]


def read_table(path):
    lines = Path(path).read_text('utf-8').splitlines()
    head = lines[0].split('\t')
    return [dict(zip(head, line.split('\t'))) for line in lines[1:]]


def write_table(path, head, records):
    Path(path).parent.mkdir(parents=True, exist_ok=True)
    body = ['\t'.join(head)] + ['\t'.join(str(record.get(key, '')) for key in head) for record in records]
    Path(path).write_text('\n'.join(body) + '\n', 'utf-8')


def number(value):
    """None stays None: an unknown amount is never written as zero."""
    if value is None or value == '':
        return None
    return float(value)


def text(value, name='protein'):
    if value is None:
        return ''
    shown = f'{value:.{DECIMALS.get(name, 2)}f}'.rstrip('0').rstrip('.')
    return '0' if shown in ('-0', '') else shown


def nutrients(record):
    return {name: number(record.get(name)) for name in COLUMNS}


def energy_range(n):
    fibre, base = n.get('fibre') or 0, 4 * n['protein'] + 9 * n['fat'] + 7 * (n.get('alcohol') or 0)
    return base + 4 * max(0, n['carbs'] - fibre), base + 4 * n['carbs']


def energy_gap(n):
    """Kilocalories outside the allowed 4/4/9 range, 0 when the record is consistent."""
    low, high = energy_range(n)
    slack = max(ENERGY_SLACK_KCAL, ENERGY_SLACK_SHARE * high)
    return max(0.0, low - slack - n['kcal'], n['kcal'] - high - slack)


def problems(n):
    found = [f'missing {name}' for name in MAIN if n[name] is None]
    if found:
        return found
    if any(value is not None and value < 0 for value in n.values()):
        found.append('negative value')
    if n['protein'] + n['carbs'] + n['fat'] > 101:
        found.append(f"macros add to {n['protein'] + n['carbs'] + n['fat']:.0f} g per 100 g")
    for part, whole in (('fibre', 'carbs'), ('sugars', 'carbs'), ('satfat', 'fat')):
        if n[part] is not None and n[part] > n[whole] * 1.05 + 0.5:
            found.append(f'{part} above {whole}')
    if n['kcal'] > 905:
        found.append('more energy than pure fat')
    if energy_gap(n):
        low, high = energy_range(n)
        found.append(f"energy {n['kcal']:.0f} kcal, expected {low:.0f}-{high:.0f}")
    return found


def sheets(path):
    """Cells of an xlsx workbook by sheet name, standard library only."""
    main = '{http://schemas.openxmlformats.org/spreadsheetml/2006/main}'
    relation = '{http://schemas.openxmlformats.org/officeDocument/2006/relationships}id'
    book = zipfile.ZipFile(path)
    shared = [''.join(t.text or '' for t in item.iter(main + 't'))
              for item in ElementTree.fromstring(book.read('xl/sharedStrings.xml'))]
    targets = {r.get('Id'): r.get('Target') for r in ElementTree.fromstring(book.read('xl/_rels/workbook.xml.rels'))}
    result = {}
    for sheet in ElementTree.fromstring(book.read('xl/workbook.xml')).iter(main + 'sheet'):
        target = targets[sheet.get(relation)]
        target = target.lstrip('/') if target.startswith('/') else 'xl/' + target
        table = []
        for row in ElementTree.fromstring(book.read(target)).iter(main + 'row'):
            cells = []
            for cell in row:
                column = 0
                for letter in re.match('[A-Z]+', cell.get('r')).group():
                    column = column * 26 + ord(letter) - 64
                cells += [''] * (column - len(cells))
                value = cell.find(main + 'v')
                if value is None:
                    cells[column - 1] = ''.join(t.text or '' for t in cell.iter(main + 't'))
                else:
                    cells[column - 1] = shared[int(value.text)] if cell.get('t') == 's' else value.text
            table.append(cells)
        result[sheet.get('name')] = table
    return result
