package com.mineportal.shell

import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

fun MainViewController(): UIViewController {
    val port = IosPlayPort.start()
    return ComposeUIViewController { PlayScreen(port) }
}
