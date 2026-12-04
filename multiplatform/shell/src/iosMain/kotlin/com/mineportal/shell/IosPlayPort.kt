package com.mineportal.shell

import com.mineportal.nativeproto.ChatResult
import com.mineportal.nativeproto.DevicePlace
import com.mineportal.nativeproto.DevicePlay
import com.mineportal.nativeproto.FileServerStore
import com.mineportal.nativeproto.IosCompression
import com.mineportal.nativeproto.NativeSession
import com.mineportal.nativeproto.ProtocolException
import com.mineportal.nativeproto.readFileText
import com.mineportal.nativeproto.writeFileText
import com.mineportal.nativeproto.SyncCall
import com.mineportal.nativeproto.iosDocuments
import com.mineportal.nativeproto.iosHttp
import com.mineportal.nativeproto.iosRandom
import com.mineportal.nativeproto.launchPairCode
import com.mineportal.nativeproto.openTcp
import com.mineportal.nativeproto.pairMessage
import com.mineportal.nativeproto.resumeMessage
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Compose play port for iPhone. Minecraft traffic uses the on-device 1.21.1 client. The backend
 * socket only carries the Microsoft token and the server-list code.
 */
class IosPlayPort private constructor(
    private val play: DevicePlay,
    private val channel: AccountChannel,
    private val copy: PlayCopy,
) : PlayPort {
    private val jobs = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val state = MutableStateFlow(snapshotOf(play, copy))
    override val snapshot: StateFlow<PlaySnapshot> = state

    override fun showHome() = change { play.showHome() }

    override fun enterTrial() = change { play.enterTrial() }

    override fun enterMulti() = change { play.enterMulti() }

    override fun requestLogin() {
        channel.openLogin()
    }

    override fun pair(code: String) {
        val message = pairMessage(code) ?: return
        channel.send(message)
    }

    fun acceptLaunch(argument: String?) {
        val code = launchPairCode(argument) ?: return
        pair(code)
    }

    override fun signIn(name: String?) {
        if (name == null) {
            signOut()
        }
    }

    override fun signOut() = change { play.signOut() }

    override fun connect(serverId: String) {
        jobs.launch {
            play.connect(serverId)
            publish()
            while (play.isConnected(serverId)) {
                play.poll()
                publish()
            }
        }
    }

    override fun disconnect(serverId: String) = change { play.disconnect(serverId) }

    override fun sendChat(serverId: String, message: String): ChatSend {
        when (classifyChat(message)) {
            ChatSend.Empty -> return ChatSend.Empty
            ChatSend.TooLong -> {
                play.note(copy.tooLong)
                publish()
                return ChatSend.TooLong
            }
            ChatSend.Sent -> Unit
        }
        val text = message.trim()
        jobs.launch {
            try {
                play.sendChat(serverId, text)
            } catch (failure: ProtocolException) {
                play.note(failure.message)
                publish()
            }
        }
        return ChatSend.Sent
    }

    override fun addServer(address: String, version: String): ListChange {
        val reason = play.addServer(address, version)
        publish()
        return if (reason == null) ListChange.Saved else ListChange.Rejected(reason)
    }

    override fun rename(serverId: String, label: String): ListChange {
        val reason = play.rename(serverId, label)
        publish()
        return if (reason == null) ListChange.Saved else ListChange.Rejected(reason)
    }

    override fun remove(serverId: String): ListChange {
        val reason = play.remove(serverId)
        publish()
        return if (reason == null) ListChange.Saved else ListChange.Rejected(reason)
    }

    override fun setLayout(count: Int) = change { play.setLayout(count) }

    override fun setNarrow(narrow: Boolean) = change { play.updateNarrow(narrow) }

    override fun focus(index: Int) = change { play.focused = index }

    override fun choose(serverId: String) = change { play.choose(serverId) }

    override suspend fun uploadList(): SyncOutcome =
        withContext(Dispatchers.Default) {
            try {
                val call = play.upload() ?: return@withContext failed(play.notice ?: copy.nothingToUpload)
                publish()
                SyncOutcome.Issued(play.syncCode ?: call.path, "")
            } catch (failure: Exception) {
                failed(failure.message ?: copy.syncUnavailable)
            }
        }

    override suspend fun downloadList(code: String): SyncOutcome =
        withContext(Dispatchers.Default) {
            try {
                if (!play.download(code)) {
                    return@withContext failed(play.notice ?: copy.syncUnavailable)
                }
                publish()
                SyncOutcome.ReadyToApply
            } catch (failure: Exception) {
                failed(failure.message ?: copy.syncUnavailable)
            }
        }

    override suspend fun applyImport(replace: Boolean): SyncOutcome {
        play.applyImport(replace)
        publish()
        return SyncOutcome.Applied
    }

    private fun change(block: () -> Unit) {
        block()
        publish()
    }

    private fun publish() {
        state.value = snapshotOf(play, copy)
    }

    private fun failed(reason: String): SyncOutcome {
        play.note(reason)
        publish()
        return SyncOutcome.Failed(reason)
    }

    companion object {
        fun start(): IosPlayPort {
            val origin = "https://mineportal.kr"
            val session =
                NativeSession(
                    links = { host, port -> openTcp(host, port) },
                    join = { url, body -> iosHttp("POST", url, body) },
                    compression = IosCompression,
                    random = ::iosRandom,
                    now = { Clock.System.now().toEpochMilliseconds() },
                )
            val store = FileServerStore(iosDocuments("servers.json"))
            val play =
                DevicePlay(
                    session = session,
                    sync = { call -> exchange(origin, call) },
                    store = store,
                )
            lateinit var port: IosPlayPort
            val channel = AccountChannel(play) { port.publish() }
            port = IosPlayPort(play, channel, PlayCopy.Korean)
            val tokenFile = iosDocuments("device-token")
            play.onDeviceToken = { token -> writeFileText(tokenFile, token.orEmpty()) }
            channel.start(readFileText(tokenFile)?.trim()?.ifBlank { null })
            return port
        }
    }
}

private fun exchange(origin: String, call: SyncCall): String = iosHttp(call.method, origin + call.path, call.body)

private fun snapshotOf(play: DevicePlay, copy: PlayCopy): PlaySnapshot {
    val place =
        when (play.place) {
            DevicePlace.HOME -> Place.HOME
            DevicePlace.TRIAL -> Place.TRIAL
            DevicePlace.MULTI -> Place.MULTI
        }
    return PlaySnapshot(
        place = place,
        signedIn = play.signedIn,
        loginGate = play.loginGate,
        accountName = play.accountName,
        servers =
            play.servers().map { server ->
                ServerRow(
                    id = server.id,
                    label = server.label,
                    host = server.host,
                    port = server.port,
                    version = server.version,
                    demo = server.demo,
                    status = server.status,
                    connected = server.connected,
                    onlineKnown = false,
                    online = false,
                    unread = 0,
                    lines = server.chat,
                )
            },
        slots = play.slots(),
        layout = play.layout,
        focused = play.focused,
        notice = play.notice,
        syncCode = play.syncCode,
        syncNote = play.notice,
        importReady = play.pendingImport != null,
    )
}
