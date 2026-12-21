package org.openfactor.app

import android.content.Context
import org.json.JSONObject

/**
 * Literal equipment entities/preset flags. Null and -1 source masses aren't manufactured defaults.
 */
class EquipmentCatalog(context: Context) {
    private val source =
        runCatching {
                context.assets.open("reference/source-catalog.json").bufferedReader().use {
                    JSONObject(it.readText())
                }
            }
            .getOrElse {
                runCatching {
                        context.assets.open("equipment.json").bufferedReader().use {
                            JSONObject(it.readText())
                        }
                    }
                    .getOrNull()
            }
    private val index = source?.optJSONObject("uuidIndex") ?: JSONObject()
    val jointActions: List<String> = index.keys().asSequence().mapNotNull { id ->
        index.getJSONObject(id).takeIf { it.optString("type") == "jointAction" }?.getString("name")
    }.distinct().sorted().toList().ifEmpty {
        context.assets.open("catalog.json").bufferedReader().use { DataCodec.catalog(it.readText()) }
            .flatMap { exercise -> listOf("Primary Joint Action", "Secondary Joint Action").flatMap {
                exercise.properties[it].orEmpty().split(',').map(String::trim)
            } }.filter { it.isNotBlank() && it != "None" }.distinct().sorted()
    }
    val items: List<EquipmentItem> =
        index
            .keys()
            .asSequence()
            .mapNotNull { id ->
                val item = index.getJSONObject(id)
                if (item.optString("type") != "equipment") null
                else
                    EquipmentItem(
                        id,
                        item.getString("name"),
                        index.optJSONObject(item.optString("category"))?.optString("name")
                            ?: "Personal",
                        selection(item, "weightSelectKg").ifEmpty { observedProfileKg[id].orEmpty() },
                        selection(item, "weightSelectLb"),
                        presetLabels.keys.filter { item.optInt(it) == 1 }.toSet(),
                    )
            }
            .toList()
            .sortedWith(compareBy({ it.category }, { it.name }))
            .ifEmpty {
                listOf(
                        "Bodyweight",
                        "Dumbbells",
                        "Barbell",
                        "Weight Plates",
                        "Adjustable Bench",
                        "Pull-Up Bar",
                    )
                    .map { EquipmentItem(it, it, "Equipment") }
            }
    private val itemsById: Map<String, EquipmentItem> = items.associateBy { it.id }
    private val idsByName: Map<String, Set<String>> =
        items.groupBy { it.name.lowercase() }.mapValues { (_, matches) -> matches.mapTo(HashSet()) { it.id } }
    private val bodyweightIds: Set<String> = idsByName["bodyweight only"].orEmpty()
    private val exerciseRequirements: Map<String, Pair<List<Set<String>>, List<Set<String>>>> =
        source?.optJSONArray("exercises")?.let { a ->
            (0 until a.length()).associate { i ->
                val e = a.getJSONObject(i)
                e.getString("id") to
                    (requirements(e, "resistanceEquipmentGroupIds") to
                        requirements(e, "supportEquipmentGroupIds"))
            }
        } ?: emptyMap()

    private fun requirements(e: JSONObject, field: String): List<Set<String>> {
        val a = e.optJSONArray(field) ?: return emptyList()
        return (0 until a.length()).map { i -> resolveEquipmentRequirement(index, a.getString(i)) }
    }

    fun requirementsFor(e: Exercise): Pair<List<Set<String>>, List<Set<String>>> =
        if (e.custom) e.resistanceEquipment to e.supportEquipment
        else exerciseRequirements[e.id]?.let { (resistance, support) ->
            resistance.ifEmpty { listOf(emptySet()) } to support
        } ?: (e.resistanceEquipment to e.supportEquipment)

    fun available(e: Exercise, gym: GymProfile?): Boolean {
        if (gym == null) return true
        val (resistance, support) = if (e.custom) e.resistanceEquipment to e.supportEquipment
            else exerciseRequirements[e.id] ?: return true
        return equipmentRequirementsMet(resistance, support, gym.equipmentIds)
    }

    fun usesResistance(e: Exercise, equipmentId: String): Boolean {
        val item = itemsById[equipmentId] ?: return false
        val resistance = if (e.custom) e.resistanceEquipment else exerciseRequirements[e.id]?.first.orEmpty()
        if (resistance.isNotEmpty()) return resistance.any {
            equipmentId in it || (it.isEmpty() && item.name.equals("Bodyweight only", true))
        }
        return e.equipmentOptions.ifEmpty { listOf(e.equipment) }.any {
            it.equals(item.name, true) || (it.equals("Bodyweight", true) && item.name.equals("Bodyweight only", true))
        }
    }

    /** Equipment these exercises log resistance with, in catalog order. */
    fun resistanceItems(exercises: List<Exercise>): List<EquipmentItem> {
        val used = HashSet<String>()
        exercises.forEach { used += resistanceIds(it) }
        return items.filter { it.id in used }
    }

    private fun resistanceIds(e: Exercise): Set<String> {
        val resistance = if (e.custom) e.resistanceEquipment else exerciseRequirements[e.id]?.first.orEmpty()
        if (resistance.isNotEmpty())
            return resistance.flatMapTo(HashSet()) { group -> group.ifEmpty { bodyweightIds } }
        return e.equipmentOptions.ifEmpty { listOf(e.equipment) }.flatMapTo(HashSet()) { name ->
            idsByName[name.lowercase()].orEmpty() +
                if (name.equals("Bodyweight", true)) bodyweightIds else emptySet()
        }
    }

    fun prefill(key: String): Set<String> =
        if (key == "everything") items.map { it.id }.toSet()
        else items.filter { key in it.presets }.map { it.id }.toSet()

    companion object {
        // The retained Everything Gym profile showed these lists. These are local starter
        // selections, not a recovered factory generator; pounds are not inferred from them.
        private val observedProfileKg = mapOf(
            "25a5c6f170d8805b8c95e7e5b4e8a989" to listOf(5.0, 10.0, 15.0, 20.0),
            "19e5c6f170d8808593d8ecf408c4f749" to listOf(
                1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, 8.0, 9.0, 10.0, 11.0, 12.0, 12.5,
                15.0, 17.5, 20.0, 22.5, 25.0, 27.5, 30.0, 32.5, 35.0, 37.5, 40.0, 42.5,
                45.0, 47.5, 50.0, 52.5, 55.0, 57.5, 60.0, 62.5, 65.0, 67.5, 70.0, 72.5, 75.0,
            ),
            "25a5c6f170d880478d81c880d6ee06a0" to listOf(
                4.0, 6.0, 8.0, 10.0, 12.0, 14.0, 16.0, 18.0, 20.0, 22.0, 24.0, 26.0,
                28.0, 30.0, 32.0, 36.0, 40.0, 44.0, 48.0, 52.0, 56.0, 60.0, 64.0, 68.0,
                72.0, 76.0, 80.0, 84.0, 88.0, 92.0,
            ),
            "19e5c6f170d8802a89e5c8d58b54c757" to (1..14).map { it.toDouble() },
            "25a5c6f170d880c1a55ac08cf52671ab" to listOf(1.25, 2.5, 5.0, 10.0, 15.0, 20.0),
        )

        val presetLabels =
            linkedMapOf(
                "commercialGym" to "Commercial Gym",
                "warehouseGym" to "Warehouse Gym",
                "localGym" to "Local Gym",
                "garageGym" to "Garage Gym",
                "homeGym" to "Home Gym",
            )

        private fun selection(j: JSONObject, key: String): List<Double> =
            j.optString(key)
                .takeIf { it.isNotBlank() && it != "null" }
                ?.split(",")
                ?.mapNotNull { it.trim().toDoubleOrNull()?.takeIf { n -> n.isFinite() && n >= 0 } }
                ?: emptyList()
    }
}
