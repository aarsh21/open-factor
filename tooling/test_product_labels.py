import re
import unittest

import build_product_labels as labels
from extract_packaged_foods import HEAD as PACKAGED_HEAD
from food_tables import NUTRIENTS, read_table, rows

GOOD = ['8901262202299', 'High protein dahi', 'Amul', '400 g', 'g', '100', '100', '68', '6.3', '10.0', '0.1', '', '10.0', '0.1',
        '84', '200', '', 'https://www.flipkart.com/amul-high-protein-dahi/p/itm0', '2026-12-22', '']


def line(**changes):
    row = {**dict(zip(labels.CELLS, GOOD)), **changes}
    return [row[name] for name in labels.CELLS]


def errors_for(*lines):
    return ' / '.join(labels.load(enumerate(lines, 1))[1])


class ProductLabelsTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.products, cls.errors = labels.load(rows(labels.SOURCE))
        cls.by_name = {(p['brand'], p['name']): p for p in cls.products}

    def test_every_row_passes_and_the_bundled_file_is_current(self):
        self.assertEqual([], self.errors)
        self.assertGreater(len(self.products), 500)
        self.assertEqual(self.products, read_table(labels.TARGET))

    def test_columns_are_those_of_the_packaged_file_plus_the_source(self):
        first = labels.TARGET.read_text('utf-8').splitlines()[0].split('\t')
        self.assertEqual([*PACKAGED_HEAD, 'source', 'checked'], first)

    def test_values_read_by_hand_from_the_label(self):
        # kcal, protein, carbohydrate, fat per 100 g or ml as printed on the pack.
        printed = {
            ('Amul', 'High protein dahi'): (68, 6.3, 10, 0.1), ('Balaji', 'Ratlami sev'): (570, 14.8, 42.1, 36.1),
            ('Milky Mist', 'High protein low fat paneer'): (203.8, 25, 5.7, 9), ('MillD', 'High protein wheat atta, raw (33.3 g makes 1 roti)'):
            (387.4, 46.2, 45.5, 2.32), ('McCain', 'Smiles, frozen'): (197, 3.5, 30, 7), ("Lay's", 'Classic salted potato chips'):
            (553, 6.7, 52.6, 35.1), ('Gopal', 'Tikha gathiya'): (524.9, 15.9, 42.7, 32.2), ('Nutella', 'Hazelnut cocoa spread'):
            (533, 6.3, 57.5, 30.9),
        }
        for key, values in printed.items():
            self.assertEqual(values, tuple(float(self.by_name[key][n]) for n in NUTRIENTS[:4]), key)

    def test_serving_values_become_values_per_100(self):
        # The Whole Truth prints 245.4 kcal, 14.3 g protein, 19.4 g carbohydrate and 12.3 g fat for a 52 g bar.
        bar = self.by_name['The Whole Truth', 'Protein bar, coffee cocoa']
        self.assertEqual(('52', '471.9', '27.5', '37.31', '23.65'), tuple(bar[n] for n in ('serving', *NUTRIENTS[:4])))

    def test_kilojoules_become_kilocalories(self):
        self.assertAlmostEqual(592.3, labels.figure('2478kJ', 'kcal'), places=1)
        self.assertRaises(ValueError, labels.figure, '10kJ', 'protein')

    def test_blank_stays_blank_and_a_printed_zero_stays_zero(self):
        dahi = self.by_name['Amul', 'High protein dahi']
        self.assertEqual(('', ''), (dahi['fibre'], dahi['iron']))
        self.assertEqual('0', self.by_name['Amul', 'Cow ghee']['protein'])
        self.assertIsNone(labels.figure('', 'fibre'))

    def test_every_row_cites_its_page_and_date(self):
        for product in self.products:
            self.assertRegex(product['source'], r'^[a-z0-9.-]+\.[a-z]+/\S+$', product['name'])
            self.assertNotIn('?', product['source'])
            self.assertRegex(product['checked'], r'^\d{4}-\d\d-\d\d$')

    def test_app_names_stay_unique(self):
        # Products without a barcode are identified in the app by brand, name and pack.
        names = [' '.join(re.findall(r'\w+', f"{p['brand']} {p['name']} {p['pack']}".lower())) for p in self.products]
        self.assertEqual(len(names), len(set(names)))

    def test_a_good_row_passes(self):
        self.assertEqual('', errors_for(line()))

    def test_checks_catch_wrong_rows(self):
        wrong = {
            'expected': {'kcal': '168'}, 'missing fat': {'fat': ''}, 'macros add': {'carbs': '99'}, 'sugars above': {'sugars': '19'},
            'satfat above': {'satfat': '3'}, 'check digit': {'barcode': '8901262202298'}, 'unit must': {'unit': 'kg'},
            'pack is not': {'pack': '4 x 100 g'}, 'per must': {'per': '50', 'serving': '100', 'kcal': '34', 'protein': '3', 'carbs': '5'},
            'per is missing': {'per': ''}, 'not a printed number': {'sodium': '<84'}, 'too high': {'calcium': '20000'},
            'plain https': {'url': 'https://www.flipkart.com/a/p/itm0?pid=1'}, 'calorie database': {'url': 'https://www.fatsecret.co.in/x/y'},
            'not a date': {'date': '22 Dec'}, 'out of range': {'date': '2020-01-01'}, 'serving size': {'serving': '1000'},
            'missing': {'brand': ''},
        }
        for message, changes in wrong.items():
            self.assertIn(message, errors_for(line(**changes)), changes)

    def test_checks_catch_repeats_and_broken_lines(self):
        self.assertIn('barcode repeats line 1', errors_for(line(), line(name='Dahi')))
        self.assertIn('product repeats line 1', errors_for(line(), line(barcode='', name='High-protein DAHI')))
        self.assertIn('19 columns', errors_for(line()[:-1]))


if __name__ == '__main__':
    unittest.main()
