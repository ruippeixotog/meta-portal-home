package net.ruippeixotog.metaportalhome.ui.widgets

import android.graphics.BitmapFactory
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.ruippeixotog.metaportalhome.core.*
import net.ruippeixotog.metaportalhome.ui.*

@Composable
internal fun rememberPicture(source: String, path: String?): ImageBitmap? {
    val home = home(source)
    return produceState<ImageBitmap?>(null, home, path) {
            value = path?.let {
                withContext(Dispatchers.IO) {
                    runCatching {
                        home.image(it)?.let { bytes ->
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                        }
                    }
                        .getOrNull()
                }
            }
        }
        .value
}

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
                if (art != null)
                    Picture(art, Modifier.size(it).clip(RoundedCornerShape(it * 0.22f)))
                else Badge(icon("tv", Icons.Rounded.Tv), name, active, p.blue, it)
            },
            control = {
                val size = minOf(it, 56.dp)
                if (active)
                    Badge(
                        if (e?.state == "playing") Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        "Play or pause",
                        false,
                        p.blue,
                        size,
                    ) {
                        engine.call(w.source, w.entity, "media_play_pause")
                    }
                else
                    Badge(Icons.Rounded.PowerSettingsNew, "Turn on $name", false, p.blue, size) {
                        engine.call(w.source, w.entity, "turn_on")
                    }
            },
        ) {
            TileWords(
                if (active) title ?: name else name,
                if (active) e.attributes.str("media_artist") ?: if (title != null) name else "On"
                else "Off",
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
    val features = e.attributes.num("supported_features")?.toLong() ?: 0
    fun can(bit: Int) = features and bit.toLong() != 0L
    Column(Modifier.width(620.dp)) {
        Heading(d.name, if (e.isOn) hvacName(e.state) else "Off") {
            if (can(128) || can(256))
                Toggle(e.isOn, "Switch ${d.name}") { send(if (it) "turn_on" else "turn_off") }
        }
        if (e.isOn) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 26.dp),
                Arrangement.spacedBy(22.dp),
                Alignment.CenterVertically,
            ) {
                if (art != null) Picture(art, Modifier.size(150.dp).clip(RoundedCornerShape(22.dp)))
                Column(Modifier.weight(1f)) {
                    Words(
                        e.attributes.str("media_title")
                            ?: e.attributes.str("app_name")
                            ?: "Nothing playing",
                        type(26.sp, 600),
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
                if (can(16))
                    Badge(Icons.Rounded.SkipPrevious, "Previous", false, p.blue, 68.dp) {
                        send("media_previous_track")
                    }
                Badge(
                    if (e.state == "playing") Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    "Play or pause",
                    true,
                    p.blue,
                    84.dp,
                ) {
                    send("media_play_pause")
                }
                if (can(32))
                    Badge(Icons.Rounded.SkipNext, "Next", false, p.blue, 68.dp) {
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
