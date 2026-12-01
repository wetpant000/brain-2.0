package com.pendant.mcp

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.filled.Lock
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
            items(vm.chat, key = { it.id + it.fromUser }) { m -> Bubble(m) }
        }
        Row(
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
            FilledIconButton(
                onClick = { vm.ask(input); input = "" }, enabled = input.isNotBlank() && !busy,
                modifier = Modifier.size(52.dp),
            ) { Icon(Icons.AutoMirrored.Filled.Send, "Send") }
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
            Text("Answered on your hub. Nothing goes to the cloud.", style = MaterialTheme.typography.labelMedium, color = pc.ok)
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
            if (m.pending) ThinkingDots()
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
