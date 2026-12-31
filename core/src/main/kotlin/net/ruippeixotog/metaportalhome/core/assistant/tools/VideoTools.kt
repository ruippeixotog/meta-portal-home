package net.ruippeixotog.metaportalhome.core.assistant.tools

import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import net.ruippeixotog.metaportalhome.core.num
import net.ruippeixotog.metaportalhome.core.sources.VideoProblem
import net.ruippeixotog.metaportalhome.core.sources.VideoScreen
import net.ruippeixotog.metaportalhome.core.sources.Videos
import net.ruippeixotog.metaportalhome.core.sources.named
import net.ruippeixotog.metaportalhome.core.str

/** Plays YouTube videos on the screens of [videos], or none when it has no screens. */
suspend fun videoTools(videos: Videos): List<Tool> {
    if (videos.screens.isEmpty()) return emptyList()
    val names = videos.states.first().values.joinToString { it.name }
    val screen =
        field(
            "string",
            "The screen, only if the person named one. Otherwise leave it out and don't ask. Screens: $names",
        )
    return listOf(
        Tool(
            "play_video",
            "Finds a video on YouTube and plays it on a screen at home.",
            parameters(
                "query" to
                    field("string", "What to look for, such as a title or topic, and a channel"),
                "screen" to screen,
                required = listOf("query"),
            ),
            "Looking on YouTube…",
        ) { args, _ ->
            val query =
                args.str("query")?.takeIf { it.isNotBlank() }
                    ?: return@Tool failure("query is needed")
            trying {
                val on = videos.wanted(args) ?: videos.screen
                val found =
                    videos.search(query).firstOrNull() ?: return@trying failure("Nothing was found")
                val name = videos.play(found, on).state.first().name
                ToolResult(
                    buildJsonObject {
                        put("playing", found.title)
                        put("by", found.by)
                        put("screen", name)
                    },
                    Card.Watching(found, name, videos),
                )
            }
        },
        Tool(
            "control_video",
            "Controls the YouTube video on a screen at home.",
            parameters(
                "action" to
                    field(
                        "string",
                        "What to do. stop ends the video, skip moves from where it is, and seek moves to a time from its start",
                        listOf("pause", "resume", "stop", "skip", "seek", "set_volume"),
                    ),
                "seconds" to
                    field("number", "How far, for skip and seek. For skip, negative goes back"),
                "volume" to field("number", "The volume in percent, for set_volume"),
                "screen" to screen,
                required = listOf("action"),
            ),
        ) { args, _ ->
            trying {
                val on =
                    videos.wanted(args)
                        ?: videos.active(videos.states.first())
                        ?: return@trying failure(Videos.NO_SCREEN)
                val action = args.str("action")
                val state = on.state.first()
                if (action != "set_volume" && state.now == null)
                    return@trying failure("${state.name} isn't showing a YouTube video")
                when (action) {
                    "pause" -> on.pause()
                    "resume" -> on.resume()
                    "stop" -> on.stop()
                    "skip",
                    "seek" -> {
                        val seconds =
                            args.num("seconds") ?: return@trying failure("seconds is missing")
                        val position =
                            state.now?.position
                                ?: return@trying failure("This video can't be skipped through")
                        val from = if (action == "skip") position.now(state.now.playing) else 0
                        on.seek(position.movedTo(from + (seconds * 1000).toLong()).time)
                    }
                    "set_volume" ->
                        on.setVolume(
                            args.num("volume")?.toInt()
                                ?: return@trying failure("volume is missing"),
                        )
                    else -> return@trying failure("There is no such action")
                }
                success("done")
            }
        },
        Tool(
            "get_video",
            "The YouTube videos showing on the screens at home, how far they are, and the volume of each screen.",
        ) { _, _ ->
            ToolResult(
                buildJsonArray {
                    videos.states.first().values.forEach {
                        addJsonObject {
                            put("screen", it.name)
                            put("available", it.reachable)
                            put("title", it.now?.title)
                            put("by", it.now?.by)
                            put("playing", it.now?.playing == true)
                            it.now?.position?.let { at ->
                                put("at_seconds", at.now(it.now.playing) / 1000)
                                put("length_seconds", at.length / 1000)
                            }
                            put("volume_percent", it.volume)
                        }
                    }
                },
            )
        },
    )
}

/** The screen that the person named, or null when they named none. */
private suspend fun Videos.wanted(args: JsonObject): VideoScreen? {
    val name = args.str("screen") ?: return null
    val states = states.first()
    return states.entries.toList().named(name) { it.value.name }?.key
        ?: throw VideoProblem(
            "There is no screen called $name, only: ${states.values.joinToString { it.name }}",
        )
}

private suspend fun trying(run: suspend () -> ToolResult): ToolResult =
    try {
        run()
    } catch (e: VideoProblem) {
        failure(e.message.orEmpty())
    }
