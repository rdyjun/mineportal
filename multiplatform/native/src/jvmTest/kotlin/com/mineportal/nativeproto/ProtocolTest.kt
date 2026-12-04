package com.mineportal.nativeproto

import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CodecDirectionTest {
    @Test
    fun acceptsProtocol767StatusAndRejectsATruncatedOrWrongPacket() {
        val json = """{"version":{"protocol":767}}"""
        val fixture = byteArrayOf(0x00, json.length.toByte()) + json.encodeToByteArray()
        assertEquals(767, parseStatus(fixture).protocol)
        assertThrows(Exception::class.java) { parseStatus(byteArrayOf(0x01, json.length.toByte()) + json.encodeToByteArray()) }
        assertThrows(Exception::class.java) { protocolField("""{"protocol":"767"}""") }
        assertThrows(Exception::class.java) { Buf(byteArrayOf(0x80.toByte())).readVarInt() }
        assertThrows(Exception::class.java) { Buf(ByteArray(5) { 0x80.toByte() }).readVarInt() }
        assertEquals(767, Buf(byteArrayOf(0xff.toByte(), 0x05)).readVarInt())
    }

    @Test
    fun chatCommandAndChatMessageUseDifferentPacketIds() {
        assertArrayEquals(
            byteArrayOf(8, 4, 6, 115, 97, 121, 32, 104, 105),
            chatCommand("say hi"),
        )
        val chat = unframe(chatMessage("hi", 5L))
        assertEquals(0x06, chat[0].toInt())
        assertNotEquals(0x04, chat[0].toInt())
        assertTrue(chat.any { it == 0.toByte() })
    }

    @Test
    fun systemChatReadsNbtAndRejectsACutOffTag() {
        val hello =
            byteArrayOf(0x6c) +
                byteArrayOf(0x0a, 0x08, 0x00, 0x04, 116, 101, 120, 116, 0x00, 0x05, 104, 101, 108, 108, 111, 0x00) +
                byteArrayOf(0)
        val parsed = classify(Phase.PLAY, hello)
        assertEquals("hello", (parsed as PlayPacket.Chat).text)
        val overlay = hello.copyOf()
        overlay[overlay.size - 1] = 1
        assertTrue(classify(Phase.PLAY, overlay) is PlayPacket.Ignored)
        assertThrows(Exception::class.java) { classify(Phase.PLAY, byteArrayOf(0x6c, 0x0a)) }
    }

    @Test
    fun translatableChatAndKickKeepTheLastArgumentAndACutOffListFails() {
        val chat =
            classify(
                Phase.PLAY,
                byteArrayOf(0x6c) + translateNbt("chat.type.text", listOf("Steve", "hello")) + byteArrayOf(0),
            )
        assertEquals("hello", (chat as PlayPacket.Chat).text)
        val kick =
            classify(
                Phase.PLAY,
                byteArrayOf(0x1d) + translateNbt("multiplayer.disconnect.kicked", listOf("bye")),
            )
        assertEquals("bye", (kick as PlayPacket.Disconnect).reason)
        val hidden =
            byteArrayOf(0x6c) + translateNbt("chat.type.text", listOf("Steve", "hello")) + byteArrayOf(1)
        assertTrue(classify(Phase.PLAY, hidden) is PlayPacket.Ignored)
        val cut =
            byteArrayOf(0x6c, 0x0a, 0x09, 0x00, 0x04) +
                "with".encodeToByteArray() +
                byteArrayOf(10, 0, 0, 0, 1)
        assertThrows(Exception::class.java) { classify(Phase.PLAY, cut) }
        assertThrows(Exception::class.java) { classify(Phase.CONFIG, byteArrayOf(0x09, 1, 2, 3)) }
    }

    @Test
    fun teleportAndKeepAliveEchoTheIdsTheyWereGiven() {
        val position = byteArrayOf(0x40) + ByteArray(33) + byteArrayOf(7)
        assertEquals(7, (classify(Phase.PLAY, position) as PlayPacket.Teleport).id)
        assertArrayEquals(byteArrayOf(2, 0, 7), confirmTeleport(7))
        val id = 0x0102030405060708L
        val keepAlive = byteArrayOf(0x26) + longBytes(id)
        assertEquals(id, (classify(Phase.PLAY, keepAlive) as PlayPacket.KeepAlive).id)
        assertEquals(0x18, unframe(keepAliveReply(id))[0].toInt())
    }
}

class CryptoDirectionTest {
    @Test
    fun sha1AesAndServerHashMatchTheJdk() {
        val digest = MessageDigest.getInstance("SHA-1")
        assertArrayEquals(digest.digest("abc".encodeToByteArray()), sha1("abc".encodeToByteArray()))
        val mixed = "Notch".encodeToByteArray() + ByteArray(16) { it.toByte() }
        assertEquals(BigInteger(digest.digest(mixed)).toString(16), minecraftHex(sha1(mixed)))
        val key = hex("000102030405060708090a0b0c0d0e0f")
        val plain = hex("00112233445566778899aabbccddeeff")
        assertArrayEquals(hex("69c4e0d86a7b0430d8cdb78070b4c55a"), Aes128(key).encryptBlock(plain))
        val iv = ByteArray(16) { (it + 3).toByte() }
        val message = "hello minecraft".encodeToByteArray()
        val java = Cipher.getInstance("AES/CFB8/NoPadding")
        java.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        assertArrayEquals(java.doFinal(message), Cfb8(key, iv.copyOf()).encrypt(message))
    }

    @Test
    fun rsaMatchesJdkDecryptAndACutOffKeyFails() {
        val base = BigInteger("123456789012345678901234567890")
        val exponent = BigInteger("65537")
        val modulus = BigInteger("1000000000000000000000000000039")
        assertEquals(
            base.modPow(exponent, modulus).toByteArray().let { strip(it) }.toList(),
            strip(modPow(base.toByteArray(), exponent.toByteArray(), modulus.toByteArray())).toList(),
        )
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(1024, SecureRandom()) }.generateKeyPair()
        val secret = ByteArray(16) { (it + 1).toByte() }
        val encrypted = rsaEncrypt(keys.public.encoded, secret) { ByteArray(it) { 0x11 } }
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.DECRYPT_MODE, keys.private)
        assertArrayEquals(secret, cipher.doFinal(encrypted))
        assertThrows(Exception::class.java) { rsaPublic(byteArrayOf(0x30, 0x03, 0x02, 0x01, 0x00)) }
    }
}

class RouteDirectionTest {
    @Test
    fun onlineLoginJoinsMojangAndThenChats() {
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(1024, SecureRandom()) }.generateKeyPair()
        val secret = ByteArray(16) { (it + 1).toByte() }
        val joined = AtomicReference<Pair<String, String>?>(null)
        val pipes = mutableListOf<Pipe>()
        val failure = AtomicReference<Throwable>()
        val finished = CountDownLatch(1)
        Thread {
            try {
                script(pipes, keys, secret, authenticate = true)
            } catch (error: Throwable) {
                failure.set(error)
            } finally {
                finished.countDown()
            }
        }.apply { isDaemon = true }.start()
        val session =
            NativeSession(
                links = { _, port ->
                    assertEquals(25565, port)
                    val pipe = Pipe()
                    synchronized(pipes) { pipes.add(pipe) }
                    pipe.client()
                },
                join = { url, body -> joined.set(url to body) },
                compression = JvmZlib(),
                random = { size -> if (size == 16) secret else ByteArray(size) { 0x11 } },
                now = { 99L },
            )
        val play =
            session.connect(
                "play.example",
                25565,
                Profile("Steve", "11111111-2222-3333-4444-555555555555", "super-secret-token"),
            )
        play.poll()
        play.poll()
        play.poll()
        assertTrue(finished.await(8, TimeUnit.SECONDS), failure.get()?.stackTraceToString())
        assertNull(failure.get(), failure.get()?.stackTraceToString())
        val (url, body) = joined.get()!!
        assertEquals("sessionserver.mojang.com", java.net.URI(url).host)
        assertNotEquals("mineportal.kr", java.net.URI(url).host)
        val hash =
            BigInteger(
                    MessageDigest.getInstance("SHA-1").digest(secret + keys.public.encoded),
                )
                .toString(16)
        assertTrue(body.contains(hash), body)
        assertTrue(body.contains("super-secret-token"))
        assertTrue(body.contains("11111111222233334444555555555555"))
        assertEquals(listOf("hello"), play.lines)
        assertEquals(ChatResult.SENT, play.sendChat("/say hi"))
    }

    @Test
    fun wrongProtocolEmptyTokenAndBackendHostNeverJoinOrDial() {
        assertNotEquals("mineportal.kr", java.net.URI(SESSION_JOIN_URL).host)
        assertThrows(Exception::class.java) { sessionJoinBody("", "11111111222233334444555555555555", "0") }
        val joined = AtomicReference(false)
        val pipes = mutableListOf<Pipe>()
        val failure = AtomicReference<Throwable>()
        Thread {
            try {
                val pipe = awaitPipe(pipes, 0)
                val wire = Wire(pipe.server(), JvmZlib())
                wire.readPacket()
                wire.readPacket()
                wire.writeFramed(statusPacket(760))
            } catch (error: Throwable) {
                failure.set(error)
            }
        }.apply { isDaemon = true }.start()
        val session =
            NativeSession(
                links = { host, _ ->
                    assertNotEquals("mineportal.kr", host.lowercase())
                    val pipe = Pipe()
                    synchronized(pipes) { pipes.add(pipe) }
                    pipe.client()
                },
                join = { _, _ -> joined.set(true) },
                compression = JvmZlib(),
                random = { ByteArray(it) { 1 } },
            )
        assertThrows(Exception::class.java) {
            session.connect("play.example", 25565, Profile("Steve", "11111111-2222-3333-4444-555555555555", "token"))
        }
        assertEquals(1, pipes.size)
        assertFalse(joined.get())
        assertThrows(Exception::class.java) { session.sendChat("hi") }
        val blocked = AtomicReference(false)
        val refused =
            NativeSession(
                links = { _, _ ->
                    blocked.set(true)
                    error("dialed")
                },
                join = { _, _ -> joined.set(true) },
                compression = JvmZlib(),
                random = { ByteArray(it) { 1 } },
            )
        assertThrows(Exception::class.java) {
            refused.connect("MinePortal.kr", 25565, Profile("Steve", "11111111-2222-3333-4444-555555555555", "token"))
        }
        assertFalse(blocked.get())
        assertThrows(Exception::class.java) {
            refused.connect("play.example", 25565, Profile("Steve", "11111111-2222-3333-4444-555555555555", " "))
        }
        assertFalse(joined.get())
    }

    @Test
    fun compressedChatRoundTripsAndABrokenZlibPacketFails() {
        val text = byteArrayOf(0x6c, 0x08, 0x00, 0x02, 104, 105, 0)
        val zipped = JvmZlib().compress(text)
        val frame = Buf.frame(Buf.varInt(text.size) + zipped)
        val wire = Wire(BufferLink(frame), JvmZlib())
        wire.threshold = 0
        assertEquals("hi", (classify(Phase.PLAY, wire.readPacket()) as PlayPacket.Chat).text)
        val broken = Wire(BufferLink(Buf.frame(Buf.varInt(8) + byteArrayOf(1, 2, 3, 4))), JvmZlib())
        broken.threshold = 0
        assertThrows(Exception::class.java) { broken.readPacket() }
    }
}

class GapDirectionTest {
    @Test
    fun configurationResourcePackIsAnsweredBeforeTheCookie() {
        val responses = mutableListOf<Int>()
        val failure = AtomicReference<Throwable>()
        val pipes = mutableListOf<Pipe>()
        val done = CountDownLatch(1)
        val packId = ByteArray(16) { (it + 1).toByte() }
        Thread {
            try {
                val status = Wire(awaitPipe(pipes, 0).server(), JvmZlib())
                status.readPacket()
                status.readPacket()
                status.writeFramed(statusPacket(767))
                val loginLink = awaitPipe(pipes, 1)
                val login = Wire(loginLink.server(), JvmZlib())
                login.readPacket()
                login.readPacket()
                login.writeFramed(Buf.frame(byteArrayOf(2)))
                login.readPacket()
                login.readPacket()
                login.writeFramed(resourcePackPacket(packId))
                login.writeFramed(Buf.frame(byteArrayOf(0) + Buf.string("minecraft:cookie")))
                val first = login.readPacket()
                responses.add(first[0].toInt() and 0xff)
                assertArrayEquals(packId, first.copyOfRange(1, 17))
                assertEquals(0, Buf(first).let { it.readVarInt(); it.read(16); it.readVarInt() })
                val second = login.readPacket()
                responses.add(second[0].toInt() and 0xff)
                login.writeFramed(Buf.frame(byteArrayOf(3)))
                login.readPacket()
            } catch (error: Throwable) {
                failure.set(error)
            } finally {
                done.countDown()
            }
        }.apply { isDaemon = true }.start()
        NativeSession(
            links = { _, _ ->
                val pipe = Pipe()
                synchronized(pipes) { pipes.add(pipe) }
                pipe.client()
            },
            join = { _, _ -> error("joined") },
            compression = JvmZlib(),
            random = { error("random") },
        ).connect("play.example", 25565, Profile("Steve", "11111111-2222-3333-4444-555555555555", "token"))
        assertTrue(done.await(8, TimeUnit.SECONDS), failure.get()?.stackTraceToString())
        assertNull(failure.get(), failure.get()?.stackTraceToString())
        assertEquals(listOf(0x06, 0x01), responses)
    }

    @Test
    fun playDisconnectClosesTheSocketAndOrdinaryChatDoesNot() {
        val pipes = mutableListOf<Pipe>()
        val failure = AtomicReference<Throwable>()
        val ready = CountDownLatch(1)
        Thread {
            try {
                val status = Wire(awaitPipe(pipes, 0).server(), JvmZlib())
                status.readPacket()
                status.readPacket()
                status.writeFramed(statusPacket(767))
                val login = Wire(awaitPipe(pipes, 1).server(), JvmZlib())
                login.readPacket()
                login.readPacket()
                login.writeFramed(Buf.frame(byteArrayOf(2)))
                login.readPacket()
                login.readPacket()
                login.writeFramed(Buf.frame(byteArrayOf(3)))
                login.readPacket()
            } catch (error: Throwable) {
                failure.set(error)
            } finally {
                ready.countDown()
            }
        }.apply { isDaemon = true }.start()
        val session =
            NativeSession(
                links = { _, _ ->
                    val pipe = Pipe()
                    synchronized(pipes) { pipes.add(pipe) }
                    pipe.client()
                },
                join = { _, _ -> error("joined") },
                compression = JvmZlib(),
                random = { error("random") },
            )
        val device = DevicePlay(session, sync = { error("sync") })
        device.signIn(Profile("Steve", "11111111-2222-3333-4444-555555555555", "token"))
        device.enterMulti()
        assertNull(device.addServer("play.example:25565"))
        device.connect(device.servers().single().id)
        assertTrue(ready.await(8, TimeUnit.SECONDS), failure.get()?.stackTraceToString())
        assertNull(failure.get(), failure.get()?.stackTraceToString())
        val login = pipes[1]
        login.serverWrite(systemChat("hello"))
        device.poll()
        assertEquals(listOf("hello"), device.servers().single().chat)
        assertEquals("play", device.servers().single().status)
        assertEquals(0, login.closes)
        login.serverWrite(Buf.frame(byteArrayOf(0x1d) + byteArrayOf(8) + u16("bye")))
        device.poll()
        assertEquals("bye", device.servers().single().status)
        assertFalse(device.servers().single().connected)
        assertEquals(1, login.closes)
        device.signOut()
        assertEquals(1, login.closes)
    }

    @Test
    fun aCutOffPlayPacketClosesTheSocket() {
        val pipes = mutableListOf<Pipe>()
        val failure = AtomicReference<Throwable>()
        val ready = CountDownLatch(1)
        Thread {
            try {
                val status = Wire(awaitPipe(pipes, 0).server(), JvmZlib())
                status.readPacket()
                status.readPacket()
                status.writeFramed(statusPacket(767))
                val login = Wire(awaitPipe(pipes, 1).server(), JvmZlib())
                login.readPacket()
                login.readPacket()
                login.writeFramed(Buf.frame(byteArrayOf(2)))
                login.readPacket()
                login.readPacket()
                login.writeFramed(Buf.frame(byteArrayOf(3)))
                login.readPacket()
            } catch (error: Throwable) {
                failure.set(error)
            } finally {
                ready.countDown()
            }
        }.apply { isDaemon = true }.start()
        val session =
            NativeSession(
                links = { _, _ ->
                    val pipe = Pipe()
                    synchronized(pipes) { pipes.add(pipe) }
                    pipe.client()
                },
                join = { _, _ -> error("joined") },
                compression = JvmZlib(),
                random = { error("random") },
            )
        val device = DevicePlay(session, sync = { error("sync") })
        device.signIn(Profile("Steve", "11111111-2222-3333-4444-555555555555", "token"))
        device.enterMulti()
        assertNull(device.addServer("play.example:25565"))
        device.connect(device.servers().single().id)
        assertTrue(ready.await(8, TimeUnit.SECONDS), failure.get()?.stackTraceToString())
        assertNull(failure.get(), failure.get()?.stackTraceToString())
        val login = pipes[1]
        login.serverWrite(Buf.frame(byteArrayOf(0x1d)))
        device.poll()
        assertEquals("잘린 NBT", device.servers().single().status)
        assertFalse(device.servers().single().connected)
        assertEquals(1, login.closes)
        device.signOut()
        assertEquals(1, login.closes)
    }
}

class ImportSocketDirectionTest {
    @Test
    fun replaceImportClosesTheConnectedSocket() {
        val pipes = mutableListOf<Pipe>()
        val ready = CountDownLatch(1)
        val failure = AtomicReference<Throwable>()
        Thread {
            try {
                finishLogin(pipes)
            } catch (error: Throwable) {
                failure.set(error)
            } finally {
                ready.countDown()
            }
        }.apply { isDaemon = true }.start()
        val device = importingDevice(pipes, "other.example")
        device.signIn(Profile("Steve", "11111111-2222-3333-4444-555555555555", "token"))
        device.enterMulti()
        assertNull(device.addServer("play.example:25565"))
        device.connect(device.servers().single().id)
        assertTrue(ready.await(8, TimeUnit.SECONDS), failure.get()?.stackTraceToString())
        assertNull(failure.get(), failure.get()?.stackTraceToString())
        assertTrue(device.download("ABCD-EFGH-JKM1"))
        device.applyImport(replace = true)
        assertEquals("other.example", device.servers().single().host)
        assertEquals(1, pipes[1].closes)
        assertFalse(device.isConnected(device.servers().single().id))
    }

    @Test
    fun mergeImportLeavesTheConnectedSocketOpen() {
        val pipes = mutableListOf<Pipe>()
        val ready = CountDownLatch(1)
        val failure = AtomicReference<Throwable>()
        Thread {
            try {
                finishLogin(pipes)
            } catch (error: Throwable) {
                failure.set(error)
            } finally {
                ready.countDown()
            }
        }.apply { isDaemon = true }.start()
        val device = importingDevice(pipes, "other.example")
        device.signIn(Profile("Steve", "11111111-2222-3333-4444-555555555555", "token"))
        device.enterMulti()
        assertNull(device.addServer("play.example:25565"))
        val connected = device.servers().single().id
        device.connect(connected)
        assertTrue(ready.await(8, TimeUnit.SECONDS), failure.get()?.stackTraceToString())
        assertNull(failure.get(), failure.get()?.stackTraceToString())
        assertTrue(device.download("ABCD-EFGH-JKM1"))
        device.applyImport(replace = false)
        assertEquals(2, device.servers().size)
        assertEquals(0, pipes[1].closes)
        assertTrue(device.isConnected(connected))
    }
}

private fun importingDevice(pipes: MutableList<Pipe>, importedHost: String): DevicePlay {
    val session =
        NativeSession(
            links = { _, _ ->
                val pipe = Pipe()
                synchronized(pipes) { pipes.add(pipe) }
                pipe.client()
            },
            join = { _, _ -> error("joined") },
            compression = JvmZlib(),
            random = { error("random") },
        )
    return DevicePlay(session, sync = {
        """{"servers":[{"label":"다른","host":"$importedHost","port":25565,"version":"auto"}]}"""
    })
}

private fun finishLogin(pipes: MutableList<Pipe>) {
    val status = Wire(awaitPipe(pipes, 0).server(), JvmZlib())
    status.readPacket()
    status.readPacket()
    status.writeFramed(statusPacket(767))
    val login = Wire(awaitPipe(pipes, 1).server(), JvmZlib())
    login.readPacket()
    login.readPacket()
    login.writeFramed(Buf.frame(byteArrayOf(2)))
    login.readPacket()
    login.readPacket()
    login.writeFramed(Buf.frame(byteArrayOf(3)))
    login.readPacket()
}

class DeviceDirectionTest {
    @Test
    fun trialIsVisibleWithoutLoginAndMultiIsNot() {
        val play = device()
        play.showHome()
        assertTrue(play.servers().isEmpty())
        play.enterTrial()
        assertEquals("광장", play.servers().first().label)
        assertFalse(play.loginGate)
        play.enterMulti()
        assertTrue(play.loginGate)
        assertTrue(play.servers().isEmpty())
        play.signIn(Profile("Steve", "11111111-2222-3333-4444-555555555555", "token"))
        assertFalse(play.loginGate)
        assertEquals("Steve", play.accountName)
    }

    @Test
    fun signOutFromMultiHidesTheSavedListUntilTheNextLogin() {
        val play = device()
        play.signIn(Profile("Steve", "11111111-2222-3333-4444-555555555555", "token"))
        play.enterMulti()
        assertNull(play.addServer("friend.example:25565"))
        assertEquals("friend.example", play.servers().single().host)
        play.signOut()
        assertFalse(play.signedIn)
        assertEquals(DevicePlace.HOME, play.place)
        assertTrue(play.servers().isEmpty())
        play.enterMulti()
        assertTrue(play.loginGate)
        assertTrue(play.servers().isEmpty())
        play.signIn(Profile("Steve", "11111111-2222-3333-4444-555555555555", "token"))
        assertEquals("friend.example", play.servers().single().host)
    }

    @Test
    fun localListStoresOnePastTheShareCapAndRejectsADuplicate() {
        val play = device()
        play.signIn(Profile("Steve", "11111111-2222-3333-4444-555555555555", "token"))
        play.enterMulti()
        val pastShareCap = MAX_SHARED_SERVERS + 1
        for (i in 0 until pastShareCap) {
            assertNull(play.addServer("s$i.example"))
        }
        assertEquals(pastShareCap, play.servers().size)
        assertEquals("duplicate", play.addServer("s0.example"))
        assertEquals("invalid", play.addServer("s$pastShareCap.example:0"))
        assertEquals(pastShareCap, play.servers().size)
    }

    @Test
    fun badAddressesAndTheApiHostAreRejected() {
        val play = device()
        play.signIn(Profile("Steve", "11111111-2222-3333-4444-555555555555", "token"))
        play.enterMulti()
        assertEquals("invalid", play.addServer("https://evil.example:25565"))
        assertEquals("invalid", play.addServer("play.example:99999"))
        assertEquals("invalid", play.addServer("play.example:0"))
        assertNull(play.addServer("play.example:25565"))
        assertEquals("duplicate", play.addServer("play.example:25565"))
        assertNull(play.addServer("mineportal.kr"))
        play.connect(play.servers().first { it.host == "mineportal.kr" }.id)
        assertEquals(0, play.dialCount)
        assertEquals("게임 접속은 이 기기에서 바로 열어야 해요", play.servers().first { it.host == "mineportal.kr" }.status)
        play.enterTrial()
        val unsigned = device()
        unsigned.enterTrial()
        unsigned.connect("plaza")
        assertEquals(0, unsigned.dialCount)
        assertEquals("Microsoft 로그인이 필요해요", unsigned.servers().first().status)
    }

    @Test
    fun chatLimitsLayoutAndSyncHaveBothOutcomes() {
        val link = RecordLink()
        val channel = PlayChannel(Wire(link, JvmZlib())) { 5L }
        assertEquals(ChatResult.EMPTY, channel.sendChat("  "))
        assertEquals(ChatResult.TOO_LONG, channel.sendChat("a".repeat(257)))
        assertTrue(link.writes.isEmpty())
        assertEquals(ChatResult.SENT, channel.sendChat("hi"))
        assertEquals(0x06, unframe(link.writes.last())[0].toInt())
        assertEquals(ChatResult.SENT, channel.sendChat("/say hi"))
        assertArrayEquals(byteArrayOf(8, 4, 6, 115, 97, 121, 32, 104, 105), link.writes.last())
        val play = device()
        assertThrows(Exception::class.java) { play.sendChat("missing", "hi") }
        play.setLayout(2)
        assertEquals(2, play.layout)
        play.setLayout(4)
        assertEquals(4, play.layout)
        play.setLayout(3)
        assertEquals(1, play.layout)
        play.narrow = true
        play.setLayout(4)
        assertEquals(1, play.layout)
        play.updateNarrow(false)
        assertEquals(4, play.layout)
        play.updateNarrow(true)
        assertEquals(1, play.layout)
        play.signIn(Profile("Steve", "11111111-2222-3333-4444-555555555555", "token"))
        play.enterMulti()
        assertNull(play.addServer("sky.example", " "))
        assertEquals("auto", play.servers().first { it.host == "sky.example" }.version)
        assertNull(play.addServer("other.example", "1.21.1"))
        assertEquals("1.21.1", play.servers().first { it.host == "other.example" }.version)
        assertEquals("invalid", play.addServer("third.example", "not a version"))
        var calls = 0
        val syncing =
            DevicePlay(quietSession(), sync = {
                calls++
                """{"code":"ABCD-EFGH-JKM1","expiresAt":"2026-12-10T00:00:00Z"}"""
            })
        syncing.signIn(Profile("Steve", "11111111-2222-3333-4444-555555555555", "super-secret-token"))
        syncing.enterMulti()
        assertNull(syncing.upload())
        assertEquals(0, calls)
        assertThrows(Exception::class.java) { uploadCall(emptyList()) }
        syncing.addServer("play.example:25565")
        val uploaded = syncing.upload()!!
        assertEquals("/api/server-lists", uploaded.path)
        assertFalse(uploaded.body!!.contains("super-secret-token"))
        assertFalse(uploaded.body.contains("\"accessToken\""))
        val fetching =
            DevicePlay(quietSession(), sync = {
                """{"servers":[{"label":"친구","host":"friend.example","port":25565,"version":"auto"}]}"""
            })
        fetching.signIn(Profile("Steve", "11111111-2222-3333-4444-555555555555", "token"))
        fetching.enterMulti()
        assertFalse(fetching.download("nope"))
        assertTrue(fetching.download("ABCD-EFGH-JKM1"))
        fetching.applyImport(replace = false)
        assertEquals("friend.example", fetching.servers().single().host)
    }

    @Test
    fun backendConnectMessageDoesNotDialAndATokenSignsIn() {
        val play = device()
        play.applyBackend("""{"type":"connect","host":"play.example","port":25565}""")
        assertFalse(play.signedIn)
        assertEquals(0, play.dialCount)
        assertNull(pairMessage("  "))
        assertNull(resumeMessage("  "))
        assertTrue(resumeMessage("device-token")!!.contains("device-token"))
        assertEquals("""{"type":"pair","code":"AB12"}""", pairMessage(" ab12 "))
        play.applyBackend(
            """{"type":"token","uuid":"11111111-2222-3333-4444-555555555555","name":"Steve","accessToken":"super-secret-token"}""",
        )
        assertEquals("Steve", play.accountName)
        play.applyBackend("""{"type":"clear-account"}""")
        assertFalse(play.signedIn)
        assertEquals("AB12", launchPairCode("mineportal://pair?code=ab12"))
        assertNull(launchPairCode("https://mineportal.kr/?code=ab12"))
        val stored =
            decodeStored(
                """[{"id":"a","label":"A","host":"play.example","port":25565,"version":"auto","accessToken":"super-secret-token"}]""",
            )
        assertEquals("play.example", stored.single().host)
        assertFalse(encodeStored(stored).contains("super-secret-token"))
        assertTrue(decodeStored("""[{"id":"a","host":"bad host","port":25565}]""").isEmpty())
    }
}

private fun script(
    pipes: MutableList<Pipe>,
    keys: java.security.KeyPair,
    expectedSecret: ByteArray,
    authenticate: Boolean,
) {
    val status = Wire(awaitPipe(pipes, 0).server(), JvmZlib())
    val handshake = status.readPacket()
    assertEquals(767, Buf(handshake).let { it.readVarInt(); it.readVarInt() })
    assertEquals(1, Buf(handshake).let { reader ->
        reader.readVarInt()
        reader.readVarInt()
        reader.readString(255)
        reader.readUnsignedShort()
        reader.readVarInt()
    })
    status.readPacket()
    status.writeFramed(statusPacket(767))
    val loginLink = awaitPipe(pipes, 1).server()
    val plain = Wire(loginLink, JvmZlib())
    val loginHandshake = plain.readPacket()
    assertEquals(2, Buf(loginHandshake).let { reader ->
        reader.readVarInt()
        reader.readVarInt()
        reader.readString(255)
        reader.readUnsignedShort()
        reader.readVarInt()
    })
    val start = plain.readPacket()
    assertFalse(start.decodeToString().contains("super-secret-token"))
    plain.writeFramed(encryptionRequest(keys.public.encoded, authenticate))
    val response = plain.readPacket()
    val secret = decryptSecret(keys, response)
    assertArrayEquals(expectedSecret, secret)
    val encrypt = Cipher.getInstance("AES/CFB8/NoPadding")
    val decrypt = Cipher.getInstance("AES/CFB8/NoPadding")
    encrypt.init(Cipher.ENCRYPT_MODE, SecretKeySpec(secret, "AES"), IvParameterSpec(secret))
    decrypt.init(Cipher.DECRYPT_MODE, SecretKeySpec(secret, "AES"), IvParameterSpec(secret))
    val secure = Wire(CipherLink(loginLink, encrypt, decrypt), JvmZlib())
    secure.writeFramed(Buf.frame(byteArrayOf(3, 0)))
    secure.threshold = 0
    secure.writeFramed(Buf.frame(byteArrayOf(2)))
    assertEquals(3, secure.readPacket()[0].toInt())
    assertEquals(0, secure.readPacket()[0].toInt())
    secure.writeFramed(Buf.frame(byteArrayOf(3)))
    assertEquals(3, secure.readPacket()[0].toInt())
    secure.writeFramed(teleport(7))
    val confirm = secure.readPacket()
    assertEquals(7, Buf(confirm).let { it.readVarInt(); it.readVarInt() })
    secure.writeFramed(systemChat("hello"))
    secure.writeFramed(Buf.frame(byteArrayOf(0x26) + longBytes(99L)))
    val alive = secure.readPacket()
    assertEquals(0x18, alive[0].toInt())
    assertEquals(99L, Buf(alive).let { it.readVarInt(); it.readLong() })
}

private fun encryptionRequest(publicKey: ByteArray, authenticate: Boolean): ByteArray {
    val flag: Byte = if (authenticate) 1 else 0
    val payload =
        byteArrayOf(1) +
            Buf.string("") +
            Buf.varInt(publicKey.size) +
            publicKey +
            Buf.varInt(4) +
            byteArrayOf(9, 8, 7, 6) +
            byteArrayOf(flag)
    return Buf.frame(payload)
}

private fun decryptSecret(keys: java.security.KeyPair, payload: ByteArray): ByteArray {
    val buf = Buf(payload)
    assertEquals(1, buf.readVarInt())
    val secret = buf.read(buf.readVarInt())
    val token = buf.read(buf.readVarInt())
    val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
    cipher.init(Cipher.DECRYPT_MODE, keys.private)
    assertArrayEquals(byteArrayOf(9, 8, 7, 6), cipher.doFinal(token))
    cipher.init(Cipher.DECRYPT_MODE, keys.private)
    return cipher.doFinal(secret)
}

private fun statusPacket(protocol: Int): ByteArray {
    val json = """{"version":{"protocol":$protocol}}"""
    return Buf.frame(byteArrayOf(0) + Buf.string(json))
}

private fun teleport(id: Int): ByteArray = Buf.frame(byteArrayOf(0x40) + ByteArray(33) + Buf.varInt(id))

private fun systemChat(text: String): ByteArray {
    val nbt =
        byteArrayOf(0x08, 0x00, text.length.toByte()) + text.encodeToByteArray()
    return Buf.frame(byteArrayOf(0x6c) + nbt + byteArrayOf(0))
}

private fun awaitPipe(pipes: MutableList<Pipe>, index: Int): Pipe {
    val deadline = System.nanoTime() + 5_000_000_000L
    while (System.nanoTime() < deadline) {
        val found = synchronized(pipes) { pipes.getOrNull(index) }
        if (found != null) {
            return found
        }
        Thread.sleep(10)
    }
    throw ProtocolException("연결이 없어요")
}

private fun device(): DevicePlay = DevicePlay(quietSession(), sync = { error("sync") })

private fun quietSession(): NativeSession =
    NativeSession(
        links = { _, _ -> error("dialed") },
        join = { _, _ -> error("joined") },
        compression = JvmZlib(),
        random = { error("random") },
    )

private fun longBytes(value: Long): ByteArray {
    val out = ByteArray(8)
    for (index in 7 downTo 0) {
        out[index] = (value ushr ((7 - index) * 8)).toByte()
    }
    return out
}

private fun hex(value: String): ByteArray =
    ByteArray(value.length / 2) { value.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

private class JvmZlib : Compression {
    override fun compress(raw: ByteArray): ByteArray {
        val deflater = java.util.zip.Deflater()
        deflater.setInput(raw)
        deflater.finish()
        val out = ByteArray(raw.size + 64)
        val size = deflater.deflate(out)
        deflater.end()
        return out.copyOf(size)
    }

    override fun decompress(data: ByteArray, size: Int): ByteArray {
        val inflater = java.util.zip.Inflater()
        inflater.setInput(data)
        val out = ByteArray(size)
        try {
            val got = inflater.inflate(out)
            if (got != size) {
                throw ProtocolException("압축이 맞지 않아요")
            }
            return out
        } catch (failure: java.util.zip.DataFormatException) {
            throw ProtocolException("압축이 맞지 않아요")
        } finally {
            inflater.end()
        }
    }
}

private fun translateNbt(key: String, arguments: List<String>): ByteArray {
    val items = arguments.map { fieldString("text", it) + byteArrayOf(0) }
    return byteArrayOf(10) + fieldString("translate", key) + fieldList("with", 10, items) + byteArrayOf(0)
}

private fun fieldString(name: String, value: String): ByteArray = byteArrayOf(8) + u16(name) + u16(value)

private fun fieldList(name: String, elementType: Int, items: List<ByteArray>): ByteArray {
    var body = byteArrayOf(elementType.toByte(), 0, 0, 0, items.size.toByte())
    items.forEach { body += it }
    return byteArrayOf(9) + u16(name) + body
}

private fun u16(text: String): ByteArray {
    val raw = text.encodeToByteArray()
    return byteArrayOf((raw.size ushr 8).toByte(), raw.size.toByte()) + raw
}

private fun resourcePackPacket(id: ByteArray): ByteArray =
    Buf.frame(
        byteArrayOf(0x09) + id + Buf.string("https://example.com/pack.zip") + Buf.string("0".repeat(40)) + byteArrayOf(1, 0),
    )

private class Pipe {
    private val toServer = LinkedBlockingQueue<Byte>()
    private val toClient = LinkedBlockingQueue<Byte>()
    var closes = 0

    fun client(): Link = End(toClient, toServer, fromClient = true)

    fun server(): Link = End(toServer, toClient, fromClient = false)

    fun serverWrite(bytes: ByteArray) {
        bytes.forEach { toClient.put(it) }
    }

    private inner class End(
        private val incoming: LinkedBlockingQueue<Byte>,
        private val outgoing: LinkedBlockingQueue<Byte>,
        private val fromClient: Boolean,
    ) : Link {
        override fun write(bytes: ByteArray) {
            bytes.forEach { outgoing.put(it) }
        }

        override fun readExact(count: Int): ByteArray =
            ByteArray(count) {
                incoming.poll(5, TimeUnit.SECONDS) ?: throw ProtocolException("시간 초과")
            }

        override fun close() {
            if (fromClient) {
                closes++
            }
        }
    }
}

private class CipherLink(private val raw: Link, private val encrypt: Cipher, private val decrypt: Cipher) : Link {
    override fun write(bytes: ByteArray) {
        raw.write(ByteArray(bytes.size) { encrypt.update(byteArrayOf(bytes[it]))!![0] })
    }

    override fun readExact(count: Int): ByteArray {
        val rawBytes = raw.readExact(count)
        return ByteArray(rawBytes.size) { decrypt.update(byteArrayOf(rawBytes[it]))!![0] }
    }

    override fun close() {
        raw.close()
    }
}

private class BufferLink(data: ByteArray) : Link {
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

private class RecordLink : Link {
    val writes = mutableListOf<ByteArray>()

    override fun write(bytes: ByteArray) {
        writes.add(bytes.copyOf())
    }

    override fun readExact(count: Int): ByteArray = throw ProtocolException("읽을 패킷이 없어요")

    override fun close() = Unit
}
