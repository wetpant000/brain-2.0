package com.pendant.mcp

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val pc @Composable get() = LocalPendantColors.current

/** Text colour for a button filled with a bright accent: white on light theme, near-black on dark. */
@Composable
internal fun onAccent(): Color = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) Color(0xFF0B1220) else Color.White
internal val zone: ZoneId get() = ZoneId.systemDefault()

// ============================== formatting ==============================

internal val timeFmt = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())
internal val shortDateFmt = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.getDefault())

internal fun dayLabel(d: LocalDate): String {
    val today = LocalDate.now()
    return when (d) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        today.minusDays(1) -> "Yesterday"
        else -> if (d.isAfter(today) && d.isBefore(today.plusDays(7))) d.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }
        else d.format(shortDateFmt)
    }
}

internal fun friendlyDateTime(iso: String): String = runCatching {
    val t = LocalDateTime.parse(iso)
    "${dayLabel(t.toLocalDate())} · ${t.toLocalTime().format(timeFmt)}"
}.getOrDefault(iso)

internal fun friendlyDate(iso: String): String = runCatching { dayLabel(LocalDate.parse(iso.take(10))) }.getOrDefault(iso)

internal fun localTs(ts: Double): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli((ts * 1000).toLong()), zone)

internal fun agoLabel(ts: Double): String {
    val mins = ((System.currentTimeMillis() / 1000.0 - ts) / 60).toLong()
    return when {
        mins < 1 -> "just now"
        mins < 60 -> "$mins min ago"
        mins < 24 * 60 -> "${mins / 60} h ago"
        else -> dayLabel(localTs(ts).toLocalDate())
    }
}

internal fun rupees(v: Double) = "₹" + if (v % 1.0 == 0.0) "%,.0f".format(v) else "%,.2f".format(v)

// ============================== tool styling ==============================

internal data class ToolStyle(val app: String, val icon: ImageVector, val color: Color)

@Composable
internal fun styleOf(tool: String): ToolStyle = when (tool) {
    "create_calendar_event" -> ToolStyle("Google Calendar", Icons.Default.Event, pc.calendar)
    "add_task" -> ToolStyle("Tasks", Icons.Default.Checklist, pc.task)
    "append_note" -> ToolStyle("Keep note", Icons.Default.EditNote, pc.note)
    "log_expense" -> ToolStyle("Expenses", Icons.Default.Receipt, pc.expense)
    "log_meal" -> ToolStyle("Meal", Icons.Default.Restaurant, pc.meal)
    else -> ToolStyle(tool, Icons.Default.Bolt, pc.muted)
}

internal fun Action.headline(): String = when (tool) {
    "create_calendar_event", "add_task" -> args.optString("title")
    "append_note" -> args.optString("title").ifBlank { args.optString("text") }
    "log_expense" -> args.optString("merchant").replace(" | ", ", ")
    "log_meal" -> mealItems().joinToString(", ") { it.replaceFirstChar { c -> c.uppercase() } }
    else -> tool
}

internal fun Action.doneLabel(): String = when (status) {
    "pending" -> "Waiting for you"
    "dismissed" -> "Dismissed"
    "failed" -> "Failed"
    else -> when (tool) {
        "create_calendar_event" -> "Added to calendar"
        "add_task" -> "Sent to Tasks"
        "append_note" -> "Saved"
        "log_expense" -> if (policy == "auto") "Auto-logged" else "Logged"
        "log_meal" -> "Meal logged"
        else -> "Done"
    }
}

// ============================== root ==============================

@Composable
fun PendantApp(vm: AppVm, onScan: (String) -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        when {
            !vm.paired.value || vm.repairing.value == "hub" -> PairingScreen(
                step = 1, icon = Icons.Default.Hub, title = "Connect your Home Hub",
                body = "Your AI runs on your own computer, not in the cloud. The phone and the hub must be on the same Wi-Fi.",
                steps = listOf("On the hub laptop run ./run-hub.sh", "A QR code appears in the terminal", "Tap the button below and scan it"),
                onCancel = if (vm.paired.value) ({ vm.repairing.value = null }) else null,
            ) { onScan("Scan the Home Hub QR code") }
            !vm.pendantPaired.value || vm.repairing.value == "pendant" -> PairingScreen(
                step = 2, icon = Icons.Default.Sensors, title = "Pair your Pendant",
                body = "Pendant messages are end-to-end encrypted with a key only your devices share.",
                steps = listOf("On the pendant laptop run ./pair-pendant.sh", "Scan the QR code it prints", "Start the pendant (Wokwi ▶ + ./run-pendant.sh)"),
                onCancel = if (vm.pendantPaired.value) ({ vm.repairing.value = null }) else null,
            ) { onScan("Scan the Pendant QR code") }
            else -> HomeScreen(vm)
        }
    }
}

// ============================== pairing ==============================

@Composable
fun PairingScreen(step: Int, icon: ImageVector, title: String, body: String, steps: List<String>,
                  onCancel: (() -> Unit)? = null, onScan: () -> Unit) {
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        Column(
            Modifier.fillMaxWidth().sunrise(pc.sunTop, pc.sunBottom, MaterialTheme.colorScheme.background, 64.dp).statusBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 16.dp)) {
                repeat(2) { i ->
                    Box(Modifier.height(6.dp).width(if (i + 1 == step) 28.dp else 14.dp).clip(CircleShape)
                        .background(pc.ink.copy(alpha = if (i + 1 <= step) 0.75f else 0.2f)))
                }
            }
            Image(painterResource(R.drawable.brain_logo), "brain-2.0", contentScale = ContentScale.Fit,
                modifier = Modifier.padding(top = 14.dp).size(150.dp, 136.dp).clip(RoundedCornerShape(22.dp)))
            PendantArt(Modifier.padding(top = 2.dp).size(130.dp, 100.dp))
            Spacer(Modifier.height(34.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = pc.meal, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("STEP $step OF 2", style = MaterialTheme.typography.labelSmall, color = pc.muted)
            }
            Spacer(Modifier.height(8.dp))
            Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(body, style = MaterialTheme.typography.bodyLarge, color = pc.muted, textAlign = TextAlign.Center)
            Spacer(Modifier.height(24.dp))
            steps.forEachIndexed { i, s ->
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(CircleShape).background(pc.card)
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(s, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Box(Modifier.size(26.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainer), contentAlignment = Alignment.Center) {
                        Text("${i + 1}", style = MaterialTheme.typography.labelMedium, color = pc.muted)
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Button(onClick = onScan, modifier = Modifier.fillMaxWidth().padding(bottom = if (onCancel == null) 16.dp else 4.dp).height(56.dp), shape = CircleShape) {
                Icon(Icons.Default.QrCodeScanner, null)
                Spacer(Modifier.width(10.dp))
                Text("Scan QR code", style = MaterialTheme.typography.labelLarge)
            }
            onCancel?.let {  // re-pairing: keep the current connection
                TextButton(onClick = it, modifier = Modifier.padding(bottom = 8.dp)) { Text("Keep current connection", color = pc.muted) }
            }
        }
    }
}

// ============================== home ==============================

internal enum class Tab(val label: String, val icon: ImageVector) {
    Actions("Actions", Icons.Default.TaskAlt), Memory("Memory", Icons.Default.History),
    Expenses("Expenses", Icons.Default.AccountBalanceWallet), Quests("Quests", Icons.Default.EmojiEvents),
    Insights("Insights", Icons.Default.Insights), Vault("Vault", Icons.Default.Shield),
}

@Composable
fun HomeScreen(vm: AppVm, startTab: Int = 0) {
    var tab by rememberSaveable { mutableIntStateOf(startTab) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm.toast.value) {
        vm.toast.value?.let { snackbar.showSnackbar(it); vm.toast.value = null }
    }
    val pending = vm.actions.count { it.status == "pending" }
    if (vm.chatOpen.value) {
        ChatScreen(vm) { vm.chatOpen.value = false }
        return
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (Tab.entries[tab] !in setOf(Tab.Vault, Tab.Quests)) ExtendedFloatingActionButton(
                onClick = { vm.chatOpen.value = true }, shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
                icon = { Icon(Icons.Default.AutoAwesome, null) }, text = { Text("Ask", style = MaterialTheme.typography.labelLarge) },
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 0.dp) {
                Tab.entries.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i, onClick = { tab = i }, label = { Text(t.label) },
                        colors = NavigationBarItemDefaults.colors(
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedIconColor = pc.ink, selectedTextColor = pc.ink,
                            unselectedIconColor = pc.muted, unselectedTextColor = pc.muted,
                        ),
                        icon = {
                            BadgedBox(badge = { if (t == Tab.Actions && pending > 0) Badge { Text("$pending") } }) { Icon(t.icon, t.label) }
                        },
                    )
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Header(vm, if (tab == 0) null else Tab.entries[tab].label)
            when (Tab.entries[tab]) {
                Tab.Actions -> ActionsTab(vm)
                Tab.Memory -> MemoryTab(vm)
                Tab.Expenses -> ExpensesTab(vm)
                Tab.Quests -> QuestsTab(vm)
                Tab.Insights -> InsightsTab(vm)
                Tab.Vault -> VaultTab(vm)
            }
        }
    }
}

@Composable
internal fun Header(vm: AppVm, title: String?) {
    val hour = LocalTime.now().hour
    val greeting = when (hour) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; else -> "Good evening" }
    val subtitle = when {
        vm.killSwitch.value -> "Kill-switch is on. Mic and camera are off."
        vm.pendantOnline.value -> "Your pendant is ready. Double-tap to capture."
        else -> "Waiting for your pendant to come online"
    }
    if (title == null) {  // home: sunrise sky, the pendant on the horizon, greeting on the hill
        Column(
            Modifier.fillMaxWidth().sunrise(pc.sunTop, pc.sunBottom, MaterialTheme.colorScheme.background, 86.dp)
                .statusBarsPadding().padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.fillMaxWidth()) {
                PendantArt(Modifier.align(Alignment.TopCenter).padding(top = 14.dp).size(150.dp, 104.dp))
                ThemeToggle(vm, Modifier.align(Alignment.TopEnd).padding(top = 4.dp))
            }
            Spacer(Modifier.height(22.dp))
            Text(greeting, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = pc.muted, textAlign = TextAlign.Center)
            Spacer(Modifier.height(4.dp))
        }
    }
    Column(
        (if (title == null) Modifier else Modifier.statusBarsPadding()).padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 8.dp)
    ) {
        if (title != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                ThemeToggle(vm)
            }
            Spacer(Modifier.height(10.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusTile(
                Modifier.weight(1f), if (vm.killSwitch.value) Icons.Default.MicOff else Icons.Default.Sensors, "Pendant",
                when { vm.killSwitch.value -> "Muted"; vm.pendantOnline.value -> "Online"; else -> "Offline" },
                when { vm.killSwitch.value -> pc.bad; vm.pendantOnline.value -> pc.ok; else -> pc.warn },
            )
            StatusTile(
                Modifier.weight(1f), Icons.Default.Computer, "Home Hub",
                if (vm.hubOnline.value) "Connected" else "Offline", if (vm.hubOnline.value) pc.ok else pc.bad,
            )
            StatusTile(
                Modifier.weight(1f), Icons.Default.Lock, "Privacy",
                if (vm.queued.value > 0) "${vm.queued.value} queued" else "Encrypted", if (vm.queued.value > 0) pc.warn else pc.ok,
            )
        }
        ActivityBanner(vm)
    }
}

@Composable
internal fun StatusTile(modifier: Modifier, icon: ImageVector, label: String, value: String, color: Color) {
    Column(modifier.clip(RoundedCornerShape(20.dp)).background(pc.card).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = pc.muted, modifier = Modifier.size(16.dp))
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        }
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = pc.muted)
        Text(value, style = MaterialTheme.typography.titleMedium, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Shows what the pipeline is doing right now: listening, receiving, transcribing, deciding. */
@Composable
internal fun ActivityBanner(vm: AppVm) {
    val p = vm.pendantStatus.value
    val (icon, text) = when {
        vm.killSwitch.value -> null to null
        p.startsWith("Pendant listening") -> Icons.Default.Mic to "Listening… speak to your pendant"
        p.startsWith("Pendant taking snapshot") -> Icons.Default.PhotoCamera to "Taking a snapshot…"
        p.startsWith("Receiving capture") -> Icons.Default.Sensors to "Receiving from pendant…"
        p.startsWith("Tap ignored") -> Icons.Default.Vibration to "Tap ignored: hold still for a clear photo"
        vm.stage.value == "sent to hub" -> Icons.Default.Computer to "Sending to your Home Hub…"
        vm.stage.value == "understanding" -> Icons.Default.Hearing to "Transcribing and reading…"
        vm.stage.value == "thinking" -> Icons.Default.AutoAwesome to "Deciding what to do…"
        else -> null to null
    }
    AnimatedVisibility(text != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Column(
            Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.primaryContainer).padding(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                icon?.let { Icon(it, null, tint = pc.meal, modifier = Modifier.size(20.dp)) }
                Spacer(Modifier.width(10.dp))
                Text(text ?: "", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                Modifier.fillMaxWidth().clip(CircleShape), color = pc.meal,
                trackColor = pc.meal.copy(alpha = 0.18f),
            )
        }
    }
}

// ============================== actions ==============================

@Composable
internal fun ActionsTab(vm: AppVm) {
    val pending = vm.actions.filter { it.status == "pending" }.sortedByDescending { it.ts }
    val recent = vm.actions.filter { it.status != "pending" }.sortedByDescending { it.ts }.take(30)
    LazyColumn(contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (pending.isEmpty() && recent.isEmpty()) {
            item { EmptyState(Icons.Default.AutoAwesome, "Nothing to review yet", "Double-tap your pendant and try saying:", examples) }
        }
        if (pending.isNotEmpty()) {
            item { SectionHeader("Needs your OK", pending.size) }
            items(pending, key = { it.id }) { a -> PendingCard(a, vm) }
        } else if (recent.isNotEmpty()) {
            item { AllCaughtUp() }
        }
        if (recent.isNotEmpty()) {
            item { SectionHeader("Recent", null) }
            items(recent, key = { it.id }) { a -> RecentRow(a) }
        }
    }
}

internal val examples = listOf(
    "“Meet Rahul tomorrow at 4 pm”", "“I need to buy milk”",
    "“Note the wifi password is bluefox42”", "“I paid 120 rupees for an auto”",
)

@Composable
internal fun PendingCard(a: Action, vm: AppVm) {
    val st = styleOf(a.tool)
    val haptic = LocalHapticFeedback.current
    PCard(modifier = Modifier.animateContentSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ToolBadge(st, 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(st.app, style = MaterialTheme.typography.labelMedium, color = st.color)
                Text("Proposed ${agoLabel(a.ts)}", style = MaterialTheme.typography.labelMedium, color = pc.muted)
            }
            Pill("ASK FIRST", pc.warn)
        }
        Spacer(Modifier.height(14.dp))
        Text(a.headline(), style = MaterialTheme.typography.titleLarge, maxLines = 4, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(6.dp))
        when (a.tool) {
            "create_calendar_event" -> {
                Detail(Icons.Default.Schedule, friendlyDateTime(a.args.optString("start")) +
                    " · ${a.args.optInt("duration_minutes", 60)} min")
                a.args.optString("location").takeIf { it.isNotBlank() }?.let { Detail(Icons.Default.Place, it.replaceFirstChar { c -> c.uppercase() }) }
                Detail(Icons.Default.NotificationsActive, "Reminder 15 min before")
            }
            "add_task" -> Detail(Icons.Default.Today, a.args.optString("due").takeIf { it.isNotBlank() }?.let { "Due ${friendlyDate(it)}" } ?: "No due date")
            "append_note" -> if (a.args.optString("title").isNotBlank()) Detail(Icons.Default.Notes, a.args.optString("text"))
            "log_expense" -> Detail(Icons.Default.CurrencyRupee, rupees(a.args.optDouble("amount", 0.0)) + " · " + a.args.optString("category", "other"))
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { vm.decide(a, false) }, modifier = Modifier.weight(1f).height(52.dp), shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = pc.cardAlt, contentColor = pc.ink),
            ) { Text("Dismiss") }
            Button(
                onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); vm.decide(a, true) },
                modifier = Modifier.weight(1f).height(52.dp), shape = CircleShape,
            ) {
                Icon(Icons.Default.Check, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Approve")
            }
        }
    }
}

@Composable
internal fun RecentRow(a: Action) {
    val st = styleOf(a.tool)
    val statusColor = when (a.status) { "done" -> pc.ok; "failed" -> pc.bad; else -> pc.muted }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(pc.card).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToolBadge(st, 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(a.headline(), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = when (a.tool) {
                "create_calendar_event" -> friendlyDateTime(a.args.optString("start"))
                "log_expense" -> rupees(a.args.optDouble("amount", 0.0))
                "log_meal" -> a.mealSummary()
                else -> agoLabel(a.ts)
            }
            Text("${st.app} · $sub", style = MaterialTheme.typography.labelMedium, color = pc.muted, maxLines = 1)
        }
        Spacer(Modifier.width(8.dp))
        Text(a.doneLabel(), style = MaterialTheme.typography.labelMedium, color = statusColor)
    }
}

@Composable
internal fun AllCaughtUp() {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(pc.ok.copy(alpha = 0.12f)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.DoneAll, null, tint = pc.ok)
        Spacer(Modifier.width(10.dp))
        Text("All caught up. Nothing needs your OK.", style = MaterialTheme.typography.bodyMedium, color = pc.ok)
    }
}

// ============================== memory ==============================

@Composable
internal fun MemoryTab(vm: AppVm) {
    var q by rememberSaveable { mutableStateOf("") }
    val list = (vm.searchResults.value ?: vm.entries).sortedByDescending { it.ts }
    val byDay = list.groupBy { localTs(it.ts).toLocalDate() }
    LazyColumn(contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            OutlinedTextField(
                q, { q = it; vm.search(it) }, Modifier.fillMaxWidth(), singleLine = true, shape = CircleShape,
                placeholder = { Text("Search what you said or saw") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = { if (q.isNotEmpty()) IconButton({ q = ""; vm.search("") }) { Icon(Icons.Default.Close, "Clear") } },
                colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = pc.card, focusedContainerColor = pc.card, unfocusedBorderColor = pc.outline),
            )
        }
        if (q.isEmpty()) item { SnapshotStrip(vm) }
        if (list.isEmpty()) item {
            if (q.isNotEmpty()) EmptyState(Icons.Default.SearchOff, "No matches", "Nothing you said or saw matches “$q”.", emptyList())
            else EmptyState(Icons.Default.History, "Your memory is empty", "Every moment your pendant captures shows up here, searchable.", emptyList())
        }
        byDay.forEach { (day, entries) ->
            item(key = "h$day") { SectionHeader(dayLabel(day), null) }
            itemsIndexed(entries, key = { _, e -> e.id }) { i, e ->
                MemoryItem(e, vm.actions.filter { it.entryId == e.id }, first = i == 0, last = i == entries.lastIndex,
                    local = if (e.hasImage) vm.snapshots.bitmap(e.id) else null)
            }
        }
    }
}

@Composable
internal fun MemoryItem(e: Entry, actions: List<Action>, first: Boolean = false, last: Boolean = false, local: ImageBitmap? = null) {
    val line = pc.outline
    val dot = pc.meal
    Row(Modifier.height(IntrinsicSize.Min)) {
        Box(
            Modifier.width(28.dp).fillMaxHeight().drawBehind {  // the timeline: a line through every moment of the day
                val x = size.width / 2
                val top = if (first) 22.dp.toPx() else -10.dp.toPx()
                val bottom = if (last) 22.dp.toPx() else size.height
                drawLine(line, Offset(x, top), Offset(x, bottom), strokeWidth = 2.dp.toPx())
            },
        ) {
            Box(
                Modifier.align(Alignment.TopCenter).padding(top = 15.dp).size(14.dp).clip(CircleShape)
                    .background(if (first) dot else MaterialTheme.colorScheme.background)
                    .drawBehind { if (!first) drawCircle(line, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx())) },
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f).padding(bottom = 4.dp)) {
        Text(localTs(e.ts).toLocalTime().format(timeFmt), style = MaterialTheme.typography.labelMedium, color = pc.muted,
            modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
        PCard {
            if (e.transcript.isNotEmpty()) {
                Row {
                    Icon(Icons.Default.Mic, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp).padding(top = 3.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("“${e.transcript}”", style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (e.hasImage) {
                if (e.transcript.isNotEmpty()) Spacer(Modifier.height(10.dp))
                Snapshot(e, local = local)
            }
            if (actions.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    actions.take(2).forEach { a ->
                        val st = styleOf(a.tool)
                        Row(
                            Modifier.clip(CircleShape).background(st.color.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(st.icon, null, tint = st.color, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(a.doneLabel(), style = MaterialTheme.typography.labelMedium, color = st.color)
                        }
                    }
                }
            }
        }
        }
    }
}

// ============================== insights ==============================

@Composable
internal fun InsightsTab(vm: AppVm) {
    val today = LocalDate.now()
    val todayEntries = vm.entries.filter { localTs(it.ts).toLocalDate() == today }
    val done = vm.actions.filter { it.status == "done" }
    val byCategory = done.mapNotNull { it.spend() }.groupBy({ it.first }, { it.second })
        .mapValues { (_, v) -> v.sum() }.toList().sortedByDescending { it.second }
    val total = byCategory.sumOf { it.second }
    val biggest = byCategory.maxOfOrNull { it.second } ?: 1.0
    LazyColumn(contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard(Modifier.weight(1f), Icons.Default.Sensors, "${todayEntries.size}", "Moments today", MaterialTheme.colorScheme.primary)
                StatCard(Modifier.weight(1f), Icons.Default.TaskAlt, "${done.size}", "Actions done", pc.ok)
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard(Modifier.weight(1f), Icons.Default.Event, "${done.count { it.tool == "create_calendar_event" }}", "Events added", pc.calendar)
                StatCard(Modifier.weight(1f), Icons.Default.Checklist, "${done.count { it.tool == "add_task" }}", "Tasks created", pc.task)
            }
        }
        item {
            PCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Spending", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Text(rupees(total), style = MaterialTheme.typography.titleLarge, color = pc.expense)
                }
                if (byCategory.isEmpty()) {
                    Text("Show a receipt to your pendant to start tracking.", style = MaterialTheme.typography.bodyMedium, color = pc.muted, modifier = Modifier.padding(top = 6.dp))
                }
                byCategory.forEach { (cat, amt) ->
                    Spacer(Modifier.height(12.dp))
                    Row {
                        Text(cat.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Text(rupees(amt), style = MaterialTheme.typography.bodyMedium, color = pc.muted)
                    }
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { (amt / biggest).toFloat() }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                        color = pc.expense, trackColor = pc.cardAlt, gapSize = 0.dp, drawStopIndicator = {},
                    )
                }
            }
        }
        item {
            PCard {
                Text("Today’s digest", style = MaterialTheme.typography.titleMedium)
                val spoken = todayEntries.filter { it.transcript.isNotEmpty() }.sortedBy { it.ts }.takeLast(5)
                if (spoken.isEmpty()) Text("No spoken moments yet today.", style = MaterialTheme.typography.bodyMedium, color = pc.muted, modifier = Modifier.padding(top = 6.dp))
                spoken.forEach {
                    Row(Modifier.padding(top = 10.dp)) {
                        Text(localTs(it.ts).toLocalTime().format(timeFmt), style = MaterialTheme.typography.labelMedium, color = pc.muted, modifier = Modifier.width(64.dp))
                        Text(it.transcript, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
internal fun StatCard(modifier: Modifier, icon: ImageVector, value: String, label: String, color: Color) {
    Column(modifier.clip(RoundedCornerShape(20.dp)).background(pc.card).padding(16.dp)) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(color.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.height(12.dp))
        Text(value, style = MaterialTheme.typography.headlineMedium)
        Text(label, style = MaterialTheme.typography.labelMedium, color = pc.muted)
    }
}

// ============================== vault ==============================

@Composable
internal fun VaultTab(vm: AppVm) {
    var confirm by remember { mutableStateOf(false) }
    LazyColumn(contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { ConnectionsCard(vm) }
        item { AppearanceCard(vm) }
        item {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(20.dp)
            ) {
                Icon(Icons.Default.VerifiedUser, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
                Spacer(Modifier.height(12.dp))
                Text("Private by design", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text("All AI runs on your own Home Hub. No AI cloud ever sees your voice or photos.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
            }
        }
        item {
            PCard {
                VaultRow(Icons.Default.Lock, "Voice & snapshots", "Voice: only the text is kept. Snapshots: AES-256-GCM on your hub, deleted after 24 h")
                VaultRow(Icons.Default.Sensors, "Pendant link", "End-to-end encrypted. The relay only sees noise.")
                VaultRow(Icons.Default.Computer, "Home Hub link", "TLS pinned to your hub’s own certificate")
                VaultRow(Icons.Default.CloudOff, "Offline queue",
                    if (vm.queued.value > 0) "${vm.queued.value} waiting, encrypted with Android Keystore" else "Empty. Captures are encrypted while waiting.")
                VaultRow(if (vm.killSwitch.value) Icons.Default.MicOff else Icons.Default.Mic, "Kill-switch",
                    if (vm.killSwitch.value) "ON: mic and camera are hard-off" else "Off: pendant can capture when you tap", last = true)
            }
        }
        item {
            Card(
                shape = RoundedCornerShape(20.dp), border = BorderStroke(1.dp, pc.bad.copy(alpha = 0.5f)),
                colors = CardDefaults.cardColors(containerColor = pc.bad.copy(alpha = 0.06f)),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("Danger zone", style = MaterialTheme.typography.labelSmall, color = pc.bad)
                    Spacer(Modifier.height(6.dp))
                    Text("Panic wipe", style = MaterialTheme.typography.titleMedium)
                    Text("Destroys the encryption keys, then deletes every memory on your hub and this phone. Can’t be undone.",
                        style = MaterialTheme.typography.bodyMedium, color = pc.muted)
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { confirm = true }, modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = pc.bad, contentColor = onAccent()),
                    ) {
                        Icon(Icons.Default.DeleteForever, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Wipe everything")
                    }
                }
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        icon = { Icon(Icons.Default.Warning, null, tint = pc.bad) },
        title = { Text("Wipe everything?") },
        text = { Text("All memories, snapshots, audio and keys will be destroyed on your hub and this phone.") },
        confirmButton = { TextButton({ confirm = false; vm.panicWipe() }) { Text("Wipe", color = pc.bad) } },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } },
    )
}

@Composable
internal fun VaultRow(icon: ImageVector, title: String, body: String, last: Boolean = false) {
    Row(Modifier.padding(vertical = 8.dp)) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(pc.ok.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = pc.ok, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = pc.muted)
        }
    }
    if (!last) HorizontalDivider(color = pc.outline, modifier = Modifier.padding(start = 48.dp))
}

// ============================== appearance ==============================

private val isDark @Composable get() = MaterialTheme.colorScheme.background.luminance() < 0.5f

/** One-tap switch between light and dark (sets an explicit choice; "System" lives in Vault › Appearance). */
@Composable
internal fun ThemeToggle(vm: AppVm, modifier: Modifier = Modifier) {
    val dark = isDark
    IconButton(
        onClick = { vm.setTheme(if (dark) "light" else "dark") },
        modifier = modifier.size(40.dp).clip(CircleShape).background(pc.card.copy(alpha = 0.85f)),
    ) {
        Icon(if (dark) Icons.Default.LightMode else Icons.Default.DarkMode,
            if (dark) "Switch to light mode" else "Switch to dark mode", tint = pc.ink)
    }
}

/** Which hub and pendant this phone is paired with, and a way to re-pair either (e.g. at a new venue). */
@Composable
internal fun ConnectionsCard(vm: AppVm) {
    PCard {
        Text("Connections", style = MaterialTheme.typography.titleMedium)
        Text("Re-pair when the hub laptop joins a different network or you switch laptops.",
            style = MaterialTheme.typography.bodyMedium, color = pc.muted)
        Spacer(Modifier.height(8.dp))
        listOf(
            Triple("hub", "Home Hub", (vm.hubAddress() ?: "not paired") + if (vm.hubOnline.value) " · connected" else " · offline"),
            Triple("pendant", "Pendant", if (vm.pendantOnline.value) "online" else "offline"),
        ).forEach { (key, name, detail) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (key == "hub") Icons.Default.Computer else Icons.Default.Sensors, null, tint = pc.muted, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.titleMedium)
                    Text(detail, style = MaterialTheme.typography.bodyMedium, color = pc.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    onClick = { vm.repairing.value = key }, shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = pc.cardAlt, contentColor = pc.ink),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                ) { Text("Re-pair") }
            }
        }
    }
}

@Composable
internal fun AppearanceCard(vm: AppVm) {
    val options = listOf(Triple("system", "System", Icons.Default.BrightnessAuto),
        Triple("light", "Light", Icons.Default.LightMode), Triple("dark", "Dark", Icons.Default.DarkMode))
    PCard {
        Text("Appearance", style = MaterialTheme.typography.titleMedium)
        Text("System follows your phone’s setting.", style = MaterialTheme.typography.bodyMedium, color = pc.muted)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().clip(CircleShape).background(pc.cardAlt).padding(4.dp)) {
            options.forEach { (key, label, icon) ->
                val selected = vm.themeMode.value == key
                Row(
                    Modifier.weight(1f).clip(CircleShape)
                        .background(if (selected) MaterialTheme.colorScheme.surfaceContainer else Color.Transparent)
                        .clickable { vm.setTheme(key) }.padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(icon, null, tint = if (selected) pc.meal else pc.muted, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(label, style = MaterialTheme.typography.titleMedium, color = if (selected) pc.ink else pc.muted)
                }
            }
        }
    }
}

// ============================== shared pieces ==============================

@Composable
internal fun PCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(pc.card).padding(18.dp), content = content)
}

@Composable
internal fun ToolBadge(st: ToolStyle, size: Dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(size / 3)).background(st.color), contentAlignment = Alignment.Center) {
        Icon(st.icon, null, tint = onAccent(), modifier = Modifier.size(size * 0.55f))
    }
}

@Composable
internal fun Pill(text: String, color: Color) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = color,
        modifier = Modifier.clip(CircleShape).background(color.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 4.dp))
}

@Composable
internal fun Detail(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
        Icon(icon, null, tint = pc.muted, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = pc.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun SectionHeader(title: String, count: Int?) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp, bottom = 2.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        count?.let {
            Spacer(Modifier.width(8.dp))
            Text("$it", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 9.dp, vertical = 2.dp))
        }
    }
}

@Composable
internal fun EmptyState(icon: ImageVector, title: String, body: String, chips: List<String>) {
    Column(Modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = pc.meal, modifier = Modifier.size(34.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = pc.muted, textAlign = TextAlign.Center)
        chips.forEach {
            Spacer(Modifier.height(8.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.clip(CircleShape)
                .background(pc.card).padding(horizontal = 16.dp, vertical = 10.dp))
        }
    }
}
