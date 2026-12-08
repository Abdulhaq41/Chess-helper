package com.chessassistant.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chessassistant.R
import com.chessassistant.chess.Game
import com.chessassistant.chess.Position
import com.chessassistant.chess.Side
import com.chessassistant.data.AnalysisRecord
import com.chessassistant.engine.Score
import com.chessassistant.engine.Variation
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs
import kotlin.math.roundToInt

private val colors = darkColorScheme(
    primary = Accent,
    onPrimary = Graphite,
    secondary = Amber,
    background = Graphite,
    surface = Panel,
    surfaceVariant = Color(0xFF252832),
    onSurface = Color(0xFFF3F5F7),
    onSurfaceVariant = Muted,
    outline = Color(0xFF707581),
    error = ThreatRed,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChessApp(model: ChessViewModel) {
    val state by model.state.collectAsStateWithLifecycle()
    val history by model.history.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }
    var localMessage by remember { mutableStateOf<Int?>(null) }
    val message = state.message ?: localMessage
    if (message != null) {
        val text = stringResource(message)
        LaunchedEffect(message) {
            snackbar.showSnackbar(text)
            model.dismissMessage()
            localMessage = null
        }
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {
        it?.let(model::importScreenshot)
    }
    val pickPgn = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {
        it?.let(model::importPgn)
    }
    BackHandler(page != 0 || state.editor != null || state.cropping) {
        when {
            state.cropping -> model.cancelCrop()
            state.editor != null -> model.cancelEdit()
            else -> page = 0
        }
    }
    MaterialTheme(colorScheme = colors) {
        Scaffold(
            containerColor = Graphite,
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                TopAppBar(
                    title = {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(color = Accent.copy(alpha = .13f), shape = RoundedCornerShape(10.dp)) {
                                Text("♞", Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    color = Accent, style = MaterialTheme.typography.titleLarge)
                            }
                            Text(stringResource(R.string.app_name), fontWeight = FontWeight.SemiBold)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Graphite),
                )
            },
            bottomBar = {
                NavigationBar(containerColor = Panel) {
                    listOf(
                        R.string.analysis to Icons.Default.Search,
                        R.string.history to Icons.AutoMirrored.Filled.List,
                        R.string.settings to Icons.Default.Settings,
                    ).forEachIndexed { index, (label, icon) ->
                        NavigationBarItem(
                            selected = page == index,
                            onClick = { page = index },
                            icon = { Icon(icon, null) },
                            label = { Text(stringResource(label)) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Accent,
                                selectedTextColor = Accent,
                                indicatorColor = Accent.copy(alpha = .13f),
                                unselectedIconColor = Muted,
                                unselectedTextColor = Muted,
                            ),
                        )
                    }
                }
            },
        ) { insets ->
            Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.TopCenter) {
                val container = Modifier.widthIn(max = 536.dp).fillMaxWidth()
                when (page) {
                    0 -> BoardPage(state, model, { pickImage.launch("image/*") }, { pickPgn.launch("*/*") },
                        { localMessage = R.string.fen_copied }, container)
                    1 -> HistoryPage(history, { record ->
                        model.loadPosition(Position.parse(record.fen))
                        page = 0
                    }, { model.clearHistory() }, container)
                    2 -> SettingsPage(state.depth, model::depth, container)
                }
            }
        }
        if (state.promotion.isNotEmpty()) {
            AlertDialog(
                onDismissRequest = model::cancelPromotion,
                title = { Text(stringResource(R.string.choose_promotion)) },
                text = {
                    Row(horizontalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxWidth()) {
                        state.promotion.forEach { move ->
                            val piece = state.current.position.turn.piece(requireNotNull(move.promotion))
                            IconButton(onClick = { model.play(move) }) {
                                Piece(piece, Modifier.size(40.dp), stringResource(pieceName(piece)))
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = model::cancelPromotion) { Text(stringResource(R.string.cancel)) } },
            )
        }
        if (state.games.isNotEmpty()) {
            GamePicker(state.games, model::loadGame, model::dismissGames)
        }
        if (state.cropping && state.image != null) CropDialog(state.image!!, state.importing, model::applyCrop, model::cancelCrop)
    }
}

@Composable
private fun BoardPage(
    state: BoardState,
    model: ChessViewModel,
    onImage: () -> Unit,
    onPgn: () -> Unit,
    onCopy: () -> Unit,
    modifier: Modifier,
) {
    val scroll = rememberScrollState()
    LaunchedEffect(state.editor != null) { scroll.scrollTo(0) }
    val editor = state.editor
    val position = editor?.position ?: state.current.position
    val clipboard = LocalClipboardManager.current
    Column(modifier.verticalScroll(scroll).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(if (editor != null) R.string.edit else R.string.workbench),
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.engine_local), color = Accent, style = MaterialTheme.typography.labelMedium)
            }
            IconButton(onClick = model::flipBoard) { Icon(Icons.Default.Refresh, stringResource(R.string.flip)) }
        }
        if (editor == null) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                ActionChip(R.string.new_position, Icons.Default.Add, !state.importing) { model.loadPosition(Position.initial) }
                ActionChip(R.string.import_image, Icons.Default.Check, !state.importing, onImage)
                ActionChip(R.string.import_pgn, Icons.AutoMirrored.Filled.List, !state.importing, onPgn)
            }
        }
        if (state.importing) {
            androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (editor != null) EditorPalette(editor, model)
        ChessBoard(
            position, state.blackAtBottom, state.selected, state.current.move.takeIf { editor == null },
            state.analysis, editor, model::tap, Modifier.fillMaxWidth(),
        )
        if (editor != null) {
            EditorControls(editor, model)
        } else {
            BoardControls(state, model) {
                clipboard.setText(AnnotatedString(position.fen))
                onCopy()
            }
            val result = remember(position) { position.result() }
            when {
                result != null -> {
                    Text(stringResource(resultLabel(result)), style = MaterialTheme.typography.titleMedium, color = Amber)
                    if (result == Position.Result.CHECKMATE) {
                        Text(stringResource(if (position.turn == Side.WHITE) R.string.black_wins else R.string.white_wins))
                    }
                }
                else -> {
                    val top = state.analysis?.variations?.firstOrNull()
                    Evaluation(top?.score?.fromWhite(position.turn), top?.depth, state.analyzing)
                    if (state.analysis != null && state.analysis.variations.isNotEmpty()) {
                        Text(stringResource(R.string.recommended), style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold)
                        state.analysis.variations.forEach { line ->
                            VariationCard(position, line) { model.play(line.moves.first()) }
                        }
                        if (state.analysis.threats.isNotEmpty()) {
                            Text(stringResource(R.string.threat_help), color = ThreatRed, style = MaterialTheme.typography.bodySmall)
                        }
                    } else if (!state.analyzing) {
                        OutlinedButton(onClick = model::analyze) { Text(stringResource(R.string.evaluate)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun BoardControls(state: BoardState, model: ChessViewModel, onCopy: () -> Unit) {
    val white = state.current.position.turn == Side.WHITE
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).clip(RoundedCornerShape(50)).background(if (white) Color.White else Muted))
        Text(stringResource(if (white) R.string.white_turn else R.string.black_turn),
            Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.labelLarge)
        IconButton(onClick = model::startEdit) { Icon(Icons.Default.Edit, stringResource(R.string.edit)) }
        TextButton(onClick = onCopy) { Text(stringResource(R.string.copy_fen)) }
    }
    if (state.frames.size > 1) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { model.goTo(0) }, enabled = state.cursor > 0) { Text(stringResource(R.string.first)) }
            IconButton(onClick = { model.goTo(state.cursor - 1) }, enabled = state.cursor > 0) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.previous))
            }
            Text("${state.cursor} / ${state.frames.lastIndex}", style = MaterialTheme.typography.labelLarge)
            IconButton(onClick = { model.goTo(state.cursor + 1) }, enabled = state.cursor < state.frames.lastIndex) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, stringResource(R.string.next))
            }
            TextButton(onClick = { model.goTo(state.frames.lastIndex) }, enabled = state.cursor < state.frames.lastIndex) {
                Text(stringResource(R.string.last))
            }
        }
        val game = state.game
        if (game != null) Text(gameTitle(game), color = Muted, style = MaterialTheme.typography.labelMedium)
        val moveList = rememberLazyListState()
        LaunchedEffect(state.cursor, state.frames.size) {
            if (state.cursor > 0 &&
                moveList.layoutInfo.visibleItemsInfo.none { it.index == state.cursor - 1 }) {
                moveList.scrollToItem(state.cursor - 1)
            }
        }
        LazyRow(Modifier.fillMaxWidth(), state = moveList, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(state.frames.lastIndex) { index ->
                val frame = state.frames[index + 1]
                Surface(
                    color = if (index + 1 == state.cursor) Accent.copy(alpha = .18f) else Panel,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.clickable { model.goTo(index + 1) },
                ) {
                    val prefix = if (frame.position.turn == Side.BLACK) "${frame.position.fullmove}. " else ""
                    Text(prefix + frame.san.orEmpty(), Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun ActionChip(label: Int, icon: ImageVector, enabled: Boolean = true, onClick: () -> Unit) {
    AssistChip(onClick = onClick, enabled = enabled, label = { Text(stringResource(label), maxLines = 1) },
        leadingIcon = { Icon(icon, null, Modifier.size(16.dp)) })
}

@Composable
private fun Evaluation(score: Score?, depth: Int?, analyzing: Boolean) {
    val whiteShare by animateFloatAsState(
        when {
            score?.mate != null -> if (score.mate > 0) .98f else .02f
            score?.centipawns != null -> (.5 + .48 * kotlin.math.tanh(score.centipawns / 420.0)).toFloat()
            else -> .5f
        }, label = "advantage",
    )
    Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth().animateContentSize()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (analyzing) stringResource(R.string.analyzing) else evaluationLabel(score),
                    Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                if (analyzing) CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp)
                if (score != null) Text(scoreText(score), color = Accent, fontWeight = FontWeight.Bold)
            }
            Row(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50))) {
                Spacer(Modifier.weight(whiteShare).height(6.dp).background(Color(0xFFE4EFE5)))
                Spacer(Modifier.weight(1f - whiteShare).height(6.dp).background(Color(0xFF545965)))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.white), color = Muted, style = MaterialTheme.typography.labelSmall)
                if (depth != null) Text(stringResource(R.string.line_depth, depth), color = Muted, style = MaterialTheme.typography.labelSmall)
                Text(stringResource(R.string.black), color = Muted, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun VariationCard(position: Position, line: Variation, play: () -> Unit) {
    val primary = line.rank == 1
    val accent = if (primary) Accent else Amber
    val san = remember(position, line) {
        var current = position
        buildList {
            for (move in line.moves.take(10)) {
                val legal = current.legalMoves()
                if (move !in legal) break
                add(current.san(move, legal))
                current = current.after(move)
            }
        }
    }
    Card(onClick = play, colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 4.dp, height = 42.dp).clip(RoundedCornerShape(4.dp)).background(accent))
            Column(Modifier.weight(1f)) {
                Text(stringResource(if (primary) R.string.best_move else R.string.alternative),
                    color = accent, style = MaterialTheme.typography.labelSmall)
                Text(san.firstOrNull() ?: line.moves.first().uci, style = MaterialTheme.typography.titleLarge,
                    fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
                if (san.size > 1) Text(san.joinToString(" "), color = Muted, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            }
            Text(scoreText(line.score.fromWhite(position.turn)), color = accent, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun GamePicker(games: List<Game>, onGame: (Game) -> Unit, dismiss: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(stringResource(R.string.choose_game)) },
        text = {
            LazyColumn(Modifier.height(260.dp)) {
                items(games.size) { i ->
                    val game = games[i]
                    TextButton(onClick = { onGame(game) }) {
                        Text(if (game.white == null && game.black == null) stringResource(R.string.game_number, i + 1) else gameTitle(game))
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) } })
}

@Composable
private fun HistoryPage(history: List<AnalysisRecord>, onOpen: (AnalysisRecord) -> Unit,
                        onClear: () -> Unit, modifier: Modifier) {
    var confirm by remember { mutableStateOf(false) }
    LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.saved_analyses), Modifier.weight(1f),
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                if (history.isNotEmpty()) TextButton(onClick = { confirm = true }) { Text(stringResource(R.string.history_clear)) }
            }
            if (history.isEmpty()) Text(stringResource(R.string.history_empty), color = Muted)
        }
        items(history, key = AnalysisRecord::fen) { record ->
            Card(onClick = { onOpen(record) }, modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(record.san, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium)
                        Text(scoreText(Score(record.scoreCp, record.mate)), color = Accent)
                    }
                    Text(record.fen, color = Muted, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${stringResource(R.string.line_depth, record.depth)} · ${DateFormat.getDateTimeInstance().format(Date(record.createdAt))}",
                        color = Muted, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text(stringResource(R.string.history_clear)) },
        text = { Text(stringResource(R.string.history_confirm)) }, confirmButton = {
            TextButton(onClick = { onClear(); confirm = false }) { Text(stringResource(R.string.delete), color = ThreatRed) }
        }, dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } })
}

@Composable
private fun SettingsPage(depth: Int, onDepth: (Int) -> Unit, modifier: Modifier) {
    var draft by remember(depth) { mutableFloatStateOf(depth.toFloat()) }
    var showLicenses by remember { mutableStateOf(false) }
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(stringResource(R.string.settings), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.depth_control), style = MaterialTheme.typography.titleMedium)
                    Text(draft.roundToInt().toString(), color = Accent, fontWeight = FontWeight.Bold)
                }
                Slider(value = draft, onValueChange = { draft = it }, valueRange = 6f..22f, steps = 15,
                    onValueChangeFinished = { onDepth(draft.roundToInt()) })
                Text(stringResource(R.string.depth_help), color = Muted, style = MaterialTheme.typography.bodySmall)
            }
        }
        HorizontalDivider()
        Text(stringResource(R.string.app_about), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.privacy), color = Muted)
        Text(stringResource(R.string.threat_help), color = Muted)
        TextButton(onClick = { showLicenses = true }) { Text(stringResource(R.string.licenses)) }
    }
    if (showLicenses) AlertDialog(onDismissRequest = { showLicenses = false }, title = { Text(stringResource(R.string.licenses)) },
        text = { Text("Chess Assistant · GPL-3.0-only\nStockfish 17.1 · GPL-3.0\nOpenCV · Apache 2.0\nAndroidX · Apache 2.0\nCburnett · Colin M. L. Burnett · GPL-2.0-or-later") },
        confirmButton = { TextButton(onClick = { showLicenses = false }) { Text(stringResource(R.string.done)) } })
}

@Composable
private fun gameTitle(game: Game): String {
    val unknown = stringResource(R.string.unknown_player)
    return "${game.white ?: unknown} – ${game.black ?: unknown}" + (game.result?.let { " · $it" } ?: "")
}

@Composable
private fun scoreText(score: Score): String = when {
    score.mate != null -> (if (score.mate < 0) "−" else "+") + stringResource(R.string.score_mate, abs(score.mate))
    score.centipawns != null -> "%+.2f".format(score.centipawns / 100.0)
    else -> "–"
}

@Composable
private fun evaluationLabel(score: Score?): String = when {
    score == null -> stringResource(R.string.no_score)
    score.mate != null -> stringResource(if (score.mate > 0) R.string.white_mate else R.string.black_mate, abs(score.mate))
    (score.centipawns ?: 0) > 20 -> stringResource(R.string.white_ahead)
    (score.centipawns ?: 0) < -20 -> stringResource(R.string.black_ahead)
    else -> stringResource(R.string.equal)
}

private fun resultLabel(result: Position.Result): Int = when (result) {
    Position.Result.CHECKMATE -> R.string.checkmate
    Position.Result.STALEMATE -> R.string.stalemate
    Position.Result.INSUFFICIENT -> R.string.insufficient
    Position.Result.SEVENTY_FIVE_MOVES -> R.string.seventy_five
}
