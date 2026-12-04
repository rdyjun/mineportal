package com.mineportal.shell

import com.mineportal.net.BackendClient
import com.mineportal.net.HttpServerListTransport
import com.mineportal.pair.ProtocolRegistrar
import com.mineportal.play.DemoCatalog
import com.mineportal.play.DirectConnector
import com.mineportal.play.LocalMinecraftConnector
import com.mineportal.play.PlayModel
import com.mineportal.play.ServerListStore
import com.mineportal.play.ServerListTransport
import java.nio.file.Path
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class JvmPlayPort(
    private val model: PlayModel,
    private val transport: ServerListTransport?,
    private val onLogin: () -> Unit,
    private val onPair: (String) -> Unit = {},
    private val copy: PlayCopy = PlayCopy.Korean,
) : PlayPort {
    private var accountName: String? = null
    private var notice: String? = null
    private var syncCode: String? = null
    private var syncNote: String? = null
    private var pending: List<com.mineportal.play.ServerListMerge.Entry>? = null
    private val state = MutableStateFlow(read())

    init {
        model.setListener { _, _ -> state.value = read() }
    }

    override val snapshot: StateFlow<PlaySnapshot> = state

    override fun showHome() {
        notice = null
        model.showHome()
    }

    override fun enterTrial() {
        notice = null
        model.enterTrial()
    }

    override fun enterMulti() {
        notice = null
        model.enterMulti()
    }

    override fun requestLogin() {
        onLogin()
    }

    override fun pair(code: String) {
        val trimmed = code.trim()
        if (trimmed.isEmpty()) {
            return
        }
        onPair(trimmed)
    }

    /** Accepts a mineportal:// link. Other URLs are ignored. */
    fun acceptLaunch(argument: String) {
        val code = ProtocolRegistrar.extractPairCode(arrayOf(argument))
        if (code.isNullOrBlank()) {
            return
        }
        pair(code)
    }

    override fun signIn(name: String?) {
        accountName = name
        model.setSignedIn(true)
        state.value = read()
    }

    override fun signOut() {
        accountName = null
        model.setSignedIn(false)
        model.disconnectAll()
        state.value = read()
    }

    override fun connect(serverId: String) {
        model.connect(serverId)
    }

    override fun disconnect(serverId: String) {
        model.disconnect(serverId)
    }

    override fun sendChat(
        serverId: String,
        message: String,
    ): ChatSend {
        when (classifyChat(message)) {
            ChatSend.Empty -> return ChatSend.Empty
            ChatSend.TooLong -> {
                notice = copy.tooLong
                state.value = read()
                return ChatSend.TooLong
            }
            ChatSend.Sent -> Unit
        }
        notice = null
        model.sendChat(serverId, message.trim())
        state.value = read()
        return ChatSend.Sent
    }

    override fun addServer(
        address: String,
        version: String,
    ): ListChange {
        return try {
            model.addReal(address, version)
            notice = null
            state.value = read()
            ListChange.Saved
        } catch (rejected: IllegalArgumentException) {
            notice = rejected.message ?: "invalid"
            state.value = read()
            ListChange.Rejected(notice!!)
        }
    }

    override fun rename(
        serverId: String,
        label: String,
    ): ListChange {
        return try {
            model.renameReal(serverId, label)
            notice = null
            state.value = read()
            ListChange.Saved
        } catch (rejected: IllegalArgumentException) {
            notice = rejected.message ?: "invalid"
            state.value = read()
            ListChange.Rejected(notice!!)
        }
    }

    override fun remove(serverId: String): ListChange {
        return try {
            model.removeReal(serverId)
            notice = null
            state.value = read()
            ListChange.Saved
        } catch (rejected: IllegalArgumentException) {
            ListChange.Rejected(rejected.message ?: "invalid")
        }
    }

    override fun setLayout(count: Int) {
        model.setLayout(count)
    }

    override fun setNarrow(narrow: Boolean) {
        model.setNarrow(narrow)
    }

    override fun focus(index: Int) {
        model.focus(index)
    }

    override fun choose(serverId: String) {
        model.choose(serverId)
    }

    override suspend fun uploadList(): SyncOutcome {
        val gateway = transport ?: return failed(copy.syncUnavailable)
        if (model.realCount() == 0) {
            return failed(copy.nothingToUpload)
        }
        return try {
            val uploaded = gateway.upload(model.realEntries())
            syncCode = uploaded.code()
            syncNote = uploaded.expiresAt()
            state.value = read()
            SyncOutcome.Issued(uploaded.code(), uploaded.expiresAt())
        } catch (failure: Exception) {
            failed(failure.message ?: copy.syncUnavailable)
        }
    }

    override suspend fun downloadList(code: String): SyncOutcome {
        val gateway = transport ?: return failed(copy.syncUnavailable)
        return try {
            pending = gateway.download(code)
            syncNote = null
            state.value = read()
            SyncOutcome.ReadyToApply
        } catch (failure: Exception) {
            pending = null
            failed(failure.message ?: copy.syncUnavailable)
        }
    }

    override suspend fun applyImport(replace: Boolean): SyncOutcome {
        val incoming = pending ?: return failed(copy.syncUnavailable)
        if (replace) {
            model.replaceImported(incoming)
        } else {
            model.mergeImported(incoming)
        }
        pending = null
        state.value = read()
        return SyncOutcome.Applied
    }

    private fun failed(reason: String): SyncOutcome {
        syncNote = reason
        state.value = read()
        return SyncOutcome.Failed(reason)
    }

    private fun read(): PlaySnapshot {
        val place =
            when (model.place()) {
                PlayModel.Place.HOME -> Place.HOME
                PlayModel.Place.TRIAL -> Place.TRIAL
                PlayModel.Place.MULTI -> Place.MULTI
            }
        val servers =
            model.visibleServers().map { server ->
                val link = model.link(server.id())
                val room = model.room(server.id())
                ServerRow(
                    id = server.id(),
                    label = server.label(),
                    host = server.host(),
                    port = server.port(),
                    version = server.version(),
                    demo = server.demo(),
                    status = link?.status() ?: "idle",
                    connected = link?.connected() == true,
                    onlineKnown = link?.onlineKnown() == true,
                    online = link?.online() == true,
                    unread = room?.unread() ?: 0,
                    lines = room?.lines().orEmpty(),
                )
            }
        return PlaySnapshot(
            place = place,
            signedIn = model.signedIn(),
            loginGate = model.loginGate(),
            accountName = accountName,
            servers = servers,
            slots = model.slots(),
            layout = model.layout(),
            focused = model.focused(),
            notice = notice,
            syncCode = syncCode,
            syncNote = syncNote,
            importReady = pending != null,
        )
    }

    companion object {
        fun open(
            directory: Path,
            demos: DemoCatalog,
            delegate: DirectConnector,
            transport: ServerListTransport?,
            apiHost: String,
            onLogin: () -> Unit = {},
            onPair: (String) -> Unit = {},
        ): JvmPlayPort {
            val model =
                PlayModel(
                    demos,
                    ServerListStore(directory.resolve("servers.json")),
                    GuardedConnector(apiHost, delegate),
                )
            return JvmPlayPort(model, transport, onLogin, onPair)
        }

        /** Desktop and Android entry. Minecraft sockets use the JVM engine on this device. */
        fun device(
            dataDir: Path,
            openUrl: (String) -> Unit,
        ): JvmPlayPort {
            System.setProperty("mineportal.dataDir", dataDir.toAbsolutePath().toString())
            val backend = BackendClient { _ -> }
            backend.start()
            val websocket = System.getenv("MINEPORTAL_WS_URL") ?: "wss://mineportal.kr/app-ws"
            val port =
                open(
                    dataDir,
                    DemoCatalog.load(),
                    LocalMinecraftConnector { backend.account() },
                    HttpServerListTransport.fromEnvironment(),
                    GameRoute.apiHost(websocket),
                    onLogin = { openUrl("https://mineportal.kr/") },
                    onPair = { code -> backend.pairImmediately(code) },
                )
            backend.addAccountListener { account ->
                if (account == null) {
                    port.signOut()
                } else {
                    port.signIn(account.name)
                }
            }
            return port
        }
    }
}
