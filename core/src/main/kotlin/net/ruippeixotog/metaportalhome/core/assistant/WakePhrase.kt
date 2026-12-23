package net.ruippeixotog.metaportalhome.core.assistant

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import net.ruippeixotog.metaportalhome.core.arr
import net.ruippeixotog.metaportalhome.core.json
import net.ruippeixotog.metaportalhome.core.num
import net.ruippeixotog.metaportalhome.core.str

/** Finds the [phrases] that start a conversation in what the Vosk speech recogniser hears. */
class WakePhrases(private val phrases: List<String>) {
    private val heard = phrases.map(::words)

    /** What to listen for, as a Vosk grammar. Everything else is heard as `[unk]`. */
    val grammar =
        JsonArray(
                (heard.map { it.joinToString(" ") } + "[unk]").distinct().map { JsonPrimitive(it) },
            )
            .toString()

    /**
     * When the wake phrase that opens a finished Vosk result ends, in seconds of all the sound the
     * recogniser was given. Null when none opens it. A command can follow in the same breath. A
     * phrase that comes later in the sentence does not count, which keeps out talk that happens to
     * use the same words.
     */
    fun end(result: String): Double? {
        val words = runCatching {
            json.parseToJsonElement(result) as? JsonObject
        }
            .getOrNull()
            ?.arr("result")
            ?.mapNotNull { it as? JsonObject }
            .orEmpty()
        return heard
            .filter { phrase ->
                words.size >= phrase.size &&
                    phrase.withIndex().all { (i, word) ->
                        words[i].str("word") == word && (words[i].num("conf") ?: 0.0) >= 0.9
                    }
            }
            .maxOfOrNull { words[it.size - 1].num("end") ?: 0.0 }
    }

    /**
     * Leaves out a wake phrase at the start of what Gemini heard, even when its first words were
     * misheard.
     */
    fun without(text: String): String {
        val spoken = Regex("[\\p{L}\\p{N}'’]+").findAll(text).take(4).toList()
        val end =
            heard
                .filter { it.isNotEmpty() }
                .mapNotNull { phrase ->
                    spoken.take(phrase.size).lastOrNull { it.value.lowercase() == phrase.last() }
                }
                .maxByOrNull { it.range.last } ?: return text
        return text
            .substring(end.range.last + 1)
            .trimStart { !it.isLetterOrDigit() && it != '¿' && it != '¡' }
            .replaceFirstChar { it.uppercase() }
    }

    /** Leaves out the phrases with a word that is not [known] to the recogniser. */
    fun usable(known: (String) -> Boolean) = WakePhrases(phrases.filter { words(it).all(known) })

    /** The words of the phrases that are not [known] to the recogniser. */
    fun unknown(known: (String) -> Boolean): List<String> =
        heard.flatten().distinct().filterNot(known)

    val isEmpty
        get() = phrases.isEmpty()

    companion object {
        /** A phrase as the recogniser writes it: lower-case words without punctuation. */
        fun words(phrase: String): List<String> =
            phrase.lowercase().replace('’', '\'').split(Regex("[^\\p{L}\\p{N}']+")).filter {
                it.isNotEmpty()
            }

        /** The last [bytes] of some sound. */
        fun last(frames: List<ByteArray>, bytes: Int): List<ByteArray> {
            var left = bytes
            return frames
                .asReversed()
                .mapNotNull { f ->
                    (if (left <= 0) null
                        else if (left >= f.size) f else f.copyOfRange(f.size - left, f.size))
                        .also { left -= f.size }
                }
                .asReversed()
        }
    }
}

/** Notices a sentence starting after a short quiet, from the loudness of each tenth of a second. */
class SentenceStart {
    private var peak = 0.0
    private var quiet = 0

    fun hear(level: Double): Boolean {
        peak = maxOf(level, peak * 0.95)
        val still = level < maxOf(60.0, peak * 0.05)
        return (!still && quiet >= FRAMES).also { quiet = if (still) quiet + 1 else 0 }
    }

    companion object {
        /** The frames of quiet that part two sentences. They belong to the start of the second. */
        const val FRAMES = 2
    }
}
