package org.openfactor.app

import org.junit.Assert.*
import org.junit.Test

class GymEquipmentTest {
    @Test
    fun gymSelectionsAndWeightsSurviveBackup() {
        val gym =
            GymProfile(
                name = "Garage",
                icon = "garage",
                equipmentIds = setOf("bar", "plates"),
                weightsKg = mapOf("plates" to listOf(1.25, 2.5, 5.0)),
            )
        val source = AppData(gyms = listOf(gym))
        assertEquals(source, DataCodec.decode(DataCodec.encode(source)))
        val oldBackup = DataCodec.decode("{\"schemaVersion\":1}")
        assertTrue(oldBackup.gyms.isEmpty())
    }

    @Test
    fun gymAvailabilityRequiresAllMembersOfAnAlternativeGroup() {
        val resistance = listOf(setOf("bar", "plates"), setOf("dumbbells"))
        val support = listOf(setOf("bench", "rack"), setOf("station"))
        assertFalse(equipmentRequirementsMet(resistance, support, setOf("bar", "station")))
        assertFalse(equipmentRequirementsMet(resistance, support, setOf("bar", "plates", "bench")))
        assertTrue(equipmentRequirementsMet(resistance, support, setOf("bar", "plates", "station")))
        assertTrue(
            equipmentRequirementsMet(resistance, support, setOf("dumbbells", "bench", "rack"))
        )
        assertTrue(equipmentRequirementsMet(emptyList(), emptyList(), emptySet()))
    }

    @Test
    fun equipmentReferencesMayNameAnEntityOrAnEquipmentGroup() {
        val index =
            org.json.JSONObject(
                """{"bar":{"type":"equipment"},"plates":{"type":"equipment"},"bar-and-plates":{"type":"resistanceEquipmentGroup","equipment":["bar","plates"]}}"""
            )
        assertEquals(setOf("bar"), resolveEquipmentRequirement(index, "bar"))
        assertEquals(setOf("bar", "plates"), resolveEquipmentRequirement(index, "bar-and-plates"))
        assertFalse(
            equipmentRequirementsMet(
                listOf(resolveEquipmentRequirement(index, "bar")),
                emptyList(),
                emptySet(),
            )
        )
    }
}
