package net.ruippeixotog.metaportalhome.ui.backgrounds

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import androidx.core.graphics.withScale
import kotlin.random.Random
import net.ruippeixotog.metaportalhome.core.Sun

/** The size of a scene, whatever the size of its picture. */
const val W = 1280f
const val H = 800f

/**
 * A scene's colours at one time of day. [sky] goes from the top to the horizon, [glow] is the light
 * around the sun and [glint] its light on water. [lamp] and [stars] go from 0 to 1. [tones] are the
 * scene's own colours, in an order of its choice.
 */
class Shades(
    val sky: List<Long>,
    val glow: Long,
    val glint: Long,
    val lamp: Float,
    val stars: Float,
    val tones: List<Long>,
)

/**
 * A scene's colours through the day. Those for night, dawn, sunset and dusk are shown with light
 * text, the others with dark text.
 */
class Phases(
    night: Shades,
    dawn: Shades,
    sunrise: Shades,
    day: Shades,
    golden: Shades,
    sunset: Shades,
    dusk: Shades,
) {
    private val morning =
        listOf(
            -8.0 to night,
            -3.5 to dawn,
            -1.001 to dawn,
            -1.0 to sunrise,
            3.0 to sunrise,
            14.0 to day,
        )
    private val evening =
        listOf(
            -9.0 to night,
            -4.0 to dusk,
            0.0 to sunset,
            2.499 to sunset,
            2.5 to golden,
            6.0 to golden,
            14.0 to day,
        )

    /** The colours for a height of the sun, blended between the two nearest phases. */
    fun at(sun: Sun): Shades {
        val steps = if (sun.rising) morning else evening
        val next = steps.indexOfFirst { it.first > sun.height }
        if (next == -1) return steps.last().second
        if (next == 0) return steps.first().second
        val (from, a) = steps[next - 1]
        val (to, b) = steps[next]
        val t = ((sun.height - from) / (to - from)).toFloat()
        return Shades(
            mix(a.sky, b.sky, t),
            mix(a.glow, b.glow, t),
            mix(a.glint, b.glint, t),
            a.lamp + (b.lamp - a.lamp) * t,
            a.stars + (b.stars - a.stars) * t,
            mix(a.tones, b.tones, t),
        )
    }
}

fun mix(a: Long, b: Long, t: Float): Long {
    fun part(shift: Int) =
        ((a ushr shift and 0xFF) + ((b ushr shift and 0xFF) - (a ushr shift and 0xFF)) * t)
            .toLong() shl shift
    return part(24) or part(16) or part(8) or part(0)
}

fun mix(a: List<Long>, b: List<Long>, t: Float) = a.indices.map { mix(a[it], b[it], t) }

fun Long.fade(alpha: Float) =
    (toInt() and 0xFFFFFF) or ((alpha.coerceIn(0f, 1f) * 255).toInt() shl 24)

/** Draws a scene of [W] by [H] into a picture [width] pixels wide. */
fun draw(width: Int, scene: (Canvas) -> Unit): Bitmap {
    val bitmap = createBitmap(width, width * 5 / 8)
    val canvas = Canvas(bitmap)
    canvas.scale(width / W, width / W)
    scene(canvas)
    grain(bitmap, Random(11))
    return bitmap
}

/** Drawing tools shared by the scenes. */
abstract class Sketch(val canvas: Canvas, val s: Shades, val sun: Sun) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val random = Random(7)
    /** In the gap between the clock and the next widget. */
    val sunX = 521f

    fun fill(path: Path, color: Int) {
        paint.color = color
        canvas.drawPath(path, paint)
    }

    /** Fills with a gradient from [top] to [bottom]. */
    fun fill(path: Path, top: Float, bottom: Float, vararg colors: Int) {
        paint.color = -1
        paint.shader = LinearGradient(0f, top, 0f, bottom, colors, null, Shader.TileMode.CLAMP)
        canvas.drawPath(path, paint)
        paint.shader = null
    }

    /** The area within some points, given as x and y in turn. */
    fun shape(vararg points: Float) = trace(points).apply { close() }

    fun segment(fromX: Float, fromY: Float, toX: Float, toY: Float) =
        trace(floatArrayOf(fromX, fromY, toX, toY))

    private fun trace(points: FloatArray) =
        Path().apply {
            moveTo(points[0], points[1])
            for (i in 2 until points.size step 2) lineTo(points[i], points[i + 1])
        }

    fun circle(x: Float, y: Float, radius: Float, color: Int) {
        paint.color = color
        canvas.drawCircle(x, y, radius, paint)
    }

    fun line(path: Path, width: Float, color: Int) {
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = width
        fill(path, color)
        paint.style = Paint.Style.FILL
    }

    fun curve(y: (Float) -> Float) =
        Path().apply {
            for (i in 0..160) (i * 8f).let { if (i == 0) moveTo(it, y(it)) else lineTo(it, y(it)) }
        }

    /** Everything below a line across the picture. */
    fun below(y: (Float) -> Float) =
        curve(y).apply {
            lineTo(W, H)
            lineTo(0f, H)
            close()
        }

    fun rect(left: Float, top: Float, right: Float, bottom: Float, color: Int) {
        paint.color = color
        canvas.drawRect(left, top, right, bottom, paint)
    }

    /** A soft light around a lamp. */
    fun shine(x: Float, y: Float, radius: Float, color: Long, alpha: Float) {
        paint.color = -1
        paint.shader =
            RadialGradient(
                x,
                y,
                radius,
                intArrayOf(color.fade(alpha), color.fade(alpha * 0.3f), color.fade(0f)),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP,
            )
        canvas.drawCircle(x, y, radius, paint)
        paint.shader = null
    }

    fun colors(list: List<Long>) = list.map { it.toInt() }.toIntArray()

    /**
     * The sky above [horizon], with stars, thin clouds and the evening sun, which goes down behind
     * [skyline].
     */
    fun sky(horizon: Float, skyline: Float = horizon) {
        paint.color = -1
        paint.shader =
            LinearGradient(
                0f,
                0f,
                0f,
                horizon,
                colors(s.sky),
                floatArrayOf(0f, 0.6f, 1f),
                Shader.TileMode.CLAMP,
            )
        canvas.drawRect(0f, 0f, W, horizon, paint)
        paint.shader = null
        canvas.withClip(0f, 0f, W, horizon) {
            if (s.stars > 0)
                repeat(130) {
                    val y = random.nextFloat() * horizon
                    paint.color =
                        0xFFDDE8F5.fade(
                            s.stars * (0.15f + 0.6f * random.nextFloat()) * (1 - y / horizon),
                        )
                    canvas.drawCircle(
                        random.nextFloat() * W,
                        y,
                        0.6f + random.nextFloat() * 0.8f,
                        paint,
                    )
                }
            glow(horizon, 1f)
            // Long, thin clouds.
            for ((x, y, half) in
                listOf(
                    Triple(250f, 0.62f, 300f),
                    Triple(840f, 0.42f, 420f),
                    Triple(1130f, 0.74f, 260f),
                    Triple(90f, 0.22f, 240f),
                    Triple(610f, 0.83f, 200f),
                )) {
                val at = y * horizon
                val thick = 5f + 5 * (1 - y)
                fill(
                    Path().apply {
                        moveTo(x - half, at)
                        cubicTo(
                            x - half * 0.4f,
                            at - thick,
                            x + half * 0.3f,
                            at - thick * 1.3f,
                            x + half,
                            at,
                        )
                        cubicTo(
                            x + half * 0.4f,
                            at + thick * 0.5f,
                            x - half * 0.3f,
                            at + thick * 0.6f,
                            x - half,
                            at,
                        )
                    },
                    mix(s.sky[2], s.glow or 0xFF000000, 0.35f).fade(0.26f),
                )
            }
            // Both scenes look west, so the sun is seen only in the evening.
            val height = skyline - 9 - (sun.height * 8).toFloat()
            if (!sun.rising && sun.height < 12 && height < horizon + 16) {
                val near = ((12 - sun.height) / 6).toFloat().coerceIn(0f, 1f)
                circle(sunX, height, 25f, 0xFFFFE9C0.fade(0.16f * near))
                circle(sunX, height, 14f, 0xFFFFE3AE.fade(0.95f * near))
            }
        }
    }

    /** Light spreading from the sun along the horizon. */
    fun glow(horizon: Float, strength: Float) {
        val alpha = (s.glow ushr 24) / 255f * strength
        canvas.withScale(1f, 0.42f, sunX, horizon) {
            paint.color = -1
            paint.shader =
                RadialGradient(
                    sunX,
                    horizon,
                    520f,
                    intArrayOf(s.glow.fade(alpha), s.glow.fade(alpha * 0.35f), s.glow.fade(0f)),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP,
                )
            canvas.drawCircle(sunX, horizon, 520f, paint)
            paint.shader = null
        }
    }
}

/** A little noise hides the steps between close colours. */
private fun grain(bitmap: Bitmap, random: Random) {
    val row = IntArray(bitmap.width)
    for (y in 0 until bitmap.height) {
        bitmap.getPixels(row, 0, row.size, 0, y, row.size, 1)
        for (x in row.indices) {
            val n = random.nextInt(3) - 1
            val c = row[x]
            fun byte(shift: Int) = ((c shr shift and 0xFF) + n).coerceIn(0, 255) shl shift
            row[x] = (0xFF shl 24) or byte(16) or byte(8) or byte(0)
        }
        bitmap.setPixels(row, 0, row.size, 0, y, row.size, 1)
    }
}
