package de.zugcheck

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.*

/** Die wählbaren Coaches mit ihren Farben. */
enum class Figure(val label: String, val bgTop: Long, val bgBottom: Long, val shirtTop: Long, val shirtBottom: Long,
                  val seam: Long, val badge: Long, val skin: Long, val shade: Long, val nose: Long, val brows: Long) {
    NICO("Coach Nico", 0xFF5B8DEF, 0xFF27346B, 0xFF1FBF8A, 0xFF0E7D5A, 0xFF0A6346, 0xFF27346B, 0xFFF8C9A2, 0xFFE8AE85, 0xFFC98A63, 0xFF3B2418),
    WALTER("Opa Walter", 0xFF3FA7A0, 0xFF14484C, 0xFF8C3B4A, 0xFF5E2230, 0xFF451722, 0xFF14484C, 0xFFF3C3A0, 0xFFDFA27D, 0xFFBD7D5C, 0xFF8D929C);

    /** Das sagt der Coach, wenn man ihn auswählt. */
    val greeting get() = if (this == NICO) "Hallo, ich bin Nico! Schauen wir uns deine Partien an."
        else "Grüß dich, ich bin Opa Walter. Setz dich, wir schauen uns das in Ruhe an."
}

enum class Mood { NEUTRAL, HAPPY, SHOCKED, THINKING }

private val paths = HashMap<String, Path>()
private fun path(d: String) = paths.getOrPut(d) { PathParser().parsePathString(d).toPath() }

private val mouthRed = Color(0xFF7D2A2A)
private val frameColor = Color(0xFF1B1F38)

private fun vertical(top: Long, bottom: Long, from: Float, to: Float) =
    Brush.verticalGradient(listOf(Color(top), Color(bottom)), startY = from, endY = to)

private fun DrawScope.line(d: String, color: Color, width: Float) =
    drawPath(path(d), color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))

/** Der Coach in 2D. [moment] startet die Geste neu, [loudness] öffnet den Mund, während [talking] gilt. */
@Composable
fun CoachFigure(figure: Figure, mood: Mood, moment: Int, talking: Boolean, loudness: () -> Float, modifier: Modifier = Modifier) {
    var time by remember { mutableFloatStateOf(0f) }
    var since by remember { mutableFloatStateOf(0f) }
    // Geglättete Mundöffnung und Zeitpunkt des letzten Bildes
    val smooth = remember { floatArrayOf(0f, 0f) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) withFrameNanos { time = (it - start) / 1e9f }
    }
    LaunchedEffect(mood, moment) { since = time }
    Canvas(modifier.semantics { contentDescription = figure.label }) {
        scale(size.minDimension / 512f, pivot = Offset.Zero) {
            clipPath(Path().apply { addOval(Rect(0f, 0f, 512f, 512f)) }) {
                val target = if (talking) loudness() else 0f
                // Walters Schnurrbart lässt schnelle Wechsel zappelig wirken, darum folgt sein Mund träger
                val step = if (figure == Figure.WALTER) ((time - smooth[1]) / .14f).coerceIn(0f, 1f) else 1f
                smooth[0] += (target - smooth[0]) * step
                smooth[1] = time
                coach(figure, mood, time, time - since, talking, if (talking) smooth[0] else 0f)
            }
        }
    }
}

private fun DrawScope.coach(figure: Figure, mood: Mood, t: Float, u: Float, talking: Boolean, talk: Float) {
    // Gesten laufen nur kurz nach einem neuen Zug, der Gesichtsausdruck bleibt
    val e = (u / .25f).coerceIn(0f, 1f) * ((1.8f - u) / .25f).coerceIn(0f, 1f)
    val breath = sin(t * 2.4f) * 2
    var x = 0f; var y = 0f; var turn = 0f
    var brow = 0f; var tilt = 0f; var lookX = 0f; var lookY = 0f; var wide = 1f
    when (mood) {
        Mood.NEUTRAL -> turn = if (talking) sin(t * 3) * 1.5f else 0f
        Mood.HAPPY -> { brow = -9f; if (u < 1.1f) y = -abs(sin(u * 6)) * 14 * e }
        Mood.SHOCKED -> { brow = -16f; tilt = -10f; wide = 1f + .28f * e; x = sin(u * 22) * 13 * e * max(0f, 1 - u / 1.4f) }
        Mood.THINKING -> { turn = -7f; lookX = 7f; lookY = -7f; brow = -3f }
    }

    drawCircle(vertical(figure.bgTop, figure.bgBottom, 0f, 512f), 256f, Offset(256f, 256f))
    drawCircle(Color.White.copy(alpha = .07f), 179f, Offset(256f, 225f))

    // Körper und Hals bewegen sich senkrecht genau wie der Kopf
    translate(x * .25f, y + breath * .6f) {
        drawPath(path("M75 530 Q95 385 210 370 L302 370 Q417 385 437 530z"), vertical(figure.shirtTop, figure.shirtBottom, 370f, 530f))
        drawPath(path("M210 330 h92 v65 q-46 30 -92 0z"), Color(figure.shade))
        drawPath(path("M194 366 L256 434 L217 458 L172 381z M318 366 L256 434 L295 458 L340 381z"), Color(0xFFF4F7FD))
        line("M256 434 V520", Color(figure.seam), 7f)
        drawCircle(Color.White, 36f, Offset(350f, 420f))
        drawPath(path("M335 440 h34 v-8 h-4 q8 -28 -18 -40 l-4 7 -15 19 8 8 12 -6 q-2 8 -10 12z"), Color(figure.badge))
    }

    withTransform({ translate(x, y + breath * .6f); rotate(turn, Offset(256f, 340f)) }) {
        drawOval(Color(figure.shade), Offset(113f, 209f), Size(38f, 62f))
        drawOval(Color(figure.shade), Offset(361f, 209f), Size(38f, 62f))
        drawPath(path("M140 150 H372 V255 Q368 360 256 365 Q144 360 140 255z"), Color(figure.skin))
        if (figure == Figure.NICO) {
            drawPath(path("M140 220 Q146 278 185 277 Q222 266 256 276 Q290 266 327 277 Q366 278 372 220 Q384 360 256 366 Q128 360 140 220z"), Color(0xFF784B34))
            drawPath(path("M135 205 Q105 75 243 77 Q290 40 345 70 Q390 90 383 118 Q412 140 372 215 Q370 165 345 147 Q262 190 170 155 Q145 170 135 205z"), vertical(0xFF74452B, 0xFF4A2A1C, 58f, 215f))
            line("M195 118 Q240 80 333 86", Color(0xFF94603C), 10f)
        } else {
            // Walter: grauer Haarkranz und Glatze
            drawPath(path("M140 232 Q105 150 160 118 Q150 160 160 185 Q142 200 140 232z M372 232 Q407 150 352 118 Q362 160 352 185 Q370 200 372 232z"), Color(0xFFD9DDE5))
            drawPath(path("M160 152 Q160 82 256 82 Q352 82 352 152z"), Color(figure.skin))
            line("M205 112 Q240 96 275 103", Color(0xFFFBDCC4), 12f)
        }

        // Augen, alle paar Sekunden ein Lidschlag
        val blink = (abs(t % 3.4f - 1.7f) / .11f).coerceAtMost(1f)
        val rx = 20 * wide
        val ry = 14 * wide * max(.08f, blink)
        for (eye in listOf(204f, 309f)) {
            drawOval(Color.White, Offset(eye - rx, 232 - ry), Size(2 * rx, 2 * ry))
            if (blink > .35f) {
                drawCircle(Color(0xFF243057), 11f, Offset(eye + lookX, 232 + lookY))
                drawCircle(Color.White, 3.5f, Offset(eye + lookX + 4, 228 + lookY))
            } else translate(eye, 232f) { line("M-18 0 q18 6 36 0", Color(figure.brows), 4f) }
        }
        for ((center, side) in listOf(204f to 1f, 309f to -1f)) {
            withTransform({ rotate(side * tilt, Offset(center, 195 + brow)); translate(center, 200 + brow) }) {
                line("M-31 0 q31 -15 62 0", Color(figure.brows), 12f)
            }
        }

        if (figure == Figure.NICO) {
            for (left in listOf(163f, 268f)) drawRoundRect(frameColor, Offset(left, 203f), Size(81f, 58f), CornerRadius(21f), style = Stroke(9f))
            line("M244 221 q12 -10 24 0 M163 222 L139 217 M349 222 L373 217", frameColor, 9f)
        } else {
            val gold = Color(0xFF7A5A22)
            for (center in listOf(204f, 309f)) drawCircle(gold, 37f, Offset(center, 233f), style = Stroke(6f))
            line("M241 228 q15 -10 31 0 M167 228 L139 217 M346 228 L373 217", gold, 6f)
        }
        line("M254 236 L246 268 q10 8 24 1", Color(figure.nose), 7f)
        mouth(mood, u, talking, talk)
        // Schnurrbart liegt über dem Mund
        if (figure == Figure.WALTER) drawPath(path("M256 268 Q225 258 193 296 Q228 302 256 283 Q284 302 319 296 Q287 258 256 268z"), Color(0xFFE4E7EE))
    }
}

private fun DrawScope.mouth(mood: Mood, u: Float, talking: Boolean, talk: Float) {
    fun fill(d: String, color: Color) = drawPath(path(d), color)
    when {
        mood == Mood.HAPPY -> {
            val d = (talk * 8).toInt()
            fill("M204 286 q52 -10 104 0 q-6 ${44 + d} -52 ${48 + d} q-46 -4 -52 -${48 + d}z", mouthRed)
            fill("M208 286 q48 -9 96 0 l-5 15 q-43 9 -86 0z", Color.White)
            fill("M230 326 q26 -16 52 0 q-26 14 -52 0z", Color(0xFFE06B6B))
        }
        mood == Mood.SHOCKED && u < .8f -> drawOval(mouthRed, Offset(237f, 288f), Size(38f, 44f))
        mood == Mood.SHOCKED -> {
            val d = "M224 318 q32 ${-24 - (talk * 8).toInt()} 64 0 q-32 ${-6 + (talk * 10).toInt()} -64 0z"
            fill(d, mouthRed)
            line(d, mouthRed, 7f)
        }
        talk > .08f -> {
            val d = (talk * 34).toInt()
            fill("M216 294 q40 -9 80 0 q-6 ${8 + d} -40 ${9 + d} q-34 -1 -40 -${9 + d}z", mouthRed)
            fill("M220 294 q36 -8 72 0 l-3 7 q-33 6 -66 0z", Color.White)
        }
        // Sprechpause: Mund geschlossen
        talking -> line("M222 300 q34 18 68 0", Color(0xFF5A1C1C), 8f)
        mood == Mood.THINKING -> line("M232 310 q26 3 52 -8", Color(0xFF5A1C1C), 8f)
        else -> {
            fill("M212 290 q44 -10 88 0 q-6 36 -44 38 q-38 -2 -44 -38z", mouthRed)
            fill("M215 290 q41 -9 82 0 l-3 11 q-38 8 -76 0z", Color.White)
        }
    }
}
