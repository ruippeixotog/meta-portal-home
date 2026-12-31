package net.ruippeixotog.metaportalhome.ui.settings

import androidx.compose.runtime.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import net.ruippeixotog.metaportalhome.core.assistant.LiveProblem
import net.ruippeixotog.metaportalhome.core.assistant.Speech
import net.ruippeixotog.metaportalhome.ui.LocalAssistant

private val loading = Summary("Getting a sample…")
private val playing = Summary("Playing a sample")

/**
 * Lets people hear the assistant before they choose how it sounds, one sample at a time. [hint]
 * tells them how.
 */
internal class Sampler(
    hint: String,
    private val sample: suspend (Speech, onSound: () -> Unit) -> Unit,
) {
    private val idle = Summary(hint)
    private val asked = Channel<Speech>(Channel.CONFLATED)

    /** How the sample is going, or the hint when there is none. */
    var state by mutableStateOf(idle)
        private set

    /** Plays a sample of [speech] in place of the one before. */
    fun play(speech: Speech) {
        asked.trySend(speech)
    }

    suspend fun run() =
        asked.receiveAsFlow().collectLatest { speech ->
            state = loading
            state =
                try {
                    sample(speech) { state = playing }
                    idle
                } catch (e: LiveProblem) {
                    Summary(e.message.orEmpty(), wrong = true)
                }
        }
}

/** A [Sampler] with a [hint], which goes quiet when what shows it closes. */
@Composable
internal fun rememberSampler(hint: String): Sampler {
    val sample by rememberUpdatedState(LocalAssistant.current.sample)
    val sampler = remember { Sampler(hint) { speech, onSound -> sample(speech, onSound) } }
    LaunchedEffect(sampler) { sampler.run() }
    return sampler
}
