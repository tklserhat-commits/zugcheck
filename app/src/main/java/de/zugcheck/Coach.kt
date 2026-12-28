package de.zugcheck

import com.github.bhlangonijr.chesslib.*
import com.github.bhlangonijr.chesslib.move.Move

enum class Issue(val label: String, val tip: String) {
    MATE_ALLOWED("Matt zugelassen", "Schau vor jedem Zug, welche Schachgebote der Gegner hat."),
    MATE_MISSED("Matt übersehen", "Prüfe immer zuerst alle eigenen Schachgebote."),
    HANGING("Figuren stehen lassen", "Frag dich vor jedem Zug: Ist danach alles gedeckt?"),
    FORK("Gabel zugelassen", "Achte auf Felder, von denen der Gegner zwei Figuren angreift."),
    MISSED("Geschenke übersehen", "Schau nach ungedeckten Figuren beim Gegner."),
    PIN("Fesselungen zugelassen", "Stell Figuren nicht in eine Linie vor König oder Dame."),
    COMBO("Kombinationen übersehen", "Rechne alle Schachs und Schläge zwei Züge weiter."),
    STRUCTURE("Schwache Bauern", "Zieh Bauern bedacht, sie können nicht zurück."),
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

    private fun file(s: Square) = s.ordinal % 8
    private fun rank(s: Square) = s.ordinal / 8

    // Eigene Figuren, die vor König oder wertvollerer Figur gefesselt sind
    private fun pins(b: Board, side: Side): List<Pair<Square, Square>> {
        val found = mutableListOf<Pair<Square, Square>>()
        for (from in squares) {
            val p = b.getPiece(from)
            if (p == Piece.NONE || p.pieceSide == side) continue
            val straight = p.pieceType == PieceType.ROOK || p.pieceType == PieceType.QUEEN
            val diagonal = p.pieceType == PieceType.BISHOP || p.pieceType == PieceType.QUEEN
            for ((df, dr) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1, 1 to 1, 1 to -1, -1 to 1, -1 to -1)) {
                if (if (df == 0 || dr == 0) !straight else !diagonal) continue
                var f = file(from) + df; var r = rank(from) + dr
                var first: Square? = null
                while (f in 0..7 && r in 0..7) {
                    val sq = squares[r * 8 + f]
                    val t = b.getPiece(sq)
                    if (t != Piece.NONE) {
                        if (t.pieceSide != side) break
                        val front = first
                        if (front == null) first = sq
                        else {
                            if (value(t) > value(b.getPiece(front)) && value(t) > value(p)) found.add(front to sq)
                            break
                        }
                    }
                    f += df; r += dr
                }
            }
        }
        return found
    }

    // Kurze Materialsuche (Schläge und Schachs), um Kombinationen zu finden
    private fun search(b: Board, depth: Int, alpha: Int, beta: Int): Int {
        val moves = b.legalMoves()
        if (moves.isEmpty()) return if (b.isKingAttacked) -1000 else 0
        val us = b.sideToMove
        var a = alpha
        val material = squares.sumOf { val p = b.getPiece(it); if (p == Piece.NONE || p.pieceType == PieceType.KING) 0 else if (p.pieceSide == us) value(p) else -value(p) }
        if (depth == 0) return material
        val check = b.isKingAttacked
        if (!check) { if (material >= beta) return material; a = maxOf(a, material) }
        for (m in moves.filter { check || b.getPiece(it.to) != Piece.NONE }.sortedByDescending { b.getPiece(it.to).let { p -> if (p == Piece.NONE) 0 else value(p) } }) {
            b.doMove(m)
            val score = -search(b, depth - 1, -beta, -a)
            b.undoMove()
            if (score >= beta) return score
            a = maxOf(a, score)
        }
        return a
    }
    // Materialgewinn, den der Zug für den Ziehenden erzwingt
    private fun gain(fen: String, move: Move): Int {
        val b = load(fen)
        val us = b.sideToMove
        val start = squares.sumOf { val p = b.getPiece(it); if (p == Piece.NONE || p.pieceType == PieceType.KING) 0 else if (p.pieceSide == us) value(p) else -value(p) }
        b.doMove(move)
        return -search(b, 5, -2000, 2000) - start
    }

    private fun pawns(b: Board, side: Side) = squares.filter { val p = b.getPiece(it); p != Piece.NONE && p.pieceType == PieceType.PAWN && p.pieceSide == side }
    private fun doubled(b: Board, side: Side) = pawns(b, side).groupBy { file(it) }.values.sumOf { it.size - 1 }
    private fun isolated(b: Board, side: Side): Int {
        val files = pawns(b, side).map { file(it) }
        return files.count { it - 1 !in files && it + 1 !in files }
    }
    private fun passed(b: Board, s: Square, side: Side) = pawns(b, side.flip()).none {
        kotlin.math.abs(file(it) - file(s)) <= 1 && if (side == Side.WHITE) rank(it) > rank(s) else rank(it) < rank(s)
    }

    private fun strategy(before: Board, after: Board, move: Move, bad: Boolean): Note? {
        val piece = before.getPiece(move.from)
        val side = piece.pieceSide
        if (bad) {
            if (doubled(after, side) > doubled(before, side)) return Note("Dadurch entsteht ein Doppelbauer.", Issue.STRUCTURE)
            if (isolated(after, side) > isolated(before, side)) return Note("Danach steht ein Bauer isoliert, ohne Nachbarn, die ihn decken.", Issue.STRUCTURE)
            val home = if (side == Side.WHITE) 1 else 6
            val king = squares.firstOrNull { after.getPiece(it).let { p -> p != Piece.NONE && p.pieceType == PieceType.KING && p.pieceSide == side } }
            if (piece.pieceType == PieceType.PAWN && king != null && rank(move.from) == home && kotlin.math.abs(file(king) - file(move.from)) <= 1 && file(king) !in 3..4)
                return Note("Das lockert den Bauernschutz vor dem König.", Issue.STRUCTURE)
        } else {
            if (piece.pieceType == PieceType.PAWN && passed(after, move.to, side)) return Note("Das ist ein Freibauer, kein gegnerischer Bauer hält ihn auf.")
            if (piece.pieceType == PieceType.ROOK && squares.none { file(it) == file(move.to) && after.getPiece(it).let { p -> p != Piece.NONE && p.pieceType == PieceType.PAWN } })
                return Note("Der Turm steht jetzt auf einer offenen Linie.")
        }
        return null
    }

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
            val newPin = pins(after, piece.pieceSide).firstOrNull { it !in pins(before, piece.pieceSide) }
            if (newPin != null) return Note("Es entsteht eine Fesselung: ${at(after, newPin.first)} kann schlecht weg, dahinter steht ${at(after, newPin.second)}.", Issue.PIN)
            if (best != null && gain(fen, best) >= 2)
                return Note("Mit dem besseren Zug ließ sich durch eine Kombination Material gewinnen.", Issue.COMBO)
            if (reply != null && gain(after.fen, reply) >= 2)
                return Note("Der Gegner kann jetzt mit einer Kombination Material gewinnen.", Issue.COMBO)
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
        return strategy(before, after, move, bad) ?: Note("")
    }
}
