package com.mineportal.nativeproto

import java.security.KeyPairGenerator
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Probes for protocol 767 behavior that the bundled suite does not lock down.
 * Each test asserts the behavior the iPhone client has to have. A failure is the repro.
 */
class BreakProbeTest {
    @Test
    fun configurationKeepAliveIsAnsweredWithThePlayPacket() {
        val frames = CopyOnWriteArrayList<ByteArray>()
        val rig = Rig(frames)
        val serverError = AtomicReference<Throwable>()
        Thread {
            try {
                val login = rig.playThroughSettings()
                login.server().write(frame(byteArrayOf(0x04) + longBytes(7)))
                rig.await { frames.any { isKeepAliveReply(it) } }
                login.server().write(frame(byteArrayOf(0x03)))
                rig.await { frames.any { packetId(it) == 3 && frameLength(it) == 1 && frames.indexOf(it) > 3 } }
            } catch (error: Throwable) {
                serverError.set(error)
            } finally {
                rig.stop()
            }
        }.apply { isDaemon = true }.start()
        val failure = rig.connect()
        val keepalive = frames.firstOrNull { isKeepAliveReply(it) }
        assertEquals(
            "09 04 00 00 00 00 00 00 00 07",
            hex(keepalive),
            "ids=${frames.map { packetId(it) }} failure=${failure?.message} server=${serverError.get()?.message}",
        )
    }

    @Test
    fun knownPacksIsNeverAnsweredSoAVanillaServerCannotFinishConfiguration() {
        val frames = CopyOnWriteArrayList<ByteArray>()
        val rig = Rig(frames)
        val serverError = AtomicReference<Throwable>()
        val sawReply = AtomicReference("none")
        val serverDone = CountDownLatch(1)
        Thread {
            try {
                val login = rig.playThroughSettings()
                login.server().write(frame(byteArrayOf(0x0e, 0x00)))
                try {
                    val reply = Wire(login.server(), RawCompression).readPacket()
                    sawReply.set("0x${Buf(reply).readVarInt().toString(16)}")
                } catch (timeout: ProtocolException) {
                    sawReply.set("no-packet")
                }
            } catch (error: Throwable) {
                serverError.set(error)
            } finally {
                rig.stop()
                serverDone.countDown()
            }
        }.apply { isDaemon = true }.start()
        val failure = AtomicReference<Throwable>()
        val clientDone = CountDownLatch(1)
        Thread {
            try {
                failure.set(rig.connect())
            } finally {
                clientDone.countDown()
            }
        }.apply { isDaemon = true }.start()
        check(serverDone.await(8, TimeUnit.SECONDS)) { "server did not finish" }
        check(clientDone.await(8, TimeUnit.SECONDS)) { "connect did not finish" }
        val ids = frames.map { packetId(it) }
        assertEquals(
            "0x7",
            sawReply.get(),
            "ids=$ids connect=${failure.get()?.message ?: "returned"} server=${serverError.get()?.message}",
        )
    }

    @Test
    fun signOutDuringConfigurationLeavesTheSocketConnected() {
        val rig = Rig()
        val configured = CountDownLatch(1)
        val release = CountDownLatch(1)
        val serverError = AtomicReference<Throwable>()
        Thread {
            try {
                val login = rig.playThroughSettings()
                configured.countDown()
                if (!release.await(8, TimeUnit.SECONDS)) {
                    throw ProtocolException("release timed out")
                }
                login.server().write(frame(byteArrayOf(0x03)))
            } catch (error: Throwable) {
                serverError.set(error)
                configured.countDown()
            }
        }.apply { isDaemon = true }.start()
        val play = rig.device()
        play.signIn(PROFILE)
        play.enterTrial()
        val connectError = AtomicReference<Throwable>()
        val connected = CountDownLatch(1)
        Thread {
            try {
                play.connect("plaza")
            } catch (error: Throwable) {
                connectError.set(error)
            } finally {
                connected.countDown()
            }
        }.apply { isDaemon = true }.start()
        check(configured.await(8, TimeUnit.SECONDS)) { "never reached configuration ${serverError.get()}" }
        play.applyBackend("""{"type":"clear-account"}""")
        release.countDown()
        check(connected.await(8, TimeUnit.SECONDS)) { "connect did not return ${serverError.get()}" }
        val server = play.servers().first { it.id == "plaza" }
        val chat =
            try {
                play.sendChat("plaza", "hello-after-sign-out").toString()
            } catch (error: Exception) {
                error.message ?: error.javaClass.simpleName
            }
        val login = rig.pipes[1]
        val actual =
            "signedIn=${play.signedIn} connected=${server.connected} status=${server.status} socketClosed=${login.clientClosed} chat=$chat connectError=${connectError.get()?.message} server=${serverError.get()?.message}"
        val required =
            "signedIn=false connected=false status=idle socketClosed=true chat=아직 플레이가 아니에요 connectError=null server=null"
        rig.stop()
        assertEquals(required, actual)
    }

    @Test
    fun signOutAfterASecondConnectLeavesTheFirstSocketOpen() {
        val rig = Rig()
        val serverError = AtomicReference<Throwable>()
        val bothUp = CountDownLatch(1)
        Thread {
            try {
                repeat(2) { rig.finishPlay() }
            } catch (error: Throwable) {
                serverError.set(error)
            } finally {
                bothUp.countDown()
            }
        }.apply { isDaemon = true }.start()
        val play = rig.device()
        play.signIn(PROFILE)
        play.connect("plaza")
        play.connect("survival")
        check(bothUp.await(8, TimeUnit.SECONDS)) { "server did not finish ${serverError.get()}" }
        play.signOut()
        val actual = buildString {
            append("pipes=${rig.pipes.size}")
            rig.pipes.forEachIndexed { index, pipe -> append(" [$index closed=${pipe.clientClosed}]") }
            append(" signedIn=${play.signedIn}")
            append(" server=${serverError.get()?.message}")
        }
        val required =
            "pipes=4 [0 closed=true] [1 closed=true] [2 closed=true] [3 closed=true] signedIn=false server=null"
        rig.stop()
        assertEquals(required, actual)
    }

    @Test
    fun deletingTheConnectedServerClosesItsSocketAndDeletingAnotherDoesNot() {
        val rig = Rig()
        val serverError = AtomicReference<Throwable>()
        val up = CountDownLatch(1)
        Thread {
            try {
                rig.finishPlay()
            } catch (error: Throwable) {
                serverError.set(error)
            } finally {
                up.countDown()
            }
        }.apply { isDaemon = true }.start()
        val play = rig.device()
        play.signIn(PROFILE)
        play.enterMulti()
        assertNull(play.addServer("friend.example:25565"))
        assertNull(play.addServer("other.example:25565"))
        val friend = play.servers().first { it.host == "friend.example" }.id
        val other = play.servers().first { it.host == "other.example" }.id
        play.connect(friend)
        check(up.await(8, TimeUnit.SECONDS)) { "server did not finish ${serverError.get()}" }
        assertNull(play.remove(other))
        val game = rig.pipes[1]
        assertFalse(game.clientClosed)
        assertNull(play.remove(friend))
        assertTrue(game.clientClosed)
        val chat =
            try {
                play.sendChat(friend, "after-delete").toString()
            } catch (error: Exception) {
                error.message ?: error.javaClass.simpleName
            }
        rig.stop()
        assertEquals("아직 플레이가 아니에요", chat)
    }

    @Test
    fun chatSentWhileConfigurationIsOpenDoesNotWriteAPlayPacket() {
        val frames = CopyOnWriteArrayList<ByteArray>()
        val rig = Rig(frames)
        val configured = CountDownLatch(1)
        val release = CountDownLatch(1)
        Thread {
            try {
                val login = rig.playThroughSettings()
                configured.countDown()
                release.await(8, TimeUnit.SECONDS)
                login.server().write(frame(byteArrayOf(0x03)))
            } catch (_: Throwable) {
                configured.countDown()
            } finally {
                rig.stop()
            }
        }.apply { isDaemon = true }.start()
        val play = rig.device()
        play.signIn(PROFILE)
        Thread {
            try {
                play.connect("plaza")
            } catch (_: Throwable) {
            }
        }.apply { isDaemon = true }.start()
        check(configured.await(8, TimeUnit.SECONDS))
        val before = frames.size
        val chat =
            try {
                play.sendChat("plaza", "hello").toString()
            } catch (error: Exception) {
                error.message
            }
        val command =
            try {
                play.sendChat("plaza", "/say hi").toString()
            } catch (error: Exception) {
                error.message
            }
        val added = frames.drop(before).map { packetId(it) }
        release.countDown()
        val actual = "chat=$chat command=$command added=$added"
        val required = "chat=아직 플레이가 아니에요 command=아직 플레이가 아니에요 added=[]"
        assertEquals(required, actual)
    }

    @Test
    fun compressionThresholdFramesMatchAnIndependentCodec() {
        val payloadSmall = byteArrayOf(0x6c, 0x08, 0x00, 0x02, 104, 105, 0)
        val payloadLarge = ByteArray(400) { index -> (index % 251).toByte() }.also { it[0] = 0x6c }
        val smallActual = writeFrame(payloadSmall, 256)
        val smallRequired = specFrame(payloadSmall, 256)
        val largeActual = writeFrame(payloadLarge, 256)
        val largeRequired = specFrame(payloadLarge, 256)
        val boundary = ByteArray(256) { 1 }
        val boundaryActual = writeFrame(boundary, 256)
        val boundaryRequired = specFrame(boundary, 256)
        val under = ByteArray(255) { 1 }
        val underActual = writeFrame(under, 256)
        val underRequired = specFrame(under, 256)
        val readBack = specRead(largeActual, 256)
        val clientRead = clientRead(largeRequired, 256)
        val actual =
            "small=${smallActual.contentEquals(smallRequired)} large=${largeActual.contentEquals(largeRequired)} " +
                "boundary=${boundaryActual.contentEquals(boundaryRequired)} under=${underActual.contentEquals(underRequired)} " +
                "specRead=${readBack.contentEquals(payloadLarge)} clientRead=${clientRead.contentEquals(payloadLarge)} " +
                "boundaryDataLen=${dataLength(boundaryActual)} underDataLen=${dataLength(underActual)}"
        val required =
            "small=true large=true boundary=true under=true specRead=true clientRead=true boundaryDataLen=256 underDataLen=0"
        assertEquals(required, actual)
    }

    @Test
    fun compressedLoginAndChatRoundTripWithAnIndependentServer() {
        val frames = CopyOnWriteArrayList<ByteArray>()
        val rig = Rig(frames)
        val serverError = AtomicReference<Throwable>()
        val ready = CountDownLatch(1)
        Thread {
            try {
                val login = rig.openLogin()
                login.server().write(frame(byteArrayOf(0x03) + Buf.varInt(256)))
                login.server().write(specFrame(byteArrayOf(0x02), 256))
                login.server().write(specFrame(byteArrayOf(0x03), 256))
                login.server().write(specFrame(systemChat("hi"), 256))
                login.server().write(specFrame(systemChat("a".repeat(400)), 256))
                ready.countDown()
            } catch (error: Throwable) {
                serverError.set(error)
                ready.countDown()
            }
        }.apply { isDaemon = true }.start()
        var failure: Throwable? = null
        val play =
            try {
                rig.session().connect("play.example", 25565, PROFILE)
            } catch (error: Throwable) {
                failure = error
                null
            }
        check(ready.await(8, TimeUnit.SECONDS)) { "server did not write ${serverError.get()}" }
        var small = ""
        var large = ""
        var pollError: String? = null
        if (play != null) {
            try {
                play.poll()
                small = play.lines.lastOrNull().orEmpty()
                play.poll()
                large = play.lines.lastOrNull().orEmpty()
            } catch (error: Throwable) {
                pollError = error.message
            }
        }
        val sent = "b".repeat(240)
        var sentId = "none"
        var sentText = ""
        var sendError: String? = null
        if (play != null) {
            val before = frames.size
            try {
                play.sendChat(sent)
                val frame = frames.drop(before).lastOrNull()
                if (frame != null) {
                    val payload = specRead(frame, 256)
                    val buf = Buf(payload)
                    sentId = "0x${buf.readVarInt().toString(16)}"
                    sentText = buf.readString(256)
                }
            } catch (error: Throwable) {
                sendError = error.message
            }
        }
        val actual =
            "failure=${failure?.message} server=${serverError.get()?.message} poll=$pollError small=$small large=$large sentId=$sentId sentTextOk=${sentText == sent} sendError=$sendError"
        val required =
            "failure=null server=null poll=null small=hi large=${"a".repeat(400)} sentId=0x6 sentTextOk=true sendError=null"
        rig.stop()
        assertEquals(required, actual)
    }

    @Test
    fun blankTokenApiHostAndConnectMessageDoNotTouchTheNetwork() {
        var dials = 0
        var joins = 0
        val session =
            NativeSession(
                links = { _, _ ->
                    dials++
                    error("dialed")
                },
                join = { _, _ ->
                    joins++
                    error("joined")
                },
                compression = RawCompression,
                random = { error("random") },
            )
        val blank = runCatching { session.connect("play.example", 25565, Profile("Steve", UUID_TEXT, " ")) }
        val empty = runCatching { session.connect("play.example", 25565, Profile("Steve", UUID_TEXT, "")) }
        val api = runCatching { session.connect("mineportal.kr", 25565, PROFILE) }
        val apiCase = runCatching { session.connect("MinePortal.KR", 25565, PROFILE) }
        val play = DevicePlay(session, sync = { error("sync") })
        play.signIn(PROFILE)
        play.applyBackend("""{"type":"connect","host":"play.example","port":25565}""")
        play.applyBackend(
            """{"type":"connect","host":"mineportal.kr","port":25565,"accessToken":"super-secret-token"}""",
        )
        val actual =
            "blank=${blank.exceptionOrNull()?.message} empty=${empty.exceptionOrNull()?.message} api=${api.exceptionOrNull()?.message} apiCase=${apiCase.exceptionOrNull()?.message} dials=$dials joins=$joins signedIn=${play.signedIn} dialCount=${play.dialCount}"
        val required =
            "blank=Microsoft 로그인이 필요해요 empty=Microsoft 로그인이 필요해요 api=게임 접속은 이 기기에서 바로 열어야 해요 apiCase=게임 접속은 이 기기에서 바로 열어야 해요 dials=0 joins=0 signedIn=true dialCount=0"
        assertEquals(required, actual)
    }

    @Test
    fun onlineJoinGoesToMojangAndTheTokenStaysOffTheSocket() {
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
        val joined = AtomicReference<Pair<String, String>?>()
        val rig = Rig(join = { url, body -> joined.set(url to body) }, timeoutMs = 15_000)
        val serverError = AtomicReference<Throwable>()
        val captured = CountDownLatch(1)
        val connectDone = CountDownLatch(1)
        Thread {
            try {
                val login = rig.openLogin()
                val request =
                    frame(
                        byteArrayOf(0x01) +
                            Buf.string("") +
                            Buf.varInt(keys.public.encoded.size) +
                            keys.public.encoded +
                            Buf.varInt(4) +
                            byteArrayOf(9, 8, 7, 6) +
                            byteArrayOf(1),
                    )
                login.server().write(request)
                Wire(login.server(), RawCompression).readPacket()
                captured.countDown()
            } catch (error: Throwable) {
                serverError.set(error)
                captured.countDown()
            } finally {
                rig.stop()
            }
        }.apply { isDaemon = true }.start()
        val failure = AtomicReference<Throwable>()
        Thread {
            try {
                rig.session().connect("play.example", 25565, PROFILE)
            } catch (error: Throwable) {
                failure.set(error)
            } finally {
                connectDone.countDown()
            }
        }.apply { isDaemon = true }.start()
        check(captured.await(20, TimeUnit.SECONDS)) { "encryption response was not captured ${serverError.get()}" }
        check(connectDone.await(20, TimeUnit.SECONDS)) { "connect did not finish" }
        val pair = joined.get()
        val host = pair?.first?.let { java.net.URI(it).host }
        val token = "super-secret-token"
        val socketHasToken =
            rig.pipes.flatMap { it.clientFrames }.any { frame ->
                String(frame, Charsets.ISO_8859_1).contains(token)
            }
        val actual =
            "host=$host tokenInBody=${pair?.second?.contains(token)} tokenInSocket=$socketHasToken server=${serverError.get()?.message} connect=${failure.get()?.message}"
        val required = "host=sessionserver.mojang.com tokenInBody=true tokenInSocket=false server=null connect=연결이 끊겼어요"
        assertEquals(required, actual)
    }
}

private const val UUID_TEXT = "11111111-2222-3333-4444-555555555555"

private val PROFILE = Profile("Steve", UUID_TEXT, "super-secret-token")

private class Rig(
    private val frames: CopyOnWriteArrayList<ByteArray>? = null,
    private val join: (String, String) -> Unit = { _, _ -> },
    private val timeoutMs: Long = 2_000,
) {
    val pipes = CopyOnWriteArrayList<PipeLink>()
    private val cursor = AtomicInteger()

    fun session(): NativeSession =
        NativeSession(
            links = { _, _ ->
                val pipe = PipeLink(timeoutMs)
                if (frames != null) {
                    pipe.clientFrames = frames
                }
                pipes.add(pipe)
                pipe.client()
            },
            join = join,
            compression = CorrectZlib,
            random = { size -> ByteArray(size) { 0x11 } },
        )

    fun device(): DevicePlay = DevicePlay(session(), sync = { error("sync") })

    fun connect(): Throwable? {
        return try {
            session().connect("play.example", 25565, PROFILE)
            null
        } catch (error: Throwable) {
            error
        }
    }

    fun openLogin(): PipeLink {
        val status = awaitPipe(cursor.getAndIncrement())
        repeat(2) { Wire(status.server(), RawCompression).readPacket() }
        status.server().write(statusPacket(767))
        val login = awaitPipe(cursor.getAndIncrement())
        repeat(2) { Wire(login.server(), RawCompression).readPacket() }
        return login
    }

    fun playThroughSettings(): PipeLink {
        val login = openLogin()
        login.server().write(frame(byteArrayOf(0x02)))
        repeat(2) { Wire(login.server(), RawCompression).readPacket() }
        return login
    }

    fun finishPlay() {
        val login = playThroughSettings()
        login.server().write(frame(byteArrayOf(0x03)))
        Wire(login.server(), RawCompression).readPacket()
    }

    fun stop() {
        pipes.forEach { it.stop = true }
    }

    fun await(ready: () -> Boolean) {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (!ready() && System.nanoTime() < deadline) {
            Thread.sleep(10)
        }
        if (!ready()) {
            throw ProtocolException("기다리다 시간 초과")
        }
    }

    private fun awaitPipe(index: Int): PipeLink {
        val deadline = System.nanoTime() + 8_000_000_000L
        while (System.nanoTime() < deadline) {
            pipes.getOrNull(index)?.let { return it }
            Thread.sleep(10)
        }
        throw ProtocolException("연결이 없어요")
    }
}

private class PipeLink(private val timeoutMs: Long) {
    private val toServer = LinkedBlockingQueue<Byte>()
    private val toClient = LinkedBlockingQueue<Byte>()
    var clientFrames: MutableList<ByteArray> = CopyOnWriteArrayList()
    @Volatile var clientClosed: Boolean = false
    @Volatile var stop: Boolean = false

    fun client(): Link = End(toClient, toServer, fromClient = true)

    fun server(): Link = End(toServer, toClient, fromClient = false)

    private inner class End(
        private val incoming: LinkedBlockingQueue<Byte>,
        private val outgoing: LinkedBlockingQueue<Byte>,
        private val fromClient: Boolean,
    ) : Link {
        override fun write(bytes: ByteArray) {
            if (fromClient) {
                clientFrames.add(bytes.copyOf())
            }
            bytes.forEach { outgoing.put(it) }
        }

        override fun readExact(count: Int): ByteArray {
            val out = ByteArray(count)
            for (index in 0 until count) {
                val deadline = System.nanoTime() + timeoutMs * 1_000_000L
                var value: Byte? = null
                while (value == null) {
                    if (stop) {
                        throw ProtocolException("연결이 끊겼어요")
                    }
                    value = incoming.poll(50, TimeUnit.MILLISECONDS)
                    if (value == null && System.nanoTime() > deadline) {
                        throw ProtocolException("시간 초과")
                    }
                }
                out[index] = value
            }
            return out
        }

        override fun close() {
            if (fromClient) {
                clientClosed = true
                stop = true
            }
        }
    }
}

private object RawCompression : Compression {
    override fun compress(raw: ByteArray): ByteArray = raw

    override fun decompress(data: ByteArray, size: Int): ByteArray {
        if (data.size != size) {
            throw ProtocolException("압축이 맞지 않아요")
        }
        return data
    }
}

private object CorrectZlib : Compression {
    override fun compress(raw: ByteArray): ByteArray {
        val deflater = java.util.zip.Deflater()
        return try {
            deflater.setInput(raw)
            deflater.finish()
            val out = ByteArray(raw.size + raw.size / 8 + 64)
            var offset = 0
            while (!deflater.finished()) {
                val wrote = deflater.deflate(out, offset, out.size - offset)
                if (wrote == 0) {
                    break
                }
                offset += wrote
            }
            out.copyOf(offset)
        } finally {
            deflater.end()
        }
    }

    override fun decompress(data: ByteArray, size: Int): ByteArray {
        val inflater = java.util.zip.Inflater()
        return try {
            inflater.setInput(data)
            val out = ByteArray(size)
            val got = inflater.inflate(out)
            if (got != size || !inflater.finished()) {
                throw ProtocolException("압축이 맞지 않아요")
            }
            out
        } finally {
            inflater.end()
        }
    }
}

private fun writeFrame(payload: ByteArray, threshold: Int): ByteArray {
    val link = CaptureLink()
    val wire = Wire(link, CorrectZlib)
    wire.threshold = threshold
    wire.writeFramed(frame(payload))
    return link.frame
}

private fun clientRead(frame: ByteArray, threshold: Int): ByteArray {
    val wire = Wire(ProbeBuffer(frame), CorrectZlib)
    wire.threshold = threshold
    return wire.readPacket()
}

private class CaptureLink : Link {
    lateinit var frame: ByteArray

    override fun write(bytes: ByteArray) {
        frame = bytes.copyOf()
    }

    override fun readExact(count: Int): ByteArray = throw ProtocolException("읽을 패킷이 없어요")

    override fun close() = Unit
}

private class ProbeBuffer(data: ByteArray) : Link {
    private val bytes = data
    private var cursor = 0

    override fun write(bytes: ByteArray) = Unit

    override fun readExact(count: Int): ByteArray {
        if (cursor + count > bytes.size) {
            throw ProtocolException("잘린 패킷")
        }
        return bytes.copyOfRange(cursor, cursor + count).also { cursor += count }
    }

    override fun close() = Unit
}

private fun specFrame(payload: ByteArray, threshold: Int): ByteArray {
    if (threshold < 0) {
        return frame(payload)
    }
    val inner =
        if (payload.size < threshold) {
            Buf.varInt(0) + payload
        } else {
            Buf.varInt(payload.size) + CorrectZlib.compress(payload)
        }
    return frame(inner)
}

private fun specRead(packet: ByteArray, threshold: Int): ByteArray {
    val outer = Buf(packet)
    val length = outer.readVarInt()
    val body = outer.read(length)
    if (threshold < 0) {
        return body
    }
    val inner = Buf(body)
    val dataLength = inner.readVarInt()
    val rest = inner.read(inner.remaining())
    if (dataLength == 0) {
        return rest
    }
    return CorrectZlib.decompress(rest, dataLength)
}

private fun dataLength(packet: ByteArray): Int {
    val outer = Buf(packet)
    outer.readVarInt()
    val body = outer.read(outer.remaining())
    return Buf(body).readVarInt()
}

private fun systemChat(text: String): ByteArray {
    val raw = text.encodeToByteArray()
    val nbt = byteArrayOf(0x08, (raw.size ushr 8).toByte(), raw.size.toByte()) + raw
    return byteArrayOf(0x6c) + nbt + byteArrayOf(0)
}

private fun statusPacket(protocol: Int): ByteArray {
    val json = """{"version":{"protocol":$protocol}}"""
    return frame(byteArrayOf(0) + Buf.string(json))
}

private fun frame(payload: ByteArray): ByteArray = Buf.frame(payload)

private fun packetId(packet: ByteArray): Int {
    val buf = Buf(packet)
    buf.readVarInt()
    return buf.readVarInt()
}

private fun frameLength(packet: ByteArray): Int = Buf(packet).readVarInt()

private fun isKeepAliveReply(packet: ByteArray): Boolean {
    val buf = Buf(packet)
    val length = buf.readVarInt()
    if (length != 9) {
        return false
    }
    val id = buf.readVarInt()
    return id == 0x04 || id == 0x18
}

private fun hex(bytes: ByteArray?): String =
    bytes?.joinToString(" ") { "%02x".format(it.toInt() and 0xff) } ?: "missing"

private fun longBytes(value: Long): ByteArray {
    val out = ByteArray(8)
    for (index in 7 downTo 0) {
        out[index] = (value ushr ((7 - index) * 8)).toByte()
    }
    return out
}
