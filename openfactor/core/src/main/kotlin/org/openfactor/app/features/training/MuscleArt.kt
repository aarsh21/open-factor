package org.openfactor.app

/**
 * The packaged body drawing, divided once where a named muscle takes its colour. Colouring it for a
 * workout then only joins the pieces, so a list of workouts doesn't search the drawing for each row.
 */
class MuscleArt(xml: String) {
    private val pieces = mutableListOf<String>()
    private val muscles = mutableListOf<String>()

    init {
        val themed = xml.replace("#DCDCDC", "#353535").replace("#EEEEEE", Plain)
        var from = 0
        Paths.findAll(themed).forEach { path ->
            val muscle = Id.find(path.value)?.groupValues?.get(1) ?: return@forEach
            var at = themed.indexOf(Plain, path.range.first)
            while (at in path.range) {
                pieces += themed.substring(from, at)
                muscles += muscle
                from = at + Plain.length
                at = themed.indexOf(Plain, from)
            }
        }
        pieces += themed.substring(from)
    }

    /** [color] gets the name used in the drawing; null keeps the muscle plain. */
    fun colored(color: (String) -> String?): String {
        val chosen = HashMap<String, String>()
        return buildString(pieces.sumOf { it.length } + muscles.size * Plain.length) {
            muscles.forEachIndexed { index, muscle ->
                append(pieces[index]).append(chosen.getOrPut(muscle) { color(muscle) ?: Plain })
            }
            append(pieces.last())
        }
    }

    private companion object {
        const val Plain = "#555555"
        val Paths = Regex("<path\\b[^>]*>")
        val Id = Regex("id=\"([^\"]+)\"")
    }
}
