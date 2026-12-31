package net.ruippeixotog.metaportalhome.core.assistant.tools

import java.io.IOException
import net.ruippeixotog.metaportalhome.core.num
import net.ruippeixotog.metaportalhome.core.sources.HomeSource
import net.ruippeixotog.metaportalhome.core.sources.Room
import net.ruippeixotog.metaportalhome.core.sources.Vacuum
import net.ruippeixotog.metaportalhome.core.sources.clean
import net.ruippeixotog.metaportalhome.core.sources.named
import net.ruippeixotog.metaportalhome.core.str
import net.ruippeixotog.metaportalhome.core.strings

/**
 * Controls the vacuums that Home Assistant exposes to voice assistants, or null when there are
 * none. It offers only the rooms and the passes that they have.
 */
suspend fun vacuumTool(home: HomeSource): Tool? {
    val vacuums = home.exposedVacuums()
    if (vacuums.isEmpty()) return null
    val names = vacuums.map { it.entity.name }
    val rooms = vacuums.flatMap { it.rooms }.map { it.name }.distinct()
    val fields =
        listOfNotNull(
            "action" to
                field(
                    "string",
                    "What to do. dock sends it back to its charger",
                    listOf("start", "pause", "resume", "stop", "dock"),
                ),
            ("vacuum" to field("string", "Which vacuum", names)).takeIf { names.size > 1 },
            ("rooms" to
                    listField(
                        "The rooms to clean, for start. Leave it out to clean everywhere",
                        field("string", "A room", rooms),
                    ))
                .takeIf { rooms.isNotEmpty() },
            ("passes" to
                    field(
                        "integer",
                        "How many times to go over the floor, 1 or 2, for start. Leave it out unless they say",
                    ))
                .takeIf { vacuums.any { it.twice != null } },
        )
    val limits =
        if (rooms.isEmpty())
            " It can only clean everywhere, until its rooms are linked to areas in its settings in Home Assistant."
        else ""
    return Tool(
        "control_vacuum",
        "Controls the robot vacuum at home: ${names.joinToString()}.$limits",
        parameters(*fields.toTypedArray(), required = listOf("action")),
        "Asking the vacuum…",
    ) { args, _ ->
        try {
            val present = home.exposedVacuums()
            val wanted = args.strings("rooms")
            val vacuum =
                args.str("vacuum")?.let { name -> present.named(name) { it.entity.name } }
                    ?: present.filter { it.roomsNamed(wanted) != null }.singleOrNull()
                    ?: present.singleOrNull()
                    ?: return@Tool failure("Ask which vacuum: ${names.joinToString()}")
            val id = vacuum.entity.id
            val action = args.str("action")
            if (vacuum.entity.state == "docked" && action in setOf("pause", "stop", "dock"))
                return@Tool success("Nothing to do, as it is already at its charger")
            when (action) {
                "start" -> start(home, vacuum, wanted, args.num("passes")?.toInt())
                "resume" -> {
                    if (vacuum.entity.state != "paused")
                        return@Tool failure("There is no cleaning to resume")
                    home.clean(vacuum)
                    success("Cleaning again")
                }
                "pause",
                "stop" -> {
                    home.call("vacuum", action, id)
                    success("done")
                }
                "dock" -> {
                    home.call("vacuum", "return_to_base", id)
                    success("On its way to the charger")
                }
                else -> failure("There is no such action")
            }
        } catch (error: IOException) {
            failure(error.message ?: "Home Assistant can't be reached")
        }
    }
}

private suspend fun HomeSource.exposedVacuums() = vacuums().filter { it.exposed }

/** The rooms called [names], or null when it doesn't have them all. */
private fun Vacuum.roomsNamed(names: List<String>): List<Room>? =
    names.map { name -> rooms.named(name) { it.name } ?: return null }.distinct()

private suspend fun start(
    home: HomeSource,
    vacuum: Vacuum,
    wanted: List<String>,
    passes: Int?,
): ToolResult {
    val rooms =
        vacuum.roomsNamed(wanted)
            ?: return failure(
                "It doesn't have all of those rooms, only: ${vacuum.rooms.joinToString { it.name }}",
            )
    if (passes != null && passes !in 1..2) return failure("It can go over the floor once or twice")
    if (passes == 2 && vacuum.twice == null) return failure("It can't clean twice")
    if (vacuum.entity.state == "cleaning")
        return failure("It is already cleaning. To clean something else, stop it first")
    val twice = passes?.let { it == 2 }
    home.clean(vacuum, rooms, twice)
    if (rooms.isEmpty() && vacuum.entity.state == "paused")
        return success("Went on with the cleaning that was paused")
    val where = if (rooms.isEmpty()) "everywhere" else rooms.joinToString { it.name }
    val times = if (twice ?: (vacuum.twice?.isOn == true)) "twice" else "once"
    return success("Cleaning $where, $times")
}
