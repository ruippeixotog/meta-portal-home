package net.ruippeixotog.metaportalhome.core.assistant.tools

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.ruippeixotog.metaportalhome.core.AuthException
import net.ruippeixotog.metaportalhome.core.assistant.geminiSchema
import net.ruippeixotog.metaportalhome.core.emptyObject
import net.ruippeixotog.metaportalhome.core.flag
import net.ruippeixotog.metaportalhome.core.obj
import net.ruippeixotog.metaportalhome.core.objects
import net.ruippeixotog.metaportalhome.core.parseObject
import net.ruippeixotog.metaportalhome.core.sources.HomeSource
import net.ruippeixotog.metaportalhome.core.str
import net.ruippeixotog.metaportalhome.core.toBody
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * What the assistant can do in the house. Home Assistant's Model Context Protocol server gives the
 * list, and limits it to the devices exposed to voice assistants. Without that server, the
 * assistant gets the devices on the dashboard. Vacuums are left to [vacuumTool].
 */
class HomeTools(
    http: OkHttpClient,
    url: String,
    private val home: HomeSource,
    private val access: suspend () -> String,
) {
    private val http = http.newBuilder().callTimeout(20, TimeUnit.SECONDS).build()
    private val endpoint = "${url.trimEnd('/')}/api/mcp/assist"
    @Volatile private var domains = emptyMap<String, String>()

    /** Home Assistant's own tools as last read. */
    @Volatile private var last: List<Tool>? = null

    /** Whether [load] last found Home Assistant's own tools. */
    @Volatile
    var full = false
        private set

    /** Reads the tools again. While Home Assistant can't be reached, they stay as last read. */
    suspend fun load(): List<Tool> {
        val listed =
            try {
                request("tools/list")?.objects("tools")
            } catch (_: IOException) {
                last?.let {
                    return it
                }
            } catch (_: AuthException) {
                null
            }
        full = listed != null
        if (listed == null) {
            last = null
            return dashboardTools(home)
        }
        listed
            .mapNotNull { it.str("name") }
            .firstOrNull { HomeRisk.actionOf(it) == LIVE_CONTEXT }
            ?.let { runCatching { domains = domainsIn(text(request("tools/call", call(it)))) } }
        return listed
            .mapNotNull(::toolOf)
            .filterNot { HomeRisk.actionOf(it.name).startsWith(VACUUM) }
            .also { last = it }
    }

    private fun toolOf(t: JsonObject): Tool? {
        val name = t.str("name") ?: return null
        val reads = t.obj("annotations")?.flag("readOnlyHint") == true
        return Tool(
            name,
            t.str("description") ?: name,
            t.obj("inputSchema")?.let(::geminiSchema),
        ) { args, ask ->
            if (
                !reads &&
                    HomeRisk.asks(name, args, domains) &&
                    !ask.allowed(HomeRisk.of(name, args, domains, t.str("title")))
            )
                return@Tool refused()
            val (result, undo) =
                try {
                    undoable(home) { request("tools/call", call(name, args)) }
                } catch (_: IOException) {
                    return@Tool failure("Home Assistant can't be reached")
                } catch (_: AuthException) {
                    return@Tool failure("Home Assistant needs signing in, in the settings")
                }
            if (result?.flag("isError") == true) failure(text(result), undo)
            else success(text(result), undo)
        }
    }

    private fun call(name: String, args: JsonObject = emptyObject) = buildJsonObject {
        put("name", name)
        put("arguments", args)
    }

    private fun text(result: JsonObject?) =
        result?.objects("content").orEmpty().mapNotNull { it.str("text") }.joinToString("\n")

    /** Null when this Home Assistant has no such server, or keeps it from this user. */
    private suspend fun request(method: String, params: JsonObject? = null): JsonObject? {
        val token = access()
        val body = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", 1)
            put("method", method)
            params?.let { put("params", it) }
        }
        val request =
            Request.Builder()
                .url(endpoint)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
                .post(body.toBody())
                .build()
        return withContext(Dispatchers.IO) {
            http.newCall(request).execute().use { response ->
                if (response.code in setOf(401, 403, 404, 405)) return@use null
                if (!response.isSuccessful)
                    throw IOException("Home Assistant returned ${response.code}")
                val answer = runCatching {
                    parseObject(response.body!!.string())
                }
                    .getOrElse { throw IOException("Unexpected answer") }
                answer.obj("error")?.let { throw IOException(it.str("message")) }
                answer.obj("result") ?: emptyObject
            }
        }
    }

    companion object {
        private const val LIVE_CONTEXT = "GetLiveContext"
        /** How the names of the tools for vacuums start. */
        private const val VACUUM = "HassVacuum"

        /**
         * Each device's kind by its lower-case name, from the text of Home Assistant's live
         * context.
         */
        fun domainsIn(context: String): Map<String, String> {
            val text = runCatching { parseObject(context).str("result") }.getOrNull() ?: context
            return Regex("""names:\s*(.+)\n\s*domain:\s*'?(\w+)""")
                .findAll(text)
                .flatMap { m ->
                    val names = m.groupValues[1].trim().trim('\'', '"')
                    (names.split(',') + names).map { it.trim().lowercase() to m.groupValues[2] }
                }
                .toMap()
        }
    }
}
