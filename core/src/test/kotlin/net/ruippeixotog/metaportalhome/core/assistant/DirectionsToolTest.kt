package net.ruippeixotog.metaportalhome.core.assistant

import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import net.ruippeixotog.metaportalhome.core.assistant.tools.Card
import net.ruippeixotog.metaportalhome.core.assistant.tools.directionsTool
import net.ruippeixotog.metaportalhome.core.num
import net.ruippeixotog.metaportalhome.core.obj
import net.ruippeixotog.metaportalhome.core.objects
import net.ruippeixotog.metaportalhome.core.sources.DemoDirections
import net.ruippeixotog.metaportalhome.core.sources.Directions
import net.ruippeixotog.metaportalhome.core.sources.DirectionsProblem
import net.ruippeixotog.metaportalhome.core.sources.DirectionsSource
import net.ruippeixotog.metaportalhome.core.sources.TripTime
import net.ruippeixotog.metaportalhome.core.str

class DirectionsToolTest {
    private var asked: Triple<String, String, TripTime?>? = null
    private val demo = DemoDirections(listOf("Work"))
    private val source =
        object : DirectionsSource by demo {
            override suspend fun directions(to: String, from: String, time: TripTime?): Directions {
                if (to == "Nowhere") throw DirectionsProblem("“Nowhere” wasn’t found")
                asked = Triple(from, to, time)
                return demo.directions(to, from, time)
            }
        }
    private val tool = directionsTool(source, ZoneId.of("Europe/London"))

    private fun ask(vararg args: Pair<String, String>) = runBlocking {
        tool.run(JsonObject(args.toMap().mapValues { JsonPrimitive(it.value) })) { false }
    }

    @Test
    fun `the way starts at home, now, unless told otherwise`() {
        assertContains(tool.parameters.toString(), "Work")
        val result = ask("to" to "Work")
        assertEquals(Triple("Home", "Work", null), asked)
        val best = result.answer.jsonObject.obj("journey")!!
        assertEquals(28.0, best.num("minutes"))
        assertEquals(3.1, best.num("fare_pounds"))
        assertEquals(
            listOf(null, "Central", "District", null),
            best.objects("steps").map { it.str("line") },
        )
    }

    @Test
    fun `the answer and the screen have the same journey`() {
        val lines =
            listOf(ask("to" to "Work"), ask("to" to "Work", "choice" to "2")).map { result ->
                val shown = assertIs<Card.Way>(result.card).journey
                val told = result.answer.jsonObject.obj("journey")!!
                assertEquals(shown.minutes.toDouble(), told.num("minutes"))
                shown.legs
                    .map { it.line?.name }
                    .also { assertEquals(it, told.objects("steps").map { leg -> leg.str("line") }) }
            }
        assertEquals(2, lines.distinct().size)
    }

    @Test
    fun `times are local`() {
        val time = TripTime(Instant.parse("2026-07-01T17:30:00Z"), arriving = true)
        ask("to" to "Home", "from" to "Work", "arrive_by" to "2026-07-01T18:30")
        assertEquals(Triple("Work", "Home", time), asked)
        ask("to" to "Work", "leave_at" to "2026-07-01T18:30")
        assertEquals(time.copy(arriving = false), asked?.third)
    }

    @Test
    fun `what goes wrong is explained`() {
        for (result in
            listOf(
                ask("to" to "Nowhere"),
                ask("to" to "Work", "arrive_by" to "six"),
                ask("to" to "Work", "choice" to "9"),
            )) {
            assertNull(result.card)
            assertContains(result.answer.jsonObject, "error")
        }
    }
}
