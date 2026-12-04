package com.mineportal.shell

import com.mineportal.nativeproto.ChatResult
import com.mineportal.nativeproto.MAX_CHAT
import com.mineportal.nativeproto.MAX_HOST_CHARS
import com.mineportal.nativeproto.MAX_SHARED_SERVERS
import com.mineportal.nativeproto.MAX_VERSION_CHARS
import com.mineportal.nativeproto.acceptedVersion
import com.mineportal.nativeproto.chatDecision
import com.mineportal.nativeproto.parseAddress
import com.mineportal.nativeproto.shareCanonical
import com.mineportal.play.PlayLimits
import com.mineportal.play.ServerAddress
import com.mineportal.play.ServerListMerge
import com.mineportal.play.ShareCode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class RulesAgreeTest {
    @Test
    fun chatLimitsAgreeOnTheInclusiveBoundary() {
        assertEquals(PlayLimits.MAX_CHAT, MAX_CHAT)
        assertEquals(MAX_CHAT, MAX_CHAT_CHARS)
        assertEquals(ServerListMerge.MAX_SHARED_SERVERS, MAX_SHARED_SERVERS)
        assertEquals(ServerListMerge.MAX_HOST, MAX_HOST_CHARS)
        assertEquals(ServerListMerge.MAX_VERSION, MAX_VERSION_CHARS)
        assertEquals(ChatResult.EMPTY, chatDecision("  "))
        assertEquals(ChatSend.Empty, classifyChat("  "))
        assertEquals(ChatResult.SENT, chatDecision("x".repeat(MAX_CHAT)))
        assertEquals(ChatSend.Sent, classifyChat("x".repeat(MAX_CHAT)))
        assertEquals(ChatResult.TOO_LONG, chatDecision("x".repeat(MAX_CHAT + 1)))
        assertEquals(ChatSend.TooLong, classifyChat("x".repeat(MAX_CHAT + 1)))
    }

    @Test
    fun shareCodesAgreeOnValidTextAndOnTextThatMustFail() {
        val samples =
            listOf(
                "ABCD-EFGH-JKM1",
                "iiii llll oooo",
                "short",
                "ABCD-EFGH-JKM1-EXTRA",
                null,
                "!!!!-!!!!-!!!!",
            )
        for (sample in samples) {
            assertEquals(ShareCode.canonical(sample), shareCanonical(sample), sample)
        }
    }

    @Test
    fun storedRowsAgreeOnAcceptedAndRejectedAddresses() {
        val samples =
            listOf(
                "play.example" to "auto",
                "sky.example:25570" to "1.21.1",
                "play.example:0" to "auto",
                "play.example:99999" to "auto",
                "https://evil.example" to "auto",
                "bad host" to "auto",
                "play.example" to "not a version",
                "  " to "auto",
            )
        for ((address, version) in samples) {
            val java = javaRow(address, version)
            val kotlin = kotlinRow(address, version)
            assertEquals(java?.host(), kotlin?.host, address)
            assertEquals(java?.port(), kotlin?.port, address)
            assertEquals(java?.version(), kotlin?.version, address)
            assertEquals(java?.label(), kotlin?.label, address)
            if (address.isBlank() || address.contains(' ') || address.contains('/')) {
                assertNull(kotlin, address)
            }
        }
    }
}

private data class KotlinRow(val label: String, val host: String, val port: Int, val version: String)

private fun javaRow(address: String, version: String): ServerListMerge.Entry? {
    val parsed = ServerAddress.parse(address) ?: return null
    val resolved = version.trim().ifBlank { "auto" }
    return ServerListMerge.checked(
        "${parsed.host()}:${parsed.port()}",
        parsed.host(),
        parsed.port(),
        resolved,
    )
}

private fun kotlinRow(address: String, version: String): KotlinRow? {
    val parsed = parseAddress(address) ?: return null
    val resolved = acceptedVersion(version) ?: return null
    return KotlinRow("${parsed.host}:${parsed.port}", parsed.host, parsed.port, resolved)
}
