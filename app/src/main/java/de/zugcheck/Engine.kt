package de.zugcheck

data class Eval(val cp: Int, val mate: Int? = null, val best: String? = null)

class Engine(path: String) {
    private val process = ProcessBuilder(path).redirectErrorStream(true).start()
    private val input = process.inputStream.bufferedReader()
    private val output = process.outputStream.bufferedWriter()

    init { send("uci"); waitFor("uciok"); send("setoption name Threads value 4"); send("setoption name Hash value 64") }

    private fun send(s: String) { output.write(s + "\n"); output.flush() }
    private fun waitFor(prefix: String) { while (!(input.readLine() ?: error("Engine beendet")).startsWith(prefix)) {} }

    /** Bewertung immer aus Sicht von Weiß. */
    fun analyse(fen: String, depth: Int, sign: Int): Eval {
        send("position fen $fen"); send("go depth $depth")
        var cp = 0; var mate: Int? = null
        val score = Regex("score (cp|mate) (-?\\d+)")
        while (true) {
            val line = input.readLine() ?: error("Engine beendet")
            val m = score.find(line)
            if (m != null && "bound" !in line) {
                val v = m.groupValues[2].toInt() * sign
                if (m.groupValues[1] == "cp") { cp = v; mate = null } else { mate = v; cp = if (v > 0) 10000 else -10000 }
            }
            if (line.startsWith("bestmove")) return Eval(cp, mate, line.split(" ")[1])
        }
    }
    fun close() = process.destroy()
}
