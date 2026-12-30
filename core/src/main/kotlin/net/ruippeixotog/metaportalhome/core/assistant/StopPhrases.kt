package net.ruippeixotog.metaportalhome.core.assistant

/** Recognises the phrases that end a conversation in what Gemini hears. */
class StopPhrases(phrases: List<String>) {
    private val spoken = phrases.map(::normal).filter { it.isNotEmpty() }

    /**
     * Whether [text] is one of the phrases, or several in a row, such as "OK, thank you". A
     * sentence that goes on to say something else is not.
     */
    fun match(text: String): Boolean = consists(normal(text))

    private fun consists(text: String): Boolean = spoken.any {
        text == it || (text.startsWith("$it ") && consists(text.drop(it.length + 1)))
    }

    private fun normal(text: String) = WakePhrases.words(text).joinToString(" ")
}
