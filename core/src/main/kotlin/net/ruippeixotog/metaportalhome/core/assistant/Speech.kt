package net.ruippeixotog.metaportalhome.core.assistant

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** How the assistant sounds: one of the [Voices], and its [accent] in English. */
data class Speech(val voice: String, val accent: Accent)

/** An accent of English. [language] is its code for Gemini. */
@Serializable
enum class Accent(val title: String, val language: String) {
    @SerialName("british") BRITISH("British", "en-GB"),
    @SerialName("american") AMERICAN("American", "en-US"),
    @SerialName("australian") AUSTRALIAN("Australian", "en-AU"),
    @SerialName("indian") INDIAN("Indian", "en-IN"),
}

/** The names of Gemini's voices, each with how Google describes it. */
object Voices {
    val female =
        mapOf(
            "Achernar" to "soft",
            "Aoede" to "breezy",
            "Autonoe" to "bright",
            "Callirrhoe" to "easy-going",
            "Despina" to "smooth",
            "Erinome" to "clear",
            "Gacrux" to "mature",
            "Kore" to "firm",
            "Laomedeia" to "upbeat",
            "Leda" to "youthful",
            "Pulcherrima" to "forward",
            "Sulafat" to "warm",
            "Vindemiatrix" to "gentle",
            "Zephyr" to "bright",
        )
    val male =
        mapOf(
            "Achird" to "friendly",
            "Algenib" to "gravelly",
            "Algieba" to "smooth",
            "Alnilam" to "firm",
            "Charon" to "informative",
            "Enceladus" to "breathy",
            "Fenrir" to "excitable",
            "Iapetus" to "clear",
            "Orus" to "firm",
            "Puck" to "upbeat",
            "Rasalgethi" to "informative",
            "Sadachbia" to "lively",
            "Sadaltager" to "knowledgeable",
            "Schedar" to "even",
            "Umbriel" to "easy-going",
            "Zubenelgenubi" to "casual",
        )
    val all = female + male
}
