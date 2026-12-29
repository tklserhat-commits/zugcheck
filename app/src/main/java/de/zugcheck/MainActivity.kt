@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package de.zugcheck

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.github.bhlangonijr.chesslib.*
import com.github.bhlangonijr.chesslib.move.Move
import com.github.bhlangonijr.chesslib.move.MoveList
import org.json.JSONObject
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.*

enum class Tag(val symbol: String, val color: Color, val lines: List<String>) {
    BEST("★", Color(0xFF19A974), listOf("Stark! Genau richtig: %s.", "Besser geht es nicht: %s.", "Volltreffer: %s.", "Das hätte ein Profi auch gespielt: %s.", "Perfekt gesehen: %s.", "Ganz genau, das war der Zug: %s.", "Klasse Entscheidung: %s.", "Da gibt es nichts zu meckern: %s.", "Exzellent: %s.", "Du hast den Nagel auf den Kopf getroffen: %s.")),
    GREAT("✓", Color(0xFF4F9D69), listOf("Sehr guter Zug: %s.", "Schön gespielt: %s.", "Das gefällt mir: %s.", "Fast perfekt: %s.", "Gute Wahl: %s.", "So kann es weitergehen: %s.", "Das hat Hand und Fuß: %s.", "Sauber gemacht: %s.")),
    GOOD("•", Color(0xFF7B8AA8), listOf("Solide: %s.", "Geht in Ordnung: %s. Da war aber etwas mehr drin.", "Ein vernünftiger Zug: %s.", "Kann man machen: %s.", "Nicht schlecht: %s.", "Das ist spielbar: %s.", "Ordentlich: %s. Es gab noch etwas Stärkeres.", "Ruhig weitergespielt: %s.")),
    INACC("?!", Color(0xFFD9A400), listOf("Hmm, etwas ungenau: %s.", "Das verschenkt ein bisschen: %s.", "Nicht ganz sauber: %s.", "Hier lohnt ein zweiter Blick: %s.", "Kleiner Wackler: %s.", "Da ging mehr: %s.", "Etwas zu lässig: %s.", "Das lässt Chancen liegen: %s.")),
    MIST("?", Color(0xFFE8731A), listOf("Das war ein Fehler: %s. Das hilft dem Gegner.", "Vorsicht, das war nicht gut: %s.", "Hier ist etwas schiefgegangen: %s.", "Moment mal: %s. Das kostet dich.", "Das war leider daneben: %s.", "Da hast du nicht alles gesehen: %s.", "Schade, das schwächt deine Stellung: %s.", "Das solltest du dir merken: %s war falsch.")),
    BLUNDER("??", Color(0xFFD6333F), listOf("Autsch, ein grober Patzer: %s.", "Oh nein, das tut richtig weh: %s.", "Halt, stopp: %s. Das kann die Partie kosten.", "Puh, das ging gründlich schief: %s.", "Ein dicker Bock: %s.", "Da hat die Konzentration gefehlt: %s.", "Das ist ein schwerer Fehler: %s.", "Ausgerechnet das: %s. Sehr teuer."))
}
data class Game(val moves: List<Move>, val sans: List<String>, val fens: List<String>, val evals: List<Eval>, val tags: List<Tag>, val accuracy: String, val me: Side?)
data class Online(val label: String, val pgn: String)

// Eigene Farbe aus den PGN-Kopfzeilen, Groß-/Kleinschreibung egal
fun mySide(pgn: String, user: String): Side? {
    fun player(color: String) = Regex("\\[$color\\s+\"([^\"]*)\"\\]").find(pgn)?.groupValues?.get(1)?.trim()
    val u = user.trim()
    return when {
        u.isEmpty() -> null
        u.equals(player("White"), true) -> Side.WHITE
        u.equals(player("Black"), true) -> Side.BLACK
        else -> null
    }
}

// Sätze für Züge des Gegners
fun opponentLines(tag: Tag) = when (tag) {
    Tag.BEST -> listOf("Dein Gegner spielt den besten Zug: %s.", "Stark vom Gegner: %s.", "Er hat genau das Richtige gefunden: %s.", "Daran gibt es nichts zu rütteln: %s.", "Der Gegner passt gut auf: %s.")
    Tag.GREAT -> listOf("Guter Zug vom Gegner: %s.", "Er spielt das ordentlich: %s.", "Die Antwort sitzt: %s.", "Dein Gegner bleibt dran: %s.", "Das war klug von ihm: %s.")
    Tag.GOOD -> listOf("Dein Gegner spielt solide: %s.", "Ein normaler Zug von ihm: %s.", "Er macht nichts Besonderes: %s.", "Die Antwort ist in Ordnung: %s.", "Er wartet ab: %s.")
    Tag.INACC -> listOf("Dein Gegner ist etwas ungenau: %s.", "Er lässt ein bisschen nach: %s.", "Nicht ganz genau von ihm: %s.", "Da hätte er mehr gehabt: %s.", "Ein kleiner Wackler beim Gegner: %s.")
    Tag.MIST -> listOf("Fehler vom Gegner: %s. Das ist deine Chance.", "Er greift daneben: %s. Schau genau hin.", "Jetzt kannst du etwas holen: %s war schwach.", "Das hätte er nicht tun sollen: %s.", "Aufgepasst, er irrt sich: %s.")
    Tag.BLUNDER -> listOf("Dein Gegner patzt grob: %s. Nutz das aus!", "Ein Geschenk für dich: %s.", "Er hat sich komplett vertan: %s.", "Jetzt zuschlagen: %s war ein Riesenfehler.", "Das ist deine große Chance: %s.")
}

fun win(cp: Int) = 100 / (1 + exp(-0.00368208 * cp.coerceIn(-1500, 1500)))
fun side(ply: Int) = if (ply % 2 == 0) Side.WHITE else Side.BLACK
fun san(fen: String, move: Move): String = MoveList(fen).apply { add(move) }.toSanArray()[0]
fun name(p: Piece) = when (p.pieceType) {
    PieceType.KING -> "König"; PieceType.QUEEN -> "Dame"; PieceType.ROOK -> "Turm"
    PieceType.BISHOP -> "Läufer"; PieceType.KNIGHT -> "Springer"; else -> "Bauer"
}
// Zug in normaler Sprache, z. B. "Springer nach f6" statt "Nf6"
fun plain(fen: String, move: Move): String {
    val board = Board().apply { loadFromFen(fen) }
    val piece = board.getPiece(move.from)
    val target = board.getPiece(move.to)
    val from = move.from.value().lowercase(); val to = move.to.value().lowercase()
    val pawn = piece.pieceType == PieceType.PAWN
    var text = when {
        piece.pieceType == PieceType.KING && abs(from[0] - to[0]) == 2 -> if (to[0] == 'g') "kurze Rochade" else "lange Rochade"
        target != Piece.NONE -> "${name(piece)} schlägt ${name(target)} auf $to"
        pawn && from[0] != to[0] -> "Bauer schlägt Bauer auf $to"
        else -> "${name(piece)} nach $to"
    }
    if (move.promotion != Piece.NONE) text += " und wird ${name(move.promotion)}"
    board.doMove(move)
    if (board.isMated) text += ", Schachmatt" else if (board.isKingAttacked) text += ", Schach"
    return text
}

class MainActivity : ComponentActivity() {
    private var game by mutableStateOf<Game?>(null)
    private var ply by mutableStateOf(0)
    private var flipped by mutableStateOf(false)
    private var status by mutableStateOf("")
    private var busy by mutableStateOf(false)
    private var stopRequest = AtomicBoolean(false)
    @Volatile private var running: Engine? = null
    private var muted by mutableStateOf(false)
    private var rateOpponent by mutableStateOf(true)
    private var figure by mutableStateOf(Figure.NICO)
    private var depth by mutableStateOf(14)
    private var online by mutableStateOf(listOf<Online>())
    private lateinit var voice: Voice

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        voice = Voice(applicationContext)
        rateOpponent = getPreferences(MODE_PRIVATE).getBoolean("rateOpponent", true)
        figure = if (getPreferences(MODE_PRIVATE).getBoolean("walter", false)) Figure.WALTER else Figure.NICO
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF8FB4FF), background = Color(0xFF151A26), surface = Color(0xFF212838))) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val g = game
                    if (g == null) Home() else Review(g)
                }
            }
        }
    }
    override fun onStop() { voice.stop(); super.onStop() }
    override fun onDestroy() { voice.shutdown(); super.onDestroy() }

    @Composable
    private fun Home() {
        val prefs = remember { getPreferences(MODE_PRIVATE) }
        var lichess by remember { mutableStateOf(prefs.getBoolean("lichess", false)) }
        val key = if (lichess) "lichessUser" else "user"
        var user by remember(lichess) { mutableStateOf(prefs.getString(key, "") ?: "") }
        var pgn by remember { mutableStateOf("") }
        BackHandler(enabled = busy) { cancelAnalysis() }
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp)) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Header() }
            item { SectionTitle("Dein Coach") }
            item { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Figure.values().forEach { f ->
                    val on = figure == f
                    Column(Modifier.weight(1f).alpha(if (busy && !on) .5f else 1f).clip(RoundedCornerShape(18.dp)).background(if (on) Color(0xFF26304A) else panel)
                        .border(2.dp, if (on) accent else Color.Transparent, RoundedCornerShape(18.dp))
                        .clickable(enabled = !busy) { figure = f; prefs.edit().putBoolean("walter", f == Figure.WALTER).apply(); if (!muted) voice.speak(f.greeting) }.padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        CoachFigure(f, Mood.NEUTRAL, 0, on && voice.speaking, voice::loudness, Modifier.size(76.dp))
                        Text(f.label.removePrefix("Coach "), fontWeight = FontWeight.Bold)
                    }
                }
            } }
            item { Segmented(listOf(false to "chess.com", true to "Lichess"), lichess, !busy) { lichess = it; online = emptyList(); status = ""; prefs.edit().putBoolean("lichess", it).apply() } }
            item { OutlinedTextField(user, { user = it; prefs.edit().putString(key, it).apply() }, Modifier.fillMaxWidth(), label = { Text(if (lichess) "Lichess Benutzername" else "chess.com Benutzername") }, singleLine = true, shape = RoundedCornerShape(14.dp)) }
            item { SectionTitle("Analyse") }
            item { Segmented(listOf(10 to "Schnell", 14 to "Normal", 18 to "Gründlich"), depth, !busy) { depth = it } }
            item { Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Gegnerzüge bewerten", Modifier.weight(1f))
                Switch(rateOpponent, { rateOpponent = it; prefs.edit().putBoolean("rateOpponent", it).apply() }, enabled = !busy)
            } }
            item { Button({ if (lichess) loadLichess(user.trim()) else load(user.trim().lowercase()) }, Modifier.fillMaxWidth().height(58.dp), enabled = !busy, shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF19A974), contentColor = Color.White)) { Text("Letzte Partien laden", fontSize = 18.sp, fontWeight = FontWeight.Bold) } }
            if (status.isNotEmpty() && !busy) item { Text(status) }
            item { SectionTitle("Partien") }
            item { Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(panel).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(pgn, { pgn = it }, Modifier.fillMaxWidth(), label = { Text("Eigene Partie: PGN einfügen") }, maxLines = 4)
                OutlinedButton({ review(pgn) }, Modifier.fillMaxWidth(), enabled = !busy && pgn.isNotBlank()) { Text("PGN analysieren") }
            } }
            items(online) { o -> GameCard(o, user) { if (!busy) review(o.pgn) } }
        }
        // Während der Analyse bleibt der Abbrechen-Knopf immer unten sichtbar
        if (busy) {
            Text(status, Modifier.padding(vertical = 8.dp))
            Button({ cancelAnalysis() }, Modifier.fillMaxWidth().padding(bottom = 12.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD6333F), contentColor = Color.White)) { Text("Analyse beenden") }
        }
        }
    }

    @Composable
    private fun Review(g: Game) {
        var learning by remember(g) { mutableStateOf(false) }
        // Eigene Fehler und Patzer, für die Stockfish einen besseren Zug kennt
        val mistakes = remember(g) { g.moves.indices.filter { g.tags[it] >= Tag.MIST && (g.me == null || side(it) == g.me) && g.evals[it].best.let { b -> b != null && b != "(none)" } } }
        if (learning) { Learn(g, mistakes) { learning = false; ply = 0 }; return }
        BackHandler { voice.stop(); game = null; status = "" }
        val tag = g.tags.getOrNull(ply - 1)
        fun hidden(i: Int) = !rateOpponent && g.me != null && side(i) != g.me
        val skip = tag != null && hidden(ply - 1)
        val best = if (!skip && tag != null && tag != Tag.BEST) g.evals[ply - 1].best?.let { Move(it, side(ply - 1)) } else null
        val opponent = g.me != null && tag != null && side(ply - 1) != g.me
        val color = when (g.me) { Side.WHITE -> "Du spielst Weiß. "; Side.BLACK -> "Du spielst Schwarz. "; else -> "" }
        val notes by produceState(emptyList<Note>(), g) {
            value = withContext(Dispatchers.Default) { g.moves.indices.map { i ->
                fun legal(n: Int) = g.evals[n].best?.takeIf { it != "(none)" }?.let { Move(it, side(n)) }
                Coach.explain(g.fens[i], g.moves[i], legal(i), legal(i + 1), g.tags[i] >= Tag.INACC, i, g.moves)
                // Längeres Matt laut Stockfish
                .let { note ->
                    val sign = if (i % 2 == 0) 1 else -1
                    val had = g.evals[i].mate?.takeIf { g.evals[i].cp * sign > 0 }
                    val has = g.evals[i + 1].cp * sign >= 9000 || (g.evals[i + 1].mate != null && g.evals[i + 1].cp * sign > 0)
                    if (had != null && !has) Note("Du hättest hier in ${abs(had)} Zügen matt setzen können.".takeIf { g.me == null || side(i) == g.me } ?: "Der Gegner hat ein Matt in ${abs(had)} verpasst.", Issue.MATE_MISSED) else note
                }
            } }
        }
        val issues = notes.withIndex().filter { g.me == null || side(it.index) == g.me }.mapNotNull { it.value.issue }
        val lesson = issues.groupingBy { it }.eachCount().maxByOrNull { it.value }
            ?.let { " Dein Lernthema: ${it.key.label}, ${it.value} mal. ${it.key.tip}" } ?: ""
        var askAi by remember { mutableStateOf(false) }
        val text = if (skip) "Dein Gegner spielt: ${plain(g.fens[ply - 1], g.moves[ply - 1])}." else if (tag == null) "Schauen wir uns deine Partie an. $color${g.accuracy}$lesson" else buildString {
            val lines = if (opponent) opponentLines(tag) else tag.lines
            // Reihum: erst wenn alle Sätze dran waren, kommt wieder der erste
            val used = (0 until ply - 1).count { g.tags[it] == tag && side(it) == side(ply - 1) }
            append(lines[used % lines.size].format(plain(g.fens[ply - 1], g.moves[ply - 1])))
            best?.let { append(if (opponent) " Besser für ihn wäre: ${plain(g.fens[ply - 1], it)}." else " Besser wäre: ${plain(g.fens[ply - 1], it)}.") }
            val reply = g.evals[ply].best
            if (tag == Tag.BLUNDER && reply != null && reply != "(none)") append(if (opponent) " Du kannst jetzt spielen: ${plain(g.fens[ply], Move(reply, side(ply)))}." else " Jetzt droht: ${plain(g.fens[ply], Move(reply, side(ply)))}.")
        }
        val why = if (tag == null || skip || opponent || tag < Tag.INACC) "" else {
            val reply = g.evals[ply].best?.takeIf { it != "(none)" }?.let { Move(it, side(ply)) }
            Why.explain(g, ply - 1, best, reply, tag == Tag.BLUNDER)
        }
        val full = if (tag == null || skip) text else "$text ${notes.getOrNull(ply - 1)?.text.orEmpty()} $why"
        LaunchedEffect(ply, muted, notes.isEmpty()) { if (muted) voice.stop() else voice.speak(full) }
        val strip = rememberLazyListState()
        LaunchedEffect(ply) { strip.animateScrollToItem(max(0, ply - 3)) }
        val e = g.evals[ply]
        Column(Modifier.fillMaxSize().safeDrawingPadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // Inhalt scrollt, die Zugtasten bleiben immer unten sichtbar
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.padding(12.dp).heightIn(min = 110.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val mood = when {
                    skip || tag == null -> Mood.NEUTRAL
                    opponent -> when (tag) { Tag.MIST, Tag.BLUNDER -> Mood.HAPPY; Tag.BEST -> Mood.THINKING; else -> Mood.NEUTRAL }
                    else -> when (tag) { Tag.BEST, Tag.GREAT -> Mood.HAPPY; Tag.INACC -> Mood.THINKING; Tag.MIST, Tag.BLUNDER -> Mood.SHOCKED; else -> Mood.NEUTRAL }
                }
                CoachFigure(figure, mood, ply, voice.speaking, voice::loudness, Modifier.size(88.dp))
                Surface(Modifier.weight(1f).clickable { muted = !muted }, shape = RoundedCornerShape(4.dp, 18.dp, 18.dp, 18.dp), color = Color(0xFFF1F4FA), contentColor = Color(0xFF151A26)) {
                    Column(Modifier.heightIn(max = 170.dp).verticalScroll(remember(ply) { ScrollState(0) }).padding(12.dp)) {
                        Text("${figure.label} ${if (muted) "🔇" else "🔊"}", fontWeight = FontWeight.Bold, color = tag?.takeUnless { skip }?.color ?: Color(0xFF3D5A99))
                        Text(full)
                    }
                }
            }
            LinearProgressIndicator(progress = { (win(e.cp) / 100).toFloat() }, Modifier.fillMaxWidth().height(10.dp), color = Color.White, trackColor = Color.Black)
            ChessBoard(g, if (skip) null else tag, best)
            Text(e.mate?.let { "Matt in ${abs(it)}" } ?: "Bewertung %+.2f".format(e.cp / 100.0), Modifier.padding(horizontal = 12.dp))
            OutlinedButton({ askAi = true }, Modifier.fillMaxWidth().padding(horizontal = 12.dp)) { Text("KI-Coach fragen") }
            OutlinedButton({ learning = true }, Modifier.fillMaxWidth().padding(horizontal = 12.dp), enabled = mistakes.isNotEmpty()) {
                Text(if (mistakes.isEmpty()) "Keine Fehler zum Üben" else "Aus Fehlern lernen (${mistakes.size})")
            }
            if (askAi) ModalBottomSheet({ askAi = false }) { AiSheet(prompt(g)) }
            LazyRow(state = strip, contentPadding = PaddingValues(horizontal = 12.dp)) {
                itemsIndexed(g.sans) { i, s ->
                    Text("${if (i % 2 == 0) "${i / 2 + 1}. " else ""}$s ${if (hidden(i)) "" else g.tags[i].symbol}",
                        Modifier.clip(RoundedCornerShape(6.dp)).background(if (ply == i + 1) Color(0xFF3A4563) else Color.Transparent).clickable { ply = i + 1 }.padding(8.dp), color = if (hidden(i)) MaterialTheme.colorScheme.onBackground else g.tags[i].color)
                }
            }
            }
            Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf<Pair<String, () -> Unit>>("⇅" to { flipped = !flipped }, "⏮" to { ply = 0 }, "◀" to { ply = max(0, ply - 1) },
                    "▶" to { ply = min(g.moves.size, ply + 1) }, "⏭" to { ply = g.moves.size }).forEach { (label, action) ->
                    FilledTonalButton(action, Modifier.weight(1f).height(56.dp), shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(0.dp)) { Text(label, fontSize = 22.sp) }
                }
            }
        }
    }

    private fun prompt(g: Game): String {
        val moves = g.sans.mapIndexed { i, m -> (if (i % 2 == 0) "${i / 2 + 1}. " else "") + m + g.tags[i].symbol.takeIf { g.tags[i] >= Tag.INACC && (rateOpponent || g.me == null || side(i) == g.me) }.orEmpty() }.joinToString(" ")
        val color = when (g.me) { Side.WHITE -> "Ich habe Weiß gespielt."; Side.BLACK -> "Ich habe Schwarz gespielt."; else -> "" }
        val current = if (ply > 0) "\nErkläre besonders die Stellung nach Halbzug $ply (FEN: ${g.fens[ply]})." else ""
        return "Du bist mein Schachcoach. Antworte auf Deutsch und einfach. $color Erkläre meine wichtigsten Fehler, warum sie Fehler waren und was ich üben soll. " +
            "Die Zeichen ?!, ? und ?? stammen von Stockfish.$current\n\nPartie: $moves"
    }

    @Composable
    private fun AiSheet(text: String) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Der Text wird kopiert. Falls das Feld leer ist: lange drücken und einfügen.")
            listOf(
                Triple("Gemini", "com.google.android.apps.bard", "https://gemini.google.com/app"),
                Triple("ChatGPT", "com.openai.chatgpt", "https://chatgpt.com/"),
                Triple("Claude", "com.anthropic.claude", "https://claude.ai/new")
            ).forEach { (label, pkg, url) ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ open(text, Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).setPackage(pkg)) }, Modifier.weight(1f)) { Text("$label App") }
                    OutlinedButton({ open(text, Intent(Intent.ACTION_VIEW, Uri.parse(url))) }, Modifier.weight(1f)) { Text("$label Web") }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    private fun open(text: String, intent: Intent) {
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("ZugCheck", text))
        voice.stop()
        try { startActivity(intent) } catch (e: Exception) { Toast.makeText(this, "Nicht installiert. Text ist kopiert.", Toast.LENGTH_LONG).show() }
    }

    @Composable
    private fun Learn(g: Game, mistakes: List<Int>, exit: () -> Unit) {
        BackHandler { voice.stop(); exit() }
        var n by remember { mutableStateOf(0) }
        var selected by remember(n) { mutableStateOf<Square?>(null) }
        var solved by remember(n) { mutableStateOf(false) }
        var feedback by remember(n) { mutableStateOf("") }
        val i = mistakes[n]
        val best = Move(g.evals[i].best!!, side(i))
        LaunchedEffect(n) { ply = i; if (g.me == null) flipped = side(i) == Side.BLACK }
        val color = if (side(i) == Side.WHITE) "Weiß" else "Schwarz"
        val text = feedback.ifEmpty { "Fehler ${n + 1} von ${mistakes.size}. Du hast hier ${plain(g.fens[i], g.moves[i])} gespielt. Finde einen besseren Zug für $color!" }
        LaunchedEffect(text) { if (!muted) voice.speak(text) }

        fun tap(sq: Square) {
            if (solved) return
            val board = Board().apply { loadFromFen(g.fens[i]) }
            val piece = board.getPiece(sq)
            val from = selected
            if (piece != Piece.NONE && piece.pieceSide == side(i)) { selected = sq; return }
            if (from == null) return
            val move = board.legalMoves().firstOrNull { it.from == from && it.to == sq } ?: return
            selected = null
            val mates = board.legalMoves().filter { it.from == from && it.to == sq }.any { m -> Board().apply { loadFromFen(g.fens[i]); doMove(m) }.isMated }
            if ((move.from == best.from && move.to == best.to) || mates) { solved = true; feedback = listOf("Richtig! %s ist der beste Zug.", "Genau so: %s!", "Treffer! %s sitzt.", "Super gefunden: %s.", "Jawohl, %s war gesucht.", "Stark verbessert: %s.")[n % 6].format(plain(g.fens[i], best)) }
            else feedback = listOf("%s ist es noch nicht. Versuch es nochmal.", "Fast, aber %s reicht nicht.", "Nein, %s ist es nicht. Schau nochmal hin.", "%s löst das Problem nicht. Neuer Versuch!", "Überleg weiter, %s ist nicht der Zug.").random().format(plain(g.fens[i], move))
        }

        Column(Modifier.fillMaxSize().safeDrawingPadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(text, Modifier.padding(12.dp).heightIn(min = 80.dp), color = MaterialTheme.colorScheme.onBackground)
                if (ply == i) ChessBoard(g, null, if (solved) best else null, selected, ::tap)
            }
            Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(exit, Modifier.weight(1f)) { Text("Zurück") }
                OutlinedButton({ solved = true; selected = null; feedback = "Die Lösung: ${plain(g.fens[i], best)}." }, Modifier.weight(1f), enabled = !solved) { Text("Lösung") }
                Button({ if (n < mistakes.lastIndex) n++ else exit() }, Modifier.weight(1f)) { Text(if (n < mistakes.lastIndex) "Weiter" else "Fertig") }
            }
        }
    }

    @Composable
    private fun ChessBoard(g: Game, tag: Tag?, best: Move?, selected: Square? = null, onTap: ((Square) -> Unit)? = null) {
        val board = Board().apply { loadFromFen(g.fens[ply]) }
        val last = g.moves.getOrNull(ply - 1)
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f)) {
            val cell = maxWidth / 8
            fun col(i: Int) = if (flipped) 7 - i % 8 else i % 8
            fun row(i: Int) = if (flipped) i / 8 else 7 - i / 8
            for (i in 0..63) {
                val sq = Square.squareAt(i)
                Box(Modifier.offset(cell * col(i), cell * row(i)).size(cell).background(if ((i / 8 + i % 8) % 2 == 0) Color(0xFF6F87A8) else Color(0xFFDFE6EE))
                    .background(if (onTap == null && (sq == last?.from || sq == last?.to)) Color(0x77FFD84D) else if (sq == selected) Color(0x9919C37D) else Color.Transparent)
                    .clickable(enabled = onTap != null) { onTap?.invoke(sq) }) {
                    val piece = board.getPiece(sq)
                    if (piece != Piece.NONE) {
                        val f = piece.fenSymbol
                        val id = resources.getIdentifier((if (f[0].isUpperCase()) "w" else "b") + f.lowercase(), "drawable", packageName)
                        Image(painterResource(id), f, Modifier.fillMaxSize())
                    }
                    val label = sq.value().lowercase()
                    if (col(i) == 0) Text(label.substring(1), Modifier.align(Alignment.TopStart).padding(start = 2.dp), color = Color(0xFF151A26), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    if (row(i) == 7) Text(label.substring(0, 1), Modifier.align(Alignment.BottomEnd).padding(end = 2.dp), color = Color(0xFF151A26), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (best != null) Canvas(Modifier.fillMaxSize()) {
                val s = size.width / 8
                fun center(sq: Square) = Offset((col(sq.ordinal) + .5f) * s, (row(sq.ordinal) + .5f) * s)
                drawLine(Color(0xCC19C37D), center(best.from), center(best.to), s / 7)
                drawCircle(Color(0xCC19C37D), s / 5, center(best.to))
            }
            if (tag != null && last != null) Box(Modifier.offset(cell * col(last.to.ordinal) + cell * 0.6f, cell * row(last.to.ordinal)).size(cell * 0.4f).clip(CircleShape).background(tag.color), Alignment.Center) {
                Text(tag.symbol, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    private fun load(name: String) {
        if (name.isEmpty()) return
        status = "Lade …"
        thread {
            try {
                fun get(url: String) = JSONObject(URL(url).openConnection().apply { setRequestProperty("User-Agent", "ZugCheck") }.getInputStream().bufferedReader().readText())
                val archives = get("https://api.chess.com/pub/player/$name/games/archives").getJSONArray("archives")
                val all = get(archives.getString(archives.length() - 1)).getJSONArray("games")
                val list = (all.length() - 1 downTo 0).map { all.getJSONObject(it) }.filter { it.optString("rules") == "chess" && it.has("pgn") }.take(15).map {
                    val w = it.getJSONObject("white").getString("username"); val b = it.getJSONObject("black").getString("username")
                    Online("$w – $b  (${it.getString("time_class")})", it.getString("pgn"))
                }
                runOnUiThread { online = list; status = "" }
            } catch (e: Exception) { runOnUiThread { status = "Laden fehlgeschlagen: ${e.message}" } }
        }
    }

    private fun loadLichess(name: String) {
        if (name.isEmpty()) return
        status = "Lade …"
        thread {
            try {
                val url = "https://lichess.org/api/games/user/${Uri.encode(name)}?max=15&pgnInJson=true"
                val lines = URL(url).openConnection().apply {
                    setRequestProperty("User-Agent", "ZugCheck")
                    setRequestProperty("Accept", "application/x-ndjson")
                }.getInputStream().bufferedReader().readLines()
                val list = lines.filter { it.isNotBlank() }.map { JSONObject(it) }
                    .filter { it.optString("variant") == "standard" && it.has("pgn") }
                    .map {
                        fun player(c: String) = it.getJSONObject("players").getJSONObject(c).optJSONObject("user")?.optString("name") ?: "Computer/Anonym"
                        Online("${player("white")} – ${player("black")}  (${it.optString("speed")})", it.getString("pgn"))
                    }
                runOnUiThread { online = list; status = if (list.isEmpty()) "Keine Partien gefunden" else "" }
            } catch (e: Exception) { runOnUiThread { status = "Laden fehlgeschlagen: ${e.message}" } }
        }
    }

    private fun cancelAnalysis() {
        stopRequest.set(true)
        status = "Analyse wird beendet …"
        running?.close() // unterbricht auch den laufenden Zug
    }

    private fun review(text: String) {
        if (busy) return
        val stop = AtomicBoolean(false)
        stopRequest = stop
        val previous = online
        busy = true; status = "Analysiere …"; online = emptyList()
        val d = depth
        val me = listOf("user", "lichessUser").firstNotNullOfOrNull { mySide(text, getPreferences(MODE_PRIVATE).getString(it, "") ?: "") }
        thread {
            var engine: Engine? = null
            try {
                val body = text.lines().filterNot { it.startsWith("[") }.joinToString(" ")
                    .replace(Regex("\\{[^}]*\\}|\\([^)]*\\)|\\$\\d+|\\d+\\.+|1-0|0-1|1/2-1/2|\\*|[!?]"), " ").trim().replace(Regex("\\s+"), " ")
                val moves = MoveList().apply { loadFromSan(body) }.toList()
                require(moves.isNotEmpty()) { "Keine Züge gefunden" }
                val board = Board(); val fens = mutableListOf(board.fen)
                moves.forEach { board.doMove(it); fens.add(board.fen) }
                engine = Engine(applicationInfo.nativeLibraryDir + "/libstockfish.so")
                running = engine
                val evals = fens.mapIndexed { i, fen ->
                    check(!stop.get())
                    runOnUiThread { if (!stop.get()) status = "Analysiere ${i + 1}/${fens.size} …" }
                    val b = Board().apply { loadFromFen(fen) }
                    val sign = if (b.sideToMove == Side.WHITE) 1 else -1
                    when { b.isMated -> Eval(-10000 * sign); b.isStaleMate -> Eval(0); else -> engine.analyse(fen, d, sign) }
                }
                val acc = listOf(mutableListOf<Double>(), mutableListOf())
                val tags = moves.mapIndexed { i, m ->
                    val loss = max(0.0, (win(evals[i].cp) - win(evals[i + 1].cp)) * if (i % 2 == 0) 1 else -1)
                    val best = m.toString() == evals[i].best
                    acc[i % 2].add(if (best) 100.0 else (103.17 * exp(-0.04354 * loss) - 3.17).coerceIn(0.0, 100.0))
                    when { best -> Tag.BEST; loss < 2 -> Tag.GREAT; loss < 5 -> Tag.GOOD; loss < 10 -> Tag.INACC; loss < 20 -> Tag.MIST; else -> Tag.BLUNDER }
                }
                val sans = moves.indices.map { san(fens[it], moves[it]) }
                fun avg(l: List<Double>) = if (l.isEmpty()) "–" else "${l.average().roundToInt()} Prozent"
                val result = Game(moves, sans, fens, evals, tags, if (rateOpponent || me == null) "Genauigkeit: Weiß ${avg(acc[0])}, Schwarz ${avg(acc[1])}." else "Deine Genauigkeit: ${avg(acc[if (me == Side.WHITE) 0 else 1])}.", me)
                runOnUiThread { if (stop.get()) { status = "Analyse beendet."; online = previous } else { flipped = me == Side.BLACK; ply = 0; game = result; status = "" } }
            } catch (e: Exception) { runOnUiThread { if (stop.get()) { status = "Analyse beendet."; online = previous } else status = "Fehler: ${e.message}" } }
            finally { running = null; engine?.close(); runOnUiThread { busy = false } }
        }
    }
}
