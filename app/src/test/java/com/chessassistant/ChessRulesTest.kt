package com.chessassistant

import com.chessassistant.chess.Move
import com.chessassistant.chess.Pgn
import com.chessassistant.chess.Position
import com.chessassistant.chess.Side
import com.chessassistant.engine.Uci
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChessRulesTest {
    @Test fun initialPerft() {
        val start = Position.initial
        assertEquals(Position.INITIAL_FEN, start.fen)
        assertEquals(20, perft(start, 1))
        assertEquals(400, perft(start, 2))
        assertEquals(8902, perft(start, 3))
    }

    @Test fun castlingAndPinPerft() {
        val position = Position.parse("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1")
        assertEquals(48, perft(position, 1))
        assertEquals(2039, perft(position, 2))
        assertEquals(97862, perft(position, 3))
    }

    @Test fun enPassantCaptureAndDiscoveredCheck() {
        val free = Position.parse("k7/8/8/3pP3/8/8/8/4K3 w - d6 0 1")
        val move = requireNotNull(Move.fromUci("e5d6"))
        assertTrue(move in free.legalMoves())
        assertEquals("exd6", free.san(move))
        assertEquals("k7/8/3P4/8/8/8/8/4K3 b - - 0 1", free.after(move).fen)
        val pinned = Position.parse("k3r3/8/8/3pP3/8/8/8/4K3 w - d6 0 1")
        assertFalse(move in pinned.legalMoves())
    }

    @Test fun promotionAndTerminalPositions() {
        val position = Position.parse("7k/P7/8/8/8/8/8/7K w - - 0 1")
        val moves = position.legalMoves().filter { it.uci.startsWith("a7a8") }
        assertEquals(setOf('q', 'b', 'r', 'n'), moves.map { it.promotion }.toSet())
        assertEquals(Position.Result.INSUFFICIENT, position.after(moves.single { it.promotion == 'n' }).result())
        val mate = Position.parse("7k/6Q1/6K1/8/8/8/8/8 b - - 0 1")
        assertEquals(Position.Result.CHECKMATE, mate.result())
        val stalemate = Position.parse("7k/5Q2/6K1/8/8/8/8/8 b - - 0 1")
        assertEquals(Position.Result.STALEMATE, stalemate.result())
    }

    @Test fun incompleteOrIllegalFenIsRefused() {
        assertEquals(Position.Problem.KINGS, Position.empty.validation())
        assertEquals(Position.Problem.CASTLING, Position.parse("7k/8/8/8/8/8/8/7K w K - 0 1").validation())
        assertEquals(Position.Problem.EN_PASSANT, Position.parse("7k/8/8/8/8/8/8/7K w - a6 0 1").validation())
    }

    @Test fun pgnReadsCastlingMateVariationsAndMultipleGames() {
        val games = Pgn.read("""
            [White "White player"]
            [Black "Black player"]
            1.e4 e5 2.Nf3 Nc6 { Comment } 3.Bb5 (3. Bc4 (3. d4)) a6
            4.Ba4 Nf6 5.O-O Be7 1/2-1/2

            [SetUp "1"]
            [FEN "7k/5Q2/6K1/8/8/8/8/8 w - - 0 1"]
            1.Qg7# 1-0
        """.trimIndent())
        assertEquals(2, games.size)
        assertEquals("White player", games[0].white)
        assertEquals("e1g1", games[0].uciMoves[8].uci)
        assertEquals(11, games[0].positions.size)
        assertEquals("Qg7#", games[1].moves.single())
        assertEquals(Position.Result.CHECKMATE, games[1].positions.last().result())
    }

    @Test fun uciParsesMateAndIgnoresBounds() {
        val line = Uci.info("info depth 14 seldepth 17 multipv 2 score mate -4 nodes 123 time 5 pv e7e5 d2d4")
        assertEquals(14, line?.depth)
        assertEquals(2, line?.rank)
        assertEquals(4, line?.score?.fromWhite(Side.BLACK)?.mate)
        assertEquals(listOf("e7e5", "d2d4"), line?.moves?.map { it.uci })
        assertNull(Uci.info("info depth 1 score cp 30 lowerbound pv e2e4"))
    }

    private fun perft(position: Position, depth: Int): Int =
        if (depth == 0) 1 else position.legalMoves().sumOf { perft(position.after(it), depth - 1) }
}
