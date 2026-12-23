package net.ruippeixotog.metaportalhome.core

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Home Assistant asks for something the app has no form for. */
class NoNativeLogin : Exception()

/** What Home Assistant asks for next: a username and password, or a two-factor code. */
data class LoginStep(val fields: List<String>, val error: String? = null)

/** Signs in to Home Assistant with its login flow, the one its own sign-in page uses. */
class HomeAssistantLogin(private val http: OkHttpClient, url: String) {
    private val base = url.trimEnd('/')
    private val service = OAuthService.homeAssistant(url)

    /**
     * Asks [answer] for each step's values until Home Assistant is satisfied. Throws
     * [NoNativeLogin] if the app can't show a step.
     */
    suspend fun run(answer: suspend (LoginStep) -> Map<String, String>): Token {
        val provider =
            send("providers", null)
                .arr("providers")
                .map { it.jsonObject }
                .firstOrNull { it.str("type") == "homeassistant" } ?: throw NoNativeLogin()
        val start = buildJsonObject {
            put("client_id", service.clientId)
            put("redirect_uri", "${OAuthService.ORIGIN}/callback")
            put(
                "handler",
                JsonArray(listOf(JsonPrimitive("homeassistant"), provider["id"] ?: JsonNull)),
            )
        }
        var reply = send("login_flow", start)
        while (reply.str("type") == "form") {
            val flow = reply.str("flow_id")!!
            val given = answer(step(reply))
            reply =
                send(
                    "login_flow/$flow",
                    buildJsonObject {
                        put("client_id", service.clientId)
                        given.forEach { (k, v) -> put(k, v) }
                    },
                )
        }
        if (reply.str("type") != "create_entry")
            throw AuthException(
                if (reply.str("reason") == "too_many_retry") "Too many wrong codes. Try again"
                else "Home Assistant ended the sign-in",
            )
        val form =
            FormBody.Builder()
                .add("grant_type", "authorization_code")
                .add("code", reply.str("result")!!)
                .add("client_id", service.clientId)
        return requestToken(http, service, form.build(), null)
    }

    private fun step(reply: JsonObject): LoginStep {
        val fields = reply.arr("data_schema").map { it.jsonObject }
        if (
            fields.isEmpty() ||
                fields.any { it.str("type") != "string" || it.str("name") !in KNOWN }
        )
            throw NoNativeLogin()
        return LoginStep(
            fields.map { it.str("name")!! },
            when (reply.obj("errors")?.str("base")) {
                null -> null
                "invalid_auth" -> "Wrong username or password"
                "invalid_code" -> "Wrong code"
                else -> "That didn’t work"
            },
        )
    }

    private suspend fun send(path: String, body: JsonObject?): JsonObject =
        withContext(Dispatchers.IO) {
            val request = Request.Builder().url("$base/auth/$path")
            if (body != null)
                request.post(body.toString().toRequestBody("application/json".toMediaType()))
            http.newCall(request.build()).execute().use {
                when {
                    it.code == 404 && path.startsWith("login_flow/") ->
                        throw AuthException("The sign-in ran out. Try again")
                    it.code == 403 -> throw AuthException("Home Assistant refused this device")
                    !it.isSuccessful -> throw IOException("Home Assistant returned ${it.code}")
                }
                json.parseToJsonElement(it.body!!.string()).jsonObject
            }
        }

    private companion object {
        val KNOWN = setOf("username", "password", "code")
    }
}
