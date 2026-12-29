package de.zugcheck

import com.github.bhlangonijr.chesslib.*
import com.github.bhlangonijr.chesslib.move.Move

/** Erklärt bei einem Fehler, was er bewirkt und was der bessere Zug gebracht hätte. */
object Why {
    private val squares = (0..63).map { Square.squareAt(it) }
    private fun load(fen: String) = Board().apply { loadFromFen(fen) }
    private fun value(p: Piece) = when (p.pieceType) {
        PieceType.PAWN -> 1; PieceType.KNIGHT, PieceType.BISHOP -> 3
        PieceType.ROOK -> 5; PieceType.QUEEN -> 9; else -> 100
    }
    private fun acc(p: Piece) = when (p.pieceType) {
        PieceType.QUEEN -> "die Dame"; PieceType.PAWN -> "den Bauern"; else -> "den ${name(p)}"
    }

    // Figur wird angegriffen und ist ungedeckt oder wertvoller als ein Angreifer
    private fun threatened(b: Board, s: Square): Boolean {
        val p = b.getPiece(s)
        if (p == Piece.NONE) return false
        val attackers = b.squareAttackedBy(s, p.pieceSide.flip())
        if (attackers == 0L) return false
        return b.squareAttackedBy(s, p.pieceSide) == 0L ||
            squares.any { it.bitboard and attackers != 0L && value(b.getPiece(it)) < value(p) }
    }

    // Wirkung eines Zugs als Satzteile: Verb, Ergänzung, Nachsatz
    private fun effects(fen: String, move: Move, ply: Int): List<Triple<String, String, String>> {
        val before = load(fen)
        val after = load(fen).apply { doMove(move) }
        val piece = before.getPiece(move.from)
        val target = before.getPiece(move.to)
        val side = piece.pieceSide
        if (after.isMated) return listOf(Triple("setzt", "", "matt"))
        val found = mutableListOf<Triple<String, String, String>>()
        if (target != Piece.NONE) {
            if (before.squareAttackedBy(move.to, target.pieceSide) == 0L || value(target) > value(piece)) found.add(Triple("gewinnt", acc(target), ""))
            else found.add(Triple("tauscht", acc(target), "ab"))
        }
        if (after.isKingAttacked) found.add(Triple("gibt", "", "Schach"))
        val castle = piece.pieceType == PieceType.KING && kotlin.math.abs(move.from.ordinal - move.to.ordinal) == 2
        if (castle) found.add(Triple("bringt", "den König", "in Sicherheit"))
        if (piece.pieceType != PieceType.KING && threatened(before, move.from) && !threatened(after, move.to))
            found.add(Triple("bringt", acc(piece), "in Sicherheit"))
        squares.filter { s ->
            val p = before.getPiece(s)
            s != move.from && p != Piece.NONE && p.pieceSide == side && p.pieceType != PieceType.KING && threatened(before, s) && !threatened(after, s)
        }.maxByOrNull { value(before.getPiece(it)) }?.let { found.add(Triple("deckt", "${acc(before.getPiece(it))} auf ${it.value().lowercase()}", "")) }
        squares.filter { s ->
            val p = after.getPiece(s)
            p != Piece.NONE && p.pieceSide != side && p.pieceType != PieceType.KING && threatened(after, s) && !threatened(before, s)
        }.maxByOrNull { value(after.getPiece(it)) }?.let { found.add(Triple("greift", "${acc(after.getPiece(it))} auf ${it.value().lowercase()}", "an")) }
        if (ply < 20 && (piece.pieceType == PieceType.KNIGHT || piece.pieceType == PieceType.BISHOP) && move.from.value().last() in "18")
            found.add(Triple("entwickelt", acc(piece), ""))
        if (ply < 16 && piece.pieceType == PieceType.PAWN && move.to.value().lowercase() in listOf("d4", "e4", "d5", "e5"))
            found.add(Triple("besetzt", "die Mitte", ""))
        return found.take(2)
    }

    private fun join(vararg parts: String) = parts.filter { it.isNotEmpty() }.joinToString(" ")

    // Lage aus Sicht des Ziehenden, von -2 (klar schlechter) bis 2 (klar besser)
    private fun level(cp: Int) = when { cp > 150 -> 2; cp > 50 -> 1; cp >= -50 -> 0; cp >= -150 -> -1; else -> -2 }
    private fun standing(level: Int, verb: String) = when (level) {
        2 -> "$verb du klar besser"; 1 -> "$verb du etwas besser"; 0 -> "$verb du ausgeglichen"
        -1 -> "$verb der Gegner etwas besser"; else -> "$verb der Gegner klar besser"
    }

    fun explain(g: Game, i: Int, best: Move?, reply: Move?, threatSaid: Boolean): String {
        val text = mutableListOf<String>()
        val sign = if (i % 2 == 0) 1 else -1
        val old = level(g.evals[i].cp * sign)
        val new = level(g.evals[i + 1].cp * sign)
        if (new < old) text.add("Vorher ${standing(old, if (old < 0) "stand" else "standest")}, jetzt ${standing(new, if (new < 0) "steht" else "stehst")}.")
        if (reply != null) {
            val effect = effects(g.fens[i + 1], reply, i + 1).firstOrNull()?.let { join(it.first, "er", it.second, it.third) }
            // Beim Patzer wurde die Antwort schon mit „Jetzt droht“ genannt
            if (!threatSaid) text.add("Die beste Antwort des Gegners ist ${plain(g.fens[i + 1], reply)}" + (effect?.let { ", damit $it." } ?: "."))
            else if (effect != null) text.add("Damit $effect.")
        }
        if (best != null) {
            val gains = effects(g.fens[i], best, i).joinToString(" und ") { join(it.first, it.second, it.third) }
            text.add(if (gains.isEmpty()) "Der bessere Zug hält deine Stellung laut Stockfish stabiler." else "Der bessere Zug $gains.")
        }
        return text.joinToString(" ")
    }
}
