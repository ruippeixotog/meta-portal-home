package net.ruippeixotog.metaportalhome

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.io.File
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import net.ruippeixotog.metaportalhome.core.Background
import net.ruippeixotog.metaportalhome.core.ConfigException
import net.ruippeixotog.metaportalhome.core.ConfigParser
import net.ruippeixotog.metaportalhome.core.DashboardConfig
import net.ruippeixotog.metaportalhome.core.Guard
import net.ruippeixotog.metaportalhome.core.Place
import net.ruippeixotog.metaportalhome.core.Protection
import net.ruippeixotog.metaportalhome.core.Sun
import net.ruippeixotog.metaportalhome.core.Token
import net.ruippeixotog.metaportalhome.core.TokenStore
import net.ruippeixotog.metaportalhome.core.assistant.Accent
import net.ruippeixotog.metaportalhome.core.assistant.Voices
import net.ruippeixotog.metaportalhome.core.json
import okhttp3.OkHttpClient
import okhttp3.Request

/** Tokens, encrypted with a key that never leaves the device's keystore. */
class SecureTokens(context: Context) : TokenStore {
    private val prefs = context.getSharedPreferences("tokens", Context.MODE_PRIVATE)
    private val cache = ConcurrentHashMap<String, Token>()

    private val key: SecretKey by lazy {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)
            ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                init(
                    KeyGenParameterSpec.Builder(
                            ALIAS,
                            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                        )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .build(),
                )
                generateKey()
            }
    }

    override fun get(key: String): Token? =
        cache[key]
            ?: prefs.getString(key, null)?.let { text ->
                runCatching {
                    val bytes = Base64.decode(text, Base64.NO_WRAP)
                    val cipher =
                        Cipher.getInstance(AES).apply {
                            init(
                                Cipher.DECRYPT_MODE,
                                this@SecureTokens.key,
                                GCMParameterSpec(128, bytes, 0, 12),
                            )
                        }
                    json.decodeFromString(
                        Token.serializer(),
                        String(cipher.doFinal(bytes, 12, bytes.size - 12)),
                    )
                }
                    .getOrNull()
                    ?.also { cache[key] = it }
            }

    override fun put(key: String, token: Token?) {
        if (token == null) {
            cache.remove(key)
            prefs.edit { remove(key) }
            return
        }
        cache[key] = token
        val cipher =
            Cipher.getInstance(AES).apply { init(Cipher.ENCRYPT_MODE, this@SecureTokens.key) }
        val bytes =
            cipher.iv + cipher.doFinal(json.encodeToString(Token.serializer(), token).toByteArray())
        prefs.edit { putString(key, Base64.encodeToString(bytes, Base64.NO_WRAP)) }
    }

    private companion object {
        const val ALIAS = "tokens"
        const val AES = "AES/GCM/NoPadding"
    }
}

/** Text kept like a token. */
private fun TokenStore.secret(name: String): String? = get(name)?.refresh

private fun TokenStore.keepSecret(name: String, text: String?) =
    put(name, text?.let { Token(it, "", 0) })

/** The Gemini key entered on this device, or null. It is encrypted like the tokens. */
class GeminiKey(private val tokens: TokenStore) {
    val value = MutableStateFlow(tokens.secret(NAME))

    fun set(key: String) {
        value.value = key.trim().ifEmpty { null }
        tokens.keepSecret(NAME, value.value)
    }

    private companion object {
        const val NAME = "gemini"
    }
}

/** Protected mode, as last set on this device. It is encrypted like the tokens. */
fun guard(tokens: TokenStore): Guard {
    val name = "protection"
    val format = Protection.serializer()
    val saved =
        tokens.secret(name)?.let { runCatching { json.decodeFromString(format, it) }.getOrNull() }
    return Guard(saved ?: Protection()) { tokens.keepSecret(name, json.encodeToString(format, it)) }
}

class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val picks = MapSerializer(String.serializer(), Boolean.serializer())
    private val widgetPicks = MapSerializer(String.serializer(), picks)

    val layoutUrl = MutableStateFlow(prefs.getString("layout_url", "").orEmpty())
    /**
     * Enlarges everything. The Mini has the same pixels on a smaller screen, so it starts larger.
     */
    val scale =
        MutableStateFlow(prefs.getFloat("scale", if (Build.MODEL.contains("Mini")) 1.12f else 1f))

    /**
     * Calendars shown or hidden for all widgets by earlier versions of the app, by their ID.
     * Widgets start from these.
     */
    val calendarDefaults = read("calendars", picks)

    /**
     * Calendars shown or hidden by hand in each widget, by the widget's key and the calendar's ID.
     */
    val calendars =
        MutableStateFlow(
            read("widget_calendars", widgetPicks),
        )

    fun showCalendar(widget: String, id: String, shown: Boolean) {
        calendars.value += widget to (calendars.value[widget].orEmpty() + (id to shown))
        save { putString("widget_calendars", json.encodeToString(widgetPicks, calendars.value)) }
    }

    /** Whether the dashboard listens for the wake phrase. */
    val wake = MutableStateFlow(prefs.getBoolean("wake", false))

    fun setWake(value: Boolean) {
        wake.value = value
        save { putBoolean("wake", value) }
    }

    /** Whether the assistant keeps listening after an answer. */
    val followUps = MutableStateFlow(prefs.getBoolean("follow_ups", true))

    fun setFollowUps(value: Boolean) {
        followUps.value = value
        save { putBoolean("follow_ups", value) }
    }

    /** The assistant's voice chosen on this device, or null for the layout's own. */
    val voice = MutableStateFlow(prefs.getString("voice", null)?.takeIf { it in Voices.all })

    fun setVoice(value: String) {
        voice.value = value
        save { putString("voice", value) }
    }

    /** The assistant's accent chosen on this device, or null for the layout's own. */
    val accent =
        MutableStateFlow(
            prefs.getString("accent", null)?.let { name ->
                Accent.entries.find { it.name == name }
            },
        )

    fun setAccent(value: Accent) {
        accent.value = value
        save { putString("accent", value.name) }
    }

    /**
     * The minutes until the clock chosen on this device, 0 for never, or null for the layout's own.
     */
    val idleAfter =
        MutableStateFlow(if ("idle_after" in prefs) prefs.getInt("idle_after", 0) else null)

    fun setIdleAfter(value: Int) {
        idleAfter.value = value
        save { putInt("idle_after", value) }
    }

    /** Whether somebody who comes near wakes the dashboard. */
    val approach = MutableStateFlow(prefs.getBoolean("approach", false))

    fun setApproach(value: Boolean) {
        approach.value = value
        save { putBoolean("approach", value) }
    }

    /** How many metres away counts as near. */
    val reach = MutableStateFlow(prefs.getFloat("reach", 2.5f))

    fun setReach(value: Float) {
        reach.value = value
        save { putFloat("reach", value) }
    }

    /** The background chosen on this device, or null for the layout's own. */
    val background =
        MutableStateFlow(
            prefs.getString("background", null)?.let { name ->
                Background.entries.find { it.name == name }
            },
        )

    /** Where the house is, as Home Assistant last gave it. */
    val place =
        MutableStateFlow(
            prefs
                .getString("place", null)
                ?.split(',')
                ?.mapNotNull { it.toDoubleOrNull() }
                ?.takeIf { it.size == 2 }
                ?.let { Place(it[0], it[1]) },
        )

    /** The time of day chosen on this device, or null to follow the sun. */
    val fixedSun =
        MutableStateFlow(
            prefs.getString("sun", null)?.split(',')?.let { (height, rising) ->
                Sun(height.toDouble(), rising.toBoolean())
            },
        )

    fun setFixedSun(value: Sun?) {
        fixedSun.value = value
        save { putString("sun", value?.let { "${it.height},${it.rising}" }) }
    }

    fun setBackground(value: Background) {
        background.value = value
        save { putString("background", value.name) }
    }

    fun setPlace(value: Place) {
        if (value != place.value) {
            place.value = value
            save { putString("place", "${value.latitude},${value.longitude}") }
        }
    }

    fun setLayoutUrl(value: String) {
        layoutUrl.value = value.trim()
        save { putString("layout_url", value.trim()) }
    }

    fun setScale(value: Float) {
        scale.value = value
        save { putFloat("scale", value) }
    }

    private fun save(change: SharedPreferences.Editor.() -> Unit) =
        prefs.edit().apply(change).apply()

    /** Empty when there is nothing under [name], or it can't be read. */
    private fun <V> read(name: String, format: KSerializer<Map<String, V>>): Map<String, V> =
        prefs
            .getString(name, null)
            ?.let { runCatching { json.decodeFromString(format, it) }.getOrNull() }
            .orEmpty()
}

/**
 * The layout file, reloaded when it changes: from the address in the settings if there is one, else
 * the file pushed to [pushed], else the sample in the app. A file with a mistake leaves the last
 * good layout in place.
 */
class Layout(
    private val context: Context,
    private val http: OkHttpClient,
    private val settings: Settings,
) {
    val pushed = File(context.getExternalFilesDir(null), "dashboard.yaml")
    private val good = File(context.filesDir, "last-good.yaml")
    val config = MutableStateFlow<DashboardConfig?>(null)
    val error = MutableStateFlow<String?>(null)
    private var seen: String? = null

    suspend fun watch() {
        withContext(Dispatchers.IO) {
            if (good.exists())
                config.value = runCatching { ConfigParser.parse(good.readText()) }.getOrNull()
        }
        var fetched = 0L
        var from: String? = null
        while (true) {
            val url = settings.layoutUrl.value
            val now = System.currentTimeMillis()
            if (url.isEmpty()) load { if (pushed.canRead()) pushed.readText() else sample() }
            else if (url != from || now - fetched > 60_000) {
                fetched = now
                load { fetch(url) }
            }
            from = url
            delay(2_000)
        }
    }

    private fun sample() = context.assets.open("demo.yaml").bufferedReader().readText()

    private fun fetch(url: String): String =
        http
            .newCall(Request.Builder().url(url).header("Cache-Control", "no-cache").build())
            .execute()
            .use {
                if (!it.isSuccessful)
                    throw ConfigException("The layout address returned ${it.code}")
                it.body!!.string()
            }

    private suspend fun load(read: () -> String) =
        withContext(Dispatchers.IO) {
            try {
                val text = read()
                if (text == seen) return@withContext
                seen = text
                config.value = ConfigParser.parse(text)
                error.value = null
                good.writeText(text)
            } catch (e: ConfigException) {
                error.value = e.message
            } catch (e: Exception) {
                seen = null
                error.value = "The layout could not be read: ${e.message}"
            }
            if (config.value == null) config.value = ConfigParser.parse(sample())
        }
}
