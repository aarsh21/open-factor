package org.openfactor.app

import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Pick a provider, paste a key, done. Reopened, it is the same page with the plane filled in. */
@Composable
internal fun ConnectAi(assistant: MealAssistant, onBack: () -> Unit, notes: FoodNotes? = null, onDone: (() -> Unit)? = null) {
    val state by assistant.state.collectAsState()
    val kept = when (val now = state) { is AiState.On -> now.connection; is AiState.Lost -> now.connection; AiState.Off -> null }
    var picked by rememberSaveable { mutableStateOf(kept?.provider?.name) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val connected = (state as? AiState.On)?.connection
    // Straight to what is connected; from the list only when there is something to choose.
    LaunchedEffect(kept?.provider) { if (picked == null) picked = kept?.provider?.name }
    fun back() { when { choosing -> choosing = false; connected == null && picked != null -> picked = null; else -> onBack() } }
    BackHandler { back() }
    val provider = picked?.let(AiProvider::named)
    when {
        provider == null -> ProviderList(::back) { picked = it.name }
        choosing && connected != null -> ModelList(assistant, connected, ::back)
        else -> ProviderPage(assistant, provider, connected?.takeIf { it.provider == provider }, state is AiState.Lost, notes, ::back, { choosing = true }, { assistant.disconnect(); picked = null }, onDone)
    }
}

@Composable
private fun ProviderList(onBack: () -> Unit, onPick: (AiProvider) -> Unit) = Column(Modifier.fillMaxSize()) {
    PageHeading("Log with AI", onBack, displayTitle = true)
    LazyColumn(contentPadding = PaddingValues(top = 6.dp, bottom = 40.dp)) {
        items(AiProvider.entries, key = { it.name }) { provider ->
            Box(Modifier.fillMaxWidth().actionRow { onPick(provider) }.padding(horizontal = Gutter, vertical = 9.dp)) { FitText(provider.label, PosterTitle.copy(fontSize = 34.sp)) }
        }
    }
}

@Composable
private fun ProviderPage(
    assistant: MealAssistant, provider: AiProvider, connection: AiConnection?, lost: Boolean, notes: FoodNotes?,
    onBack: () -> Unit, onModels: () -> Unit, onRemove: () -> Unit, onDone: (() -> Unit)?,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val feel = LocalFeel.current
    // Never saved: a key belongs in the key store, not in what Android keeps to restore a page.
    var key by remember { mutableStateOf("") }
    var server by rememberSavedText { "" }
    var model by rememberSavedText { "" }
    var problem by remember(provider) { mutableStateOf(if (lost) AiProblem.LOST_KEY.detail(provider.label) else null) }
    var badAddress by remember { mutableStateOf(false) }
    val said = remember { BringIntoViewRequester() }
    // What went wrong is worth nothing behind the keyboard or below the fold.
    LaunchedEffect(problem) { if (problem != null) { keyboard?.hide(); withFrameNanos { }; said.bringIntoView() } }
    var asksModel by rememberSaveable { mutableStateOf(false) }
    var trying by remember { mutableStateOf<Job?>(null) }
    var panel by rememberSaveable(provider) { mutableStateOf(ProviderPanel.NONE) }
    if (panel == ProviderPanel.NOTES && notes != null) FoodNoteSheet(null, notes.all, "Save", { panel = ProviderPanel.NONE }) { _, kept -> panel = ProviderPanel.NONE; notes.save(kept) }
    val custom = provider == AiProvider.CUSTOM
    fun connect(typed: String) {
        if (trying != null) return
        val address = if (custom) aiServer(server) else ""
        badAddress = address == null
        problem = when { address == null -> "Enter an address that starts with https://"; aiKey(typed) == null -> "That isn’t a key. Copy it again."; else -> null }
        if (problem != null) return
        keyboard?.hide()
        trying = scope.launch {
            val failed = assistant.connect(provider, address!!, typed, model)
            trying = null
            if (failed == null) { key = ""; feel.play(Touch.FOUND) }
            else {
                val account = if (custom) "" else provider.label
                if (custom && (failed == AiProblem.MODEL || failed == AiProblem.UNREADABLE)) { asksModel = true; problem = "It has no list of models. Type the name of one that reads photos." }
                else problem = failed.title + ". " + failed.detail(account)
            }
        }
    }
    fun paste() {
        val copied = context.copiedText()
        if (aiKey(copied) == null) { badAddress = false; problem = "Copy the key first, then paste it here." } else { key = copied.trim(); connect(copied) }
    }
    if (panel == ProviderPanel.DISCONNECT) ConfirmDialog("Remove the key?", "It is deleted from this phone. To use ${connection?.label ?: provider.label} again, paste it again.", "Remove", { panel = ProviderPanel.NONE }) { panel = ProviderPanel.NONE; onRemove() }
    BoxWithConstraints(Modifier.fillMaxSize().imePadding()) {
        val tall = maxHeight > 440.dp
        val plane = if (maxHeight > 640.dp) maxHeight * .4f else if (tall) maxHeight * .3f else 132.dp * LocalDensity.current.fontScale.coerceAtMost(1.4f)
        Column(Modifier.fillMaxSize()) {
            IconButton(onBack, Modifier.padding(start = 6.dp, top = 10.dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                ProviderPlane(connection?.label ?: provider.label, if (connection == null) "" else "Connected", connection != null, trying != null, Modifier.padding(top = 8.dp).height(plane))
                if (connection != null) Column(Modifier.padding(top = 12.dp)) {
                    SettingsRow(Icons.Rounded.AutoAwesome, "AI", connection.model.name, onClick = onModels)
                    if (notes != null) SettingsRow(Icons.Rounded.EditNote, "Notes about your food", spokenNotes("", notes.all), onClick = { panel = ProviderPanel.NOTES })
                    SettingsRow(Icons.Rounded.DeleteOutline, "Remove key", "", onClick = { panel = ProviderPanel.DISCONNECT })
                } else Column(Modifier.padding(horizontal = Gutter).padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val next = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next)
                    if (custom) InputField(server, { server = it; problem = null }, Modifier.fillMaxWidth(), label = { Text("Address") }, placeholder = { Text("https://") }, singleLine = true, isError = problem != null && badAddress, keyboardOptions = next)
                    if (asksModel) InputField(model, { model = it.trim(); problem = null }, Modifier.fillMaxWidth(), label = { Text("Model") }, singleLine = true, keyboardOptions = next)
                    InputField(key, { key = it; problem = null }, Modifier.fillMaxWidth(), label = { Text("Key") }, singleLine = true, isError = problem != null && !badAddress,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Go), keyboardActions = KeyboardActions { connect(key) })
                    problem?.let { Text(it, Modifier.bringIntoViewRequester(said).semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                    val whom = if (custom) "that server" else provider.company
                    Text("Photos and words you log go to $whom" + if (custom) "." else " and are charged to your account there.", color = OF.muted, style = MaterialTheme.typography.bodyMedium)
                    if (provider == AiProvider.OPENCODE_GO) Text("OpenCode made Go for writing code, so it may limit other uses.", color = OF.muted, style = MaterialTheme.typography.bodyMedium)
                    if (provider.keysPage.isNotEmpty()) QuietAction("Get a key", null, { context.openPage(provider.keysPage) })
                }
            }
            Column(Modifier.navigationBarsPadding().padding(horizontal = Gutter).padding(top = 10.dp, bottom = 14.dp)) {
                when {
                    connection != null -> if (onDone != null) PrimaryAction("Done", onDone)
                    trying != null -> QuietAction("Stop", null, { trying?.cancel(); trying = null }, Modifier.fillMaxWidth().heightIn(min = 52.dp))
                    key.isEmpty() -> PrimaryAction("Paste key", ::paste)
                    else -> PrimaryAction("Connect", { connect(key) })
                }
            }
        }
    }
}

/** Asked for live, so a model that was withdrawn is not in it and a new one is. */
@Composable
private fun ModelList(assistant: MealAssistant, connection: AiConnection, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var models by remember { mutableStateOf(listOf(connection.model)) }
    var problem by remember { mutableStateOf<AiProblem?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    var query by rememberSavedText { "" }
    LaunchedEffect(tries) {
        problem = null
        assistant.models().onSuccess { models = it }.onFailure { problem = (it as? AiException)?.problem ?: AiProblem.OFFLINE }
    }
    val words = query.lowercase().split(' ').filter(String::isNotEmpty)
    val shown = models.filter { model -> words.all { it in model.name.lowercase() || it in model.id.lowercase() } }
    Column(Modifier.fillMaxSize().imePadding()) {
        PageHeading("Choose an AI", onBack, displayTitle = true)
        if (models.size > 12) InputField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = Gutter).padding(bottom = 6.dp), label = { Text("Search") }, singleLine = true,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search))
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)) {
            problem?.let { item { EmptyContent(it.title, it.detail(connection.label), "Try again", { tries++ }, modifier = Modifier.padding(horizontal = 12.dp)) } }
            items(shown, key = { it.id }) { model ->
                PreferenceChoice(model.name, model.id == connection.model.id, if (model.id == model.name || models.count { it.name == model.name } == 1) "" else model.id) {
                    scope.launch { problem = assistant.choose(model); if (problem == null) onBack() }
                }
            }
        }
    }
}

/** Read only when "Paste key" is pressed. */
private fun Context.copiedText(): String = runCatching {
    (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
}.getOrNull().orEmpty().take(8_000)

private fun Context.openPage(address: String) {
    try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address))) } catch (_: ActivityNotFoundException) { }
}

private enum class ProviderPanel { NONE, DISCONNECT, NOTES }
