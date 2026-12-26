package org.openfactor.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Android composition root: owns capabilities and lifetime, not product mutations.
 *
 * Created on the main thread (the activity), stored data loads on a worker and [startup] gates the UI; nothing can
 * save before then because [commands] does not exist yet, so defaults never overwrite stored data. Created off the
 * main thread (tests, workers), it loads synchronously as before. Touching [commands] or [data] before [startup]
 * waits for the load instead of guessing.
 */
class WorkoutViewModel internal constructor(application: Application, example: AppData?) : AndroidViewModel(application) {
    constructor(application: Application) : this(application, null)

    internal val isLarp = example != null
    // An example session never opens the personal store, ledger, photo directory or provider vault.
    private val store by lazy { check(!isLarp); WorkoutStore(application) }
    private val historySync by lazy { HistorySync(application, viewModelScope, store) { commands } }
    internal val sync: SyncActions get() = historySync
    internal fun syncForeground() { if (!isLarp) historySync.foreground() }
    val photoStore by lazy { check(!isLarp); ProgressPhotoStore(application) }
    internal val templateInbox = TemplateInbox()
    private val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val library = (application as? OpenFactorApplication)?.exerciseLibrary
        ?: ExerciseLibraryRepository().also { it.load(application) }
    internal val foodLibrary = (application as? OpenFactorApplication)?.foodLibrary ?: FoodLibraryRepository()
    /** Reads a meal with the person's own AI provider. Built on first use, so it costs nothing to people who never log food. */
    private val mealOwner = lazy { check(!isLarp); MealAssistant(application, viewModelScope) { foodLibrary.mealMatcher(application) { data.value.nutrition } } }
    internal val meals by mealOwner
    internal fun resumeMeals() {
        if (isLarp) return
        if (mealOwner.isInitialized()) meals.checkExpiry()
        else viewModelScope.launch(Dispatchers.IO) {
            // Expired drafts also leave disk when the person opens only training.
            if (MealKeep(getApplication()).exists) meals.opened.join()
        }
    }

    internal val updates by lazy { check(!isLarp); UpdateCenter.create(application, viewModelScope) }
    internal val labels by lazy { LabelReader(meals, viewModelScope) }
    private class StoredState(val data: AppData, val recovery: StorageRecovery?)
    private val welcome = MutableStateFlow(false)
    internal val showSignIn = welcome.asStateFlow()
    internal fun finishWelcome() { welcome.value = false }

    private fun readStorage(): StoredState {
        val data = store.load()
        // Recovery state is only known after load() has inspected (and preserved) unreadable data.
        val recovery = store.recovery()
        welcome.value = recovery == null && !store.hasRecoveryPayloads() && getApplication<Application>().offerSignIn(data)
        return StoredState(data, recovery)
    }
    private val createdOnMain = android.os.Looper.myLooper() == android.os.Looper.getMainLooper()
    private val initialLoad: Deferred<StoredState> =
        if (example != null) CompletableDeferred(StoredState(example, null))
        else if (createdOnMain) saveScope.async { readStorage() } else CompletableDeferred(readStorage())
    private val startupState = MutableStateFlow(StartupPhase.READING)
    internal val startup = startupState.asStateFlow()
    private val _storageRecovery = MutableStateFlow<StorageRecovery?>(null)
    private val commandsHolder = lazy {
        val stored = runBlocking { initialLoad.await() }
        startupState.value = StartupPhase.INITIALIZING
        _storageRecovery.value = stored.recovery
        if (isLarp) WorkoutCommands(
            initial = stored.data, scope = saveScope, write = {},
            catalog = { catalog }, equipmentPreset = { equipmentCatalog.prefill(it) },
            equipmentItems = { equipmentCatalog.items },
        ) else createCommands(stored.data)
    }
    val commands: WorkoutCommands by commandsHolder
    private fun createCommands(initial: AppData) = WorkoutCommands(
        initial = initial, scope = saveScope, write = store::save,
        catalog = { catalog }, equipmentPreset = { equipmentCatalog.prefill(it) },
        equipmentItems = { equipmentCatalog.items }, requirePhotoFiles = photoStore::requireFiles,
        onPublished = { previous, next ->
            if (previous.active != next.active || (next.active != null && previous.preferences != next.preferences))
                WorkoutNotifications.sync(getApplication(), next)
            if (previous.progressPhotos != next.progressPhotos) cleanPhotos()
            if (previous.history !== next.history) historySync.historyChanged()
        },
        onDeferredFailure = { android.util.Log.w("WorkoutStore", "Deferred save failed; edits remain pending", it) },
    )
    val data: StateFlow<AppData> get() = commands.data
    val persistence get() = commands.persistence
    val finishWorkout by lazy { WorkoutFinishController(commands, viewModelScope) }
    val storageRecovery = _storageRecovery.asStateFlow()
    val hasStorageRecovery: Boolean get() = store.hasRecoveryPayloads()
    private val _libraryReady = MutableStateFlow(false)
    val libraryReady = _libraryReady.asStateFlow()
    internal val libraryLoad = library.state
    val catalog: List<Exercise> get() = library.snapshot?.catalog.orEmpty()
    val equipmentCatalog: EquipmentCatalog get() = requireNotNull(library.snapshot) { "The library is still loading" }.equipment

    fun exercises(d: AppData = data.value) = commands.exercises(d)

    private fun prepareLibrary(snapshot: LoadedExerciseLibrary) {
        runPersistenceAction { commands.ensureDefaultGym(snapshot.equipment.prefill("everything")) }
        runPersistenceAction { commands.programsAsSplits() }
        _libraryReady.value = true
    }

    fun retryLibrary() {
        library.load(getApplication())
        viewModelScope.launch {
            runCatching { library.await() }.onSuccess { snapshot ->
                // Library preparation edits data, so it waits for the stored data it would otherwise replace.
                initialLoad.await()
                prepareLibrary(snapshot)
            }
        }
    }

    init {
        if (!isLarp) store.catalogNames = { catalog.associate { it.id to it.name } }
        if (isLarp) {
            commands
            _libraryReady.value = true
            startupState.value = StartupPhase.READY
        } else if (createdOnMain) {
            retryLibrary()
            viewModelScope.launch {
                initialLoad.await()
                commands // Publishes the loaded snapshot; cheap now that loading is complete.
                startupState.value = StartupPhase.READY
                refreshNotifications()
                attachWallClock()
                getReady()
            }
        } else {
            commands
            startupState.value = StartupPhase.READY
            prepareLibrary(runBlocking { library.await() })
            refreshNotifications()
            attachWallClock()
        }
    }

    /** What the first save and the first search would otherwise wait for, once nobody is waiting for the first page. */
    private suspend fun getReady() {
        delay(FIRST_PAGE_MS)
        library.state.first { it is ExerciseLibraryLoad.Ready }
        saveScope.launch(Dispatchers.Default) {
            // Only a head start: what is wrong with the data is the first save's to say.
            runCatching { store.prepare(data.value) }
            ExerciseSearchIndexes.forExercises(exercises()).warmSearch()
        }
    }

    // After loading and the first notification refresh: touching commands earlier would block on the load,
    // and a clock change while no logger was alive is applied now.
    private fun attachWallClock() = WorkoutWallClock.attach(getApplication(), commands)

    fun refreshNotifications(): Unit = commands.withSnapshot {
        if (!isLarp) WorkoutNotifications.sync(getApplication(), it, forceRefresh = true)
    }

    /** Nothing can be pending before the stored data has loaded. */
    fun flushPendingSaves(): Boolean = !commandsHolder.isInitialized() || commands.flushPendingSaves()

    fun retryPersistence() {
        viewModelScope.launch(Dispatchers.IO) { commands.retryPendingSaves() }
    }

    fun dismissPersistenceFailure() { commands.dismissPersistenceFailure() }

    override fun onCleared() {
        if (!isLarp) historySync.close()
        if (!isLarp && commandsHolder.isInitialized()) {
            WorkoutWallClock.detach(commands)
            commands.flushPendingSaves()
        }
        saveScope.cancel()
    }

    /** Returns the exported originals' digests for [completeStorageRecoveryExport]. */
    fun exportStorageRecovery(output: OutputStream): Set<String> = store.exportRecovery(output, photoStore::exportRecoveryPhotos)

    /** Call after the export document closed successfully: retires those originals, resumes cleanup. */
    fun completeStorageRecoveryExport(digests: Set<String>) {
        store.completeRecoveryExport(digests)
        _storageRecovery.value = store.recovery()
        cleanPhotos()
    }

    fun discardStorageRecovery(): Boolean = store.discardRecovery().also {
        _storageRecovery.value = store.recovery()
        cleanPhotos()
    }

    fun dismissStorageRecovery() {
        if (store.dismissRecovery()) _storageRecovery.value = null
    }

    fun cleanPhotos(draft: Collection<String> = emptyList()): Unit = commands.withSnapshot { snapshot ->
        val recoveryReferences = store.recoveryPhotoReferences()
        if (recoveryReferences != null) photoStore.clean(snapshot.photoReferences() + recoveryReferences + draft)
    }

    internal fun releasePhotoReader(reader: java.io.Closeable) {
        reader.close()
        saveScope.launch {
            commands.withSnapshot { snapshot ->
                val recovery = store.recoveryPhotoReferences() ?: return@withSnapshot
                photoStore.cleanReleased(snapshot.photoReferences() + recovery)
            }
        }
    }

    fun restore(text: String) {
        photoStore.prepare(ByteArrayInputStream(text.toByteArray())).use { restore(it) }
    }

    /** Replaces the app with a whole backup. */
    fun restore(backup: PreparedPhotoBackup) {
        require(backup.contents.whole) { "This file holds only part of your data" }
        val decoded = backup.data
        val restored = (if (decoded.gyms.isEmpty()) decoded.copy(gyms = listOf(
            GymProfile(name = "Everything gym", equipmentIds = equipmentCatalog.prefill("everything")),
        )) else decoded).withProgramsAsSplits()
        commands.withSnapshot {
            store.ledger.restore {
                commands.replaceData(restored) {
                    backup.install()
                    store.beforeRestore()
                }
            }
            historySync.afterRestore()
        }
        store.restoredForSharing()
        cleanPhotos()
    }

    /** Adds parts of a file to the app, as one change that goes to other phones like any other. */
    internal fun restoreParts(backup: PreparedPhotoBackup, parts: Set<RestorePart>): RestoreUndo? = commands.withSnapshot {
        val photos = RestorePart.PHOTOS in parts
        if (photos) backup.install()
        try { commands.restoreParts(backup.contents, parts, catalogIds()) } finally { if (photos) cleanPhotos() }
    }

    internal fun restoreChanges(backup: PreparedPhotoBackup): List<RestoreChange> = data.value.restoreChanges(backup.contents, catalogIds())

    internal fun nothingToLose(data: AppData): Boolean = data.nothingToLose(equipmentCatalog.prefill("everything"))

    private fun catalogIds() = catalog.mapTo(HashSet()) { it.id }

    fun export(output: OutputStream) {
        val (snapshot, retained) = commands.withSnapshot { it to photoStore.retainForExport(it) }
        try { photoStore.export(snapshot, output) } finally { releasePhotoReader(retained) }
    }

    fun export(): String = ByteArrayOutputStream().also { export(it) }.toString("UTF-8")
}

internal enum class StartupPhase { READING, INITIALIZING, READY }

/** Longer than the first page takes to draw on a slow phone, shorter than it takes to start a workout from it. */
private const val FIRST_PAGE_MS = 700L
