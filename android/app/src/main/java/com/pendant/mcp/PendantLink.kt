package com.pendant.mcp

import android.os.Handler
import android.os.Looper
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.MqttAsyncClient
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Pendant pairing info scanned from `python -m pendant.pair`. */
data class PendantPairing(val broker: String, val topic: String, val key: String) {
    fun toJson() = JSONObject().put("pendant", broker).put("topic", topic).put("key", key).toString()

    companion object {
        fun parse(s: String) = JSONObject(s).let { PendantPairing(it.getString("pendant"), it.getString("topic"), it.getString("key")) }
    }
}

/** One capture: mu-law voice + JPEG snapshot. */
class Capture(val id: String, val audio: ByteArray, val image: ByteArray)

/**
 * Link to the pendant over MQTT. The Wokwi ESP32-S3 sends taps / kill-switch state,
 * the laptop sends the captured voice + snapshot. Every payload is AES-256-GCM
 * (nonce | ciphertext | tag) with the pairing key, so the public broker sees only noise.
 */
class PendantLink(
    private val p: PendantPairing,
    private val onStatus: (online: Boolean, text: String) -> Unit,
    private val onKill: (Boolean) -> Unit,
    private val onCapture: (Capture) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val key = SecretKeySpec(p.key.chunked(2).map { it.toInt(16).toByte() }.toByteArray(), "AES")
    private val rnd = SecureRandom()
    private val client = MqttAsyncClient(p.broker, "phone-" + Integer.toHexString(rnd.nextInt()), MemoryPersistence())
    private val parts = mutableMapOf<String, MutableMap<String, Array<ByteArray?>>>()
    private var lastSeen = 0L

    private fun seal(data: ByteArray): ByteArray {
        val nonce = ByteArray(12).also { rnd.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce)) }
        return nonce + c.doFinal(data)
    }

    private fun open(blob: ByteArray): ByteArray? = runCatching {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, blob, 0, 12)) }
        c.doFinal(blob, 12, blob.size - 12)
    }.getOrNull()

    private fun status(online: Boolean, text: String) {
        main.post { onStatus(online, text) }
    }

    fun start() {
        client.setCallback(object : MqttCallbackExtended {
            override fun connectComplete(reconnect: Boolean, serverURI: String) {
                client.subscribe(arrayOf("${p.topic}/ev", "${p.topic}/cap"), intArrayOf(1, 1))
                send(JSONObject().put("cmd", "hello")) // ask the pendant for its current state
                status(false, "Waiting for pendant...")
            }

            override fun connectionLost(cause: Throwable?) {
                status(false, "Pendant link lost, retrying...")
            }
            override fun deliveryComplete(token: IMqttDeliveryToken?) {}
            override fun messageArrived(topic: String, message: MqttMessage) {
                val data = open(message.payload) ?: return // not encrypted with our key: ignore
                if (topic.endsWith("/cap")) onPart(data) else onEvent(JSONObject(String(data)))
            }
        })
        client.connect(MqttConnectOptions().apply {
            isAutomaticReconnect = true
            isCleanSession = true
            keepAliveInterval = 20
        })
        main.post(object : Runnable { // pendant heartbeats every 10 s; 25 s of silence = offline
            override fun run() {
                if (lastSeen > 0 && System.currentTimeMillis() - lastSeen > 25_000) status(false, "Pendant offline")
                main.postDelayed(this, 5000)
            }
        })
    }

    private fun onEvent(e: JSONObject) {
        lastSeen = System.currentTimeMillis()
        when (e.optString("ev")) {
            "state" -> { main.post { onKill(e.optBoolean("kill")) }; status(true, "Pendant online") }
            "tap" -> status(true, "Pendant listening...")
            "photo" -> status(true, "Pendant taking snapshot...")
            "blocked" -> status(true, "Tap ignored: moving")
        }
    }

    /** Reassemble chunked capture parts: header json \n bytes. */
    private fun onPart(data: ByteArray) {
        val nl = data.indexOf('\n'.code.toByte())
        val h = JSONObject(String(data, 0, nl))
        val id = h.getString("id")
        val byPart = parts.getOrPut(id) {
            val names = h.getJSONArray("parts")
            (0 until names.length()).associate { names.getString(it) to arrayOfNulls<ByteArray>(0) }.toMutableMap()
        }
        val name = h.getString("part")
        if (byPart[name].isNullOrEmpty()) byPart[name] = arrayOfNulls(h.getInt("total"))
        byPart[name]!![h.getInt("seq")] = data.copyOfRange(nl + 1, data.size)
        val got = byPart.values.sumOf { a -> a.count { it != null } }
        val need = byPart.values.sumOf { it.size }
        status(true, "Receiving capture ${100 * got / maxOf(need, 1)}%")
        if (byPart.values.all { a -> a.isNotEmpty() && a.all { it != null } }) {
            parts.remove(id)
            fun join(n: String) = ByteArrayOutputStream().apply { byPart[n]?.forEach { write(it!!) } }.toByteArray()
            val cap = Capture(id, join("audio"), join("image"))
            status(true, "Pendant online")
            main.post { onCapture(cap) }
        }
    }

    fun send(cmd: JSONObject) {
        if (client.isConnected) client.publish("${p.topic}/cmd", seal(cmd.toString().toByteArray()), 1, false)
    }

    fun haptic(pattern: String) = send(JSONObject().put("cmd", "haptic").put("pattern", pattern))

    fun stop() = runCatching { client.disconnect() }
}
