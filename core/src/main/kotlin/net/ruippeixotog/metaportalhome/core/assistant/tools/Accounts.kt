package net.ruippeixotog.metaportalhome.core.assistant.tools

import kotlinx.serialization.json.*
import net.ruippeixotog.metaportalhome.core.AccountType
import net.ruippeixotog.metaportalhome.core.DashboardConfig
import net.ruippeixotog.metaportalhome.core.arr
import net.ruippeixotog.metaportalhome.core.obj
import net.ruippeixotog.metaportalhome.core.sources.named
import net.ruippeixotog.metaportalhome.core.str

/** Someone's account. It always has a [name] when there are several of its type. */
class Account<out S>(val name: String?, val source: S)

/**
 * The accounts of one type that a tool can use. With several, the assistant says in the tool's
 * `account` argument what the person said about whose to use, and [one] or [some] picks from that.
 * [default] is used only when they said nothing about it.
 */
class Accounts<out S>(val all: List<Account<S>>, val default: Account<S>? = null) {
    val several
        get() = all.size > 1

    /**
     * Adds the `account` argument to a tool's [parameters], if there are several accounts. With
     * [together], the tool can use all of them at once.
     */
    fun addTo(parameters: JsonObject, together: Boolean = false): JsonObject {
        if (!several) return parameters
        val account =
            field(
                "string",
                "Whose account to use. Give a name only if they said whose, or if they mean their own and have said who they are, now or earlier in this conversation. " +
                    "Use $UNCLEAR if they mean a particular account without saying whose, as in \"my\", and have not said who they are. " +
                    (if (together) "Use $EVERYONE if they mean all of them, as in \"our\". "
                    else "") +
                    "Use $NOT_MENTIONED if they said nothing about whose it is. Never guess a name, and never ask whose before using this tool, as it says when that is needed.",
                (all.mapNotNull { it.name } +
                        listOfNotNull(NOT_MENTIONED, UNCLEAR, EVERYONE.takeIf { together }))
                    .distinct(),
            )
        return JsonObject(
            parameters +
                mapOf(
                    "properties" to
                        JsonObject(parameters.obj("properties").orEmpty() + ("account" to account)),
                    "required" to JsonArray(parameters.arr("required") + JsonPrimitive("account")),
                ),
        )
    }

    /** The account to use, or null to [ask] whose. */
    fun one(args: JsonObject): Account<S>? =
        if (!several) all.firstOrNull() else named(args) ?: default.takeIf { unmentioned(args) }

    /** The accounts to use for a tool that can use several at once, or null to [ask] whose. */
    fun some(args: JsonObject): List<Account<S>>? =
        when {
            !several -> all
            named(args) != null -> listOfNotNull(named(args))
            args.str("account") == EVERYONE -> all
            unmentioned(args) -> default?.let(::listOf) ?: all
            else -> null
        }

    /** The account whose name was given. */
    fun named(args: JsonObject): Account<S>? =
        args.str("account")?.let { said ->
            all.filter { it.name != null }.named(said) { it.name!! }
        }

    fun unmentioned(args: JsonObject) = args.str("account") == NOT_MENTIONED

    /** Tells the assistant to ask whose account to use. */
    fun ask(): ToolResult {
        val names = all.mapNotNull { it.name }.joinToString(" or ")
        return ToolResult(
            buildJsonObject {
                put(
                    "ask",
                    "Nothing was done. Ask whose account they mean: $names. When they answer, use this tool again with that name as the account",
                )
            },
        )
    }

    companion object {
        private const val NOT_MENTIONED = "not_mentioned"
        private const val UNCLEAR = "unclear"
        private const val EVERYONE = "everyone"

        /** The accounts of a [type] in a layout, with the [source] of each key. */
        fun <S> of(
            config: DashboardConfig,
            type: AccountType,
            source: (String) -> S,
        ): Accounts<S> {
            val all = config.accounts(type).mapValues { (key, it) -> Account(it.name, source(key)) }
            return Accounts(all.values.toList(), all[config.assistant.defaultAccounts[type]])
        }
    }
}
