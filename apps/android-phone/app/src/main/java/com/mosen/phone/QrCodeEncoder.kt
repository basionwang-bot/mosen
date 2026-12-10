package com.mosen.phone

import kotlin.math.abs
import kotlin.math.max

/**
 * Minimal, zero-dependency ISO/IEC 18004 QR Code encoder (Byte mode, ECC Level M, Versions 1–10).
 * Produces crisp scannable matrices for pairing URLs up to 213 UTF-8 bytes without external SDKs.
 */
data class QrMatrix(
    val version: Int,
    val size: Int,
    val modules: BooleanArray,
) {
    fun isDark(row: Int, col: Int): Boolean = modules[row * size + col]
}

object QrCodeEncoder {
    private data class VersionSpec(
        val version: Int,
        val totalDataCodewords: Int,
        val eccPerBlock: Int,
        val blocks: List<Pair<Int, Int>>,
        val alignment: IntArray,
    )

    // ISO/IEC 18004 Table 9 (Error Correction Level M) & Table E.1 (Alignment Pattern Locations).
    private val versionSpecs = listOf(
        VersionSpec(1, 16, 10, listOf(1 to 16), intArrayOf()),
        VersionSpec(2, 28, 16, listOf(1 to 28), intArrayOf(6, 18)),
        VersionSpec(3, 44, 26, listOf(1 to 44), intArrayOf(6, 22)),
        VersionSpec(4, 64, 18, listOf(2 to 32), intArrayOf(6, 26)),
        VersionSpec(5, 86, 24, listOf(2 to 43), intArrayOf(6, 30)),
        VersionSpec(6, 108, 16, listOf(4 to 27), intArrayOf(6, 34)),
        VersionSpec(7, 124, 18, listOf(4 to 31), intArrayOf(6, 22, 38)),
        VersionSpec(8, 154, 22, listOf(2 to 38, 2 to 39), intArrayOf(6, 24, 42)),
        VersionSpec(9, 182, 22, listOf(3 to 36, 2 to 37), intArrayOf(6, 26, 46)),
        VersionSpec(10, 216, 26, listOf(4 to 43, 1 to 44), intArrayOf(6, 28, 50)),
    )

    fun encode(text: String): QrMatrix {
        val rawBytes = text.toByteArray(Charsets.UTF_8)
        val bytes = IntArray(rawBytes.size) { rawBytes[it].toInt() and 0xFF }
        val spec = pickVersion(bytes.size)
        val size = spec.version * 4 + 17
        val codewords = interleaveBlocks(encodeDataCodewords(bytes, spec), spec)

        val base = IntArray(size * size)
        val isFunction = BooleanArray(size * size)
        fun setFunc(r: Int, c: Int, dark: Boolean) {
            if (r < 0 || c < 0 || r >= size || c >= size) return
            val idx = r * size + c
            base[idx] = if (dark) 1 else 0
            isFunction[idx] = true
        }

        // Finder patterns + 1-module white separator.
        fun drawFinder(top: Int, left: Int) {
            for (dy in -1..7) {
                for (dx in -1..7) {
                    val dark = dx in 0..6 && dy in 0..6 && (
                        dx == 0 || dx == 6 || dy == 0 || dy == 6 || (dx in 2..4 && dy in 2..4)
                        )
                    setFunc(top + dy, left + dx, dark)
                }
            }
        }
        drawFinder(0, 0)
        drawFinder(0, size - 7)
        drawFinder(size - 7, 0)

        // Timing patterns.
        for (i in 0 until size) {
            if (!isFunction[6 * size + i]) setFunc(6, i, i % 2 == 0)
            if (!isFunction[i * size + 6]) setFunc(i, 6, i % 2 == 0)
        }

        // Alignment patterns.
        for (r in spec.alignment) {
            for (c in spec.alignment) {
                val overlapsFinder =
                    (r <= 8 && c <= 8) || (r <= 8 && c >= size - 8) || (r >= size - 8 && c <= 8)
                if (overlapsFinder) continue
                for (dy in -2..2) {
                    for (dx in -2..2) {
                        val dist = max(abs(dx), abs(dy))
                        setFunc(r + dy, c + dx, dist != 1)
                    }
                }
            }
        }

        // Reserve format info cells + dark module.
        for (i in 0..8) {
            if (i != 6) {
                setFunc(8, i, false)
                setFunc(i, 8, false)
            }
        }
        for (i in 0 until 8) {
            setFunc(8, size - 1 - i, false)
            setFunc(size - 1 - i, 8, false)
        }
        setFunc(size - 8, 8, true)

        // Version info (Versions 7+).
        if (spec.version >= 7) {
            val vBits = versionBits(spec.version)
            for (i in 0 until 18) {
                val dark = ((vBits ushr i) and 1) != 0
                val a = i / 3
                val b = size - 11 + (i % 3)
                setFunc(a, b, dark)
                setFunc(b, a, dark)
            }
        }

        // Zigzag placement of interleaved codewords (MSB first).
        var bitIndex = 0
        val totalBits = codewords.size * 8
        var upward = true
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right = 5
            for (step in 0 until size) {
                val row = if (upward) size - 1 - step else step
                for (dx in 0..1) {
                    val col = right - dx
                    val idx = row * size + col
                    if (isFunction[idx]) continue
                    val bit = if (bitIndex < totalBits) {
                        val value = (codewords[bitIndex ushr 3] ushr (7 - (bitIndex and 7))) and 1
                        bitIndex += 1
                        value
                    } else {
                        0
                    }
                    base[idx] = bit
                }
            }
            upward = !upward
            right -= 2
        }

        // Pick mask pattern (0..7) with the lowest penalty score.
        var bestModules = IntArray(size * size)
        var bestPenalty = Int.MAX_VALUE
        for (mask in 0 until 8) {
            val candidate = base.copyOf()
            for (r in 0 until size) {
                for (c in 0 until size) {
                    val idx = r * size + c
                    if (!isFunction[idx] && maskMatches(mask, r, c)) {
                        candidate[idx] = candidate[idx] xor 1
                    }
                }
            }
            placeFormatBits(candidate, size, mask)
            val score = penaltyScore(candidate, size)
            if (score < bestPenalty) {
                bestPenalty = score
                bestModules = candidate
            }
        }

        return QrMatrix(
            version = spec.version,
            size = size,
            modules = BooleanArray(size * size) { bestModules[it] != 0 },
        )
    }

    private fun gfMultiply(a: Int, b: Int): Int {
        var result = 0
        var x = a and 0xFF
        var y = b and 0xFF
        for (i in 0 until 8) {
            if ((y and 1) != 0) result = result xor x
            val carry = (x and 0x80) != 0
            x = (x shl 1) and 0xFF
            if (carry) x = x xor 0x1D
            y = y ushr 1
        }
        return result
    }

    private fun reedSolomonGenerator(degree: Int): IntArray {
        var poly = intArrayOf(1)
        var root = 1
        for (i in 0 until degree) {
            val next = IntArray(poly.size + 1)
            for (j in poly.indices) {
                next[j] = next[j] xor poly[j]
                next[j + 1] = next[j + 1] xor gfMultiply(poly[j], root)
            }
            poly = next
            root = gfMultiply(root, 2)
        }
        return poly
    }

    private fun reedSolomonRemainder(data: IntArray, eccLength: Int): IntArray {
        val gen = reedSolomonGenerator(eccLength)
        val rem = IntArray(eccLength)
        for (byte in data) {
            val factor = byte xor rem[0]
            for (i in 0 until eccLength - 1) {
                rem[i] = rem[i + 1]
            }
            rem[eccLength - 1] = 0
            if (factor != 0) {
                for (i in 0 until eccLength) {
                    rem[i] = rem[i] xor gfMultiply(gen[i + 1], factor)
                }
            }
        }
        return rem
    }

    private fun pickVersion(byteLength: Int): VersionSpec {
        for (spec in versionSpecs) {
            val countBits = if (spec.version < 10) 8 else 16
            val capacityBytes = (spec.totalDataCodewords * 8 - 4 - countBits) / 8
            if (byteLength <= capacityBytes) return spec
        }
        throw IllegalArgumentException("QR payload length $byteLength exceeds Version 10 capacity")
    }

    private fun encodeDataCodewords(bytes: IntArray, spec: VersionSpec): IntArray {
        val bits = ArrayList<Int>(spec.totalDataCodewords * 8)
        fun pushBits(value: Int, count: Int) {
            for (i in count - 1 downTo 0) {
                bits.add((value ushr i) and 1)
            }
        }

        pushBits(0b0100, 4) // Byte mode
        pushBits(bytes.size, if (spec.version < 10) 8 else 16)
        for (b in bytes) {
            pushBits(b, 8)
        }

        val maxBits = spec.totalDataCodewords * 8
        val terminator = minOf(4, maxBits - bits.size)
        repeat(terminator) { bits.add(0) }
        while (bits.size % 8 != 0) bits.add(0)

        val codewords = IntArray(spec.totalDataCodewords)
        var idx = 0
        var i = 0
        while (i < bits.size) {
            var v = 0
            for (j in 0 until 8) {
                v = (v shl 1) or bits[i + j]
            }
            codewords[idx++] = v
            i += 8
        }
        var padToggle = false
        while (idx < spec.totalDataCodewords) {
            codewords[idx++] = if (padToggle) 0x11 else 0xEC
            padToggle = !padToggle
        }
        return codewords
    }

    private fun interleaveBlocks(dataCodewords: IntArray, spec: VersionSpec): IntArray {
        val dataBlocks = ArrayList<IntArray>()
        val eccBlocks = ArrayList<IntArray>()
        var offset = 0
        var maxDataLen = 0
        for ((count, len) in spec.blocks) {
            if (len > maxDataLen) maxDataLen = len
            repeat(count) {
                val slice = dataCodewords.copyOfRange(offset, offset + len)
                offset += len
                dataBlocks.add(slice)
                eccBlocks.add(reedSolomonRemainder(slice, spec.eccPerBlock))
            }
        }

        val totalBytes = dataCodewords.size + eccBlocks.size * spec.eccPerBlock
        val out = IntArray(totalBytes)
        var pos = 0
        for (i in 0 until maxDataLen) {
            for (block in dataBlocks) {
                if (i < block.size) out[pos++] = block[i]
            }
        }
        for (i in 0 until spec.eccPerBlock) {
            for (ecc in eccBlocks) {
                out[pos++] = ecc[i]
            }
        }
        return out
    }

    private fun formatBitsForMask(mask: Int): Int {
        // Error Correction Level M = 00.
        val data = (0b00 shl 3) or (mask and 0x7)
        var rem = data shl 10
        for (i in 14 downTo 10) {
            if (((rem ushr i) and 1) != 0) {
                rem = rem xor (0x537 shl (i - 10))
            }
        }
        return ((data shl 10) or rem) xor 0x5412
    }

    private fun versionBits(version: Int): Int {
        var rem = version shl 12
        for (i in 17 downTo 12) {
            if (((rem ushr i) and 1) != 0) {
                rem = rem xor (0x1F25 shl (i - 12))
            }
        }
        return (version shl 12) or rem
    }

    private fun maskMatches(mask: Int, row: Int, col: Int): Boolean = when (mask) {
        0 -> (row + col) % 2 == 0
        1 -> row % 2 == 0
        2 -> col % 3 == 0
        3 -> (row + col) % 3 == 0
        4 -> ((row / 2) + (col / 3)) % 2 == 0
        5 -> ((row * col) % 2) + ((row * col) % 3) == 0
        6 -> (((row * col) % 2) + ((row * col) % 3)) % 2 == 0
        else -> (((row + col) % 2) + ((row * col) % 3)) % 2 == 0
    }

    private fun placeFormatBits(modules: IntArray, size: Int, mask: Int) {
        val bits = formatBitsForMask(mask)
        fun bit(index: Int): Int = (bits ushr index) and 1

        val topLeftCoords = arrayOf(
            8 to 0, 8 to 1, 8 to 2, 8 to 3, 8 to 4, 8 to 5, 8 to 7, 8 to 8,
            7 to 8, 5 to 8, 4 to 8, 3 to 8, 2 to 8, 1 to 8, 0 to 8,
        )
        for (i in 0 until 15) {
            val (r, c) = topLeftCoords[i]
            modules[r * size + c] = bit(14 - i)
        }
        for (i in 0 until 7) {
            modules[(size - 1 - i) * size + 8] = bit(14 - i)
        }
        for (i in 0 until 8) {
            modules[8 * size + (size - 8 + i)] = bit(7 - i)
        }
    }

    private fun penaltyScore(modules: IntArray, size: Int): Int {
        var score = 0
        fun at(r: Int, c: Int): Int = modules[r * size + c]

        for (r in 0 until size) {
            var runColor = at(r, 0)
            var runLen = 1
            for (c in 1 until size) {
                val color = at(r, c)
                if (color == runColor) {
                    runLen += 1
                } else {
                    if (runLen >= 5) score += 3 + (runLen - 5)
                    runColor = color
                    runLen = 1
                }
            }
            if (runLen >= 5) score += 3 + (runLen - 5)
        }
        for (c in 0 until size) {
            var runColor = at(0, c)
            var runLen = 1
            for (r in 1 until size) {
                val color = at(r, c)
                if (color == runColor) {
                    runLen += 1
                } else {
                    if (runLen >= 5) score += 3 + (runLen - 5)
                    runColor = color
                    runLen = 1
                }
            }
            if (runLen >= 5) score += 3 + (runLen - 5)
        }

        for (r in 0 until size - 1) {
            for (c in 0 until size - 1) {
                val v = at(r, c)
                if (v == at(r, c + 1) && v == at(r + 1, c) && v == at(r + 1, c + 1)) {
                    score += 3
                }
            }
        }

        val p1 = intArrayOf(1, 0, 1, 1, 1, 0, 1, 0, 0, 0, 0)
        val p2 = intArrayOf(0, 0, 0, 0, 1, 0, 1, 1, 1, 0, 1)
        fun isPattern(getter: (Int) -> Int, start: Int): Boolean {
            var m1 = true
            var m2 = true
            for (k in 0 until 11) {
                val v = getter(start + k)
                if (v != p1[k]) m1 = false
                if (v != p2[k]) m2 = false
                if (!m1 && !m2) return false
            }
            return true
        }
        for (r in 0 until size) {
            for (c in 0..size - 11) {
                if (isPattern({ col -> at(r, col) }, c)) score += 40
            }
        }
        for (c in 0 until size) {
            for (r in 0..size - 11) {
                if (isPattern({ row -> at(row, c) }, r)) score += 40
            }
        }

        var dark = 0
        for (m in modules) dark += m
        val total = size * size
        val k = abs(dark * 20 - total * 10) / total
        score += k * 10

        return score
    }
}
