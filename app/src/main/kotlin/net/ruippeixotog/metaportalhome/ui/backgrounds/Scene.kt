package net.ruippeixotog.metaportalhome.ui.backgrounds

import android.graphics.Bitmap
import net.ruippeixotog.metaportalhome.core.Background
import net.ruippeixotog.metaportalhome.core.Sun

/**
 * What the Portal draws for a [Background]. [paint] makes the picture for a height of the sun, at a
 * width in pixels and 8:5; it is also used for the small preview in the settings. Without it, the
 * background is the palette's plain colour.
 *
 * To add one:
 * 1. Name it in core's [Background].
 * 2. Write the function that draws it in this package, like [miramar], with the tools in [Sketch].
 * 3. List it in [scene].
 *
 * The guide has an example, and what makes a scene work behind the widgets.
 */
class Scene(val name: String, val paint: ((Sun, Int) -> Bitmap)?)

val Background.scene: Scene
    get() =
        when (this) {
            Background.MIRAMAR -> Scene("Miramar", ::miramar)
            Background.LONDON -> Scene("London", ::london)
            Background.PLAIN -> Scene("Plain", null)
        }
