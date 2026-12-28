package net.ruippeixotog.metaportalhome.core.sight

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import net.ruippeixotog.metaportalhome.core.num
import net.ruippeixotog.metaportalhome.core.obj
import net.ruippeixotog.metaportalhome.core.parseObject
import net.ruippeixotog.metaportalhome.core.str

/**
 * What the Portal's own software saw in one picture of its camera, as it writes to the system log
 * about once a second. [at] is in milliseconds since 1970.
 */
class Sighting(val at: Long, val people: List<Person>) {
    /**
     * Somebody in the picture: how wide their body is, as a share of the picture's width, and how
     * tall their head is, as a share of its height. The head is null when it can't be made out.
     */
    class Person(val body: Double, val head: Double?)

    companion object {
        /** The name of these records, among others in the log. */
        const val RECORD = "FRAME_INFO_NAME"

        /** The sighting in a [line] of the log, or null when it holds something else. */
        fun parse(line: String): Sighting? = runCatching {
            val record = parseObject(line)
            if (record.str("component") != RECORD) return null
            val seen = record.obj("custom")!!
            val heads = seen.obj("head_boxes")
            Sighting(
                record["epoch"]!!.jsonPrimitive.longOrNull!!,
                seen.obj("bounding_boxes")!!.mapNotNull { (id, box) ->
                    val body = (box as JsonObject).side("left", "right")
                    body?.let { Person(it, heads?.obj(id)?.side("top", "bottom")) }
                },
            )
        }
            .getOrNull()

        private fun JsonObject.side(from: String, to: String): Double? {
            val start = num(from) ?: return null
            val end = num(to) ?: return null
            return (end - start).takeIf { it > 0 }
        }
    }
}
