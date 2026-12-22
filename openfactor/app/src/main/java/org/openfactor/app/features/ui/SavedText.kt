package org.openfactor.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.autoSaver
import androidx.compose.runtime.saveable.rememberSaveable

/**
 * Typed text that outlives a rebuilt screen. A plain `rememberSaveable { mutableStateOf("") }` files the live state
 * itself in the saved bundle, and a text field that loses focus while the old screen is torn down can still write its
 * own, older text into it. Saving a copy of the text leaves nothing to overwrite.
 */
@Composable
internal fun rememberSavedText(vararg inputs: Any?, initial: () -> String): MutableState<String> =
    rememberSaveable(*inputs, stateSaver = autoSaver()) { mutableStateOf(initial()) }
