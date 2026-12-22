# Credits

The public workout app bundles **Geist Sans** and **Geist Serif** by Vercel in collaboration with basement.studio under the SIL Open Font License 1.1. The unmodified fonts come from the [official Geist v1.9.0 release](https://github.com/vercel/geist-font/releases/tag/v1.9.0); the full license is in `openfactor/app/src/main/assets/fonts/OFL-Geist.txt`, and exact source URLs and hashes are in `openfactor/app/src/main/assets/fonts/geist-provenance.json`. It also bundles 44 unmodified exercise illustrations by Everkinetic, distributed through wger under Creative Commons BY-SA 3.0 Unported. [The media manifest and attribution guide](docs/open-factor/LICENSED-MEDIA.md) record the 21 reviewed exercise mappings, source URLs, original authors, licenses, and hashes. These image licenses are independent of the MIT-licensed application code. No endorsement is implied.

Open Factor is independently maintained by [aarsh21](https://github.com/aarsh21).

## Food data

The food log is built from these sources. [FOOD-DATA.md](docs/open-factor/FOOD-DATA.md) explains how, and what the numbers cannot tell you.

- **USDA FoodData Central**, U.S. Department of Agriculture, Agricultural Research Service. Public domain (CC0 1.0).
- **McCance and Widdowson's Composition of Foods Integrated Dataset 2021**, Public Health England. Contains public sector information licensed under the [Open Government Licence v3.0](https://www.nationalarchives.gov.uk/doc/open-government-licence/version/3/).
- **[Open Food Facts](https://world.openfoodfacts.org)**, © Open Food Facts contributors, [Open Database License 1.0](https://opendatacommons.org/licenses/odbl/1-0/). `catalog.tsv` and `packaged.tsv` are offered under the same licence.
- **[Standard Tables of Food Composition in Japan 2020](https://www.mext.go.jp/a_menu/syokuhinseibun/mext_01110.html)** (Eighth Revised Edition), Ministry of Education, Culture, Sports, Science and Technology, Japan, used under the [MEXT website terms](https://www.mext.go.jp/b_menu/1351168.htm). We picked 28 foods, wrote their English names and changed the layout.
- **Makers' labels.** `products.tsv` holds nutrition facts copied by hand from packets sold in India. Brand names belong to their owners and are used only to say which packet it is.

None of them endorses Open Factor.

## Exercise videos

A special thank you to **[Jeff Nippard](https://www.youtube.com/@JeffNippard)** for the exercise demonstration videos. The videos remain his and their original owners' property and are not relicensed by Open Factor.

## Application code

Application code is released under the [MIT License](LICENSE).

## Libraries and icons

Open Factor uses Kotlin, Jetpack Compose, AndroidX (including CameraX), Coil and Material icons under their respective licenses. Barcodes are read with [ZXing](https://github.com/zxing/zxing) core, Apache License 2.0.

## Reference content

Exercise reference media and other content imported from the supplied MacroFactor Workouts APK retain their original ownership. They are not relicensed by Open Factor. See [asset provenance and coverage](docs/open-factor/ASSETS.md).
