package org.openfactor.app

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.layer.GraphicsLayer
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
import kotlinx.coroutines.launch

private enum class ShareStyle(val label: String) { BEST("Best lift"), TOTAL("Total"), MUSCLES("Muscles"), PHOTO("Photo") }
private enum class Going { NO, OUT, KEPT }

/** The finished workout as a picture, exactly as it will be posted. Swipe for another one; one button sends it. */
@Composable
internal fun ShareWorkoutPage(workout: Workout, catalog: Map<String, Exercise>, history: List<Workout>, prefs: Preferences, onClose: () -> Unit) = FullPage(onClose) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val feel = LocalFeel.current
    val motion = LocalAppMotionEnabled.current
    val shared = remember(workout, catalog, history, prefs) { workout.posted(catalog, history, prefs.pounds) }
    val muscles = remember(workout, catalog) { muscleWorkloads(listOf(workout), catalog).filter { it.weightedSets > 0 }.associate { it.muscle to it.weightedSets } }
    // Settled once: the pager and its tabs count on the same pages for as long as they are open.
    val styles = remember { listOfNotNull(
        // A record is what they will want to show first; without one, everything they lifted.
        ShareStyle.BEST.takeIf { shared.best?.record == true }, ShareStyle.TOTAL, ShareStyle.BEST.takeIf { shared.best?.record == false },
        ShareStyle.MUSCLES.takeIf { muscles.isNotEmpty() && MuscleDrawings.included(context) }, ShareStyle.PHOTO,
    ) }
    val headline = shared.best?.takeIf { it.record }?.headline ?: shared.total
    var shape by rememberSaveable { mutableStateOf(ShareShape.STORY) }
    var photo by rememberSaveable { mutableStateOf<Uri?>(null) }
    var photoShown by remember(photo) { mutableStateOf(false) }
    var going by remember { mutableStateOf(Going.NO) }
    var problem by remember { mutableStateOf<String?>(null) }
    val built = remember { Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(Unit) { built.animateTo(1f, tween(AppMotion.Surface * 3, easing = AppMotion.EaseOut)) }
    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> if (uri != null) { photo = uri; going = Going.NO; problem = null } }
    fun choosePhoto() = pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
    Column(Modifier.fillMaxSize()) {
        PageHeading("Share workout", onClose)
        val pages = rememberPagerState { styles.size }
        val layers = ShareStyle.entries.associateWith { rememberGraphicsLayer() }
        val style = styles[pages.currentPage.coerceAtMost(styles.lastIndex)]
        val ready = style != ShareStyle.PHOTO || photoShown
        LaunchedEffect(style, shape) { going = Going.NO; problem = null }
        fun send(keep: Boolean) {
            if (going == Going.OUT) return
            going = Going.OUT
            problem = null
            scope.launch {
                try {
                    // Someone quick gets the whole picture, not the part that was built so far.
                    built.snapTo(1f)
                    repeat(2) { withFrameNanos { } }
                    val picture = SharePicture(layers.getValue(style).toImageBitmap(), style == ShareStyle.PHOTO,
                        "workout-${workout.localDate()}-${style.name.lowercase()}-${shape.name.lowercase()}")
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
                beyondViewportPageCount = styles.size) { page ->
                Box(Modifier.fillMaxSize().padding(vertical = 8.dp), Alignment.Center) {
                    val chosen = photo
                    val card = styles[page]
                    if (card == ShareStyle.PHOTO && chosen == null) ChoosePhoto(shape, ::choosePhoto)
                    else Picture(shape, layers.getValue(card), "${card.label} picture: ${shared.spoken(card)}") {
                        when (card) {
                            ShareStyle.BEST -> shared.best?.let { BestLiftCard(shared.name, it, shape) { built.value } }
                            ShareStyle.TOTAL -> TotalCard(shared, shape) { built.value }
                            ShareStyle.MUSCLES -> MusclesCard(shared.name, muscles, shape)
                            ShareStyle.PHOTO -> if (chosen != null) PhotoCard(shared.name, headline, chosen, shape) { loaded ->
                                photoShown = loaded
                                if (!loaded) { photo = null; problem = "That photo couldn’t be opened. Choose another one." }
                            }
                        }
                    }
                }
            }
        }
        PageTabs(styles.map { it.label }, pages, Modifier.padding(top = 4.dp))
        Column(Modifier.padding(horizontal = Gutter).padding(bottom = 12.dp), Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                SegmentedChoice(ShareShape.entries.map { it to it.label }, shape, { shape = it }, Modifier.weight(1f))
                if (style == ShareStyle.PHOTO && photo != null) RoundAction(Icons.Rounded.AddPhotoAlternate, "Change photo", ::choosePhoto)
            }
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            if (ready) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (SharePicture.canKeep) QuietCompanion(if (going == Going.KEPT) "Saved" else "Save", if (going == Going.KEPT) Icons.Rounded.Check else Icons.Rounded.Download) {
                    if (going != Going.KEPT) send(keep = true)
                }
                PrimaryAction("Share", { send(keep = false) }, Modifier.weight(1f), icon = Icons.Rounded.Share)
            } else PrimaryAction("Choose photo", ::choosePhoto, icon = Icons.Rounded.AddPhotoAlternate)
        }
    }
}

private fun PostedWorkout.spoken(style: ShareStyle) = name + when (style) {
    ShareStyle.BEST -> best?.run { ", $exercise ${headline.figure} ${headline.words}" + if (record) ", personal record" else "" }.orEmpty()
    ShareStyle.TOTAL -> ", ${total.figure} ${total.words}"
    ShareStyle.MUSCLES, ShareStyle.PHOTO -> ""
}

/** Laid out at the size it is posted in and only shown smaller, so what is seen is what is sent. */
@Composable
private fun Picture(shape: ShareShape, layer: GraphicsLayer, description: String, content: @Composable () -> Unit) {
    val width = (ShareWidth.value * ShareDensity).toInt()
    val height = (shape.height.value * ShareDensity).toInt()
    Box(Modifier.testTag("share-picture").clearAndSetSemantics { contentDescription = description }.clip(OF.shape).layout { measurable, room ->
        val picture = measurable.measure(Constraints.fixed(width, height))
        val scale = minOf(room.maxWidth / width.toFloat(), room.maxHeight / height.toFloat())
        layout((width * scale).toInt(), (height * scale).toInt()) {
            picture.placeWithLayer(0, 0) { scaleX = scale; scaleY = scale; transformOrigin = TransformOrigin(0f, 0f) }
        }
    }) {
        // The picture is in English for whoever sees it, so it reads the same way on every phone.
        CompositionLocalProvider(LocalDensity provides Density(ShareDensity, 1f), LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(Modifier.fillMaxSize().drawWithContent {
                layer.record { this@drawWithContent.drawContent() }
                drawLayer(layer)
            }) { content() }
        }
    }
}

@Composable
private fun ChoosePhoto(shape: ShareShape, onChoose: () -> Unit) =
    Box(Modifier.layout { measurable, room ->
        val scale = minOf(room.maxWidth / ShareWidth.value, room.maxHeight / shape.height.value)
        val picture = measurable.measure(Constraints.fixed((ShareWidth.value * scale).toInt(), (shape.height.value * scale).toInt()))
        layout(picture.width, picture.height) { picture.place(0, 0) }
    }.clip(OF.shape).background(OF.card).actionRow(onClick = onChoose), Alignment.Center) {
        Icon(Icons.Rounded.AddPhotoAlternate, "Choose photo", Modifier.size(44.dp), tint = OF.muted)
    }
