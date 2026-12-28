package com.hxe.xiangqi

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Local-only first-pass board locator for the wood-board layout used by
 * WeChat "天天象棋". It detects the 9x10 grid from dark line projections.
 *
 * This deliberately does NOT guess piece identities. A board is reported only
 * when both axes contain a plausible, near-uniform set of grid lines.
 */
object BoardVision {
    data class Board(
        val left: Int, val top: Int, val right: Int, val bottom: Int,
        val xLines: List<Int>, val yLines: List<Int>,
        val confidence: Float
    )

    fun locate(bitmap: Bitmap): Board? {
        if (bitmap.width < 240 || bitmap.height < 300) return null
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        // Restrict search to the central play area; avoid status/navigation bars.
        val x0 = (w * 0.04f).toInt()
        val x1 = (w * 0.96f).toInt()
        val y0 = (h * 0.08f).toInt()
        val y1 = (h * 0.92f).toInt()

        val xProjection = IntArray(x1 - x0)
        val yProjection = IntArray(y1 - y0)
        val sampleStep = max(1, min(w, h) / 700)

        var y = y0
        while (y < y1) {
            var x = x0
            while (x < x1) {
                val c = pixels[y * w + x]
                val r = Color.red(c); val g = Color.green(c); val b = Color.blue(c)
                val luminance = (r * 299 + g * 587 + b * 114) / 1000
                // Board grid strokes are generally dark and low-luminance.
                if (luminance < 105 && max(r, max(g, b)) - min(r, min(g, b)) < 95) {
                    xProjection[x - x0]++
                    yProjection[y - y0]++
                }
                x += sampleStep
            }
            y += sampleStep
        }

        val xPeaks = peaks(xProjection, x0, 0.17f * ((y1 - y0) / sampleStep))
        val yPeaks = peaks(yProjection, y0, 0.17f * ((x1 - x0) / sampleStep))
        val xs = bestUniformGroup(xPeaks, 9) ?: return null
        val ys = bestUniformGroup(yPeaks, 10) ?: return null

        val xSpacing = (xs.last() - xs.first()).toFloat() / 8f
        val ySpacing = (ys.last() - ys.first()).toFloat() / 9f
        if (xSpacing < 12f || ySpacing < 12f) return null
        val aspect = (xSpacing / ySpacing)
        if (aspect !in 0.72f..1.38f) return null

        val xError = uniformError(xs)
        val yError = uniformError(ys)
        val confidence = (1f - (xError + yError) * 1.8f).coerceIn(0f, 1f)
        if (confidence < 0.55f) return null

        return Board(xs.first(), ys.first(), xs.last(), ys.last(), xs, ys, confidence)
    }

    private fun peaks(values: IntArray, offset: Int, threshold: Float): List<Pair<Int, Int>> {
        if (values.isEmpty()) return emptyList()
        val smooth = IntArray(values.size)
        for (i in values.indices) {
            var sum = 0
            for (j in max(0, i - 2)..min(values.lastIndex, i + 2)) sum += values[j]
            smooth[i] = sum
        }
        val maxValue = smooth.maxOrNull() ?: return emptyList()
        val minPeak = max(4, (threshold * 5f).toInt())
        val result = mutableListOf<Pair<Int, Int>>()
        var i = 2
        while (i < smooth.size - 2) {
            if (smooth[i] >= minPeak && smooth[i] >= maxValue * 0.10f &&
                smooth[i] >= smooth[i - 1] && smooth[i] >= smooth[i + 1]) {
                result.add((i + offset) to smooth[i])
                i += 3
            } else i++
        }
        return result
    }

    private fun bestUniformGroup(peaks: List<Pair<Int, Int>>, count: Int): List<Int>? {
        if (peaks.size < count) return null
        var best: List<Int>? = null
        var bestScore = Float.MAX_VALUE
        for (start in 0..peaks.size - count) {
            val group = peaks.subList(start, start + count).map { it.first }
            val spacing = (group.last() - group.first()).toFloat() / (count - 1)
            if (spacing <= 0f) continue
            var error = 0f
            for (i in group.indices) {
                val expected = group.first() + spacing * i
                error += abs(group[i] - expected) / spacing
            }
            error /= count
            if (error < bestScore) {
                bestScore = error
                best = group
            }
        }
        return if (bestScore <= 0.16f) best else null
    }

    private fun uniformError(lines: List<Int>): Float {
        val spacing = (lines.last() - lines.first()).toFloat() / (lines.size - 1)
        if (spacing <= 0f) return 1f
        var error = 0f
        for (i in lines.indices) {
            error += abs(lines[i] - (lines.first() + spacing * i)) / spacing
        }
        return error / lines.size
    }
}
