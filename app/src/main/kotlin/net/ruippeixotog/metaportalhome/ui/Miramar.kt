package net.ruippeixotog.metaportalhome.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin
import net.ruippeixotog.metaportalhome.core.Sun

// Tones: sea (far, near), foam, dry sand (far, near), wet sand, rock (dark, lit), chapel walls
// (lit, shaded), roof, granite.
private val PHASES =
    Phases(
        night =
            Shades(
                listOf(0xFF0A1120, 0xFF122038, 0xFF22384F),
                0x305A7C9C,
                0xFFB9CBE0,
                1f,
                1f,
                listOf(
                    0xFF1D3247,
                    0xFF122232,
                    0xFF9DB4C8,
                    0xFF2B2F36,
                    0xFF1B1E23,
                    0xFF1D2A38,
                    0xFF19212B,
                    0xFF34404D,
                    0xFF8593A2,
                    0xFF5B6875,
                    0xFF643F3F,
                    0xFF343D47,
                ),
            ),
        dawn =
            Shades(
                listOf(0xFF1B2743, 0xFF4A5072, 0xFFA98791),
                0x60E8B0A8,
                0xFFE8C4BC,
                0.5f,
                0.15f,
                listOf(
                    0xFF66718C,
                    0xFF2D3B54,
                    0xFFC6CAD8,
                    0xFF4C464B,
                    0xFF2F2C32,
                    0xFF505468,
                    0xFF1D1E27,
                    0xFF363542,
                    0xFFA79FAB,
                    0xFF777181,
                    0xFF6E4343,
                    0xFF45414C,
                ),
            ),
        sunrise =
            Shades(
                listOf(0xFFB0C1DB, 0xFFE4CED7, 0xFFFADDCB),
                0x90FFD6BE,
                0xFFFFEDE2,
                0f,
                0f,
                listOf(
                    0xFFABBBCB,
                    0xFF93ADBD,
                    0xFFFFFAF6,
                    0xFFE2C6B1,
                    0xFFEBD8C7,
                    0xFFC9BAB8,
                    0xFF7D6D70,
                    0xFFAB9087,
                    0xFFFFF1E8,
                    0xFFD6C7CC,
                    0xFFC26D5C,
                    0xFF8A7874,
                ),
            ),
        day =
            Shades(
                listOf(0xFF8FBEDD, 0xFFBBDAEA, 0xFFE3EFEF),
                0x60FFF6DC,
                0xFFFFFFFF,
                0f,
                0f,
                listOf(
                    0xFF6DABC2,
                    0xFF8FC5CD,
                    0xFFFFFFFF,
                    0xFFE6D6B5,
                    0xFFF0E5CD,
                    0xFFCBC5B2,
                    0xFF857A6E,
                    0xFFAC9F8E,
                    0xFFFFFFFF,
                    0xFFDAE2E6,
                    0xFFCC6D52,
                    0xFF938676,
                ),
            ),
        golden =
            Shades(
                listOf(0xFF9DBBD3, 0xFFDDD8CB, 0xFFFBDDAE),
                0xC0FFD28A,
                0xFFFFF0C8,
                0f,
                0f,
                listOf(
                    0xFF9DB9BD,
                    0xFF7FA6B2,
                    0xFFFFF9EC,
                    0xFFE3C79B,
                    0xFFEBD6B1,
                    0xFFCDBB9E,
                    0xFF7D6C5F,
                    0xFFA68E76,
                    0xFFFFF4E0,
                    0xFFDFCDB5,
                    0xFFC4694A,
                    0xFF8C7864,
                ),
            ),
        sunset =
            Shades(
                listOf(0xFF1D2645, 0xFF6E435E, 0xFFDB7F50),
                0xC8FFB264,
                0xFFFFC27A,
                0.35f,
                0f,
                listOf(
                    0xFF9A6460,
                    0xFF30354B,
                    0xFFE4C2B2,
                    0xFF5E463C,
                    0xFF33282A,
                    0xFF7A5852,
                    0xFF241B21,
                    0xFF523A38,
                    0xFFB08A7C,
                    0xFF786160,
                    0xFF833E31,
                    0xFF483538,
                ),
            ),
        dusk =
            Shades(
                listOf(0xFF121A31, 0xFF353658, 0xFF8C5C66),
                0x90D98A66,
                0xFFE3A488,
                0.9f,
                0.3f,
                listOf(
                    0xFF4A4E68,
                    0xFF1F2B41,
                    0xFFB4B6CC,
                    0xFF3E373C,
                    0xFF252226,
                    0xFF3B3C50,
                    0xFF1C1B26,
                    0xFF3D3947,
                    0xFFA294A6,
                    0xFF686075,
                    0xFF66393A,
                    0xFF3A3541,
                ),
            ),
    )

private const val CHAPEL = 462f

/**
 * The beach at Miramar looking west, with the Senhor da Pedra chapel on its rock in the sand. The
 * chapel stands in the gap beside the clock.
 */
fun miramar(sun: Sun, width: Int): Bitmap = draw(width) { Miramar(it, PHASES.at(sun), sun).draw() }

private class Miramar(canvas: Canvas, s: Shades, sun: Sun) : Sketch(canvas, s, sun) {
    val sea = s.tones.subList(0, 2)
    val foam = s.tones[2]
    val sand = s.tones.subList(3, 5)
    val wet = s.tones[5]
    val rock = s.tones.subList(6, 8)
    val wall = s.tones.subList(8, 10)
    val roof = s.tones[10]
    val trim = s.tones[11]

    /** Open sand up to a narrow band of sea. */
    fun draw() {
        val edge = { x: Float -> 246f + 5 * sin(x / 210f + 0.6f) + 2 * sin(x / 71f) }
        sky(196f)
        sea(196f, 262f)
        surf(edge, 4, 11f)
        sands(edge)
        for ((y, tone) in listOf(330f to 0.5f, 455f to 0.4f, 610f to 0.5f)) hollow(y, tone)
        shadow(272f)
        chapel(CHAPEL, 272f)
    }

    fun sea(horizon: Float, bottom: Float) {
        paint.color = -1
        paint.shader =
            LinearGradient(0f, horizon, 0f, bottom, colors(sea), null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, horizon, W, bottom + 10, paint)
        paint.shader = null
        // The light's path on the water.
        paint.strokeCap = Paint.Cap.ROUND
        repeat(if (bottom > 400) 330 else 130) {
            val depth = random.nextFloat().let { it * it }
            val y = horizon + 2 + depth * (bottom - horizon - 4)
            val far = (y - horizon) / 370
            val x = sunX + (random.nextFloat() + random.nextFloat() - 1) * (46 + far * 200)
            val length = 8 + far * 46
            paint.color =
                s.glint.fade(0.42f * (1 - abs(x - sunX) / (60 + far * 220)) * (1 - far * 0.55f))
            paint.strokeWidth = 1.1f + far * 2.4f
            canvas.drawLine(x - length / 2, y, x + length / 2, y, paint)
        }
        for (i in 1..7) {
            val depth = (i / 7f).pow(1.6f)
            val y = horizon + 5 + depth * (bottom - horizon - 14)
            line(
                curve { y + (1 + depth * 2) * sin(it / (60f + depth * 120) + i * 1.9f) },
                0.9f + depth,
                foam.fade(0.08f + depth * 0.10f),
            )
        }
    }

    /** Broken lines of white water in front of the beach. */
    fun surf(edge: (Float) -> Float, count: Int, gap: Float) {
        for (i in count downTo 1) {
            var x = -40f + 57 * (i % 3)
            while (x < W) {
                val length = 110 + random.nextFloat() * 230
                val thick = (1.6f + random.nextFloat() * 1.6f) * (1.35f - i / count.toFloat())
                val from = x
                val y = { at: Float ->
                    edge(at) - gap * i.toFloat().pow(0.9f) + 1.6f * sin(at / 39f + i)
                }
                fill(
                    Path().apply {
                        moveTo(from, y(from))
                        for (k in 1..12) {
                            val t = k / 12f
                            val at = from + length * t
                            lineTo(
                                at,
                                y(at) -
                                    thick *
                                        sin(t * Math.PI.toFloat()) *
                                        (1.2f + 0.5f * sin(at / 9f)),
                            )
                        }
                        for (k in 11 downTo 0) {
                            val t = k / 12f
                            val at = from + length * t
                            lineTo(at, y(at) + thick * 0.5f * sin(t * Math.PI.toFloat()))
                        }
                        close()
                    },
                    foam.fade((0.62f - 0.07f * i) * if (x + length / 2 < 340) 0.4f else 1f),
                )
                x += length + 30 + random.nextFloat() * 130
            }
        }
    }

    /** The wash, the wet sand and the dry sand. */
    fun sands(edge: (Float) -> Float) {
        fill(below { edge(it) - 3 }, foam.fade(0.55f))
        fill(below { edge(it) }, wet.toInt())
        fill(below { edge(it) + 7 + 2 * sin(it / 130f) }, 250f, H, *colors(sand))
    }

    /** A shallow fold in the sand. */
    fun hollow(y: Float, tone: Float) =
        fill(
            below { y + 20 * sin(it / 270f + y / 40) + 7 * sin(it / 95f + y) - 24 * (it / W) },
            y - 40,
            y + 190,
            wet.fade(tone * 0.55f),
            wet.fade(0f),
        )

    fun shadow(ground: Float) =
        fill(
            Path().apply {
                addOval(CHAPEL - 128, ground - 8, CHAPEL + 134, ground + 9, Path.Direction.CW)
            },
            wet.fade(0.8f),
        )

    /**
     * The six-sided chapel on its terrace among the boulders, from the beach. Sizes are in metres
     * above the terrace, with [x] at its middle and [ground] at the sand.
     */
    fun chapel(x: Float, ground: Float) {
        val m = 7.4f
        val floor = ground - 4.3f * m
        fun shape(vararg p: Float) =
            Path().apply {
                for (i in p.indices step 2) (x + p[i] * m).let { px ->
                    (floor - p[i + 1] * m).let { py ->
                        if (i == 0) moveTo(px, py) else lineTo(px, py)
                    }
                }
                close()
            }
        fun box(left: Float, bottom: Float, right: Float, top: Float, color: Int) {
            paint.color = color
            canvas.drawRect(x + left * m, floor - top * m, x + right * m, floor - bottom * m, paint)
        }
        fun boulder(left: Float, right: Float, top: Float, lean: Float = 0f) {
            val base = -4.35f
            val w = right - left
            val peak = left + w * (0.5f + lean)
            fun part(l: Float, r: Float, t: Float) =
                Path().apply {
                    fun px(v: Float) = x + v * m
                    fun py(v: Float) = floor - v * m
                    moveTo(px(l), py(base))
                    cubicTo(
                        px(l + (peak - l) * 0.05f),
                        py(base + (t - base) * 0.62f),
                        px(l + (peak - l) * 0.45f),
                        py(t),
                        px(peak),
                        py(t),
                    )
                    cubicTo(
                        px(r - (r - peak) * 0.40f),
                        py(t),
                        px(r - (r - peak) * 0.02f),
                        py(base + (t - base) * 0.60f),
                        px(r),
                        py(base),
                    )
                    close()
                }
            fill(part(left, right, top), rock[0].toInt())
            canvas.save()
            canvas.clipPath(part(left, right, top))
            fill(part(left - w * 0.10f, right - w * 0.30f, top + 0.1f), rock[1].toInt())
            canvas.restore()
        }
        boulder(-13.8f, -2f, 0.6f, 0.12f)
        boulder(-16.6f, -11.4f, -2.4f)
        boulder(9.6f, 14.2f, -0.7f)
        boulder(12.8f, 16.8f, -1.7f, -0.05f)
        boulder(16.2f, 18.4f, -3.2f)

        // The porch side of the terrace and the steps down to the north.
        val stone = mix(rock[1], trim, 0.35f)
        fill(shape(-5.4f, 0f, 8.2f, 0f, 14.6f, -4.35f, -5.8f, -4.35f), stone.toInt())
        fill(shape(8.2f, 0f, 14.6f, -4.35f, 8.2f, -4.35f), mix(stone, rock[0], 0.45f).toInt())
        for (row in 1..3) box(-5.6f, -row * 1.15f, 8.2f, -row * 1.15f + 0.10f, rock[0].fade(0.28f))
        boulder(-8.6f, -4.4f, -1.6f, 0.1f)

        // Sacristy.
        box(3.4f, 0f, 7.0f, 3.7f, wall[1].toInt())
        box(4.9f, 1.0f, 5.7f, 2.3f, opening())
        fill(shape(3.2f, 3.7f, 5.2f, 4.9f, 7.3f, 3.7f), mix(roof, rock[0], 0.2f).toInt())
        // Three of the six walls, with granite at the corners.
        box(-3.9f, 0f, -2.0f, 6.0f, wall[1].toInt())
        box(-2.0f, 0f, 2.2f, 6.0f, wall[0].toInt())
        box(2.2f, 0f, 3.9f, 6.0f, mix(wall[1], trim, 0.25f).toInt())
        for (corner in listOf(-3.95f, -2.15f, 2.05f, 3.65f)) box(
            corner,
            0f,
            corner + 0.32f,
            6.0f,
            trim.toInt(),
        )
        box(-4.25f, 5.85f, 4.25f, 6.45f, trim.toInt())
        // Tiled roof, urns and cross.
        fill(shape(-4.2f, 6.45f, 0f, 10.2f, 4.2f, 6.45f), roof.toInt())
        fill(shape(2.0f, 6.45f, 0f, 10.2f, 4.2f, 6.45f), rock[0].fade(0.28f))
        fill(shape(-4.2f, 6.45f, 0f, 10.2f, -2.1f, 6.45f), rock[0].fade(0.14f))
        for (urn in listOf(-4.0f, -2.0f, 2.1f, 4.0f)) {
            box(urn - 0.2f, 6.4f, urn + 0.2f, 7.5f, trim.toInt())
            box(urn - 0.08f, 7.4f, urn + 0.08f, 8.1f, trim.toInt())
        }
        box(-0.25f, 9.9f, 0.25f, 10.5f, trim.toInt())
        box(-0.11f, 10.3f, 0.11f, 12.5f, trim.toInt())
        box(-0.65f, 11.55f, 0.65f, 11.78f, trim.toInt())
        // Door under its porch, and the windows.
        if (s.lamp > 0) shine(x + 0.1f * m, floor - 1.4f * m, 8f * m, 0xFFFFB45E, 0.30f * s.lamp)
        box(-0.6f, 0f, 0.8f, 2.5f, opening())
        box(-0.45f, 4.0f, 0.65f, 4.7f, opening())
        box(-3.35f, 1.2f, -2.6f, 2.6f, opening())
        fill(shape(-1.9f, 2.9f, -1.3f, 3.6f, 1.5f, 3.6f, 2.1f, 2.9f), roof.toInt())
        for (post in listOf(-1.7f, 1.7f)) box(post, 0f, post + 0.2f, 2.9f, trim.toInt())
        // Balustrade.
        box(-5.6f, 0.75f, 8.3f, 0.95f, trim.toInt())
        var post = -5.5f
        while (post < 8.3f) {
            box(post, 0f, post + 0.2f, 0.8f, trim.toInt())
            post += 0.75f
        }
        line(
            Path().apply {
                moveTo(x + 8.3f * m, floor - 0.85f * m)
                lineTo(x + 14.5f * m, floor + 3.4f * m)
            },
            1.6f,
            trim.toInt(),
        )
    }

    fun opening() = mix(mix(trim, 0xFF14181C, 0.55f), 0xFFFFC777, s.lamp).toInt()
}
