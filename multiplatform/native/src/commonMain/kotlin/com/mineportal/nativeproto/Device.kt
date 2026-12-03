package com.mineportal.nativeproto

/** One saved or demo server on the phone. */
data class DeviceServer(
    val id: String,
    val label: String,
    val host: String,
    val port: Int,
    val version: String,
    val demo: Boolean,
    var status: String = "idle",
    var connected: Boolean = false,
    var chat: List<String> = emptyList(),
)

data class SyncCall(val method: String, val path: String, val body: String?)

enum class DevicePlace { HOME, TRIAL, MULTI }

/**
 * The iOS list, login gate, and direct-connect rule. Minecraft bytes never go to the API host.
 * Sync bodies are names and addresses only.
 */
class DevicePlay(
    private val session: NativeSession,
    private val sync: (SyncCall) -> String,
    private val onLogin: () -> Unit = {},
    private val onPair: (String) -> Unit = {},
    demos: String = DEFAULT_DEMOS,
    idSource: (() -> String)? = null,
    private val store: ServerStore? = null,
) {
    private var sequence = 0
    private val ids: () -> String = idSource ?: { "server-${sequence++}" }
    private val demoServers = parseDemos(demos)
    private val saved = ArrayList<DeviceServer>()
    var onDeviceToken: (String?) -> Unit = {}

    init {
        store?.load()?.forEach { row ->
            saved.add(DeviceServer(row.id, row.label, row.host, row.port, row.version, false))
        }
    }
    var place = DevicePlace.HOME
        private set
    var signedIn = false
        private set
    var loginGate = false
        private set
    var accountName: String? = null
        private set
    var profile: Profile? = null
        private set
    var notice: String? = null
        private set
    var deviceToken: String? = null
        private set
    var layout = 1
        private set
    var narrow = false
    var focused = 0
    var syncCode: String? = null
        private set
    var pendingImport: List<DeviceServer>? = null
        private set
    private val slots = ArrayList<String?>()
    private var dials = 0

    val dialCount: Int get() = dials

    fun servers(): List<DeviceServer> =
        when (place) {
            DevicePlace.HOME -> emptyList()
            DevicePlace.TRIAL -> demoServers
            DevicePlace.MULTI -> if (loginGate) emptyList() else saved
        }

    fun showHome() {
        place = DevicePlace.HOME
        loginGate = false
        notice = null
    }

    fun enterTrial() {
        place = DevicePlace.TRIAL
        loginGate = false
        notice = null
    }

    fun enterMulti() {
        notice = null
        if (!signedIn) {
            place = DevicePlace.MULTI
            loginGate = true
            return
        }
        place = DevicePlace.MULTI
        loginGate = false
    }

    fun requestLogin() {
        onLogin()
    }

    fun signIn(next: Profile) {
        profile = next
        accountName = next.name
        signedIn = true
        if (loginGate) {
            loginGate = false
            place = DevicePlace.MULTI
        }
    }

    fun signOut() {
        profile = null
        accountName = null
        signedIn = false
        if (place == DevicePlace.MULTI) {
            place = DevicePlace.HOME
            loginGate = false
        }
        active?.close()
        active = null
        activeId = null
        (demoServers + saved).forEach { it.connected = false }
    }

    fun pair(code: String) {
        val trimmed = code.trim()
        if (trimmed.isEmpty()) {
            return
        }
        onPair(trimmed)
    }

    fun applyBackend(json: String) {
        when (val event = interpretBackend(json)) {
            is BackendEvent.Token -> signIn(event.profile)
            is BackendEvent.Paired -> {
                deviceToken = event.deviceToken
                onDeviceToken(event.deviceToken)
            }
            BackendEvent.Cleared -> signOut()
            BackendEvent.Unpaired -> {
                signOut()
                deviceToken = null
                onDeviceToken(null)
            }
            BackendEvent.Ignored -> Unit
        }
    }

    fun rename(serverId: String, label: String): String? {
        val server = saved.firstOrNull { it.id == serverId } ?: return "invalid"
        val clean = label.trim()
        if (clean.isEmpty() || clean.length > 259) {
            return "invalid"
        }
        val index = saved.indexOf(server)
        saved[index] = server.copy(label = clean)
        persist()
        return null
    }

    fun remove(serverId: String): String? {
        val server = saved.firstOrNull { it.id == serverId } ?: return "invalid"
        saved.remove(server)
        if (activeId == serverId) {
            active?.close()
            active = null
            activeId = null
        }
        persist()
        return null
    }

    fun addServer(address: String, version: String = "auto"): String? {
        val parsed = parseAddress(address) ?: return "invalid"
        if (checked(parsed.host, parsed.port) == null) {
            return "invalid"
        }
        val resolved = version.trim().ifBlank { "auto" }
        if (resolved.length > 32 || !resolved.matches(Regex("[A-Za-z0-9._+-]+"))) {
            return "invalid"
        }
        if (saved.any { it.host.equals(parsed.host, ignoreCase = true) && it.port == parsed.port }) {
            return "duplicate"
        }
        saved.add(
            DeviceServer(
                ids(),
                "${parsed.host}:${parsed.port}",
                parsed.host,
                parsed.port,
                resolved,
                false,
            ),
        )
        persist()
        return null
    }

    fun connect(serverId: String) {
        val server = (demoServers + saved).firstOrNull { it.id == serverId } ?: return
        val account = profile
        if (account == null || account.accessToken.isBlank()) {
            server.status = "Microsoft 로그인이 필요해요"
            return
        }
        if (server.host.equals("mineportal.kr", ignoreCase = true)) {
            server.status = "게임 접속은 이 기기에서 바로 열어야 해요"
            return
        }
        dials++
        try {
            val play = session.connect(server.host, server.port, account)
            if (!signedIn) {
                play.close()
                server.connected = false
                server.status = "idle"
                return
            }
            active?.close()
            (demoServers + saved).forEach { other ->
                if (other.id != server.id && other.connected) {
                    other.connected = false
                    other.status = "idle"
                }
            }
            server.connected = true
            server.status = "play"
            active = play
            activeId = server.id
        } catch (failure: ProtocolException) {
            server.connected = false
            server.status = failure.message ?: "연결하지 못했어요"
        }
    }

    fun disconnect(serverId: String) {
        val server = (demoServers + saved).firstOrNull { it.id == serverId } ?: return
        if (activeId == serverId) {
            active?.close()
            active = null
            activeId = null
        }
        server.connected = false
        server.status = "idle"
    }

    fun slots(): List<String?> = slots.toList()

    fun isConnected(serverId: String): Boolean =
        (demoServers + saved).any { it.id == serverId && it.connected }

    fun note(message: String?) {
        notice = message
    }

    fun sendChat(serverId: String, text: String): ChatResult {
        if (activeId != serverId || active == null) {
            throw ProtocolException("아직 플레이가 아니에요")
        }
        return active!!.sendChat(text)
    }

    fun poll() {
        val play = active ?: return
        try {
            play.poll()
        } catch (failure: ProtocolException) {
            play.close()
            val server = (demoServers + saved).firstOrNull { it.id == activeId }
            server?.connected = false
            server?.status = failure.message ?: "연결이 끊겼어요"
            active = null
            activeId = null
            return
        }
        val server = (demoServers + saved).firstOrNull { it.id == activeId } ?: return
        server.chat = play.lines.toList()
        play.disconnectReason?.let {
            server.connected = false
            server.status = it
            active = null
            activeId = null
        }
    }

    private var requestedLayout = 1

    fun setLayout(count: Int) {
        requestedLayout = count
        applyLayout()
    }

    fun updateNarrow(value: Boolean) {
        narrow = value
        applyLayout()
    }

    private fun applyLayout() {
        layout = if (narrow || (requestedLayout != 2 && requestedLayout != 4)) 1 else requestedLayout
        while (slots.size < layout) {
            slots.add(null)
        }
        while (slots.size > layout) {
            slots.removeAt(slots.lastIndex)
        }
    }

    fun choose(serverId: String) {
        while (slots.size < layout) {
            slots.add(null)
        }
        if (focused in slots.indices) {
            slots[focused] = serverId
        }
    }

    fun slotAt(index: Int): String? = slots.getOrNull(index)

    fun upload(): SyncCall? {
        if (saved.isEmpty()) {
            notice = "올릴 서버가 없어요"
            return null
        }
        val call = uploadCall(saved.map { SyncRow(it.label, it.host, it.port, it.version) })
        val response = sync(call)
        syncCode = jsonField(response, "code")
        return call
    }

    fun download(code: String): Boolean {
        val call = downloadCall(code)
        if (call == null) {
            pendingImport = null
            notice = "코드 형식이 아니에요"
            return false
        }
        val response = sync(call)
        if (response.contains("\"error\"")) {
            pendingImport = null
            notice = "코드를 찾을 수 없어요"
            return false
        }
        pendingImport = rowsOf(response).map { DeviceServer(ids(), it.label, it.host, it.port, it.version, false) }
        if (pendingImport.isNullOrEmpty()) {
            pendingImport = null
            notice = "가져온 목록에 쓸 수 있는 서버가 없어요"
            return false
        }
        return true
    }

    fun applyImport(replace: Boolean) {
        val incoming = pendingImport ?: return
        if (replace) {
            saved.clear()
        }
        for (row in incoming) {
            if (saved.none { it.host.equals(row.host, ignoreCase = true) && it.port == row.port }) {
                saved.add(row)
            }
        }
        pendingImport = null
        persist()
    }

    fun restoreDevice(token: String) {
        deviceToken = token
    }

    private fun persist() {
        store?.save(saved.map { StoredServer(it.id, it.label, it.host, it.port, it.version) })
    }

    private var active: PlayChannel? = null
    private var activeId: String? = null
}

internal data class ParsedAddress(val host: String, val port: Int)

internal fun parseAddress(raw: String?): ParsedAddress? {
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

internal fun checked(host: String, port: Int): String? {
    if (port !in 1..65535) {
        return null
    }
    if (host.isEmpty() || host.length > 253 || !host.matches(Regex("[A-Za-z0-9._-]+"))) {
        return null
    }
    if (host.startsWith(".") || host.endsWith(".")) {
        return null
    }
    return host
}

data class SyncRow(val label: String, val host: String, val port: Int, val version: String)

fun uploadCall(rows: List<SyncRow>): SyncCall {
    require(rows.isNotEmpty())
    val body =
        buildString {
            append("{\"servers\":[")
            rows.forEachIndexed { index, row ->
                if (index > 0) {
                    append(',')
                }
                append("{\"label\":")
                append(jsonString(row.label))
                append(",\"host\":")
                append(jsonString(row.host))
                append(",\"port\":")
                append(row.port)
                append(",\"version\":")
                append(jsonString(row.version))
                append('}')
            }
            append("]}")
        }
    return SyncCall("POST", "/api/server-lists", body)
}

fun downloadCall(code: String): SyncCall? {
    val canonical = shareCanonical(code) ?: return null
    return SyncCall("GET", "/api/server-lists/${shareFormat(canonical)}", null)
}

internal fun shareCanonical(typed: String?): String? {
    if (typed == null) {
        return null
    }
    val alphabet = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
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
        if (upper !in alphabet) {
            return null
        }
        builder.append(upper)
        if (builder.length > 12) {
            return null
        }
    }
    return if (builder.length == 12) builder.toString() else null
}

internal fun shareFormat(canonical: String): String =
    canonical.substring(0, 4) + "-" + canonical.substring(4, 8) + "-" + canonical.substring(8, 12)

sealed interface BackendEvent {
    data class Token(val profile: Profile) : BackendEvent

    data class Paired(val deviceToken: String) : BackendEvent

    data object Cleared : BackendEvent

    data object Unpaired : BackendEvent

    data object Ignored : BackendEvent
}

fun interpretBackend(json: String): BackendEvent {
    val type = jsonField(json, "type") ?: return BackendEvent.Ignored
    return when (type) {
        "token" -> {
            val name = jsonField(json, "name") ?: return BackendEvent.Ignored
            val id = jsonField(json, "uuid") ?: return BackendEvent.Ignored
            val token = jsonField(json, "accessToken") ?: return BackendEvent.Ignored
            if (token.isBlank()) {
                return BackendEvent.Ignored
            }
            BackendEvent.Token(Profile(name, id, token))
        }
        "paired" -> jsonField(json, "deviceToken")?.let { BackendEvent.Paired(it) } ?: BackendEvent.Ignored
        "clear-account" -> BackendEvent.Cleared
        "unpaired" -> BackendEvent.Unpaired
        else -> BackendEvent.Ignored
    }
}

fun resumeMessage(deviceToken: String): String? {
    val trimmed = deviceToken.trim()
    if (trimmed.isEmpty()) {
        return null
    }
    return """{"type":"resume","deviceToken":${jsonString(trimmed)}}"""
}

fun pairMessage(code: String): String? {
    val trimmed = code.trim()
    if (trimmed.isEmpty()) {
        return null
    }
    return """{"type":"pair","code":${jsonString(trimmed.uppercase())}}"""
}

internal fun jsonField(json: String, name: String): String? {
    val key = "\"$name\""
    val at = json.indexOf(key)
    if (at < 0) {
        return null
    }
    var index = at + key.length
    while (index < json.length && json[index].isWhitespace()) {
        index++
    }
    if (index >= json.length || json[index] != ':') {
        return null
    }
    index++
    while (index < json.length && json[index].isWhitespace()) {
        index++
    }
    if (index >= json.length) {
        return null
    }
    if (json[index] == '"') {
        val out = StringBuilder()
        index++
        while (index < json.length) {
            val symbol = json[index++]
            if (symbol == '\\' && index < json.length) {
                out.append(json[index++])
            } else if (symbol == '"') {
                return out.toString()
            } else {
                out.append(symbol)
            }
        }
        return null
    }
    val start = index
    while (index < json.length && json[index] != ',' && json[index] != '}') {
        index++
    }
    return json.substring(start, index).trim()
}

internal fun rowsOf(json: String): List<SyncRow> {
    val rows = ArrayList<SyncRow>()
    var cursor = 0
    while (true) {
        val at = json.indexOf("\"host\"", cursor)
        if (at < 0) {
            return rows
        }
        val objectStart = json.lastIndexOf('{', at)
        val objectEnd = json.indexOf('}', at)
        if (objectStart < 0 || objectEnd < 0) {
            return rows
        }
        val slice = json.substring(objectStart, objectEnd + 1)
        val host = jsonField(slice, "host")
        val port = jsonField(slice, "port")?.toIntOrNull()
        val label = jsonField(slice, "label").orEmpty()
        val version = jsonField(slice, "version").orEmpty().ifBlank { "auto" }
        if (host != null && port != null && checked(host, port) != null) {
            rows.add(SyncRow(label.ifBlank { "$host:$port" }, host, port, version))
        }
        cursor = objectEnd + 1
    }
}

private const val DEFAULT_DEMOS =
    "plaza=demo-mc:25565,survival=demo-mc:25566,wild=demo-mc:25567,minigame=demo-mc:25568"

private val DEMO_LABELS =
    mapOf("plaza" to "광장", "survival" to "생존", "wild" to "야생", "minigame" to "미니게임")

data class StoredServer(val id: String, val label: String, val host: String, val port: Int, val version: String)

interface ServerStore {
    fun load(): List<StoredServer>

    fun save(rows: List<StoredServer>)
}

fun encodeStored(rows: List<StoredServer>): String =
    buildString {
        append('[')
        rows.forEachIndexed { index, row ->
            if (index > 0) {
                append(',')
            }
            append("{\"id\":")
            append(jsonString(row.id))
            append(",\"label\":")
            append(jsonString(row.label))
            append(",\"host\":")
            append(jsonString(row.host))
            append(",\"port\":")
            append(row.port)
            append(",\"version\":")
            append(jsonString(row.version))
            append('}')
        }
        append(']')
    }

fun decodeStored(json: String): List<StoredServer> {
    val rows = ArrayList<StoredServer>()
    var cursor = 0
    while (true) {
        val start = json.indexOf('{', cursor)
        if (start < 0) {
            return rows
        }
        val end = json.indexOf('}', start)
        if (end < 0) {
            return rows
        }
        val slice = json.substring(start, end + 1)
        val id = jsonField(slice, "id")
        val host = jsonField(slice, "host")
        val port = jsonField(slice, "port")?.toIntOrNull()
        if (id != null && id.isNotBlank() && host != null && port != null && checked(host, port) != null) {
            val label = jsonField(slice, "label").orEmpty().ifBlank { "$host:$port" }
            val version = jsonField(slice, "version").orEmpty().ifBlank { "auto" }
            rows.add(StoredServer(id, label, host, port, version))
        }
        cursor = end + 1
    }
}

fun launchPairCode(argument: String?): String? {
    if (argument.isNullOrBlank()) {
        return null
    }
    val scheme = argument.substringBefore(':')
    if (!scheme.equals("mineportal", ignoreCase = true)) {
        return null
    }
    val query = argument.substringAfter('?', missingDelimiterValue = "")
    if (query.isEmpty()) {
        return null
    }
    for (pair in query.split('&')) {
        val eq = pair.indexOf('=')
        if (eq > 0 && pair.substring(0, eq) == "code") {
            val code = pair.substring(eq + 1).trim()
            return code.uppercase().ifBlank { null }
        }
    }
    return null
}

internal fun parseDemos(raw: String): List<DeviceServer> {
    val servers = ArrayList<DeviceServer>()
    for (part in raw.split(',')) {
        val item = part.trim()
        val equals = item.indexOf('=')
        if (equals <= 0) {
            continue
        }
        val key = item.substring(0, equals).trim()
        val label = DEMO_LABELS[key] ?: continue
        val address = parseAddress(item.substring(equals + 1)) ?: continue
        servers.add(DeviceServer(key, label, address.host, address.port, "auto", true))
    }
    return servers
}
