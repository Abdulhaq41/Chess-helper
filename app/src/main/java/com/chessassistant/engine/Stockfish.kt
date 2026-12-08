package com.chessassistant.engine

import android.content.Context
import com.chessassistant.chess.Move
import com.chessassistant.chess.Position
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import kotlin.coroutines.coroutineContext

class Stockfish(private val context: Context) : AnalysisEngine {
    override suspend fun analyze(position: Position, depth: Int, trail: List<Move>, root: Position): Analysis =
        withContext(Dispatchers.IO) {
            withTimeout(45_000) {
                coroutineScope {
                    require(position.validation() == null && root.validation() == null)
                    val directory = installNetworks()
                    val executable = File(context.applicationInfo.nativeLibraryDir, "libstockfish.so")
                    val process = ProcessBuilder(executable.absolutePath)
                        .directory(directory).redirectErrorStream(true).start()
                    // Killing the subprocess also releases a blocking readLine on cancellation.
                    val cancellation = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
                        try { awaitCancellation() } finally { process.destroyForcibly() }
                    }
                    try {
                        process.inputStream.bufferedReader().use { reader ->
                            process.outputStream.bufferedWriter().use { writer ->
                                val session = Session(reader, writer)
                                session.send("uci")
                                session.until("uciok")
                                session.send("setoption name Threads value 1")
                                session.send("setoption name Hash value 24")
                                session.send("setoption name MultiPV value 3")
                                session.send("isready")
                                session.until("readyok")
                                val lines = session.search(root, trail, depth.coerceIn(6, 22), 8_000)
                                val threats = if (lines.isEmpty() || position.inCheck()) emptyList() else {
                                    val passed = position.copy(turn = position.turn.opposite, enPassant = null)
                                    session.search(passed, emptyList(), depth.coerceIn(6, 12), 1_500).mapNotNull { line ->
                                        val move = line.moves.first()
                                        val capture = passed.squares[move.to] != '.'
                                        if (capture || line.score.mate?.let { it > 0 } == true || passed.after(move).inCheck()) move else null
                                    }
                                }
                                Analysis(lines, threats)
                            }
                        }
                    } finally {
                        process.destroyForcibly()
                        cancellation.cancel()
                    }
                }
            }
        }

    private suspend fun installNetworks(): File {
        val directory = File(context.noBackupFilesDir, "stockfish-17.1").apply { mkdirs() }
        for (name in listOf("nn-1c0000000000.nnue", "nn-37f18f62d772.nnue")) {
            coroutineContext.ensureActive()
            val target = File(directory, name)
            if (target.isFile) continue
            val temporary = File.createTempFile("nnue-", ".tmp", directory)
            try {
                context.assets.open("stockfish/$name").use { input ->
                    temporary.outputStream().use { output ->
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val size = input.read(buffer)
                            if (size < 0) break
                            output.write(buffer, 0, size)
                        }
                    }
                }
                check(temporary.renameTo(target) || target.isFile) { "NNUE" }
            } finally {
                temporary.delete()
            }
        }
        return directory
    }

    private class Session(private val reader: BufferedReader, private val writer: BufferedWriter) {
        fun send(command: String) {
            writer.write(command)
            writer.newLine()
            writer.flush()
        }

        suspend fun until(marker: String, onLine: (String) -> Unit = {}): String {
            var last = ""
            while (true) {
                coroutineContext.ensureActive()
                val line = reader.readLine() ?: error(last.ifBlank { "Stockfish exited" })
                if (line == marker || line.startsWith("$marker ")) return line
                if (line.isNotBlank()) last = line
                onLine(line)
            }
        }

        suspend fun search(root: Position, trail: List<Move>, depth: Int, milliseconds: Int): List<Variation> {
            val moves = if (trail.isEmpty()) "" else trail.joinToString(" ", " moves ") { it.uci }
            send("position fen ${root.fen}$moves")
            send("go depth $depth movetime $milliseconds")
            val depths = sortedMapOf<Int, MutableMap<Int, Variation>>()
            val best = until("bestmove") { line ->
                Uci.info(line)?.let { variation ->
                    depths.getOrPut(variation.depth) { sortedMapOf() }[variation.rank] = variation
                }
            }.split(' ').getOrNull(1)?.let(Move::fromUci) ?: return emptyList()
            val consistent = depths.values.lastOrNull { it[1]?.moves?.firstOrNull() == best }
                ?: error("No evaluation for best move")
            return consistent.values.toList()
        }
    }
}
