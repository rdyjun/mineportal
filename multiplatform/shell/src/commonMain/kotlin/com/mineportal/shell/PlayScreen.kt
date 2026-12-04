package com.mineportal.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val Ink = Color(0xFF111111)
private val CardInk = Color(0xFF1C1C1C)
private val Paper = Color(0xFFF5F5F5)

@Composable
fun PlayScreen(port: PlayPort, copy: PlayCopy = PlayCopy.Korean) {
    val snapshot by port.snapshot.collectAsState()
    Column(Modifier.fillMaxSize().background(Ink).padding(16.dp)) {
        Header(port, copy, snapshot)
        when {
            snapshot.loginGate -> Gate(port, copy)
            snapshot.place == Place.HOME -> Home(port, copy)
            else -> PlayBody(port, copy, snapshot)
        }
    }
}

@Composable
private fun Header(port: PlayPort, copy: PlayCopy, snapshot: PlaySnapshot) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(copy.app, color = Paper, fontSize = 20.sp, modifier = Modifier.padding(top = 8.dp))
        Button(onClick = port::showHome) { Text(copy.home) }
        Button(onClick = port::enterTrial) { Text(copy.trial) }
        Button(onClick = port::enterMulti) { Text(copy.multi) }
        Text(
            snapshot.accountName ?: copy.signedOut,
            color = Paper,
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}

@Composable
private fun Home(port: PlayPort, copy: PlayCopy) {
    Row(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        ModeCard(copy.trial, copy.trialBody, copy.enter, port::enterTrial, Modifier.weight(1f))
        ModeCard(copy.multi, copy.multiBody, copy.enter, port::enterMulti, Modifier.weight(1f))
    }
}

@Composable
private fun ModeCard(
    title: String,
    body: String,
    action: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier.widthIn(max = 360.dp)) {
        Column(Modifier.background(CardInk).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, color = Paper, fontSize = 18.sp)
            Text(body, color = Paper)
            Button(onClick = onClick) { Text(action) }
        }
    }
}

@Composable
private fun Gate(port: PlayPort, copy: PlayCopy) {
    Card(Modifier.padding(top = 24.dp).widthIn(max = 480.dp)) {
        Column(Modifier.background(CardInk).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(copy.gateTitle, color = Paper, fontSize = 18.sp)
            Text(copy.gateBody, color = Paper)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = port::requestLogin) { Text(copy.login) }
                Button(onClick = port::showHome) { Text(copy.backHome) }
            }
        }
    }
}

@Composable
private fun PlayBody(port: PlayPort, copy: PlayCopy, snapshot: PlaySnapshot) {
    var address by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<String?>(null) }
    var showSync by remember { mutableStateOf(false) }
    var chat by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(copy.layout, color = Paper, modifier = Modifier.padding(top = 10.dp))
            listOf(1, 2, 4).forEach { count ->
                Button(onClick = { port.setLayout(count) }) { Text(count.toString()) }
            }
            if (!snapshot.servers.any { it.demo } && snapshot.place == Place.MULTI) {
                Button(onClick = { showSync = true }) { Text(copy.sync) }
            }
        }
        if (snapshot.place == Place.MULTI) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text(copy.addressHint) },
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        if (port.addServer(address, "auto") is ListChange.Saved) {
                            address = ""
                        }
                    },
                ) {
                    Text(copy.save)
                }
            }
        }
        snapshot.notice?.let { Text(it, color = Color(0xFFFFB4A8)) }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(snapshot.servers, key = { it.id }) { row ->
                ServerCard(port, copy, row, pendingDelete == row.id, {
                    pendingDelete = if (pendingDelete == row.id) null else row.id
                })
            }
            items(snapshot.slots.size) { index ->
                val id = snapshot.slots[index]
                val row = snapshot.servers.firstOrNull { it.id == id }
                Text(
                    "${index + 1}. ${row?.label ?: copy.emptyPane}",
                    color = if (index == snapshot.focused) Color(0xFFBCDCFF) else Paper,
                )
            }
        }
        val focusedId = snapshot.slots.getOrNull(snapshot.focused)
        val focused = snapshot.servers.firstOrNull { it.id == focusedId }
        if (focused != null) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                focused.lines.forEach { line -> Text(line, color = Paper) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = chat,
                    onValueChange = { chat = it },
                    label = { Text(copy.chatHint) },
                    modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions =
                        KeyboardActions(
                            onSend = {
                                if (port.sendChat(focused.id, chat) is ChatSend.Sent) {
                                    chat = ""
                                }
                            },
                        ),
                )
                Button(
                    onClick = {
                        if (port.sendChat(focused.id, chat) is ChatSend.Sent) {
                            chat = ""
                        }
                    },
                ) {
                    Text(copy.send)
                }
            }
        }
        if (showSync && snapshot.place == Place.MULTI) {
            SyncCard(port, copy, snapshot, scope) { showSync = false }
        }
    }
}

@Composable
private fun ServerCard(
    port: PlayPort,
    copy: PlayCopy,
    row: ServerRow,
    confirming: Boolean,
    onDelete: () -> Unit,
) {
    var label by remember(row.id, row.label) { mutableStateOf(row.label) }
    Card {
        Column(Modifier.background(CardInk).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(row.label, color = Paper)
            Text("${row.host}:${row.port}", color = Paper, fontSize = 12.sp)
            val presence =
                when {
                    row.connected -> row.status
                    !row.onlineKnown -> if (row.status == "idle") copy.waiting else row.status
                    row.online -> copy.online
                    else -> copy.offline
                }
            Text(presence + if (row.unread > 0) " · ${row.unread}" else "", color = Paper, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { port.choose(row.id) }) { Text(copy.openPane) }
                if (row.connected) {
                    Button(onClick = { port.disconnect(row.id) }) { Text(copy.disconnect) }
                } else {
                    Button(onClick = { port.connect(row.id) }) { Text(copy.connect) }
                }
                if (!row.demo) {
                    Button(onClick = onDelete) { Text(if (confirming) copy.confirmRemove else copy.remove) }
                }
            }
            if (!row.demo && confirming) {
                Button(onClick = { port.remove(row.id) }) { Text(copy.confirmRemove) }
            }
            if (!row.demo) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = label, onValueChange = { label = it }, modifier = Modifier.weight(1f))
                    Button(onClick = { port.rename(row.id, label) }) { Text(copy.rename) }
                }
            }
        }
    }
}

@Composable
private fun SyncCard(
    port: PlayPort,
    copy: PlayCopy,
    snapshot: PlaySnapshot,
    scope: kotlinx.coroutines.CoroutineScope,
    onClose: () -> Unit,
) {
    var code by remember { mutableStateOf("") }
    Card {
        Column(Modifier.background(CardInk).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(copy.syncTitle, color = Paper, fontSize = 18.sp)
            Text(copy.syncBody, color = Paper)
            Button(onClick = { scope.launch { port.uploadList() } }) { Text(copy.createCode) }
            snapshot.syncCode?.let { Text(it, color = Paper) }
            snapshot.syncNote?.let { Text(it, color = Paper) }
            OutlinedTextField(
                value = code,
                onValueChange = { code = it },
                label = { Text(copy.importHint) },
            )
            Button(onClick = { scope.launch { port.downloadList(code) } }) { Text(copy.fetch) }
            if (snapshot.importReady) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { scope.launch { port.applyImport(false) } }) { Text(copy.merge) }
                    Button(onClick = { scope.launch { port.applyImport(true) } }) { Text(copy.replace) }
                }
            }
            Button(onClick = onClose) { Text(copy.close) }
        }
    }
}
