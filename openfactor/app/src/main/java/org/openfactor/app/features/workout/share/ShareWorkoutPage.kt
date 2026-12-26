package org.openfactor.app

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

private enum class Going { NO, OUT, KEPT }

/** The finished workout as a picture, exactly as it will be posted. Swipe for another one; one button sends it. */
@Composable
internal fun ShareWorkoutPage(workout: Workout, catalog: Map<String, Exercise>, history: List<Workout>, prefs: Preferences, onClose: () -> Unit) = FullPage(onClose) {
    val context = LocalContext.current
    val shared = remember(workout, catalog, history, prefs) { workout.posted(catalog, history, prefs.pounds, prefs.distanceImperial) }
    val muscles = remember(workout, catalog) { muscleWorkloads(listOf(workout), catalog).filter { it.weightedSets > 0 }.associate { it.muscle to it.weightedSets } }
    // Only another workout changes what there is to show, and that can come from another phone while this is open.
    val styles = remember(shared, muscles) { shared.styles(muscles, MuscleDrawings.included(context)) }
    // Read before anyone gets to the picture that is made of it.
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { MuscleDrawings.loadShapes(context) } }
    ShareGallery("Share workout", "workout-${workout.localDate()}", styles, shared, { it.label }, { shared.spoken(it, muscles.keys) }, around = { it.around }, onClose = onClose) { card, shape, ground, built ->
        SharePictureOf(card, shared, muscles, shape, ground, built)
    }
}

/** Pictures of a day or a workout use the same full-size preview, photo controls and Android export. */
@Composable
internal fun <S : Enum<S>> ShareGallery(
    title: String, file: String, styles: List<S>, revision: Any, label: (S) -> String, spoken: (S) -> String,
    around: (S) -> Boolean = { false }, food: Boolean = false, onClose: () -> Unit,
    draw: @Composable (S, ShareShape, ShareGround, () -> Float) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val feel = LocalFeel.current
    val motion = LocalAppMotionEnabled.current
    var shape by rememberSaveable { mutableStateOf(ShareShape.STORY) }
    var photo by rememberSaveable { mutableStateOf<Uri?>(null) }
    var plane by rememberSaveable { mutableStateOf(SharePlane.OWN) }
    var look by rememberSaveable { mutableStateOf(PhotoLook.ORIGINAL) }
    var going by remember { mutableStateOf(Going.NO) }
    var problem by remember { mutableStateOf<String?>(null) }
    val chosen = rememberSharePhoto(photo, look) { photo = null; problem = "That photo couldn’t be opened. Choose another one." }
    val own = OF.palette
    val flat = remember(plane, own) { plane.ground(own, food) }
    val picture = chosen.picture
    // Kept until it is another one, or every small picture would be drawn again with each page that is turned.
    val ground = remember(picture, flat, own, chosen) { picture?.let { behind -> SharePlane.NIGHT.ground(own).let { ShareGround(it.colour, Color.White, Color.White, it.palette, behind, chosen::place, around = flat) } } ?: flat }
    val built = remember { Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(Unit) { built.animateTo(1f, tween(if (food) AppMotion.Enter else AppMotion.Surface * 3, easing = AppMotion.EaseOut)) }
    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> if (uri != null) { photo = uri; going = Going.NO; problem = null } }
    fun choosePhoto() = pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
    Column(Modifier.fillMaxSize()) {
        PageHeading(title, onClose)
        val pages = rememberPagerState { styles.size }
        val layers = styles.associateWith { key(it) { rememberGraphicsLayer() } }
        val style = styles[pages.currentPage.coerceAtMost(styles.lastIndex)]
        var sending by remember { mutableStateOf<Job?>(null) }
        // What was asked for before something else was chosen is not sent any more.
        LaunchedEffect(style, shape, plane, look, photo, revision) { sending?.cancel(); going = Going.NO; if (photo != null) problem = null }
        LaunchedEffect(chosen) { snapshotFlow { chosen.moves }.drop(1).collect { sending?.cancel(); going = Going.NO } }
        fun send(keep: Boolean) {
            if (going == Going.OUT) return
            going = Going.OUT
            problem = null
            sending = scope.launch {
                try {
                    // Someone quick gets the whole picture, not the part that was built so far.
                    built.snapTo(1f)
                    chosen.settled { photo?.let { it to look } }
                    repeat(2) { withFrameNanos { } }
                    val picture = SharePicture(layers.getValue(style).toImageBitmap(), chosen.picture != null,
                        "$file-${style.name.lowercase()}-${shape.name.lowercase()}")
                    if (keep && SharePicture.canKeep) { picture.keep(context); feel.play(Touch.LOGGED); going = Going.KEPT }
                    else { context.startActivity(picture.sheet(context)); going = Going.NO }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    going = Going.NO
                    problem = "Couldn’t make the picture. Free up storage and try again."
                }
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            // The next picture looks in from the side, so it is plain that there is one.
            val side = ((maxWidth - (maxHeight - 16.dp) * (ShareWidth / shape.height)) / 2).coerceAtLeast(36.dp)
            HorizontalPager(pages, Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = side), pageSpacing = 14.dp,
                beyondViewportPageCount = 1, key = { styles.getOrNull(it) ?: it }) { page ->
                Box(Modifier.fillMaxSize().padding(vertical = 8.dp), Alignment.Center) {
                    val card = styles.getOrNull(page) ?: return@Box
                    val layer = layers.getValue(card)
                    val words = "${label(card)} picture: ${spoken(card)}"
                    Picture(shape, Modifier.testTag("share-picture").clearAndSetSemantics { contentDescription = words }.clip(OF.shape).placePhoto(chosen)) {
                        Box(Modifier.fillMaxSize().drawWithContent {
                            layer.record { this@drawWithContent.drawContent() }
                            drawLayer(layer)
                        }) { draw(card, shape, ground) { built.value } }
                    }
                }
            }
        }
        ShareStyleRow(styles, pages, shape, label) { small -> Picture(shape) { draw(small, shape, ground) { 1f } } }
        ShareLookRow(remember(own) { SharePlane.offered(own, food) }, plane, { plane = it }, chosen.looks.takeIf { photo != null && it.isNotEmpty() }, look, { look = it },
            ::choosePhoto, { photo = null }, around = around(style), food = food, modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 8.dp))
        Column(Modifier.padding(horizontal = Gutter).padding(bottom = 12.dp), Arrangement.spacedBy(12.dp)) {
            SegmentedChoice(ShareShape.entries.map { it to it.label }, shape, { shape = it }, Modifier.fillMaxWidth())
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (SharePicture.canKeep) QuietCompanion(if (going == Going.KEPT) "Saved" else "Save", if (going == Going.KEPT) Icons.Rounded.Check else Icons.Rounded.Download) {
                    if (going != Going.KEPT) send(keep = true)
                }
                PrimaryAction("Share", { send(keep = false) }, Modifier.weight(1f), icon = Icons.Rounded.Share)
            }
        }
    }
}

/** Laid out at the size it is posted in and only shown smaller, so what is seen is what is sent. */
@Composable
private fun Picture(shape: ShareShape, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val width = (ShareWidth.value * ShareDensity).toInt()
    val height = (shape.height.value * ShareDensity).toInt()
    Box(modifier.layout { measurable, room ->
        val picture = measurable.measure(Constraints.fixed(width, height))
        val scale = minOf(room.maxWidth / width.toFloat(), room.maxHeight / height.toFloat())
        layout((width * scale).toInt(), (height * scale).toInt()) {
            picture.placeWithLayer(0, 0) { scaleX = scale; scaleY = scale; transformOrigin = TransformOrigin(0f, 0f) }
        }
    }) {
        // The picture is in English for whoever sees it, so it reads the same way on every phone.
        CompositionLocalProvider(LocalDensity provides Density(ShareDensity, 1f), LocalLayoutDirection provides LayoutDirection.Ltr, content = content)
    }
}
