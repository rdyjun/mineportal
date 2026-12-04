package com.mineportal.shell

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import java.nio.file.Path

class MainActivity : ComponentActivity() {
    private val port by lazy {
        val dir: Path = filesDir.toPath()
        JvmPlayPort.device(dir) { url ->
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val narrow = resources.configuration.smallestScreenWidthDp < 600
        port.setNarrow(narrow)
        accept(intent)
        setContent {
            PlayScreen(port)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        accept(intent)
    }

    private fun accept(intent: Intent?) {
        val data = intent?.dataString ?: return
        port.acceptLaunch(data)
    }
}
