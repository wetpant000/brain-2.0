package com.pendant.mcp

import android.graphics.BitmapFactory
import android.util.Base64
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.json.JSONObject
import java.time.LocalDate

// Daily reference values used only to scale the bars (a common 2000 kcal guide).
private const val KCAL_GUIDE = 2000.0
private const val PROTEIN_GUIDE = 60.0
private const val CARBS_GUIDE = 275.0
private const val FAT_GUIDE = 70.0

// ============================== action helpers ==============================

/** Food names for a meal: estimated rows once logged, otherwise what the agent proposed. */
internal fun Action.mealItems(): List<String> {
    result?.optJSONArray("items")?.let { arr ->
        return (0 until arr.length()).map { arr.getJSONObject(it) }.map { r ->
            val q = r.optDouble("qty", 1.0)
            (if (q != 1.0) "${if (q % 1.0 == 0.0) q.toInt() else q} × " else "") + r.optString("name")
        }
    }
    return args.optJSONArray("items")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
}

private fun Action.mealTotal(): JSONObject = result?.optJSONObject("total") ?: JSONObject()

internal fun Action.mealSummary(): String {
    val kcal = mealTotal().optDouble("kcal", 0.0)
    val amount = args.optDouble("amount", 0.0)
    return "~${kcal.toInt()} kcal" + if (amount > 0) " · ${rupees(amount)}" else ""
}

/** (category, amount) when this action spent money: expenses, and meals with a price. */
internal fun Action.spend(): Pair<String, Double>? = when {
    status != "done" -> null
    tool == "log_expense" -> args.optString("category", "other").ifBlank { "other" } to args.optDouble("amount", 0.0)
    tool == "log_meal" && args.optDouble("amount", 0.0) > 0 -> "food" to args.optDouble("amount", 0.0)
    else -> null
}

// ============================== snapshot (real picture) ==============================

@Composable
private fun rememberThumb(e: Entry): ImageBitmap? = remember(e.id, e.thumb.length) {
    if (e.thumb.isEmpty()) null else runCatching {
        val bytes = Base64.decode(e.thumb, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }.getOrNull()
}

/** The captured photo (tap to enlarge) plus any text read from it. */
@Composable
fun Snapshot(e: Entry, height: Int = 180, local: ImageBitmap? = null) {
    val img = local ?: rememberThumb(e)  // the phone's own saved copy wins over the hub's 24-hour preview
    var open by remember { mutableStateOf(false) }
    val text = e.caption.substringAfter("Text in image: ", "").split(" | ").map { it.trim() }.filter { it.isNotEmpty() }
    val scene = e.caption.substringBefore("\nText in image").takeIf { !it.startsWith("A document") && it.isNotBlank() }
    if (img != null) {
        Image(img, "Snapshot", contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(14.dp)).clickable { open = true })
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.HideImage, null, tint = pc.muted, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text("Photo auto-deleted after 24 h", style = MaterialTheme.typography.labelMedium, color = pc.muted)
        }
    }
    if (text.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(pc.cardAlt).padding(12.dp)) {
            Text("TEXT FOUND", style = MaterialTheme.typography.labelSmall, color = pc.muted)
            Spacer(Modifier.height(4.dp))
            text.take(8).forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
            if (text.size > 8) Text("+${text.size - 8} more lines", style = MaterialTheme.typography.labelMedium, color = pc.muted)
        }
    } else if (scene != null) {
        Spacer(Modifier.height(8.dp))
        Text(scene, style = MaterialTheme.typography.bodyMedium, color = pc.muted, maxLines = 3)
    }
    if (open && img != null) {
        Dialog({ open = false }, DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black).clickable { open = false }, contentAlignment = Alignment.Center) {
                Image(img, "Snapshot", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth())
                Icon(Icons.Default.Close, "Close", tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(20.dp).size(28.dp))
            }
        }
    }
}

// ============================== expenses tab ==============================

@Composable
fun ExpensesTab(vm: AppVm) {
    val today = LocalDate.now()
    val done = vm.actions.filter { it.status == "done" && (it.tool == "log_expense" || it.tool == "log_meal") }
        .sortedByDescending { it.ts }
    val spentToday = done.filter { localTs(it.ts).toLocalDate() == today }.sumOf { it.spend()?.second ?: 0.0 }
    val spentWeek = done.filter { !localTs(it.ts).toLocalDate().isBefore(today.minusDays(6)) }.sumOf { it.spend()?.second ?: 0.0 }
    val mealsToday = done.filter { it.tool == "log_meal" && localTs(it.ts).toLocalDate() == today }
    val entries = vm.entries.associateBy { it.id }

    LazyColumn(contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard(Modifier.weight(1f), Icons.Default.CurrencyRupee, rupees(spentToday), "Spent today", pc.expense)
                StatCard(Modifier.weight(1f), Icons.Default.DateRange, rupees(spentWeek), "Last 7 days", pc.calendar)
            }
        }
        item { NutritionCard(mealsToday) }
        if (done.isEmpty()) item {
            EmptyState(Icons.Default.AccountBalanceWallet, "No expenses or meals yet",
                "Show a receipt or your food to the pendant, or say what you paid for.",
                listOf("“Lunch, masala dosa and coffee, 150 rupees”", "“I paid 120 rupees for an auto”"))
        }
        done.groupBy { localTs(it.ts).toLocalDate() }.forEach { (day, list) ->
            item(key = "d$day") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionHeader(dayLabel(day), null)
                    Spacer(Modifier.weight(1f))
                    Text(rupees(list.sumOf { it.spend()?.second ?: 0.0 }), style = MaterialTheme.typography.labelMedium, color = pc.muted,
                        modifier = Modifier.padding(top = 8.dp))
                }
            }
            items(list, key = { it.id }) { a ->
                if (a.tool == "log_meal") MealCard(a, entries[a.entryId], vm.snapshots) else ExpenseRow(a)
            }
        }
    }
}

@Composable
private fun NutritionCard(meals: List<Action>) {
    fun sum(k: String) = meals.sumOf { it.result?.optJSONObject("total")?.optDouble(k, 0.0) ?: 0.0 }
    val kcal = sum("kcal")
    PCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Nutrition today", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Pill("ESTIMATE", pc.muted)
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text("%,.0f".format(kcal), style = MaterialTheme.typography.headlineMedium, color = pc.meal)
            Spacer(Modifier.width(6.dp))
            Text("kcal of ~2,000", style = MaterialTheme.typography.bodyMedium, color = pc.muted, modifier = Modifier.padding(bottom = 4.dp))
        }
        Spacer(Modifier.height(8.dp))
        Bar((kcal / KCAL_GUIDE).toFloat(), pc.meal)
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Macro(Modifier.weight(1f), "Protein", sum("protein"), PROTEIN_GUIDE, pc.calendar)
            Macro(Modifier.weight(1f), "Carbs", sum("carbs"), CARBS_GUIDE, pc.note)
            Macro(Modifier.weight(1f), "Fat", sum("fat"), FAT_GUIDE, pc.expense)
        }
        if (meals.isEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text("Show your food to the pendant (or say what you ate) to track it.", style = MaterialTheme.typography.bodyMedium, color = pc.muted)
        }
    }
}

@Composable
private fun Macro(modifier: Modifier, label: String, grams: Double, guide: Double, color: Color) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = pc.muted)
        Text("%.0f g".format(grams), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Bar((grams / guide).toFloat(), color)
    }
}

@Composable
private fun Bar(fraction: Float, color: Color) {
    LinearProgressIndicator(
        progress = { fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
        color = color, trackColor = pc.cardAlt, gapSize = 0.dp, drawStopIndicator = {},
    )
}

@Composable
private fun MealCard(a: Action, entry: Entry?, snapshots: SnapshotStore? = null) {
    val st = styleOf(a.tool)
    val amount = a.args.optDouble("amount", 0.0)
    val meal = a.result?.optString("meal").orEmpty().ifBlank { a.args.optString("meal", "meal") }
    val place = a.result?.optString("place").orEmpty()
    PCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ToolBadge(st, 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(meal.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleMedium)
                Text(localTs(a.ts).toLocalTime().format(timeFmt) + if (place.isNotBlank()) " · $place" else "",
                    style = MaterialTheme.typography.labelMedium, color = pc.muted)
            }
            if (amount > 0) Text(rupees(amount), style = MaterialTheme.typography.titleMedium, color = pc.expense)
            else Text("no price", style = MaterialTheme.typography.labelMedium, color = pc.muted)
        }
        val local = entry?.let { snapshots?.bitmap(it.id) }
        entry?.takeIf { it.thumb.isNotEmpty() || local != null }?.let {
            Spacer(Modifier.height(12.dp))
            Snapshot(it.copy(caption = ""), height = 150, local = local)
        }
        Spacer(Modifier.height(10.dp))
        val rows = a.result?.optJSONArray("items")
        if (rows != null) for (i in 0 until rows.length()) {
            val r = rows.getJSONObject(i)
            val q = r.optDouble("qty", 1.0)
            Row(Modifier.padding(vertical = 3.dp)) {
                Text((if (q != 1.0) "${if (q % 1.0 == 0.0) q.toInt() else q} × " else "") + r.optString("name").replaceFirstChar { it.uppercase() },
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Text(if (r.optBoolean("matched")) "${r.optInt("kcal")} kcal" else "not in food table",
                    style = MaterialTheme.typography.bodyMedium, color = pc.muted)
            }
        }
        val t = a.result?.optJSONObject("total")
        if (t != null) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip("${t.optDouble("kcal").toInt()} kcal", pc.meal)
                Chip("P ${"%.0f".format(t.optDouble("protein"))}g", pc.calendar)
                Chip("C ${"%.0f".format(t.optDouble("carbs"))}g", pc.note)
                Chip("F ${"%.0f".format(t.optDouble("fat"))}g", pc.expense)
            }
        }
    }
}

@Composable
private fun Chip(text: String, color: Color) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(CircleShape).background(color.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 4.dp))
}

private fun categoryIcon(c: String): ImageVector = when (c) {
    "food" -> Icons.Default.Restaurant; "transport" -> Icons.Default.DirectionsCar; "shopping" -> Icons.Default.ShoppingBag
    "bills" -> Icons.Default.ReceiptLong; "health" -> Icons.Default.LocalHospital; "entertainment" -> Icons.Default.Movie
    else -> Icons.Default.Payments
}

@Composable
private fun ExpenseRow(a: Action) {
    val cat = a.args.optString("category", "other").ifBlank { "other" }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(pc.card).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToolBadge(styleOf(a.tool).copy(icon = categoryIcon(cat)), 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(a.args.optString("merchant").replace(" | ", ", "), style = MaterialTheme.typography.bodyLarge, maxLines = 1)
            Text("${cat.replaceFirstChar { it.uppercase() }} · ${localTs(a.ts).toLocalTime().format(timeFmt)}" +
                if (a.policy == "auto") " · auto-logged" else "",
                style = MaterialTheme.typography.labelMedium, color = pc.muted)
        }
        Text(rupees(a.args.optDouble("amount", 0.0)), style = MaterialTheme.typography.titleMedium)
    }
}
