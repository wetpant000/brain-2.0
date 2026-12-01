package com.pendant.mcp

import android.content.SharedPreferences
import androidx.compose.animation.animateContentSize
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

// ============================== library ==============================

data class Quest(val text: String, val points: Int)
data class Goal(val key: String, val title: String, val blurb: String, val icon: ImageVector, val quests: List<Quest>)

val GOALS = listOf(
    Goal("speaking", "Public speaking", "Get comfortable talking in front of people", Icons.Default.RecordVoiceOver, listOf(
        Quest("Ask one question out loud in a class or meeting", 15),
        Quest("Read a paragraph aloud for 2 minutes and record yourself", 15),
        Quest("Introduce yourself to someone new in three sentences", 20),
        Quest("Give a 1-minute talk on any topic to a friend", 30),
        Quest("Be the first to answer in a group discussion", 25),
        Quest("Describe your day out loud for 60 seconds", 10),
        Quest("Practise a 30-second self-introduction three times", 15),
    )),
    Goal("confidence", "Confidence", "Trust yourself a little more each day", Icons.Default.Bolt, listOf(
        Quest("Keep eye contact through one whole conversation", 15),
        Quest("Say no to one thing you don't want to do", 20),
        Quest("Write down three things you did well today", 10),
        Quest("Start a conversation with someone you don't know well", 25),
        Quest("Share your honest opinion once in a group", 20),
        Quest("Give someone a sincere compliment", 10),
        Quest("Do one small thing you've been putting off", 15),
    )),
    Goal("fitness", "Fitness", "Move your body every day", Icons.Default.DirectionsRun, listOf(
        Quest("Walk for 20 minutes", 15),
        Quest("Do 15 push-ups (knees are fine)", 15),
        Quest("Take the stairs instead of the lift all day", 10),
        Quest("Stretch for 10 minutes", 10),
        Quest("Drink 8 glasses of water", 10),
        Quest("Do a 7-minute bodyweight workout", 20),
        Quest("Be in bed before 11 pm", 15),
    )),
    Goal("mindful", "Mindfulness", "Calmer mind, less stress", Icons.Default.SelfImprovement, listOf(
        Quest("Breathe slowly for 5 minutes: 4 in, 6 out", 10),
        Quest("No phone for the first 30 minutes after waking", 20),
        Quest("Eat one meal without a screen", 10),
        Quest("Write three lines in a journal", 10),
        Quest("Take a 10-minute walk without headphones", 15),
        Quest("Note three things you're grateful for", 10),
        Quest("Spend 15 minutes on a hobby, just for fun", 15),
    )),
    Goal("social", "Social", "Stay close to the people who matter", Icons.Default.Groups, listOf(
        Quest("Message a friend you haven't talked to in a while", 10),
        Quest("Call a family member just to chat", 15),
        Quest("Have lunch with someone new", 25),
        Quest("Help someone without being asked", 15),
        Quest("Thank a teacher, mentor or colleague", 10),
        Quest("Join a group activity or club session", 25),
        Quest("Listen to someone without checking your phone", 10),
    )),
    Goal("learning", "Learning", "Grow a skill a little every day", Icons.Default.MenuBook, listOf(
        Quest("Read 10 pages of a book", 15),
        Quest("Learn five new words and use one today", 10),
        Quest("Watch a short tutorial and try it yourself", 20),
        Quest("Teach someone one thing you know", 20),
        Quest("Solve one coding or maths problem", 20),
        Quest("Summarise something you learned in three lines", 10),
        Quest("Spend 25 focused minutes on one topic", 15),
    )),
    Goal("money", "Money habits", "Spend on purpose", Icons.Default.Savings, listOf(
        Quest("No snacks or drinks bought outside today", 15),
        Quest("Log every expense today with your pendant", 15),
        Quest("Cook or pack a meal instead of ordering", 20),
        Quest("Check this week's spending in the Expenses tab", 10),
        Quest("Put a small amount aside for savings", 15),
        Quest("Skip one impulse buy and note what it was", 20),
        Quest("Compare prices before one purchase", 10),
    )),
)

private val LEVELS = listOf("Spark", "Ember", "Flame", "Blaze", "Sunrise", "Daybreak", "Radiant", "Luminary")
const val PERFECT_DAY_BONUS = 10
const val POINTS_PER_LEVEL = 100

data class DailyQuest(val id: String, val goal: Goal, val quest: Quest)

// ============================== state ==============================

/**
 * Side quests: goals the user switched on, today's quests, points, streak. Kept in app-private storage on the
 * phone (it needs no hub). One quest per active goal per day, stable all day, one swap per goal per day.
 */
class QuestBook(private val prefs: SharedPreferences, private val today: () -> LocalDate = { LocalDate.now() }) {
    val goals = mutableStateOf(setOf<String>())
    val done = mutableStateOf(mapOf<String, Set<String>>())      // date -> quest ids
    val swaps = mutableStateOf(mapOf<String, Map<String, Int>>()) // date -> goal -> swaps
    val points = mutableStateOf(0)
    private var bonusDays = setOf<String>()

    init { load() }

    private fun date() = today().toString()

    fun todays(): List<DailyQuest> = GOALS.filter { it.key in goals.value }.map { g ->
        val seed = (date() + g.key).hashCode().let { if (it < 0) -it else it }
        val idx = (seed + (swaps.value[date()]?.get(g.key) ?: 0)) % g.quests.size
        DailyQuest("${g.key}:$idx", g, g.quests[idx])
    }

    fun isDone(q: DailyQuest) = q.id in (done.value[date()] ?: emptySet())
    fun canSwap(q: DailyQuest) = !isDone(q) && (swaps.value[date()]?.get(q.goal.key) ?: 0) == 0

    /** Returns a message for the user: points earned (or taken back). */
    fun toggle(q: DailyQuest): String {
        val d = date()
        val today = done.value[d] ?: emptySet()
        return if (q.id in today) {
            done.value = done.value + (d to today - q.id)
            points.value -= q.quest.points
            if (d in bonusDays) { bonusDays = bonusDays - d; points.value -= PERFECT_DAY_BONUS }
            save(); "Quest unchecked (−${q.quest.points})"
        } else {
            done.value = done.value + (d to today + q.id)
            points.value += q.quest.points
            val perfect = todays().all { isDone(it) } && d !in bonusDays
            if (perfect) { bonusDays = bonusDays + d; points.value += PERFECT_DAY_BONUS }
            save(); if (perfect) "+${q.quest.points} points · Perfect day! +$PERFECT_DAY_BONUS bonus" else "+${q.quest.points} points"
        }
    }

    fun swap(q: DailyQuest) {
        if (!canSwap(q)) return
        val d = date()
        val day = swaps.value[d] ?: emptyMap()
        swaps.value = swaps.value + (d to day + (q.goal.key to (day[q.goal.key] ?: 0) + 1))
        save()
    }

    fun setGoal(key: String, on: Boolean) {
        goals.value = if (on) goals.value + key else goals.value - key
        save()
    }

    /** Days in a row (ending today, or yesterday if today has nothing yet) with at least one quest done. */
    fun streak(): Int {
        var day = today()
        if (done.value[day.toString()].isNullOrEmpty()) day = day.minusDays(1)
        var n = 0
        while (!done.value[day.toString()].isNullOrEmpty()) { n++; day = day.minusDays(1) }
        return n
    }

    fun level() = points.value.coerceAtLeast(0) / POINTS_PER_LEVEL + 1
    fun levelName() = LEVELS[(level() - 1).coerceAtMost(LEVELS.lastIndex)]
    fun levelProgress() = (points.value.coerceAtLeast(0) % POINTS_PER_LEVEL) / POINTS_PER_LEVEL.toFloat()

    private fun save() {
        prefs.edit().putString("quests", JSONObject()
            .put("goals", JSONArray(goals.value.toList()))
            .put("done", JSONObject(done.value.mapValues { JSONArray(it.value.toList()) }))
            .put("swaps", JSONObject(swaps.value.mapValues { JSONObject(it.value) }))
            .put("points", points.value)
            .put("bonus", JSONArray(bonusDays.toList())).toString()).apply()
    }

    private fun load() {
        val j = runCatching { JSONObject(prefs.getString("quests", null) ?: return) }.getOrNull() ?: return
        fun strings(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.getString(it) }.toSet()
        goals.value = strings(j.optJSONArray("goals"))
        done.value = j.optJSONObject("done")?.let { o -> o.keys().asSequence().associateWith { strings(o.getJSONArray(it)) } } ?: emptyMap()
        swaps.value = j.optJSONObject("swaps")?.let { o -> o.keys().asSequence().associateWith { k ->
            o.getJSONObject(k).let { g -> g.keys().asSequence().associateWith { g.getInt(it) } } } } ?: emptyMap()
        points.value = j.optInt("points")
        bonusDays = strings(j.optJSONArray("bonus"))
    }

    fun clear() {
        goals.value = emptySet(); done.value = emptyMap(); swaps.value = emptyMap(); points.value = 0; bonusDays = emptySet()
        prefs.edit().remove("quests").apply()
    }
}

// ============================== UI ==============================

@Composable
private fun goalColor(key: String): Color = when (key) {
    "speaking" -> pc.meal; "confidence" -> pc.note; "fitness" -> pc.task; "mindful" -> pc.expense
    "social" -> pc.calendar; "learning" -> pc.calendar; else -> pc.ok
}

@Composable
fun QuestsTab(vm: AppVm) {
    val book = vm.quests
    val todays = book.todays()
    val haptic = LocalHapticFeedback.current
    LazyColumn(contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { ProgressHero(book, todays) }
        if (todays.isEmpty()) item {
            EmptyState(Icons.Default.EmojiEvents, "Pick what you want to grow",
                "Switch on a goal below and you'll get a small side quest for it every day, with bonus points for each one you finish.", emptyList())
        } else {
            item { SectionHeader("Today's side quests", todays.count { !book.isDone(it) }.takeIf { it > 0 }) }
            items(todays, key = { it.id }) { q ->
                QuestCard(q, book.isDone(q), book.canSwap(q),
                    onToggle = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); vm.toast.value = book.toggle(q) },
                    onSwap = { book.swap(q) })
            }
        }
        item { SectionHeader("Your goals", null) }
        items(GOALS, key = { it.key }) { g -> GoalRow(g, g.key in book.goals.value) { book.setGoal(g.key, it) } }
    }
}

@Composable
private fun ProgressHero(book: QuestBook, todays: List<DailyQuest>) {
    val doneToday = todays.count { book.isDone(it) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .background(Brush.verticalGradient(listOf(pc.sunTop, pc.sunBottom))).padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("LEVEL ${book.level()} · ${book.levelName().uppercase()}", style = MaterialTheme.typography.labelSmall, color = pc.ink.copy(alpha = 0.75f))
                Text("${book.points.value} points", style = MaterialTheme.typography.headlineMedium, color = pc.ink)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.35f)).padding(horizontal = 14.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.LocalFireDepartment, null, tint = pc.pendant, modifier = Modifier.size(20.dp))
                    Text("${book.streak()}", style = MaterialTheme.typography.titleLarge, color = pc.ink)
                }
                Text("day streak", style = MaterialTheme.typography.labelMedium, color = pc.ink.copy(alpha = 0.75f))
            }
        }
        Spacer(Modifier.height(14.dp))
        LinearProgressIndicator(
            progress = { book.levelProgress() }, modifier = Modifier.fillMaxWidth().height(10.dp).clip(CircleShape),
            color = pc.pendant, trackColor = Color.White.copy(alpha = 0.45f), gapSize = 0.dp, drawStopIndicator = {},
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "${POINTS_PER_LEVEL - book.points.value.coerceAtLeast(0) % POINTS_PER_LEVEL} points to level ${book.level() + 1}" +
                if (todays.isNotEmpty()) " · $doneToday of ${todays.size} done today" else "",
            style = MaterialTheme.typography.labelMedium, color = pc.ink.copy(alpha = 0.8f),
        )
    }
}

@Composable
private fun QuestCard(q: DailyQuest, done: Boolean, canSwap: Boolean, onToggle: () -> Unit, onSwap: () -> Unit) {
    val color = goalColor(q.goal.key)
    Row(
        Modifier.fillMaxWidth().animateContentSize().clip(RoundedCornerShape(24.dp)).background(pc.card)
            .clickable(onClick = onToggle).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(30.dp).clip(CircleShape).background(if (done) pc.ok else MaterialTheme.colorScheme.surfaceContainer),
            contentAlignment = Alignment.Center) {
            if (done) Icon(Icons.Default.Check, "Done", tint = onAccent(), modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(q.goal.icon, null, tint = color, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text(q.goal.title, style = MaterialTheme.typography.labelMedium, color = color)
            }
            Text(q.quest.text, style = MaterialTheme.typography.titleMedium,
                color = if (done) pc.muted else pc.ink, textDecoration = if (done) TextDecoration.LineThrough else null)
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text("+${q.quest.points}", style = MaterialTheme.typography.titleMedium, color = if (done) pc.ok else pc.meal)
            if (canSwap) IconButton(onClick = onSwap, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.Refresh, "Swap this quest", tint = pc.muted, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun GoalRow(g: Goal, on: Boolean, onChange: (Boolean) -> Unit) {
    val color = goalColor(g.key)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(pc.card).clickable { onChange(!on) }.padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).background(color), contentAlignment = Alignment.Center) {
            Icon(g.icon, null, tint = onAccent(), modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(g.title, style = MaterialTheme.typography.titleMedium)
            Text(g.blurb, style = MaterialTheme.typography.bodyMedium, color = pc.muted)
        }
        Switch(checked = on, onCheckedChange = onChange)
    }
}
