package org.openfactor.app

import androidx.compose.runtime.Composable

@Composable
fun RoutineBuilder(
    exercises: List<Exercise>,
    onBack: () -> Unit,
    onSave: (String, List<String>) -> Unit,
) {
    TemplateEditor(null, exercises, onBack, { routine ->
        onSave(routine.name, routine.exerciseIds)
        null
    })
}
