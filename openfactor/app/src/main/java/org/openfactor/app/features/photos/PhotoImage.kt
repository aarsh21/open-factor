package org.openfactor.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage

@Composable
internal fun PhotoImage(
    store: ProgressPhotoStore,
    reference: String,
    label: String?,
    modifier: Modifier,
) {
    var failed by remember(reference) { mutableStateOf(false) }
    Box(modifier, contentAlignment = Alignment.Center) {
        AsyncImage(
            store.file(reference),
            label,
            Modifier.fillMaxSize(),
            contentScale = ContentScale.Fit,
            onError = { failed = true },
            onSuccess = { failed = false },
        )
        if (failed)
            Text(
                "Photo unavailable\nReattach the original",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
    }
}
