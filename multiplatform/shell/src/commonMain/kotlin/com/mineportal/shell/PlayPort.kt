package com.mineportal.shell

import kotlinx.coroutines.flow.StateFlow

enum class Place {
    HOME,
    TRIAL,
    MULTI,
}

data class ServerRow(
    val id: String,
    val label: String,
    val host: String,
    val port: Int,
    val version: String,
    val demo: Boolean,
    val status: String,
    val connected: Boolean,
    val onlineKnown: Boolean,
    val online: Boolean,
    val unread: Int,
    val lines: List<String>,
)

data class PlaySnapshot(
    val place: Place,
    val signedIn: Boolean,
    val loginGate: Boolean,
    val accountName: String?,
    val servers: List<ServerRow>,
    val slots: List<String?>,
    val layout: Int,
    val focused: Int,
    val notice: String?,
    val syncCode: String?,
    val syncNote: String?,
    val importReady: Boolean,
)

sealed interface ChatSend {
    data object Sent : ChatSend

    data object Empty : ChatSend

    data object TooLong : ChatSend
}

sealed interface ListChange {
    data object Saved : ListChange

    data class Rejected(val reason: String) : ListChange
}

sealed interface SyncOutcome {
    data class Issued(val code: String, val expiresAt: String) : SyncOutcome

    data object ReadyToApply : SyncOutcome

    data object Applied : SyncOutcome

    data class Failed(val reason: String) : SyncOutcome
}

/**
 * What the Compose shell can ask the play model to do. The JVM adapter calls the existing Java
 * model. A later native adapter implements the same calls without MCProtocolLib.
 */
interface PlayPort {
    val snapshot: StateFlow<PlaySnapshot>

    fun showHome()

    fun enterTrial()

    fun enterMulti()

    fun requestLogin()

    fun pair(code: String)

    fun signIn(name: String?)

    fun signOut()

    fun connect(serverId: String)

    fun disconnect(serverId: String)

    fun sendChat(serverId: String, message: String): ChatSend

    fun addServer(address: String, version: String): ListChange

    fun rename(serverId: String, label: String): ListChange

    fun remove(serverId: String): ListChange

    fun setLayout(count: Int)

    fun setNarrow(narrow: Boolean)

    fun focus(index: Int)

    fun choose(serverId: String)

    suspend fun uploadList(): SyncOutcome

    suspend fun downloadList(code: String): SyncOutcome

    suspend fun applyImport(replace: Boolean): SyncOutcome
}
