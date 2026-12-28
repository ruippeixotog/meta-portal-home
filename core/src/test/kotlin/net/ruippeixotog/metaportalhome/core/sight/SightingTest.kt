package net.ruippeixotog.metaportalhome.core.sight

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SightingTest {
    private fun record(bodies: String, heads: String = "", component: String = "FRAME_INFO_NAME") =
        """{"component":"$component","epoch":1798467491041,"custom":{"bounding_boxes":{$bodies},"head_boxes":{$heads}}}"""

    private fun box(id: Int, width: Double, height: Double) =
        """"$id":{"left":0.0,"top":0.0,"right":$width,"bottom":$height}"""

    @Test
    fun `reads the people in a record`() {
        val bodies = box(3, 0.5, 0.75) + "," + box(4, 0.2, 0.6)
        val sighting = assertNotNull(Sighting.parse(record(bodies, box(4, 0.05, 0.1))))
        assertEquals(1798467491041, sighting.at)
        assertEquals(listOf(0.5, 0.2), sighting.people.map { it.body })
        assertEquals(listOf(null, 0.1), sighting.people.map { it.head })
        assertEquals(emptyList(), assertNotNull(Sighting.parse(record(""))).people)
    }

    @Test
    fun `skips other lines of the log`() {
        assertNull(Sighting.parse("--------- beginning of main"))
        assertNull(Sighting.parse(record("", component = "POSE")))
        assertNull(Sighting.parse("""{"component":"FRAME_INFO_NAME"}"""))
        assertNull(Sighting.parse(record("").dropLast(5)))
    }
}
