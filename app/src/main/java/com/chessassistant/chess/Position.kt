package com.chessassistant.chess

enum class Side { WHITE, BLACK;
    val opposite get() = if (this == WHITE) BLACK else WHITE
    fun owns(piece: Char) = piece != '.' && (piece.isUpperCase() == (this == WHITE))
    fun piece(kind: Char) = if (this == WHITE) kind.uppercaseChar() else kind.lowercaseChar()
}

fun squareName(square: Int) = "${'a' + square % 8}${'1' + square / 8}"
fun squareIndex(name: String): Int? =
    if (name.length == 2 && name[0] in 'a'..'h' && name[1] in '1'..'8')
        (name[1] - '1') * 8 + (name[0] - 'a') else null

data class Move(val from: Int, val to: Int, val promotion: Char? = null) {
    val uci get() = squareName(from) + squareName(to) + (promotion ?: "")
    companion object {
        fun fromUci(value: String): Move? {
            if (value.length !in 4..5) return null
            val from = squareIndex(value.substring(0, 2)) ?: return null
            val to = squareIndex(value.substring(2, 4)) ?: return null
            val promotion = value.getOrNull(4)
            if (promotion != null && promotion !in "qrbn") return null
            return Move(from, to, promotion)
        }
    }
}

data class Position(
    val squares: String,
    val turn: Side,
    val castling: String = "",
    val enPassant: Int? = null,
    val halfmove: Int = 0,
    val fullmove: Int = 1,
) {
    val fen: String
        get() {
            val placement = (7 downTo 0).joinToString("/") { rank ->
                squares.substring(rank * 8, rank * 8 + 8)
                    .replace(Regex("\\.+")) { it.value.length.toString() }
            }
            return "$placement ${if (turn == Side.WHITE) "w" else "b"} " +
                "${castling.ifEmpty { "-" }} ${enPassant?.let(::squareName) ?: "-"} $halfmove $fullmove"
        }

    fun isAttacked(square: Int, by: Side): Boolean {
        val file = square % 8
        val rank = square / 8
        val pawnRank = rank + if (by == Side.WHITE) -1 else 1
        for (df in listOf(-1, 1)) {
            if (pieceAt(file + df, pawnRank) == by.piece('p')) return true
        }
        if (knightSteps.any { (df, dr) -> pieceAt(file + df, rank + dr) == by.piece('n') }) return true
        for ((df, dr) in kingSteps) {
            var x = file + df
            var y = rank + dr
            var distance = 1
            while (x in 0..7 && y in 0..7) {
                val piece = squares[y * 8 + x]
                if (piece != '.') {
                    val slider = if (df == 0 || dr == 0) 'r' else 'b'
                    if (piece == by.piece('q') || piece == by.piece(slider) ||
                        (distance == 1 && piece == by.piece('k'))) return true
                    break
                }
                x += df
                y += dr
                distance++
            }
        }
        return false
    }

    fun inCheck(side: Side = turn): Boolean =
        squares.indexOf(side.piece('k')).let { it >= 0 && isAttacked(it, side.opposite) }

    fun legalMoves(): List<Move> = buildList {
        for (from in squares.indices) {
            val piece = squares[from]
            if (!turn.owns(piece)) continue
            val file = from % 8
            val rank = from / 8
            fun addMove(to: Int) {
                val moves = if (piece.lowercaseChar() == 'p' && to / 8 in listOf(0, 7))
                    "qrbn".map { Move(from, to, it) } else listOf(Move(from, to))
                moves.filterTo(this) { !after(it).inCheck(turn) }
            }
            when (piece.lowercaseChar()) {
                'p' -> {
                    val dir = if (turn == Side.WHITE) 1 else -1
                    val nextRank = rank + dir
                    if (nextRank !in 0..7) continue
                    if (pieceAt(file, nextRank) == '.') {
                        addMove(from + dir * 8)
                        if (rank == (if (dir == 1) 1 else 6) && pieceAt(file, rank + dir * 2) == '.') {
                            addMove(from + dir * 16)
                        }
                    }
                    for (df in listOf(-1, 1)) {
                        if (file + df !in 0..7) continue
                        val to = nextRank * 8 + file + df
                        val target = squares[to]
                        if (turn.opposite.owns(target) && target.lowercaseChar() != 'k' ||
                            to == enPassant && target == '.' && squares[from + df] == turn.opposite.piece('p')) {
                            addMove(to)
                        }
                    }
                }
                'n', 'k', 'b', 'r', 'q' -> {
                    val kind = piece.lowercaseChar()
                    val steps = when (kind) {
                        'n' -> knightSteps
                        'b' -> diagonalSteps
                        'r' -> straightSteps
                        else -> kingSteps
                    }
                    for ((df, dr) in steps) {
                        var x = file + df
                        var y = rank + dr
                        while (x in 0..7 && y in 0..7) {
                            val to = y * 8 + x
                            val target = squares[to]
                            if (turn.owns(target) || target.lowercaseChar() == 'k') break
                            addMove(to)
                            if (kind in "nk" || target != '.') break
                            x += df
                            y += dr
                        }
                    }
                    if (kind == 'k' && from == (if (turn == Side.WHITE) 4 else 60)) {
                        if (turn.piece('k') in castling && squares[from + 3] == turn.piece('r') &&
                            squares[from + 1] == '.' && squares[from + 2] == '.' &&
                            !inCheck() && !after(Move(from, from + 1)).inCheck(turn)) addMove(from + 2)
                        if (turn.piece('q') in castling && squares[from - 4] == turn.piece('r') &&
                            (1..3).all { squares[from - it] == '.' } &&
                            !inCheck() && !after(Move(from, from - 1)).inCheck(turn)) addMove(from - 2)
                    }
                }
            }
        }
    }

    /** Applies a move returned by legalMoves. */
    fun after(move: Move): Position {
        val board = squares.toCharArray()
        val piece = board[move.from]
        val target = board[move.to]
        val pawn = piece.lowercaseChar() == 'p'
        board[move.from] = '.'
        board[move.to] = move.promotion?.let(turn::piece) ?: piece
        val captureEp = pawn && move.to == enPassant && target == '.' && move.from % 8 != move.to % 8
        if (captureEp) board[move.from / 8 * 8 + move.to % 8] = '.'
        if (piece.lowercaseChar() == 'k' && kotlin.math.abs(move.to - move.from) == 2) {
            val short = move.to > move.from
            board[move.from + if (short) 3 else -4] = '.'
            board[move.from + if (short) 1 else -1] = turn.piece('r')
        }
        val rights = castling.filter { flag ->
            val rookHome = rookHomes.getValue(flag)
            rookHome != move.from && rookHome != move.to &&
                !(piece.lowercaseChar() == 'k' && turn.owns(flag))
        }
        return Position(
            board.concatToString(), turn.opposite, rights,
            if (pawn && kotlin.math.abs(move.to - move.from) == 16) (move.to + move.from) / 2 else null,
            if (pawn || target != '.' || captureEp) 0 else (halfmove + 1).coerceAtMost(100_000),
            (fullmove + if (turn == Side.BLACK) 1 else 0).coerceAtMost(100_000),
        )
    }

    fun san(move: Move, legal: List<Move> = legalMoves(), annotate: Boolean = true): String {
        val kind = squares[move.from].uppercaseChar()
        val text = if (kind == 'K' && kotlin.math.abs(move.to - move.from) == 2) {
            if (move.to > move.from) "O-O" else "O-O-O"
        } else {
            val capture = squares[move.to] != '.' || kind == 'P' && move.to == enPassant
            val origin = squareName(move.from)
            val rivals = legal.filter { it.to == move.to && it.from != move.from && squares[it.from] == squares[move.from] }
            val prefix = when {
                kind == 'P' -> if (capture) origin.take(1) else ""
                rivals.isEmpty() -> "$kind"
                rivals.none { it.from % 8 == move.from % 8 } -> "$kind${origin[0]}"
                rivals.none { it.from / 8 == move.from / 8 } -> "$kind${origin[1]}"
                else -> "$kind$origin"
            }
            prefix + (if (capture) "x" else "") + squareName(move.to) +
                (move.promotion?.let { "=${it.uppercaseChar()}" } ?: "")
        }
        if (!annotate) return text
        val next = after(move)
        return if (!next.inCheck()) text else text + if (next.legalMoves().isEmpty()) "#" else "+"
    }

    fun validation(): Problem? {
        if (squares.count { it == 'K' } != 1 || squares.count { it == 'k' } != 1) return Problem.KINGS
        if (squares.take(8).any { it == 'P' || it == 'p' } ||
            squares.takeLast(8).any { it == 'P' || it == 'p' }) return Problem.PAWNS
        if (inCheck(turn.opposite)) return Problem.CHECK
        if (castling.any { flag ->
                val rook = rookHomes.getValue(flag)
                squares[rook] != if (flag.isUpperCase()) 'R' else 'r'
            } || castling.any { if (it.isUpperCase()) squares[4] != 'K' else squares[60] != 'k' }) {
            return Problem.CASTLING
        }
        enPassant?.let { target ->
            val rank = if (turn == Side.WHITE) 5 else 2
            val offset = if (turn == Side.WHITE) 8 else -8
            if (target / 8 != rank || squares[target] != '.' ||
                squares[target - offset] != turn.opposite.piece('p') ||
                squares[target + offset] != '.' || halfmove != 0) return Problem.EN_PASSANT
        }
        for (side in Side.entries) {
            val own = squares.filter(side::owns)
            val pawns = own.count { it.lowercaseChar() == 'p' }
            val promotions = "qnbr".sumOf { kind ->
                (own.count { it == side.piece(kind) } - if (kind == 'q') 1 else 2).coerceAtLeast(0)
            }
            if (own.length > 16 || pawns + promotions > 8) return Problem.MATERIAL
        }
        return null
    }

    fun result(moves: List<Move> = legalMoves()): Result? = when {
        moves.isEmpty() -> if (inCheck()) Result.CHECKMATE else Result.STALEMATE
        halfmove >= 150 -> Result.SEVENTY_FIVE_MOVES
        insufficientMaterial() -> Result.INSUFFICIENT
        else -> null
    }

    private fun insufficientMaterial(): Boolean {
        val pieces = squares.indices.filter { squares[it].lowercaseChar() in "pnbrq" }
        return pieces.isEmpty() ||
            pieces.size == 1 && squares[pieces.first()].lowercaseChar() in "bn" ||
            pieces.all { squares[it].lowercaseChar() == 'b' } &&
            pieces.map { (it / 8 + it % 8) % 2 }.distinct().size == 1
    }

    private fun pieceAt(file: Int, rank: Int) = if (file in 0..7 && rank in 0..7) squares[rank * 8 + file] else '.'

    enum class Problem { KINGS, PAWNS, CHECK, CASTLING, EN_PASSANT, MATERIAL }
    enum class Result { CHECKMATE, STALEMATE, INSUFFICIENT, SEVENTY_FIVE_MOVES }

    companion object {
        const val INITIAL_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        val initial get() = parse(INITIAL_FEN)
        val empty get() = Position(".".repeat(64), Side.WHITE)
        private val rookHomes = mapOf('K' to 7, 'Q' to 0, 'k' to 63, 'q' to 56)
        private val straightSteps = listOf(0 to 1, 0 to -1, 1 to 0, -1 to 0)
        private val diagonalSteps = listOf(1 to 1, -1 to 1, 1 to -1, -1 to -1)
        private val kingSteps = straightSteps + diagonalSteps
        private val knightSteps = listOf(1 to 2, 2 to 1, 2 to -1, 1 to -2, -1 to -2, -2 to -1, -2 to 1, -1 to 2)

        fun parse(fen: String): Position {
            val fields = fen.trim().split(Regex("\\s+"))
            require(fields.size == 6)
            val (placement, side, flags, ep) = fields
            val rows = placement.split('/').map { row ->
                buildString {
                    for (ch in row) when (ch) {
                        in '1'..'8' -> append(".".repeat(ch.digitToInt()))
                        in "PNBRQKpnbrqk" -> append(ch)
                        else -> throw IllegalArgumentException("FEN")
                    }
                }.also { require(it.length == 8) }
            }
            require(rows.size == 8)
            val turn = when (side) {
                "w" -> Side.WHITE
                "b" -> Side.BLACK
                else -> throw IllegalArgumentException("FEN")
            }
            require(flags == "-" || flags.all { it in "KQkq" } && flags.toSet().size == flags.length)
            val halfmove = fields[4].toIntOrNull() ?: -1
            val fullmove = fields[5].toIntOrNull() ?: 0
            require(halfmove in 0..100_000 && fullmove in 1..100_000)
            return Position(
                rows.reversed().joinToString(""), turn, "KQkq".filter { it in flags },
                if (ep == "-") null else requireNotNull(squareIndex(ep)), halfmove, fullmove,
            )
        }
    }
}
