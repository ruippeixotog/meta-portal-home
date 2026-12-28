package net.ruippeixotog.metaportalhome.core.sight

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LensTest {
    private fun metres(vararg people: Sighting.Person) =
        Lens(99.5).nearest(Sighting(0, people.toList()))

    @Test
    fun `measures the nearest person`() {
        val far = Sighting.Person(0.15, 0.065)
        val near = Sighting.Person(0.23, 0.147)
        assertEquals(4.20, metres(far)!!, 0.01)
        assertEquals(1.85, metres(far, near)!!, 0.01)
        assertNull(metres())
    }

    @Test
    fun `measures somebody whose head is out of the picture`() {
        assertEquals(0.90, metres(Sighting.Person(0.5, null))!!, 0.01)
        assertEquals(3.20, metres(Sighting.Person(0.15, null))!!, 0.01)
    }
}
