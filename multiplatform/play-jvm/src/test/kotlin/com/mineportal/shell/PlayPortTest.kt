package com.mineportal.shell

import com.mineportal.play.DemoCatalog
import com.mineportal.play.DirectConnector
import com.mineportal.play.ServerListMerge
import com.mineportal.play.ServerListTransport
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class GameRouteTest {
    @Test
    fun loopbackIsNotTheApiHost() {
        assertFalse(GameRoute.usesBackend("127.0.0.1", "mineportal.kr"))
        assertEquals("mineportal.kr", GameRoute.apiHost("wss://mineportal.kr/app-ws"))
    }

    @Test
    fun apiHostIsRejectedRegardlessOfCase() {
        assertTrue(GameRoute.usesBackend("MinePortal.kr", "mineportal.kr"))
        assertTrue(GameRoute.usesBackend("mineportal.kr", GameRoute.apiHost("wss://mineportal.kr/app-ws")))
    }
}

class DirectRouteTest {
    @TempDir lateinit var dir: Path

    @Test
    fun connectOpensTheMinecraftHostOnThisDevice() {
        val recording = Recording()
        val port = port(recording)
        port.signIn("Steve")
        port.enterMulti()
        assertEquals(ListChange.Saved, port.addServer("play.example:25565", "auto"))
        val id = server(port, "play.example").id
        port.connect(id)
        assertEquals(listOf("play.example:25565"), recording.targets)
        assertFalse(recording.targets.any { it.startsWith("mineportal.kr") })
    }

    @Test
    fun connectToTheApiHostNeverOpensASocket() {
        val recording = Recording()
        val port = port(recording)
        port.signIn("Steve")
        port.enterMulti()
        assertEquals(ListChange.Saved, port.addServer("mineportal.kr:25565", "auto"))
        port.connect(server(port, "mineportal.kr").id)
        assertTrue(recording.targets.isEmpty())
        assertFalse(server(port, "mineportal.kr").connected)
    }

    private fun port(recording: Recording) =
        JvmPlayPort.open(dir, DemoCatalog("plaza=127.0.0.1:25565"), recording, null, "mineportal.kr")
}

class LoginGateTest {
    @TempDir lateinit var dir: Path

    @Test
    fun signedInMultiShowsTheSavedServer() {
        val port = port()
        port.signIn("Steve")
        port.addServer("play.example:25565", "auto")
        port.enterMulti()
        val snap = port.snapshot.value
        assertEquals(Place.MULTI, snap.place)
        assertFalse(snap.loginGate)
        assertEquals("play.example", snap.servers.single().host)
    }

    @Test
    fun signedOutMultiDoesNotRevealTheSavedServer() {
        val port = port()
        port.signIn("Steve")
        port.addServer("play.example:25565", "auto")
        port.signOut()
        port.enterMulti()
        val snap = port.snapshot.value
        assertTrue(snap.loginGate)
        assertEquals(Place.HOME, snap.place)
        assertTrue(snap.servers.none { it.host == "play.example" })
    }

    private fun port() = JvmPlayPort.open(dir, DemoCatalog("plaza=127.0.0.1:25565"), Recording(), null, "mineportal.kr")
}

class ServerAddressTest {
    @TempDir lateinit var dir: Path

    @Test
    fun plainHostIsStoredOnThisDevice() {
        val port = port()
        port.signIn("Steve")
        port.enterMulti()
        assertEquals(ListChange.Saved, port.addServer("play.example:25565", "auto"))
        assertEquals("play.example", server(port, "play.example").host)
        assertTrue(Files.isRegularFile(dir.resolve("servers.json")))
    }

    @Test
    fun urlAndOutOfRangePortAreRejected() {
        val port = port()
        port.signIn("Steve")
        port.enterMulti()
        assertTrue(port.addServer("https://play.example", "auto") is ListChange.Rejected)
        assertTrue(port.addServer("play.example:99999", "auto") is ListChange.Rejected)
        assertTrue(port.addServer("play.example:0", "auto") is ListChange.Rejected)
        assertTrue(port.snapshot.value.servers.isEmpty())
        assertFalse(Files.exists(dir.resolve("servers.json")))
    }

    private fun port() = JvmPlayPort.open(dir, DemoCatalog("plaza=127.0.0.1:25565"), Recording(), null, "mineportal.kr")
}

class ChatLimitTest {
    @TempDir lateinit var dir: Path

    @Test
    fun shortChatIsHandedToTheConnector() {
        val recording = Recording()
        val port = ready(recording)
        val id = server(port, "play.example").id
        assertEquals(ChatSend.Sent, port.sendChat(id, "  hello  "))
        assertEquals(listOf("hello"), recording.chats)
    }

    @Test
    fun emptyAndOverlongChatNeverReachTheConnector() {
        val recording = Recording()
        val port = ready(recording)
        val id = server(port, "play.example").id
        assertEquals(ChatSend.Empty, port.sendChat(id, "   "))
        assertEquals(ChatSend.TooLong, port.sendChat(id, "a".repeat(257)))
        assertTrue(recording.chats.isEmpty())
        assertEquals("메시지는 256자까지예요.", port.snapshot.value.notice)
    }

    private fun ready(recording: Recording): JvmPlayPort {
        val port = JvmPlayPort.open(dir, DemoCatalog("plaza=127.0.0.1:25565"), recording, null, "mineportal.kr")
        port.signIn("Steve")
        port.enterMulti()
        port.addServer("play.example:25565", "auto")
        return port
    }
}

class LayoutTest {
    @TempDir lateinit var dir: Path

    @Test
    fun twoAndFourPanesAreKept() {
        val port = port()
        port.setLayout(2)
        assertEquals(2, port.snapshot.value.layout)
        port.setLayout(4)
        assertEquals(4, port.snapshot.value.layout)
    }

    @Test
    fun threePanesAndANarrowWindowStayOnOnePane() {
        val port = port()
        port.setLayout(3)
        assertEquals(1, port.snapshot.value.layout)
        port.setLayout(4)
        port.setNarrow(true)
        assertEquals(1, port.snapshot.value.layout)
    }

    private fun port() = JvmPlayPort.open(dir, DemoCatalog("plaza=127.0.0.1:25565"), Recording(), null, "mineportal.kr")
}

class SyncListTest {
    @TempDir lateinit var dir: Path

    @Test
    fun uploadSendsAddressesOnlyAndReturnsTheCode() {
        val transport = MemoryTransport()
        val port = port(transport)
        port.signIn("Steve")
        port.enterMulti()
        port.addServer("play.example:25565", "auto")
        val outcome = runBlocking { port.uploadList() }
        val issued = outcome as SyncOutcome.Issued
        assertEquals("ABCD-EFGH-JKM1", issued.code)
        val row = transport.uploaded.single()
        assertEquals("play.example", row.host())
        assertEquals(25565, row.port())
        val flat = listOf(row.label(), row.host(), row.version(), issued.code).joinToString(" ")
        assertFalse(flat.contains("super-secret-token"))
    }

    @Test
    fun emptyUploadAndBadCodeLeaveTheLocalListAlone() {
        val transport = MemoryTransport()
        val port = port(transport)
        port.signIn("Steve")
        port.enterMulti()
        val empty = runBlocking { port.uploadList() }
        assertTrue(empty is SyncOutcome.Failed)
        assertTrue(transport.uploaded.isEmpty())
        port.addServer("play.example:25565", "auto")
        val bad = runBlocking { port.downloadList("not a code") }
        assertTrue(bad is SyncOutcome.Failed)
        assertFalse(port.snapshot.value.importReady)
        assertEquals(listOf("play.example"), port.snapshot.value.servers.map { it.host })
    }

    @Test
    fun mergeKeepsTheLocalServerAndAddsTheImportedOne() {
        val transport = MemoryTransport()
        val port = port(transport)
        port.signIn("Steve")
        port.enterMulti()
        port.addServer("play.example:25565", "auto")
        val ready = runBlocking { port.downloadList("ABCD-EFGH-JKM1") }
        assertTrue(ready is SyncOutcome.ReadyToApply)
        assertEquals(SyncOutcome.Applied, runBlocking { port.applyImport(false) })
        assertEquals(setOf("play.example", "friend.example"), port.snapshot.value.servers.map { it.host }.toSet())
    }

    private fun port(transport: MemoryTransport) =
        JvmPlayPort.open(dir, DemoCatalog("plaza=127.0.0.1:25565"), Recording(), transport, "mineportal.kr")
}

class PairCodeTest {
    @TempDir lateinit var dir: Path

    @Test
    fun trimmedCodeIsForwardedToTheAccountChannel() {
        val codes = mutableListOf<String>()
        val port =
            JvmPlayPort.open(
                dir,
                DemoCatalog("plaza=127.0.0.1:25565"),
                Recording(),
                null,
                "mineportal.kr",
                onPair = { codes += it },
            )
        port.pair("  abcd  ")
        assertEquals(listOf("abcd"), codes)
    }

    @Test
    fun blankCodeIsNotForwarded() {
        val codes = mutableListOf<String>()
        val port =
            JvmPlayPort.open(
                dir,
                DemoCatalog("plaza=127.0.0.1:25565"),
                Recording(),
                null,
                "mineportal.kr",
                onPair = { codes += it },
            )
        port.pair("   ")
        port.pair("")
        assertTrue(codes.isEmpty())
    }

    @Test
    fun mineportalLinkIsForwarded() {
        val codes = mutableListOf<String>()
        val port =
            JvmPlayPort.open(
                dir,
                DemoCatalog("plaza=127.0.0.1:25565"),
                Recording(),
                null,
                "mineportal.kr",
                onPair = { codes += it },
            )
        port.acceptLaunch("mineportal://pair?code=ab12")
        assertEquals(listOf("AB12"), codes)
    }

    @Test
    fun websiteLinkIsNotAPairingCode() {
        val codes = mutableListOf<String>()
        val port =
            JvmPlayPort.open(
                dir,
                DemoCatalog("plaza=127.0.0.1:25565"),
                Recording(),
                null,
                "mineportal.kr",
                onPair = { codes += it },
            )
        port.acceptLaunch("https://mineportal.kr/")
        assertTrue(codes.isEmpty())
    }
}

class TrialListTest {
    @TempDir lateinit var dir: Path

    @Test
    fun trialOpensWithoutAnAccount() {
        val port = JvmPlayPort.open(dir, DemoCatalog("plaza=127.0.0.1:25565"), Recording(), null, "mineportal.kr")
        port.enterTrial()
        val snap = port.snapshot.value
        assertEquals(Place.TRIAL, snap.place)
        assertFalse(snap.signedIn)
        assertEquals("127.0.0.1", snap.servers.single().host)
        assertTrue(snap.servers.single().demo)
    }

    @Test
    fun homeDoesNotListDemoOrRealServers() {
        val port = JvmPlayPort.open(dir, DemoCatalog("plaza=127.0.0.1:25565"), Recording(), null, "mineportal.kr")
        port.signIn("Steve")
        port.addServer("play.example:25565", "auto")
        port.showHome()
        assertEquals(Place.HOME, port.snapshot.value.place)
        assertTrue(port.snapshot.value.servers.isEmpty())
    }
}

private fun server(
    port: PlayPort,
    host: String,
) = port.snapshot.value.servers.single { it.host == host }

private class Recording : DirectConnector {
    val targets = mutableListOf<String>()
    val chats = mutableListOf<String>()

    override fun connect(
        serverId: String,
        host: String,
        port: Int,
        listener: DirectConnector.Listener,
    ) {
        targets += "$host:$port"
        listener.connected()
    }

    override fun disconnect(serverId: String) {}

    override fun disconnectAll() {}

    override fun chat(
        serverId: String,
        message: String,
    ) {
        chats += message
    }
}

private class MemoryTransport : ServerListTransport {
    val uploaded = mutableListOf<ServerListMerge.Entry>()

    override fun upload(servers: List<ServerListMerge.Entry>): ServerListTransport.Uploaded {
        uploaded += servers
        return ServerListTransport.Uploaded("ABCD-EFGH-JKM1", "2026-12-10T00:00:00Z")
    }

    override fun download(code: String): List<ServerListMerge.Entry> {
        if (com.mineportal.play.ShareCode.canonical(code) == null) {
            throw java.io.IOException("코드 형식이 아니에요.")
        }
        val row = ServerListMerge.checked("친구", "friend.example", 25565, "auto")
        return listOf(java.util.Objects.requireNonNull(row))
    }
}
