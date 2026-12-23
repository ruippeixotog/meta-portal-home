package net.ruippeixotog.metaportalhome.core

import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

val json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

@Serializable data class Token(val refresh: String, val access: String, val expiresAt: Long)

/** Keeps each source's token. The backend stores it encrypted. */
interface TokenStore {
    fun get(key: String): Token?

    fun put(key: String, token: Token?)
}

class AuthException(message: String) : Exception(message)

/** How to sign in to one service with the authorization code flow. */
data class OAuthService(
    val authorizeUrl: String,
    val tokenUrl: String,
    val clientId: String,
    val clientSecret: String? = null,
    val scope: String? = null,
    val extra: Map<String, String> = emptyMap(),
    val pkce: Boolean = true,
    /** Where to ask for a code to enter on another device, for services that offer it. */
    val deviceUrl: String? = null,
) {
    companion object {
        /**
         * Home Assistant identifies a client by its address, and needs the same one to refresh a
         * token.
         */
        const val PORT = 48125
        const val ORIGIN = "http://127.0.0.1:$PORT"

        fun homeAssistant(url: String) =
            OAuthService(
                authorizeUrl = "${url.trimEnd('/')}/auth/authorize",
                tokenUrl = "${url.trimEnd('/')}/auth/token",
                clientId = "$ORIGIN/",
                pkce = false,
            )

        fun google(clientId: String, clientSecret: String) =
            OAuthService(
                authorizeUrl = "https://accounts.google.com/o/oauth2/v2/auth",
                tokenUrl = "https://oauth2.googleapis.com/token",
                clientId = clientId,
                clientSecret = clientSecret,
                scope = "https://www.googleapis.com/auth/calendar.readonly",
                extra = mapOf("access_type" to "offline", "prompt" to "consent"),
                deviceUrl = "https://oauth2.googleapis.com/device/code",
            )
    }
}

private fun random(bytes: Int = 32): String =
    Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(ByteArray(bytes).also { SecureRandom().nextBytes(it) })

/**
 * Signs in through the device's browser. The service sends the browser back to a server listening
 * on the device's loopback address for the length of the sign-in.
 */
class OAuthLogin(
    private val http: OkHttpClient,
    private val service: OAuthService,
    private val port: Int = OAuthService.PORT,
) {
    private val state = random()
    private val verifier = random()
    private val redirect = "http://127.0.0.1:$port/callback"

    val url: String =
        service.authorizeUrl
            .toHttpUrl()
            .newBuilder()
            .apply {
                addQueryParameter("response_type", "code")
                addQueryParameter("client_id", service.clientId)
                addQueryParameter("redirect_uri", redirect)
                addQueryParameter("state", state)
                service.scope?.let { addQueryParameter("scope", it) }
                service.extra.forEach { (k, v) -> addQueryParameter(k, v) }
                if (service.pkce) {
                    val hash = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray())
                    addQueryParameter(
                        "code_challenge",
                        Base64.getUrlEncoder().withoutPadding().encodeToString(hash),
                    )
                    addQueryParameter("code_challenge_method", "S256")
                }
            }
            .build()
            .toString()

    /**
     * Listens, calls [open] with the sign-in address, and returns the token once the user has
     * finished.
     */
    suspend fun run(open: suspend (String) -> Unit): Token {
        val server =
            withContext(Dispatchers.IO) {
                ServerSocket(port, 5, InetAddress.getByName("127.0.0.1"))
            }
        val code = server.use {
            it.soTimeout = 500
            open(url)
            withContext(Dispatchers.IO) { awaitCode(it) }
        }
        val form =
            FormBody.Builder()
                .add("grant_type", "authorization_code")
                .add("code", code)
                .add("client_id", service.clientId)
                .add("redirect_uri", redirect)
        service.clientSecret?.let { form.add("client_secret", it) }
        if (service.pkce) form.add("code_verifier", verifier)
        return requestToken(http, service, form.build(), null)
    }

    private suspend fun awaitCode(server: ServerSocket): String {
        val deadline = System.currentTimeMillis() + 10 * 60_000
        while (System.currentTimeMillis() < deadline) {
            kotlin.coroutines.coroutineContext.let {
                if (it[kotlinx.coroutines.Job]?.isActive == false)
                    throw kotlinx.coroutines.CancellationException()
            }
            val socket =
                try {
                    server.accept()
                } catch (_: SocketTimeoutException) {
                    continue
                }
            val result = socket.use {
                it.soTimeout = 3000
                runCatching {
                    val target =
                        it.getInputStream()
                            .bufferedReader()
                            .readLine()
                            .orEmpty()
                            .split(' ')
                            .getOrElse(1) { "" }
                    val query =
                        target
                            .substringAfter('?', "")
                            .split('&')
                            .filter { p -> '=' in p }
                            .associate { p ->
                                p.substringBefore('=') to
                                    URLDecoder.decode(p.substringAfter('='), "UTF-8")
                            }
                    val mine = target.startsWith("/callback") && query["state"] == state
                    val code = query["code"]
                    val body =
                        if (mine && code != null) DONE_PAGE else if (mine) FAILED_PAGE else ""
                    val status = if (mine) "200 OK" else "404 Not Found"
                    val bytes = body.toByteArray()
                    it.getOutputStream().apply {
                        write(
                            "HTTP/1.1 $status\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                                .toByteArray(),
                        )
                        write(bytes)
                        flush()
                    }
                    if (mine) code ?: "" else null
                }
                    .getOrNull()
            }
            if (result == "") throw AuthException("Sign-in was refused")
            if (result != null) return result
        }
        throw AuthException("Sign-in took too long")
    }

    private companion object {
        fun page(title: String, text: String) =
            """<!doctype html><meta name=viewport content="width=device-width">
<style>body{margin:0;height:100vh;display:grid;place-content:center;justify-items:center;gap:14px;background:#101416;color:#f3f1ea;font:22px sans-serif}
h1{margin:0;font-size:44px;font-weight:600}p{margin:0 0 22px;color:#a8adab}a{background:#f3f1ea;color:#101416;padding:20px 40px;border-radius:40px;text-decoration:none;font-weight:600}</style>
<h1>$title</h1><p>$text</p><a href="metaportalhome://home">Back to the dashboard</a>"""

        val DONE_PAGE = page("You’re signed in", "You can go back now.")
        val FAILED_PAGE = page("Sign-in didn’t finish", "Go back and try again.")
    }
}

/** What the user types, and where, to sign in from another device. */
data class DeviceCode(val code: String, val url: String)

/** The client was registered for signing in with a browser on the device itself. */
class NotADeviceClient : Exception()

/** Signs in with a short code entered on a phone or computer. */
class DeviceLogin(private val http: OkHttpClient, private val service: OAuthService) {
    /**
     * Calls [show] with the code, and returns the token once the user has finished. Throws
     * [NotADeviceClient] if the client can't do this.
     */
    suspend fun run(show: (DeviceCode) -> Unit): Token {
        val (status, start) =
            post(
                service.deviceUrl!!,
                FormBody.Builder()
                    .add("client_id", service.clientId)
                    .add("scope", service.scope.orEmpty())
                    .build(),
            )
        if (status != 200)
            when (start.str("error") ?: start.str("error_code")) {
                "invalid_client",
                "unauthorized_client" -> throw NotADeviceClient()
                "invalid_scope" ->
                    throw AuthException(
                        "Google refused Calendar for this client. Use a Desktop app client",
                    )
                else -> throw IOException("Sign-in service returned $status")
            }
        show(
            DeviceCode(
                start.str("user_code")!!,
                start.str("verification_url") ?: start.str("verification_uri")!!,
            ),
        )
        var wait = ((start.num("interval") ?: 5.0) * 1000).toLong()
        val deadline =
            System.currentTimeMillis() + ((start.num("expires_in") ?: 1800.0) * 1000).toLong()
        val form =
            FormBody.Builder()
                .add("client_id", service.clientId)
                .add("client_secret", service.clientSecret.orEmpty())
                .add("device_code", start.str("device_code")!!)
                .add("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
                .build()
        while (System.currentTimeMillis() < deadline) {
            delay(wait)
            val (code, answer) =
                try {
                    post(service.tokenUrl, form)
                } catch (_: IOException) {
                    continue
                }
            if (code == 200) return token(answer, null)
            when (answer.str("error")) {
                "authorization_pending" -> Unit
                "slow_down" -> wait += 5_000
                "access_denied" -> throw AuthException("Sign-in was refused")
                "expired_token" -> break
                else -> if (code < 500) throw AuthException("Sign-in was not accepted ($code)")
            }
        }
        throw AuthException("The code ran out. Try again")
    }

    private suspend fun post(url: String, form: FormBody): Pair<Int, JsonObject> =
        withContext(Dispatchers.IO) {
            http.newCall(Request.Builder().url(url).post(form).build()).execute().use {
                it.code to
                    (runCatching { json.parseToJsonElement(it.body!!.string()).jsonObject }
                        .getOrNull() ?: JsonObject(emptyMap()))
            }
        }
}

private fun token(o: JsonObject, oldRefresh: String?) =
    Token(
        refresh =
            o.str("refresh_token")
                ?: oldRefresh
                ?: throw AuthException("No lasting sign-in was given"),
        access = o.str("access_token") ?: throw AuthException("No access was given"),
        expiresAt = System.currentTimeMillis() + ((o.num("expires_in") ?: 1800.0) * 1000).toLong(),
    )

internal suspend fun requestToken(
    http: OkHttpClient,
    service: OAuthService,
    form: FormBody,
    oldRefresh: String?,
): Token =
    withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url(service.tokenUrl).post(form).build()).execute().use {
            response ->
            val body = response.body?.string().orEmpty()
            if (response.code in setOf(400, 401, 403))
                throw AuthException("Sign-in was not accepted (${response.code})")
            if (!response.isSuccessful)
                throw IOException("Sign-in service returned ${response.code}")
            token(json.parseToJsonElement(body).jsonObject, oldRefresh)
        }
    }

/** Gives a valid access token for one source, refreshing it when needed. */
class Session(
    private val http: OkHttpClient,
    private val service: OAuthService,
    private val key: String,
    private val store: TokenStore,
) {
    private val lock = Mutex()

    val signedIn
        get() = store.get(key) != null

    /** Throws [AuthException] when the user has to sign in again. */
    suspend fun access(): String = lock.withLock {
        val token = store.get(key) ?: throw AuthException("Not signed in")
        if (token.expiresAt - 60_000 > System.currentTimeMillis()) return token.access
        val form =
            FormBody.Builder()
                .add("grant_type", "refresh_token")
                .add("refresh_token", token.refresh)
                .add("client_id", service.clientId)
        service.clientSecret?.let { form.add("client_secret", it) }
        try {
            requestToken(http, service, form.build(), token.refresh)
                .also { store.put(key, it) }
                .access
        } catch (e: AuthException) {
            store.put(key, null)
            throw e
        }
    }
}
