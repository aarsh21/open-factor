package org.openfactor.app

import org.junit.Assert.*
import org.junit.Test

class PlateMathTest {
    @Test fun loadsHeaviestPlatesFirstPerSide() {
        val load = plateLoad(142.5, 20.0, KILOGRAM_PLATES)
        assertEquals(listOf(25.0, 25.0, 10.0, 1.25), load.perSide)
        assertEquals(142.5, load.loaded, 1e-9)
        assertTrue(load.exact)
    }

    @Test fun poundPlatesHandleFractionalPlatesWithoutDrift() {
        val load = plateLoad(230.0, 45.0, POUND_PLATES)
        assertEquals(listOf(45.0, 45.0, 2.5), load.perSide)
        assertTrue(load.exact)
    }

    @Test fun unreachableTargetsRoundDownAndSayso() {
        val load = plateLoad(101.0, 20.0, KILOGRAM_PLATES)
        assertEquals(100.0, load.loaded, 1e-9)
        assertFalse(load.exact)
    }

    @Test fun barOnlyAndBelowBar() {
        assertEquals(emptyList<Double>(), plateLoad(20.0, 20.0, KILOGRAM_PLATES).perSide)
        assertTrue(plateLoad(20.0, 20.0, KILOGRAM_PLATES).exact)
        val below = plateLoad(15.0, 20.0, KILOGRAM_PLATES)
        assertTrue(below.belowBar)
        assertTrue(below.perSide.isEmpty())
    }

    @Test fun rejectsInvalidInput() {
        assertThrows(IllegalArgumentException::class.java) { plateLoad(Double.NaN, 20.0, KILOGRAM_PLATES) }
        assertThrows(IllegalArgumentException::class.java) { plateLoad(100.0, -1.0, KILOGRAM_PLATES) }
        assertThrows(IllegalArgumentException::class.java) { plateLoad(100.0, 20.0, listOf(0.0)) }
    }

    @Test fun barDetectionUsesEquipment() {
        fun exercise(equipment: String, options: List<String> = emptyList()) = Exercise("id", "Lift", "Chest", equipment, equipmentOptions = options)
        assertTrue(exercise("Barbell").usesLoadedBar())
        assertTrue(exercise("Safety squat bar and weight plates").usesLoadedBar())
        assertTrue(exercise("Smith Machine").usesLoadedBar())
        assertTrue(exercise("Other", listOf("EZ bar")).usesLoadedBar())
        assertTrue(exercise("Barbell and weight plates").usesLoadedBar())
        assertTrue(exercise("Open trap bar and weight plates").usesLoadedBar())
        assertFalse(exercise("Dumbbell").usesLoadedBar())
        assertFalse(exercise("Cable").usesLoadedBar())
        assertFalse(exercise("Band").usesLoadedBar())
        // Catalog names that mention a bar or Smith machine but have no standard bar to load.
        assertFalse(exercise("Cable", listOf("Pin-loaded Smith machine functional trainer")).usesLoadedBar())
        assertFalse(exercise("Chest-supported T-bar row").usesLoadedBar())
        assertFalse(exercise("Standing T-bar row (without chest support)").usesLoadedBar())
        assertFalse(exercise("Fixed-weight EZ bar").usesLoadedBar())
        assertFalse(exercise("Fixed-weight straight bar").usesLoadedBar())
        assertFalse(exercise("Tib bar trainer and weight plates").usesLoadedBar())
    }
}
