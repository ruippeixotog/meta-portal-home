package net.ruippeixotog.metaportalhome.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import net.ruippeixotog.metaportalhome.core.sources.Entity

class GuardTest {
    private var saved = Protection()
    private var time = 1_000_000_000L
    private val people = MutableStateFlow<Map<String, Entity>>(emptyMap())

    private fun guard(minute: Long = 1) = Guard(saved, { time }, minute) { saved = it }

    private fun set(vararg states: Pair<String, String>) {
        people.value = states.associate { (id, state) -> id to Entity(id, state) }
    }

    private fun watching(guard: Guard, test: suspend CoroutineScope.() -> Unit) = runBlocking {
        val job = launch { guard.watch(people) }
        withTimeout(10_000) { test() }
        job.cancel()
    }

    @Test
    fun `the house is empty only when everybody is known to be away`() {
        fun of(vararg states: String?) =
            Presence.together(states.map { s -> Presence.of(s?.let { Entity("person.a", it) }) })
        assertEquals(Presence.HOME, of("not_home", "home", "unknown"))
        assertEquals(Presence.AWAY, of("not_home", "Work"))
        assertEquals(Presence.UNKNOWN, of("not_home", "unknown"))
        assertEquals(Presence.UNKNOWN, of("not_home", "unavailable"))
        assertEquals(Presence.UNKNOWN, of("not_home", null))
        assertEquals(Presence.UNKNOWN, of())
    }

    @Test
    fun `locks when the last person leaves, and stays so while presence is unknown`() {
        saved = Protection(people = setOf("person.a", "person.b"), delay = 1)
        val guard = guard()
        watching(guard) {
            set("person.a" to "home", "person.b" to "not_home", "person.c" to "home")
            delay(50)
            assertFalse(guard.protection.value.away)
            set("person.a" to "not_home", "person.b" to "not_home", "person.c" to "home")
            guard.protection.first { it.away }
            set("person.a" to "unavailable", "person.b" to "not_home")
            delay(50)
            assertTrue(guard.protection.value.away)
        }
        assertTrue(guard().protection.value.away)
        watching(guard) {
            set("person.a" to "not_home", "person.b" to "home")
            guard.protection.first { !it.away }
        }
    }

    @Test
    fun `a short absence does not lock`() {
        saved = Protection(people = setOf("person.a"), delay = 1)
        val guard = guard(minute = 400)
        watching(guard) {
            set("person.a" to "not_home")
            delay(100)
            set("person.a" to "home")
            delay(500)
            assertFalse(guard.protection.value.away)
        }
    }

    @Test
    fun `leaving ends what was opened, and coming home clears the wrong PINs`() {
        saved = Protection(people = setOf("person.a"), delay = 1, failures = 7, pausedUntil = time)
        val guard = guard()
        guard.turn(true)
        assertTrue(guard.opened.value)
        watching(guard) {
            set("person.a" to "not_home")
            guard.protection.first { it.away }
            assertFalse(guard.opened.value)
            guard.open()
            set("person.a" to "home")
            guard.protection.first { it.failures == 0 }
            guard.opened.first { !it }
        }
    }

    @Test
    fun `wrong PINs lead to longer pauses that survive a restart`() = runBlocking {
        guard().setPin("2468")
        assertFalse("2468" in saved.toString())
        repeat(4) {
            assertFalse(guard().check("1111"))
            assertEquals(0, guard().pause())
        }
        val pauses =
            List(8) {
                assertFalse(guard().check("1111"))
                guard().pause().also {
                    assertFalse(guard().check("2468"))
                    time += it
                }
            }
        assertEquals(listOf(30L, 60, 120, 240, 480, 900, 900, 900), pauses.map { it / 1000 })
        assertTrue(guard().check("2468"))
        assertEquals(0, saved.failures)
    }

    @Test
    fun `setting the clock back starts the pause again`() = runBlocking {
        guard().setPin("2468")
        repeat(5) { guard().check("1111") }
        time -= 86_400_000
        assertEquals(30_000, guard().pause())
        time += 30_000
        assertTrue(guard().check("2468"))
    }
}
