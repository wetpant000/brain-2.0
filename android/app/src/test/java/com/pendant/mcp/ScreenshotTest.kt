package com.pendant.mcp

import android.graphics.Bitmap
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Hub
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

/** Renders each screen to PNG files in app/build/screenshots so the design can be reviewed without a phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xxhdpi")
class ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun ts(minsAgo: Long) = (System.currentTimeMillis() / 1000.0) - minsAgo * 60

    private fun img(name: String) = android.util.Base64.encodeToString(File("../../demo/$name").readBytes(), android.util.Base64.NO_WRAP)

    private fun meal(id: String, mins: Long, entry: String, meal: String, amount: Double, place: String, items: List<Triple<String, Double, IntArray>>): Action {
        val rows = org.json.JSONArray()
        var k = 0.0; var p = 0.0; var c = 0.0; var f = 0.0
        items.forEach { (n, q, v) ->
            rows.put(JSONObject().put("name", n).put("qty", q).put("matched", true).put("kcal", v[0]).put("protein", v[1]).put("carbs", v[2]).put("fat", v[3]))
            k += v[0]; p += v[1]; c += v[2]; f += v[3]
        }
        val result = JSONObject().put("meal", meal).put("place", place).put("amount", amount).put("items", rows)
            .put("total", JSONObject().put("kcal", k).put("protein", p).put("carbs", c).put("fat", f))
        return Action(id, ts(mins), "log_meal", JSONObject().put("amount", amount).put("items", org.json.JSONArray(items.map { it.first })), "auto", "done", result, entry)
    }

    private fun demoVm(): AppVm {
        val vm = AppVm(ApplicationProvider.getApplicationContext())
        vm.paired.value = true; vm.pendantPaired.value = true
        vm.hubOnline.value = true; vm.pendantOnline.value = true
        vm.stage.value = "idle"
        val tomorrow4 = LocalDateTime.now().plusDays(1).withHour(16).withMinute(0).withSecond(0).withNano(0)
        vm.entries += Entry("e1", ts(2), "Remind me to meet Rahul tomorrow at 4 pm at the library", "", false, "")
        vm.entries += Entry("e2", ts(9), "I need to buy milk and bread", "", false, "")
        vm.entries += Entry("e3", ts(25), "", "A document, receipt or whiteboard.\nText in image: BREW&BITECAFE | MG Road, Bengaluru | Cappuccino 180.00 | Veg Sandwich 150.00 | GST 5% 16.50 | TOTAL Rs 346.50", true, "", img("receipt-cafe.jpg"))
        vm.entries += Entry("e5", ts(5), "Lunch, masala dosa and coffee, 150 rupees", "The image presents a plate of food with a golden-brown dosa and two small bowls of sauce.", true, "", img("food/masala_dosa.jpg"))
        vm.entries += Entry("e6", ts(60 * 5), "", "The image presents a large pizza, cut into eight equal slices.", true, "", img("food/pizza.jpg"))
        vm.entries += Entry("e4", ts(60 * 26), "Note that the lab wifi password is bluefox42", "", false, "")
        vm.actions += Action("a1", ts(2), "create_calendar_event", JSONObject().put("title", "Meet Rahul").put("start", tomorrow4.toString())
            .put("duration_minutes", 60).put("location", "library"), "ask", "pending", null, "e1")
        vm.actions += Action("a2", ts(9), "add_task", JSONObject().put("title", "Buy milk and bread"), "ask", "pending", null, "e2")
        vm.actions += Action("a3", ts(25), "log_expense", JSONObject().put("merchant", "Brew & Bite Cafe").put("amount", 346.5)
            .put("category", "food"), "auto", "done", JSONObject(), "e3")
        vm.actions += meal("m1", 5, "e5", "lunch", 150.0, "", listOf(Triple("masala dosa", 1.0, intArrayOf(390, 7, 52, 16)), Triple("coffee", 1.0, intArrayOf(90, 3, 13, 3))))
        vm.actions += meal("m2", 60 * 5, "e6", "breakfast", 0.0, "", listOf(Triple("pizza", 1.0, intArrayOf(285, 12, 36, 10))))
        vm.actions += Action("a5", ts(40), "log_expense", JSONObject().put("merchant", "QuickAuto Rides").put("amount", 410)
            .put("category", "transport"), "auto", "done", JSONObject(), "")
        vm.actions += Action("a4", ts(60 * 26), "append_note", JSONObject().put("text", "Lab wifi password is bluefox42")
            .put("title", "Lab wifi"), "ask", "done", JSONObject(), "e4")
        return vm
    }

    private fun shot(name: String) {
        val out = File("build/screenshots").apply { mkdirs() }
        val view = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(bmp)) }
        bmp.compress(Bitmap.CompressFormat.PNG, 100, File(out, "$name.png").outputStream())
    }

    private fun home(name: String, tab: Int, dark: Boolean) {
        val vm = demoVm()
        rule.setContent { PendantTheme(dark = dark) { HomeScreen(vm, startTab = tab) } }
        rule.waitForIdle()
        shot(name)
    }

    @Test fun actionsLight() = home("1_actions_light", 0, false)
    @Test fun actionsDark() = home("1_actions_dark", 0, true)
    @Test fun memory() = home("2_memory_light", 1, false)
    @Test fun expenses() = home("5_expenses_light", 2, false)
    @Test fun expensesDark() = home("5_expenses_dark", 2, true)
    @Test fun expensesScrolled() {
        val vm = demoVm()
        vm.stage.value = "idle"
        rule.setContent { PendantTheme(dark = false) { HomeScreen(vm, startTab = 2) } }
        rule.onNode(androidx.compose.ui.test.hasScrollToIndexAction()).performScrollToIndex(3)
        rule.waitForIdle()
        shot("6_expenses_scrolled_light")
    }
    @Test fun insights() = home("3_insights_light", 4, false)
    @Test fun vault() = home("4_vault_dark", 5, true)

    @Test fun themeToggle() {
        val vm = demoVm()
        vm.setTheme("light")
        rule.setContent { PendantTheme(dark = vm.themeMode.value == "dark") { HomeScreen(vm, startTab = 5) } }
        rule.waitForIdle()
        shot("7_vault_appearance_light")
        rule.onNodeWithContentDescription("Switch to dark mode").performClick()
        rule.waitForIdle()
        org.junit.Assert.assertEquals("dark", vm.themeMode.value)
        shot("7_vault_appearance_dark")
        rule.onNodeWithContentDescription("Switch to light mode").performClick()
        rule.waitForIdle()
        org.junit.Assert.assertEquals("light", vm.themeMode.value)
    }

    @Test fun repairHubKeepsConnection() {
        val vm = demoVm()
        rule.setContent { PendantTheme(dark = false) { PendantApp(vm) {} } }
        rule.onNodeWithText("Vault").performClick()
        rule.waitForIdle()
        shot("8_vault_connections_light")
        rule.onAllNodesWithText("Re-pair")[0].performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Connect your Home Hub").assertExists()
        shot("8_repair_hub_light")
        rule.onNodeWithText("Keep current connection").performClick()
        rule.waitForIdle()
        org.junit.Assert.assertNull(vm.repairing.value)
        org.junit.Assert.assertTrue(vm.paired.value)
    }

    @Test fun chat() {
        val vm = demoVm()
        vm.chatOpen.value = true
        rule.setContent { PendantTheme(dark = false) { HomeScreen(vm) } }
        rule.waitForIdle()
        shot("9_chat_empty_light")
        vm.chat += ChatMsg("q1", true, "What did I spend today?")
        vm.chat += ChatMsg("a1", false, "You spent ₹616.50 today: ₹496.50 on food and ₹120 on transport.")
        vm.chat += ChatMsg("q2", true, "What's on my calendar?")
        vm.chat += ChatMsg("a2", false, "You have 'Meet Rahul' on Wednesday, 2 December at 4:00 PM at the library.")
        vm.chat += ChatMsg("q3", true, "Did I go to the gym this week?")
        vm.chat += ChatMsg("a3", false, "", pending = true)
        rule.mainClock.advanceTimeBy(400)
        shot("9_chat_light")
    }

    @Test fun voiceChat() {
        val vm = demoVm()
        vm.chatOpen.value = true
        vm.chat += ChatMsg("qv1", true, "What did I spend today?", voice = true)
        vm.chat += ChatMsg("v1", false, "You spent ₹616.50 today: ₹496.50 on food and ₹120 on transport.")
        vm.chat += ChatMsg("qv2", true, "", pending = true, voice = true)
        vm.chat += ChatMsg("v2", false, "", pending = true)
        rule.setContent { PendantTheme(dark = false) { HomeScreen(vm) } }
        rule.mainClock.advanceTimeBy(400)
        shot("10_voice_chat_light")
    }

    @Test fun voiceListening() {
        val vm = demoVm()
        vm.chatOpen.value = true
        vm.listening.value = true
        vm.micLevel.value = 0.7f
        rule.setContent { PendantTheme(dark = false) { HomeScreen(vm) } }
        rule.mainClock.advanceTimeBy(400)
        rule.onNodeWithText("Listening…").assertExists()
        rule.onNodeWithContentDescription("Stop and send").assertExists()
        shot("10_voice_listening_light")
    }

    @Test fun questsEmpty() = home("11_quests_empty_light", 3, false)

    @Test fun quests() {
        val vm = demoVm()
        vm.quests.setGoal("speaking", true); vm.quests.setGoal("confidence", true); vm.quests.setGoal("fitness", true)
        val first = vm.quests.todays().first()
        val msg = vm.quests.toggle(first)
        org.junit.Assert.assertEquals(first.quest.points, vm.quests.points.value)
        org.junit.Assert.assertTrue(msg.startsWith("+"))
        org.junit.Assert.assertEquals(1, vm.quests.streak())
        val left = vm.quests.todays().filter { !vm.quests.isDone(it) }
        left.forEach { vm.quests.toggle(it) }  // finishing all of today's quests earns the perfect-day bonus
        org.junit.Assert.assertEquals(vm.quests.todays().sumOf { it.quest.points } + PERFECT_DAY_BONUS, vm.quests.points.value)
        vm.quests.toggle(left.last())          // unchecking takes the quest points and the bonus back
        org.junit.Assert.assertEquals(vm.quests.todays().sumOf { it.quest.points } - left.last().quest.points, vm.quests.points.value)
        rule.setContent { PendantTheme(dark = false) { HomeScreen(vm, startTab = 3) } }
        rule.waitForIdle()
        shot("11_quests_light")
    }

    @Test fun snapshots() {
        val vm = demoVm()
        vm.snapshots.encrypt = { it }; vm.snapshots.decrypt = { it }  // no Android Keystore under Robolectric
        listOf("receipt-cafe.jpg", "food/pizza.jpg", "food/masala_dosa.jpg").forEachIndexed { i, f ->
            vm.snapshots.save("s$i", File("../../demo/$f").readBytes())
        }
        org.junit.Assert.assertEquals(listOf("s2", "s1", "s0"), vm.snapshots.ids.toList())  // newest first
        vm.killSwitch.value = true
        vm.takeSnapshot()
        org.junit.Assert.assertEquals("Kill-switch is on, so the camera is off", vm.toast.value)
        vm.killSwitch.value = false
        vm.toast.value = null
        rule.setContent { PendantTheme(dark = false) { HomeScreen(vm, startTab = 1) } }
        rule.waitForIdle()
        rule.onNodeWithText("Take snapshot").assertExists()
        shot("12_snapshots_light")
    }

    @Test fun pairing() {
        rule.setContent {
            PendantTheme(dark = false) {
                PairingScreen(1, Icons.Default.Hub, "Connect your Home Hub", "Your AI runs on your own computer, not in the cloud.",
                    listOf("On your laptop run ./run-hub.sh", "A QR code appears in the terminal", "Tap the button below and scan it")) {}
            }
        }
        rule.waitForIdle()
        shot("0_pairing_light")
    }
}
