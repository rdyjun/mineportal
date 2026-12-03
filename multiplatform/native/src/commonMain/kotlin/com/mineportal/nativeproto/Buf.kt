package com.mineportal.nativeproto

/** Big-endian Minecraft buffer. VarInts are at most five bytes. */
internal class Buf(private val bytes: ByteArray = ByteArray(0)) {
    private var cursor = 0

    fun remaining(): Int = bytes.size - cursor

    fun readByte(): Int {
        if (cursor >= bytes.size) {
            throw ProtocolException("잘린 패킷")
        }
        return bytes[cursor++].toInt() and 0xff
    }

    fun read(count: Int): ByteArray {
        if (count < 0 || cursor + count > bytes.size) {
            throw ProtocolException("잘린 패킷")
        }
        val slice = bytes.copyOfRange(cursor, cursor + count)
        cursor += count
        return slice
    }

    fun readVarInt(): Int {
        var value = 0
        var position = 0
        while (true) {
            val current = readByte()
            value = value or ((current and 0x7f) shl position)
            if (current and 0x80 == 0) {
                return value
            }
            position += 7
            if (position >= 32) {
                throw ProtocolException("VarInt가 너무 길어요")
            }
        }
    }

    fun readString(maxChars: Int): String {
        val length = readVarInt()
        if (length < 0 || length > maxChars * 3) {
            throw ProtocolException("문자열이 너무 길어요")
        }
        val raw = read(length)
        val text = raw.decodeToString()
        if (text.length > maxChars) {
            throw ProtocolException("문자열이 너무 길어요")
        }
        return text
    }

    fun readLong(): Long {
        var value = 0L
        repeat(8) { value = (value shl 8) or readByte().toLong() }
        return value
    }

    fun readUnsignedShort(): Int = (readByte() shl 8) or readByte()

    companion object {
        fun varInt(value: Int): ByteArray {
            val out = ArrayList<Byte>(5)
            var rest = value
            while (true) {
                if (rest and 0x7f.inv() == 0) {
                    out.add(rest.toByte())
                    return out.toByteArray()
                }
                out.add(((rest and 0x7f) or 0x80).toByte())
                rest = rest ushr 7
            }
        }

        fun string(value: String): ByteArray {
            val raw = value.encodeToByteArray()
            return varInt(raw.size) + raw
        }

        fun frame(payload: ByteArray): ByteArray {
            if (payload.size > MAX_PACKET) {
                throw ProtocolException("패킷이 너무 커요")
            }
            return varInt(payload.size) + payload
        }
    }
}

internal const val MAX_PACKET = 2 * 1024 * 1024

class ProtocolException(message: String) : RuntimeException(message)

internal operator fun ByteArray.plus(other: ByteArray): ByteArray {
    val out = ByteArray(size + other.size)
    copyInto(out)
    other.copyInto(out, size)
    return out
}
