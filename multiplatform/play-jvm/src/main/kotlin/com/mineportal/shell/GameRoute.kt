package com.mineportal.shell

import java.net.URI

/**
 * Game sockets stay on this device. The MinePortal API host is for login and list sync only, so a
 * Minecraft endpoint that is that host is rejected before any socket opens.
 */
object GameRoute {
    fun apiHost(websocketUrl: String): String {
        val host = URI.create(websocketUrl).host
        return if (host.isNullOrBlank()) "mineportal.kr" else host
    }

    fun usesBackend(host: String, apiHost: String): Boolean = host.equals(apiHost, ignoreCase = true)
}
