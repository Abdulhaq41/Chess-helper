package com.chessassistant.engine

import com.chessassistant.chess.Move
import com.chessassistant.chess.Position
import com.chessassistant.chess.Side

data class Score(val centipawns: Int? = null, val mate: Int? = null) {
    fun fromWhite(turn: Side): Score = if (turn == Side.WHITE) this else Score(centipawns?.unaryMinus(), mate?.unaryMinus())
}

data class Variation(val depth: Int, val rank: Int, val score: Score, val moves: List<Move>)
data class Analysis(val variations: List<Variation>, val threats: List<Move>)

interface AnalysisEngine {
    suspend fun analyze(position: Position, depth: Int, trail: List<Move> = emptyList(), root: Position = position): Analysis
}

internal object Uci {
    fun info(line: String): Variation? {
        if (!line.startsWith("info depth ")) return null
        val tokens = line.split(' ')
        fun number(key: String): Int? {
            val index = tokens.indexOf(key)
            return if (index < 0) null else tokens.getOrNull(index + 1)?.toIntOrNull()
        }
        val depth = number("depth") ?: return null
        val rank = number("multipv") ?: 1
        val scoreIndex = tokens.indexOf("score")
        val pvIndex = tokens.indexOf("pv")
        if (scoreIndex < 0 || pvIndex < 0 || "upperbound" in tokens || "lowerbound" in tokens) return null
        val amount = tokens.getOrNull(scoreIndex + 2)?.toIntOrNull() ?: return null
        val score = when (tokens[scoreIndex + 1]) {
            "cp" -> Score(centipawns = amount)
            "mate" -> Score(mate = amount)
            else -> return null
        }
        val moves = tokens.drop(pvIndex + 1).mapNotNull(Move::fromUci)
        return if (moves.isEmpty()) null else Variation(depth, rank, score, moves)
    }
}
