package org.openfactor.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LabelReadingTest {
    private fun row(nutrient: String, amount: Any, unit: String) = """{"nutrient":"$nutrient","amount":$amount,"unit":"$unit"}"""
    private fun label(vararg rows: String, per: String = "100g", serving: Any = 38) =
        """{"name":"Masala oats","brand":"Example","per":"$per","serving_name":"Sachet","serving_grams":$serving,"rows":[${rows.joinToString(",")}]}"""
    @Test fun rowsMayArriveBeforeTheColumn() {
        val answer = LabelAnswer()
        answer.add("""{"rows":[${row("energy", 120, "kcal")}],""")
        assertNull(answer.reading.into(LabelDraft("Bar")).number(Nutrient.KCAL))
        answer.add(""""per":"serving","serving_grams":30}""")
        val filled = answer.reading.into(LabelDraft("Bar"))
        assertEquals(400.0, filled.per100g!!.kcal, 0.0)
    }

    @Test fun noGuessingOrMixingColumns() {
        val bar = read(label(row("energy", 120, "kcal"), per = "serving", serving = 30))
        assertEquals(400.0, bar.into(LabelDraft("Bar", servingGrams = "30")).per100g!!.kcal, 0.0)
        assertNull(bar.into(LabelDraft("Bar", servingGrams = "60")).number(Nutrient.KCAL))
        assertNull(bar.into(LabelDraft("Bar").with(Nutrient.PROTEIN, "8")).number(Nutrient.KCAL))
        assertNull(read(label(row("energy", 120, "kcal"), per = "?")).into(LabelDraft("Bar")).number(Nutrient.KCAL))
    }

    @Test fun streamingAndRetakesReplaceOnlyWhatTheScanProvided() {
        val answer = LabelAnswer()
        val manual = LabelDraft("My pack").with(Nutrient.PROTEIN, "7")
        answer.add("""{"per":"100g","rows":[${row("salt", 1, "g")},${row("energy", 600, "kJ")},""")
        assertEquals("400", answer.reading.into(manual).values[Nutrient.SODIUM.ordinal])
        answer.add("""${row("sodium", 325, "mg")},${row("energy", 140, "kcal")}]}""")
        val exact = answer.reading.into(manual)
        assertEquals(325.0, exact.number(Nutrient.SODIUM))
        assertEquals(140.0, exact.number(Nutrient.KCAL))
        val retake = read(label(row("energy", 240, "kcal"), row("protein", 8, "g")))
        val updated = retake.into(manual)
        assertNull(updated.number(Nutrient.SODIUM))
        assertEquals(240.0, updated.number(Nutrient.KCAL))
        assertEquals(7.0, updated.number(Nutrient.PROTEIN))
        assertNull(retake.into(manual, setOf("KCAL")).number(Nutrient.KCAL))
    }

    private val oats = label(row("energy", 389, "kcal"), row("protein", 10.5, "g"), row("carbohydrate", 66, "g"), row("fat", 7.2, "g"), row("sodium", 820, "mg"))
    private fun read(text: String) = LabelAnswer().also { it.add(text) }.reading

    @Test fun `the name comes first and each line follows as it is read`() {
        val answer = LabelAnswer()
        val seen = ArrayList<LabelReading>()
        oats.forEach { if (answer.add(it.toString())) seen += answer.reading }
        assertEquals("Masala oats", seen.first().name)
        assertEquals(listOf(0, 1, 2, 3, 4, 5), seen.map { it.rows.size })
        assertTrue(answer.complete)
        val food = seen.last().into(LabelDraft(barcode = "8901491101837")).build("mine", null)
        assertEquals("Example", food.brand)
        assertEquals("8901491101837", food.barcode)
        assertEquals(listOf(389.0, 10.5, 66.0, 7.2), food.per100g.values.take(4))
        assertEquals(820.0, food.per100g[Nutrient.SODIUM]!!, 1e-9)
        assertNull("what the pack does not print stays unknown", food.per100g[Nutrient.FIBRE])
        assertEquals(FoodMeasure("sachet", 38.0), food.measures.single())
    }

    @Test fun `units are turned into what the app keeps`() {
        val rows = read(label(row("energy", 1628, "kJ"), row("salt", 2.5, "g"), row("calcium", 0.12, "g"), row("iron", 900, "mcg"), row("fat", 500, "mg"))).rows
        assertEquals(389.1, rows[Nutrient.KCAL]!!, .05)
        assertEquals(1000.0, rows[Nutrient.SODIUM]!!, 1e-9)
        assertEquals(120.0, rows[Nutrient.CALCIUM]!!, 1e-9)
        assertEquals(.9, rows[Nutrient.IRON]!!, 1e-9)
        assertEquals(.5, rows[Nutrient.FAT]!!, 1e-9)
    }

    @Test fun `what is printed outright wins over what would be worked out, in any order`() {
        listOf(arrayOf(row("energy", 389, "kcal"), row("energy", 1628, "kJ"), row("sodium", 820, "mg"), row("salt", 2, "g")),
            arrayOf(row("energy", 1628, "kJ"), row("energy", 389, "kcal"), row("salt", 2, "g"), row("sodium", 820, "mg"))).forEach { rows ->
            assertEquals(mapOf(Nutrient.KCAL to 389.0, Nutrient.SODIUM to 820.0), read(label(*rows)).rows)
        }
    }

    @Test fun `a doubtful line is left blank, never zero`() {
        val rows = read(label(row("energy", 389, "g"), row("protein", "\"10\"", "g"), row("fat", -1, "g"), row("sugars", 5, "%"), row("trans_fat", 0, "g"), row("carbohydrate", 0, "g"), "{}")).rows
        assertEquals(mapOf(Nutrient.CARBS to 0.0), rows)
        val draft = LabelReading(rows = rows).into(LabelDraft("Oats"))
        assertTrue(draft.wrong(Nutrient.KCAL) && !draft.ready)
        assertNull(read(label(serving = 0)).servingGrams)
    }

    @Test fun `what was typed is never replaced`() {
        val typed = LabelDraft("My oats", brand = "Mine").with(Nutrient.PROTEIN, "11")
        val filled = read(oats).into(typed)
        assertEquals(listOf("My oats", "Mine", "11", "389"), listOf(filled.name, filled.brand, filled.values[Nutrient.PROTEIN.ordinal], filled.values[Nutrient.KCAL.ordinal]))
        assertFalse("nor is the column they are typing from", read(label(per = "serving")).into(typed).perServing)
    }

    @Test fun `a label per serving or per 100 ml keeps its own column`() {
        val bar = read(label(row("energy", 200, "kcal"), row("protein", 20, "g"), row("carbohydrate", 20, "g"), row("fat", 5, "g"), per = "serving", serving = 50)).into(LabelDraft())
        assertEquals(400.0, bar.build("b", null).per100g.kcal, 1e-9)
        assertTrue(read(label(per = "100ml")).into(LabelDraft()).byVolume)
    }

    @Test fun `a photo without a table reads as nothing`() {
        val answer = LabelAnswer()
        answer.add("""{"name":"","brand":"","per":"100g","serving_name":"","serving_grams":0,"rows":[]}""")
        assertTrue(answer.complete && answer.reading.rows.isEmpty())
        assertEquals(LabelReading(), read("Sorry, I cannot help with that."))
    }

    @Test fun `the instructions and the form agree`() {
        val asked = LabelQuestion(null, "x").asked()
        val fields = asked.schema.getJSONObject("properties")
        val example = JSONObject(asked.instructions.substringAfterLast("in this form:\n"))
        assertEquals(fields.keySet(), example.keySet())
        assertEquals(2, read(example.toString()).rows.size)
        val words = fields.getJSONObject("rows").getJSONObject("items").getJSONObject("properties").getJSONObject("nutrient").getJSONArray("enum")
        repeat(words.length()) { assertTrue(words.getString(it), words.getString(it) in asked.instructions) }
    }
}
