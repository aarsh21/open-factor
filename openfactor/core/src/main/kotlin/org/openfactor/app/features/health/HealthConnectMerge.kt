package org.openfactor.app

/**
 * Manual dates win; one imported reading is kept per date. A provider-derived ID identifies the same
 * provider reading across syncs, so re-importing it replaces the earlier copy even when an older
 * version filed it under another date. Readings without one (legacy callers) retain the existing ID.
 * Readings the user deleted locally stay deleted.
 */
fun AppData.withHealthConnectWeights(incoming: List<ScaleWeightRecord>): AppData {
    require(incoming.all { it.healthConnectOrigin != null })
    incoming.forEach { it.validate() }
    val deleted = healthConnect.deletedWeights
    var records = scaleWeights
    for (record in incoming) {
        if (deleted.any { it.suppresses(record) }) continue
        val providerReading = isHealthConnectRecordId(record.id)
        // An edited import became the user's own reading: keep it, and never duplicate its ID.
        if (providerReading && records.any { it.id == record.id && it.healthConnectOrigin == null }) continue
        val day = records.filter { it.date == record.date }
        if (day.any { it.healthConnectOrigin == null }) continue
        val replacement = if (providerReading) record else record.copy(id = day.firstOrNull()?.id ?: record.id)
        records = records.filterNot { it.date == record.date || (providerReading && it.id == record.id) } + replacement
    }
    return copy(scaleWeights = records)
}

/**
 * Deleting an imported reading (or an edited copy that still carries its provider ID) leaves a
 * tombstone so the next sync does not bring it back. Manual readings are simply removed.
 */
fun AppData.withoutScaleWeight(id: String): AppData {
    val removed = scaleWeights.firstOrNull { it.id == id } ?: return this
    val remaining = scaleWeights.filterNot { it.id == id }
    if (removed.healthConnectOrigin == null && !isHealthConnectRecordId(removed.id)) return copy(scaleWeights = remaining)
    val tombstone = HealthConnectDeletedWeight(removed.id, removed.date, removed.healthConnectOrigin)
    return copy(
        scaleWeights = remaining,
        healthConnect = healthConnect.copy(deletedWeights = healthConnect.deletedWeights.filterNot { it == tombstone } + tombstone),
    )
}
