import re
import unittest

import build_food_catalog
import extract_packaged_foods
from food_tables import ASSETS, energy_gap, problems, read_table


class FoodCatalogTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.catalog = build_food_catalog.Catalog().build()
        cls.foods = {food['id'][3:]: food for food in cls.catalog.foods}

    def test_every_food_passes_and_the_bundled_files_are_current(self):
        self.assertEqual([], self.catalog.errors)
        for name, content in self.catalog.rendered().items():
            self.assertEqual(content, (ASSETS / name).read_text('utf-8'), name)

    def test_packaged_foods_pass(self):
        products = read_table(extract_packaged_foods.TARGET)
        self.assertGreater(len(products), 9000)
        self.assertEqual([], extract_packaged_foods.check(products))

    def test_one_serving_typed_in_as_100_g_is_left_out(self):
        def product(name, solids, serving='30', unit='g'):
            return {'name': name, 'brand': '', 'unit': unit, 'serving': serving, 'protein': '4', 'carbs': str(solids - 8), 'fat': '4', 'fibre': ''}
        wrong = [product('Nutty Chips', 27), product('Whey Protein', 33, ''), product('Malkist', 28)]
        right = [product('Nutty Chips', 95), product('Chocolate Ice Cream', 40), product('Tomato Sauce', 28), product('Almond Drink', 20, unit='ml')]
        self.assertEqual([True] * 3 + [False] * 4, [extract_packaged_foods.one_serving_as_100(p) for p in wrong + right])

    def test_values_read_by_hand_from_the_original_tables(self):
        # kcal, protein, carbohydrate, fat per 100 g as printed by the source. CoFID carbohydrate has fibre added.
        printed = {
            'rice_cooked': (130, 2.69, 28.2, 0.28), 'banana': (89, 1.09, 22.8, 0.33), 'egg_boiled': (155, 12.6, 1.12, 10.6),
            'potato_boiled': (86, 1.71, 20, 0.1), 'milk_buffalo': (97, 3.75, 5.18, 6.89), 'ghee': (878, 0.1, 0, 97.6),
            'chicken_breast': (165, 31, 0, 3.57), 'almond': (579, 21.2, 21.6, 49.9), 'rajma': (337, 22.5, 61.3, 1.06),
            'peanut': (567, 25.8, 16.1, 49.2), 'mango': (60, 0.82, 15, 0.38), 'sugar': (387, 0, 100, 0),
        }
        for key, values in printed.items():
            food = self.foods[key]
            self.assertEqual(values, tuple(float(food[n]) for n in ('kcal', 'protein', 'carbs', 'fat')), key)

    def test_unknown_amounts_stay_blank(self):
        self.assertEqual('', self.foods['toor']['fibre'])
        self.assertEqual('', self.foods['paneer']['iron'])
        # The 4 g of urad dal in a whole pot of upma still has unknown fibre.
        self.assertEqual('', self.foods['urad_dal']['fibre'])
        self.assertEqual('', self.foods['upma']['fibre'])
        self.assertEqual('0', self.foods['sugar']['protein'])

    def test_a_recipe_adds_up_to_its_ingredients(self):
        roti, atta, ghee = (self.foods[key] for key in ('roti-ghee', 'atta', 'ghee'))
        expected = (float(atta['kcal']) * 100 + float(ghee['kcal']) * 7) / 141
        self.assertAlmostEqual(expected, float(roti['kcal']), delta=0.1)
        self.assertEqual(('ghee', '4.96'), (roti['added_fat_kind'], roti['added_fat']))

    def test_a_card_made_from_another_card_uses_its_worked_out_values(self):
        plate, poha, jalebi = (self.foods[key] for key in ('poha-jalebi', 'indori-poha', 'jalebi'))
        for nutrient in ('kcal', 'protein', 'carbs', 'fat'):
            expected = (float(poha[nutrient]) * 180 + float(jalebi[nutrient]) * 60) / 240
            self.assertAlmostEqual(expected, float(plate[nutrient]), delta=0.1, msg=nutrient)

    def test_a_stand_in_says_what_it_is_counted_as(self):
        stand_ins = {key: food for key, food in self.foods.items() if food['kind'] == 'stand-in'}
        self.assertGreater(len(stand_ins), 20)
        for key, food in stand_ins.items():
            self.assertRegex(food['note'], '[Cc]ounted|[Cc]losest', key)

    def test_no_word_mixes_two_scripts(self):
        def script(letter):
            return 'Latin' if ord(letter) < 0x250 else ord(letter) // 0x80 if ord(letter) >= 0x900 else 'other'
        for key, food in self.foods.items():
            for word in re.findall(r'[^\W\d_]+', f"{food['name']} {food['hindi']} {food['aliases']}"):
                self.assertEqual(1, len({script(letter) for letter in word}), f'{key}: {word}')

    def test_checks_catch_wrong_numbers(self):
        good = {'kcal': 340, 'protein': 10.7, 'carbs': 75.7, 'fat': 1.5, 'fibre': 10.4, 'sugars': None, 'satfat': None}
        self.assertEqual([], problems(good))
        self.assertTrue(energy_gap({**good, 'kcal': 1423}), 'kilojoules entered as kilocalories')
        self.assertTrue(problems({**good, 'kcal': None}))
        self.assertTrue(problems({**good, 'carbs': 95}))
        self.assertTrue(problems({**good, 'fibre': 90}))

    def test_every_food_names_a_source_and_a_household_measure(self):
        for key, food in self.foods.items():
            self.assertTrue(food['source'] and food['cite'], key)
            self.assertTrue(food['measures'], key)


if __name__ == '__main__':
    unittest.main()
