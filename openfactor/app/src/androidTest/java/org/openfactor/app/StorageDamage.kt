package org.openfactor.app

import android.content.Context
import java.io.File

/** Folders with something in them stand where the preferences file and its backup belong, so Android cannot write there. */
internal fun whileUnwritable(context: Context, preferences: String, block: () -> Unit) {
    val inTheWay = listOf("xml", "xml.bak").map { File(context.dataDir, "shared_prefs/$preferences.$it") }
    inTheWay.forEach { it.delete(); check(File(it, "something").mkdirs()) }
    try { block() } finally { inTheWay.forEach { it.deleteRecursively() } }
}

/** Every file of workouts is kept twice. These are for what happens when that did not help. */
internal fun copiesOf(directory: File) = File("${directory.path}-copies")
internal fun damageWithItsCopy(directory: File, key: String, text: String = "damaged") =
    listOf(directory, copiesOf(directory)).map { File(it, "$key.json") }.filter { it.isFile }.forEach { it.writeText(text) }
