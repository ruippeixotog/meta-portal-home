package net.ruippeixotog.metaportalhome.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import net.ruippeixotog.metaportalhome.core.Sun

// Tones: distant buildings, stone (lit, shaded), slate, clock faces, bridge (lit, shaded), river
// (far, near), ripples, embankment, bus.
private val PHASES =
    Phases(
        night =
            Shades(
                listOf(0xFF0A1120, 0xFF131F36, 0xFF263650),
                0x40B08A5A,
                0xFFFFCF8A,
                1f,
                0.6f,
                listOf(
                    0xFF1D2738,
                    0xFF8A6E45,
                    0xFF52452F,
                    0xFF161C27,
                    0xFFFFF2CC,
                    0xFF2C4238,
                    0xFF1D2C29,
                    0xFF1D2A3C,
                    0xFF111C2A,
                    0xFF8FA4BA,
                    0xFF1B2028,
                    0xFF8A3230,
                ),
            ),
        dawn =
            Shades(
                listOf(0xFF1B2743, 0xFF4A5072, 0xFFA98791),
                0x60E8B0A8,
                0xFFE8C4BC,
                0.6f,
                0.12f,
                listOf(
                    0xFF464860,
                    0xFF82706A,
                    0xFF5A5054,
                    0xFF2B2C3A,
                    0xFFFFEFD0,
                    0xFF47544F,
                    0xFF333E3D,
                    0xFF6E7088,
                    0xFF2E3A50,
                    0xFFC6CAD8,
                    0xFF2E2D36,
                    0xFF93403E,
                ),
            ),
        sunrise =
            Shades(
                listOf(0xFFB0C1DB, 0xFFE6D0D8, 0xFFFADDCB),
                0x90FFD6BE,
                0xFFFFEDE2,
                0f,
                0f,
                listOf(
                    0xFFC6BECA,
                    0xFFEBCBB0,
                    0xFFC2A296,
                    0xFF8C8692,
                    0xFFFFFAF4,
                    0xFF9AAAA4,
                    0xFF7C8E8A,
                    0xFFBDBCC4,
                    0xFFA3A6B2,
                    0xFFFFF8F4,
                    0xFFCFC2BE,
                    0xFFCC5048,
                ),
            ),
        day =
            Shades(
                listOf(0xFF9CC3DE, 0xFFC6DDE8, 0xFFEAF0EC),
                0x60FFF6DC,
                0xFFFFFFFF,
                0f,
                0f,
                listOf(
                    0xFFB9C8CE,
                    0xFFE2CFA6,
                    0xFFC3AD84,
                    0xFF7C8A92,
                    0xFFFFFFFF,
                    0xFF8DAF98,
                    0xFF6F927E,
                    0xFFA9BDB8,
                    0xFF93AAA6,
                    0xFFFFFFFF,
                    0xFFC9C4B8,
                    0xFFD6483F,
                ),
            ),
        golden =
            Shades(
                listOf(0xFFA3BCD0, 0xFFE0D8C8, 0xFFFBDCAC),
                0xC0FFD08A,
                0xFFFFF0C8,
                0f,
                0f,
                listOf(
                    0xFFCEC2B0,
                    0xFFEFCB8C,
                    0xFFC79B62,
                    0xFF8A8078,
                    0xFFFFF8E6,
                    0xFFA3A47E,
                    0xFF83845F,
                    0xFFC3B798,
                    0xFFA69E88,
                    0xFFFFF6E0,
                    0xFFCDBC9F,
                    0xFFCC4A3A,
                ),
            ),
        sunset =
            Shades(
                listOf(0xFF1E2747, 0xFF74475F, 0xFFDE8450),
                0xC8FFB264,
                0xFFFFC27A,
                0.45f,
                0f,
                listOf(
                    0xFF6A4654,
                    0xFF8C6250,
                    0xFF5C4244,
                    0xFF3A2E3A,
                    0xFFFFE6B4,
                    0xFF5A5048,
                    0xFF3E3839,
                    0xFFA0685C,
                    0xFF3A3850,
                    0xFFF0C4A8,
                    0xFF3B2D31,
                    0xFFA63A34,
                ),
            ),
        dusk =
            Shades(
                listOf(0xFF121A31, 0xFF353658, 0xFF8C5C66),
                0x90D98A66,
                0xFFE3A488,
                0.9f,
                0.25f,
                listOf(
                    0xFF3D3850,
                    0xFF7A664F,
                    0xFF4E4440,
                    0xFF24242F,
                    0xFFFFF0C8,
                    0xFF34453F,
                    0xFF24302F,
                    0xFF4C4A62,
                    0xFF1F2A3E,
                    0xFFB4B6CC,
                    0xFF24232B,
                    0xFF8E3433,
                ),
            ),
    )

private const val TOWER = 472f
private const val BANK = 262f
private const val WATER = 268f

/**
 * Westminster from the South Bank, looking west over the Thames. The clock tower stands in the gap
 * beside the clock, with the bridge to its right.
 */
fun london(sun: Sun, width: Int): Bitmap = draw(width) { London(it, PHASES.at(sun), sun).draw() }

private class London(canvas: Canvas, s: Shades, sun: Sun) : Sketch(canvas, s, sun) {
    val far = s.tones[0]
    val stone = s.tones[1]
    val shaded = s.tones[2]
    val slate = s.tones[3]
    val dial = s.tones[4]
    val bridge = s.tones.subList(5, 7)
    val river = s.tones.subList(7, 9)
    val ripple = s.tones[9]
    val embankment = s.tones[10]
    val bus = s.tones[11]
    val lamplight = 0xFFFFC777

    fun draw() {
        sky(BANK, 226f)
        distance()
        palace()
        tower()
        crossing()
        thames()
        wall()
    }

    /** Roofs and trees upriver and behind the bridge. */
    fun distance() {
        var x = 486f
        while (x < W) {
            val width = 34 + random.nextFloat() * 62
            val top = 236 - random.nextFloat() * 34
            rect(x, top, x + width + 1, WATER, far.toInt())
            if (random.nextFloat() < 0.4f)
                rect(x + width * 0.3f, top - 7, x + width * 0.45f, top, far.toInt())
            if (s.lamp > 0)
                repeat(4) {
                    light(
                        x + 5 + random.nextFloat() * (width - 12),
                        top + 6 + random.nextFloat() * 20,
                        2.2f,
                        2.8f,
                        0.5f,
                    )
                }
            x += width
        }
    }

    fun light(x: Float, y: Float, width: Float, height: Float, strength: Float) =
        rect(x, y, x + width, y + height, lamplight.fade(s.lamp * strength))

    /**
     * The river front of the Palace of Westminster: narrow bays between buttresses, each with a
     * pinnacle.
     */
    fun palace() {
        // Quieter than the tower, since the date is written over it.
        val face = mix(mix(stone, shaded, 0.45f + 0.35f * s.lamp), s.sky[2], 0.18f)
        val line = mix(shaded, slate, 0.35f)
        fun wing(left: Float, right: Float, top: Float) {
            fill(
                Path().apply {
                    moveTo(left + 3, top)
                    lineTo(left + 9, top - 8)
                    lineTo(right - 9, top - 8)
                    lineTo(right - 3, top)
                    close()
                },
                mix(slate, face, 0.25f).toInt(),
            )
            rect(left, top, right, BANK + 6, face.toInt())
            rect(left, top, right, top + 1.6f, line.fade(0.55f))
            val bays = ((right - left) / 13).toInt()
            val bay = (right - left) / bays
            for (i in 0..bays) {
                val x = left + i * bay
                val clear = if (x < 300) 0.4f else 1f
                rect(x - 1.1f, top - 4, x + 1.1f, BANK, line.fade(0.45f * clear))
                fill(
                    Path().apply {
                        moveTo(x - 1.6f, top - 3)
                        lineTo(x, top - 11)
                        lineTo(x + 1.6f, top - 3)
                        close()
                    },
                    face.toInt(),
                )
                if (i < bays)
                    for (row in 0..1) {
                        val y = top + 7 + row * (BANK - top - 6) / 2
                        rect(
                            x + bay * 0.32f,
                            y,
                            x + bay * 0.68f,
                            y + (BANK - top) * 0.26f,
                            mix(
                                    line,
                                    lamplight,
                                    s.lamp * if ((i * 7 + row * 3) % 5 < 2) 0.75f else 0.12f,
                                )
                                .fade(0.6f * clear),
                        )
                    }
            }
        }
        wing(-10f, 452f, 224f)
        for ((left, right) in listOf(22f to 74f, 226f to 278f, 398f to 450f)) wing(
            left,
            right,
            215f,
        )
        rect(-10f, BANK, 500f, WATER, mix(shaded, slate, 0.25f).toInt())
    }

    /** The Elizabeth Tower. Heights are in metres above the ground. */
    fun tower() {
        val m = 2.3f
        val x = TOWER
        fun y(height: Float) = BANK - height * m
        fun block(half: Float, from: Float, to: Float, color: Long) {
            rect(x - half, y(to), x + half, y(from), color.toInt())
            rect(x + half * 0.42f, y(to), x + half, y(from), mix(color, shaded, 0.75f).fade(0.8f))
        }
        fun taper(low: Float, high: Float, from: Float, to: Float, color: Long) {
            fill(
                Path().apply {
                    moveTo(x - low, y(from))
                    lineTo(x - high, y(to))
                    lineTo(x + high, y(to))
                    lineTo(x + low, y(from))
                    close()
                },
                color.toInt(),
            )
            fill(
                Path().apply {
                    moveTo(x + low * 0.35f, y(from))
                    lineTo(x + high * 0.35f, y(to))
                    lineTo(x + high, y(to))
                    lineTo(x + low, y(from))
                    close()
                },
                0xFF0A1018.fade(0.16f),
            )
        }
        if (s.lamp > 0) shine(x, y(55f), 62f, 0xFFFFD79A, 0.32f * s.lamp)
        block(13.2f, 0f, 47f, stone)
        for (rib in listOf(-13.2f, -6.8f, -0.8f, 5.2f, 11.6f)) rect(
            x + rib,
            y(46f),
            x + rib + 1.6f,
            y(0f),
            shaded.fade(0.75f),
        )
        for (row in listOf(8f, 17f, 26f, 35f, 44f)) rect(
            x - 13.2f,
            y(row),
            x + 13.2f,
            y(row) + 1.2f,
            shaded.fade(0.55f),
        )
        for (row in 0..4) for (slit in listOf(-4.4f, 1.8f)) rect(
            x + slit,
            y(row * 9f + 14.5f),
            x + slit + 2f,
            y(row * 9f + 10f),
            mix(slate, lamplight, s.lamp * if (row % 2 == 0) 0.7f else 0.2f).fade(0.7f),
        )
        // The clock stage, a little wider than the shaft.
        taper(13.2f, 15.8f, 46f, 48f, shaded)
        block(15.8f, 48f, 62.5f, stone)
        paint.color = mix(shaded, slate, 0.5f).toInt()
        canvas.drawCircle(x, y(55.2f), 11.6f, paint)
        paint.color = dial.toInt()
        canvas.drawCircle(x, y(55.2f), 10f, paint)
        for (hour in 0..11) {
            val a = hour * PI.toFloat() / 6
            paint.color = slate.fade(0.6f)
            canvas.drawCircle(x + 8.2f * sin(a), y(55.2f) - 8.2f * cos(a), 0.6f, paint)
        }
        fun hand(turn: Float, length: Float, width: Float) =
            line(
                Path().apply {
                    moveTo(x, y(55.2f))
                    lineTo(x + length * sin(turn), y(55.2f) - length * cos(turn))
                },
                width,
                slate.toInt(),
            )
        hand(-PI.toFloat() / 3 + 0.09f, 4.8f, 1.5f)
        hand(PI.toFloat() / 3, 7.4f, 1.1f)
        // Belfry, iron roof, lantern and spire.
        block(14.6f, 62.5f, 68.5f, stone)
        for (arch in -3..3) rect(
            x + arch * 3.9f - 1.1f,
            y(67.6f),
            x + arch * 3.9f + 1.1f,
            y(63.4f),
            mix(slate, lamplight, s.lamp * 0.8f).toInt(),
        )
        rect(x - 16.4f, y(63.2f), x + 16.4f, y(62.2f), mix(stone, dial, 0.3f).toInt())
        for (side in listOf(-15f, 15f)) fill(
            Path().apply {
                moveTo(x + side - 1.7f, y(63f))
                lineTo(x + side, y(72f))
                lineTo(x + side + 1.7f, y(63f))
                close()
            },
            stone.toInt(),
        )
        taper(15.4f, 6.4f, 68.5f, 78.5f, slate)
        block(5.8f, 78.5f, 82.5f, stone)
        for (gap in listOf(-3.6f, -0.8f, 2f)) rect(
            x + gap,
            y(82f),
            x + gap + 1.6f,
            y(79f),
            mix(slate, lamplight, s.lamp).toInt(),
        )
        taper(6.8f, 0.7f, 82.5f, 95f, slate)
        rect(x - 0.6f, y(98.5f), x + 0.6f, y(94f), mix(stone, dial, 0.3f).toInt())
        paint.color = mix(stone, dial, 0.3f).toInt()
        canvas.drawCircle(x, y(96f), 1.3f, paint)
    }

    fun deck(x: Float) = 243f - 20 * (x - 490) / (W - 490)

    /** Westminster Bridge, nearer to the viewer towards the right. */
    fun crossing() {
        val piers = ArrayList<Float>()
        var at = 492f
        var span = 74f
        while (at < W + 150) {
            piers += at
            at += span
            span *= 1.09f
        }
        fill(
            Path().apply {
                moveTo(490f, deck(490f))
                lineTo(W, deck(W))
                lineTo(W, WATER + 1)
                lineTo(490f, WATER + 1)
                close()
            },
            bridge[0].toInt(),
        )
        for ((left, right) in piers.zipWithNext()) {
            val top = deck((left + right) / 2) + 11
            fill(
                Path().apply {
                    moveTo(left + 5, WATER + 1)
                    cubicTo(left + 8, top, right - 8, top, right - 5, WATER + 1)
                    close()
                },
                mix(bridge[1], river[0], 0.35f).toInt(),
            )
        }
        line(
            Path().apply {
                moveTo(490f, deck(490f) + 6)
                lineTo(W, deck(W) + 6)
            },
            1.4f,
            bridge[1].toInt(),
        )
        line(
            Path().apply {
                moveTo(490f, deck(490f))
                lineTo(W, deck(W))
            },
            2.4f,
            mix(bridge[0], dial, 0.35f).toInt(),
        )
        for ((left, high) in listOf(612f to 17f, 1010f to 20f)) { // Two buses.
            val low = deck(left) - 1
            paint.color = bus.toInt()
            canvas.drawRoundRect(left, low - high, left + high * 2.1f, low, 2f, 2f, paint)
            for (row in listOf(0.18f, 0.58f)) rect(
                left + 2,
                low - high * (1 - row),
                left + high * 2.1f - 2,
                low - high * (0.78f - row),
                mix(mix(bus, slate, 0.6f), lamplight, s.lamp * 0.85f).toInt(),
            )
        }
        for (pier in piers) if (pier < W) {
            rect(
                pier - 4,
                deck(pier) + 4,
                pier + 4,
                WATER + 2,
                mix(bridge[0], bridge[1], 0.5f).toInt(),
            )
            line(
                Path().apply {
                    moveTo(pier, deck(pier))
                    lineTo(pier, deck(pier) - 13)
                },
                1.3f,
                bridge[1].toInt(),
            )
            paint.color = mix(bridge[1], lamplight, s.lamp).toInt()
            canvas.drawCircle(pier, deck(pier) - 14, 2f, paint)
            if (s.lamp > 0) shine(pier, deck(pier) - 14, 13f, lamplight, 0.5f * s.lamp)
        }
    }

    fun thames() {
        val surface = Path().apply { addRect(0f, WATER, W, H, Path.Direction.CW) }
        fill(surface, WATER, 720f, river[0].toInt(), river[1].toInt())
        canvas.save()
        canvas.clipPath(surface)
        glow(WATER, 0.45f)
        // The far bank upside down in the water.
        canvas.save()
        canvas.scale(1f, -1.05f, 0f, WATER)
        canvas.saveLayerAlpha(0f, -200f, W, WATER, 62)
        palace()
        tower()
        crossing()
        canvas.restore()
        canvas.restore()
        // Lights and the low sun draw long streaks towards the viewer.
        if (s.lamp > 0)
            for (x in
                listOf(
                    TOWER,
                    40f,
                    130f,
                    246f,
                    332f,
                    418f,
                    566f,
                    646f,
                    735f,
                    832f,
                    938f,
                    1053f,
                    1178f,
                )) repeat(26) {
                val depth = it / 26f
                val y = WATER + 6 + depth * depth * 330
                val half =
                    (2 + 9 * depth) * (0.5f + random.nextFloat()) * if (x == TOWER) 1.8f else 1f
                line(
                    Path().apply {
                        moveTo(x - half + sin(y) * 2, y)
                        lineTo(x + half + sin(y) * 2, y)
                    },
                    1.3f + depth * 1.3f,
                    (if (x == TOWER) dial else lamplight).fade(0.42f * s.lamp * (1 - depth)),
                )
            }
        repeat(190) {
            val depth = random.nextFloat().let { d -> d * d }
            val y = WATER + 4 + depth * 480
            val x = sunX + (random.nextFloat() + random.nextFloat() - 1) * (50 + depth * 260)
            val half = 5 + depth * 26
            line(
                Path().apply {
                    moveTo(x - half, y)
                    lineTo(x + half, y)
                },
                1.1f + depth * 2.2f,
                s.glint.fade(0.34f * (1 - abs(x - sunX) / (60 + depth * 280)) * (1 - depth * 0.6f)),
            )
        }
        repeat(230) {
            val depth = random.nextFloat()
            val y = WATER + 5 + depth * depth * 500
            val x = random.nextFloat() * W
            val half = 12 + depth * 80
            line(
                Path().apply {
                    moveTo(x - half, y)
                    quadTo(x, y - 1.5f - 3 * depth, x + half, y)
                },
                1f + depth * 1.8f,
                (if (it % 3 == 0) ripple else river[(it + 1) % 2]).fade(
                    0.07f + 0.09f * (1 - depth),
                ),
            )
        }
        canvas.restore()
    }

    /** The top of the embankment wall in front of the viewer. */
    fun wall() {
        rect(0f, 754f, W, H, embankment.toInt())
        rect(0f, 754f, W, 758f, mix(embankment, s.sky[2], 0.35f).toInt())
        rect(0f, 758f, W, 760f, slate.fade(0.25f))
        var x = 60f
        while (x < W) {
            rect(x, 760f, x + 1.4f, H, slate.fade(0.14f))
            x += 118
        }
    }
}
