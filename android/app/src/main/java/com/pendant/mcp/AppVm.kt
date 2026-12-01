package com.pendant.mcp

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars as C
import android.util.Base64
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.AndroidViewModel
import org.json.JSONObject
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

data class ChatMsg(val id: String, val fromUser: Boolean, val text: String, val pending: Boolean = false, val voice: Boolean = false)

data class Entry(val id: String, val ts: Double, val transcript: String, val caption: String, val hasImage: Boolean, val reply: String, val thumb: String = "")
data class Action(val id: String, val ts: Double, val tool: String, val args: JSONObject, val policy: String, val status: String, val result: JSONObject?, val entryId: String = "")

private fun JSONObject.toEntry() = Entry(
    getString("id"), getDouble("ts"), optString("transcript"), optString("caption"), optBoolean("has_image"), optString("reply"), optString("thumb").takeIf { it != "null" } ?: ""
)

private fun JSONObject.toAction() = Action(
    getString("id"), getDouble("ts"), getString("tool"), optJSONObject("args") ?: JSONObject(),
    getString("policy"), getString("status"), optJSONObject("result"), optString("entry_id")
)

class AppVm(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("pendant", Context.MODE_PRIVATE)
    private val queueDir = File(app.filesDir, "queue")

    val paired = mutableStateOf(loadPairing() != null)
    val pendantPaired = mutableStateOf(loadPendant() != null)
    val pendantOnline = mutableStateOf(false)
    val hubOnline = mutableStateOf(false)
    val queued = mutableStateOf(0)
    val pendantStatus = mutableStateOf("Not started")
    val killSwitch = mutableStateOf(false)
    val stage = mutableStateOf("idle")
    val entries = mutableStateListOf<Entry>()
    val actions = mutableStateListOf<Action>()
    val searchResults = mutableStateOf<List<Entry>?>(null)
    val toast = mutableStateOf<String?>(null)

    // ---------- Ask Pendant (chat about your own activity; answered by the Home Hub, never the cloud) ----------
    /** Every pendant photo, kept encrypted on the phone (Memory › Snapshots). */
    val snapshots = SnapshotStore(File(app.filesDir, "snapshots"))

    /** Side quests: personal growth goals and daily bonus-point quests (kept on the phone). */
    val quests = QuestBook(prefs)

    val chat = mutableStateListOf<ChatMsg>()
    /** Features the connected hub announced; null until it connects. An old hub announces none. */
    private var hubFeatures: Set<String>? = null

    /** Why the hub can't answer chat right now, or null if it can. */
    private fun chatBlocker(feature: String): String? = when {
        !hubOnline.value -> "Your Home Hub is offline, so I can't look that up right now. Check Vault › Connections."
        hubFeatures != null && feature !in hubFeatures!! ->
            "Your Home Hub is running an older version that can't answer questions. On the hub laptop, run git pull and restart ./run-hub.sh."
        else -> null
    }

    /** Voice command "take a snapshot" (said to the pendant or in Ask): relay it to the pendant's camera. */
    fun takeSnapshot() {
        toast.value = when {
            killSwitch.value -> "Kill-switch is on, so the camera is off"
            !pendantOnline.value || pendant == null -> "Pendant is offline, so I can't take a snapshot"
            else -> { pendant?.send(JSONObject().put("cmd", "snap")); "📸 Taking a snapshot…" }
        }
    }

    private val slowAnswer = "No answer from your Home Hub. It may be busy with a capture; try again. " +
        "If you just updated, restart ./run-hub.sh on the hub laptop."
    val chatOpen = mutableStateOf(false)

    fun ask(question: String) {
        val q = question.trim()
        if (q.isEmpty() || chat.any { it.pending }) return
        val history = org.json.JSONArray(chat.takeLast(4).map {
            JSONObject().put("role", if (it.fromUser) "user" else "assistant").put("text", it.text)
        })
        val id = java.util.UUID.randomUUID().toString()
        chat += ChatMsg("q$id", true, q)
        chatBlocker("ask")?.let { chat += ChatMsg(id, false, it); return }
        chat += ChatMsg(id, false, "", pending = true)
        hub?.send(JSONObject().put("type", "ask").put("id", id).put("q", q).put("history", history))
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            answer(id, slowAnswer, onlyIfPending = true)
        }, 90_000)
    }

    // ---------- voice questions: recorded here, transcribed by Whisper on the hub ----------
    val listening = mutableStateOf(false)
    val micLevel = mutableStateOf(0f)
    private val recorder = VoiceRecorder(onLevel = { micLevel.value = it }, onDone = ::onVoice)

    fun startVoice() {
        if (listening.value || chat.any { it.pending }) return
        listening.value = true
        micLevel.value = 0f
        recorder.start()
    }

    fun stopVoice() = recorder.stop()

    fun cancelVoice() {
        recorder.cancel()
        listening.value = false
    }

    private fun onVoice(pcm: ByteArray) {
        listening.value = false
        if (pcm.isEmpty()) {
            chat += ChatMsg(java.util.UUID.randomUUID().toString(), false, "I didn't hear anything. Tap the mic and speak, or type your question.")
            return
        }
        val history = org.json.JSONArray(chat.takeLast(4).map {
            JSONObject().put("role", if (it.fromUser) "user" else "assistant").put("text", it.text)
        })
        val id = java.util.UUID.randomUUID().toString()
        chatBlocker("voice_ask")?.let {
            chat += ChatMsg("q$id", true, "Voice question", voice = true)
            chat += ChatMsg(id, false, it)
            return
        }
        chat += ChatMsg("q$id", true, "", pending = true, voice = true)
        chat += ChatMsg(id, false, "", pending = true)
        hub?.send(JSONObject().put("type", "ask").put("id", id).put("history", history)
            .put("audio", Base64.encodeToString(pcm, Base64.NO_WRAP)))
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            heard(id, "Voice question")
            answer(id, slowAnswer, onlyIfPending = true)
        }, 90_000)
    }

    private fun heard(id: String, text: String) {
        val i = chat.indexOfFirst { it.id == "q$id" && it.pending }
        if (i >= 0) chat[i] = chat[i].copy(text = text.ifBlank { "(couldn't make that out)" }, pending = false)
    }

    private fun answer(id: String, text: String, onlyIfPending: Boolean = false) {
        val i = chat.indexOfFirst { it.id == id && !it.fromUser }
        if (i >= 0 && (!onlyIfPending || chat[i].pending)) chat[i] = chat[i].copy(text = text, pending = false)
    }

    /** Appearance: "system" follows the phone, or "light" / "dark". Saved across launches. */
    val themeMode = mutableStateOf(prefs.getString("theme", "system") ?: "system")

    fun setTheme(mode: String) {
        themeMode.value = mode
        prefs.edit().putString("theme", mode).apply()
    }

    private var hub: HubClient? = null
    private var pendant: PendantLink? = null
    private val approvedHere = mutableSetOf<String>()

    // ---------- pairing (token stored Keystore-encrypted) ----------
    private fun loadPairing(): Pairing? = prefs.getString("pairing", null)?.let {
        runCatching { Pairing.parse(String(Crypto.decrypt(Base64.decode(it, Base64.NO_WRAP)))) }.getOrNull()
    }

    fun pair(qr: String): Boolean {
        val p = runCatching { Pairing.parse(qr) }.getOrNull() ?: return false
        prefs.edit().putString("pairing", Base64.encodeToString(Crypto.encrypt(p.toJson().toByteArray()), Base64.NO_WRAP)).apply()
        hub?.close(); hub = null  // re-pairing: drop the old connection
        paired.value = true
        repairing.value = null
        startHub()
        return true
    }

    private fun loadPendant(): PendantPairing? = prefs.getString("pendant", null)?.let {
        runCatching { PendantPairing.parse(String(Crypto.decrypt(Base64.decode(it, Base64.NO_WRAP)))) }.getOrNull()
    }

    /** Routes a scanned QR to hub or pendant pairing. */
    fun pairAny(qr: String): Boolean {
        if (runCatching { org.json.JSONObject(qr).has("pendant") }.getOrDefault(false)) {
            val p = runCatching { PendantPairing.parse(qr) }.getOrNull() ?: return false
            prefs.edit().putString("pendant", Base64.encodeToString(Crypto.encrypt(p.toJson().toByteArray()), Base64.NO_WRAP)).apply()
            pendant?.stop(); pendant = null
            pendantPaired.value = true
            repairing.value = null
            startPendant()
            return true
        }
        return pair(qr)
    }

    /** "hub" or "pendant" while the user is re-pairing it; the old pairing stays until a new code is scanned. */
    val repairing = mutableStateOf<String?>(null)

    /** Where the paired hub lives, e.g. 192.168.43.20:8443, for the Connections card. */
    fun hubAddress(): String? = loadPairing()?.url?.substringAfter("://")?.substringBefore("/")

    fun pendantTopic(): String? = loadPendant()?.topic

    fun startHub() {
        if (hub != null) return
        val p = loadPairing() ?: return
        hub = HubClient(p, queueDir, ::onHubMessage) { online, q -> hubOnline.value = online; queued.value = q }.also { it.connect() }
    }

    fun startPendant() {
        if (pendant != null) return
        val p = loadPendant() ?: return
        pendant = PendantLink(
            p,
            onStatus = { online, text -> pendantOnline.value = online; pendantStatus.value = text },
            onKill = { killSwitch.value = it },
            onCapture = ::onCapture,
        ).also { it.start() }
    }

    // ---------- pendant -> hub ----------
    private fun onCapture(c: Capture) {
        val msg = JSONObject().put("type", "capture").put("id", c.id).put("ts", System.currentTimeMillis() / 1000.0)
        if (c.audio.isNotEmpty()) msg.put("audio", Base64.encodeToString(c.audio, Base64.NO_WRAP))
        if (c.image.isNotEmpty()) {
            msg.put("image", Base64.encodeToString(c.image, Base64.NO_WRAP))
            snapshots.save(c.id, c.image)  // keep the photo in the app too (same id as the hub's Memory entry)
        }
        hub?.sendCapture(msg)
        stage.value = if (hubOnline.value) "sent to hub" else "queued (encrypted)"
    }

    // ---------- hub -> app ----------
    private fun onHubMessage(m: JSONObject) {
        when (m.getString("type")) {
            "state" -> {
                hubFeatures = m.optJSONArray("features")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet()
                entries.clear(); actions.clear()
                m.getJSONArray("entries").let { a -> for (i in 0 until a.length()) entries.add(a.getJSONObject(i).toEntry()) }
                m.getJSONArray("actions").let { a -> for (i in 0 until a.length()) actions.add(a.getJSONObject(i).toAction()) }
            }
            "entry" -> m.getJSONObject("entry").toEntry().let { e -> entries.removeAll { it.id == e.id }; entries.add(e) }
            "action" -> upsertAction(m.getJSONObject("action").toAction())
            "status" -> stage.value = m.getString("stage")
            "haptic" -> pendant?.haptic(m.getString("pattern"))
            "command" -> if (m.optString("cmd") == "snapshot") takeSnapshot()
            "heard" -> heard(m.getString("id"), m.optString("text"))
            "answer" -> { heard(m.getString("id"), "Voice question"); answer(m.getString("id"), m.getString("text")) }
            "search" -> m.getJSONArray("entries").let { a -> searchResults.value = (0 until a.length()).map { a.getJSONObject(it).toEntry() } }
        }
    }

    private fun upsertAction(a: Action) {
        val i = actions.indexOfFirst { it.id == a.id }
        if (i >= 0) actions[i] = a else actions.add(a)
        // Apps live on the phone: once the hub confirms an approved action, hand it to the right app.
        if (a.status != "done" || !approvedHere.remove(a.id)) return
        val r = a.result ?: return
        toast.value = when (a.tool) {
            "create_calendar_event" -> insertCalendarEvent(r)?.let { "Added to $it" } ?: "Calendar permission needed"
            "add_task" -> "Opened in " + handOff(
                r.getString("title") + r.optString("due").let { if (it.isNotBlank()) " (due $it)" else "" },
                listOf("com.google.android.apps.tasks" to "Google Tasks", "com.google.android.keep" to "Google Keep"))
            "append_note" -> "Opened in " + handOff(
                r.getString("text"), listOf("com.google.android.keep" to "Google Keep"))
            else -> return
        }
    }

    fun decide(a: Action, approve: Boolean) {
        if (approve) approvedHere += a.id
        hub?.send(JSONObject().put("type", if (approve) "approve" else "dismiss").put("action_id", a.id))
    }

    fun search(q: String) {
        if (q.isBlank()) searchResults.value = null
        else hub?.send(JSONObject().put("type", "search").put("q", q))
    }

    /**
     * Writes into the phone's Google account calendar (Android syncs it to Google Calendar).
     * Returns where it went, or null without permission / any calendar.
     */
    private fun insertCalendarEvent(r: JSONObject): String? = runCatching {
        val cr = getApplication<Application>().contentResolver
        var best: Pair<Long, String>? = null
        var bestScore = -1
        cr.query(
            C.CONTENT_URI, arrayOf(C._ID, C.ACCOUNT_NAME, C.ACCOUNT_TYPE, C.OWNER_ACCOUNT, C.IS_PRIMARY),
            "${C.VISIBLE} = 1 AND ${C.CALENDAR_ACCESS_LEVEL} >= ${C.CAL_ACCESS_CONTRIBUTOR}", null, null
        )?.use { c ->
            while (c.moveToNext()) {
                val google = c.getString(2) == "com.google"
                // the Google account's own calendar (owner == account) is its primary one
                val score = (if (google) 4 else 0) + (if (c.getString(3) == c.getString(1)) 2 else 0) + (if (c.getInt(4) == 1) 1 else 0)
                if (score > bestScore) {
                    bestScore = score
                    best = c.getLong(0) to (if (google) "Google Calendar (${c.getString(1)})" else "phone calendar")
                }
            }
        }
        val (calId, where) = best ?: return null
        val zone = ZoneId.systemDefault()
        fun millis(s: String) = LocalDateTime.parse(s).atZone(zone).toInstant().toEpochMilli()
        val uri = cr.insert(CalendarContract.Events.CONTENT_URI, ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calId)
            put(CalendarContract.Events.TITLE, r.getString("title"))
            put(CalendarContract.Events.EVENT_LOCATION, r.optString("location"))
            put(CalendarContract.Events.DTSTART, millis(r.getString("start")))
            put(CalendarContract.Events.DTEND, millis(r.getString("end")))
            put(CalendarContract.Events.EVENT_TIMEZONE, zone.id)
            put(CalendarContract.Events.DESCRIPTION, "Created by Pendant MCP")
        }) ?: return null
        cr.insert(CalendarContract.Reminders.CONTENT_URI, ContentValues().apply {
            put(CalendarContract.Reminders.EVENT_ID, uri.lastPathSegment!!.toLong())
            put(CalendarContract.Reminders.MINUTES, 15)
            put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
        })
        where
    }.getOrNull()

    /**
     * Keep and Tasks have no public API for silent writes, so the text is handed to the first
     * installed app (the user taps Save once). Falls back to the share menu.
     */
    private fun handOff(text: String, apps: List<Pair<String, String>>): String {
        val ctx = getApplication<Application>()
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        for ((pkg, label) in apps) {
            val i = Intent(send).setPackage(pkg)
            if (i.resolveActivity(ctx.packageManager) != null) {
                ctx.startActivity(i)
                return label
            }
        }
        ctx.startActivity(Intent.createChooser(send, "Save with").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return "share menu"
    }

    // ---------- vault ----------
    fun panicWipe() {
        hub?.send(JSONObject().put("type", "panic_wipe"))
        hub?.close(); hub = null
        pendant?.stop(); pendant = null
        queueDir.deleteRecursively()
        prefs.edit().clear().putString("theme", themeMode.value).apply()  // keep the look, wipe everything else
        Crypto.destroyKey()
        entries.clear(); actions.clear(); chat.clear(); quests.clear(); snapshots.clear()
        paired.value = false
        pendantPaired.value = false
        toast.value = "Vault wiped and key destroyed"
    }

    override fun onCleared() {
        hub?.close(); pendant?.stop(); recorder.cancel()
    }
}
