package com.chessassistant.vision

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RectF
import android.net.Uri
import com.chessassistant.R
import com.chessassistant.chess.Position
import com.chessassistant.chess.Side
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.core.Rect
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.roundToInt

data class Recognition(
    val position: Position,
    val blackAtBottom: Boolean,
    val orientationUncertain: Boolean,
    val uncertainSquares: Set<Int>,
)

class ScreenshotRecognizer(private val context: Context) {
    suspend fun load(resolver: ContentResolver, uri: Uri): Bitmap = withContext(Dispatchers.IO) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        require(bounds.outWidth > 0 && bounds.outHeight > 0)
        val sample = generateSequence(1) { it * 2 }.first { maxOf(bounds.outWidth, bounds.outHeight) / it <= 1600 }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        requireNotNull(resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) })
    }

    /** crop is in normalized image coordinates. Without a crop, locate the grid from the screenshot. */
    suspend fun recognize(bitmap: Bitmap, crop: RectF? = null): Recognition? = withContext(Dispatchers.Default) {
        check(OpenCVLoader.initLocal()) { "OpenCV" }
        val rgba = Mat()
        val normalized = Mat()
        try {
            Utils.bitmapToMat(bitmap, rgba)
            val rect = crop?.let {
                val x = (it.left * rgba.cols()).roundToInt().coerceIn(0, rgba.cols() - 1)
                val y = (it.top * rgba.rows()).roundToInt().coerceIn(0, rgba.rows() - 1)
                val width = (it.width() * rgba.cols()).roundToInt().coerceIn(1, rgba.cols() - x)
                val height = (it.height() * rgba.rows()).roundToInt().coerceIn(1, rgba.rows() - y)
                Rect(x, y, width, height)
            } ?: (if (crop == null) locate(rgba) else null) ?: return@withContext null
            require(rect.width >= 48 && rect.height >= 48)
            val region = rgba.submat(rect)
            try {
                Imgproc.resize(region, normalized, Size(BOARD.toDouble(), BOARD.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
            } finally {
                region.release()
            }
            val pixels = ByteArray(BOARD * BOARD * 4)
            normalized.get(0, 0, pixels)
            val guesses = (0..63).map { index ->
                coroutineContext.ensureActive()
                classify(pixels, index / 8, index % 8)
            }
            orient(guesses)
        } finally {
            normalized.release()
            rgba.release()
        }
    }

    private suspend fun locate(rgba: Mat): Rect? {
        val gray = Mat()
        val small = Mat()
        try {
            val scale = minOf(1.0, 680.0 / maxOf(rgba.cols(), rgba.rows()))
            Imgproc.resize(rgba, small, Size(), scale, scale, Imgproc.INTER_AREA)
            Imgproc.cvtColor(small, gray, Imgproc.COLOR_RGBA2GRAY)
            val w = gray.cols()
            val h = gray.rows()
            val pixels = ByteArray(w * h)
            gray.get(0, 0, pixels)
            fun pixel(x: Int, y: Int) = pixels[y * w + x].toInt() and 255

            val columns = DoubleArray(w)
            val rows = DoubleArray(h)
            for (y in 2 until h - 2) for (x in 2 until w - 2) {
                val dx = abs(pixel(x + 1, y) - pixel(x - 1, y))
                val dy = abs(pixel(x, y + 1) - pixel(x, y - 1))
                if (dx >= 12) columns[x] += dx.coerceAtMost(75).toDouble()
                if (dy >= 12) rows[y] += dy.coerceAtMost(75).toDouble()
            }
            fun peaks(profile: DoubleArray) = DoubleArray(profile.size) { i ->
                (maxOf(profile[i], profile.getOrElse(i - 1) { 0.0 }, profile.getOrElse(i + 1) { 0.0 }))
            }
            val xPeaks = peaks(columns)
            val yPeaks = peaks(rows)
            var bestScore = 0.0
            var best: Rect? = null
            fun candidates(profile: DoubleArray, pitch: Double): List<Int> {
                val limit = profile.size - (8 * pitch).roundToInt()
                if (limit < 0) return emptyList()
                val scores = DoubleArray(limit + 1) { left ->
                    (1..7).sumOf { profile[left + (it * pitch).roundToInt()] }
                }
                return buildList {
                    repeat(minOf(6, scores.size)) {
                        val i = scores.indices.maxBy { scores[it] }
                        if (scores[i] <= 0.0 && isNotEmpty()) return@buildList
                        add(i)
                        for (neighbor in (i - 2).coerceAtLeast(0)..(i + 2).coerceAtMost(limit)) scores[neighbor] = -1.0
                    }
                }
            }
            for (step in 36..(minOf(w, h) / 2)) {
                coroutineContext.ensureActive()
                val pitch = step / 4.0
                val size = (pitch * 8).roundToInt()
                val xs = candidates(xPeaks, pitch)
                val ys = candidates(yPeaks, pitch)
                for (y in ys) for (x in xs) {
                    val colors = IntArray(64) { index ->
                        val left = x + (index % 8) * pitch
                        val top = y + (index / 8) * pitch
                        // These samples avoid most piece silhouettes and coordinate labels.
                        val a = pixel((left + 0.15 * pitch).toInt(), (top + 0.18 * pitch).toInt())
                        val b = pixel((left + 0.84 * pitch).toInt(), (top + 0.18 * pitch).toInt())
                        val c = pixel((left + 0.82 * pitch).toInt(), (top + 0.83 * pitch).toInt())
                        a + b + c - minOf(a, b, c) - maxOf(a, b, c)
                    }
                    val light = colors.indices.filter { ((it / 8 + it % 8) and 1) == 0 }.map { colors[it] }.sorted()[16]
                    val dark = colors.indices.filter { ((it / 8 + it % 8) and 1) == 1 }.map { colors[it] }.sorted()[16]
                    val contrast = light - dark
                    if (contrast < 17) continue
                    val good = colors.indices.count { index ->
                        val expected = if (((index / 8 + index % 8) and 1) == 0) light else dark
                        abs(colors[index] - expected) <= maxOf(12, contrast / 3)
                    }
                    if (good < 52) continue
                    // Test actual checkerboard transitions within the candidate. A slightly oversized
                    // crop can match every corner sample while shifting all the piece silhouettes.
                    var edgeSupport = 0
                    for (line in 1..7) for (cell in 0..7) {
                        val seam = (line * pitch).roundToInt()
                        val middle = ((cell + 0.5) * pitch).roundToInt()
                        val direction = if ((line + cell) % 2 == 0) 1 else -1
                        val horizontal = direction * (pixel(x + seam + 2, y + middle) - pixel(x + seam - 2, y + middle))
                        val vertical = direction * (pixel(x + middle, y + seam + 2) - pixel(x + middle, y + seam - 2))
                        edgeSupport += horizontal.coerceIn(0, contrast) + vertical.coerceIn(0, contrast)
                    }
                    val coverage = edgeSupport / (112.0 * contrast)
                    if (coverage < 0.35) continue
                    val score = good * 3.0 + contrast * 0.15 + size * 0.04 + coverage * 220.0
                    if (score > bestScore) {
                        bestScore = score
                        best = Rect(x, y, size, size)
                    }
                }
            }
            val grid = best ?: return null
            fun fit(start: Int, across: Int, horizontal: Boolean): Pair<Double, Double> {
                val pitch = grid.width / 8.0
                val seams = (1..7).map { line ->
                    val predicted = start + (line * pitch).roundToInt()
                    (predicted - 3..predicted + 3).maxBy { seam ->
                        (0..7).sumOf { cell ->
                            val mid = across + ((cell + 0.5) * pitch).roundToInt()
                            val delta = if (horizontal) pixel(seam, mid) - pixel(seam - 1, mid)
                            else pixel(mid, seam) - pixel(mid, seam - 1)
                            val expected = if ((line + cell) % 2 == 0) delta else -delta
                            expected.coerceIn(0, 100)
                        } - abs(seam - predicted)
                    }
                }
                // Fit the seven interior seams, then extrapolate the two undisplayed edges.
                val center = seams.average()
                val spacing = seams.indices.sumOf { (it - 3) * (seams[it] - center) } / 28.0
                return center - 4 * spacing to center + 4 * spacing
            }
            val (left, right) = fit(grid.x, grid.y, horizontal = true)
            val (top, bottom) = fit(grid.y, grid.x, horizontal = false)
            val x = (left / scale).roundToInt().coerceIn(0, rgba.cols() - 1)
            val y = (top / scale).roundToInt().coerceIn(0, rgba.rows() - 1)
            val endX = (right / scale).roundToInt().coerceIn(x + 1, rgba.cols())
            val endY = (bottom / scale).roundToInt().coerceIn(y + 1, rgba.rows())
            return Rect(x, y, endX - x, endY - y)
        } finally {
            gray.release()
            small.release()
        }
    }

    private data class Guess(val piece: Char, val uncertain: Boolean)
    private data class Template(val piece: Char, val pixels: IntArray)

    private val templates by lazy {
        PIECES.flatMap { (piece, resource) ->
            val bitmap = BitmapFactory.decodeResource(context.resources, resource)
            try {
                listOf(36, 40, 44).map { size ->
                    val scaled = Bitmap.createScaledBitmap(bitmap, size, size, true)
                    try {
                        val data = IntArray(TILE * TILE)
                        val inset = ((TILE - size) / 2).coerceAtLeast(0)
                        val crop = ((size - TILE) / 2).coerceAtLeast(0)
                        val span = minOf(TILE, size)
                        scaled.getPixels(data, inset * TILE + inset, TILE, crop, crop, span, span)
                        Template(piece, data)
                    } finally {
                        scaled.recycle()
                    }
                }
            } finally {
                bitmap.recycle()
            }
        }
    }

    private fun classify(board: ByteArray, row: Int, col: Int): Guess {
        fun component(x: Int, y: Int, channel: Int): Int =
            board[((row * TILE + y) * BOARD + col * TILE + x) * 4 + channel].toInt() and 255
        val samples = listOf(5 to 5, 8 to 8, 34 to 6, 33 to 9, 6 to 29, 33 to 33, 31 to 35)
        val background = IntArray(3) { channel ->
            samples.map { (x, y) -> component(x, y, channel) }.sorted()[samples.size / 2]
        }
        val observed = IntArray(TILE * TILE * 3) { i -> component((i / 3) % TILE, i / 3 / TILE, i % 3) }
        fun loss(template: IntArray?): Int {
            var error = 0
            for (y in 4 until TILE - 4) for (x in 4 until TILE - 4) {
                val index = y * TILE + x
                val argb = template?.get(index) ?: 0
                val alpha = argb ushr 24
                for (channel in 0..2) {
                    val ink = (argb ushr (16 - 8 * channel)) and 255
                    val prediction = (ink * alpha + background[channel] * (255 - alpha)) / 255
                    error += abs(observed[index * 3 + channel] - prediction).coerceAtMost(150)
                }
            }
            return error
        }
        val empty = loss(null)
        if (empty < 8000) return Guess('.', false)
        val results = templates.groupBy { it.piece }.map { (piece, variants) ->
            piece to variants.minOf { loss(it.pixels) }
        }.sortedBy { it.second }
        val (piece, score) = results.first()
        if (score > empty * 0.92) return Guess('.', true)
        val uncertain = score > empty * 0.60 || results[1].second < score * 1.14
        return Guess(piece, uncertain)
    }

    private fun orient(guesses: List<Guess>): Recognition {
        var evidence = 0
        for ((index, guess) in guesses.withIndex()) {
            if (guess.piece == '.' || guess.uncertain) continue
            val weight = if (guess.piece.lowercaseChar() == 'p') 1 else 2
            val side = if (Side.WHITE.owns(guess.piece)) 1 else -1
            evidence += (2 * (index / 8) - 7) * weight * side
        }
        val flipped = evidence < -12
        val squares = CharArray(64)
        val uncertain = mutableSetOf<Int>()
        guesses.forEachIndexed { index, guess ->
            val x = index % 8
            val y = index / 8
            val square = if (flipped) y * 8 + 7 - x else (7 - y) * 8 + x
            squares[square] = guess.piece
            if (guess.uncertain) uncertain.add(square)
        }
        return Recognition(Position(squares.concatToString(), Side.WHITE), flipped, abs(evidence) <= 12, uncertain)
    }

    companion object {
        private const val TILE = 40
        private const val BOARD = 8 * TILE
        val PIECES = mapOf(
            'P' to R.drawable.wp, 'N' to R.drawable.wn, 'B' to R.drawable.wb,
            'R' to R.drawable.wr, 'Q' to R.drawable.wq, 'K' to R.drawable.wk,
            'p' to R.drawable.bp, 'n' to R.drawable.bn, 'b' to R.drawable.bb,
            'r' to R.drawable.br, 'q' to R.drawable.bq, 'k' to R.drawable.bk,
        )
    }
}
