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

    private fun strategy(before: Board, after: Board, move: Move, bad: Boolean, ply: Int): Note? {
        val piece = before.getPiece(move.from)
        val side = piece.pieceSide
        if (bad) {
            if (doubled(after, side) > doubled(before, side)) return Note("Dadurch entsteht ein Doppelbauer.", Issue.STRUCTURE)
            if (isolated(after, side) > isolated(before, side)) return Note(pick(ply, "Danach steht ein Bauer isoliert, ohne Nachbarn, die ihn decken.", "Ein Bauer verliert seine Nachbarn und wird schwach.", "So entsteht ein Einzelgänger unter den Bauern."), Issue.STRUCTURE)
            val home = if (side == Side.WHITE) 1 else 6
            val king = squares.firstOrNull { after.getPiece(it).let { p -> p != Piece.NONE && p.pieceType == PieceType.KING && p.pieceSide == side } }
            if (piece.pieceType == PieceType.PAWN && king != null && rank(move.from) == home && kotlin.math.abs(file(king) - file(move.from)) <= 1 && file(king) !in 3..4)
                return Note(pick(ply, "Das lockert den Bauernschutz vor dem König.", "Der König bekommt dadurch weniger Deckung.", "Vor dem König entsteht eine Lücke."), Issue.STRUCTURE)
        } else {
            if (piece.pieceType == PieceType.PAWN && passed(after, move.to, side)) return Note("Das ist ein Freibauer, kein gegnerischer Bauer hält ihn auf.")
            if (piece.pieceType == PieceType.ROOK && squares.none { file(it) == file(move.to) && after.getPiece(it).let { p -> p != Piece.NONE && p.pieceType == PieceType.PAWN } })
                return Note("Der Turm steht jetzt auf einer offenen Linie.")
        }
        return null
    }

    private fun pick(n: Int, vararg texts: String) = texts[(n / 2) % texts.size]

    private val center = listOf("Die Mitte ist jetzt fester im Griff.", "Ein Bauer in der Mitte nimmt wichtige Felder weg.", "So wird Raum gewonnen.", "Wer die Mitte hat, hat mehr Möglichkeiten.", "Dahinter können sich die Figuren gut aufstellen.", "Ein klassischer Griff nach dem Zentrum.", "Das ist ein Anspruch auf die Brettmitte.", "Von hier aus kontrolliert der Bauer zwei wichtige Felder.")
    private val remarks = mapOf(
        PieceType.PAWN to listOf("Ein Bauer geht seinen Weg.", "Ein kleiner Schritt mit Wirkung.", "Der Bauer schafft Platz für die Figuren dahinter.", "Damit werden neue Felder kontrolliert.", "Die Bauernkette bekommt eine neue Form.", "So bekommt eine Figur im Hintergrund mehr Luft.", "Raumgewinn, Stück für Stück.", "Dieser Bauer nimmt dem Gegner ein Feld weg.", "Ein nützlicher Zug, der die Stellung ordnet.", "Jetzt wird langsam Druck aufgebaut.", "Bauernzüge prägen die ganze Partie, dieser auch.", "Das Gelände wird abgesteckt.", "Eine Linie oder Diagonale kann sich nun öffnen.", "Der Bauer rückt vor und wird zum Vorposten.", "Damit ändert sich, welche Felder sicher sind.", "Ein Zug für die Struktur.", "Schritt nach vorn, aber mit Bedacht.", "Hier wird ein Fundament gelegt.", "Der Plan auf diesem Flügel nimmt Gestalt an.", "Gegnerische Figuren haben jetzt weniger Auswahl.", "Ein stiller Zug, der später wichtig werden kann.", "Ein Bauer meldet sich zu Wort.", "Die Stellung wird hier neu geformt.", "Der Weg nach vorn ist eingeschlagen.", "Auch kleine Figuren machen große Pläne.", "Jetzt verschiebt sich das Gleichgewicht der Felder.", "Ein Baustein für die weitere Partie.", "Der Bauer setzt ein Zeichen.", "Zurück geht es für ihn nicht mehr.", "So wird die Linie der Bauern verschoben.", "Bauern sind die Mauern der Stellung.", "Ein Feld weiter, ein neuer Plan.", "Das verändert die Form der Partie.", "Der Fußsoldat rückt aus.", "Klein, aber nicht zu unterschätzen.", "Jeder Bauer zählt.", "Die Front verschiebt sich.", "Ein Bauernzug will gut bedacht sein.", "Hier entsteht neuer Raum.", "Der Bauer nimmt Stellung.", "Ein Feld wird frei, ein anderes besetzt.", "Die Kette der Bauern arbeitet.", "Vorwärts, Schritt für Schritt.", "Ein weiterer Zug im Stellungsspiel.", "Die Grenzen werden neu gezogen.", "Der Bauer schiebt sich nach vorn.", "Damit bekommt die Stellung Kontur.", "Das beeinflusst die Wege der Figuren.", "Ein bescheidener Zug mit Folgen.", "Im Endspiel können Bauern alles entscheiden.", "Am Ziel wartet die Umwandlung.", "Der Bauer beginnt zu drängen.", "Ein Zug aus der zweiten Reihe der Planung.", "So wird das Spielfeld sortiert.", "Der Bauer hält die Stellung.", "Ein neuer Stützpunkt kann entstehen.", "Die Felder dahinter verdienen Aufmerksamkeit.", "Auch diagonal wirkt dieser Bauer.", "Er schlägt schräg und geht gerade.", "Ein Bauer mit Auftrag."),
        PieceType.KNIGHT to listOf("Der Springer sucht sich ein neues Sprungbrett.", "Springer stehen in der Mitte besser als am Rand.", "Von dort aus sind neue Gabelfelder in Reichweite.", "Das Pferd wird aktiv.", "Ein typisches Springermanöver.", "Der Springer wechselt den Einsatzort.", "Er kann auch über andere Figuren hinweg wirken.", "Jetzt schaut der Springer auf andere Felder.", "So verbessert man Schritt für Schritt eine Figur.", "Ein beweglicher Helfer geht in Stellung.", "Auf zu neuen Feldern.", "Der Sprung verändert das Bild.", "Ein Springer liebt feste Vorposten.", "Seine Wege sind für viele schwer zu sehen.", "Er wechselt mit dem Sprung die Feldfarbe.", "In geschlossenen Stellungen ist er besonders nützlich.", "Das Pferd trabt weiter.", "Er nimmt neue Ziele ins Visier.", "Ein Umweg kann für den Springer lohnen.", "Von hier sind weitere Sprünge möglich.", "Ein Springer braucht Nähe zum Geschehen.", "Der Reiter rückt um.", "Er kann von dort verteidigen und angreifen.", "Acht Zielfelder hat er nur fern vom Rand.", "Der Springer bleibt in Bewegung.", "Eine neue Position für den Trickser.", "Er sucht den passenden Stützpunkt.", "Mit ihm lässt sich überraschen.", "Der Sprung bringt frischen Wind.", "Das Pferd nimmt eine neue Aufgabe an.", "Hopp, weiter geht die Reise.", "Der Springer denkt um die Ecke.", "Sein Weg ist nie gerade.", "Ein neuer Ausgangspunkt für das Pferd.", "Er springt in Position.", "Die Sprungfelder haben sich geändert.", "Ein Ritter auf Erkundung.", "Er tastet sich an Ziele heran.", "Am Rand hat er weniger Felder.", "Der Springer sortiert sich um.", "Kurze Wege sind seine Welt.", "Er bringt Leben ins Getümmel.", "Aus der Nähe ist er gefährlich.", "Ein Satz nach Art des Springers.", "Er sucht ein festes Zuhause.", "Von Bauern gedeckt steht er gern.", "Die Reise des Springers geht weiter.", "Er bleibt ein unberechenbarer Helfer.", "Das Ross wechselt die Stellung.", "Ein Sprung mit Absicht.", "Er prüft neue Möglichkeiten.", "Der Springer reiht sich neu ein.", "Manchmal braucht er mehrere Züge zum Ziel.", "Ein Zwischenhalt auf dem Weg.", "Er schaut jetzt in acht Richtungen oder weniger.", "Figuren im Weg stören ihn nicht.", "Der Springer zeigt Initiative.", "Er hüpft an eine neue Stelle.", "Das Pferd wird umgesattelt.", "Ein Springer mit neuem Auftrag."),
        PieceType.BISHOP to listOf("Der Läufer sucht eine gute Diagonale.", "Lange Diagonalen sind die Stärke dieser Figur.", "Von hier wirkt er weit in die Stellung.", "Der Läufer wechselt die Blickrichtung.", "So bekommt er mehr Spielraum.", "Ein Läufer aus der Ferne kann sehr unangenehm sein.", "Er bleibt auf seiner Farbe und nutzt sie.", "Eine neue Schräge wird besetzt.", "Die Figur steht nun bereit.", "Fernwirkung, das kann der Läufer gut.", "Die Diagonale ist sein Zuhause.", "In offenen Stellungen blüht er auf.", "Er sieht weiter, wenn keine Bauern im Weg sind.", "Zwei Läufer zusammen sind oft sehr stark.", "Der Läufer rückt um.", "Ein Blick quer über das Brett.", "Er sucht sich ein neues Ziel.", "Von hier kann er auch verteidigen.", "Die Schrägen werden neu verteilt.", "Ein Läufer braucht freie Bahn.", "Er gleitet auf ein anderes Feld.", "Damit ändert sich sein Wirkungskreis.", "Der Läufer meldet sich an.", "Ein eleganter Schritt zur Seite.", "Er kann gegnerische Figuren aus der Ferne beobachten.", "Seine Stärke ist die Reichweite.", "Jetzt arbeitet er aus neuer Richtung.", "Der Läufer hält Ausschau.", "Auf der anderen Feldfarbe braucht er Hilfe.", "Eine neue Linie des Angriffs ist denkbar.", "Schräg denken, schräg ziehen.", "Der Läufer findet eine neue Bahn.", "Er bleibt seiner Farbe treu.", "Aus der Ecke kann er weit wirken.", "Die Diagonale will genutzt werden.", "Ein Läuferzug mit Weitblick.", "Er gleitet an seinen Platz.", "Bauern können ihn ein- oder ausbremsen.", "Er sucht freie Sicht.", "Der Läufer stellt sich quer.", "Von dort lässt sich Druck aufbauen.", "Seine Wege kreuzen das Brett.", "Er nimmt eine neue Schräge ins Visier.", "Ein stiller Beobachter rückt um.", "Der Läufer verändert seine Aufgabe.", "Freie Diagonalen machen ihn stark.", "Hinter eigenen Bauern wird es eng für ihn.", "Er kann schnell die Seite wechseln.", "Der Läufer positioniert sich.", "Ein Schritt auf der Schräge.", "Er arbeitet aus dem Hintergrund.", "Die Sichtlinie ist neu.", "Er deckt jetzt andere Felder.", "Der Läufer sucht Einfluss.", "Weite Züge sind seine Spezialität.", "Er hat eine neue Route gewählt.", "Ein Läufer in Bewegung.", "Die Figur richtet sich aus.", "Er bringt Spannung auf die Diagonale.", "Ein Läufer mit neuem Standpunkt."),
        PieceType.ROOK to listOf("Der Turm sucht eine freie Linie.", "Türme lieben offene Wege.", "So kommt die schwere Figur ins Spiel.", "Der Turm stellt sich für später auf.", "Auf der richtigen Linie ist er sehr stark.", "Zwei verbundene Türme wären ein gutes Ziel.", "Er deckt jetzt andere Felder.", "Der Turm wird umgruppiert.", "Der Turm rollt an seinen Platz.", "Offene Linien sind sein Revier.", "Auf der siebten Reihe wäre er besonders gefährlich.", "Er sichert jetzt von hier aus.", "Ein Turm gehört oft hinter die Freibauern.", "Im Endspiel wird er immer wichtiger.", "Die schwere Figur sortiert sich neu.", "Er nimmt eine neue Linie ins Auge.", "Auch auf den Reihen kann er wirken.", "Ein ruhiger Turmzug mit Plan.", "Der Turm hält Wache.", "Jetzt steht er bereit für den Einsatz.", "Türme brauchen Geduld und dann freie Bahn.", "Er wechselt die Seite seiner Aufmerksamkeit.", "Ein Turm aktiv ist viel wert.", "Die Grundreihe sollte dabei im Blick bleiben.", "Er rückt näher an das Geschehen.", "Der Turm sucht Arbeit.", "Von hier kann er Druck machen.", "Eine Figur mit langem Atem.", "Der Turm wird verlegt.", "Das bringt Ordnung in die schweren Figuren.", "Geradeaus ist seine Art.", "Der Turm sucht freie Bahn.", "Ein starker Helfer wird verschoben.", "Er zielt nun entlang anderer Linien.", "Der Turm bezieht Posten.", "Schwere Figuren brauchen Raum.", "Die Linie vor ihm ist entscheidend.", "Er wartet auf seine Gelegenheit.", "Der Turm kommt näher an die Arbeit.", "Waagerecht und senkrecht, so wirkt er.", "Ein Turm in neuer Stellung.", "Er prüft, wo eine Linie aufgeht.", "Die Festung bewegt sich.", "Er unterstützt aus der Entfernung.", "Ein Turmzug will Übersicht.", "Der Turm ordnet sich ein.", "Auf offener Bahn entfaltet er Kraft.", "Er bewacht eine neue Reihe.", "Bauern vor ihm begrenzen seine Sicht.", "Die Türme suchen Zusammenarbeit.", "Er verstärkt diesen Bereich.", "Ein Turm, der etwas vorhat.", "Der schwere Stein rückt.", "Er nutzt seine lange Reichweite.", "Das Endspiel gehört oft den Türmen.", "Er stellt sich auf Wache.", "Der Turm wechselt seinen Auftrag.", "Eine neue Linie steht im Fokus.", "Er bringt Gewicht an diese Stelle.", "Der Turm ist umgezogen."),
        PieceType.QUEEN to listOf("Die Dame stellt sich neu auf.", "Sie wirkt in viele Richtungen zugleich.", "Mit der Dame immer auf Angriffe auf sie achten.", "Die stärkste Figur sucht ein gutes Feld.", "Von hier aus hat sie viel im Blick.", "Die Dame wird vorsichtig in Stellung gebracht.", "Ein Damenzug mit Übersicht.", "Jetzt können Dame und andere Figuren zusammenarbeiten.", "Die Dame wechselt ihren Posten.", "Ihre Reichweite ist enorm.", "Stärke braucht hier auch Vorsicht.", "Die Königin des Bretts meldet sich.", "Sie kann angreifen und zugleich decken.", "Allein richtet sie selten alles aus.", "Die Dame behält die Übersicht.", "Ein neues Feld für die mächtigste Figur.", "Sie sucht Schwächen in der Stellung.", "Ein Rückweg für die Dame ist immer gut.", "Die Dame rückt um.", "Von dort schaut sie auf Reihen und Diagonalen.", "Sie wird zur Unterstützung gebraucht.", "Ein Damenzug verändert viel auf einmal.", "Die Dame nimmt Maß.", "Leichte Figuren können sie vertreiben, also aufpassen.", "Sie hält sich Möglichkeiten offen.", "Jetzt wirkt sie aus neuer Position.", "Die Dame geht auf Posten.", "Ihre Wege sind vielfältig.", "Sie behält beide Flügel im Auge.", "Die stärkste Kraft wird neu ausgerichtet.", "Die Dame zeigt Präsenz.", "Ein Blick in alle Richtungen.", "Ihre Kraft will klug eingesetzt sein.", "Sie sucht den richtigen Moment.", "Die Dame bezieht Stellung.", "Gerade und schräg, sie kann beides.", "Ein Verlust von ihr wäre teuer.", "Sie bringt Druck aus der Distanz.", "Die Dame plant mit.", "Sie nimmt eine neue Rolle ein.", "Jetzt hat sie andere Ziele im Blick.", "Die mächtige Figur gleitet weiter.", "Sie braucht Unterstützung für den Angriff.", "Sie kann rasch den Flügel wechseln.", "Ein Zug der großen Dame.", "Sie sucht ein sicheres und wirksames Feld.", "Die Dame rückt ins Bild.", "Ihre Linien haben sich geändert.", "Sie wacht über viele Felder.", "Die Dame manövriert.", "Auch Verteidigen gehört zu ihren Aufgaben.", "Sie bleibt flexibel.", "Ein neuer Aussichtspunkt für die Dame.", "Sie hält die Stellung zusammen.", "Die Dame sondiert die Lage.", "Mit ihr wechselt oft das Tempo.", "Sie steht nun anders zur Partie.", "Die Dame wird verlegt.", "Ein starkes Stück auf Reisen.", "Sie bringt sich ein."),
        PieceType.KING to listOf("Der König passt auf sich auf.", "Ein kleiner Königsschritt.", "Sicherheit geht vor.", "Im Endspiel darf der König mutig mitspielen.", "Der König sucht ein besseres Feld.", "Auch der König hat seine Aufgabe.", "Der König macht sich auf den Weg.", "Ein Schritt, gut überlegt.", "Er darf nie in ein Schach ziehen.", "Im Mittelspiel steht er am liebsten geschützt.", "Im Endspiel wird er zum Kämpfer.", "Der Monarch wechselt das Feld.", "Nähe zum Zentrum hilft ihm im Endspiel.", "Er hält Abstand zu Gefahren.", "Ein König kann auch Bauern unterstützen.", "Seine Lage bleibt immer wichtig.", "Der König rückt um.", "Ein Feld weiter, die Lage ändert sich.", "Er sucht Deckung.", "Jeder Königszug will gut geprüft sein.", "Der König übernimmt Verantwortung.", "Er schaut, wo es sicher ist.", "Langsam, aber wichtig.", "Der König stellt sich neu auf.", "Damit weicht er möglichen Problemen aus.", "Er bleibt wachsam.", "Ein aktiver König kann Partien entscheiden.", "Auch er will ein gutes Plätzchen.", "Die Majestät bewegt sich.", "Vorsicht bleibt sein bester Freund.", "Der König bewegt sich mit Bedacht.", "Ein Feld nach dem anderen.", "Er ist langsam, aber unersetzlich.", "Um ihn dreht sich alles.", "Der König prüft seine Umgebung.", "Sein Schutz bleibt Thema.", "Er findet einen neuen Standort.", "Der Herrscher zieht um.", "Er kann nur kurze Schritte.", "Offene Linien nahe bei ihm sind riskant.", "Er schaut, welche Schachs drohen.", "Im Endspiel zählt jeder seiner Schritte.", "Der König wird aktiv oder vorsichtig.", "Ein Zug im Dienst der Sicherheit.", "Er ordnet sich neu ein.", "Die Krone wandert.", "Er darf dem anderen König nie zu nahe kommen.", "Seine Nachbarfelder haben sich geändert.", "Er sucht den passenden Unterschlupf.", "Auch kleine Schritte zählen.", "Der König bleibt nicht stehen.", "Er hat sich neu positioniert.", "Ruhe bewahren ist sein Motto.", "Der König geht behutsam vor.", "Er beobachtet die offenen Wege.", "Bauern in der Nähe sind ihm willkommen.", "Er richtet sich auf die nächste Phase ein.", "Die Lage des Königs ist neu.", "Ein königlicher Schritt.", "Er rückt ein Stück weiter.")
    )

    // Zählt, wie oft diese Figurenart schon gezogen wurde, damit die Sätze reihum drankommen
    private fun cycle(before: Board, history: List<Move>, ply: Int, texts: List<String>): String {
        if (texts.isEmpty()) return ""
        val type = before.getPiece(history[ply].from).pieceType
        val b = Board()
        var count = 0
        for (i in 0 until ply) {
            if (i % 2 == ply % 2 && b.getPiece(history[i].from).pieceType == type) count++
            b.doMove(history[i])
        }
        // Weiß und Schwarz beginnen an verschiedenen Stellen der Liste
        return texts[(count + (ply % 2) * texts.size / 2) % texts.size]
    }

    fun explain(fen: String, move: Move, best: Move?, reply: Move?, bad: Boolean, ply: Int, history: List<Move>): Note {
        val before = load(fen)
        val after = load(fen).apply { doMove(move) }
        val piece = before.getPiece(move.from)
        val captured = before.getPiece(move.to)
        if (bad) {
            if (reply != null && load(after.fen).apply { doMove(reply) }.isMated)
                return Note(pick(ply, "Danach ist sofort Matt möglich.", "Jetzt droht Matt in einem Zug.", "Der König ist danach sofort erledigt."), Issue.MATE_ALLOWED)
            if (best != null) {
                val alt = load(fen).apply { doMove(best) }
                if (alt.isMated) return Note(pick(ply, "Hier gab es ein Matt in einem Zug.", "Du hättest sofort mattsetzen können.", "Ein Zug hätte gereicht, um mattzusetzen."), Issue.MATE_MISSED)
                val prize = before.getPiece(best.to)
                if (prize != Piece.NONE && before.squareAttackedBy(best.to, prize.pieceSide) == 0L)
                    return Note("Ungedeckt und gratis zu haben war: ${at(before, best.to)}.", Issue.MISSED)
                val fork = safeFork(alt, best.to)
                if (fork.isNotEmpty()) return Note("Mit dem besseren Zug gab es eine Gabel gegen ${fork.take(2).joinToString(" und ") { at(alt, it) }}.", Issue.MISSED)
            }
            val lost = loose(after)
            if (lost != null && value(after.getPiece(lost)) > (if (captured == Piece.NONE) 0 else value(captured)))
                return Note(pick(ply, "Jetzt hängt etwas: ${at(after, lost)}.", "Pass auf ${at(after, lost)} auf, da fehlt der Schutz.", "Nun kann geschlagen werden: ${at(after, lost)}.", "Ungeschützt bleibt zurück: ${at(after, lost)}.", "Schau auf ${at(after, lost)}, das ist angreifbar."), Issue.HANGING)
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
                return Note(pick(ply, "Eine neue Figur ist entwickelt.", "Wieder eine Figur im Spiel.", "Gute Entwicklung, die Figur macht jetzt mit.", "So kommt Leben in deine Aufstellung."))
            if (ply < 12 && piece.pieceType == PieceType.PAWN && move.to.value().lowercase() in listOf("d4", "e4", "d5", "e5"))
                return Note(cycle(before, history, ply, center))
        }
        return strategy(before, after, move, bad, ply) ?: Note(if (bad) "" else cycle(before, history, ply, remarks[piece.pieceType].orEmpty()))
    }
}
