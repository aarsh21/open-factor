package org.openfactor.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.lang.reflect.Modifier
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A backup is the whole app or it is worth nothing. Whatever is added to the saved data has to be put into the fixture,
 * or this fails; once it is there, forgetting it in the backup fails too.
 */
@RunWith(AndroidJUnit4::class)
class BackupCompletenessTest {
    private val fixture = backupRoundTripFixture(12, 32, 24, List(12) { BackupRoundTripAsset("%064x".format(it + 1), File("unused-$it")) }, dense = true)

    @Test fun everythingAnyoneCanSaveComesBackFromABackup() {
        val back = DataCodec.decode(DataCodec.encode(fixture))
        for (field in AppData::class.java.fieldsOf()) assertEquals(field.name, field.get(fixture), field.get(back))
        assertEquals(fixture, back)
    }

    @Test fun theBackupFixtureLeavesNothingAtWhatItWouldBeAnyway() {
        val filled = mutableMapOf<String, Boolean>()
        val seen = mutableSetOf<Any>()
        fun visit(value: Any?) {
            when (value) {
                null, is String, is Number, is Boolean, is Enum<*> -> return
                is Map<*, *> -> { value.keys.forEach(::visit); value.values.forEach(::visit); return }
                is Iterable<*> -> { value.forEach(::visit); return }
            }
            if (value!!.javaClass.name.startsWith("org.openfactor.app.") && seen.add(value)) {
                val plain = runCatching { value.javaClass.getConstructor().newInstance() }.getOrNull()
                value.javaClass.fieldsOf().forEach { field ->
                    val now = field.get(value)
                    val says = if (plain != null) now != field.get(plain) else now != null && now != "" && now != false && now != 0 && now != 0L && now != 0.0 && (now as? Collection<*>)?.isEmpty() != true && (now as? Map<*, *>)?.isEmpty() != true
                    val name = "${value.javaClass.simpleName}.${field.name}"
                    filled[name] = filled[name] == true || says
                    visit(now)
                }
            }
        }
        visit(fixture)
        assertEquals("Give these a value in backupRoundTripFixture, so that the round trip covers them", emptyList<String>(), filled.filterValues { !it }.keys.minus(NotSaved).sorted())
    }

    private fun Class<*>.fieldsOf() = declaredFields.filter { !Modifier.isStatic(it.modifiers) && !it.isSynthetic }.onEach { it.isAccessible = true }

    private companion object {
        /** Only the foods that come with the app have these; what someone saves themselves never does. */
        val NotSaved = listOf("aliases", "category", "hindi", "note", "prominence", "region", "state").map { "Food.$it" }.toSet()
    }
}
