package net.ruippeixotog.metaportalhome.ui.widgets

import android.graphics.BitmapFactory
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.ruippeixotog.metaportalhome.core.*
import net.ruippeixotog.metaportalhome.ui.*

@Composable
internal fun rememberPicture(source: String, path: String?): ImageBitmap? {
    val home = home(source)
    return rememberPicture(home, path, home::image)
}

/** The picture at a [path] that [from] can [read], or null while there is none. */
@Composable
internal fun rememberPicture(
    from: Any?,
    path: String?,
    read: suspend (String) -> ByteArray?,
): ImageBitmap? =
    produceState<ImageBitmap?>(null, from, path) {
            value = path?.let {
                withContext(Dispatchers.IO) {
                    runCatching {
                        read(it)?.let { bytes ->
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                        }
                    }
                        .getOrNull()
                }
            }
        }
        .value

@Composable
internal fun MediaWidget(w: WidgetConfig.Media, modifier: Modifier) {
    val engine = LocalEngine.current
    val open = LocalOpen.current
    val p = LocalPalette.current
    val e = entity(w.source, w.entity)
    val name = w.name ?: e?.name ?: ""
    val title = e?.attributes?.str("media_title") ?: e?.attributes?.str("app_name")
    val active = e?.isOn == true
    val art = rememberPicture(w.source, e?.attributes?.str("entity_picture").takeIf { active })
    Card(modifier, { open(Detail.Media(w.source, w.entity, name)) }) {
        Tile(
            icon = if (art != null) 72.dp else 56.dp,
            badge = {
                if (art != null) Picture(art, Modifier.size(it).clip(Shapes.picture(it)))
                else Badge(icon("tv", Icons.Rounded.Tv), name, active, p.blue, it)
            },
            control = {
                val size = minOf(it, 56.dp)
                if (active)
                    PlayButton(e.state == "playing", size) {
                        engine.call(w.source, w.entity, "media_play_pause")
                    }
                else if (e?.reachable == true)
                    IconButton(
                        Icons.Rounded.PowerSettingsNew,
                        "Turn on $name",
                        size = size,
                        look = Look.RAISED,
                    ) {
                        engine.power(w.source, w.entity, true)
                    }
            },
        ) {
            TileWords(
                if (active) title ?: name else name,
                if (active) e.attributes.str("media_artist") ?: if (title != null) name else "On"
                else e.status(),
            )
        }
    }
}

@Composable
internal fun MediaDetail(d: Detail.Media) {
    val engine = LocalEngine.current
    val p = LocalPalette.current
    val e = entity(d.source, d.entity) ?: return
    fun send(service: String, vararg data: Pair<String, Any>) =
        engine.call(d.source, d.entity, service, *data)
    val art = rememberPicture(d.source, e.attributes.str("entity_picture"))
    Column(Modifier.width(620.dp)) {
        Heading(d.name, e.status { if (it.isOn) hvacName(it.state) else "Off" }) {
            if (e.can(128) || e.can(256)) PowerToggle(d.source, e, d.name)
        }
        if (e.isOn) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 26.dp),
                Arrangement.spacedBy(22.dp),
                Alignment.CenterVertically,
            ) {
                if (art != null) Picture(art, Modifier.size(150.dp).clip(Shapes.picture(150.dp)))
                Column(Modifier.weight(1f)) {
                    Words(
                        e.attributes.str("media_title")
                            ?: e.attributes.str("app_name")
                            ?: "Nothing playing",
                        Type.subheading,
                        lines = 2,
                    )
                    e.attributes.str("media_artist")?.let { Words(it, Type.body, soft) }
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
                Alignment.CenterVertically,
            ) {
                if (e.can(16))
                    IconButton(
                        Icons.Rounded.SkipPrevious,
                        "Previous",
                        size = 68.dp,
                        look = Look.RAISED,
                    ) {
                        send("media_previous_track")
                    }
                PlayButton(e.state == "playing", 84.dp) {
                    send("media_play_pause")
                }
                if (e.can(32))
                    IconButton(Icons.Rounded.SkipNext, "Next", size = 68.dp, look = Look.RAISED) {
                        send("media_next_track")
                    }
            }
            e.attributes.num("volume_level")?.let { volume ->
                Words("Volume", Type.label, soft, Modifier.padding(top = 26.dp, bottom = 8.dp))
                Slider(volume.toFloat(), "Volume", SolidColor(p.blue)) {
                    send("volume_set", "volume_level" to it)
                }
            }
        }
    }
}
