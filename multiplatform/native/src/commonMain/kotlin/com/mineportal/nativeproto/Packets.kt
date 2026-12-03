package com.mineportal.nativeproto

/** Java Edition 1.21 / 1.21.1, protocol 767. Other protocols are rejected. */
const val PROTOCOL_767 = 767

const val SESSION_JOIN_URL = "https://sessionserver.mojang.com/session/minecraft/join"

internal fun handshake(host: String, port: Int, nextState: Int): ByteArray =
    Buf.frame(byteArrayOf(0) + Buf.varInt(PROTOCOL_767) + Buf.string(host) + ushort(port) + Buf.varInt(nextState))

internal fun statusRequest(): ByteArray = Buf.frame(byteArrayOf(0))

internal fun loginStart(name: String, uuid: ByteArray): ByteArray {
    require(uuid.size == 16)
    return Buf.frame(byteArrayOf(0) + Buf.string(name) + uuid)
}

internal data class EncryptionRequest(
    val serverId: String,
    val publicKey: ByteArray,
    val verifyToken: ByteArray,
    val shouldAuthenticate: Boolean,
)

internal fun parseEncryptionRequest(payload: ByteArray): EncryptionRequest {
    val buf = Buf(payload)
    if (buf.readVarInt() != 0x01) {
        throw ProtocolException("암호화 요청이 아니에요")
    }
    val serverId = buf.readString(20)
    val key = buf.read(buf.readVarInt())
    val token = buf.read(buf.readVarInt())
    if (buf.remaining() < 1) {
        throw ProtocolException("암호화 요청이 잘렸어요")
    }
    return EncryptionRequest(serverId, key, token, buf.readByte() != 0)
}

internal fun encryptionResponse(secret: ByteArray, token: ByteArray): ByteArray =
    Buf.frame(byteArrayOf(1) + Buf.varInt(secret.size) + secret + Buf.varInt(token.size) + token)

internal fun loginAcknowledged(): ByteArray = Buf.frame(byteArrayOf(3))

internal fun clientInformation(): ByteArray {
    val body =
        byteArrayOf(0) +
            Buf.string("en_US") +
            byteArrayOf(8) +
            Buf.varInt(0) +
            byteArrayOf(1, 0x7f) +
            Buf.varInt(1) +
            byteArrayOf(0, 1)
    return Buf.frame(body)
}

internal fun finishConfigurationAck(): ByteArray = Buf.frame(byteArrayOf(3))

internal fun pluginResponse(messageId: Int): ByteArray =
    Buf.frame(Buf.varInt(0x02) + Buf.varInt(messageId) + byteArrayOf(0))

internal fun loginCookieResponse(key: String): ByteArray =
    Buf.frame(byteArrayOf(0x04) + Buf.string(key) + byteArrayOf(0))

internal fun configCookieResponse(key: String): ByteArray =
    Buf.frame(byteArrayOf(0x01) + Buf.string(key) + byteArrayOf(0))

internal fun confirmTeleport(id: Int): ByteArray = Buf.frame(Buf.varInt(0x00) + Buf.varInt(id))

internal fun keepAliveReply(id: Long, packetId: Int = 0x18): ByteArray =
    Buf.frame(byteArrayOf(packetId.toByte()) + long(id))

internal fun knownPacksResponse(): ByteArray = Buf.frame(byteArrayOf(0x07, 0x00))

/**
 * Configuration packet 0x06. Result 0 is SUCCESSFULLY_LOADED. This client does not download the
 * pack; a forced pack still waits for that terminal result before the server will continue.
 */
internal fun resourcePackResponse(id: ByteArray): ByteArray {
    require(id.size == 16)
    return Buf.frame(byteArrayOf(0x06) + id + Buf.varInt(0))
}

/** Command without the leading slash. Packet 0x04 is only the command string. */
internal fun chatCommand(command: String): ByteArray = Buf.frame(byteArrayOf(0x04) + Buf.string(command))

/** Unsigned chat. Signature is absent, so secure-profile servers may drop it. */
internal fun chatMessage(message: String, timestamp: Long): ByteArray {
    val body =
        byteArrayOf(0x06) +
            Buf.string(message) +
            long(timestamp) +
            long(0) +
            byteArrayOf(0) +
            Buf.varInt(0) +
            byteArrayOf(0, 0, 0)
    return Buf.frame(body)
}

internal data class StatusHello(val protocol: Int, val json: String)

internal fun parseStatus(payload: ByteArray): StatusHello {
    val buf = Buf(payload)
    if (buf.readVarInt() != 0x00) {
        throw ProtocolException("상태 응답이 아니에요")
    }
    val json = buf.readString(32767)
    return StatusHello(protocolField(json), json)
}

internal fun protocolField(json: String): Int {
    val key = "\"protocol\""
    val at = json.indexOf(key)
    if (at < 0) {
        throw ProtocolException("프로토콜 번호가 없어요")
    }
    var index = at + key.length
    while (index < json.length && json[index].isWhitespace()) {
        index++
    }
    if (index >= json.length || json[index] != ':') {
        throw ProtocolException("프로토콜 번호가 없어요")
    }
    index++
    while (index < json.length && json[index].isWhitespace()) {
        index++
    }
    if (index >= json.length || !json[index].isDigit()) {
        throw ProtocolException("프로토콜 번호가 없어요")
    }
    val start = index
    while (index < json.length && json[index].isDigit()) {
        index++
    }
    return json.substring(start, index).toInt()
}

internal sealed interface PlayPacket {
    data class Chat(val text: String) : PlayPacket

    data class KeepAlive(val id: Long, val replyId: Int) : PlayPacket

    data object KnownPacks : PlayPacket

    data class Teleport(val id: Int) : PlayPacket

    data class Disconnect(val reason: String) : PlayPacket

    data object FinishConfiguration : PlayPacket

    data class Compression(val threshold: Int) : PlayPacket

    data class Encrypt(val request: EncryptionRequest) : PlayPacket

    data class Plugin(val messageId: Int) : PlayPacket

    data class Cookie(val key: String, val configuration: Boolean) : PlayPacket

    data class ResourcePack(val id: ByteArray) : PlayPacket

    data object LoginSuccess : PlayPacket

    data object Ignored : PlayPacket
}

internal fun classify(phase: Phase, payload: ByteArray): PlayPacket {
    val buf = Buf(payload)
    val id = buf.readVarInt()
    return when (phase) {
        Phase.LOGIN ->
            when (id) {
                0x00 -> PlayPacket.Disconnect(buf.readString(262144))
                0x01 -> PlayPacket.Encrypt(parseEncryptionRequest(payload))
                0x02 -> PlayPacket.LoginSuccess
                0x03 -> PlayPacket.Compression(buf.readVarInt())
                0x04 -> PlayPacket.Plugin(buf.readVarInt())
                0x05 -> PlayPacket.Cookie(buf.readString(32767), configuration = false)
                else -> PlayPacket.Ignored
            }
        Phase.CONFIG ->
            when (id) {
                0x02 -> PlayPacket.Disconnect(readText(buf.read(buf.remaining())))
                0x00 -> PlayPacket.Cookie(buf.readString(32767), configuration = true)
                0x03 -> PlayPacket.FinishConfiguration
                0x04 -> PlayPacket.KeepAlive(buf.readLong(), 0x04)
                0x09 -> {
                    if (buf.remaining() < 16) {
                        throw ProtocolException("리소스 팩 패킷이 잘렸어요")
                    }
                    PlayPacket.ResourcePack(buf.read(16))
                }
                0x0E -> PlayPacket.KnownPacks
                else -> PlayPacket.Ignored
            }
        Phase.PLAY ->
            when (id) {
                0x1D -> PlayPacket.Disconnect(readText(buf.read(buf.remaining())))
                0x26 -> PlayPacket.KeepAlive(buf.readLong(), 0x18)
                0x40 -> PlayPacket.Teleport(teleportId(buf))
                0x6C -> {
                    val text = readText(buf.read(buf.remaining() - 1))
                    val overlay = buf.readByte() != 0
                    if (overlay) PlayPacket.Ignored else PlayPacket.Chat(text)
                }
                else -> PlayPacket.Ignored
            }
        Phase.STATUS -> PlayPacket.Ignored
    }
}

internal enum class Phase { STATUS, LOGIN, CONFIG, PLAY }

private fun teleportId(buf: Buf): Int {
    if (buf.remaining() < 34) {
        throw ProtocolException("위치 패킷이 잘렸어요")
    }
    buf.read(33)
    return buf.readVarInt()
}

/**
 * Network NBT text. A plain component is a nameless string tag. A compound uses `text` when that
 * field is present. A translatable component has no local language table, so the visible words
 * are the last `with` argument: the chat message, or the kick reason. The translation key is
 * kept only when the component has no arguments.
 */
internal fun readText(bytes: ByteArray): String {
    if (bytes.isEmpty()) {
        throw ProtocolException("잘린 NBT")
    }
    return Nbt(bytes).readRootText()
}

private class Nbt(bytes: ByteArray) {
    private val buf = Buf(bytes)

    fun readRootText(): String {
        return when (val type = buf.readByte()) {
            8 -> readStringValue()
            10 -> readCompound()
            else -> throw ProtocolException("지원하지 않는 텍스트예요")
        }
    }

    private fun readCompound(): String {
        var literal: String? = null
        var key: String? = null
        val arguments = ArrayList<String>()
        val extra = ArrayList<String>()
        while (true) {
            val type = buf.readByte()
            if (type == 0) {
                val shownLiteral = literal
                val shownKey = key
                val own =
                    when {
                        !shownLiteral.isNullOrEmpty() -> shownLiteral
                        arguments.isNotEmpty() -> arguments.last()
                        !shownKey.isNullOrEmpty() -> shownKey
                        else -> shownLiteral.orEmpty()
                    }
                return own + extra.joinToString("")
            }
            val name = readStringValue()
            when {
                type == 8 && name == "text" -> literal = readStringValue()
                type == 8 && name == "translate" -> key = readStringValue()
                type == 8 && name == "extra" -> extra.add(readStringValue())
                name == "with" && type == 9 -> arguments.addAll(readListParts())
                name == "with" && type == 10 -> arguments.add(readCompound())
                name == "extra" && type == 9 -> extra.add(readList())
                name == "extra" && type == 10 -> extra.add(readCompound())
                else -> skip(type)
            }
        }
    }

    private fun readList(): String = readListParts().joinToString("")

    private fun readListParts(): List<String> {
        val type = buf.readByte()
        val count = buf.readInt()
        if (count < 0 || count > 4096) {
            throw ProtocolException("NBT 목록이 너무 커요")
        }
        val parts = ArrayList<String>()
        repeat(count) {
            when (type) {
                8 -> parts.add(readStringValue())
                10 -> parts.add(readCompound())
                else -> skip(type)
            }
        }
        return parts
    }

    private fun skip(type: Int) {
        when (type) {
            1 -> buf.readByte()
            2 -> buf.read(2)
            3, 5 -> buf.read(4)
            4, 6 -> buf.read(8)
            7 -> buf.read(buf.readInt())
            8 -> readStringValue()
            9 -> readList()
            10 -> readCompound()
            11 -> repeat(buf.readInt()) { buf.read(4) }
            12 -> repeat(buf.readInt()) { buf.read(8) }
            else -> throw ProtocolException("지원하지 않는 NBT예요")
        }
    }

    private fun readStringValue(): String {
        val length = buf.readUnsignedShort()
        return buf.read(length).decodeToString()
    }

    private fun Buf.readInt(): Int =
        (readByte() shl 24) or (readByte() shl 16) or (readByte() shl 8) or readByte()
}

private fun ushort(value: Int): ByteArray = byteArrayOf((value ushr 8).toByte(), value.toByte())

private fun long(value: Long): ByteArray {
    val out = ByteArray(8)
    for (i in 7 downTo 0) {
        out[i] = (value ushr ((7 - i) * 8)).toByte()
    }
    return out
}
