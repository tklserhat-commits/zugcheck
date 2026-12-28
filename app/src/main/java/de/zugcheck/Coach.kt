package de.zugcheck

import com.github.bhlangonijr.chesslib.*
import com.github.bhlangonijr.chesslib.move.Move

enum class Issue(val label: String, val tip: String) {
    MATE_ALLOWED("Matt zugelassen", "Schau vor jedem Zug, welche Schachgebote der Gegner hat."),
    MATE_MISSED("Matt übersehen", "Prüfe immer zuerst alle eigenen Schachgebote."),
    HANGING("Figuren stehen lassen", "Frag dich vor jedem Zug: Ist danach alles gedeckt?"),
    FORK("Gabel zugelassen", "Achte auf Felder, von denen der Gegner zwei Figuren angreift."),
    MISSED("Geschenke übersehen", "Schau nach ungedeckten Figuren beim Gegner."),
    OPENING("Eröffnungsfehler", "Erst Springer und Läufer entwickeln, dann rochieren.")
}
data class Note(val text: String, val issue: Issue? = null)

object Coach {
    private val squares = (0..63).map { Square.squareAt(it) }
    private fun value(p: Piece) = when (p.pieceType) {
        PieceType.PAWN -> 1; PieceType.KNIGHT, PieceType.BISHOP -> 3
        PieceType.ROOK -> 5; PieceType.QUEEN -> 9; else -> 100
    }
    private fun at(b: Board, s: Square) = "${name(b.getPiece(s))} auf ${s.value().lowercase()}"
    private fun load(fen: String) = Board().apply { loadFromFen(fen) }

    // Wertvollste Figur, die die Seite am Zug mit Gewinn schlagen kann
    private fun loose(b: Board): Square? = b.legalMoves().filter { m ->
        val t = b.getPiece(m.to)
        t != Piece.NONE && (b.squareAttackedBy(m.to, b.sideToMove.flip()) == 0L || value(b.getPiece(m.from)) < value(t))
    }.maxByOrNull { value(b.getPiece(it.to)) }?.to

    // Ziele, die die Figur auf "from" gleichzeitig bedroht (Gabel ab zwei)
    private fun targets(b: Board, from: Square): List<Square> {
        val me = b.getPiece(from)
        return squares.filter { t ->
            val p = b.getPiece(t)
            p != Piece.NONE && p.pieceSide != me.pieceSide &&
                b.squareAttackedBy(t, me.pieceSide) and from.bitboard != 0L &&
                (value(p) > value(me) || b.squareAttackedBy(t, p.pieceSide) == 0L)
        }
    }
    private fun safeFork(b: Board, from: Square): List<Square> =
        if (b.legalMoves().any { it.to == from }) emptyList() else targets(b, from).takeIf { it.size >= 2 }.orEmpty()

    fun explain(fen: String, move: Move, best: Move?, reply: Move?, bad: Boolean, ply: Int, history: List<Move>): Note {
        val before = load(fen)
        val after = load(fen).apply { doMove(move) }
        val piece = before.getPiece(move.from)
        val captured = before.getPiece(move.to)
        if (bad) {
            if (reply != null && load(after.fen).apply { doMove(reply) }.isMated)
                return Note("Danach ist sofort Matt möglich.", Issue.MATE_ALLOWED)
            if (best != null) {
                val alt = load(fen).apply { doMove(best) }
                if (alt.isMated) return Note("Hier gab es ein Matt in einem Zug.", Issue.MATE_MISSED)
                val prize = before.getPiece(best.to)
                if (prize != Piece.NONE && before.squareAttackedBy(best.to, prize.pieceSide) == 0L)
                    return Note("Ungedeckt und gratis zu haben war: ${at(before, best.to)}.", Issue.MISSED)
                val fork = safeFork(alt, best.to)
                if (fork.isNotEmpty()) return Note("Mit dem besseren Zug gab es eine Gabel gegen ${fork.take(2).joinToString(" und ") { at(alt, it) }}.", Issue.MISSED)
            }
            val lost = loose(after)
            if (lost != null && value(after.getPiece(lost)) > (if (captured == Piece.NONE) 0 else value(captured)))
                return Note("Jetzt hängt etwas: ${at(after, lost)}.", Issue.HANGING)
            if (reply != null) {
                val next = load(after.fen).apply { doMove(reply) }
                val fork = safeFork(next, reply.to)
                if (fork.isNotEmpty()) return Note("Das erlaubt eine Gabel gegen ${fork.take(2).joinToString(" und ") { at(next, it) }}.", Issue.FORK)
            }
        }
        val castle = piece.pieceType == PieceType.KING && kotlin.math.abs(move.from.ordinal - move.to.ordinal) == 2
        if (ply < 20) {
            if (bad && piece.pieceType == PieceType.QUEEN) return Note("Die Dame kommt früh raus und kann leicht gejagt werden.", Issue.OPENING)
            if (bad && piece.pieceType == PieceType.KING && !castle) return Note("Der König zieht früh, das erschwert die Rochade.", Issue.OPENING)
            if (bad && ply >= 2 && history[ply - 2].to == move.from) return Note("Dieselbe Figur zieht zweimal hintereinander, während andere noch warten.", Issue.OPENING)
        }
        if (!bad) {
            if (castle) return Note("Gut: Der König steht sicherer und der Turm kommt ins Spiel.")
            val fork = safeFork(after, move.to)
            if (fork.isNotEmpty()) return Note("Eine Gabel gegen ${fork.take(2).joinToString(" und ") { at(after, it) }}.")
            if (ply < 20 && (piece.pieceType == PieceType.KNIGHT || piece.pieceType == PieceType.BISHOP) && move.from.value().last() in "18")
                return Note("Eine neue Figur ist entwickelt.")
            if (ply < 12 && piece.pieceType == PieceType.PAWN && move.to.value().lowercase() in listOf("d4", "e4", "d5", "e5"))
                return Note("Das besetzt das Zentrum.")
        }
        return Note("")
    }
}
