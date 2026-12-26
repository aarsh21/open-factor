package org.openfactor.app

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream

/**
 * One bounded, versioned record. No backups, paths, source UUIDs, media, defaults or personal notes.
 * Public exercises travel by catalog ID. Custom exercises travel inline, with only their training facts.
 */
object TemplateFile {
    private const val FORMAT = "Open Factor template 1"
    private const val WITH_WARMUPS = "Open Factor template 2"
    private const val LIMIT = 512 * 1024

    fun encode(routine: Routine, catalog: Map<String, Exercise>, includeNotes: Boolean = false): ByteArray {
        require(routine.validationError() == null && routine.prescriptionSource != PrescriptionSource.LEGACY_REPEATED)
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).apply {
            // Keep ordinary templates readable by the first release with sharing.
            val warmups = routine.prescriptions.any { it.warmupSets > 0 }
            field(if (warmups) WITH_WARMUPS else FORMAT)
            field(routine.name.trim(), 80)
            writeInt(routine.exerciseIds.size)
            for (target in routine.effectivePrescriptions()) {
                val exercise = catalog.getValue(target.exerciseId)
                if (exercise.custom) {
                    writeByte(1)
                    custom(exercise)
                } else {
                    writeByte(0)
                    field(exercise.id)
                }
                if (warmups) writeInt(target.warmupSets)
                writeInt(target.sets)
                writeInt(target.repsMin ?: -1)
                writeInt(target.repsMax ?: -1)
                writeInt(target.restSeconds ?: -1)
                field(if (includeNotes) target.note else "", TEMPLATE_NOTE_LIMIT, note = true)
                require(size() <= LIMIT)
            }
        }
        return bytes.toByteArray()
    }

    fun read(source: InputStream, catalog: List<Exercise>, equipment: List<EquipmentItem>): SharedTemplate {
        // Even a provider that reports no size must fit. No recursive parser or unbounded allocations.
        val bytes = ByteArrayOutputStream()
        val chunk = ByteArray(8192)
        while (true) {
            val n = source.read(chunk)
            if (n < 0) break
            require(n > 0 && bytes.size() + n <= LIMIT)
            bytes.write(chunk, 0, n)
        }
        val input = DataInputStream(bytes.toByteArray().inputStream())
        val warmups = when (input.field()) {
            FORMAT -> false
            WITH_WARMUPS -> true
            else -> error("Unknown template format")
        }
        val name = input.field(80).trim()
        val library = catalog.filterNot { it.custom }.associateBy { it.id }
        val own = mutableListOf<Exercise>()
        val targets = List(input.readInt().also { require(it in 1..100) }) {
            val exercise = when (input.readUnsignedByte()) {
                0 -> requireNotNull(library[input.field()])
                1 -> input.custom(equipment).also { own.add(it) }
                else -> error("Unknown exercise type")
            }
            fun optional() = input.readInt().takeUnless { it == -1 }
            val warmupSets = if (warmups) input.readInt() else 0
            TemplateExercise(exercise.id, input.readInt(), optional(), optional(), optional(), input.field(TEMPLATE_NOTE_LIMIT, note = true), warmupSets)
        }
        require(input.read() == -1)
        val routine = Routine(name = name, exerciseIds = targets.map { it.exerciseId }, prescriptions = targets)
        require(routine.validationError() == null)
        return SharedTemplate(routine, own)
    }

    private fun checked(value: String, limit: Int, note: Boolean): String {
        require(value.length <= limit && (note || value.isNotBlank()))
        require(value.none { (it.isISOControl() && !(note && it in "\n\r\t")) || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' })
        return value
    }

    private fun DataOutputStream.field(value: String, limit: Int = 128, note: Boolean = false) {
        val bytes = checked(value, limit, note).encodeToByteArray(throwOnInvalidSequence = true)
        writeShort(bytes.size)
        write(bytes)
    }

    private fun DataInputStream.field(limit: Int = 128, note: Boolean = false): String {
        val bytes = ByteArray(readUnsignedShort().also { require(it <= limit * 3) })
        readFully(bytes)
        return checked(bytes.decodeToString(throwOnInvalidSequence = true), limit, note)
    }

    private fun DataOutputStream.custom(exercise: Exercise) {
        val draft = exercise.duplicateDraft()
        fun strings(values: Collection<String>, limit: Int = 64) {
            require(values.size <= limit)
            writeByte(values.size)
            values.forEach { field(it) }
        }
        fun groups(values: List<Set<String>>) {
            require(values.size <= 32)
            writeByte(values.size)
            values.forEach { strings(it) }
        }
        field(exercise.name, 160)
        strings(draft.metrics.map { it.catalogName }, 2)
        field((draft.type ?: CustomExerciseType.COMPOUND_UPPER).name)
        field(draft.laterality)
        strings(draft.primary)
        strings(draft.secondary)
        groups(draft.resistance.ifEmpty { listOf(emptySet()) })
        groups(draft.support)
        writeInt(draft.rom)
        writeInt(draft.stability)
        writeDouble(exercise.bodyweight)
    }

    private fun DataInputStream.custom(equipment: List<EquipmentItem>): Exercise {
        fun strings(limit: Int = 64) = List(readUnsignedByte().also { require(it <= limit) }) { field() }
            .also { require(it.distinct().size == it.size) }
        val ids = equipment.mapTo(hashSetOf()) { it.id }
        fun groups() = List(readUnsignedByte().also { require(it <= 32) }) {
            strings().also { require(ids.containsAll(it)) }.toSet()
        }
        val muscles = upperMuscleGroups + lowerMuscleGroups + listOf("Hip flexors", "Other")
        fun targets() = strings().also { require(muscles.containsAll(it)) }
        val name = field(160)
        val metrics = strings(2).map { value -> SetMetric.entries.single { it.catalogName == value } }
        return CustomExerciseDraft(
            name = name, metric1 = metrics.first(), metric2 = metrics.getOrNull(1),
            type = CustomExerciseType.valueOf(field()),
            laterality = field().also { require(it in listOf("Bilateral", "Unilateral", "Asymmetrical")) },
            primary = targets(), secondary = targets(), resistance = groups(), support = groups(),
            rom = readInt(), stability = readInt(),
            bodyPercent = java.math.BigDecimal.valueOf(readDouble()).movePointRight(2).toPlainString(),
        ).toExercise(equipment)
    }
}

class SharedTemplate internal constructor(val routine: Routine, val custom: List<Exercise>)
