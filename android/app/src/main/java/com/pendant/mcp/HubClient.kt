package com.pendant.mcp

import android.os.Handler
import android.os.Looper
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/** Pairing info scanned from the hub's QR code. */
data class Pairing(val url: String, val token: String, val fp: String) {
    fun toJson() = JSONObject().put("url", url).put("token", token).put("fp", fp).toString()

    companion object {
        fun parse(s: String) = JSONObject(s).let { Pairing(it.getString("url"), it.getString("token"), it.getString("fp")) }
    }
}

/**
 * Secure WebSocket to the Home Hub.
 * - TLS is pinned to the hub's own certificate fingerprint from the QR code (no other server is trusted).
 * - When the hub is unreachable, captures are stored Keystore-encrypted in a queue and flushed on reconnect.
 */
class HubClient(
    private val pairing: Pairing,
    private val queueDir: File,
    private val onMessage: (JSONObject) -> Unit,
    private val onState: (connected: Boolean, queued: Int) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private var ws: WebSocket? = null
    private var connected = false
    private var closed = false

    private val pinnedTrust = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            val fp = MessageDigest.getInstance("SHA-256").digest(chain[0].encoded).joinToString("") { "%02x".format(it) }
            if (fp != pairing.fp) throw CertificateException("Hub certificate does not match the paired hub")
        }
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private val http = OkHttpClient.Builder()
        .sslSocketFactory(SSLContext.getInstance("TLS").apply { init(null, arrayOf(pinnedTrust), null) }.socketFactory, pinnedTrust)
        .hostnameVerifier { _, _ -> true } // identity is proven by the pinned fingerprint instead
        .pingInterval(15, TimeUnit.SECONDS)
        .build()

    init {
        queueDir.mkdirs()
    }

    fun connect() {
        if (closed) return
        val req = Request.Builder().url("${pairing.url}?token=${pairing.token}").build()
        ws = http.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                connected = true
                flushQueue()
                report()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val msg = JSONObject(text)
                main.post { onMessage(msg) }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = retry()
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = retry()
        })
    }

    private fun retry() {
        connected = false
        report()
        if (!closed) main.postDelayed({ connect() }, 3000)
    }

    private fun report() = main.post { onState(connected, queueDir.listFiles()?.size ?: 0) }

    fun send(msg: JSONObject) {
        ws?.takeIf { connected }?.send(msg.toString())
    }

    /** Captures go through here: sent live, or encrypted into the offline queue. */
    fun sendCapture(msg: JSONObject) {
        if (connected && ws?.send(msg.toString()) == true) return
        File(queueDir, "${msg.getString("id")}.enc").writeBytes(Crypto.encrypt(msg.toString().toByteArray()))
        report()
    }

    private fun flushQueue() {
        queueDir.listFiles()?.sortedBy { it.lastModified() }?.forEach { f ->
            val msg = String(Crypto.decrypt(f.readBytes()))
            if (ws?.send(msg) == true) f.delete()
        }
    }

    fun close() {
        closed = true
        ws?.close(1000, null)
    }
}
