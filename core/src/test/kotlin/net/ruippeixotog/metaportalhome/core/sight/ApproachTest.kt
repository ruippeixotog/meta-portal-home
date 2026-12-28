package net.ruippeixotog.metaportalhome.core.sight

import kotlin.test.Test
import kotlin.test.assertEquals

class ApproachTest {
    private fun Approach.all(vararg distances: Double?) = distances.map { see(it, 1.5) }

    @Test
    fun `is near from the first sighting within reach`() {
        assertEquals(listOf(false, true, true), Approach().all(1.8, 1.4, 1.2))
        assertEquals(listOf(false, false, false), Approach().all(2.0, 1.8, 1.6))
    }

    @Test
    fun `stays near at the limit and through one missed sighting`() {
        assertEquals(
            listOf(true, true, true, true, true, false),
            Approach().all(1.4, 1.6, null, 1.7, null, null),
        )
    }

    @Test
    fun `follows a change of reach`() {
        val approach = Approach()
        assertEquals(false, approach.see(2.0, 1.0))
        assertEquals(true, approach.see(2.0, 2.5))
    }
}
