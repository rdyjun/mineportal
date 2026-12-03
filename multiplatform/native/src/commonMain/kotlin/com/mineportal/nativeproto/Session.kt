package com.mineportal.nativeproto

/** Bytes on one TCP connection. Tests use a queue; iOS uses a POSIX socket. */
interface Link {
    fun write(bytes: ByteArray)

    fun readExact(count: Int): ByteArray

    fun close()
}

interface Compression {
    fun compress(raw: ByteArray): ByteArray

    fun decompress(data: ByteArray, size: Int): ByteArray
}

fun interface SessionJoin {
    fun join(url: String, body: String)
}

data class Profile(val name: String, val id: String, val accessToken: String)

enum class ChatResult { SENT, EMPTY, TOO_LONG }

/**
 * Speaks protocol 767 directly to the Minecraft server. The MinePortal host is refused before any
 * socket opens. The access token is sent only to the Mojang session server.
 */
class NativeSession(
    private val links: (String, Int) -> Link,
    private val join: SessionJoin,
    private val compression: Compression,
    private val random: (Int) -> ByteArray,
    private val now: () -> Long = { 0L },
    private val apiHost: String = "mineportal.kr",
) {
    private var channel: PlayChannel? = null

    fun connect(host: String, port: Int, profile: Profile): PlayChannel {
        if (host.equals(apiHost, ignoreCase = true)) {
            throw ProtocolException("게임 접속은 이 기기에서 바로 열어야 해요")
        }
        if (profile.accessToken.isBlank() || profile.name.isBlank() || profile.id.isBlank()) {
            throw ProtocolException("Microsoft 로그인이 필요해요")
        }
        val status = links(host, port)
        try {
            val hello = statusOf(status, host, port)
            if (hello.protocol != PROTOCOL_767) {
                throw ProtocolException("이 서버는 1.21.1(프로토콜 767)만 받아요")
            }
        } finally {
            status.close()
        }
        val login = links(host, port)
        return try {
            open(login, host, port, profile)
        } catch (failure: Throwable) {
            login.close()
            throw failure
        }
    }

    fun sendChat(text: String): ChatResult {
        val play = channel ?: throw ProtocolException("아직 플레이가 아니에요")
        return play.sendChat(text)
    }

    private fun statusOf(link: Link, host: String, port: Int): StatusHello {
        val wire = Wire(link, compression)
        wire.writeFramed(handshake(host, port, 1))
        wire.writeFramed(statusRequest())
        return parseStatus(wire.readPacket())
    }

    private fun open(link: Link, host: String, port: Int, profile: Profile): PlayChannel {
        val wire = Wire(link, compression)
        wire.writeFramed(handshake(host, port, 2))
        wire.writeFramed(loginStart(profile.name, uuidBytes(profile.id)))
        var phase = Phase.LOGIN
        var steps = 0
        while (phase != Phase.PLAY) {
            if (steps++ > 4096) {
                throw ProtocolException("로그인 패킷이 너무 많아요")
            }
            val payload = wire.readPacket()
            when (val packet = classify(phase, payload)) {
                is PlayPacket.Disconnect -> throw ProtocolException(packet.reason)
                is PlayPacket.Encrypt -> encrypt(wire, packet.request, profile)
                is PlayPacket.Compression -> wire.threshold = packet.threshold
                is PlayPacket.Plugin -> wire.writeFramed(pluginResponse(packet.messageId))
                is PlayPacket.Cookie ->
                    wire.writeFramed(
                        if (packet.configuration) {
                            configCookieResponse(packet.key)
                        } else {
                            loginCookieResponse(packet.key)
                        },
                    )
                PlayPacket.LoginSuccess -> {
                    wire.writeFramed(loginAcknowledged())
                    wire.writeFramed(clientInformation())
                    phase = Phase.CONFIG
                }
                PlayPacket.FinishConfiguration -> {
                    wire.writeFramed(finishConfigurationAck())
                    phase = Phase.PLAY
                }
                is PlayPacket.KeepAlive -> wire.writeFramed(keepAliveReply(packet.id, packet.replyId))
                PlayPacket.KnownPacks -> wire.writeFramed(knownPacksResponse())
                is PlayPacket.ResourcePack -> wire.writeFramed(resourcePackResponse(packet.id))
                else -> Unit
            }
        }
        val play = PlayChannel(wire, now)
        channel = play
        return play
    }

    private fun encrypt(wire: Wire, request: EncryptionRequest, profile: Profile) {
        if (request.shouldAuthenticate && profile.accessToken.isBlank()) {
            throw ProtocolException("Microsoft 로그인이 필요해요")
        }
        val secret = random(16)
        if (secret.size != 16) {
            throw ProtocolException("공유 비밀은 16바이트예요")
        }
        if (request.shouldAuthenticate) {
            val hash = serverIdHash(request.serverId, secret, request.publicKey)
            val body = sessionJoinBody(profile.accessToken, profile.id, hash)
            join.join(SESSION_JOIN_URL, body)
        }
        val encryptedSecret = rsaEncrypt(request.publicKey, secret, random)
        val encryptedToken = rsaEncrypt(request.publicKey, request.verifyToken, random)
        wire.writeFramed(encryptionResponse(encryptedSecret, encryptedToken))
        wire.enableCrypto(secret)
    }
}

class PlayChannel(private val wire: Wire, private val now: () -> Long) {
    val lines = ArrayList<String>()
    var disconnectReason: String? = null
        private set
    private var closed = false

    fun sendChat(text: String): ChatResult {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            return ChatResult.EMPTY
        }
        if (trimmed.length > 256) {
            return ChatResult.TOO_LONG
        }
        if (disconnectReason != null) {
            throw ProtocolException("연결이 끊겼어요")
        }
        if (trimmed.startsWith("/")) {
            wire.writeFramed(chatCommand(trimmed.substring(1)))
        } else {
            wire.writeFramed(chatMessage(trimmed, now()))
        }
        return ChatResult.SENT
    }

    fun poll() {
        if (disconnectReason != null) {
            return
        }
        when (val packet = classify(Phase.PLAY, wire.readPacket())) {
            is PlayPacket.Chat -> lines.add(packet.text)
            is PlayPacket.KeepAlive -> wire.writeFramed(keepAliveReply(packet.id, packet.replyId))
            is PlayPacket.Teleport -> wire.writeFramed(confirmTeleport(packet.id))
            is PlayPacket.Disconnect -> {
                disconnectReason = packet.reason
                close()
            }
            else -> Unit
        }
    }

    fun close() {
        if (closed) {
            return
        }
        closed = true
        wire.close()
    }
}

class Wire(private val link: Link, private val compression: Compression) {
    var threshold: Int = -1
    private var encryptor: Cfb8? = null
    private var decryptor: Cfb8? = null

    fun enableCrypto(secret: ByteArray) {
        encryptor = Cfb8(secret, secret.copyOf())
        decryptor = Cfb8(secret, secret.copyOf())
    }

    fun writeFramed(packet: ByteArray) {
        val payload = unframe(packet)
        val body =
            if (threshold < 0) {
                Buf.frame(payload)
            } else {
                val inner =
                    if (payload.size >= threshold) {
                        val zipped = compression.compress(payload)
                        Buf.varInt(payload.size) + zipped
                    } else {
                        Buf.varInt(0) + payload
                    }
                Buf.frame(inner)
            }
        link.write(encryptor?.encrypt(body) ?: body)
    }

    fun readPacket(): ByteArray {
        val length = readVarInt()
        if (length < 0 || length > MAX_PACKET) {
            throw ProtocolException("패킷이 너무 커요")
        }
        val body = readRaw(length)
        if (threshold < 0) {
            return body
        }
        val inner = Buf(body)
        val dataLength = inner.readVarInt()
        val rest = inner.read(inner.remaining())
        if (dataLength == 0) {
            return rest
        }
        if (dataLength < 0 || dataLength > MAX_PACKET) {
            throw ProtocolException("패킷이 너무 커요")
        }
        return compression.decompress(rest, dataLength)
    }

    fun close() {
        link.close()
    }

    private fun readVarInt(): Int {
        var value = 0
        var position = 0
        while (true) {
            val current = readRaw(1)[0].toInt() and 0xff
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

    private fun readRaw(count: Int): ByteArray {
        val raw = link.readExact(count)
        return decryptor?.decrypt(raw) ?: raw
    }
}

internal fun unframe(packet: ByteArray): ByteArray {
    val buf = Buf(packet)
    val length = buf.readVarInt()
    if (length != buf.remaining()) {
        throw ProtocolException("프레임 길이가 달라요")
    }
    return buf.read(length)
}

internal fun sessionJoinBody(accessToken: String, uuid: String, serverId: String): String {
    if (accessToken.isBlank()) {
        throw ProtocolException("Microsoft 로그인이 필요해요")
    }
    val selected = uuid.replace("-", "").lowercase()
    if (selected.length != 32) {
        throw ProtocolException("프로필 UUID가 아니에요")
    }
    return buildString {
        append("{\"accessToken\":")
        append(jsonString(accessToken))
        append(",\"selectedProfile\":")
        append(jsonString(selected))
        append(",\"serverId\":")
        append(jsonString(serverId))
        append('}')
    }
}

internal fun jsonString(value: String): String =
    buildString {
        append('"')
        for (symbol in value) {
            when (symbol) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                else -> append(symbol)
            }
        }
        append('"')
    }

internal fun uuidBytes(text: String): ByteArray {
    val hex = text.replace("-", "")
    if (hex.length != 32 || hex.any { it.digitToIntOrNull(16) == null }) {
        throw ProtocolException("프로필 UUID가 아니에요")
    }
    return ByteArray(16) { index ->
        hex.substring(index * 2, index * 2 + 2).toInt(16).toByte()
    }
}
