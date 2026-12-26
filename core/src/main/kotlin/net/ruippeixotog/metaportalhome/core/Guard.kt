package net.ruippeixotog.metaportalhome.core

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import net.ruippeixotog.metaportalhome.core.sources.Entity

enum class Presence {
    HOME,
    AWAY,
    UNKNOWN;

    companion object {
        /** Reads the state of a person in Home Assistant, which is a zone's name in other zones. */
        fun of(person: Entity?) =
            when {
                person == null || !person.available || person.state.isEmpty() -> UNKNOWN
                person.state == "home" -> HOME
                else -> AWAY
            }

        /** Somebody is home, or everybody is known to be away, or it can't be told. */
        fun together(all: Collection<Presence>) =
            when {
                HOME in all -> HOME
                all.isEmpty() || UNKNOWN in all -> UNKNOWN
                else -> AWAY
            }
    }
}

@Serializable
data class PinHash(val salt: String, val hash: String, val rounds: Int) {
    fun matches(pin: String) =
        MessageDigest.isEqual(derive(pin, decode(salt), rounds), decode(hash))

    companion object {
        private const val ROUNDS = 60_000

        fun of(pin: String): PinHash {
            val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
            return PinHash(encode(salt), encode(derive(pin, salt, ROUNDS)), ROUNDS)
        }

        private fun derive(pin: String, salt: ByteArray, rounds: Int) =
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(PBEKeySpec(pin.toCharArray(), salt, rounds, 256))
                .encoded

        private fun encode(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)

        private fun decode(text: String) = Base64.getDecoder().decode(text)
    }
}

/** What protected mode keeps between runs of the app. */
@Serializable
data class Protection(
    val on: Boolean = false,
    val pin: PinHash? = null,
    /** The entities of the people who live in the house. */
    val people: Set<String> = emptySet(),
    /** Minutes that everybody has to be away before the dashboard locks. */
    val delay: Int = 5,
    /** Whether the house was empty when last known. */
    val away: Boolean = false,
    /** Wrong PINs since the last right one, or since somebody came home. */
    val failures: Int = 0,
    /** When another PIN can be tried, in milliseconds since 1970. */
    val pausedUntil: Long = 0,
) {
    /** Whether the dashboard is locked, unless the PIN has opened it. */
    val locks
        get() = on && pin != null && people.isNotEmpty() && away
}

/**
 * Protected mode, which locks the dashboard while everybody is away. A PIN opens it until [close].
 * While presence is unknown, the house stays as it was. [save] keeps each change for the next run,
 * which starts from [saved].
 */
class Guard(
    saved: Protection,
    private val now: () -> Long = System::currentTimeMillis,
    private val minute: Long = 60_000,
    private val save: (Protection) -> Unit,
) {
    private val current = MutableStateFlow(saved)
    private val pinEntered = MutableStateFlow(false)
    private val trying = Mutex()

    val protection: StateFlow<Protection> = current.asStateFlow()
    /** Whether the dashboard can be used although everybody is away. */
    val opened: StateFlow<Boolean> = pinEntered.asStateFlow()

    /** Follows the [people] in Home Assistant, by their entities. */
    suspend fun watch(people: Flow<Map<String, Entity>>) {
        val chosen = current.map { it.people to it.delay }.distinctUntilChanged()
        combine(people, chosen) { all, (ids, delay) ->
                Presence.together(ids.map { Presence.of(all[it]) }) to delay
            }
            .distinctUntilChanged()
            .collectLatest { (presence, minutes) ->
                when (presence) {
                    Presence.HOME -> {
                        change { it.copy(away = false, failures = 0, pausedUntil = 0) }
                        pinEntered.value = false
                    }
                    Presence.AWAY ->
                        if (!current.value.away) {
                            delay(minutes * minute)
                            pinEntered.value = false
                            change { it.copy(away = true) }
                        }
                    Presence.UNKNOWN -> {}
                }
            }
    }

    /** Whether [pin] is right. Always false during a pause, when it is not looked at. */
    suspend fun check(pin: String): Boolean = trying.withLock {
        val hash = current.value.pin
        if (hash == null || pause() > 0) return false
        val right = withContext(Dispatchers.Default) { hash.matches(pin) }
        change {
            if (right) it.copy(failures = 0, pausedUntil = 0)
            else {
                val failures = it.failures + 1
                it.copy(failures = failures, pausedUntil = now() + pauseAfter(failures))
            }
        }
        right
    }

    /** Milliseconds until another PIN can be tried. */
    fun pause(): Long {
        val state = current.value
        val longest = pauseAfter(state.failures)
        val left = state.pausedUntil - now()
        if (left <= longest) return left.coerceAtLeast(0)
        // The device's clock was set back, so the pause starts again.
        change { it.copy(pausedUntil = now() + longest) }
        return longest
    }

    /** Opens the dashboard, after [check]. */
    fun open() {
        pinEntered.value = true
    }

    /** Ends what the PIN opened. */
    fun close() {
        pinEntered.value = false
    }

    /** Whoever turns this on is at the dashboard, so it stays open for them. */
    fun turn(on: Boolean) {
        if (on) open()
        change { it.copy(on = on) }
    }

    suspend fun setPin(pin: String) {
        val hash = withContext(Dispatchers.Default) { PinHash.of(pin) }
        change { it.copy(pin = hash, failures = 0, pausedUntil = 0) }
    }

    fun include(person: String, lives: Boolean) = change {
        it.copy(people = if (lives) it.people + person else it.people - person)
    }

    fun setDelay(minutes: Int) = change { it.copy(delay = minutes) }

    @Synchronized
    private fun change(edit: (Protection) -> Protection) {
        val next = edit(current.value)
        if (next == current.value) return
        save(next)
        current.value = next
    }

    companion object {
        /** The lengths a PIN can have. */
        val PIN_LENGTH = 4..8
        private const val FREE_TRIES = 5
        private const val FIRST_PAUSE = 30_000L
        private const val LONGEST_PAUSE = 15 * 60_000L

        private fun pauseAfter(failures: Int): Long {
            if (failures < FREE_TRIES) return 0
            val doublings = (failures - FREE_TRIES).coerceAtMost(10)
            return (FIRST_PAUSE shl doublings).coerceAtMost(LONGEST_PAUSE)
        }
    }
}
