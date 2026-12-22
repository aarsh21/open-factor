package org.openfactor.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LabelDraftTest {
    private fun label(kcal: String, protein: String, carbs: String, fat: String) = LabelDraft("Bar", values = LabelDraft().values)
        .with(Nutrient.KCAL, kcal).with(Nutrient.PROTEIN, protein).with(Nutrient.CARBS, carbs).with(Nutrient.FAT, fat)

    @Test fun blankIsNotZero() {
        val draft = label("450", "10", "60", "18,5")
        assertTrue(draft.ready)
        assertNull(draft.per100g!![Nutrient.FIBRE])
        assertEquals("a comma is a decimal point", 18.5, draft.per100g!!.fat, 1e-9)
        assertFalse("the four main numbers are needed", label("450", "", "60", "18").ready)
    }

    @Test fun aServingIsTurnedIntoHundredGrams() {
        val draft = label("200", "10", "20", "8").copy(perServing = true, servingName = "bar", servingGrams = "50")
        assertEquals(400.0, draft.per100g!!.kcal, 1e-9)
        val food = draft.build("mine", null)
        assertEquals(200.0, food.serving(count = 1.0).nutrients.kcal, 1e-9)
        assertFalse("no weight, no way to scale", draft.copy(servingGrams = "").ready)
        assertFalse(draft.copy(servingGrams = "0").ready)
    }

    @Test fun impossibleLabelsAreStoppedAndOddOnesAreAskedAbout() {
        assertNotNull(label("400", "50", "50", "20").impossible)
        assertNotNull(label("950", "0", "0", "100").impossible)
        val slip = label("4500", "10", "60", "18")
        assertFalse(slip.ready)
        val odd = label("100", "10", "60", "18")
        assertNotNull(odd.doubtful); assertTrue("asked, not stopped", odd.ready)
        assertNull(label("442", "10", "60", "18").doubtful)
    }
}
