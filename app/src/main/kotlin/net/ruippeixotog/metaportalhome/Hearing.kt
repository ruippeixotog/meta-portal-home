package net.ruippeixotog.metaportalhome

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import com.sun.jna.Native
import com.sun.jna.Pointer
import java.io.File
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.ruippeixotog.metaportalhome.core.AssistantConfig
import net.ruippeixotog.metaportalhome.core.assistant.Assistant
import net.ruippeixotog.metaportalhome.core.assistant.GeminiLive
import net.ruippeixotog.metaportalhome.core.assistant.LiveProblem
import net.ruippeixotog.metaportalhome.core.assistant.Memory
import net.ruippeixotog.metaportalhome.core.assistant.SentenceStart
import net.ruippeixotog.metaportalhome.core.assistant.Speech
import net.ruippeixotog.metaportalhome.core.assistant.Talk
import net.ruippeixotog.metaportalhome.core.assistant.WakePhrases
import net.ruippeixotog.metaportalhome.core.assistant.tools.Tool
import okhttp3.OkHttpClient
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer

/**
 * A function of Vosk's library that its Android package leaves out. It gives the word's number, or
 * -1.
 */
@Suppress("FunctionName")
private object Vocabulary {
    init {
        Native.register(Vocabulary::class.java, "vosk")
    }

    @JvmStatic external fun vosk_model_find_word(model: Pointer, word: String): Int
}

enum class Ears {
    OFF,
    PREPARING,
    READY,
    FAILED,
}

/**
 * Listens for the wake phrase while the dashboard is in front, and runs conversations with the
 * assistant. The phrase is recognised on the device: sound leaves it only during a conversation,
 * starting with the sentence that holds the phrase.
 */
class Hearing(private val context: Context, private val http: OkHttpClient) {
    /** Android gives the microphone only to the app in front. */
    val inFront = MutableStateFlow(false)
    val allowed = MutableStateFlow(granted())
    val ears = MutableStateFlow(Ears.OFF)
    /**
     * Words of the wake phrases that the speech model does not know, so their phrases can't be
     * used.
     */
    val unknown = MutableStateFlow<List<String>>(emptyList())
    /** How loud the room is during a conversation, from 0 to 1. */
    val level = MutableStateFlow(0f)
    private val current = MutableStateFlow<Assistant?>(null)
    private val asked = MutableStateFlow(false)
    private val microphone = Mutex()
    private var model: Model? = null
    private var gemini: Pair<List<String>, GeminiLive>? = null
    private val memory = Memory()
    @Volatile private var conversation: Job? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    val talk = current.flatMapLatest { it?.talk ?: flowOf<Talk?>(null) }

    private fun granted() =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun checkPermission() {
        allowed.value = granted()
    }

    /** Starts a conversation without the wake phrase. */
    fun start() {
        asked.value = true
    }

    fun stop() {
        conversation?.cancel()
    }

    fun approve(yes: Boolean) {
        current.value?.approve(yes)
    }

    suspend fun undo() {
        current.value?.undo()
    }

    @Synchronized
    private fun gemini(key: String, config: AssistantConfig): GeminiLive {
        val access = listOf(key, config.model, config.searchModel)
        return gemini?.takeIf { it.first == access }?.second
            ?: GeminiLive(http, key, config.model, config.searchModel).also {
                gemini = access to it
            }
    }

    /**
     * Plays a phrase said as [speech], and calls [onSound] as its sound arrives. Returns when it
     * has been heard, or as soon as there is a conversation. Throws [LiveProblem] when it can't be
     * played.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun sample(
        key: String,
        config: AssistantConfig,
        speech: Speech,
        onSound: () -> Unit,
    ) {
        talk
            .map { it != null }
            .distinctUntilChanged()
            .transformLatest { talking ->
                if (!talking)
                    Speaker().use { speaker ->
                        overMusic {
                            gemini(key, config).sample(speech) {
                                onSound()
                                speaker.play(it)
                            }
                            speaker.finish()
                        }
                    }
                emit(Unit)
            }
            .flowOn(Dispatchers.IO)
            .first()
    }

    /**
     * Runs while the microphone may be used. Unless it should [wake] to a phrase, it opens only for
     * conversations started by touch. [followUps] tells whether these go on after an answer, and
     * [speech] how the next one sounds.
     */
    suspend fun run(
        key: String,
        config: AssistantConfig,
        wake: Boolean,
        followUps: () -> Boolean,
        speech: () -> Speech,
        tools: suspend () -> List<Tool>,
    ) = microphone.withLock {
        withContext(Dispatchers.IO) {
            val speaker = Speaker()
            val phrases = config.wakePhrases
            val assistant =
                Assistant(
                    speaker,
                    tools,
                    phrases,
                    config.stopPhrases,
                    followUps,
                    memory,
                    config.remember,
                    approval = config::approvalOf,
                    speech = speech,
                    open = gemini(key, config)::open,
                )
            current.value = assistant
            asked.value = false
            try {
                val listening = if (wake) listening(phrases) else null
                try {
                    ears.value =
                        when {
                            !wake -> Ears.OFF
                            listening == null -> Ears.FAILED
                            else -> Ears.READY
                        }
                    if (listening != null) listen(assistant, speaker, listening)
                    else
                        while (true) {
                            asked.first { it }
                            listen(assistant, speaker, null)
                        }
                } finally {
                    listening?.recogniser?.close()
                }
            } finally {
                ears.value = Ears.OFF
                current.value = null
                speaker.close()
            }
        }
    }

    private class Listening(val phrases: WakePhrases, val recogniser: Recognizer) {
        private var given = 0L

        /** Whether a sentence ended. */
        fun hear(pcm: ByteArray, size: Int = pcm.size): Boolean {
            given += size
            return recogniser.acceptWaveForm(pcm, size)
        }

        /**
         * How many bytes of sound came after the wake phrase that opens [result], or null when none
         * does.
         */
        fun after(result: String): Int? =
            phrases.end(result)?.let { (given - (it * RATE).toLong() * 2).toInt().coerceAtLeast(0) }
    }

    /**
     * Keeps the microphone open. The wake phrase also counts while a conversation isn't attentive,
     * and starts another in its place. Without anything to be [listening] for, returns after one
     * conversation.
     */
    @SuppressLint("MissingPermission") // [run] is called only while [allowed].
    private suspend fun listen(assistant: Assistant, speaker: Speaker, listening: Listening?) =
        coroutineScope {
            val size =
                AudioRecord.getMinBufferSize(
                        RATE,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                    )
                    .coerceAtLeast(FRAME * 10)
            val record =
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    size,
                )
            try {
                if (record.state != AudioRecord.STATE_INITIALIZED) {
                    ears.value = Ears.FAILED
                    asked.value = false
                    return@coroutineScope
                }
                record.startRecording()
                // The present sentence, which is sent along when it opens with the wake phrase.
                val sentence = ArrayDeque<ByteArray>()
                var sound: Channel<ByteArray>? = null
                var start = SentenceStart()
                var attentive = false
                while (currentCoroutineContext().isActive) {
                    val pcm = ByteArray(FRAME)
                    val n = runInterruptible { record.read(pcm, 0, FRAME) }
                    if (n <= 0) {
                        ears.value = Ears.FAILED
                        break
                    }
                    val talking = conversation?.isActive == true
                    if (sound != null && !talking && listening == null) break
                    if (talking) sound?.trySend(pcm)
                    if (talking && assistant.talk.value?.attentive != false) {
                        level.value = (Assistant.loudness(pcm) / 3_000).toFloat().coerceIn(0f, 1f)
                        attentive = true
                        continue
                    }
                    if (attentive) {
                        attentive = false
                        sentence.clear()
                        level.value = 0f
                        listening?.recogniser?.reset()
                        start = SentenceStart()
                    }
                    // The sound since the wake phrase, in bytes, once it is heard.
                    var after: Int? = null
                    if (listening != null && start.hear(Assistant.loudness(pcm))) {
                        // The recogniser misses a phrase that follows other sounds, so each
                        // sentence gets a fresh start.
                        after = listening.after(listening.recogniser.finalResult)?.plus(n)
                        if (after == null) {
                            listening.recogniser.reset()
                            while (sentence.size > SentenceStart.FRAMES) sentence.removeFirst()
                            sentence.forEach { listening.hear(it) }
                        }
                    }
                    sentence.addLast(pcm)
                    if (sentence.size > SENTENCE) sentence.removeFirst()
                    val ended = after == null && listening?.hear(pcm, n) == true
                    if (ended) after = listening.after(listening.recogniser.result)
                    if (after != null || asked.value) {
                        asked.value = false
                        conversation?.cancelAndJoin()
                        sound =
                            Channel<ByteArray>(Channel.UNLIMITED).also { channel ->
                                after?.let { bytes ->
                                    WakePhrases.last(sentence, bytes).forEach {
                                        channel.trySend(it)
                                    }
                                }
                                conversation = converse(assistant, speaker, channel)
                            }
                    } else if (ended) while (sentence.size > BEFORE) sentence.removeFirst()
                }
            } finally {
                conversation?.cancel()
                record.release()
                level.value = 0f
            }
        }

    private fun CoroutineScope.converse(
        assistant: Assistant,
        speaker: Speaker,
        sound: Channel<ByteArray>,
    ) = launch {
        overMusic {
            speaker.chime()
            assistant.converse(sound)
        }
    }

    /** Turns down whatever else is playing during [speak]. */
    private suspend fun overMusic(speak: suspend () -> Unit) {
        val audio = context.getSystemService(AudioManager::class.java)
        val focus =
            AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .build()
        audio.requestAudioFocus(focus)
        try {
            speak()
        } finally {
            audio.abandonAudioFocusRequest(focus)
        }
    }

    /**
     * Null when the speech model can't be used, or knows none of the phrases. The model is unpacked
     * once, and kept in memory once loaded.
     */
    private fun listening(asked: List<String>): Listening? =
        try {
            val loaded =
                model
                    ?: run {
                        ears.value = Ears.PREPARING
                        LibVosk.setLogLevel(LogLevel.WARNINGS)
                        Model(unpacked().path).also { model = it }
                    }
            val phrases = WakePhrases(asked)
            val known = { word: String ->
                Vocabulary.vosk_model_find_word(loaded.pointer, word) >= 0
            }
            unknown.value = phrases.unknown(known)
            phrases
                .usable(known)
                .takeUnless { it.isEmpty }
                ?.let { usable ->
                    Listening(
                        usable,
                        Recognizer(loaded, RATE.toFloat(), usable.grammar).apply { setWords(true) },
                    )
                }
        } catch (_: Exception) {
            null
        } catch (_: UnsatisfiedLinkError) {
            null
        }

    private fun unpacked(): File {
        val folder = File(context.noBackupFilesDir, MODEL)
        if (folder.exists()) return folder
        val partial =
            File(context.noBackupFilesDir, "$MODEL.partial").apply {
                deleteRecursively()
                mkdirs()
            }
        ZipInputStream(context.assets.open("$MODEL.zip").buffered()).use { zip ->
            generateSequence { zip.nextEntry }
                .forEach { entry ->
                    val file = File(partial, entry.name.substringAfter('/'))
                    require(file.canonicalPath.startsWith(partial.canonicalPath))
                    if (entry.isDirectory) file.mkdirs()
                    else {
                        file.parentFile?.mkdirs()
                        file.outputStream().use { zip.copyTo(it) }
                    }
                }
        }
        check(partial.renameTo(folder))
        return folder
    }

    private companion object {
        const val RATE = GeminiLive.MICROPHONE_RATE
        const val MODEL = "vosk-model-small-en-us-0.15"
        /** A tenth of a second. */
        const val FRAME = RATE / 10 * 2
        /** The most frames of a sentence kept while waiting for its end. */
        const val SENTENCE = 80
        /**
         * Frames kept from before a sentence, since its first sound comes before the recogniser
         * notices it.
         */
        const val BEFORE = 5
    }
}
