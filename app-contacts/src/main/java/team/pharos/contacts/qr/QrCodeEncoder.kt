package team.pharos.contacts.qr

/**
 * Immutable QR code module matrix where `(0, 0)` is the top-left corner.
 */
data class QrMatrix(
    val version: Int,
    val size: Int,
    private val modules: BooleanArray
) {
    init {
        require(version in QrCodeEncoder.MIN_VERSION..QrCodeEncoder.MAX_VERSION) {
            "Unsupported QR version: $version"
        }
        require(size == 17 + 4 * version) {
            "Matrix size $size does not match version $version"
        }
        require(modules.size == size * size) {
            "Module array size ${modules.size} does not match ${size}x$size"
        }
    }

    /**
     * Returns `true` if the module at column [x], row [y] is dark.
     */
    fun isDark(x: Int, y: Int): Boolean {
        require(x in 0 until size && y in 0 until size) {
            "Module coordinates ($x, $y) out of bounds for size $size"
        }
        return modules[y * size + x]
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is QrMatrix) return false
        return version == other.version &&
            size == other.size &&
            modules.contentEquals(other.modules)
    }

    override fun hashCode(): Int {
        var result = version
        result = 31 * result + size
        result = 31 * result + modules.contentHashCode()
        return result
    }
}

/**
 * Pure Kotlin ISO/IEC 18004 Byte-mode QR code encoder.
 *
 * Supports Versions 1 through 15 with Error Correction Level M (UTF-8 payload up to 412 bytes).
 */
object QrCodeEncoder {
    const val MIN_VERSION: Int = 1
    const val MAX_VERSION: Int = 15
    const val MAX_BYTE_CAPACITY: Int = 412

    private const val MODE_BYTE: Int = 0b0100
    private const val EC_LEVEL_M_FORMAT_BITS: Int = 0b00
    private const val FORMAT_GENERATOR: Int = 0x537
    private const val FORMAT_MASK: Int = 0x5412
    private const val VERSION_GENERATOR: Int = 0x1F25
    private const val GF_PRIMITIVE: Int = 0x11D
    private const val PAD_BYTE_EVEN: Int = 0xEC
    private const val PAD_BYTE_ODD: Int = 0x11
    private const val MASK_COUNT: Int = 8
    private const val PENALTY_N1: Int = 3
    private const val PENALTY_N2: Int = 3
    private const val PENALTY_N3: Int = 40
    private const val PENALTY_N4: Int = 10

    private data class VersionSpec(
        val version: Int,
        val ecCodewordsPerBlock: Int,
        val group1Blocks: Int,
        val group1DataCodewords: Int,
        val group2Blocks: Int,
        val group2DataCodewords: Int,
        val alignmentCenters: IntArray
    ) {
        val totalDataCodewords: Int
            get() = group1Blocks * group1DataCodewords + group2Blocks * group2DataCodewords

        val charCountBits: Int
            get() = if (version <= 9) 8 else 16

        val byteCapacity: Int
            get() = (totalDataCodewords * 8 - 4 - charCountBits) / 8
    }

    // ISO/IEC 18004 Table 9 (Error Correction Level M) and Annex E Table E.1.
    private val VERSION_SPECS: List<VersionSpec> = listOf(
        VersionSpec(1, 10, 1, 16, 0, 0, intArrayOf()),
        VersionSpec(2, 16, 1, 28, 0, 0, intArrayOf(6, 18)),
        VersionSpec(3, 26, 1, 44, 0, 0, intArrayOf(6, 22)),
        VersionSpec(4, 18, 2, 32, 0, 0, intArrayOf(6, 26)),
        VersionSpec(5, 24, 2, 43, 0, 0, intArrayOf(6, 30)),
        VersionSpec(6, 16, 4, 27, 0, 0, intArrayOf(6, 34)),
        VersionSpec(7, 18, 4, 31, 0, 0, intArrayOf(6, 22, 38)),
        VersionSpec(8, 22, 2, 38, 2, 39, intArrayOf(6, 24, 42)),
        VersionSpec(9, 22, 3, 36, 2, 37, intArrayOf(6, 26, 46)),
        VersionSpec(10, 26, 4, 43, 1, 44, intArrayOf(6, 28, 50)),
        VersionSpec(11, 30, 1, 50, 4, 51, intArrayOf(6, 30, 54)),
        VersionSpec(12, 22, 6, 36, 2, 37, intArrayOf(6, 32, 58)),
        VersionSpec(13, 22, 8, 37, 1, 38, intArrayOf(6, 34, 62)),
        VersionSpec(14, 24, 4, 40, 5, 41, intArrayOf(6, 26, 46, 66)),
        VersionSpec(15, 24, 5, 41, 5, 42, intArrayOf(6, 26, 48, 70))
    )

    private val GF_EXP: IntArray = IntArray(512)
    private val GF_LOG: IntArray = IntArray(256)

    init {
        var value = 1
        for (i in 0 until 255) {
            GF_EXP[i] = value
            GF_LOG[value] = i
            value = value shl 1
            if (value >= 256) {
                value = value xor GF_PRIMITIVE
            }
        }
        for (i in 255 until 512) {
            GF_EXP[i] = GF_EXP[i - 255]
        }
    }

    /**
     * Encodes [text] as UTF-8 bytes into the smallest QR code version (1..15, Level M) that fits.
     *
     * @throws IllegalArgumentException if [text] is empty or its UTF-8 encoding exceeds [MAX_BYTE_CAPACITY].
     */
    fun encode(text: String): QrMatrix {
        val payload = text.toByteArray(Charsets.UTF_8)
        require(payload.isNotEmpty()) { "QR payload must not be empty" }
        require(payload.size <= MAX_BYTE_CAPACITY) {
            "QR payload length ${payload.size} exceeds maximum capacity of $MAX_BYTE_CAPACITY bytes"
        }

        val spec = selectVersion(payload.size)
        val dataCodewords = buildDataCodewords(payload, spec)
        val interleaved = interleaveBlocks(dataCodewords, spec)
        val size = 17 + 4 * spec.version

        val isFunction = BooleanArray(size * size)
        val baseModules = BooleanArray(size * size)
        placeFunctionPatterns(baseModules, isFunction, spec, size)
        placeDataCodewords(baseModules, isFunction, interleaved, size)

        var bestMask = 0
        var bestPenalty = Int.MAX_VALUE
        var bestModules = baseModules
        for (maskId in 0 until MASK_COUNT) {
            val candidate = applyMask(baseModules, isFunction, size, maskId)
            writeFormatInfo(candidate, size, maskId)
            val penalty = computePenalty(candidate, size)
            if (penalty < bestPenalty) {
                bestPenalty = penalty
                bestMask = maskId
                bestModules = candidate
            }
        }
        // Format info was already written on bestModules for bestMask.
        check(bestMask in 0 until MASK_COUNT)
        return QrMatrix(version = spec.version, size = size, modules = bestModules)
    }

    private fun selectVersion(byteLength: Int): VersionSpec =
        VERSION_SPECS.firstOrNull { byteLength <= it.byteCapacity }
            ?: throw IllegalArgumentException(
                "QR payload length $byteLength exceeds maximum capacity of $MAX_BYTE_CAPACITY bytes"
            )

    private fun buildDataCodewords(payload: ByteArray, spec: VersionSpec): ByteArray {
        val totalBits = spec.totalDataCodewords * 8
        val writer = BitWriter(totalBits)

        writer.appendBits(MODE_BYTE, 4)
        writer.appendBits(payload.size, spec.charCountBits)
        for (b in payload) {
            writer.appendBits(b.toInt() and 0xFF, 8)
        }

        val terminatorLength = minOf(4, totalBits - writer.length)
        writer.appendBits(0, terminatorLength)

        val remainderToByte = (8 - (writer.length % 8)) % 8
        writer.appendBits(0, remainderToByte)

        var padIndex = 0
        while (writer.length < totalBits) {
            val padByte = if (padIndex % 2 == 0) PAD_BYTE_EVEN else PAD_BYTE_ODD
            writer.appendBits(padByte, 8)
            padIndex++
        }

        return writer.toByteArray()
    }

    private fun interleaveBlocks(data: ByteArray, spec: VersionSpec): ByteArray {
        val totalBlocks = spec.group1Blocks + spec.group2Blocks
        val dataBlocks = ArrayList<ByteArray>(totalBlocks)
        val ecBlocks = ArrayList<ByteArray>(totalBlocks)
        val generator = buildRsGenerator(spec.ecCodewordsPerBlock)

        var offset = 0
        repeat(spec.group1Blocks) {
            val block = data.copyOfRange(offset, offset + spec.group1DataCodewords)
            offset += spec.group1DataCodewords
            dataBlocks.add(block)
            ecBlocks.add(computeRsRemainder(block, generator))
        }
        repeat(spec.group2Blocks) {
            val block = data.copyOfRange(offset, offset + spec.group2DataCodewords)
            offset += spec.group2DataCodewords
            dataBlocks.add(block)
            ecBlocks.add(computeRsRemainder(block, generator))
        }

        val result = ByteArray(data.size + totalBlocks * spec.ecCodewordsPerBlock)
        var writePos = 0
        val maxDataBlockLen = maxOf(spec.group1DataCodewords, spec.group2DataCodewords)
        for (col in 0 until maxDataBlockLen) {
            for (block in dataBlocks) {
                if (col < block.size) {
                    result[writePos++] = block[col]
                }
            }
        }
        for (col in 0 until spec.ecCodewordsPerBlock) {
            for (ec in ecBlocks) {
                result[writePos++] = ec[col]
            }
        }
        return result
    }

    private fun buildRsGenerator(degree: Int): IntArray {
        var poly = intArrayOf(1)
        for (i in 0 until degree) {
            val factor = intArrayOf(1, GF_EXP[i])
            val next = IntArray(poly.size + 1)
            for (j in poly.indices) {
                val coeff = poly[j]
                if (coeff == 0) continue
                next[j] = next[j] xor gfMultiply(coeff, factor[0])
                next[j + 1] = next[j + 1] xor gfMultiply(coeff, factor[1])
            }
            poly = next
        }
        return poly
    }

    private fun computeRsRemainder(data: ByteArray, generator: IntArray): ByteArray {
        val ecLength = generator.size - 1
        val remainder = IntArray(ecLength)
        for (b in data) {
            val factor = (b.toInt() and 0xFF) xor remainder[0]
            System.arraycopy(remainder, 1, remainder, 0, ecLength - 1)
            remainder[ecLength - 1] = 0
            if (factor != 0) {
                for (i in 0 until ecLength) {
                    remainder[i] = remainder[i] xor gfMultiply(generator[i + 1], factor)
                }
            }
        }
        return ByteArray(ecLength) { index -> remainder[index].toByte() }
    }

    private fun gfMultiply(a: Int, b: Int): Int {
        if (a == 0 || b == 0) return 0
        return GF_EXP[GF_LOG[a] + GF_LOG[b]]
    }

    private fun placeFunctionPatterns(
        modules: BooleanArray,
        isFunction: BooleanArray,
        spec: VersionSpec,
        size: Int
    ) {
        // Finder patterns and surrounding 1-module light separators.
        placeFinderPattern(modules, isFunction, size, originX = 0, originY = 0)
        placeFinderPattern(modules, isFunction, size, originX = size - 7, originY = 0)
        placeFinderPattern(modules, isFunction, size, originX = 0, originY = size - 7)

        // Timing patterns along row 6 and column 6 between finder separators.
        for (i in 8 until size - 8) {
            val isDark = i % 2 == 0
            setFunctionModule(modules, isFunction, size, i, 6, isDark)
            setFunctionModule(modules, isFunction, size, 6, i, isDark)
        }

        // Alignment patterns (skipping the three finder corners).
        val centers = spec.alignmentCenters
        for (cy in centers) {
            for (cx in centers) {
                val overlapsTopLeft = cx <= 8 && cy <= 8
                val overlapsTopRight = cx >= size - 9 && cy <= 8
                val overlapsBottomLeft = cx <= 8 && cy >= size - 9
                if (overlapsTopLeft || overlapsTopRight || overlapsBottomLeft) continue
                placeAlignmentPattern(modules, isFunction, size, cx, cy)
            }
        }

        // Reserve format information areas (values are written per mask later).
        for (i in 0..8) {
            if (i != 6) {
                reserveFunctionModule(isFunction, size, i, 8)
                reserveFunctionModule(isFunction, size, 8, i)
            }
        }
        for (i in 0..7) {
            reserveFunctionModule(isFunction, size, size - 1 - i, 8)
            reserveFunctionModule(isFunction, size, 8, size - 1 - i)
        }

        // Fixed dark module required by ISO/IEC 18004 Section 7.9.
        setFunctionModule(modules, isFunction, size, 8, 4 * spec.version + 9, true)

        // Version information blocks for Versions 7..15.
        if (spec.version >= 7) {
            writeVersionInfo(modules, isFunction, size, spec.version)
        }
    }

    private fun placeFinderPattern(
        modules: BooleanArray,
        isFunction: BooleanArray,
        size: Int,
        originX: Int,
        originY: Int
    ) {
        for (dy in -1..7) {
            for (dx in -1..7) {
                val x = originX + dx
                val y = originY + dy
                if (x !in 0 until size || y !in 0 until size) continue
                val isBorder = dx == 0 || dx == 6 || dy == 0 || dy == 6
                val isCenter = dx in 2..4 && dy in 2..4
                val inPattern = dx in 0..6 && dy in 0..6
                val isDark = inPattern && (isBorder || isCenter)
                setFunctionModule(modules, isFunction, size, x, y, isDark)
            }
        }
    }

    private fun placeAlignmentPattern(
        modules: BooleanArray,
        isFunction: BooleanArray,
        size: Int,
        centerX: Int,
        centerY: Int
    ) {
        for (dy in -2..2) {
            for (dx in -2..2) {
                val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                val isDark = dist != 1
                setFunctionModule(modules, isFunction, size, centerX + dx, centerY + dy, isDark)
            }
        }
    }

    private fun setFunctionModule(
        modules: BooleanArray,
        isFunction: BooleanArray,
        size: Int,
        x: Int,
        y: Int,
        isDark: Boolean
    ) {
        val index = y * size + x
        modules[index] = isDark
        isFunction[index] = true
    }

    private fun reserveFunctionModule(
        isFunction: BooleanArray,
        size: Int,
        x: Int,
        y: Int
    ) {
        isFunction[y * size + x] = true
    }

    private fun placeDataCodewords(
        modules: BooleanArray,
        isFunction: BooleanArray,
        codewords: ByteArray,
        size: Int
    ) {
        val totalBits = codewords.size * 8
        var bitIndex = 0
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right = 5
            val upward = ((right + 1) and 2) == 0
            for (vert in 0 until size) {
                val y = if (upward) size - 1 - vert else vert
                for (j in 0 until 2) {
                    val x = right - j
                    val idx = y * size + x
                    if (!isFunction[idx] && bitIndex < totalBits) {
                        val byteValue = codewords[bitIndex ushr 3].toInt() and 0xFF
                        val shift = 7 - (bitIndex and 7)
                        modules[idx] = ((byteValue ushr shift) and 1) == 1
                        bitIndex++
                    }
                }
            }
            right -= 2
        }
    }

    private fun applyMask(
        baseModules: BooleanArray,
        isFunction: BooleanArray,
        size: Int,
        maskId: Int
    ): BooleanArray {
        val result = baseModules.copyOf()
        for (y in 0 until size) {
            for (x in 0 until size) {
                val idx = y * size + x
                if (!isFunction[idx] && shouldInvert(maskId, x, y)) {
                    result[idx] = !result[idx]
                }
            }
        }
        return result
    }

    private fun shouldInvert(maskId: Int, x: Int, y: Int): Boolean = when (maskId) {
        0 -> (x + y) % 2 == 0
        1 -> y % 2 == 0
        2 -> x % 3 == 0
        3 -> (x + y) % 3 == 0
        4 -> ((y / 2) + (x / 3)) % 2 == 0
        5 -> ((x * y) % 2) + ((x * y) % 3) == 0
        6 -> (((x * y) % 2) + ((x * y) % 3)) % 2 == 0
        7 -> (((x + y) % 2) + ((x * y) % 3)) % 2 == 0
        else -> throw IllegalArgumentException("Invalid mask ID: $maskId")
    }

    private fun writeFormatInfo(modules: BooleanArray, size: Int, maskId: Int) {
        val bits = computeFormatBits(maskId)

        // Copy 1: around top-left finder pattern.
        for (i in 0..5) {
            modules[8 * size + i] = ((bits ushr (14 - i)) and 1) == 1
        }
        modules[8 * size + 7] = ((bits ushr 8) and 1) == 1
        modules[8 * size + 8] = ((bits ushr 7) and 1) == 1
        modules[7 * size + 8] = ((bits ushr 6) and 1) == 1
        for (i in 0..5) {
            modules[(5 - i) * size + 8] = ((bits ushr (5 - i)) and 1) == 1
        }

        // Copy 2: bottom-left vertical and top-right horizontal.
        for (i in 0..6) {
            modules[(size - 1 - i) * size + 8] = ((bits ushr (14 - i)) and 1) == 1
        }
        for (i in 0..7) {
            modules[8 * size + (size - 8 + i)] = ((bits ushr (7 - i)) and 1) == 1
        }
    }

    private fun writeVersionInfo(
        modules: BooleanArray,
        isFunction: BooleanArray,
        size: Int,
        version: Int
    ) {
        val bits = computeVersionBits(version)
        for (i in 0 until 18) {
            val isDark = ((bits ushr i) and 1) == 1
            val a = size - 11 + (i % 3)
            val b = i / 3
            setFunctionModule(modules, isFunction, size, b, a, isDark)
            setFunctionModule(modules, isFunction, size, a, b, isDark)
        }
    }

    internal fun computeFormatBits(maskId: Int): Int {
        val data = (EC_LEVEL_M_FORMAT_BITS shl 3) or maskId
        var rem = data shl 10
        for (shift in 14 downTo 10) {
            if (((rem ushr shift) and 1) != 0) {
                rem = rem xor (FORMAT_GENERATOR shl (shift - 10))
            }
        }
        return ((data shl 10) or rem) xor FORMAT_MASK
    }

    internal fun computeVersionBits(version: Int): Int {
        var rem = version shl 12
        for (shift in 17 downTo 12) {
            if (((rem ushr shift) and 1) != 0) {
                rem = rem xor (VERSION_GENERATOR shl (shift - 12))
            }
        }
        return (version shl 12) or rem
    }

    private fun computePenalty(modules: BooleanArray, size: Int): Int {
        var penalty = 0

        // Rule 1 & Rule 3 across rows and columns.
        for (row in 0 until size) {
            penalty += lineRunPenalty(modules, size, row, isRow = true)
            penalty += finderPatternPenalty(modules, size, row, isRow = true)
        }
        for (col in 0 until size) {
            penalty += lineRunPenalty(modules, size, col, isRow = false)
            penalty += finderPatternPenalty(modules, size, col, isRow = false)
        }

        // Rule 2: 2x2 blocks of identical color.
        for (y in 0 until size - 1) {
            for (x in 0 until size - 1) {
                val color = modules[y * size + x]
                if (
                    modules[y * size + x + 1] == color &&
                    modules[(y + 1) * size + x] == color &&
                    modules[(y + 1) * size + x + 1] == color
                ) {
                    penalty += PENALTY_N2
                }
            }
        }

        // Rule 4: balance of dark and light modules.
        var darkCount = 0
        for (isDark in modules) {
            if (isDark) darkCount++
        }
        val totalModules = modules.size
        val k = kotlin.math.abs(darkCount * 20 - totalModules * 10) / totalModules
        penalty += k * PENALTY_N4

        return penalty
    }

    private fun lineRunPenalty(
        modules: BooleanArray,
        size: Int,
        fixed: Int,
        isRow: Boolean
    ): Int {
        var penalty = 0
        var runColor = if (isRow) modules[fixed * size] else modules[fixed]
        var runLength = 1

        for (i in 1 until size) {
            val current = if (isRow) modules[fixed * size + i] else modules[i * size + fixed]
            if (current == runColor) {
                runLength++
            } else {
                if (runLength >= 5) {
                    penalty += PENALTY_N1 + (runLength - 5)
                }
                runColor = current
                runLength = 1
            }
        }
        if (runLength >= 5) {
            penalty += PENALTY_N1 + (runLength - 5)
        }
        return penalty
    }

    private fun finderPatternPenalty(
        modules: BooleanArray,
        size: Int,
        fixed: Int,
        isRow: Boolean
    ): Int {
        if (size < 11) return 0
        var penalty = 0
        for (start in 0..size - 11) {
            val leadingLight =
                !moduleAt(modules, size, fixed, start, isRow) &&
                    !moduleAt(modules, size, fixed, start + 1, isRow) &&
                    !moduleAt(modules, size, fixed, start + 2, isRow) &&
                    !moduleAt(modules, size, fixed, start + 3, isRow) &&
                    moduleAt(modules, size, fixed, start + 4, isRow) &&
                    !moduleAt(modules, size, fixed, start + 5, isRow) &&
                    moduleAt(modules, size, fixed, start + 6, isRow) &&
                    moduleAt(modules, size, fixed, start + 7, isRow) &&
                    moduleAt(modules, size, fixed, start + 8, isRow) &&
                    !moduleAt(modules, size, fixed, start + 9, isRow) &&
                    moduleAt(modules, size, fixed, start + 10, isRow)

            val trailingLight =
                moduleAt(modules, size, fixed, start, isRow) &&
                    !moduleAt(modules, size, fixed, start + 1, isRow) &&
                    moduleAt(modules, size, fixed, start + 2, isRow) &&
                    moduleAt(modules, size, fixed, start + 3, isRow) &&
                    moduleAt(modules, size, fixed, start + 4, isRow) &&
                    !moduleAt(modules, size, fixed, start + 5, isRow) &&
                    moduleAt(modules, size, fixed, start + 6, isRow) &&
                    !moduleAt(modules, size, fixed, start + 7, isRow) &&
                    !moduleAt(modules, size, fixed, start + 8, isRow) &&
                    !moduleAt(modules, size, fixed, start + 9, isRow) &&
                    !moduleAt(modules, size, fixed, start + 10, isRow)

            if (leadingLight || trailingLight) {
                penalty += PENALTY_N3
            }
        }
        return penalty
    }

    private fun moduleAt(
        modules: BooleanArray,
        size: Int,
        fixed: Int,
        moving: Int,
        isRow: Boolean
    ): Boolean = if (isRow) modules[fixed * size + moving] else modules[moving * size + fixed]

    private class BitWriter(capacityBits: Int) {
        private val bytes = ByteArray((capacityBits + 7) / 8)
        var length: Int = 0
            private set

        fun appendBits(value: Int, bitCount: Int) {
            for (i in bitCount - 1 downTo 0) {
                val bit = (value ushr i) and 1
                if (bit == 1) {
                    val byteIndex = length ushr 3
                    val bitOffset = 7 - (length and 7)
                    bytes[byteIndex] = (bytes[byteIndex].toInt() or (1 shl bitOffset)).toByte()
                }
                length++
            }
        }

        fun toByteArray(): ByteArray = bytes.copyOf()
    }
}
