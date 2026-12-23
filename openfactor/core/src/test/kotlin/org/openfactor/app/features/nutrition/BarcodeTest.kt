package org.openfactor.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BarcodeTest {
    private val label = LabelDraft("Green chana chaat").with(Nutrient.KCAL, "120").with(Nutrient.PROTEIN, "7").with(Nutrient.CARBS, "18").with(Nutrient.FAT, "2")

    @Test fun onlyWholeNumbersOfTheRightLengthAreBarcodes() {
        assertEquals("8901058000290", Barcode.digits(" 8 901058 000290 "))
        assertNull(Barcode.digits("7up")); assertNull(Barcode.digits("1234567")); assertNull(Barcode.digits("890105800029012"))
        assertNull("only plain digits", Barcode.digits("८९०१०५८०"))
    }

    @Test fun oneWrongDigitIsNoticed() {
        val good = "8901491100519"
        assertTrue(Barcode.isValid(good))
        for (at in good.indices) for (digit in '0'..'9') if (digit != good[at])
            assertFalse(Barcode.isValid(good.replaceRange(at, at + 1, "$digit")))
        assertTrue("UPC-A", Barcode.isValid("036000291452")); assertTrue("EAN-8", Barcode.isValid("96385074"))
        assertFalse(Barcode.isValid("00000000"))
    }

    @Test fun shopLabelsAreKnownByTheirFirstDigit() {
        assertTrue(Barcode.isShopOwn("2100001005009")); assertFalse(Barcode.isShopOwn("8901491100519")); assertFalse(Barcode.isShopOwn("29638507"))
    }

    @Test fun everyGlobalPackIsFoundHoweverItsNumberIsWritten() {
        val packs = FoodTestData.packs
        for (food in packs.foods) if (food.barcode.isNotEmpty() && !Barcode.isShopOwn(food.barcode)) {
            assertSame(food.barcode, food, packs.byBarcode[Barcode.key(food.barcode)])
            assertSame(food, packs.byBarcode[Barcode.key("0" + food.barcode)])
        }
    }

    /** A maker's page rarely prints the barcode; the volunteer row it replaces still leads to it. */
    @Test fun aReplacedPacksBarcodeFindsTheMakersLabel() {
        val volunteer = food("off:8901491100519", FoodKind.PACKAGED, "8901491100519")
        val maker = food("maker:kurkure", FoodKind.MAKER, "")
        val packs = FoodCatalog.mergePacks(listOf(maker), listOf(volunteer))
        assertEquals(listOf(maker), packs.foods)
        assertSame(maker, packs.byBarcode["8901491100519"])
    }

    @Test fun aNewFoodKeepsItsBarcodeThroughSavingAndBackup() {
        val commands = FoodTestData.commands()
        val saved = commands.saveOwnFood(label.copy(barcode = "8 901058 000290").build("mine", null))
        assertEquals("8901058000290", saved.barcode)
        val restored = DataCodec.decode(DataCodec.encode(commands.data.value))
        assertEquals("8901058000290", restored.nutrition.foods.single().barcode)
        assertEquals("editing keeps it", "8901058000290", LabelDraft.from(restored.nutrition.foods.single()).barcode)
    }

    /** Numbers a provider read off a pack must never turn into "the numbers you entered". */
    @Test fun aLabelCopiedFromAPhotoSaysSoForGood() {
        val commands = FoodTestData.commands()
        val copied = commands.saveOwnFood(label.build("mine", null).copy(source = "$PACK_SOURCE by Test"))
        assertEquals("a company an older version wrote down is left out", PACK_SOURCE, DataCodec.decode(DataCodec.encode(commands.data.value)).nutrition.foods.single().source)
        assertEquals("editing keeps it", copied.source, commands.saveOwnFood(LabelDraft.from(copied).copy(name = "Other").build("mine", copied)).source)
        val bundled = food("maker:kurkure", FoodKind.MAKER, "").copy(cite = "maker's page", source = "Read on 1 May")
        assertEquals("a bundled food's source does not follow a copy", "", commands.saveOwnFood(LabelDraft.from(bundled).build("copy", bundled)).source)
    }

    @Test fun aMistypedBarcodeStopsTheSaveAndNoneIsFine() {
        assertTrue(label.ready); assertEquals("", label.build("mine", null).barcode)
        val slip = label.copy(barcode = "8901058000291")
        assertTrue(slip.barcodeWrong); assertFalse(slip.ready)
        assertTrue(label.copy(barcode = "890105").barcodeWrong)
    }

    private fun food(id: String, kind: FoodKind, barcode: String) =
        Food(id, "Masala munch", Nutrients(List(Nutrient.entries.size) { if (it < 4) 10.0 else null }), kind = kind, brand = "Kurkure", barcode = barcode)
}
