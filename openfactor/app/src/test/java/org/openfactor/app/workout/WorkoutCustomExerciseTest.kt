package org.openfactor.app

import org.junit.Assert.*
import org.junit.Test

class WorkoutCustomExerciseTest {

    @Test
    fun exerciseDefaultsRoundTripWithoutChangingSavedEntries() {
        val defaults = ExerciseDefaults("Global note", 75, true)
        val session = SessionExercise(exerciseId = "chin", notes = "Session note", restSeconds = 0)
        val historical = SessionExercise(exerciseId = "chin", notes = "Old note", restSeconds = 20)
        val draft = SessionExercise(exerciseId = "chin", notes = "Draft note", restSeconds = 44)
        val data = AppData(
            exerciseDefaults = mapOf("chin" to defaults),
            active = Workout(name = "Active", exercises = listOf(session)),
            history = listOf(Workout(name = "History", exercises = listOf(historical))),
            workoutDraft = WorkoutDraft(exercises = listOf(draft)),
        )
        assertEquals(data, DataCodec.decode(DataCodec.encode(data)))
        val fresh = newSessionExercise("chin", defaults)
        assertEquals("", fresh.notes)
        assertEquals(75, fresh.restSeconds)
        assertNull(fresh.sets.single().reps)
        assertNull(fresh.sets.single().weightKg)
        assertTrue(defaults.hasOverrides)
        assertTrue(ExerciseDefaults(restSeconds = 0).hasOverrides)
        val reset = defaults.withoutOverrides()
        assertEquals(ExerciseDefaults("Global note", doNotRecommend = true), reset)
        assertFalse(reset.hasOverrides)
        assertTrue(DataCodec.decode("""{"schemaVersion":1}""").exerciseDefaults.isEmpty())
        for (invalid in listOf("-1", "1801", "1.5", "\"30\"")) assertThrows(IllegalArgumentException::class.java) {
            DataCodec.decode("""{"schemaVersion":1,"exerciseDefaults":{"chin":{"restSeconds":$invalid}}}""")
        }
    }

    @Test
    fun customExerciseMetadataDrivesLoggingAndSurvivesBackup() {
        val draft = CustomExerciseDraft(
            name = " Assisted Hold ", metric1 = SetMetric.ASSISTANCE, metric2 = SetMetric.DURATION,
            primary = listOf("Lats", "Upper Back"), secondary = listOf("Biceps"),
            resistance = listOf(setOf("machine"), setOf("bar", "plates")),
            support = listOf(setOf("bench", "rack"), setOf("station")),
            bodyPercent = "73", rom = 2, stability = 4,
            primaryJoint = "Shoulder Adduction", alternateNames = "Supported Hang, Hang\nSupported Hang",
        )
        val custom = draft.toExercise(listOf(EquipmentItem("machine", "Assistance Machine", "Pin Loaded Machines")), "custom")
        assertEquals("Assisted Hold", custom.name)
        assertEquals(listOf("Supported Hang", "Hang"), custom.aliases)
        assertEquals(0.73, custom.bodyweight, 0.0)
        assertEquals("Multi-joint (compound)", custom.properties["Type"])
        assertEquals("Upper body", custom.properties["Region"])
        val source = AppData(customExercises = listOf(custom), workoutDraft = WorkoutDraft("Not started"), scaleWeights = listOf(ScaleWeightRecord(weightKg = 83.0)))
        val restored = DataCodec.decode(DataCodec.encode(source))
        assertEquals(source, restored)
        assertEquals(custom, restored.customExercises.single())
        assertEquals(listOf(SetMetric.ASSISTANCE, SetMetric.DURATION), restored.customExercises.single().loggingMetrics())
        assertFalse(equipmentRequirementsMet(custom.resistanceEquipment, custom.supportEquipment, setOf("bar", "station")))
        assertFalse(equipmentRequirementsMet(custom.resistanceEquipment, custom.supportEquipment, setOf("machine", "bench")))
        assertTrue(equipmentRequirementsMet(custom.resistanceEquipment, custom.supportEquipment, setOf("machine", "station")))
        assertTrue(equipmentRequirementsMet(custom.resistanceEquipment, custom.supportEquipment, setOf("bar", "plates", "bench", "rack")))
        val legacy = DataCodec.decode("""{"schemaVersion":1,"customExercises":[{"id":"old","name":"Old","muscle":"Other","equipment":"Bodyweight"}]}""")
        assertTrue(legacy.customExercises.single().custom)
        assertFalse(legacy.customExercises.single().archived)
        assertEquals(listOf(SetMetric.WEIGHT, SetMetric.REPS), legacy.customExercises.single().loggingMetrics())
        val catalogExercise = DataCodec.catalog("""[{"id":"air-bike","name":"Air Biking","muscle":"Other","muscles":[]}]""").single()
        assertEquals(listOf("Other"), catalogExercise.muscles)
    }

    @Test
    fun duplicateIsAnEditableNewExerciseWithoutChangingTheOriginal() {
        val aliases = listOf("Supported Hold", "Independent " + "x".repeat(487))
        assertEquals(515, aliases.joinToString(", ").length)
        val original = CustomExerciseDraft(
            name = "Hold", metric1 = SetMetric.ASSISTANCE, metric2 = SetMetric.DURATION,
            type = CustomExerciseType.ISOLATION_LOWER, laterality = "Unilateral",
            primary = listOf("Hamstrings"), secondary = listOf("Glutes"),
            resistance = listOf(setOf("machine"), setOf("bar", "plates")), support = listOf(setOf("bench", "rack")),
            bodyPercent = "7.6", rom = 2, stability = 4,
            primaryJoint = "Knee Flexion", alternateNames = "Supported Hold", instructions = "Keep still",
        ).toExercise(emptyList(), "original").copy(aliases = aliases, frames = listOf("original.png"), clips = listOf("original.mp4"), archived = true)
        val draft = original.duplicateDraft()
        assertEquals("7.6", draft.bodyPercent)
        assertEquals(CustomExerciseType.ISOLATION_LOWER, draft.type)
        val duplicate = draft.copy(name = "Edited Hold", bodyPercent = "81").toExercise(emptyList())
        assertEquals("original", original.id)
        assertEquals("Hold", original.name)
        assertEquals(.076, original.bodyweight, 0.0)
        assertEquals(aliases, original.aliases)
        assertNotEquals(original.id, duplicate.id)
        assertTrue(original.archived)
        assertFalse(duplicate.archived)
        assertEquals(original, DataCodec.decode(DataCodec.encode(AppData(customExercises = listOf(original)))).customExercises.single())
        assertEquals("Edited Hold", duplicate.name)
        assertEquals(.81, duplicate.bodyweight, 0.0)
        assertEquals(listOf(setOf("machine"), setOf("bar", "plates")), duplicate.resistanceEquipment)
        assertEquals(listOf(setOf("bench", "rack")), duplicate.supportEquipment)
        assertEquals(listOf(SetMetric.ASSISTANCE, SetMetric.DURATION), duplicate.loggingMetrics())
        assertEquals(listOf("Hamstrings"), duplicate.muscles)
        assertEquals(listOf("Glutes"), duplicate.secondary)
        assertEquals(aliases, duplicate.aliases)
        assertEquals("Keep still", duplicate.instructions)
        assertTrue(duplicate.frames.isEmpty() && duplicate.clips.isEmpty())
        assertFalse(original.copy(properties = original.properties - "Region").duplicateDraft().validBasics)
        assertFalse(draft.copy(resistance = emptyList()).validDetails)
        val extended = draft.copy(alternateNames = draft.alternateNames + ", Additional hold").toExercise(emptyList())
        assertEquals(aliases + "Additional hold", extended.aliases)
        assertNotEquals(duplicate.id, extended.id)
        assertEquals(listOf(duplicate, extended), DataCodec.decode(DataCodec.encode(AppData(customExercises = listOf(duplicate, extended)))).customExercises)
    }

    @Test
    fun infoClassificationUsesRawPatternsWithoutInferringFromNameOrMuscles() {
        val source = Exercise("classification", "Chest press", "Chest", "Other",
            properties = mapOf("Type" to "Multi-joint (compound)", "Region" to "Core", "Movement Patterns" to "Lower Back Accessory"))
        assertEquals("Lower body", source.effectiveRegion)
        assertEquals("Compound Lower", source.infoTypeLabel)
        assertEquals(CustomExerciseType.COMPOUND_LOWER, source.duplicateDraft().type)
        fun patterns(value: String) = source.copy(properties = source.properties + ("Movement Patterns" to value))
        assertEquals("Compound Upper", patterns("Triceps Accessory, Chest Accessory").infoTypeLabel)
        assertEquals("Core", patterns("Lower Back Accessory, Horizontal Pull").infoTypeLabel)
        assertEquals("Core", patterns("Lower Back Accessory, Chest Accessory").infoTypeLabel)
        assertEquals("Core", patterns("Lower Back Accessory, Ab Accessory").infoTypeLabel)
        assertEquals("Core", patterns("Lower Back Accessory, Oblique Acessory").infoTypeLabel)
        assertEquals("Core", patterns("None").infoTypeLabel)
        assertEquals(emptyList<String>(), patterns("None").movementPatterns)
        assertEquals(listOf("Horizontal Pull", "Vertical Pull"), patterns("Horizontal Pull, Vertical Pull").movementPatterns)
        val absent = source.copy(properties = source.properties - "Movement Patterns")
        assertNull(absent.movementPatterns)
        assertNull(absent.infoTypeLabel)
        assertNull(absent.duplicateDraft().type)
        assertNull(source.copy(properties = source.properties - "Region").infoTypeLabel)
        val fullBody = source.copy(properties = source.properties + ("Region" to "Full body"))
        assertEquals("Compound Lower", fullBody.infoTypeLabel)
        assertEquals(CustomExerciseType.COMPOUND_FULL, fullBody.duplicateDraft().type)
        assertEquals("Lower Isolation", source.copy(properties = source.properties + ("Type" to "Single joint (isolation)")).infoTypeLabel)
        assertEquals("Upper Isolation", patterns("Chest Accessory").copy(properties = patterns("Chest Accessory").properties + ("Type" to "Single joint (isolation)")).infoTypeLabel)
    }

    @Test
    fun customCreationRequiresExplicitMetricsAndContributionButAllowsSkippedMuscles() {
        val blank = CustomExerciseDraft(name = "Hold")
        assertFalse(blank.validBasics)
        assertFalse(blank.validDetails)
        val ready = blank.copy(metric1 = SetMetric.DURATION, bodyPercent = "0")
        assertTrue(ready.validBasics && ready.validDetails)
        val saved = ready.toExercise(emptyList())
        assertTrue(saved.muscles.isEmpty())
        assertEquals(saved, DataCodec.decode(DataCodec.encode(AppData(customExercises = listOf(saved)))).customExercises.single())
        assertTrue(equipmentRequirementsMet(saved.resistanceEquipment, saved.supportEquipment, emptySet()))
        for (percent in listOf("", "-1", "100.1", "NaN")) assertFalse(ready.copy(bodyPercent = percent).validDetails)
        assertEquals(100.0, ready.copy(bodyPercent = "100").contribution!!, 0.0)
        val maximum = ready.copy(bodyPercent = "100").toExercise(emptyList())
        assertEquals(maximum, DataCodec.decode(DataCodec.encode(AppData(customExercises = listOf(maximum)))).customExercises.single())
        assertThrows(IllegalArgumentException::class.java) {
            DataCodec.decode("""{"schemaVersion":1,"customExercises":[{"id":"invalid","name":"Hold","muscle":"Other","equipment":"Bodyweight","bodyweight":1.01}]}""")
        }
        assertFalse(ready.copy(metric2 = SetMetric.DURATION_PER_SIDE).validBasics)
        assertTrue(ready.copy(metric2 = SetMetric.DISTANCE_LONG).validBasics)
    }
}
