package com.mineportal.shell

import com.mineportal.play.DirectConnector

/** Drops a connect call that would open the Minecraft socket against the API host. */
class GuardedConnector(
    private val apiHost: String,
    private val delegate: DirectConnector,
) : DirectConnector {
    override fun connect(
        serverId: String,
        host: String,
        port: Int,
        listener: DirectConnector.Listener,
    ) {
        if (GameRoute.usesBackend(host, apiHost)) {
            listener.disconnected("게임 접속은 이 기기에서 바로 열어야 해요")
            return
        }
        delegate.connect(serverId, host, port, listener)
    }

    override fun disconnect(serverId: String) {
        delegate.disconnect(serverId)
    }

    override fun disconnectAll() {
        delegate.disconnectAll()
    }

    override fun chat(
        serverId: String,
        message: String,
    ) {
        delegate.chat(serverId, message)
    }
}
