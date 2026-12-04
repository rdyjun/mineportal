package com.mineportal.shell

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import java.awt.Desktop
import java.net.URI
import java.nio.file.Path

fun main() {
    val dir =
        Path.of(
            System.getProperty(
                "mineportal.dataDir",
                Path.of(System.getProperty("user.home"), ".mineportal").toString(),
            ),
        )
    val port =
        JvmPlayPort.device(dir) { url ->
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().browse(URI(url))
            }
        }
    application {
        Window(onCloseRequest = ::exitApplication, title = "마인포탈 · MinePortal") {
            PlayScreen(port)
        }
    }
}
