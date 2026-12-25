package net.ruippeixotog.metaportalhome.core.assistant

import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import net.ruippeixotog.metaportalhome.core.*
import net.ruippeixotog.metaportalhome.core.assistant.tools.*
import net.ruippeixotog.metaportalhome.core.sources.CalendarEvent

class AccountsTest {
    private val rui = Account("Rui", "r")
    private val ana = Account("Ana", "a")
    private val noDefault = Accounts(listOf(rui, ana))
    private val withDefault = Accounts(listOf(rui, ana), rui)

    private fun said(account: String?) = buildJsonObject { account?.let { put("account", it) } }

    private fun layout(assistant: String, vararg sources: String) =
        ConfigParser.parse(
            "assistant: $assistant\nsources:\n${sources.joinToString("") { "  $it\n" }}" +
                "pages:\n  - title: Home\n    widgets:\n      - {type: clock, at: [0, 0], size: [4, 2]}\n",
        )

    @Test
    fun `the default is only for requests that mention no account`() {
        for (accounts in listOf(noDefault, withDefault)) {
            assertSame(ana, accounts.one(said("Ana")))
            assertSame(ana, accounts.one(said("ana")))
            for (vague in listOf("unclear", "Bob", null)) {
                assertNull(accounts.one(said(vague)))
                assertNull(accounts.some(said(vague)))
            }
            assertEquals(listOf(rui, ana), accounts.some(said("everyone")))
        }
        assertSame(rui, withDefault.one(said("not_mentioned")))
        assertEquals(listOf(rui), withDefault.some(said("not_mentioned")))
        assertNull(noDefault.one(said("not_mentioned")))
        assertEquals(listOf(rui, ana), noDefault.some(said("not_mentioned")))
        assertContains(noDefault.ask().answer.toString(), "Rui or Ana")
    }

    @Test
    fun `a single account is never asked about`() {
        val alone = Accounts(listOf(Account(null, "x")))
        val parameters = parameters("a" to field("string", "A"), required = listOf("a"))
        assertEquals(parameters, alone.addTo(parameters))
        assertEquals("x", alone.one(said(null))?.source)
        assertEquals(1, alone.some(said(null))?.size)

        val added = noDefault.addTo(parameters)
        assertEquals(setOf("a", "account"), added.obj("properties")!!.keys)
        assertEquals("""["a","account"]""", added["required"].toString())
        assertEquals(
            """["Rui","Ana","not_mentioned","unclear"]""",
            added.obj("properties")!!.obj("account")!!["enum"].toString(),
        )
    }

    @Test
    fun `default accounts come from the layout`() {
        val r = "r: {type: spotify, name: Rui}"
        val a = "a: {type: spotify, name: Ana}"
        val c = "c: {type: google_calendar}"
        val config = layout("{default_accounts: {spotify: a}}", r, a, c)
        val spotify = Accounts.of(config, AccountType.SPOTIFY) { it }
        assertEquals(listOf("r", "a"), spotify.all.map { it.source })
        assertEquals("a", spotify.default?.source)
        assertNull(Accounts.of(config, AccountType.GOOGLE_CALENDAR) { it }.default)

        fun wrong(message: String, assistant: String, vararg sources: String) =
            assertContains(
                assertFailsWith<ConfigException> { layout(assistant, *sources) }.message!!,
                message,
            )
        wrong("no source called 'x'", "{default_accounts: {spotify: x}}", r)
        wrong("another type", "{default_accounts: {spotify: c}}", r, c)
        assertFailsWith<ConfigException> { layout("{default_accounts: {stocks: r}}", r) }
        wrong("sources.b.name", "{}", r, "b: {type: spotify}")
        wrong("called 'rui' too", "{}", r, "b: {type: spotify, name: rui}")
    }

    private fun event(id: String, hour: Int) =
        CalendarEvent(
            id,
            id,
            Instant.parse("2026-01-02T%02d:00:00Z".format(hour)),
            Instant.parse("2026-01-02T%02d:30:00Z".format(hour)),
            false,
            "Main",
            "main",
            0,
        )

    private fun read(
        accounts: Accounts<() -> List<CalendarEvent>?>,
        account: String? = null,
    ): JsonElement = runBlocking {
        val args =
            JsonObject(
                said(account) +
                    mapOf("from" to "2026-01-02", "to" to "2026-01-02").mapValues {
                        JsonPrimitive(it.value)
                    },
            )
        calendarTool(accounts, ZoneOffset.UTC).run(args) { fail("Needs no approval") }.answer
    }

    private fun JsonElement.events() =
        jsonObject.arr("events").map { it.jsonObject.str("title") to it.jsonObject.str("whose") }

    @Test
    fun `the calendar says whose each event is`() {
        val hers = listOf(event("Dinner", 19), event("Yoga", 8))
        val his = listOf(event("Dentist", 9), event("Dinner", 19), event("Dentist", 15))
        val both = Accounts(listOf(Account("Rui") { his }, Account("Ana") { hers }))
        assertEquals(
            listOf(
                "Yoga" to "Ana",
                "Dentist" to "Rui",
                "Dentist" to "Rui",
                "Dinner" to "Rui and Ana",
            ),
            read(both, "not_mentioned").events(),
        )
        assertEquals(listOf("Yoga" to "Ana", "Dinner" to "Ana"), read(both, "Ana").events())
        assertContains(read(both, "unclear").toString(), "Ask whose")
        val alone = read(Accounts(listOf(Account(null) { hers }))).jsonArray
        assertEquals(2, alone.size)
        assertNull(alone[0].jsonObject["whose"])
    }

    @Test
    fun `a calendar that can't be read is named`() {
        val some =
            Accounts(listOf(Account("Rui") { listOf(event("Gym", 9)) }, Account("Ana") { null }))
        val answer = read(some, "everyone").jsonObject
        assertEquals("Rui", answer.str("accounts_read"))
        assertEquals("Ana", answer.str("accounts_unavailable"))
        assertContains(read(some, "Ana").toString(), "isn't available")
    }
}
