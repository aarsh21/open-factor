package org.openfactor.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** The flat colours a picture can stand on: the app as they have it first, then the colours of its other palettes. */
internal enum class SharePlane(val label: String, private val palette: AppPalette? = null) {
    OWN("Your colour"), NIGHT("Night"), PAPER("Paper"), BLUE("Blue", AppPalette.CHARCOAL), AMBER("Amber", AppPalette.EMBER), GREEN("Green", AppPalette.MOSS);

    fun ground(own: PaletteColors, food: Boolean = false): ShareGround = when (this) {
        OWN -> if (food) ShareGround(own.food, own.onFood, own.onFood, own) else ShareGround(own.accent, own.onPrimary, own.onPrimary, own)
        // The app after dark: white words and the number in its own colour.
        NIGHT -> own.takeIf { it.isDark }.let { it ?: AppPalette.CHARCOAL.colors(dark = true) }.let { night -> ShareGround(night.background, night.content, if (food) night.food else night.accent, night) }
        PAPER -> AppPalette.MONO.colors(dark = false).let { ShareGround(it.background, it.content, it.content, own) }
        else -> palette!!.colors(dark = true).let { ShareGround(it.accent, it.onFood, it.onFood, it) }
    }

    companion object {
        /** Nobody is offered the same colour twice. */
        fun offered(own: PaletteColors, food: Boolean = false) = entries.filter { it.palette == null || !it.palette.colors(dark = true).accent.looksLike(if (food) own.food else own.accent) }
    }
}

private fun Color.looksLike(other: Color) = abs(red - other.red) + abs(green - other.green) + abs(blue - other.blue) < .3f

private val Height = 52.dp

/** What the picture stands on, in one line: a photo and its looks, and the colours wherever the picture has any. */
@Composable
internal fun ShareLookRow(
    planes: List<SharePlane>, plane: SharePlane, onPlane: (SharePlane) -> Unit, looks: Map<PhotoLook, androidx.compose.ui.graphics.ImageBitmap>?, look: PhotoLook, onLook: (PhotoLook) -> Unit,
    onPhoto: () -> Unit, onNoPhoto: () -> Unit, around: Boolean, food: Boolean, modifier: Modifier = Modifier,
) = Row(modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Gutter - 4.dp).height(Height).selectableGroup(), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
    LookAction(Icons.Rounded.AddPhotoAlternate, if (looks == null) "Add photo" else "Change photo", onPhoto)
    val own = OF.palette
    if (looks != null) {
        LookAction(Icons.Rounded.Close, "Remove photo", onNoPhoto)
        looks.forEach { (each, picture) ->
            Choice(each.label, each == look, Modifier.width(48.dp).height(Height).padding(horizontal = 2.dp).clip(RoundedCornerShape(10.dp)), { onLook(each) }) {
                Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                if (each == look) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .45f)), Alignment.Center) { Icon(Icons.Rounded.Check, null, Modifier.size(22.dp), tint = Color.White) }
            }
        }
    }
    if (looks == null || around) planes.forEach { each ->
        val ground = each.ground(own, food)
        val hidden = ground.colour.looksLike(own.background)
        Choice(each.label, each == plane, Modifier.size(48.dp).padding(4.dp).clip(CircleShape).background(if (hidden) own.elevated else ground.colour), { onPlane(each) }) {
            if (each == plane) Icon(Icons.Rounded.Check, null, Modifier.size(20.dp), tint = ground.figure)
            // Night on a dark page and paper on a light one are only seen by their number.
            else if (hidden) Box(Modifier.size(12.dp).clip(CircleShape).background(ground.figure))
        }
    }
}

@Composable
private fun Choice(label: String, chosen: Boolean, modifier: Modifier, onClick: () -> Unit, content: @Composable () -> Unit) {
    val feel = LocalFeel.current
    Box(modifier.selectable(chosen, role = Role.RadioButton) { if (!chosen) feel.play(Touch.KEY); onClick() }.semantics { contentDescription = label }, Alignment.Center) { content() }
}

@Composable
private fun LookAction(icon: ImageVector, label: String, onClick: () -> Unit) =
    Box(Modifier.size(48.dp).padding(4.dp).clip(CircleShape).background(OF.card).actionRow(onClick = onClick), Alignment.Center) {
        Icon(icon, label, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface)
    }
