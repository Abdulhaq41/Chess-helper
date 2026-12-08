package com.chessassistant.ui

import android.graphics.Bitmap
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.chessassistant.R
import com.chessassistant.chess.Position
import com.chessassistant.chess.Side
import com.chessassistant.chess.squareIndex
import com.chessassistant.chess.squareName

@Composable
fun EditorPalette(editor: Editor, model: ChessViewModel) {
    for (group in listOf("PNBRQK.", "pnbrqk")) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (piece in group) {
                val label = stringResource(pieceName(piece))
                FilterChip(
                    selected = editor.palette == piece,
                    onClick = { model.palette(piece) },
                    label = {
                        if (piece == '.') Text("×") else Piece(piece, Modifier.size(27.dp))
                    },
                    modifier = Modifier.weight(1f).semantics { contentDescription = label },
                    shape = RoundedCornerShape(8.dp),
                )
            }
        }
    }
}

@Composable
fun EditorControls(editor: Editor, model: ChessViewModel) {
    val position = editor.position
    var fenDialog by remember { mutableStateOf(false) }
    var fenInput by remember { mutableStateOf("") }
    var fenError by remember { mutableStateOf<Int?>(null) }
    var epInput by remember(editor.fromScreenshot, position.enPassant) { mutableStateOf(position.enPassant?.let(::squareName).orEmpty()) }
    val epSquare = squareIndex(epInput)
    val edited = position.copy(enPassant = epSquare, halfmove = if (epSquare != null) 0 else position.halfmove)
    val invalidEp = epInput.isNotBlank() && epSquare == null
    val problem = if (invalidEp) R.string.invalid_ep else edited.validation()?.let(::problemLabel)

    Text(stringResource(R.string.editor_instruction), color = Muted, style = MaterialTheme.typography.bodySmall)
    if (editor.fromScreenshot) {
        Text(stringResource(R.string.screenshot_metadata), style = MaterialTheme.typography.bodySmall)
        if (editor.uncertain.isNotEmpty()) Text(stringResource(R.string.uncertain_cells), color = Amber)
        if (editor.orientationUncertain) Text(stringResource(R.string.uncertain_orientation), color = Amber)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = {
                epInput = ""
                model.correctOrientation()
            }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.fix_orientation)) }
            TextButton(onClick = model::crop) { Text(stringResource(R.string.crop)) }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { epInput = ""; model.updatePosition(Position.empty) }) { Text(stringResource(R.string.empty_board)) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(position.turn == Side.WHITE, { model.updatePosition(position.copy(turn = Side.WHITE)) },
            { Text(stringResource(R.string.white_turn)) })
        FilterChip(position.turn == Side.BLACK, { model.updatePosition(position.copy(turn = Side.BLACK)) },
            { Text(stringResource(R.string.black_turn)) })
    }
    Text(stringResource(R.string.castling), style = MaterialTheme.typography.labelLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        "KQkq".forEach { flag ->
            FilterChip(
                selected = flag in position.castling,
                onClick = {
                    val flags = "KQkq".filter { (it in position.castling) xor (it == flag) }
                    model.updatePosition(position.copy(castling = flags))
                },
                label = { Text(flag.toString(), fontFamily = FontFamily.Monospace) },
            )
        }
    }
    OutlinedTextField(epInput, { epInput = it.take(2).lowercase() }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(stringResource(R.string.en_passant)) }, isError = invalidEp,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None))
    if (problem != null) Text(stringResource(problem), color = ThreatRed, style = MaterialTheme.typography.bodySmall)
    Text(edited.fen, color = Muted, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(onClick = model::cancelEdit) { Text(stringResource(R.string.cancel)) }
        TextButton(onClick = {
            fenInput = edited.fen
            fenError = null
            fenDialog = true
        }) { Text(stringResource(R.string.paste_fen)) }
        Button(onClick = { model.commitEdit(edited) }, enabled = problem == null) { Text(stringResource(R.string.done)) }
    }
    if (fenDialog) {
        AlertDialog(
            onDismissRequest = { fenDialog = false },
            title = { Text(stringResource(R.string.paste_fen)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    OutlinedTextField(fenInput, { fenInput = it; fenError = null },
                        label = { Text(stringResource(R.string.fen)) }, isError = fenError != null, maxLines = 4)
                    fenError?.let { Text(stringResource(it), color = ThreatRed) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val parsed = runCatching { Position.parse(fenInput) }.getOrNull()
                    if (parsed == null) {
                        fenError = R.string.invalid_fen
                    } else {
                        model.updatePosition(parsed)
                        epInput = parsed.enPassant?.let(::squareName).orEmpty()
                        fenDialog = false
                    }
                }) { Text(stringResource(R.string.done)) }
            },
            dismissButton = { TextButton(onClick = { fenDialog = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

private fun problemLabel(problem: Position.Problem): Int = when (problem) {
    Position.Problem.KINGS -> R.string.invalid_kings
    Position.Problem.PAWNS -> R.string.invalid_pawns
    Position.Problem.CHECK -> R.string.invalid_check
    Position.Problem.CASTLING -> R.string.invalid_castling
    Position.Problem.EN_PASSANT -> R.string.invalid_ep
    Position.Problem.MATERIAL -> R.string.invalid_material
}

@Composable
fun CropDialog(bitmap: Bitmap, working: Boolean, apply: (RectF) -> Unit, dismiss: () -> Unit) {
    var first by remember(bitmap) { mutableStateOf<Offset?>(null) }
    var last by remember(bitmap) { mutableStateOf<Offset?>(null) }
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val crop = first?.let { a ->
        last?.let { b ->
            RectF(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))
                .takeIf { it.width() * bitmap.width >= 48 && it.height() * bitmap.height >= 48 }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!working) dismiss() },
        title = { Text(stringResource(R.string.crop)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.crop_instruction))
                val aspect = bitmap.width.toFloat() / bitmap.height
                BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val width = minOf(maxWidth, 380.dp * aspect)
                    val height = width / aspect
                    Box(Modifier.size(width, height)) {
                        Image(image, null, Modifier.matchParentSize(), contentScale = ContentScale.FillBounds)
                        Canvas(Modifier.matchParentSize().pointerInput(bitmap, working) {
                            detectTapGestures { offset ->
                                if (working) return@detectTapGestures
                                val normalized = Offset((offset.x / size.width).coerceIn(0f, 1f),
                                    (offset.y / size.height).coerceIn(0f, 1f))
                                if (first == null || last != null) {
                                    first = normalized
                                    last = null
                                } else last = normalized
                            }
                        }) {
                            if (crop != null) {
                                drawRect(Accent, Offset(crop.left * size.width, crop.top * size.height),
                                    Size(crop.width() * size.width, crop.height() * size.height), style = Stroke(2.dp.toPx()))
                            } else first?.let { drawCircle(Accent, 5.dp.toPx(), Offset(it.x * size.width, it.y * size.height)) }
                        }
                    }
                }
                TextButton(onClick = { first = null; last = null }, enabled = !working && first != null) {
                    Text(stringResource(R.string.try_again))
                }
            }
        },
        confirmButton = { Button(onClick = { crop?.let(apply) }, enabled = !working && crop != null) {
            Text(stringResource(R.string.done))
        } },
        dismissButton = { TextButton(onClick = dismiss, enabled = !working) { Text(stringResource(R.string.cancel)) } },
    )
}
