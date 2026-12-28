package de.zugcheck

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.BackgroundColorSpan
import android.text.style.ClickableSpan
import android.view.View
import android.widget.*
import com.github.bhlangonijr.chesslib.*
import com.github.bhlangonijr.chesslib.move.Move
import com.github.bhlangonijr.chesslib.move.MoveList
import org.json.JSONObject
import java.net.URL
import kotlin.concurrent.thread
import kotlin.math.*

enum class Tag(val symbol: String, val text: String, hex: String) {
    BEST("★", "Bester Zug", "#19A974"), GREAT("✓", "Sehr gut", "#4F9D69"), GOOD("•", "Solide", "#7B8AA8"),
    INACC("?!", "Ungenauigkeit", "#D9A400"), MIST("?", "Fehler", "#E8731A"), BLUNDER("??", "Grober Patzer", "#D6333F");
    val color = Color.parseColor(hex)
}

class MainActivity : Activity() {
    private lateinit var boardView: BoardView
    private lateinit var info: TextView
    private lateinit var moveText: TextView
    private lateinit var user: EditText
    private lateinit var pgn: EditText
    private lateinit var depthChoice: Spinner
    private var moves = listOf<Move>(); private var sans = listOf<String>()
    private var fens = listOf(Board().fen); private var evals = listOf<Eval>(); private var tags = listOf<Tag>()
    private var ply = 0; private var busy = false; private var summary = ""

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(16, 16, 16, 16) }
        fun button(label: String, parent: LinearLayout, action: () -> Unit) = Button(this).also {
            it.text = label; it.isAllCaps = false; it.setOnClickListener { _ -> action() }
            parent.addView(it, if (parent.orientation == LinearLayout.HORIZONTAL) LinearLayout.LayoutParams(0, -2, 1f) else LinearLayout.LayoutParams(-1, -2))
        }
        val prefs = getPreferences(MODE_PRIVATE)
        user = EditText(this).apply { hint = "chess.com Benutzername"; isSingleLine = true; setText(prefs.getString("user", "")) }
        root.addView(user)
        button("Letzte Partien laden", root) { prefs.edit().putString("user", user.text.toString()).apply(); loadGames() }
        pgn = EditText(this).apply { hint = "… oder PGN einfügen"; maxLines = 3 }
        root.addView(pgn)
        depthChoice = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, listOf("Schnell (Tiefe 10)", "Normal (Tiefe 14)", "Gründlich (Tiefe 18)"))
            setSelection(1)
        }
        root.addView(depthChoice)
        button("Partie analysieren", root) { review(pgn.text.toString()) }
        boardView = BoardView(this); root.addView(boardView)
        info = TextView(this).apply { textSize = 16f; setPadding(8, 16, 8, 16) }; root.addView(info)
        val nav = LinearLayout(this); root.addView(nav)
        button("⏮", nav) { go(0) }; button("◀", nav) { go(ply - 1) }; button("▶", nav) { go(ply + 1) }
        button("⏭", nav) { go(moves.size) }; button("⇅", nav) { boardView.flipped = !boardView.flipped; boardView.invalidate() }
        moveText = TextView(this).apply { textSize = 17f; movementMethod = LinkMovementMethod.getInstance() }; root.addView(moveText)
        setContentView(ScrollView(this).apply { addView(root) })
        go(0)
    }

    private fun loadGames() {
        val name = user.text.toString().trim().lowercase()
        if (name.isEmpty()) return
        info.text = "Lade …"
        thread {
            try {
                fun get(url: String) = JSONObject(URL(url).openConnection().apply { setRequestProperty("User-Agent", "ZugCheck") }.getInputStream().bufferedReader().readText())
                val archives = get("https://api.chess.com/pub/player/$name/games/archives").getJSONArray("archives")
                val all = get(archives.getString(archives.length() - 1)).getJSONArray("games")
                val games = (all.length() - 1 downTo 0).map { all.getJSONObject(it) }.filter { it.optString("rules") == "chess" && it.has("pgn") }.take(15)
                val labels = games.map { "${it.getJSONObject("white").getString("username")} – ${it.getJSONObject("black").getString("username")} (${it.getString("time_class")})" }
                runOnUiThread {
                    info.text = ""
                    AlertDialog.Builder(this).setTitle("Partie wählen").setItems(labels.toTypedArray()) { _, i ->
                        boardView.flipped = games[i].getJSONObject("black").getString("username").lowercase() == name
                        review(games[i].getString("pgn"))
                    }.show()
                }
            } catch (e: Exception) { runOnUiThread { info.text = "Laden fehlgeschlagen: ${e.message}" } }
        }
    }

    private fun win(cp: Int) = 100 / (1 + exp(-0.00368208 * cp.coerceIn(-1500, 1500)))
    private fun toSan(fen: String, move: Move) = MoveList(fen).apply { add(move) }.toSanArray()[0]

    private fun review(text: String) {
        if (busy) return
        busy = true; info.text = "Analysiere …"
        val depth = listOf(10, 14, 18)[depthChoice.selectedItemPosition]
        thread {
            var engine: Engine? = null
            try {
                val body = text.lines().filterNot { it.startsWith("[") }.joinToString(" ")
                    .replace(Regex("\\{[^}]*\\}|\\([^)]*\\)|\\$\\d+|\\d+\\.+|1-0|0-1|1/2-1/2|\\*|[!?]"), " ")
                    .trim().replace(Regex("\\s+"), " ")
                val list = MoveList().apply { loadFromSan(body) }.toList()
                require(list.isNotEmpty()) { "Keine Züge gefunden" }
                val board = Board(); val f = mutableListOf(board.fen)
                list.forEach { board.doMove(it); f.add(board.fen) }
                engine = Engine(applicationInfo.nativeLibraryDir + "/libstockfish.so")
                val e = f.mapIndexed { i, fen ->
                    runOnUiThread { info.text = "Analysiere ${i + 1}/${f.size} …" }
                    val b = Board().apply { loadFromFen(fen) }
                    val sign = if (b.sideToMove == Side.WHITE) 1 else -1
                    when {
                        b.isMated -> Eval(-10000 * sign)
                        b.isStaleMate -> Eval(0)
                        else -> engine.analyse(fen, depth, sign)
                    }
                }
                val accuracy = listOf(mutableListOf<Double>(), mutableListOf())
                val t = list.mapIndexed { i, move ->
                    val sign = if (i % 2 == 0) 1 else -1
                    val loss = max(0.0, (win(e[i].cp) - win(e[i + 1].cp)) * sign)
                    val best = move.toString() == e[i].best
                    accuracy[i % 2].add(if (best) 100.0 else (103.17 * exp(-0.04354 * loss) - 3.17).coerceIn(0.0, 100.0))
                    when { best -> Tag.BEST; loss < 2 -> Tag.GREAT; loss < 5 -> Tag.GOOD; loss < 10 -> Tag.INACC; loss < 20 -> Tag.MIST; else -> Tag.BLUNDER }
                }
                val s = list.indices.map { toSan(f[it], list[it]) }
                fun avg(l: List<Double>) = if (l.isEmpty()) "–" else "%.1f %%".format(l.average())
                runOnUiThread {
                    moves = list; sans = s; fens = f; evals = e; tags = t
                    summary = "Genauigkeit: Weiß ${avg(accuracy[0])}, Schwarz ${avg(accuracy[1])}"
                    go(0)
                }
            } catch (e: Exception) { runOnUiThread { info.text = "Fehler: ${e.message}" } }
            finally { engine?.close(); runOnUiThread { busy = false } }
        }
    }

    private fun go(target: Int) {
        ply = target.coerceIn(0, moves.size)
        val tag = if (ply > 0) tags[ply - 1] else null
        val best = if (ply > 0 && tag != Tag.BEST) evals[ply - 1].best?.let { Move(it, if (ply % 2 == 1) Side.WHITE else Side.BLACK) } else null
        boardView.board = Board().apply { loadFromFen(fens[ply]) }
        boardView.last = moves.getOrNull(ply - 1); boardView.best = best; boardView.tag = tag
        boardView.share = if (evals.isEmpty()) 0.5f else (win(evals[ply].cp) / 100).toFloat()
        boardView.invalidate()
        info.text = if (tag == null) summary.ifEmpty { "Lade eine Partie, dann geht’s los." } else {
            val e = evals[ply]
            val score = e.mate?.let { "Matt in ${abs(it)}" } ?: if (abs(e.cp) >= 10000) "Matt" else "%.2f".format(e.cp / 100.0)
            "${sans[ply - 1]}: ${tag.text} ($score)." + (best?.let { " Stärker war ${toSan(fens[ply - 1], it)}." } ?: "") +
                (e.best?.takeIf { tag == Tag.BLUNDER && it != "(none)" }?.let { " Jetzt droht ${toSan(fens[ply], Move(it, if (ply % 2 == 0) Side.WHITE else Side.BLACK))}." } ?: "")
        }
        val text = SpannableStringBuilder()
        sans.forEachIndexed { i, san ->
            if (i % 2 == 0) text.append("${i / 2 + 1}. ")
            val start = text.length
            text.append("$san ${tags[i].symbol}")
            text.setSpan(object : ClickableSpan() {
                override fun onClick(widget: View) { if (!busy) go(i + 1) }
                override fun updateDrawState(ds: TextPaint) { ds.color = tags[i].color }
            }, start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (i + 1 == ply) text.setSpan(BackgroundColorSpan(0x55888888), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.append("   ")
        }
        moveText.text = text
    }
}
