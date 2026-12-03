package com.mineportal.shell

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import kotlinx.coroutines.flow.StateFlow
import org.junit.jupiter.api.Test

@OptIn(ExperimentalTestApi::class)
class PlayScreenTest {
    @Test
    fun trialButtonOpensTheDemoList() =
        runComposeUiTest {
            val port = FakePort()
            setContent { PlayScreen(port) }
            onAllNodesWithText("체험하기")[0].performClick()
            waitForIdle()
            assertEquals(Place.TRIAL, port.snapshot.value.place)
            onNodeWithText("광장").assertIsDisplayed()
        }

    @Test
    fun multiWithoutLoginDoesNotShowSavedServers() =
        runComposeUiTest {
            val port = FakePort()
            setContent { PlayScreen(port) }
            onAllNodesWithText("멀티")[0].performClick()
            waitForIdle()
            assertTrue(port.snapshot.value.loginGate)
            onNodeWithText("멀티는 로그인이 필요해요").assertIsDisplayed()
            onAllNodesWithText("play.example").assertCountEquals(0)
        }

    @Test
    fun captureHomeGateAndTrial() =
        runComposeUiTest {
            val port = FakePort()
            setContent { PlayScreen(port) }
            waitForIdle()
            save(onRoot().captureToImage(), "compose-home.png")
            onAllNodesWithText("멀티")[0].performClick()
            waitForIdle()
            onNodeWithText("멀티는 로그인이 필요해요").assertIsDisplayed()
            save(onRoot().captureToImage(), "compose-login-gate.png")
            onNodeWithText("홈").performClick()
            waitForIdle()
            onAllNodesWithText("체험하기")[0].performClick()
            waitForIdle()
            onNodeWithText("광장").assertIsDisplayed()
            save(onRoot().captureToImage(), "compose-trial.png")
        }
}

private fun save(image: ImageBitmap, name: String) {
    val pixels = image.toPixelMap()
    val buffered = BufferedImage(pixels.width, pixels.height, BufferedImage.TYPE_INT_ARGB)
    for (y in 0 until pixels.height) {
        for (x in 0 until pixels.width) {
            val color = pixels[x, y]
            val argb =
                ((color.alpha * 255).toInt().coerceIn(0, 255) shl 24) or
                    ((color.red * 255).toInt().coerceIn(0, 255) shl 16) or
                    ((color.green * 255).toInt().coerceIn(0, 255) shl 8) or
                    (color.blue * 255).toInt().coerceIn(0, 255)
            buffered.setRGB(x, y, argb)
        }
    }
    val dir = Path.of("/opt/cursor/artifacts")
    Files.createDirectories(dir)
    ImageIO.write(buffered, "png", dir.resolve(name).toFile())
}

private class FakePort : PlayPort {
    private val state =
        MutableStateFlow(
            PlaySnapshot(
                place = Place.HOME,
                signedIn = false,
                loginGate = false,
                accountName = null,
                servers = emptyList(),
                slots = listOf(null),
                layout = 1,
                focused = 0,
                notice = null,
                syncCode = null,
                syncNote = null,
                importReady = false,
            ),
        )
    override val snapshot: StateFlow<PlaySnapshot> = state

    override fun showHome() {
        state.value = state.value.copy(place = Place.HOME, loginGate = false, servers = emptyList())
    }

    override fun enterTrial() {
        state.value =
            state.value.copy(
                place = Place.TRIAL,
                loginGate = false,
                servers =
                    listOf(
                        ServerRow(
                            id = "plaza",
                            label = "광장",
                            host = "127.0.0.1",
                            port = 25565,
                            version = "auto",
                            demo = true,
                            status = "idle",
                            connected = false,
                            onlineKnown = false,
                            online = false,
                            unread = 0,
                            lines = emptyList(),
                        ),
                    ),
            )
    }

    override fun enterMulti() {
        state.value = state.value.copy(place = Place.HOME, loginGate = true, servers = emptyList())
    }

    override fun requestLogin() {}

    override fun pair(code: String) {}

    override fun signIn(name: String?) {}

    override fun signOut() {}

    override fun connect(serverId: String) {}

    override fun disconnect(serverId: String) {}

    override fun sendChat(
        serverId: String,
        message: String,
    ) = ChatSend.Empty

    override fun addServer(
        address: String,
        version: String,
    ) = ListChange.Rejected("no")

    override fun rename(
        serverId: String,
        label: String,
    ) = ListChange.Rejected("no")

    override fun remove(serverId: String) = ListChange.Rejected("no")

    override fun setLayout(count: Int) {}

    override fun setNarrow(narrow: Boolean) {}

    override fun focus(index: Int) {}

    override fun choose(serverId: String) {}

    override suspend fun uploadList() = SyncOutcome.Failed("no")

    override suspend fun downloadList(code: String) = SyncOutcome.Failed("no")

    override suspend fun applyImport(replace: Boolean) = SyncOutcome.Failed("no")
}
