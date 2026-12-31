package net.ruippeixotog.metaportalhome.core.sources

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import net.ruippeixotog.metaportalhome.core.HttpProblem
import net.ruippeixotog.metaportalhome.core.get
import net.ruippeixotog.metaportalhome.core.obj
import net.ruippeixotog.metaportalhome.core.objects
import net.ruippeixotog.metaportalhome.core.parseObject
import net.ruippeixotog.metaportalhome.core.picture
import net.ruippeixotog.metaportalhome.core.query
import net.ruippeixotog.metaportalhome.core.str
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/** Searches with the YouTube Data API. Each search counts towards the daily limit of the [key]. */
class YouTube(
    private val http: OkHttpClient,
    private val key: String,
    private val base: String = "https://www.googleapis.com",
) : VideoFinder {
    override suspend fun search(words: String): List<Video> =
        withContext(Dispatchers.IO) {
            val url =
                base
                    .toHttpUrl()
                    .newBuilder()
                    .addPathSegments("youtube/v3/search")
                    .query("part" to "snippet", "type" to "video", "maxResults" to "$RESULTS")
                    .query("q" to words)
                    .build()
            try {
                parseObject(http.get(url, "YouTube", "X-Goog-Api-Key" to key))
                    .objects("items")
                    .mapNotNull(::video)
            } catch (e: HttpProblem) {
                throw VideoProblem(explain(e))
            } catch (_: IOException) {
                throw VideoProblem("YouTube can’t be reached")
            }
        }

    override suspend fun image(url: String): ByteArray? = http.picture(url)

    companion object {
        private const val RESULTS = 20

        /** Null for a broadcast that hasn't started. */
        private fun video(o: JsonObject): Video? {
            val about = o.obj("snippet") ?: return null
            val broadcast = about.str("liveBroadcastContent")
            if (broadcast == "upcoming") return null
            return Video(
                o.obj("id")?.str("videoId") ?: return null,
                unescape(about.str("title") ?: return null),
                unescape(about.str("channelTitle").orEmpty()),
                about.obj("thumbnails")?.obj("medium")?.str("url"),
                broadcast == "live",
            )
        }

        /** Search results have their text escaped for HTML. */
        private fun unescape(text: String) =
            text
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&amp;", "&")

        private fun explain(e: HttpProblem): String {
            val error = runCatching { parseObject(e.body).obj("error") }.getOrNull()
            val reason = error?.objects("errors")?.firstOrNull()?.str("reason")
            return when {
                reason == "quotaExceeded" || e.code == 429 ->
                    "YouTube allows no more searches today"
                reason == "accessNotConfigured" ->
                    "The YouTube Data API isn’t turned on for the layout’s key"
                e.code in setOf(400, 401, 403) -> "YouTube refused the layout’s key"
                else -> "YouTube returned ${e.code}"
            }
        }
    }
}
