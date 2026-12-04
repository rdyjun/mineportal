package com.mineportal.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ChatGateTest {
    @Test
    fun blankIsEmptyAndTheLimitIncludes256() {
        assertEquals(ChatSend.Empty, classifyChat(" \t "))
        assertTrue(classifyChat("x".repeat(MAX_CHAT_CHARS)) is ChatSend.Sent)
        assertTrue(classifyChat("x".repeat(MAX_CHAT_CHARS + 1)) is ChatSend.TooLong)
    }
}
