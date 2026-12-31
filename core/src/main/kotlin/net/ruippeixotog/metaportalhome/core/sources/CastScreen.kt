package net.ruippeixotog.metaportalhome.core.sources

import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.ruippeixotog.metaportalhome.core.num
import net.ruippeixotog.metaportalhome.core.str

/**
 * A Google Cast device, by its entity [id] in the Google Cast integration of Home Assistant. It
 * plays videos in its own YouTube app. [home] has to follow the entity.
 */
class CastScreen(
    private val home: HomeSource,
    override val id: String,
    private val scale: VolumeScale = VolumeScale(),
) : VideoScreen {
    override val state = home.states.map { stateOf(entity(it), scale) }.distinctUntilChanged()

    private fun entity(all: Map<String, Entity>) = all[id] ?: Entity(id, "unavailable")

    override suspend fun play(video: Video) =
        call(
            "play_media",
            "media_content_type" to JsonPrimitive("cast"),
            "media_content_id" to
                JsonPrimitive(
                    buildJsonObject {
                        put("app_name", "youtube")
                        put("media_id", video.id)
                    }
                        .toString(),
                ),
        )

    override suspend fun resume() = call("media_play")

    override suspend fun pause() = call("media_pause")

    override suspend fun stop() = call("media_stop")

    override suspend fun seek(time: Long) =
        call("media_seek", "seek_position" to JsonPrimitive(time / 1000.0))

    override suspend fun setVolume(percent: Int) =
        call("volume_set", "volume_level" to JsonPrimitive(scale.level(percent) / 100.0))

    override suspend fun image(art: String): ByteArray? = home.image(art)

    private suspend fun call(service: String, vararg data: Pair<String, JsonElement>) {
        val entity = entity(home.states.value)
        if (!entity.reachable) throw VideoProblem("${entity.name} is unavailable")
        try {
            home.call("media_player", service, id, data.toMap())
        } catch (e: IOException) {
            throw VideoProblem("${entity.name} can’t be controlled: ${e.message}")
        }
    }

    private companion object {
        fun position(o: JsonObject): Position? {
            val length = o.num("media_duration")?.takeIf { it > 0 } ?: return null
            return Position(
                ((o.num("media_position") ?: return null) * 1000).toLong(),
                (length * 1000).toLong(),
                parseInstant(o.str("media_position_updated_at") ?: return null).toEpochMilli(),
            )
        }

        fun stateOf(e: Entity, scale: VolumeScale): ScreenState {
            val shows = e.attributes.str("app_name") == "YouTube"
            return ScreenState(
                e.name,
                e.reachable,
                if (shows && e.state in setOf("playing", "buffering", "paused"))
                    Showing(
                        e.attributes.str("media_title") ?: "YouTube",
                        e.attributes.str("media_artist"),
                        e.state != "paused",
                        position(e.attributes),
                        e.attributes.str("entity_picture"),
                    )
                else null,
                e.attributes.num("volume_level")?.let { scale.percent((it * 100).roundToInt()) },
                scale,
            )
        }
    }
}
