package de.zugcheck

import android.content.Context
import android.graphics.*
import android.view.View
import androidx.compose.ui.graphics.toArgb
import com.github.bhlangonijr.chesslib.*
import com.github.bhlangonijr.chesslib.move.Move

class BoardView(context: Context) : View(context) {
    var board = Board(); var last: Move? = null; var best: Move? = null
    var tag: Tag? = null; var flipped = false; var share = 0.5f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        setMeasuredDimension(width, ((width - width / 25f) / 8 * 8).toInt())
    }

    override fun onDraw(c: Canvas) {
        val bar = width / 25f; val s = (width - bar) / 8
        fun x(i: Int) = bar + s * (if (flipped) 7 - i % 8 else i % 8)
        fun y(i: Int) = s * (if (flipped) i / 8 else 7 - i / 8)
        fun fill(color: Int) { paint.style = Paint.Style.FILL; paint.color = color }
        fill(Color.BLACK); c.drawRect(0f, 0f, bar * 0.8f, s * 8, paint)
        fill(Color.WHITE); c.drawRect(0f, s * 8 * (1 - share), bar * 0.8f, s * 8, paint)
        for (i in 0..63) {
            val sq = Square.squareAt(i); val px = x(i); val py = y(i)
            fill(Color.parseColor(if ((i / 8 + i % 8) % 2 == 0) "#6F87A8" else "#DFE6EE"))
            c.drawRect(px, py, px + s, py + s, paint)
            if (sq == last?.from || sq == last?.to) { fill(0x77FFD84D); c.drawRect(px, py, px + s, py + s, paint) }
            val p = board.getPiece(sq)
            if (p != Piece.NONE) {
                val g = when (p.pieceType) {
                    PieceType.KING -> "♚"; PieceType.QUEEN -> "♛"; PieceType.ROOK -> "♜"
                    PieceType.BISHOP -> "♝"; PieceType.KNIGHT -> "♞"; else -> "♟"
                } + "\uFE0E"
                val white = p.pieceSide == Side.WHITE
                paint.textSize = s * 0.82f
                fill(if (white) Color.WHITE else Color.BLACK); c.drawText(g, px + s / 2, py + s * 0.8f, paint)
                if (white) {
                    paint.style = Paint.Style.STROKE; paint.strokeWidth = s / 45; paint.color = Color.BLACK
                    c.drawText(g, px + s / 2, py + s * 0.8f, paint)
                }
            }
        }
        best?.let {
            paint.color = 0xCC19C37D.toInt(); paint.strokeWidth = s / 7
            val a = it.from.ordinal; val b = it.to.ordinal
            c.drawLine(x(a) + s / 2, y(a) + s / 2, x(b) + s / 2, y(b) + s / 2, paint)
            fill(paint.color); c.drawCircle(x(b) + s / 2, y(b) + s / 2, s / 5, paint)
        }
        val t = tag; val m = last
        if (t != null && m != null) {
            val i = m.to.ordinal; val px = x(i) + s * 0.8f; val py = y(i) + s * 0.2f
            fill(t.color.toArgb()); c.drawCircle(px, py, s * 0.2f, paint)
            paint.textSize = s * 0.24f; fill(Color.WHITE); c.drawText(t.symbol, px, py + s * 0.08f, paint)
        }
    }
}
