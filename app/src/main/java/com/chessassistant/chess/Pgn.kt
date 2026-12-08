package com.chessassistant.chess

data class Game(
    val white: String?,
    val black: String?,
    val result: String?,
    val positions: List<Position>,
    val moves: List<String>,
    val uciMoves: List<Move>,
)

object Pgn {
    private val tokens = Regex(
        """\[\s*([A-Za-z0-9_]+)\s+"((?:\\.|[^"\\])*)"\s*]|\{[^}]*}|;[^\r\n]*|[()]|[^\s(){}\[\];]+"""
    )
    private val moveNumber = Regex("^\\d+\\.+")
    private val suffix = Regex("[+#?!]+$")
    private val results = setOf("1-0", "0-1", "1/2-1/2", "*")

    fun read(text: String): List<Game> = buildList {
        val tags = mutableMapOf<String, String>()
        val positions = mutableListOf<Position>()
        val moves = mutableListOf<String>()
        val uciMoves = mutableListOf<Move>()
        var variationDepth = 0
        var offset = 0

        fun start() {
            require(tags["Variant"] in listOf(null, "Standard", "Chess", "Normal")) { "Variant" }
            val position = tags["FEN"]?.let(Position::parse) ?: Position.initial
            require(position.validation() == null) { "FEN" }
            positions.add(position)
        }

        fun emit(result: String? = tags["Result"]) {
            if (positions.isEmpty()) start()
            add(Game(tags["White"], tags["Black"], result, positions.toList(), moves.toList(), uciMoves.toList()))
            tags.clear()
            positions.clear()
            moves.clear()
            uciMoves.clear()
        }

        val source = text.removePrefix("\uFEFF")
        for (match in tokens.findAll(source)) {
            require(source.substring(offset, match.range.first).isBlank()) { "PGN" }
            offset = match.range.last + 1
            val token = match.value
            when {
                token.startsWith('{') || token.startsWith(';') -> continue
                token == "(" -> { variationDepth++; continue }
                token == ")" -> { require(variationDepth > 0); variationDepth--; continue }
                variationDepth > 0 -> continue
                token.startsWith('[') -> {
                    if (positions.isNotEmpty()) emit()
                    tags[match.groupValues[1]] = match.groupValues[2].replace(Regex("""\\(["\\])"""), "$1")
                    continue
                }
            }
            val moveText = moveNumber.replaceFirst(token, "").substringBefore('$')
            if (moveText.isBlank() || moveText == "..." || moveText == "e.p.") continue
            if (moveText in results) {
                emit(moveText)
                continue
            }
            if (positions.isEmpty()) start()
            val position = positions.last()
            val legal = position.legalMoves()
            val expected = normalize(moveText)
            val move = legal.singleOrNull { normalize(position.san(it, legal, annotate = false)) == expected || it.uci == expected }
                ?: throw IllegalArgumentException(moveText)
            moves.add(position.san(move, legal))
            uciMoves.add(move)
            positions.add(position.after(move))
        }
        require(variationDepth == 0 && source.substring(offset).isBlank())
        if (tags.isNotEmpty() || positions.isNotEmpty()) emit()
        require(isNotEmpty())
    }

    private fun normalize(value: String) = suffix.replace(value, "").replace('0', 'O').replace("=", "")
}
