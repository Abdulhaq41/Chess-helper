package com.chessassistant.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chessassistant.R
import com.chessassistant.chess.Move
import com.chessassistant.chess.Position
import com.chessassistant.chess.squareName
import com.chessassistant.engine.Analysis
import com.chessassistant.vision.ScreenshotRecognizer

val Accent = Color(0xFF22C55E)
val Amber = Color(0xFFFFCA53)
val ThreatRed = Color(0xFFFA626E)
val Graphite = Color(0xFF101114)
val Panel = Color(0xFF191B21)
val Muted = Color(0xFFADB2BE)
private val lightCell = Color(0xFFDCE5D3)
private val darkCell = Color(0xFF728C76)

@Composable
fun ChessBoard(
    position: Position,
    blackAtBottom: Boolean,
    selected: Int?,
    lastMove: Move?,
    analysis: Analysis?,
    editor: Editor?,
    onTap: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val targets = remember(position, selected, editor) {
        if (selected == null || editor != null) emptySet()
        else position.legalMoves().filter { it.from == selected }.map { it.to }.toSet()
    }
    Box(modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp))) {
        Column(Modifier.fillMaxSize()) {
            repeat(8) { row ->
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    repeat(8) { col ->
                        val square = if (blackAtBottom) row * 8 + 7 - col else (7 - row) * 8 + col
                        val light = (row + col) % 2 == 0
                        val piece = position.squares[square]
                        val name = squareName(square)
                        val label = if (piece == '.') stringResource(R.string.square_empty, name)
                        else stringResource(R.string.square_piece, name, stringResource(pieceName(piece)))
                        val base = if (light) lightCell else darkCell
                        val highlight = when {
                            square == selected -> Accent.copy(alpha = .52f)
                            square == lastMove?.from || square == lastMove?.to -> Accent.copy(alpha = .30f)
                            square in editor?.uncertain.orEmpty() -> Amber.copy(alpha = .43f)
                            else -> Color.Transparent
                        }
                        Box(
                            Modifier.weight(1f).fillMaxSize().background(base).background(highlight)
                                .then(if (square == selected) Modifier.border(2.dp, Accent) else Modifier)
                                .clickable { onTap(square) }.semantics { contentDescription = label },
                        ) {
                            if (piece != '.') Piece(piece, Modifier.fillMaxSize().padding(1.dp))
                            if (square in targets) Canvas(Modifier.fillMaxSize()) {
                                drawCircle(Graphite.copy(alpha = .48f), radius = size.minDimension * .12f)
                            }
                            val coord = if (light) Color(0xFF465D4B) else Color(0xFFEEF5EA)
                            if (col == 0) Text(name.takeLast(1), Modifier.align(Alignment.TopStart).padding(start = 3.dp),
                                color = coord, fontSize = 9.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold)
                            if (row == 7) Text(name.take(1), Modifier.align(Alignment.BottomEnd).padding(end = 3.dp),
                                color = coord, fontSize = 9.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        if (analysis != null && selected == null && editor == null) {
            Arrows(analysis, blackAtBottom, Modifier.matchParentSize())
        }
    }
}

@Composable
fun Piece(piece: Char, modifier: Modifier = Modifier, description: String? = null) {
    ScreenshotRecognizer.PIECES[piece]?.let { id ->
        Image(painterResource(id), description, modifier)
    }
}

fun pieceName(piece: Char): Int = when (piece) {
    'P' -> R.string.white_pawn
    'N' -> R.string.white_knight
    'B' -> R.string.white_bishop
    'R' -> R.string.white_rook
    'Q' -> R.string.white_queen
    'K' -> R.string.white_king
    'p' -> R.string.black_pawn
    'n' -> R.string.black_knight
    'b' -> R.string.black_bishop
    'r' -> R.string.black_rook
    'q' -> R.string.black_queen
    'k' -> R.string.black_king
    else -> R.string.erase
}

@Composable
private fun Arrows(analysis: Analysis, flipped: Boolean, modifier: Modifier) {
    var visible by remember(analysis, flipped) { mutableStateOf(false) }
    LaunchedEffect(analysis, flipped) { visible = true }
    val progress by animateFloatAsState(if (visible) 1f else .05f, tween(400), label = "arrows")
    Canvas(modifier) {
        val cell = size.width / 8
        fun center(square: Int): Offset {
            val col = if (flipped) 7 - square % 8 else square % 8
            val row = if (flipped) square / 8 else 7 - square / 8
            return Offset((col + .5f) * cell, (row + .5f) * cell)
        }
        fun arrow(move: Move, tint: Color) {
            val start = center(move.from)
            val delta = center(move.to) - start
            val unit = delta / delta.getDistance()
            val tip = start + delta * progress
            val neck = tip - unit * (cell * .30f * progress)
            val side = Offset(-unit.y, unit.x) * (cell * .18f * progress)
            drawLine(tint, start, neck, cell * .11f, StrokeCap.Round)
            drawPath(Path().apply {
                moveTo(tip.x, tip.y)
                lineTo(neck.x + side.x, neck.y + side.y)
                lineTo(neck.x - side.x, neck.y - side.y)
                close()
            }, tint)
        }
        analysis.threats.forEach { arrow(it, ThreatRed.copy(alpha = .80f)) }
        analysis.variations.drop(1).asReversed().forEach { arrow(it.moves.first(), Amber.copy(alpha = .86f)) }
        analysis.variations.firstOrNull()?.let { arrow(it.moves.first(), Accent) }
    }
}
