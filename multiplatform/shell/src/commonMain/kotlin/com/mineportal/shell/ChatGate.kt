package com.mineportal.shell

/** Same limit as the desktop model and the phone protocol. */
const val MAX_CHAT_CHARS = 256

fun classifyChat(raw: String): ChatSend {
    val text = raw.trim()
    return when {
        text.isEmpty() -> ChatSend.Empty
        text.length > MAX_CHAT_CHARS -> ChatSend.TooLong
        else -> ChatSend.Sent
    }
}
