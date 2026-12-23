package net.ruippeixotog.metaportalhome.core

import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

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
    /**
     * A web page that passes a phone's sign-in on to this device: a copy of `docs/sign-in.html`.
     */
    val phonePage: String? = null,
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

        fun spotify(clientId: String, phonePage: String? = null) =
            OAuthService(
                authorizeUrl = "https://accounts.spotify.com/authorize",
                tokenUrl = "https://accounts.spotify.com/api/token",
                clientId = clientId,
                scope =
                    "user-read-playback-state user-modify-playback-state playlist-read-private " +
                        "user-read-recently-played user-top-read user-library-read " +
                        "user-read-playback-position",
                phonePage = phonePage,
            )
    }
}

private fun base64(bytes: ByteArray): String =
    Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

private fun random(): String = base64(ByteArray(32).also { SecureRandom().nextBytes(it) })

/** This device's address on the home network, or null without one. */
fun homeAddress(): InetAddress? =
    NetworkInterface.getNetworkInterfaces()
        .toList()
        .filter { it.isUp && !it.isLoopback && !it.isPointToPoint }
        .sortedBy { !it.name.startsWith("wlan") }
        .flatMap { it.inetAddresses.toList() }
        .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }

/**
 * Signs in through a browser. The service sends the browser back to a server listening on the
 * device for the length of the sign-in: on its loopback address, or on its [home] address for a
 * phone, which gets there through the service's [OAuthService.phonePage].
 */
class OAuthLogin(
    private val http: OkHttpClient,
    private val service: OAuthService,
    private val port: Int = OAuthService.PORT,
    private val home: InetAddress? = null,
) {
    private val state = home?.let { "${it.hostAddress}:$port~" }.orEmpty() + random()
    private val verifier = random()
    private val redirect =
        if (home != null) service.phonePage!! else "http://127.0.0.1:$port/callback"

    /** A short path on this device that leads to [url], to fit in a small QR code. */
    private val shortcut = "/" + random().take(10)

    val url: String =
        service.authorizeUrl
            .toHttpUrl()
            .newBuilder()
            .apply {
                query(
                    "response_type" to "code",
                    "client_id" to service.clientId,
                    "redirect_uri" to redirect,
                    "state" to state,
                )
                service.scope?.let { addQueryParameter("scope", it) }
                service.extra.forEach { (k, v) -> addQueryParameter(k, v) }
                if (service.pkce) {
                    val hash = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray())
                    query("code_challenge" to base64(hash), "code_challenge_method" to "S256")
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
                ServerSocket(port, 5, home ?: InetAddress.getByName("127.0.0.1"))
            }
        val code = server.use {
            it.soTimeout = 500
            open(if (home != null) "http://${home.hostAddress}:$port$shortcut" else url)
            withContext(Dispatchers.IO) { awaitCode(it) }
        }
        val form =
            form(
                "grant_type" to "authorization_code",
                "code" to code,
                "client_id" to service.clientId,
                "redirect_uri" to redirect,
                "client_secret" to service.clientSecret,
                "code_verifier" to verifier.takeIf { service.pkce },
            )
        return requestToken(http, service, form, null)
    }

    private suspend fun awaitCode(server: ServerSocket): String {
        val deadline = System.currentTimeMillis() + 10 * 60_000
        while (System.currentTimeMillis() < deadline) {
            currentCoroutineContext().ensureActive()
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
                        if (!mine) "" else if (code != null) donePage(home) else failedPage(home)
                    val status =
                        when {
                            mine -> "200 OK"
                            home != null && target == shortcut -> "302 Found\r\nLocation: $url"
                            else -> "404 Not Found"
                        }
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
        fun page(title: String, text: String, link: String) =
            """<!doctype html><meta name=viewport content="width=device-width">
<style>body{margin:0;height:100vh;display:grid;place-content:center;justify-items:center;gap:14px;background:#101416;color:#f3f1ea;font:22px sans-serif}
h1{margin:0;font-size:44px;font-weight:600}p{margin:0 0 22px;color:#a8adab}a{background:#f3f1ea;color:#101416;padding:20px 40px;border-radius:40px;text-decoration:none;font-weight:600}</style>
<h1>$title</h1><p>$text</p>$link"""

        const val BACK = """<a href="metaportalhome://home">Back to the dashboard</a>"""

        fun donePage(home: InetAddress?) =
            if (home != null) page("You’re signed in", "You can close this page.", "")
            else page("You’re signed in", "You can go back now.", BACK)

        fun failedPage(home: InetAddress?) =
            page("Sign-in didn’t finish", "Go back and try again.", if (home != null) "" else BACK)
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
                form("client_id" to service.clientId, "scope" to service.scope.orEmpty()),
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
            form(
                "client_id" to service.clientId,
                "client_secret" to service.clientSecret.orEmpty(),
                "device_code" to start.str("device_code")!!,
                "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
            )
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
                    (runCatching { parseObject(it.body!!.string()) }.getOrDefault(emptyObject))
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
            token(parseObject(body), oldRefresh)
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
            form(
                "grant_type" to "refresh_token",
                "refresh_token" to token.refresh,
                "client_id" to service.clientId,
                "client_secret" to service.clientSecret,
            )
        try {
            requestToken(http, service, form, token.refresh).also { store.put(key, it) }.access
        } catch (e: AuthException) {
            store.put(key, null)
            throw e
        }
    }
}
