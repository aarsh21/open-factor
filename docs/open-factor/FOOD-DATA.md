# Food data

Where the numbers in the food log come from, how they were checked, and what they cannot tell you.

## Rules

1. Every food names its source and the record in it. The app shows both on the food's information page.
2. Nobody types a nutrition value. Rows point at source records, and recipes point at rows. `tooling/build_food_catalog.py` does the arithmetic.
3. A missing value stays missing. It is never shown or added as zero, and a day's total says when some foods did not give a value.
4. Raw and cooked are separate foods. Everything is stored per 100 g (or 100 ml when a pack says so), and home measures carry a weight in grams.
5. Data we have no right to ship is not in the repository.

## What is in the app

| List | Rows | Where the numbers come from |
| --- | --- | --- |
| Everyday foods and dishes (`catalog.tsv`) | 901 | 324 from composition tables, 468 our recipes, 46 published recipes, 26 analysed dishes, 36 medians of Indian pack labels, 1 maker's label |
| Makers' labels (`products.tsv`) | 581 products, 91 brands | Copied by hand from the maker's own label. 482 have a serving size and 106 a barcode |
| Other packets (`packaged.tsv`) | 9,480 | Typed in by Open Food Facts volunteers. 6,745 have a serving size |

The app says which list a packet comes from. When a maker's label and a volunteer's row are the same packet, the maker's label is shown.

### Sources and licences

| Source | Used for | Licence |
| --- | --- | --- |
| [USDA FoodData Central](https://fdc.nal.usda.gov): SR Legacy, Foundation, FNDDS and one Branded record | Raw ingredients, boiled pulses and grains, fruit, meat, fish | CC0 1.0, public domain |
| [McCance and Widdowson's CoFID 2021](https://www.gov.uk/government/publications/composition-of-foods-integrated-dataset-cofid), Public Health England | Analysed South Asian dishes, published recipes, some vegetables and spices | Open Government Licence v3.0 |
| [Open Food Facts](https://world.openfoodfacts.org) | Packaged foods sold in India, and staples as the median of Indian pack labels | Open Database License 1.0. `catalog.tsv` and `packaged.tsv` are offered under the same licence |
| Makers' own labels | Products people buy often: dairy, protein powders and bars, frozen food, farsan, chips, sauces | Facts from the label, in short names of our own. No pictures or descriptions were copied. Each row links to the page, which is often a shop page that shows the maker's pack |
| Open Factor recipe cards | Home dishes, worked out from ingredients and the weight of the cooked dish | MIT, with the app |

### Kinds of number

The app marks an estimate with `~`.

- **Table:** a lab-based composition table.
- **Analysed:** the cooked dish itself was analysed.
- **Labels:** the median of several Indian packs, each of which passes the energy check.
- **Published recipe:** calculated by CoFID.
- **Recipe:** calculated by us from a typical recipe. This is most of the home cooking.

## Checks

`python3 tooling/build_food_catalog.py --check` rebuilds the catalog from the source files and fails if the shipped file differs. The build fails if any of these is untrue:

- energy agrees with protein, carbohydrate, fat, fibre and alcohol within the tolerance written in `food_tables.py`;
- protein, carbohydrate and fat add up to no more than 100 g per 100 g;
- fibre and sugars fit inside carbohydrate, and saturated fat fits inside fat;
- a recipe's cooked weight leaves a believable amount of water for that kind of dish;
- every citation resolves to a record, every key is unique and every measure has a weight.

Exceptions are listed by name, with a reason, in `openfactor/foods/exceptions.txt`.

Makers' labels go through the same energy and total checks (`tooling/build_product_labels.py --check`). A label that contradicts itself is left out.

Volunteer rows are held to the energy check too (`tooling/extract_packaged_foods.py --check`), but nobody has compared each one with its packet. A dry food such as chips, flour or whey holds close to 100 g of food in 100 g, so rows with less than 62 g of protein, carbohydrate, fat and fibre together are taken as one serving typed in as 100 g; 147 were left out for that. Ten more rows known to be wrong are left out by barcode in `packaged-errors.txt`. A sodium value above 3,000 mg per 100 g is left blank unless the food is one that can really be that salty.

## How close is it?

Checked on 22 December 2026. The Indian tables below may not be shipped, so only the differences are published. Positive means the app is higher.

| Compared with | Foods | Median difference, ignoring sign | Median with sign | Within 15% | Within 25% |
| --- | --- | --- | --- | --- | --- |
| Raw staples in the Indian Food Composition Tables 2017 (NIN) | 44 | 10% | +2% | 28 | 37 |
| Dishes against Indian pack labels, 3 or more packs each | 40 | 10% | −3% | 22 | 30 |
| Home dishes against the Indian Nutrient Databank (INDB) | 141 | 32% | +1% | 35 | 59 |

Read the last row with care. INDB is itself worked out from recipes, and it often assumes much more water or much less fat. It gives chai 16 kcal and dhokla 55 kcal per 100 g, while the one published figure we found for shop khaman matches ours at about 190. There is no lean in either direction (+1%), but **one home dish can easily be 30% away from your own kitchen's version**. Cooking fat is the main reason, so the amount sheet lets you say more or less oil or ghee.

A few single comparisons, energy per 100 g: roti −5%, idli +3%, samosa −12%, kaju katli −1%, murukku −5%, peanut chikki −4%, coconut chutney +7%, dal makhani −7% against pack labels. Against NIN's raw foods: atta +6%, rice +2%, toor dal −2%, peas 0%, paneer −3%.

Known differences:

- **Whole pulses are 13–32% higher than NIN's.** NIN leaves out energy from fibre; the USDA records count it.
- **Guava, papaya and some fruit are higher than NIN's.** Varieties and sugar differ, and NIN again leaves out fibre energy.
- **Farsan is low in sodium,** because papad khar and soda are not counted.

## What is missing

These foods have no openly licensed record, so the app does not guess. They can be added as your own food.

- Falsa, karonda, bael, wood apple, tender coconut flesh and tadgola.
- Tindora, suran, green garlic, ponk, moraiyo (samo), kodri, singoda flour, edible gum and unripe jackfruit.
- Vinegar, and peri peri seasoning.

Stand-ins are named in the app on the food itself, for example moraiyo khichdi (millet), mosambi (orange) and mawa (milk powder). Green chana (jinjra) rests on the label of a single frozen pack, whose protein looks low; the amount page says so before it is logged.

Regional coverage is uneven: Gujarat, Punjab and the common pan-Indian dishes are deep, the South is fair, and the East and especially the Northeast are thin. Restaurant dishes are few, because portions and fat vary too much to be honest about.

## Barcodes

The camera reads EAN-13, EAN-8 and UPC codes on the phone, without a network. Several lines of the picture must agree, and more than one frame, because a wrong number is worse than a second try. In 160 blurred test pictures it read 67 and got none wrong. No picture is kept.

A barcode the app does not know opens a new food with the number filled in. Copy the label once, and the next scan finds your food. It is saved on the phone and in backups, and is not sent anywhere. Codes a shop prints for loose goods (starting with 2) mean something different in every shop, so the app says so instead of guessing.

## Better Indian data needs permission

The Indian Food Composition Tables 2017 are the best source for Indian ingredients. Page ii says that no part may be "stored or reproduced in any electronic format for creating a product without the prior written permission of the National Institute of Nutrition, Hyderabad". The tables were used here only to check our numbers. No value from them, or from INDB, is in this repository. A draft request is in [NIN-PERMISSION-REQUEST.md](NIN-PERMISSION-REQUEST.md).

## Changing the data

| File in `openfactor/foods` | Holds |
| --- | --- |
| `foods.txt` | Single foods and the record each one cites |
| `recipes/*.txt` | Recipe cards: ingredients in grams and the cooked weight |
| `products.txt` | Packets copied from makers' labels, with the page and the date |
| `packaged-errors.txt` | Volunteer rows left out, with the reason |
| `labels.txt` | Staples taken as the median of pack labels |
| `dishes-cofid.txt` | Dishes taken from CoFID |
| `measures.txt` | Shared home measures, with where each weight comes from |
| `words.txt` | Spellings and names that mean the same thing |
| `notes.txt`, `popular.txt`, `exceptions.txt` | Notes shown in the app, search order, allowed exceptions |
| `sources/records.tsv` | The cited rows, copied from the published archives |

After a change, run `python3 tooling/build_food_catalog.py`, then the core tests. For `products.txt`, run `python3 tooling/build_product_labels.py`. Only a new citation needs the archives: see `tooling/extract_food_sources.py --help`.
