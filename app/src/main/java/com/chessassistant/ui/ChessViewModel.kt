package com.chessassistant.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.RectF
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.chessassistant.R
import com.chessassistant.chess.Game
import com.chessassistant.chess.Move
import com.chessassistant.chess.Pgn
import com.chessassistant.chess.Position
import com.chessassistant.chess.Side
import com.chessassistant.data.AnalysisRecord
import com.chessassistant.data.HistoryDatabase
import com.chessassistant.engine.Analysis
import com.chessassistant.engine.Stockfish
import com.chessassistant.vision.ScreenshotRecognizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class Frame(val position: Position, val move: Move? = null, val san: String? = null)

data class Editor(
    val position: Position,
    val palette: Char = 'P',
    val fromScreenshot: Boolean = false,
    val uncertain: Set<Int> = emptySet(),
    val orientationUncertain: Boolean = false,
)

data class BoardState(
    val frames: List<Frame> = listOf(Frame(Position.initial)),
    val cursor: Int = 0,
    val selected: Int? = null,
    val promotion: List<Move> = emptyList(),
    val blackAtBottom: Boolean = false,
    val depth: Int = 13,
    val analysis: Analysis? = null,
    val analyzing: Boolean = false,
    val importing: Boolean = false,
    val editor: Editor? = null,
    val image: Bitmap? = null,
    val cropping: Boolean = false,
    val games: List<Game> = emptyList(),
    val game: Game? = null,
    val message: Int? = null,
) {
    val current get() = frames[cursor]
}

class ChessViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = HistoryDatabase.get(application).history()
    private val engine = Stockfish(application)
    private val recognizer = ScreenshotRecognizer(application)
    private val preferences = application.getSharedPreferences("analysis-settings", 0)
    private val mutable = MutableStateFlow(BoardState(depth = preferences.getInt("depth", 13).coerceIn(6, 22)))
    val state = mutable.asStateFlow()
    val history = repository.observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private var engineJob: Job? = null
    private var importJob: Job? = null
    private var foreground = false

    fun foreground(active: Boolean) {
        if (foreground == active) return
        foreground = active
        if (!active) {
            engineJob?.cancel()
            mutable.update { it.copy(analyzing = false) }
        } else if (state.value.analysis == null && state.value.editor == null) {
            analyze()
        }
    }

    fun analyze() {
        engineJob?.cancel()
        val snapshot = state.value
        val position = snapshot.current.position
        val valid = snapshot.editor == null && position.validation() == null && position.result() == null
        mutable.update { it.copy(analysis = null, analyzing = valid && foreground) }
        if (!foreground || !valid) return
        engineJob = viewModelScope.launch {
            try {
                delay(180)
                val trail = snapshot.frames.take(snapshot.cursor + 1).mapNotNull(Frame::move)
                val analysis = engine.analyze(position, snapshot.depth, trail, snapshot.frames.first().position)
                mutable.update { it.copy(analysis = analysis, analyzing = false) }
                try {
                    val line = analysis.variations.firstOrNull() ?: return@launch
                    val score = line.score.fromWhite(position.turn)
                    val record = withContext(Dispatchers.Default) {
                        AnalysisRecord(position.fen, line.depth, score.centipawns, score.mate,
                            position.san(line.moves.first()), System.currentTimeMillis())
                    }
                    repository.save(record)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    Log.w("ChessHistory", "Save analysis", error)
                    notify(R.string.history_error)
                }
            } catch (error: TimeoutCancellationException) {
                mutable.update { it.copy(analyzing = false, message = R.string.engine_timeout) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w("ChessEngine", "Analyze position", error)
                mutable.update { it.copy(analyzing = false, message = R.string.engine_error) }
            }
        }
    }

    fun tap(square: Int) {
        val snapshot = state.value
        val editor = snapshot.editor
        if (editor != null) {
            val position = editor.position
            val board = position.squares.replaceRange(square, square + 1, editor.palette.toString())
            mutable.update {
                it.copy(editor = editor.copy(position = position.copy(squares = board), uncertain = editor.uncertain - square))
            }
            return
        }
        if (snapshot.promotion.isNotEmpty() || snapshot.current.position.result() != null) return
        val position = snapshot.current.position
        val selected = snapshot.selected
        val moves = if (selected == null || selected == square) emptyList() else {
            position.legalMoves().filter { it.from == selected && it.to == square }
        }
        when {
            moves.size > 1 -> mutable.update { it.copy(promotion = moves) }
            moves.size == 1 -> play(moves.single())
            else -> mutable.update {
                it.copy(selected = square.takeIf { selected != square && position.turn.owns(position.squares[square]) })
            }
        }
    }

    fun play(move: Move) {
        val snapshot = state.value
        val position = snapshot.current.position
        if (snapshot.editor != null || position.result() != null || move !in position.legalMoves()) return
        val existing = snapshot.frames.getOrNull(snapshot.cursor + 1)
        val frames = if (existing?.move == move) snapshot.frames else {
            snapshot.frames.take(snapshot.cursor + 1) + Frame(position.after(move), move, position.san(move))
        }
        mutable.update { it.copy(frames = frames, cursor = snapshot.cursor + 1, selected = null, promotion = emptyList()) }
        analyze()
    }

    fun cancelPromotion() = mutable.update { it.copy(promotion = emptyList()) }

    fun goTo(cursor: Int) {
        val snapshot = state.value
        if (cursor !in snapshot.frames.indices || cursor == snapshot.cursor || snapshot.editor != null) return
        mutable.update { it.copy(cursor = cursor, selected = null, promotion = emptyList()) }
        analyze()
    }

    fun flipBoard() = mutable.update { it.copy(blackAtBottom = !it.blackAtBottom) }

    fun startEdit() {
        engineJob?.cancel()
        mutable.update { it.copy(editor = Editor(it.current.position), selected = null, analyzing = false) }
    }

    fun updatePosition(position: Position) = mutable.update { it.copy(editor = it.editor?.copy(position = position)) }
    fun palette(piece: Char) = mutable.update { it.copy(editor = it.editor?.copy(palette = piece)) }

    fun correctOrientation() = mutable.update { state ->
        val editor = state.editor ?: return@update state
        state.copy(
            editor = editor.copy(
                position = editor.position.copy(squares = editor.position.squares.reversed(), castling = "", enPassant = null),
                uncertain = editor.uncertain.map { 63 - it }.toSet(),
                orientationUncertain = false,
            ),
            blackAtBottom = !state.blackAtBottom,
        )
    }

    fun commitEdit(position: Position) {
        if (position.validation() == null) loadPosition(position, state.value.blackAtBottom)
    }

    fun cancelEdit() {
        mutable.update { it.copy(editor = null, image = null, cropping = false) }
        if (state.value.analysis == null) analyze()
    }

    fun loadPosition(position: Position, flip: Boolean = false) {
        importJob?.cancel()
        mutable.update {
            it.copy(frames = listOf(Frame(position)), cursor = 0, editor = null, importing = false,
                image = null, cropping = false, game = null, selected = null, promotion = emptyList(),
                blackAtBottom = flip)
        }
        analyze()
    }

    fun depth(depth: Int) {
        val value = depth.coerceIn(6, 22)
        if (state.value.depth == value) return
        preferences.edit().putInt("depth", value).apply()
        mutable.update { it.copy(depth = value) }
        analyze()
    }

    fun importScreenshot(uri: Uri) = importWork(R.string.screenshot_error) {
        val bitmap = recognizer.load(getApplication<Application>().contentResolver, uri)
        mutable.update { it.copy(image = bitmap) }
        recognize(bitmap, null)
    }

    fun crop() = mutable.update { it.copy(cropping = it.image != null) }

    fun cancelCrop() = mutable.update {
        it.copy(cropping = false, image = it.image.takeIf { _ -> it.editor != null })
    }

    fun applyCrop(rect: RectF) {
        val bitmap = state.value.image ?: return
        importWork(R.string.screenshot_error) { recognize(bitmap, rect) }
    }

    private suspend fun recognize(bitmap: Bitmap, crop: RectF?) {
        val guess = recognizer.recognize(bitmap, crop)
        if (guess == null) {
            mutable.update { it.copy(cropping = true, message = R.string.grid_not_found) }
            return
        }
        engineJob?.cancel()
        mutable.update {
            it.copy(editor = Editor(guess.position, fromScreenshot = true,
                uncertain = guess.uncertainSquares, orientationUncertain = guess.orientationUncertain),
                blackAtBottom = guess.blackAtBottom, cropping = false, analyzing = false)
        }
    }

    fun importPgn(uri: Uri) = importWork(R.string.pgn_error) {
        val games = withContext(Dispatchers.IO) {
            val resolver = getApplication<Application>().contentResolver
            val bytes = requireNotNull(resolver.openInputStream(uri)).use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(output.size() + count <= 2_000_000)
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            Pgn.read(bytes.toString(Charsets.UTF_8))
        }
        if (games.size == 1) loadGame(games.first())
        else mutable.update { it.copy(games = games) }
    }

    fun dismissGames() = mutable.update { it.copy(games = emptyList()) }

    fun loadGame(game: Game) {
        val frames = game.positions.mapIndexed { index, position ->
            Frame(position, game.uciMoves.getOrNull(index - 1), game.moves.getOrNull(index - 1))
        }
        mutable.update {
            it.copy(frames = frames, cursor = frames.lastIndex, games = emptyList(), editor = null,
                image = null, cropping = false, game = game, selected = null, promotion = emptyList(),
                blackAtBottom = false)
        }
        analyze()
    }

    fun clearHistory() = viewModelScope.launch {
        try {
            repository.clear()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            notify(R.string.history_error)
        }
    }

    fun dismissMessage() = mutable.update { it.copy(message = null) }

    private fun notify(message: Int) = mutable.update { it.copy(message = message) }

    private fun importWork(errorMessage: Int, block: suspend () -> Unit) {
        importJob?.cancel()
        importJob = viewModelScope.launch {
            mutable.update { it.copy(importing = true) }
            try {
                block()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                Log.w("ChessImport", "Import", error)
                notify(errorMessage)
            } finally {
                mutable.update { it.copy(importing = false) }
            }
        }
    }
}
