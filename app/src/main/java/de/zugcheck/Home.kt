package de.zugcheck

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.bhlangonijr.chesslib.Side

val panel = Color(0xFF1E2536)
val accent = Color(0xFF8FB4FF)
val subtle = Color(0xFF9AA6C4)

/** Kopfbereich mit Verlauf und Schachmuster. */
@Composable
fun Header() {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(listOf(Color(0xFF3D63D6), Color(0xFF27346B))))) {
        Canvas(Modifier.align(Alignment.CenterEnd).size(104.dp)) {
            val field = size.width / 4
            for (row in 0..3) for (col in 0..3) if ((row + col) % 2 == 0)
                drawRect(Color.White.copy(alpha = .08f), Offset(col * field, row * field), Size(field, field))
        }
        Column(Modifier.padding(20.dp)) {
            Text("ZugCheck", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Text("Lerne aus deinen Partien", color = Color(0xFFC9D6FF))
        }
    }
}

@Composable
fun SectionTitle(text: String) = Text(text, color = subtle, fontSize = 14.sp, fontWeight = FontWeight.Bold)

/** Umschalter, bei dem genau ein Feld gewählt ist. */
@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, enabled: Boolean = true, select: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().alpha(if (enabled) 1f else .5f).clip(RoundedCornerShape(22.dp)).background(panel).padding(4.dp)) {
        options.forEach { (value, name) ->
            val on = value == selected
            Box(Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(if (on) accent else Color.Transparent)
                .clickable(enabled = enabled) { select(value) }.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                Text(name, color = if (on) Color(0xFF10172A) else Color(0xFFC3CBE0), fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

/** Eine geladene Partie mit Farbstreifen für Sieg, Niederlage oder Remis. */
@Composable
fun GameCard(game: Online, user: String, open: () -> Unit) {
    val me = mySide(game.pgn, user)
    fun header(name: String) = Regex("\\[$name\\s+\"([^\"]*)\"\\]").find(game.pgn)?.groupValues?.get(1).orEmpty()
    val result = header("Result")
    val (word, color) = when {
        result == "1/2-1/2" -> "Remis" to subtle
        me == null || (result != "1-0" && result != "0-1") -> "" to subtle
        (result == "1-0") == (me == Side.WHITE) -> "Sieg" to Color(0xFF19A974)
        else -> "Niederlage" to Color(0xFFD6333F)
    }
    val title = if (me == null) game.label.substringBeforeLast("  (") else "gegen " + header(if (me == Side.WHITE) "Black" else "White")
    val details = listOf(word, when (me) { Side.WHITE -> "Weiß"; Side.BLACK -> "Schwarz"; else -> "" },
        game.label.substringAfterLast("(").removeSuffix(")")).filter { it.isNotEmpty() }.joinToString(" · ")
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(panel).clickable(onClick = open).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.width(6.dp).height(38.dp).clip(RoundedCornerShape(3.dp)).background(color))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Bold)
            Text(details, color = subtle, fontSize = 13.sp)
        }
        Text("›", color = accent, fontSize = 24.sp)
    }
}
