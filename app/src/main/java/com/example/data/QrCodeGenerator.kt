package com.example.data

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint

/**
 * Pure-Kotlin ISO/IEC 18004 QR Code encoder (Byte mode, EC Level M, Versions 1–6).
 * Zero external dependencies, works 100% offline, supports up to 106 UTF-8 bytes
 * (comfortably exceeding StokOpname's 64-character Item Code limit).
 */
object QrCodeGenerator {

    data class QrMatrix(
        val version: Int,
        val size: Int,
        val modules: Array<BooleanArray>,
        val text: String
    )

    private data class VersionSpec(
        val version: Int,
        val size: Int,
        val totalCW: Int,
        val ecPerBlock: Int,
        val numBlocks: Int,
        val dataPerBlock: Int,
        val maxBytes: Int,
        val align: IntArray
    )

    private val VERSION_TABLE = arrayOf(
        null,
        VersionSpec(1, 21, 26, 10, 1, 16, 14, intArrayOf()),
        VersionSpec(2, 25, 44, 16, 1, 28, 26, intArrayOf(6, 18)),
        VersionSpec(3, 29, 70, 26, 1, 44, 42, intArrayOf(6, 22)),
        VersionSpec(4, 33, 100, 18, 2, 32, 62, intArrayOf(6, 26)),
        VersionSpec(5, 37, 134, 24, 2, 43, 84, intArrayOf(6, 30)),
        VersionSpec(6, 41, 172, 16, 4, 27, 106, intArrayOf(6, 34))
    )

    const val DEFAULT_QUIET_ZONE = 4

    // GF(256) log/exp tables with primitive polynomial 0x11D
    private val GF_EXP = IntArray(512)
    private val GF_LOG = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            GF_EXP[i] = x
            GF_LOG[x] = i
            x = x shl 1
            if ((x and 0x100) != 0) x = x xor 0x11d
        }
        for (i in 255 until 512) {
            GF_EXP[i] = GF_EXP[i - 255]
        }
    }

    private fun gfMul(a: Int, b: Int): Int {
        if (a == 0 || b == 0) return 0
        return GF_EXP[GF_LOG[a] + GF_LOG[b]]
    }

    fun rsGeneratorPoly(degree: Int): IntArray {
        var poly = intArrayOf(1)
        for (i in 0 until degree) {
            val next = IntArray(poly.size + 1)
            val root = GF_EXP[i]
            for (j in poly.indices) {
                next[j] = next[j] xor poly[j]
                next[j + 1] = next[j + 1] xor gfMul(poly[j], root)
            }
            poly = next
        }
        return poly
    }

    fun rsComputeEC(data: IntArray, ecLen: Int): IntArray {
        val gen = rsGeneratorPoly(ecLen)
        val rem = IntArray(ecLen)
        for (b in data) {
            val factor = (b and 0xFF) xor rem[0]
            System.arraycopy(rem, 1, rem, 0, ecLen - 1)
            rem[ecLen - 1] = 0
            if (factor != 0) {
                for (j in 0 until ecLen) {
                    rem[j] = rem[j] xor gfMul(gen[j + 1], factor)
                }
            }
        }
        return rem
    }

    private fun selectVersion(byteLength: Int): VersionSpec? {
        for (v in 1 until VERSION_TABLE.size) {
            val spec = VERSION_TABLE[v] ?: continue
            if (byteLength <= spec.maxBytes) return spec
        }
        return null
    }

    private fun buildDataCodewords(bytes: ByteArray, ver: VersionSpec): IntArray {
        val totalDataCW = ver.dataPerBlock * ver.numBlocks
        val bits = ArrayList<Int>(totalDataCW * 8)

        fun pushBits(value: Int, length: Int) {
            for (i in length - 1 downTo 0) {
                bits.add((value ushr i) and 1)
            }
        }

        // Mode indicator: Byte (0100)
        pushBits(0b0100, 4)
        // Character count indicator (8 bits for Versions 1–9 Byte mode)
        pushBits(bytes.size, 8)
        // Payload bytes
        for (b in bytes) pushBits(b.toInt() and 0xFF, 8)
        // Terminator (up to 4 zero bits)
        val maxBits = totalDataCW * 8
        val termLen = minOf(4, maxBits - bits.size)
        pushBits(0, termLen)
        // Pad to byte boundary
        while (bits.size % 8 != 0) bits.add(0)

        val codewords = IntArray(totalDataCW)
        var idx = 0
        var bitCursor = 0
        while (bitCursor < bits.size) {
            var byte = 0
            for (j in 0 until 8) {
                byte = (byte shl 1) or bits[bitCursor + j]
            }
            codewords[idx++] = byte
            bitCursor += 8
        }
        var padToggle = true
        while (idx < totalDataCW) {
            codewords[idx++] = if (padToggle) 0xEC else 0x11
            padToggle = !padToggle
        }
        return codewords
    }

    private fun interleaveCodewords(dataCW: IntArray, ver: VersionSpec): IntArray {
        val dataBlocks = ArrayList<IntArray>(ver.numBlocks)
        val ecBlocks = ArrayList<IntArray>(ver.numBlocks)
        var offset = 0
        for (b in 0 until ver.numBlocks) {
            val block = dataCW.copyOfRange(offset, offset + ver.dataPerBlock)
            offset += ver.dataPerBlock
            dataBlocks.add(block)
            ecBlocks.add(rsComputeEC(block, ver.ecPerBlock))
        }

        val out = IntArray(ver.totalCW)
        var outIdx = 0
        for (i in 0 until ver.dataPerBlock) {
            for (b in 0 until ver.numBlocks) out[outIdx++] = dataBlocks[b][i]
        }
        for (i in 0 until ver.ecPerBlock) {
            for (b in 0 until ver.numBlocks) out[outIdx++] = ecBlocks[b][i]
        }
        return out
    }

    private fun createMatrix(size: Int): Array<IntArray> =
        Array(size) { IntArray(size) { -1 } }

    private fun placeFinder(mat: Array<IntArray>, row: Int, col: Int) {
        val size = mat.size
        for (dr in -1..7) {
            for (dc in -1..7) {
                val r = row + dr
                val c = col + dc
                if (r !in 0 until size || c !in 0 until size) continue
                val inOuter = dr in 0..6 && dc in 0..6
                val onBorder = dr == 0 || dr == 6 || dc == 0 || dc == 6
                val inCenter = dr in 2..4 && dc in 2..4
                mat[r][c] = if (inOuter && (onBorder || inCenter)) 1 else 0
            }
        }
    }

    private fun placeAlignment(mat: Array<IntArray>, cr: Int, cc: Int) {
        for (dr in -2..2) {
            for (dc in -2..2) {
                val dist = maxOf(kotlin.math.abs(dr), kotlin.math.abs(dc))
                mat[cr + dr][cc + dc] = if (dist == 1) 0 else 1
            }
        }
    }

    private fun placeFunctionPatterns(mat: Array<IntArray>, ver: VersionSpec) {
        val size = ver.size
        placeFinder(mat, 0, 0)
        placeFinder(mat, 0, size - 7)
        placeFinder(mat, size - 7, 0)

        for (r in ver.align) {
            for (c in ver.align) {
                if (mat[r][c] != -1) continue
                placeAlignment(mat, r, c)
            }
        }

        for (i in 8 until size - 8) {
            val bit = if (i % 2 == 0) 1 else 0
            if (mat[6][i] == -1) mat[6][i] = bit
            if (mat[i][6] == -1) mat[i][6] = bit
        }

        // Dark module
        mat[4 * ver.version + 9][8] = 1
    }

    private fun computeFormatBits(ecLevelBits: Int, maskId: Int): Int {
        // EC Level M = 0b00
        val data = ((ecLevelBits shl 3) or maskId) and 0x1F
        var rem = data shl 10
        val gen = 0x537
        for (i in 14 downTo 10) {
            if (((rem ushr i) and 1) != 0) rem = rem xor (gen shl (i - 10))
        }
        return ((data shl 10) or rem) xor 0x5412
    }

    private fun placeFormatBits(mat: Array<IntArray>, maskId: Int) {
        val size = mat.size
        val bits = computeFormatBits(0b00, maskId)
        for (i in 0..5) mat[8][i] = (bits ushr (14 - i)) and 1
        mat[8][7] = (bits ushr 8) and 1
        mat[8][8] = (bits ushr 7) and 1
        mat[7][8] = (bits ushr 6) and 1
        for (i in 0..5) mat[5 - i][8] = (bits ushr (5 - i)) and 1

        for (i in 0..6) mat[size - 1 - i][8] = (bits ushr (14 - i)) and 1
        for (i in 0..7) mat[8][size - 8 + i] = (bits ushr (7 - i)) and 1
    }

    private fun maskBit(maskId: Int, r: Int, c: Int): Boolean = when (maskId) {
        0 -> (r + c) % 2 == 0
        1 -> r % 2 == 0
        2 -> c % 3 == 0
        3 -> (r + c) % 3 == 0
        4 -> (r / 2 + c / 3) % 2 == 0
        5 -> (r * c) % 2 + (r * c) % 3 == 0
        6 -> ((r * c) % 2 + (r * c) % 3) % 2 == 0
        7 -> ((r + c) % 2 + (r * c) % 3) % 2 == 0
        else -> false
    }

    private fun buildMaskedMatrix(ver: VersionSpec, codewords: IntArray, maskId: Int): Array<IntArray> {
        val size = ver.size
        val mat = createMatrix(size)
        placeFunctionPatterns(mat, ver)
        placeFormatBits(mat, maskId)

        val bits = IntArray(codewords.size * 8)
        var cursor = 0
        for (cw in codewords) {
            for (i in 7 downTo 0) bits[cursor++] = (cw ushr i) and 1
        }

        var bitIdx = 0
        var upward = true
        var rightCol = size - 1
        while (rightCol >= 1) {
            if (rightCol == 6) rightCol -= 1
            for (step in 0 until size) {
                val r = if (upward) size - 1 - step else step
                for (dx in 0..1) {
                    val c = rightCol - dx
                    if (mat[r][c] != -1) continue
                    val raw = if (bitIdx < bits.size) bits[bitIdx++] else 0
                    mat[r][c] = if (maskBit(maskId, r, c)) raw xor 1 else raw
                }
            }
            upward = !upward
            rightCol -= 2
        }

        placeFormatBits(mat, maskId)
        return mat
    }

    private fun penaltyScore(mat: Array<IntArray>): Int {
        val size = mat.size
        var score = 0

        // Rule 1: 5+ consecutive same-color modules
        for (r in 0 until size) {
            var runColor = mat[r][0]
            var runLen = 1
            for (c in 1 until size) {
                if (mat[r][c] == runColor) {
                    runLen++
                } else {
                    if (runLen >= 5) score += 3 + (runLen - 5)
                    runColor = mat[r][c]
                    runLen = 1
                }
            }
            if (runLen >= 5) score += 3 + (runLen - 5)
        }
        for (c in 0 until size) {
            var runColor = mat[0][c]
            var runLen = 1
            for (r in 1 until size) {
                if (mat[r][c] == runColor) {
                    runLen++
                } else {
                    if (runLen >= 5) score += 3 + (runLen - 5)
                    runColor = mat[r][c]
                    runLen = 1
                }
            }
            if (runLen >= 5) score += 3 + (runLen - 5)
        }

        // Rule 2: 2x2 blocks of same color
        for (r in 0 until size - 1) {
            for (c in 0 until size - 1) {
                val v = mat[r][c]
                if (v == mat[r][c + 1] && v == mat[r + 1][c] && v == mat[r + 1][c + 1]) {
                    score += 3
                }
            }
        }

        // Rule 3: finder-like 1:1:3:1:1 patterns
        val p1 = intArrayOf(1, 0, 1, 1, 1, 0, 1, 0, 0, 0, 0)
        val p2 = intArrayOf(0, 0, 0, 0, 1, 0, 1, 1, 1, 0, 1)
        for (r in 0 until size) {
            for (c in 0..size - 11) {
                var m1 = true
                var m2 = true
                var m3 = true
                var m4 = true
                for (k in 0 until 11) {
                    if (mat[r][c + k] != p1[k]) m1 = false
                    if (mat[r][c + k] != p2[k]) m2 = false
                    if (mat[c + k][r] != p1[k]) m3 = false
                    if (mat[c + k][r] != p2[k]) m4 = false
                }
                if (m1 || m2) score += 40
                if (m3 || m4) score += 40
            }
        }

        // Rule 4: dark module balance
        var dark = 0
        for (r in 0 until size) {
            for (c in 0 until size) dark += mat[r][c]
        }
        val pct = (dark * 100.0) / (size * size)
        val k = kotlin.math.floor(kotlin.math.abs(pct - 50.0) / 5.0).toInt()
        score += k * 10
        return score
    }

    /**
     * Encodes text into a QR Code matrix (EC Level M).
     * Returns null if input is blank or exceeds 106 UTF-8 bytes.
     */
    fun encode(rawText: String): QrMatrix? {
        val text = rawText.trim()
        if (text.isEmpty()) return null
        val bytes = text.toByteArray(Charsets.UTF_8)
        val ver = selectVersion(bytes.size) ?: return null

        val dataCW = buildDataCodewords(bytes, ver)
        val interleaved = interleaveCodewords(dataCW, ver)

        var bestMat: Array<IntArray>? = null
        var bestScore = Int.MAX_VALUE
        for (maskId in 0..7) {
            val mat = buildMaskedMatrix(ver, interleaved, maskId)
            val sc = penaltyScore(mat)
            if (sc < bestScore) {
                bestScore = sc
                bestMat = mat
            }
        }

        val finalMat = bestMat ?: return null
        val boolModules = Array(ver.size) { r ->
            BooleanArray(ver.size) { c -> finalMat[r][c] == 1 }
        }
        return QrMatrix(version = ver.version, size = ver.size, modules = boolModules, text = text)
    }

    /**
     * Draws a crisp QR Code with white quiet zone directly onto an Android Canvas.
     */
    fun drawOnCanvas(
        canvas: Canvas,
        qr: QrMatrix,
        left: Float,
        top: Float,
        targetSize: Float,
        quietZone: Int = DEFAULT_QUIET_ZONE
    ) {
        val totalModules = qr.size + quietZone * 2
        val modulePx = targetSize / totalModules.toFloat()
        val whitePaint = Paint().apply {
            color = Color.WHITE
            style = Paint.Style.FILL
            isAntiAlias = false
        }
        val blackPaint = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.FILL
            isAntiAlias = false
        }
        canvas.drawRect(left, top, left + targetSize, top + targetSize, whitePaint)
        for (r in 0 until qr.size) {
            var c = 0
            while (c < qr.size) {
                if (qr.modules[r][c]) {
                    val start = c
                    while (c < qr.size && qr.modules[r][c]) c++
                    val x1 = left + (start + quietZone) * modulePx
                    val y1 = top + (r + quietZone) * modulePx
                    val x2 = left + (c + quietZone) * modulePx
                    val y2 = top + (r + quietZone + 1) * modulePx
                    canvas.drawRect(x1, y1, x2, y2, blackPaint)
                } else {
                    c++
                }
            }
        }
    }
}
