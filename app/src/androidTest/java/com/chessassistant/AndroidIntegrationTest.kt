package com.chessassistant

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.chessassistant.chess.Position
import com.chessassistant.data.AnalysisRecord
import com.chessassistant.data.HistoryDatabase
import com.chessassistant.engine.Stockfish
import com.chessassistant.vision.ScreenshotRecognizer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidIntegrationTest {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun realEngineReturnsLegalMovesAndMate() = runBlocking {
        val position = Position.parse("7k/5Q2/6K1/8/8/8/8/8 w - - 0 1")
        val analysis = Stockfish(context).analyze(position, 7)
        val best = analysis.variations.first()
        assertEquals(1, best.score.mate)
        assertTrue(analysis.variations.all { it.moves.first() in position.legalMoves() })
        assertEquals(Position.Result.CHECKMATE, position.after(best.moves[0]).result())
    }

    @Test fun realEngineReturnsMultiPvAndThreats() = runBlocking {
        val position = Position.initial
        val analysis = Stockfish(context).analyze(position, 7)
        assertEquals(listOf(1, 2, 3), analysis.variations.map { it.rank })
        assertTrue(analysis.variations.all { it.score.centipawns != null && it.moves.first() in position.legalMoves() })
        val threatened = Position.parse("rnb1kbnr/pppppppp/8/8/6Pq/5P2/PPPPP2P/RNBQKBNR w KQkq - 1 3")
        // Black's queen on h4 already checks e1 in this arrangement, so the pass analysis must be suppressed.
        assertTrue(threatened.inCheck())
        assertTrue(Stockfish(context).analyze(threatened, 6).threats.isEmpty())
        val beforeMate = Position.parse("rnbqkbnr/pppp1ppp/8/4p3/6P1/5P2/PPPPP2P/RNBQKBNR w KQkq - 0 3")
        assertFalse(beforeMate.inCheck())
        assertTrue(Stockfish(context).analyze(beforeMate, 7).threats.any { it.uci == "d8h4" })
    }

    @Test fun opencvFindsBoardAndRecognizesBothOrientations() = runBlocking {
        val recognizer = ScreenshotRecognizer(context)
        for (blackAtBottom in listOf(false, true)) {
            val screenshot = renderBoard(Position.initial, blackAtBottom)
            try {
                val result = requireNotNull(recognizer.recognize(screenshot))
                assertEquals(Position.initial.squares, result.position.squares)
                assertEquals(blackAtBottom, result.blackAtBottom)
                assertFalse(result.orientationUncertain)
            } finally {
                screenshot.recycle()
            }
        }
        val position = Position.parse("rnbqkbnr/pppp1ppp/8/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R b KQkq - 1 2")
        val screenshot = renderBoard(position, true)
        try {
            val result = requireNotNull(recognizer.recognize(screenshot, RectF(38f / 560, 88f / 710, 518f / 560, 568f / 710)))
            assertEquals(position.squares, result.position.squares)
            assertTrue(result.blackAtBottom)
        } finally {
            screenshot.recycle()
        }
    }

    @Test fun roomHistoryPersistsAndReplacesAnalysisForSameFen() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(context, HistoryDatabase::class.java).build()
        try {
            val dao = database.history()
            val record = AnalysisRecord(Position.INITIAL_FEN, 7, 25, null, "e4", 1)
            dao.save(record)
            assertEquals(listOf(record), dao.observe().first())
            val updated = record.copy(depth = 11, san = "Nf3", createdAt = 2)
            dao.save(updated)
            assertEquals(listOf(updated), dao.observe().first())
            dao.clear()
            assertTrue(dao.observe().first().isEmpty())
        } finally {
            database.close()
        }
    }

    private fun renderBoard(position: Position, flipped: Boolean): Bitmap {
        val bitmap = Bitmap.createBitmap(560, 710, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawColor(Color.rgb(25, 29, 34))
        for (row in 0..7) for (column in 0..7) {
            val x = 38 + column * 60
            val y = 88 + row * 60
            val tile = Rect(x, y, x + 60, y + 60)
            paint.color = if ((row + column) % 2 == 0) Color.rgb(235, 236, 208) else Color.rgb(117, 150, 86)
            canvas.drawRect(tile, paint)
            val square = if (flipped) row * 8 + 7 - column else (7 - row) * 8 + column
            val resource = ScreenshotRecognizer.PIECES[position.squares[square]] ?: continue
            val piece = BitmapFactory.decodeResource(context.resources, resource)
            canvas.drawBitmap(piece, null, tile, paint)
            piece.recycle()
        }
        return bitmap
    }
}
