package net.ruippeixotog.metaportalhome.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import java.time.Instant
import kotlin.math.abs
import net.ruippeixotog.metaportalhome.Settings
import net.ruippeixotog.metaportalhome.core.Background
import net.ruippeixotog.metaportalhome.core.Sun
import net.ruippeixotog.metaportalhome.ui.*
import net.ruippeixotog.metaportalhome.ui.backgrounds.scene

private val sizes = listOf("Small" to 0.9f, "Standard" to 1f, "Large" to 1.12f, "Larger" to 1.25f)

/** The choices for the time of day. Null follows the sun. */
private val daylight =
    listOf(
        "Auto" to null,
        "Sunrise" to Sun(1.0, true),
        "Day" to Sun(40.0, false),
        "Golden" to Sun(5.0, false),
        "Sunset" to Sun(1.0, false),
        "Dusk" to Sun(-4.0, false),
        "Night" to Sun(-30.0, false),
    )

@Composable
internal fun appearanceSummary(settings: Settings, background: Background): Summary {
    val fixedSun by settings.fixedSun.collectAsState()
    val time = daylight.find { it.second == fixedSun }?.first
    return Summary(listOfNotNull(background.scene.name, time).joinToString(", "))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppearanceSettings(settings: Settings, background: Background, sun: Sun) {
    val scale by settings.scale.collectAsState()
    val fixedSun by settings.fixedSun.collectAsState()
    Group("Background") {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Background.entries.forEach { view ->
                Preview(view, sun, view == background) { settings.setBackground(view) }
            }
        }
    }
    val place = LocalPlace.current
    val auto =
        remember(place) {
            val at = place?.let { p ->
                listOf(true, false).map { Sun.next(it, Instant.now(), p)?.clock() }
            }
            if (at == null || null in at) "Auto is light from 08:00 to 18:00"
            else "Auto follows the sun: up at ${at[0]}, down at ${at[1]}"
        }
    Group("Time of day", auto) { Choice(daylight, { it == fixedSun }, settings::setFixedSun) }
    Group("Size") { Choice(sizes, { abs(scale - it) < 0.01f }, settings::setScale) }
}

@Composable
private fun Preview(view: Background, sun: Sun, chosen: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    val picture = picture(view, sun, 320)
    Column(
        Modifier.width(150.dp).press(depth = 0.95f, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth()
                .aspectRatio(1.6f)
                .clip(RoundedCornerShape(16.dp))
                .background(if (chosen) p.amber else p.raised)
                .padding(3.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(p.background),
        ) {
            picture?.let {
                Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
        Words(
            view.scene.name,
            Type.label,
            if (chosen) ink else soft,
            Modifier.padding(top = 6.dp),
        )
    }
}
