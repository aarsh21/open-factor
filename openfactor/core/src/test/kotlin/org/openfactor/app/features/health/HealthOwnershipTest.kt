package org.openfactor.app

import org.junit.Assert.*
import org.junit.Test

class HealthOwnershipTest {
    @Test fun anEditedImportBelongsToThePersonAndItsDeletionSurvivesRefresh() {
        val record = ScaleWeightRecord(id = healthConnectRecordId("record"), weightKg = 70.0, healthConnectOrigin = "scale")
        val manual = record.copy(healthConnectOrigin = null, weightKg = 72.0)
        assertEquals(WeightOwner.EDITED_IMPORT, manual.owner)
        val data = AppData(scaleWeights = listOf(manual))
        assertEquals(data, data.withHealthConnectWeights(listOf(record)))
        val deleted = data.withoutScaleWeight(manual.id)
        assertEquals(deleted, deleted.withHealthConnectWeights(listOf(record)))
    }

    @Test fun orphanedProtectionIsReleasedAndCannotHideANewerDeletion() {
        val start = ShareLedger(shared = mapOf("a" to "written"), protected = setOf("orphan"))
        assertTrue(start.recovered(null, emptySet()).protected.isEmpty())
        val guarded = start.recovered("checkpoint", emptySet())
        assertEquals(setOf("a"), guarded.protected)
        assertTrue(guarded.recovered("checkpoint", setOf("a")).recovered("checkpoint", emptySet()).protected.isEmpty())
    }
}
