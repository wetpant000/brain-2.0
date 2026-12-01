package com.pendant.mcp

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.ui.platform.LocalContext
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

private val suggestions = listOf(
    "What did I spend today?", "What's on my calendar?", "How many calories did I eat today?",
    "What's waiting for my approval?", "What did I spend this week?",
)

/** "Ask Pendant": questions about your own captured activity, answered by your Home Hub. */
@Composable
fun ChatScreen(vm: AppVm, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    var input by rememberSaveable { mutableStateOf("") }
    val list = rememberLazyListState()
    val busy = vm.chat.any { it.pending }
    val context = LocalContext.current
    var micDenied by remember { mutableStateOf(false) }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.startVoice() else micDenied = true
    }
    LaunchedEffect(vm.chat.size, vm.chat.lastOrNull()?.text) {
        if (vm.chat.isNotEmpty()) list.animateScrollToItem(vm.chat.lastIndex)
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding()) {
        Row(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(pc.sunTop, pc.sunBottom))).statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = pc.ink) }
            PendantArt(Modifier.size(40.dp, 40.dp))
            Spacer(Modifier.width(10.dp))
            Column {
                Text("Ask Pendant", style = MaterialTheme.typography.titleLarge, color = pc.ink)
                Text("Answers from your own Home Hub", style = MaterialTheme.typography.labelMedium, color = pc.ink.copy(alpha = 0.75f))
            }
        }
        LazyColumn(
            Modifier.weight(1f), state = list,
            contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (vm.chat.isEmpty()) item { ChatIntro(onPick = { vm.ask(it) }) }
            if (micDenied) item {
                Text("Microphone permission is off. Allow it in Settings to ask by voice, or type your question.",
                    style = MaterialTheme.typography.bodyMedium, color = pc.bad)
            }
            items(vm.chat, key = { it.id + it.fromUser }) { m -> Bubble(m) }
        }
        if (vm.listening.value) {
            RecordingBar(vm.micLevel.value, onStop = { vm.stopVoice() }, onCancel = { vm.cancelVoice() })
        } else Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                input, { input = it }, Modifier.weight(1f), shape = CircleShape, maxLines = 3,
                placeholder = { Text("Ask about your day…") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (!busy) { vm.ask(input); input = "" } }),
                colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = pc.card, focusedContainerColor = pc.card,
                    unfocusedBorderColor = pc.outline),
            )
            Spacer(Modifier.width(8.dp))
            if (input.isBlank()) {  // nothing typed: the button records a voice question instead
                FilledIconButton(
                    onClick = {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) vm.startVoice()
                        else micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    enabled = !busy, modifier = Modifier.size(52.dp),
                ) { Icon(Icons.Default.Mic, "Ask by voice") }
            } else {
                FilledIconButton(
                    onClick = { vm.ask(input); input = "" }, enabled = !busy, modifier = Modifier.size(52.dp),
                ) { Icon(Icons.AutoMirrored.Filled.Send, "Send") }
            }
        }
    }
}

@Composable
private fun ChatIntro(onPick: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Ask about your day", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text("Spending, meals, events, tasks and notes your pendant captured.",
            style = MaterialTheme.typography.bodyMedium, color = pc.muted, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Lock, null, tint = pc.ok, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text("Type or tap the mic. Answered on your hub, never the cloud.", style = MaterialTheme.typography.labelMedium, color = pc.ok)
        }
        Spacer(Modifier.height(18.dp))
        suggestions.forEach { s ->
            Text(s, style = MaterialTheme.typography.titleMedium, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                .clip(CircleShape).background(pc.card).clickable { onPick(s) }.padding(horizontal = 18.dp, vertical = 14.dp))
        }
    }
}

@Composable
private fun Bubble(m: ChatMsg) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.fromUser) Arrangement.End else Arrangement.Start) {
        val shape = if (m.fromUser) RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp) else RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp)
        Box(
            Modifier.widthIn(max = 300.dp).clip(shape)
                .background(if (m.fromUser) MaterialTheme.colorScheme.primary else pc.card)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            if (m.pending && m.fromUser) Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Mic, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Transcribing…", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onPrimary)
            }
            else if (m.pending) ThinkingDots()
            else if (m.voice && m.fromUser) Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Mic, null, tint = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f), modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(m.text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onPrimary)
            }
            else Text(m.text, style = MaterialTheme.typography.bodyLarge,
                color = if (m.fromUser) MaterialTheme.colorScheme.onPrimary else pc.ink)
        }
    }
}

@Composable
private fun ThinkingDots() {
    val t = rememberInfiniteTransition(label = "dots")
    Row(verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { i ->
            val a by t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(500, delayMillis = i * 160), RepeatMode.Reverse), label = "d$i")
            Box(Modifier.padding(horizontal = 3.dp).size(8.dp).alpha(a).clip(CircleShape).background(pc.meal))
        }
        Spacer(Modifier.width(8.dp))
        Text("Checking your records…", style = MaterialTheme.typography.bodyMedium, color = pc.muted)
    }
}


/** Shown while a voice question is being recorded: a live level meter, Stop (send) and cancel. */
@Composable
private fun RecordingBar(level: Float, onStop: () -> Unit, onCancel: () -> Unit) {
    val t = rememberInfiniteTransition(label = "rec")
    val pulse by t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "pulse")
    Row(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onCancel) { Icon(Icons.Default.Close, "Cancel", tint = pc.muted) }
        Box(Modifier.size(12.dp).alpha(pulse).clip(CircleShape).background(pc.bad))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text("Listening…", style = MaterialTheme.typography.titleMedium, color = pc.ink)
            Text("Stops when you pause", style = MaterialTheme.typography.labelMedium, color = pc.muted)
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(28.dp)) {
            listOf(0.5f, 0.8f, 1f, 0.7f, 0.45f).forEach { k ->
                Box(Modifier.padding(horizontal = 2.dp).width(4.dp).fillMaxHeight((0.2f + 0.8f * level * k).coerceIn(0.15f, 1f))
                    .clip(CircleShape).background(pc.meal))
            }
        }
        Spacer(Modifier.width(10.dp))
        FilledIconButton(onClick = onStop, modifier = Modifier.size(48.dp)) { Icon(Icons.Default.Stop, "Stop and send") }
    }
}
