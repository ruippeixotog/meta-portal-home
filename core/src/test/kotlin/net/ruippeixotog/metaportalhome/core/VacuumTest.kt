package net.ruippeixotog.metaportalhome.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import net.ruippeixotog.metaportalhome.core.sources.Entity
import net.ruippeixotog.metaportalhome.core.sources.Spot
import net.ruippeixotog.metaportalhome.core.sources.floorPlan

class VacuumTest {
    private fun map(attributes: String) = Entity("image.map", "now", parseObject(attributes))

    @Test
    fun `rooms are found where they are on the map`() {
        // An L, with its missing quarter at the top right.
        val plan =
            assertNotNull(
                map(
                        """{"width":200,"height":100,"regions":[{"room_id":"3","name":"Hall","point":[50,75],"outline":[[0,0],[100,0],[100,50],[200,50],[200,100],[0,100]]}]}""",
                    )
                    .floorPlan(),
            )
        assertEquals(2f, plan.ratio)
        val room = plan.outlines.single()
        assertEquals("3" to "Hall", room.segment to room.name)
        assertEquals(Spot(0.25f, 0.75f), room.label)
        val inside = listOf(Spot(0.1f, 0.1f), Spot(0.9f, 0.9f))
        val outside = listOf(Spot(0.9f, 0.1f), Spot(1.1f, 0.9f), Spot(-0.1f, 0.9f))
        assertEquals(inside, (inside + outside).filter { it in room })
    }

    @Test
    fun `a map that does not say where rooms are is only a picture`() {
        assertNull(map("""{}""").floorPlan())
        assertNull(map("""{"width":200,"height":100}""").floorPlan())
        assertNull(
            map(
                    """{"width":200,"height":100,"regions":[{"name":"Hall","outline":[[0,0],["a",0]]}]}""",
                )
                .floorPlan(),
        )
    }
}
