package com.mineportal.nativeproto

/** Same chat cap as {@code com.mineportal.play.PlayLimits#MAX_CHAT}. */
const val MAX_CHAT = 256

/** Same share upload cap as {@code ServerListMerge.MAX_SHARED_SERVERS}. A device list is not capped. */
const val MAX_SHARED_SERVERS = 40

/** Same host and version limits as {@code ServerListMerge}. */
const val MAX_HOST_CHARS = 253

const val MAX_VERSION_CHARS = 32

const val SHARE_ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

data class ParsedAddress(val host: String, val port: Int)

fun chatDecision(raw: String): ChatResult {
    val text = raw.trim()
    return when {
        text.isEmpty() -> ChatResult.EMPTY
        text.length > MAX_CHAT -> ChatResult.TOO_LONG
        else -> ChatResult.SENT
    }
}

fun acceptedVersion(version: String): String? {
    val resolved = version.trim().ifBlank { "auto" }
    if (resolved.length > MAX_VERSION_CHARS || !resolved.matches(Regex("[A-Za-z0-9._+-]+"))) {
        return null
    }
    return resolved
}

fun parseAddress(raw: String?): ParsedAddress? {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) {
        return null
    }
    val split = text.lastIndexOf(':')
    if (split <= 0) {
        return checked(text, 25565)?.let { ParsedAddress(it, 25565) }
    }
    val suffix = text.substring(split + 1).trim()
    if (suffix.isEmpty() || suffix.any { !it.isDigit() }) {
        return null
    }
    val port = suffix.toIntOrNull() ?: return null
    val host = text.substring(0, split).trim()
    return checked(host, port)?.let { ParsedAddress(it, port) }
}

fun shareCanonical(typed: String?): String? {
    if (typed == null) {
        return null
    }
    val builder = StringBuilder()
    for (symbol in typed) {
        var upper = symbol.uppercaseChar()
        if (upper == '-' || upper == ' ' || upper == '\t') {
            continue
        }
        if (upper == 'I' || upper == 'L') {
            upper = '1'
        } else if (upper == 'O') {
            upper = '0'
        }
        if (upper !in SHARE_ALPHABET) {
            return null
        }
        builder.append(upper)
        if (builder.length > 12) {
            return null
        }
    }
    return if (builder.length == 12) builder.toString() else null
}

fun shareFormat(canonical: String): String =
    canonical.substring(0, 4) + "-" + canonical.substring(4, 8) + "-" + canonical.substring(8, 12)

internal fun checked(host: String, port: Int): String? {
    if (port !in 1..65535) {
        return null
    }
    if (host.isEmpty() || host.length > MAX_HOST_CHARS || !host.matches(Regex("[A-Za-z0-9._-]+"))) {
        return null
    }
    if (host.startsWith(".") || host.endsWith(".")) {
        return null
    }
    return host
}
