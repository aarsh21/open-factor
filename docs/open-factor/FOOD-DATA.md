# Food data

Where the numbers in the food log come from, how they were checked, and what they cannot tell you.

## Rules

1. Every food names its source and the record in it. The app shows both on the food's information page.
2. Nobody types a nutrition value. Rows point at source records, and recipes point at rows. `tooling/build_food_catalog.py` does the arithmetic.
3. A missing value stays missing. It is never shown or added as zero, and a day's total says when some foods did not give a value.
4. Raw and cooked are separate foods. Everything is stored per 100 g (or 100 ml when a pack says so), and home measures carry a weight in grams.
5. Data we have no right to ship is not in the repository.
6. A newer catalogue never rewrites a logged day. Correcting a food of your own corrects today and the day you opened it from, and nothing earlier.

## What is in the app

| List | Rows | Where the numbers come from |
| --- | --- | --- |
| Everyday foods and dishes (`catalog.tsv`) | 1,861 | 1,285 our recipes, 432 from composition tables, 46 published recipes, 42 medians of Indian pack labels, 29 named stand-ins, 26 analysed dishes, 1 maker's label |
| Makers' labels (`products.tsv`) | 793 products, 130 brands | Copied by hand from the maker's own label. 652 have a serving size and 281 a barcode |
| Other packets (`packaged.tsv`) | 9,480 | Typed in by Open Food Facts volunteers. 6,745 have a serving size |

The app says which list a packet comes from. When a maker's label and a volunteer's row are the same packet, the maker's label is shown.

### Sources and licences

| Source | Used for | Licence |
| --- | --- | --- |
| [USDA FoodData Central](https://fdc.nal.usda.gov): SR Legacy, Foundation, FNDDS and one Branded record | Raw ingredients, boiled pulses and grains, fruit, meat, fish | CC0 1.0, public domain |
| [McCance and Widdowson's CoFID 2021](https://www.gov.uk/government/publications/composition-of-foods-integrated-dataset-cofid), Public Health England | Analysed South Asian dishes, published recipes, some vegetables and spices | Open Government Licence v3.0 |
| [Open Food Facts](https://world.openfoodfacts.org) | Packaged foods sold in India, and staples as the median of Indian pack labels | Open Database License 1.0. `catalog.tsv` and `packaged.tsv` are offered under the same licence |
| Makers' own labels | Products people buy often: dairy, protein powders and bars, frozen food, farsan, chips, sauces | Facts from the label, in short names of our own. No pictures or descriptions were copied. Each row links to the page, which is often a shop page that shows the maker's pack |
| [Standard Tables of Food Composition in Japan 2020](https://www.mext.go.jp/a_menu/syokuhinseibun/mext_01110.html), Ministry of Education, Culture, Sports, Science and Technology (MEXT) | 28 foods no other open source has: small millets, sticky rice, bamboo shoot, taro stem, lotus root and some fish | [MEXT terms](https://www.mext.go.jp/b_menu/1351168.htm), which follow Japan's Public Data License 1.0 and state that they are compatible with CC BY 4.0. MEXT asks publishers of paid books of the tables to get in touch first; this app is free and is not a book. The English names are ours |
| Open Factor recipe cards | Home dishes, worked out from ingredients and the weight of the cooked dish | MIT, with the app |

### Kinds of number

The app marks an estimate with `~`.

- **Table:** a lab-based composition table.
- **Analysed:** the cooked dish itself was analysed.
- **Labels:** the median of several Indian packs, each of which passes the energy check.
- **Published recipe:** calculated by CoFID.
- **Recipe:** calculated by us from a typical recipe. This is most of the home cooking.
- **Stand-in:** nobody openly licensed has measured this food, so it is counted as a close relative. The food says which one, and it is always marked as an estimate.

- **AI estimate:** the person's own AI provider gave these numbers for a food that is not in the list. Nobody has checked them. They are only ever in that person's log. See [Logging a meal with AI](AI-LOGGING.md).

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

## How much Indian food does it know?

Three helpers who had not seen the catalogue wrote down what people eat in each state and union territory, and by kind, from 181 public pages and, where those ran out, from general knowledge. That gave 2,028 foods and 5,120 other names, regional spellings and names in their own script. Every name went through the app's real search, and a food counts only when the **first** result is right. Foods we could not add stay in the count.

- **0.13.0** is the release before this work.
- **Before** is this catalogue as it was when the lists were opened. It is the fair measure, because nobody had looked at the lists yet.
- **Now** is version 0.14.0, after the gaps were filled from the same lists. It says what is covered, not how well the app would do on a list nobody has seen.

| State or union territory | Foods | 0.13.0 | Before | Now |
| --- | --- | --- | --- | --- |
| Andaman and Nicobar Islands | 20 | 45% | 55% | 90% |
| Andhra Pradesh | 45 | 31% | 68% | 100% |
| Arunachal Pradesh | 42 | 19% | 50% | 90% |
| Assam | 45 | 8% | 64% | 97% |
| Bihar | 45 | 33% | 75% | 100% |
| Chandigarh | 20 | 80% | 85% | 100% |
| Chhattisgarh | 45 | 11% | 37% | 88% |
| Dadra and Nagar Haveli and Daman and Diu | 20 | 35% | 75% | 95% |
| Delhi | 45 | 53% | 80% | 100% |
| Goa | 44 | 9% | 59% | 97% |
| Gujarat | 60 | 91% | 91% | 98% |
| Haryana | 42 | 40% | 64% | 97% |
| Himachal Pradesh | 39 | 15% | 43% | 94% |
| Jammu and Kashmir | 45 | 15% | 75% | 97% |
| Jharkhand | 43 | 27% | 74% | 95% |
| Karnataka | 45 | 48% | 80% | 100% |
| Kerala | 45 | 44% | 75% | 100% |
| Ladakh | 20 | 5% | 65% | 90% |
| Lakshadweep | 20 | 10% | 15% | 95% |
| Madhya Pradesh | 45 | 37% | 46% | 93% |
| Maharashtra | 45 | 71% | 88% | 100% |
| Manipur | 43 | 0% | 55% | 90% |
| Meghalaya | 42 | 9% | 40% | 88% |
| Mizoram | 44 | 6% | 34% | 84% |
| Nagaland | 41 | 21% | 51% | 85% |
| Odisha | 45 | 22% | 73% | 100% |
| Puducherry | 20 | 40% | 50% | 85% |
| Punjab | 45 | 73% | 80% | 100% |
| Rajasthan | 45 | 35% | 71% | 97% |
| Sikkim | 45 | 11% | 62% | 97% |
| Tamil Nadu | 45 | 64% | 91% | 100% |
| Telangana | 45 | 24% | 68% | 100% |
| Tripura | 40 | 22% | 65% | 92% |
| Uttar Pradesh | 45 | 42% | 77% | 100% |
| Uttarakhand | 42 | 4% | 47% | 100% |
| West Bengal | 45 | 46% | 84% | 100% |

| Kind | Foods | 0.13.0 | Before | Now |
| --- | --- | --- | --- | --- |
| Breads of India | 55 | 63% | 87% | 98% |
| Sweets of India | 59 | 61% | 93% | 100% |
| Festival and fasting food | 60 | 41% | 68% | 100% |
| Street food and snacks | 59 | 69% | 89% | 100% |
| Restaurant and Indo-Chinese | 60 | 75% | 91% | 100% |
| Pickles and chutneys | 51 | 33% | 60% | 96% |
| Fish and seafood | 58 | 25% | 39% | 94% |
| Greens and vegetables | 60 | 58% | 73% | 85% |
| Millets, grains and pulses | 55 | 61% | 63% | 89% |
| Fruit, nuts and drinks | 59 | 84% | 84% | 91% |
| **Everything** | **2,028** | **40%** | **69%** | **96%** |

The other names find their food first 97% of the time, against 33% in 0.13.0. We judged by hand which answers are right, so a person from the place may disagree with some: a dish is often counted under its closest relative, such as a Mizo beef stew under beef curry. The lists and the accepted answers are in `openfactor/foods/coverage`, and `FoodCoverageTest` asks for all of them on every build.

## How close is it?

Checked on 22 December 2026. The Indian tables below may not be shipped, so only the differences are published. Positive means the app is higher.

| Compared with | Foods | Median difference, ignoring sign | Median with sign | Within 15% | Within 25% |
| --- | --- | --- | --- | --- | --- |
| Raw staples in the Indian Food Composition Tables 2017 (NIN) | 44 | 10% | +2% | 27 | 37 |
| Dishes against Indian pack labels, 3 or more packs each | 48 | 8% | −3% | 28 | 36 |
| Home dishes against the Indian Nutrient Databank (INDB) | 172 | 31% | +11% | 43 | 74 |

Read the last row with care. INDB is itself worked out from recipes, and it often assumes much more water or much less fat. It gives chai 16 kcal and dhokla 55 kcal per 100 g, while the one published figure we found for shop khaman matches ours at about 190. Our dishes added since 0.13.0 are 25% away in the middle case and lean higher (+19%), mostly milk sweets, gravies and raitas that INDB makes thinner. **One home dish can easily be 30% away from your own kitchen's version.** Cooking fat is the main reason, so the amount sheet lets you say more or less oil or ghee.

A few single comparisons, energy per 100 g: roti −5%, idli +3%, samosa −12%, kaju katli −1%, murukku −5%, peanut chikki −4%, coconut chutney +7%, dal makhani −7% against pack labels. Against NIN's raw foods: atta +6%, rice +2%, toor dal −2%, peas 0%, paneer −3%.

Known differences:

- **Whole pulses are 13–32% higher than NIN's.** NIN leaves out energy from fibre; the USDA records count it.
- **Guava, papaya and some fruit are higher than NIN's.** Varieties and sugar differ, and NIN again leaves out fibre energy.
- **Farsan is low in sodium,** because papad khar and soda are not counted.

## What is missing

No openly licensed source measures these, so the app does not guess. They can be added as your own food.

- **Fruit:** bael, wood apple, falsa, tadgola, kokum fruit, sea buckthorn, tree tomato, pandanus, and Meghalaya's sohphlang, sohiong and sohshang.
- **Greens, flowers and seeds:** ponnanganni, manathakkali, vallarai, agathi leaves, sunn hemp flowers, mahua flowers, elephant apple, tree beans (yongchak), gunda, chironji, green jowar (ponk), browntop millet and khesari dal.
- **Northeast:** silkworm, fermented crab, fermented pork fat, and several dishes for which we found no recipe we could trust.
- **Chhattisgarh and Jharkhand:** red ant chutney, tiwra and bohar greens.
- **Fish:** koi (climbing perch) and shol (snakehead).
- **Dishes whose main ingredient is missing:** karonda pickle, gunda pickle, mahua laddu, chironji barfi.

The full list is in `openfactor/foods/coverage`, where each missing food has its reason after a `?`.

Twenty-nine foods are stand-ins, named on the food itself: mosambi is counted as orange, bhetki as sea bass, tendu as persimmon and horse gram as moth beans, for example. Green chana (jinjra) rests on the label of a single frozen pack, whose protein looks low; the amount page says so before it is logged.

**Coverage is thinnest in Mizoram, Meghalaya and Nagaland**, and most Northeast dishes rest on short published descriptions rather than on a cook from there. Restaurant portions and fat vary too much to be exact about anywhere.

## Barcodes

The camera reads EAN-13, EAN-8 and UPC codes on the phone, without a network. Several lines of the picture must agree, and more than one frame, because a wrong number is worse than a second try. In 160 blurred test pictures it read 67 and got none wrong. No picture is kept.

A barcode the app does not know opens a new food with the number filled in. Copy the label once, and the next scan finds your food. It is saved on the phone and in backups, and is not sent anywhere. Codes a shop prints for loose goods (starting with 2) mean something different in every shop, so the app says so instead of guessing. Typing the number in search can still find a food you entered yourself; it never picks a bundled pack for a shop code.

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
| `coverage/*.txt` | What people eat in each state, and which foods are a right answer |
| `sources/records.tsv` | The cited rows, copied from the published archives |

After a change, run `python3 tooling/build_food_catalog.py`, then the core tests. For `products.txt`, run `python3 tooling/build_product_labels.py`. Only a new citation needs the archives: see `tooling/extract_food_sources.py --help`.
