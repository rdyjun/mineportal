package com.mineportal.nativeproto

/** SHA-1, AES-128-CFB8, and RSA PKCS#1 used by the Minecraft login. No java.security. */
internal fun sha1(message: ByteArray): ByteArray {
    val bitLength = message.size.toLong() * 8L
    val zeros = (64 - ((message.size + 1 + 8) % 64)) % 64
    val data = ByteArray(message.size + 1 + zeros + 8)
    message.copyInto(data)
    data[message.size] = 0x80.toByte()
    for (i in 0 until 8) {
        data[data.size - 1 - i] = ((bitLength ushr (8 * i)) and 0xff).toByte()
    }
    var h0 = 0x67452301
    var h1 = 0xEFCDAB89.toInt()
    var h2 = 0x98BADCFE.toInt()
    var h3 = 0x10325476
    var h4 = 0xC3D2E1F0.toInt()
    val words = IntArray(80)
    var offset = 0
    while (offset < data.size) {
        for (i in 0 until 16) {
            val at = offset + i * 4
            words[i] =
                ((data[at].toInt() and 0xff) shl 24) or
                ((data[at + 1].toInt() and 0xff) shl 16) or
                ((data[at + 2].toInt() and 0xff) shl 8) or
                (data[at + 3].toInt() and 0xff)
        }
        for (i in 16 until 80) {
            words[i] = (words[i - 3] xor words[i - 8] xor words[i - 14] xor words[i - 16]).rotateLeft(1)
        }
        var a = h0
        var b = h1
        var c = h2
        var d = h3
        var e = h4
        for (i in 0 until 80) {
            val f: Int
            val k: Int
            when (i) {
                in 0..19 -> {
                    f = (b and c) or (b.inv() and d)
                    k = 0x5A827999
                }
                in 20..39 -> {
                    f = b xor c xor d
                    k = 0x6ED9EBA1
                }
                in 40..59 -> {
                    f = (b and c) or (b and d) or (c and d)
                    k = 0x8F1BBCDC.toInt()
                }
                else -> {
                    f = b xor c xor d
                    k = 0xCA62C1D6.toInt()
                }
            }
            val next = a.rotateLeft(5) + f + e + k + words[i]
            e = d
            d = c
            c = b.rotateLeft(30)
            b = a
            a = next
        }
        h0 += a
        h1 += b
        h2 += c
        h3 += d
        h4 += e
        offset += 64
    }
    return wordBytes(h0) + wordBytes(h1) + wordBytes(h2) + wordBytes(h3) + wordBytes(h4)
}

private fun wordBytes(value: Int): ByteArray =
    byteArrayOf(
        (value ushr 24).toByte(),
        (value ushr 16).toByte(),
        (value ushr 8).toByte(),
        value.toByte(),
    )

/** Minecraft's signed SHA-1 hex digest. A high bit makes the hash negative. */
internal fun minecraftHex(digest: ByteArray): String {
    val negative = digest.isNotEmpty() && (digest[0].toInt() and 0x80) != 0
    val magnitude = if (negative) negate(digest) else digest
    val hex = buildString {
        var started = false
        for (byte in magnitude) {
            val value = byte.toInt() and 0xff
            val high = HEX[value ushr 4]
            val low = HEX[value and 0x0f]
            if (!started && high == '0' && low == '0') {
                continue
            }
            if (!started && high == '0') {
                append(low)
                started = true
                continue
            }
            append(high)
            append(low)
            started = true
        }
        if (!started) {
            append('0')
        }
    }
    return if (negative) "-$hex" else hex
}

private const val HEX = "0123456789abcdef"

private fun negate(bytes: ByteArray): ByteArray {
    val out = ByteArray(bytes.size)
    var carry = 1
    for (i in bytes.indices.reversed()) {
        val value = ((bytes[i].toInt() and 0xff).inv() and 0xff) + carry
        out[i] = (value and 0xff).toByte()
        carry = value ushr 8
    }
    var start = 0
    while (start < out.size - 1 && out[start] == 0.toByte()) {
        start++
    }
    return out.copyOfRange(start, out.size)
}

internal fun serverIdHash(serverId: String, secret: ByteArray, publicKey: ByteArray): String {
    return minecraftHex(sha1(serverId.encodeToByteArray() + secret + publicKey))
}

internal class Cfb8(key: ByteArray, iv: ByteArray) {
    private val aes = Aes128(key)
    private val shift = iv.copyOf(16)

    fun encrypt(plain: Byte): Byte = step(plain, feedOutput = true)

    fun decrypt(cipher: Byte): Byte = step(cipher, feedOutput = false)

    fun encrypt(plain: ByteArray): ByteArray = ByteArray(plain.size) { encrypt(plain[it]) }

    fun decrypt(cipher: ByteArray): ByteArray = ByteArray(cipher.size) { decrypt(cipher[it]) }

    private fun step(input: Byte, feedOutput: Boolean): Byte {
        val keystream = aes.encryptBlock(shift)[0]
        val mixed = ((input.toInt() and 0xff) xor (keystream.toInt() and 0xff)).toByte()
        val cipher = if (feedOutput) mixed else input
        for (i in 0 until 15) {
            shift[i] = shift[i + 1]
        }
        shift[15] = cipher
        return mixed
    }
}

internal class Aes128(key: ByteArray) {
    private val roundKeys: Array<ByteArray> = expand(key)

    fun encryptBlock(block: ByteArray): ByteArray {
        val state = Array(4) { row -> IntArray(4) { col -> block[col * 4 + row].toInt() and 0xff } }
        addRound(state, 0)
        for (round in 1..9) {
            subBytes(state)
            shiftRows(state)
            mixColumns(state)
            addRound(state, round)
        }
        subBytes(state)
        shiftRows(state)
        addRound(state, 10)
        val out = ByteArray(16)
        for (col in 0..3) {
            for (row in 0..3) {
                out[col * 4 + row] = state[row][col].toByte()
            }
        }
        return out
    }

    private fun addRound(state: Array<IntArray>, round: Int) {
        val key = roundKeys[round]
        for (col in 0..3) {
            for (row in 0..3) {
                state[row][col] = state[row][col] xor (key[col * 4 + row].toInt() and 0xff)
            }
        }
    }

    private fun subBytes(state: Array<IntArray>) {
        for (row in 0..3) {
            for (col in 0..3) {
                state[row][col] = sbox(state[row][col])
            }
        }
    }

    private fun shiftRows(state: Array<IntArray>) {
        for (row in 1..3) {
            val copy = state[row].copyOf()
            for (col in 0..3) {
                state[row][col] = copy[(col + row) % 4]
            }
        }
    }

    private fun mixColumns(state: Array<IntArray>) {
        for (col in 0..3) {
            val a = state.map { it[col] }
            state[0][col] = gf(2, a[0]) xor gf(3, a[1]) xor a[2] xor a[3]
            state[1][col] = a[0] xor gf(2, a[1]) xor gf(3, a[2]) xor a[3]
            state[2][col] = a[0] xor a[1] xor gf(2, a[2]) xor gf(3, a[3])
            state[3][col] = gf(3, a[0]) xor a[1] xor a[2] xor gf(2, a[3])
        }
    }

    companion object {
        private val box: IntArray = IntArray(256) { sboxValue(it) }
        private val rcon = intArrayOf(0x01, 0x02, 0x04, 0x08, 0x10, 0x20, 0x40, 0x80, 0x1b, 0x36)

        private fun sbox(value: Int): Int = box[value and 0xff]

        private fun sboxValue(value: Int): Int {
            val inverse = gfInverse(value)
            var mixed = inverse
            var rotated = inverse
            repeat(4) {
                rotated = ((rotated shl 1) or (rotated ushr 7)) and 0xff
                mixed = mixed xor rotated
            }
            return mixed xor 0x63
        }

        private fun gfInverse(value: Int): Int {
            if (value == 0) {
                return 0
            }
            for (candidate in 1..255) {
                if (gf(value, candidate) == 1) {
                    return candidate
                }
            }
            return 0
        }

        private fun gf(left: Int, right: Int): Int {
            var a = left
            var b = right
            var product = 0
            repeat(8) {
                if (b and 1 != 0) {
                    product = product xor a
                }
                val high = a and 0x80
                a = (a shl 1) and 0xff
                if (high != 0) {
                    a = a xor 0x1b
                }
                b = b ushr 1
            }
            return product
        }

        private fun expand(key: ByteArray): Array<ByteArray> {
            require(key.size == 16) { "AES-128" }
            val words = IntArray(44)
            for (i in 0 until 4) {
                words[i] = readInt(key, i * 4)
            }
            for (i in 4 until 44) {
                var temp = words[i - 1]
                if (i % 4 == 0) {
                    temp = subWord(rotWord(temp)) xor (rcon[i / 4 - 1] shl 24)
                }
                words[i] = words[i - 4] xor temp
            }
            return Array(11) { round ->
                val block = ByteArray(16)
                for (col in 0..3) {
                    val word = words[round * 4 + col]
                    block[col * 4] = (word ushr 24).toByte()
                    block[col * 4 + 1] = (word ushr 16).toByte()
                    block[col * 4 + 2] = (word ushr 8).toByte()
                    block[col * 4 + 3] = word.toByte()
                }
                block
            }
        }

        private fun readInt(bytes: ByteArray, at: Int): Int =
            ((bytes[at].toInt() and 0xff) shl 24) or
                ((bytes[at + 1].toInt() and 0xff) shl 16) or
                ((bytes[at + 2].toInt() and 0xff) shl 8) or
                (bytes[at + 3].toInt() and 0xff)

        private fun rotWord(word: Int): Int = (word shl 8) or (word ushr 24)

        private fun subWord(word: Int): Int {
            var out = 0
            for (shift in intArrayOf(24, 16, 8, 0)) {
                out = out or (sbox((word ushr shift) and 0xff) shl shift)
            }
            return out
        }
    }
}

internal fun rsaEncrypt(publicKeyDer: ByteArray, plain: ByteArray, random: (Int) -> ByteArray): ByteArray {
    val (modulus, exponent) = rsaPublic(publicKeyDer)
    val width = modulus.size
    val padding = width - plain.size - 3
    if (padding < 8) {
        throw ProtocolException("RSA 평문이 너무 길어요")
    }
    val encoded = ByteArray(width)
    encoded[0] = 0
    encoded[1] = 2
    var filled = 0
    var spins = 0
    while (filled < padding) {
        if (spins++ > padding * 20) {
            throw ProtocolException("RSA 패딩을 만들지 못했어요")
        }
        for (byte in random(padding - filled)) {
            if (byte.toInt() != 0 && filled < padding) {
                encoded[2 + filled] = byte
                filled++
            }
        }
    }
    encoded[2 + padding] = 0
    plain.copyInto(encoded, 3 + padding)
    return toWidth(modPow(encoded, exponent, modulus), width)
}

internal fun rsaPublic(der: ByteArray): Pair<ByteArray, ByteArray> {
    val outer = Der(der)
    outer.expect(0x30)
    outer.enter()
    outer.expect(0x30)
    outer.skip()
    outer.expect(0x03)
    val bits = outer.readValue()
    if (bits.isEmpty() || bits[0].toInt() != 0) {
        throw ProtocolException("RSA 공개키가 아니에요")
    }
    val inner = Der(bits.copyOfRange(1, bits.size))
    inner.expect(0x30)
    inner.enter()
    inner.expect(0x02)
    val modulus = inner.integer()
    inner.expect(0x02)
    val exponent = inner.integer()
    if (modulus.isEmpty() || exponent.isEmpty()) {
        throw ProtocolException("RSA 공개키가 아니에요")
    }
    return modulus to exponent
}

private class Der(private val bytes: ByteArray) {
    private var cursor = 0

    fun expect(tag: Int) {
        if (cursor >= bytes.size || (bytes[cursor].toInt() and 0xff) != tag) {
            throw ProtocolException("RSA 공개키가 아니에요")
        }
        cursor++
    }

    fun enter() {
        val length = length()
        if (cursor + length > bytes.size) {
            throw ProtocolException("RSA 공개키가 잘렸어요")
        }
    }

    fun skip() {
        val length = length()
        if (cursor + length > bytes.size) {
            throw ProtocolException("RSA 공개키가 잘렸어요")
        }
        cursor += length
    }

    fun readValue(): ByteArray {
        val length = length()
        if (length < 0 || cursor + length > bytes.size) {
            throw ProtocolException("RSA 공개키가 잘렸어요")
        }
        val slice = bytes.copyOfRange(cursor, cursor + length)
        cursor += length
        return slice
    }

    fun integer(): ByteArray {
        val raw = readValue()
        var start = 0
        while (start < raw.size - 1 && raw[start] == 0.toByte()) {
            start++
        }
        return raw.copyOfRange(start, raw.size)
    }

    private fun length(): Int {
        if (cursor >= bytes.size) {
            throw ProtocolException("RSA 공개키가 잘렸어요")
        }
        val first = bytes[cursor++].toInt() and 0xff
        if (first and 0x80 == 0) {
            return first
        }
        val count = first and 0x7f
        if (count == 0 || count > 3 || cursor + count > bytes.size) {
            throw ProtocolException("RSA 공개키가 잘렸어요")
        }
        var value = 0
        repeat(count) {
            value = (value shl 8) or (bytes[cursor++].toInt() and 0xff)
        }
        return value
    }
}

internal fun modPow(base: ByteArray, exponent: ByteArray, modulus: ByteArray): ByteArray {
    val length = bitLength(exponent)
    var result = byteArrayOf(1)
    val reduced = mod(base, modulus)
    for (bit in length - 1 downTo 0) {
        result = mod(multiply(result, result), modulus)
        if (testBit(exponent, bit)) {
            result = mod(multiply(result, reduced), modulus)
        }
    }
    return result
}

internal fun multiply(left: ByteArray, right: ByteArray): ByteArray {
    if (isZero(left) || isZero(right)) {
        return byteArrayOf(0)
    }
    val a = strip(left)
    val b = strip(right)
    val acc = IntArray(a.size + b.size)
    for (i in a.indices) {
        val ai = a[a.size - 1 - i].toInt() and 0xff
        var carry = 0
        for (j in b.indices) {
            val at = acc.size - 1 - (i + j)
            val sum = acc[at] + ai * (b[b.size - 1 - j].toInt() and 0xff) + carry
            acc[at] = sum and 0xff
            carry = sum ushr 8
        }
        var at = acc.size - 1 - (i + b.size)
        while (carry > 0 && at >= 0) {
            val sum = acc[at] + carry
            acc[at] = sum and 0xff
            carry = sum ushr 8
            at--
        }
    }
    return strip(ByteArray(acc.size) { acc[it].toByte() })
}

internal fun mod(value: ByteArray, modulus: ByteArray): ByteArray {
    var rem = strip(value)
    val divisor = strip(modulus)
    if (isZero(divisor)) {
        throw ProtocolException("RSA 모듈러스가 0이에요")
    }
    if (compare(rem, divisor) < 0) {
        return rem
    }
    while (compare(rem, divisor) >= 0) {
        val shift = bitLength(rem) - bitLength(divisor)
        var shifted = if (shift <= 0) divisor else shiftLeft(divisor, shift)
        if (compare(shifted, rem) > 0 && shift > 0) {
            shifted = shiftLeft(divisor, shift - 1)
        }
        rem = subtract(rem, shifted)
    }
    return rem
}

internal fun shiftLeft(bytes: ByteArray, bits: Int): ByteArray {
    if (bits == 0 || isZero(bytes)) {
        return strip(bytes)
    }
    val whole = bits / 8
    val part = bits % 8
    val raw = ByteArray(strip(bytes).size + whole + 1)
    val source = strip(bytes)
    var carry = 0
    for (i in source.indices.reversed()) {
        val value = source[i].toInt() and 0xff
        raw[i + 1] = (((value shl part) and 0xff) or carry).toByte()
        carry = if (part == 0) 0 else value ushr (8 - part)
    }
    raw[0] = carry.toByte()
    return strip(raw)
}

internal fun subtract(left: ByteArray, right: ByteArray): ByteArray {
    val a = strip(left)
    val b = strip(right)
    if (compare(a, b) < 0) {
        throw ProtocolException("음수 뺄셈")
    }
    val out = ByteArray(a.size)
    val padded = ByteArray(a.size)
    b.copyInto(padded, a.size - b.size)
    var borrow = 0
    for (i in a.indices.reversed()) {
        var diff = (a[i].toInt() and 0xff) - (padded[i].toInt() and 0xff) - borrow
        if (diff < 0) {
            diff += 256
            borrow = 1
        } else {
            borrow = 0
        }
        out[i] = diff.toByte()
    }
    return strip(out)
}

internal fun compare(left: ByteArray, right: ByteArray): Int {
    val a = strip(left)
    val b = strip(right)
    if (a.size != b.size) {
        return a.size - b.size
    }
    for (i in a.indices) {
        val diff = (a[i].toInt() and 0xff) - (b[i].toInt() and 0xff)
        if (diff != 0) {
            return diff
        }
    }
    return 0
}

internal fun bitLength(bytes: ByteArray): Int {
    val value = strip(bytes)
    if (isZero(value)) {
        return 0
    }
    var bits = (value.size - 1) * 8
    var top = value[0].toInt() and 0xff
    while (top > 0) {
        bits++
        top = top ushr 1
    }
    return bits
}

internal fun testBit(bytes: ByteArray, bit: Int): Boolean {
    val value = strip(bytes)
    val fromEnd = bit / 8
    if (fromEnd >= value.size) {
        return false
    }
    return ((value[value.size - 1 - fromEnd].toInt() ushr (bit % 8)) and 1) == 1
}

internal fun isZero(bytes: ByteArray): Boolean = strip(bytes).all { it == 0.toByte() }

internal fun strip(bytes: ByteArray): ByteArray {
    var start = 0
    while (start < bytes.size - 1 && bytes[start] == 0.toByte()) {
        start++
    }
    return if (start == 0) bytes else bytes.copyOfRange(start, bytes.size)
}

internal fun toWidth(value: ByteArray, width: Int): ByteArray {
    val trimmed = strip(value)
    if (trimmed.size > width || (trimmed.size == 1 && trimmed[0] == 0.toByte() && width == 0)) {
        throw ProtocolException("RSA 결과가 키보다 커요")
    }
    if (trimmed.size == 1 && trimmed[0] == 0.toByte()) {
        return ByteArray(width)
    }
    val out = ByteArray(width)
    trimmed.copyInto(out, width - trimmed.size)
    return out
}
