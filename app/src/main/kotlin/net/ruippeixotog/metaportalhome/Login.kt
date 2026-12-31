package net.ruippeixotog.metaportalhome

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import net.ruippeixotog.metaportalhome.core.AuthException
import net.ruippeixotog.metaportalhome.core.DashboardConfig
import net.ruippeixotog.metaportalhome.core.DeviceCode
import net.ruippeixotog.metaportalhome.core.DeviceLogin
import net.ruippeixotog.metaportalhome.core.HomeAssistantLogin
import net.ruippeixotog.metaportalhome.core.LoginStep
import net.ruippeixotog.metaportalhome.core.NoNativeLogin
import net.ruippeixotog.metaportalhome.core.NotADeviceClient
import net.ruippeixotog.metaportalhome.core.OAuthLogin
import net.ruippeixotog.metaportalhome.core.OAuthService
import net.ruippeixotog.metaportalhome.core.Session
import net.ruippeixotog.metaportalhome.core.SourceConfig
import net.ruippeixotog.metaportalhome.core.Token
import net.ruippeixotog.metaportalhome.core.TokenStore
import net.ruippeixotog.metaportalhome.core.homeAddress
import okhttp3.OkHttpClient

/** A service's web page. With [styled], it gets the dashboard's colours and type. */
data class LoginPage(val name: String, val url: String, val styled: Boolean = true)

/** An address to open on a phone, to sign in to the source [key]. */
data class LoginScan(val key: String, val name: String, val url: String)

/** A sign-in form drawn by the dashboard. It waits for an answer unless [busy]. */
data class LoginForm(val name: String, val step: LoginStep, val busy: Boolean = false)

/** Where a source signs in, and the name its token is kept under. */
private class Account(val service: OAuthService, val tokenKey: String)

/**
 * Null for a source without a sign-in. Tokens belong to an address, so that pointing a source
 * elsewhere asks for a new sign-in.
 */
private fun SourceConfig.account(key: String): Account? =
    when (this) {
        is SourceConfig.HomeAssistant ->
            Account(OAuthService.homeAssistant(url), "homeassistant:${url.trimEnd('/')}")
        is SourceConfig.GoogleCalendar ->
            Account(OAuthService.google(clientId, clientSecret), "google:$key:$clientId")
        is SourceConfig.Spotify ->
            Account(OAuthService.spotify(clientId, phonePage), "spotify:$key:$clientId")
        is SourceConfig.Stocks,
        is SourceConfig.Octopus,
        is SourceConfig.OpenMeteo,
        is SourceConfig.Tfl,
        is SourceConfig.YouTube -> null
    }

/** Signs in and out of a layout's sources, one at a time. */
class Login(
    private val config: DashboardConfig,
    private val http: OkHttpClient,
    private val tokens: TokenStore,
    private val scope: CoroutineScope,
) {
    /** The source that could not be signed in to, and why. */
    val error = MutableStateFlow<Pair<String, String>?>(null)

    /** Shown while waiting for the user to enter it on another device. */
    val code = MutableStateFlow<DeviceCode?>(null)

    /** A sign-in page to show inside the dashboard, with the name of its source. */
    val page = MutableStateFlow<LoginPage?>(null)
    val form = MutableStateFlow<LoginForm?>(null)
    val scan = MutableStateFlow<LoginScan?>(null)
    private val answers = Channel<Map<String, String>>(Channel.CONFLATED)
    private var job: Job? = null

    /** Access to a source that has a sign-in. */
    fun session(key: String) = account(key).let { Session(http, it.service, it.tokenKey, tokens) }

    /** With [here], signs in on this device even where a phone could be used. */
    fun start(key: String, here: Boolean = false, open: (String) -> Unit) {
        val source = config.sources[key]
        if (source is SourceConfig.GoogleCalendar && source.clientId.isEmpty()) {
            error.value = key to "The layout file needs a client_id for Google"
            return
        }
        if (source is SourceConfig.Spotify && source.clientId.isEmpty()) {
            error.value = key to "The layout file needs a client_id for Spotify"
            return
        }
        job?.cancel()
        val previous = job
        job = scope.launch {
            previous?.join()
            error.value = null
            try {
                tokens.put(account(key).tokenKey, signIn(key, here, open))
            } catch (e: CancellationException) {
                throw e
            } catch (e: AuthException) {
                error.value = key to e.message.orEmpty()
            } catch (_: Exception) {
                error.value = key to "Sign-in could not be completed"
            } finally {
                code.value = null
                page.value = null
                form.value = null
                scan.value = null
            }
        }
    }

    /** Fills in [form]. */
    fun answer(values: Map<String, String>) {
        answers.trySend(values)
    }

    fun cancel() {
        job?.cancel()
    }

    fun signOut(key: String) = tokens.put(account(key).tokenKey, null)

    private fun account(key: String): Account = config.sources.getValue(key).account(key)!!

    /**
     * Home Assistant gets a form of the dashboard's own, or its web page when it asks for something
     * else. Google refuses to be shown inside an app, so it uses a code entered on a phone, or the
     * Portal's browser when the client is of the desktop type. Spotify uses a phone when the layout
     * has a page for it, or else its web page.
     */
    private suspend fun signIn(key: String, here: Boolean, open: (String) -> Unit): Token {
        val service = account(key).service
        val source = config.sources.getValue(key)
        if (source is SourceConfig.HomeAssistant)
            return try {
                HomeAssistantLogin(http, source.url).run { step ->
                    answers.tryReceive()
                    form.value = LoginForm(source.title, step)
                    answers.receive().also {
                        form.value = LoginForm(source.title, step.copy(error = null), busy = true)
                    }
                }
            } catch (_: NoNativeLogin) {
                form.value = null
                OAuthLogin(http, service).run { page.value = LoginPage(source.title, it) }
            }
        if (source is SourceConfig.Spotify) {
            val home = if (here || service.phonePage == null) null else homeAddress()
            return OAuthLogin(http, service, home = home).run {
                if (home != null) scan.value = LoginScan(key, source.title, it)
                else page.value = LoginPage(source.title, it, styled = false)
            }
        }
        if (service.deviceUrl != null)
            try {
                return DeviceLogin(http, service).run { code.value = it }
            } catch (_: NotADeviceClient) {}
        return OAuthLogin(http, service).run { open(it) }
    }
}
