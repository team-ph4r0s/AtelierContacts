package team.pharos.crypto

/**
 * Pure-Kotlin implementation of GOST R 34.12-2015 "Kuznyechik" (RFC 7801),
 * a 128-bit block cipher with a 256-bit key.
 *
 * Instances are not thread-safe. Call [wipe] when finished to zeroize round keys
 * and internal scratch buffers.
 */
class KuznyechikEngine(masterKey: ByteArray) {
    private val roundKeys = Array(ROUND_KEYS) { ByteArray(BLOCK_BYTES) }
    private val state = ByteArray(BLOCK_BYTES)
    private val counterBlock = ByteArray(BLOCK_BYTES)
    private val keystreamBlock = ByteArray(BLOCK_BYTES)
    private var wiped = false

    init {
        require(masterKey.size == KEY_BYTES) { "Kuznyechik key must be $KEY_BYTES bytes" }
        val keyCopy = masterKey.copyOf()
        val a = ByteArray(BLOCK_BYTES)
        val b = ByteArray(BLOCK_BYTES)
        val c = ByteArray(BLOCK_BYTES)
        val t = ByteArray(BLOCK_BYTES)
        val next = ByteArray(BLOCK_BYTES)
        try {
            System.arraycopy(keyCopy, 0, roundKeys[0], 0, BLOCK_BYTES)
            System.arraycopy(keyCopy, BLOCK_BYTES, roundKeys[1], 0, BLOCK_BYTES)
            System.arraycopy(roundKeys[0], 0, a, 0, BLOCK_BYTES)
            System.arraycopy(roundKeys[1], 0, b, 0, BLOCK_BYTES)

            var keyIndex = 2
            for (group in 0 until 4) {
                for (step in 1..8) {
                    val constIndex = group * 8 + step
                    c.fill(0)
                    c[BLOCK_BYTES - 1] = constIndex.toByte()
                    lTransform(c)
                    for (i in 0 until BLOCK_BYTES) {
                        t[i] = (a[i].toInt() xor c[i].toInt()).toByte()
                    }
                    sAndLTransform(t)
                    for (i in 0 until BLOCK_BYTES) {
                        next[i] = (t[i].toInt() xor b[i].toInt()).toByte()
                    }
                    System.arraycopy(a, 0, b, 0, BLOCK_BYTES)
                    System.arraycopy(next, 0, a, 0, BLOCK_BYTES)
                }
                System.arraycopy(a, 0, roundKeys[keyIndex], 0, BLOCK_BYTES)
                System.arraycopy(b, 0, roundKeys[keyIndex + 1], 0, BLOCK_BYTES)
                keyIndex += 2
            }
        } finally {
            keyCopy.fill(0)
            a.fill(0)
            b.fill(0)
            c.fill(0)
            t.fill(0)
            next.fill(0)
        }
    }

    /**
     * Encrypts a single 16-byte block from [input] at [inputOff] into [output] at [outputOff].
     */
    fun encryptBlock(input: ByteArray, inputOff: Int, output: ByteArray, outputOff: Int) {
        checkNotWiped()
        checkBlockBounds(input, inputOff, output, outputOff)
        try {
            System.arraycopy(input, inputOff, state, 0, BLOCK_BYTES)
            for (round in 0 until ROUND_KEYS - 1) {
                val rk = roundKeys[round]
                var hi = 0L
                var lo = 0L
                for (i in 0 until BLOCK_BYTES) {
                    val idx = (state[i].toInt() xor rk[i].toInt()) and 0xFF
                    hi = hi xor LS_HI[i][idx]
                    lo = lo xor LS_LO[i][idx]
                }
                putLongBE(state, 0, hi)
                putLongBE(state, 8, lo)
            }
            val finalKey = roundKeys[ROUND_KEYS - 1]
            for (i in 0 until BLOCK_BYTES) {
                output[outputOff + i] = (state[i].toInt() xor finalKey[i].toInt()).toByte()
            }
        } finally {
            state.fill(0)
        }
    }

    /**
     * Decrypts a single 16-byte block from [input] at [inputOff] into [output] at [outputOff].
     */
    fun decryptBlock(input: ByteArray, inputOff: Int, output: ByteArray, outputOff: Int) {
        checkNotWiped()
        checkBlockBounds(input, inputOff, output, outputOff)
        try {
            val lastKey = roundKeys[ROUND_KEYS - 1]
            for (i in 0 until BLOCK_BYTES) {
                state[i] = (input[inputOff + i].toInt() xor lastKey[i].toInt()).toByte()
            }
            for (round in ROUND_KEYS - 2 downTo 0) {
                lInvTransform(state)
                sInvTransform(state)
                val rk = roundKeys[round]
                for (i in 0 until BLOCK_BYTES) {
                    state[i] = (state[i].toInt() xor rk[i].toInt()).toByte()
                }
            }
            System.arraycopy(state, 0, output, outputOff, BLOCK_BYTES)
        } finally {
            state.fill(0)
        }
    }

    /**
     * Encrypts or decrypts [len] bytes in CTR mode using a 128-bit counter formed as
     * `nonce12 || blockCounter32BE`, starting at `blockCounter = 1`.
     *
     * Throws [IllegalStateException] if the 32-bit block counter would exceed `0xFFFFFFFF`.
     */
    fun ctrCrypt(
        nonce12: ByteArray,
        input: ByteArray,
        inputOff: Int,
        len: Int,
        output: ByteArray,
        outputOff: Int
    ) {
        ctrCryptFromCounter(nonce12, 1L, input, inputOff, len, output, outputOff)
    }

    /**
     * Internal CTR helper accepting an explicit 1-based 32-bit [initialCounter] so counter
     * boundary and overflow enforcement can be verified directly.
     */
    internal fun ctrCryptFromCounter(
        nonce12: ByteArray,
        initialCounter: Long,
        input: ByteArray,
        inputOff: Int,
        len: Int,
        output: ByteArray,
        outputOff: Int
    ) {
        checkNotWiped()
        require(nonce12.size == NONCE_BYTES) { "Nonce must be $NONCE_BYTES bytes" }
        require(initialCounter in 1L..MAX_CTR_BLOCKS) { "Initial CTR counter out of range" }
        if (len < 0 || inputOff < 0 || inputOff > input.size - len) {
            throw IndexOutOfBoundsException("Invalid input slice")
        }
        if (outputOff < 0 || outputOff > output.size - len) {
            throw IndexOutOfBoundsException("Invalid output slice")
        }
        if (input === output && outputOff > inputOff && outputOff < inputOff + len) {
            throw IllegalArgumentException("Overlapping input and output slices cannot advance forward")
        }
        if (len == 0) return

        val requiredBlocks = (len.toLong() + (BLOCK_BYTES - 1L)) / BLOCK_BYTES.toLong()
        if (requiredBlocks > MAX_CTR_BLOCKS - initialCounter + 1L) {
            throw IllegalStateException("Kuznyechik CTR counter overflow")
        }

        try {
            System.arraycopy(nonce12, 0, counterBlock, 0, NONCE_BYTES)
            var remaining = len
            var inPos = inputOff
            var outPos = outputOff
            var blockCounter = initialCounter

            while (remaining > 0) {
                counterBlock[12] = ((blockCounter ushr 24) and 0xFFL).toByte()
                counterBlock[13] = ((blockCounter ushr 16) and 0xFFL).toByte()
                counterBlock[14] = ((blockCounter ushr 8) and 0xFFL).toByte()
                counterBlock[15] = (blockCounter and 0xFFL).toByte()

                encryptBlock(counterBlock, 0, keystreamBlock, 0)
                val chunk = minOf(remaining, BLOCK_BYTES)
                for (i in 0 until chunk) {
                    output[outPos + i] =
                        (input[inPos + i].toInt() xor keystreamBlock[i].toInt()).toByte()
                }
                inPos += chunk
                outPos += chunk
                remaining -= chunk
                blockCounter += 1L
            }
        } finally {
            counterBlock.fill(0)
            keystreamBlock.fill(0)
        }
    }

    /**
     * Zeroizes all round keys and scratch buffers and marks this instance unusable.
     */
    fun wipe() {
        for (rk in roundKeys) {
            rk.fill(0)
        }
        state.fill(0)
        counterBlock.fill(0)
        keystreamBlock.fill(0)
        wiped = true
    }

    /**
     * Returns a copy of round key [index] (1-based, `1..10`) for test vector verification.
     */
    internal fun roundKey(index: Int): ByteArray {
        checkNotWiped()
        require(index in 1..ROUND_KEYS) { "Round key index must be in 1..$ROUND_KEYS" }
        return roundKeys[index - 1].copyOf()
    }

    private fun checkNotWiped() {
        check(!wiped) { "KuznyechikEngine has been wiped" }
    }

    private fun checkBlockBounds(input: ByteArray, inputOff: Int, output: ByteArray, outputOff: Int) {
        if (inputOff < 0 || inputOff > input.size - BLOCK_BYTES) {
            throw IndexOutOfBoundsException("Invalid input block bounds")
        }
        if (outputOff < 0 || outputOff > output.size - BLOCK_BYTES) {
            throw IndexOutOfBoundsException("Invalid output block bounds")
        }
    }

    companion object {
        const val BLOCK_BYTES = 16
        const val KEY_BYTES = 32
        const val NONCE_BYTES = 12
        internal const val ROUND_KEYS = 10
        private const val MAX_CTR_BLOCKS = 0xFFFFFFFFL
        private const val GF_POLY_LOW = 0xC3 // x^8 + x^7 + x^6 + x + 1 (0x1C3)

        private val PI = intArrayOf(
            0xFC, 0xEE, 0xDD, 0x11, 0xCF, 0x6E, 0x31, 0x16, 0xFB, 0xC4, 0xFA, 0xDA, 0x23, 0xC5, 0x04, 0x4D,
            0xE9, 0x77, 0xF0, 0xDB, 0x93, 0x2E, 0x99, 0xBA, 0x17, 0x36, 0xF1, 0xBB, 0x14, 0xCD, 0x5F, 0xC1,
            0xF9, 0x18, 0x65, 0x5A, 0xE2, 0x5C, 0xEF, 0x21, 0x81, 0x1C, 0x3C, 0x42, 0x8B, 0x01, 0x8E, 0x4F,
            0x05, 0x84, 0x02, 0xAE, 0xE3, 0x6A, 0x8F, 0xA0, 0x06, 0x0B, 0xED, 0x98, 0x7F, 0xD4, 0xD3, 0x1F,
            0xEB, 0x34, 0x2C, 0x51, 0xEA, 0xC8, 0x48, 0xAB, 0xF2, 0x2A, 0x68, 0xA2, 0xFD, 0x3A, 0xCE, 0xCC,
            0xB5, 0x70, 0x0E, 0x56, 0x08, 0x0C, 0x76, 0x12, 0xBF, 0x72, 0x13, 0x47, 0x9C, 0xB7, 0x5D, 0x87,
            0x15, 0xA1, 0x96, 0x29, 0x10, 0x7B, 0x9A, 0xC7, 0xF3, 0x91, 0x78, 0x6F, 0x9D, 0x9E, 0xB2, 0xB1,
            0x32, 0x75, 0x19, 0x3D, 0xFF, 0x35, 0x8A, 0x7E, 0x6D, 0x54, 0xC6, 0x80, 0xC3, 0xBD, 0x0D, 0x57,
            0xDF, 0xF5, 0x24, 0xA9, 0x3E, 0xA8, 0x43, 0xC9, 0xD7, 0x79, 0xD6, 0xF6, 0x7C, 0x22, 0xB9, 0x03,
            0xE0, 0x0F, 0xEC, 0xDE, 0x7A, 0x94, 0xB0, 0xBC, 0xDC, 0xE8, 0x28, 0x50, 0x4E, 0x33, 0x0A, 0x4A,
            0xA7, 0x97, 0x60, 0x73, 0x1E, 0x00, 0x62, 0x44, 0x1A, 0xB8, 0x38, 0x82, 0x64, 0x9F, 0x26, 0x41,
            0xAD, 0x45, 0x46, 0x92, 0x27, 0x5E, 0x55, 0x2F, 0x8C, 0xA3, 0xA5, 0x7D, 0x69, 0xD5, 0x95, 0x3B,
            0x07, 0x58, 0xB3, 0x40, 0x86, 0xAC, 0x1D, 0xF7, 0x30, 0x37, 0x6B, 0xE4, 0x88, 0xD9, 0xE7, 0x89,
            0xE1, 0x1B, 0x83, 0x49, 0x4C, 0x3F, 0xF8, 0xFE, 0x8D, 0x53, 0xAA, 0x90, 0xCA, 0xD8, 0x85, 0x61,
            0x20, 0x71, 0x67, 0xA4, 0x2D, 0x2B, 0x09, 0x5B, 0xCB, 0x9B, 0x25, 0xD0, 0xBE, 0xE5, 0x6C, 0x52,
            0x59, 0xA6, 0x74, 0xD2, 0xE6, 0xF4, 0xB4, 0xC0, 0xD1, 0x66, 0xAF, 0xC2, 0x39, 0x4B, 0x63, 0xB6
        )

        private val PI_INV = IntArray(256).also { inv ->
            for (i in PI.indices) {
                inv[PI[i]] = i
            }
        }

        private val L_COEFF = intArrayOf(
            148, 32, 133, 16, 194, 192, 1, 251, 1, 192, 194, 16, 133, 32, 148, 1
        )

        // Precomputed fused L(S(unit vector)) tables for fast forward encryption.
        private val LS_HI = Array(BLOCK_BYTES) { LongArray(256) }
        private val LS_LO = Array(BLOCK_BYTES) { LongArray(256) }

        init {
            val tmp = ByteArray(BLOCK_BYTES)
            for (pos in 0 until BLOCK_BYTES) {
                for (value in 0 until 256) {
                    tmp.fill(0)
                    tmp[pos] = PI[value].toByte()
                    lTransform(tmp)
                    LS_HI[pos][value] = getLongBE(tmp, 0)
                    LS_LO[pos][value] = getLongBE(tmp, 8)
                }
            }
        }

        private fun gfMul(aInitial: Int, bInitial: Int): Int {
            var a = aInitial and 0xFF
            var b = bInitial and 0xFF
            var result = 0
            for (bit in 0 until 8) {
                val addMask = -(b and 1)
                result = result xor (a and addMask)
                val highMask = -((a ushr 7) and 1)
                a = ((a shl 1) and 0xFF) xor (GF_POLY_LOW and highMask)
                b = b ushr 1
            }
            return result
        }

        private fun rTransform(block: ByteArray) {
            var acc = 0
            for (i in 0 until BLOCK_BYTES) {
                acc = acc xor gfMul(block[i].toInt() and 0xFF, L_COEFF[i])
            }
            for (i in BLOCK_BYTES - 1 downTo 1) {
                block[i] = block[i - 1]
            }
            block[0] = acc.toByte()
        }

        private fun rInvTransform(block: ByteArray) {
            var acc = block[0].toInt() and 0xFF
            for (i in 0 until BLOCK_BYTES - 1) {
                val shifted = block[i + 1]
                block[i] = shifted
                acc = acc xor gfMul(shifted.toInt() and 0xFF, L_COEFF[i])
            }
            block[BLOCK_BYTES - 1] = acc.toByte()
        }

        internal fun lTransform(block: ByteArray) {
            repeat(BLOCK_BYTES) { rTransform(block) }
        }

        internal fun lInvTransform(block: ByteArray) {
            repeat(BLOCK_BYTES) { rInvTransform(block) }
        }

        private fun sInvTransform(block: ByteArray) {
            for (i in 0 until BLOCK_BYTES) {
                block[i] = PI_INV[block[i].toInt() and 0xFF].toByte()
            }
        }

        private fun sAndLTransform(block: ByteArray) {
            var hi = 0L
            var lo = 0L
            for (i in 0 until BLOCK_BYTES) {
                val idx = block[i].toInt() and 0xFF
                hi = hi xor LS_HI[i][idx]
                lo = lo xor LS_LO[i][idx]
            }
            putLongBE(block, 0, hi)
            putLongBE(block, 8, lo)
        }

        private fun getLongBE(bytes: ByteArray, off: Int): Long {
            return ((bytes[off].toLong() and 0xFFL) shl 56) or
                ((bytes[off + 1].toLong() and 0xFFL) shl 48) or
                ((bytes[off + 2].toLong() and 0xFFL) shl 40) or
                ((bytes[off + 3].toLong() and 0xFFL) shl 32) or
                ((bytes[off + 4].toLong() and 0xFFL) shl 24) or
                ((bytes[off + 5].toLong() and 0xFFL) shl 16) or
                ((bytes[off + 6].toLong() and 0xFFL) shl 8) or
                (bytes[off + 7].toLong() and 0xFFL)
        }

        private fun putLongBE(bytes: ByteArray, off: Int, value: Long) {
            bytes[off] = ((value ushr 56) and 0xFFL).toByte()
            bytes[off + 1] = ((value ushr 48) and 0xFFL).toByte()
            bytes[off + 2] = ((value ushr 40) and 0xFFL).toByte()
            bytes[off + 3] = ((value ushr 32) and 0xFFL).toByte()
            bytes[off + 4] = ((value ushr 24) and 0xFFL).toByte()
            bytes[off + 5] = ((value ushr 16) and 0xFFL).toByte()
            bytes[off + 6] = ((value ushr 8) and 0xFFL).toByte()
            bytes[off + 7] = (value and 0xFFL).toByte()
        }
    }
}
