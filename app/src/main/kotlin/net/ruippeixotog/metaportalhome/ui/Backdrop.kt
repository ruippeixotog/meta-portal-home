package net.ruippeixotog.metaportalhome.ui

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlin.math.floor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.ruippeixotog.metaportalhome.core.Background
import net.ruippeixotog.metaportalhome.core.Sun

/**
 * What the Portal draws for a [Background]. [paint] makes the picture for a height of the sun, at a
 * width in pixels and 8:5; it is also used for the small preview in the settings. Without it, the
 * background is the palette's plain colour.
 */
class Scene(val name: String, val paint: ((Sun, Int) -> Bitmap)?)

val Background.scene: Scene
    get() =
        when (this) {
            Background.MIRAMAR -> Scene("Miramar", ::miramar)
            Background.LONDON -> Scene("London", ::london)
            Background.PLAIN -> Scene("Plain", null)
        }

/** The picture behind the widgets, redrawn as the sun moves. */
@Composable
fun Backdrop(background: Background, sun: Sun) {
    val picture = picture(background, sun, 1280)
    Crossfade(picture, animationSpec = tween(1600), label = "backdrop") {
        if (it != null) Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

/** The picture of a background, or null while it is first drawn and when it has none. */
@Composable
fun picture(background: Background, sun: Sun, width: Int): ImageBitmap? {
    // Steps of half a degree, about three minutes. Pictures do not change beyond these heights.
    val step = Sun((floor(sun.height * 2) / 2).coerceIn(-9.0, 14.0), sun.rising)
    val picture by
        produceState<ImageBitmap?>(null, background, step, width) {
            value =
                background.scene.paint?.let { paint ->
                    withContext(Dispatchers.Default) { paint(step, width).asImageBitmap() }
                }
        }
    return picture
}
