package net.ruippeixotog.metaportalhome.core.assistant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import net.ruippeixotog.metaportalhome.core.ConfigParser
import net.ruippeixotog.metaportalhome.core.assistant.tools.vacuumTool
import net.ruippeixotog.metaportalhome.core.obj
import net.ruippeixotog.metaportalhome.core.parseObject
import net.ruippeixotog.metaportalhome.core.sources.DemoHome
import net.ruippeixotog.metaportalhome.core.sources.Entity
import net.ruippeixotog.metaportalhome.core.sources.HomeSource
import net.ruippeixotog.metaportalhome.core.sources.Room
import net.ruippeixotog.metaportalhome.core.sources.Vacuum
import net.ruippeixotog.metaportalhome.core.str

class VacuumToolTest {
    /** A home with only [vacuums], which notes what it is asked to do. */
    private class Home(var vacuums: List<Vacuum>) :
        HomeSource by DemoHome(ConfigParser.parse("pages: [{title: Home, widgets: []}]")) {
        val calls = mutableListOf<String>()

        override suspend fun vacuums() = vacuums

        override suspend fun call(
            domain: String,
            service: String,
            entity: String,
            data: Map<String, JsonElement>,
        ) {
            calls += "$service $entity ${JsonObject(data)}"
        }
    }

    private val rooms =
        listOf(Room("bed", "Bedroom", setOf("1")), Room("bath", "Bathroom", setOf("2")))

    private fun robot(
        state: String = "docked",
        rooms: List<Room> = this.rooms,
        id: String = "robot",
    ) = Vacuum(Entity("vacuum.$id", state), rooms, Entity("switch.twice", "off"))

    /** What the tool answers to [args], and what it did. */
    private fun ask(args: String, vararg vacuums: Vacuum): Pair<String, List<String>> =
        runBlocking {
            val home = Home(vacuums.toList())
            val tool = assertNotNull(vacuumTool(home))
            val answer =
                tool.run(parseObject(args)) { error("Needs no approval") }.answer.jsonObject
            (answer.str("result") ?: "Error: ${answer.str("error")}") to home.calls
        }

    @Test
    fun `cleans everywhere or only some rooms`() {
        assertEquals(
            "Cleaning everywhere, once" to listOf("start vacuum.robot {}"),
            ask("""{"action":"start"}""", robot()),
        )
        assertEquals(
            "Cleaning Bedroom, Bathroom, twice" to
                listOf(
                    "turn_on switch.twice {}",
                    """clean_area vacuum.robot {"cleaning_area_id":["bed","bath"]}""",
                ),
            ask("""{"action":"start","rooms":["bedroom","Bathroom"],"passes":2}""", robot()),
        )
    }

    @Test
    fun `an unknown room starts nothing`() {
        val (answer, calls) = ask("""{"action":"start","rooms":["Bedroom","Attic"]}""", robot())
        assertEquals("Error: It doesn't have all of those rooms, only: Bedroom, Bathroom", answer)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `a cleaning is paused, resumed and ended`() {
        val busy = robot("cleaning")
        assertEquals(listOf("pause vacuum.robot {}"), ask("""{"action":"pause"}""", busy).second)
        assertEquals(listOf("stop vacuum.robot {}"), ask("""{"action":"stop"}""", busy).second)
        assertEquals(
            listOf("return_to_base vacuum.robot {}"),
            ask("""{"action":"dock"}""", busy).second,
        )
        assertEquals(emptyList(), ask("""{"action":"start"}""", busy).second)
        assertEquals(
            "Nothing to do, as it is already at its charger" to emptyList(),
            ask("""{"action":"dock"}""", robot()),
        )
        assertEquals(emptyList(), ask("""{"action":"resume"}""", robot()).second)
        assertEquals(
            listOf("start vacuum.robot {}"),
            ask("""{"action":"resume"}""", robot("paused")).second,
        )
    }

    @Test
    fun `the rooms tell which of several vacuums to use`() {
        val upstairs = robot("idle", id = "upstairs")
        val downstairs = robot(rooms = listOf(Room("hall", "Hall", setOf("1"))), id = "downstairs")
        assertEquals(
            listOf("""clean_area vacuum.downstairs {"cleaning_area_id":["hall"]}"""),
            ask("""{"action":"start","rooms":["Hall"]}""", upstairs, downstairs).second,
        )
        assertEquals(
            "Error: Ask which vacuum: Upstairs, Downstairs" to emptyList(),
            ask("""{"action":"start"}""", upstairs, downstairs),
        )
        assertEquals(
            listOf("return_to_base vacuum.upstairs {}"),
            ask("""{"action":"dock","vacuum":"upstairs"}""", upstairs, downstairs).second,
        )
    }

    @Test
    fun `offers only what the vacuums have`() = runBlocking {
        suspend fun offered(vararg vacuums: Vacuum) =
            vacuumTool(Home(vacuums.toList()))?.parameters?.obj("properties")?.keys
        assertEquals(setOf("action", "rooms", "passes"), offered(robot()))
        assertEquals(setOf("action"), offered(Vacuum(Entity("vacuum.robot", "docked"))))
        assertNull(offered(robot().copy(exposed = false)))
        assertNull(offered())
    }
}
