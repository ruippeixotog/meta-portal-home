package net.ruippeixotog.metaportalhome

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.delay
import net.ruippeixotog.metaportalhome.core.assistant.GeminiLive
import net.ruippeixotog.metaportalhome.core.assistant.Voice

/** Plays the assistant's voice as it arrives. */
class Speaker : Voice, AutoCloseable {
    private val buffer =
        AudioTrack.getMinBufferSize(
                RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            .coerceAtLeast(RATE / 5 * 2)
    private val track =
        AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(buffer)
            .build()
    private val queue = LinkedBlockingQueue<Pair<Int, ByteArray>>()
    private val lock = Any()
    /** Grows with each [stop], so that sound queued before it is dropped. */
    @Volatile private var round = 0
    @Volatile private var closed = false
    private var given = 0L
    private var written = 0L

    init {
        track.play()
        thread(name = "speaker", isDaemon = true) {
            while (!closed) {
                val (of, pcm) = queue.take()
                var at = 0
                while (at < pcm.size && of == round && !closed) {
                    val n = track.write(pcm, at, min(CHUNK, pcm.size - at))
                    if (n < 0) break
                    synchronized(lock) { if (of == round) written += n / 2 }
                    at += n
                }
            }
            track.release()
        }
    }

    override fun play(pcm: ByteArray) =
        synchronized(lock) {
            given += pcm.size / 2
            queue.put(round to pcm)
        }

    override fun stop() =
        synchronized(lock) {
            round++
            queue.clear()
            given = 0
            written = 0
            track.pause()
            track.flush()
            track.play()
        }

    override suspend fun finish() {
        val (of, end) = synchronized(lock) { round to given }
        if (end == 0L) return
        // Android starts and drains a stream only when its buffer is full.
        play(ByteArray(buffer))
        var last = -1L
        var still = 0
        while (of == round) {
            val heard = track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
            if (heard >= end) break
            still = if (heard == last) still + 1 else 0
            if (still > 40) break
            last = heard
            delay(50)
        }
    }

    /** Two soft notes that say the assistant is listening. */
    fun chime() {
        val notes = listOf(587.3, 880.0)
        val each = RATE * 9 / 100
        play(
            ByteArray(notes.size * each * 2).also { pcm ->
                notes.forEachIndexed { n, pitch ->
                    for (i in 0 until each) {
                        val shape = sin(PI * i / each)
                        val v = (sin(2 * PI * pitch * i / RATE) * shape * 4_500).toInt()
                        val at = (n * each + i) * 2
                        pcm[at] = v.toByte()
                        pcm[at + 1] = (v shr 8).toByte()
                    }
                }
            } + ByteArray(buffer),
        )
    }

    override fun close() {
        closed = true
        stop()
        queue.put(round to ByteArray(0))
    }

    private companion object {
        const val RATE = GeminiLive.SPEAKER_RATE
        const val CHUNK = 1_920
    }
}
