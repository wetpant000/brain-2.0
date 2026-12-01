package com.pendant.mcp

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import java.io.ByteArrayOutputStream
import kotlin.math.abs

/**
 * Records a spoken question as 16 kHz mono 16-bit PCM. Stops by itself 1.5 s after you stop talking,
 * after 6 s of silence, or at 15 s. The audio goes to the Home Hub's Whisper; it is never stored.
 */
class VoiceRecorder(private val onLevel: (Float) -> Unit, private val onDone: (ByteArray) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var stopRequested = false
    @Volatile private var cancelled = false

    @SuppressLint("MissingPermission") // the chat screen asks for RECORD_AUDIO before calling start()
    fun start() {
        stopRequested = false
        cancelled = false
        Thread {
            val rate = 16000
            val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, 6400))
            val out = ByteArrayOutputStream()
            val frame = ShortArray(1600) // 100 ms
            val bytes = ByteArray(3200)
            val start = System.currentTimeMillis()
            var lastVoice = start
            var heard = false
            try {
                rec.startRecording()
                while (!stopRequested) {
                    val n = rec.read(frame, 0, frame.size)
                    if (n <= 0) break
                    var sum = 0L
                    for (i in 0 until n) {
                        val v = frame[i].toInt()
                        bytes[2 * i] = (v and 0xFF).toByte()          // little-endian, as the hub expects
                        bytes[2 * i + 1] = ((v shr 8) and 0xFF).toByte()
                        sum += abs(v)
                    }
                    out.write(bytes, 0, 2 * n)
                    val level = sum / n
                    main.post { onLevel((level / 3000f).coerceIn(0f, 1f)) }
                    val now = System.currentTimeMillis()
                    if (level > 600) { heard = true; lastVoice = now }
                    if (heard && now - lastVoice > 1500) break   // finished speaking
                    if (!heard && now - start > 6000) break      // nothing said
                    if (now - start > 15000) break               // hard limit
                }
            } catch (e: Exception) {
                heard = false
            } finally {
                runCatching { rec.stop() }
                rec.release()
            }
            val audio = if (heard) out.toByteArray() else ByteArray(0)
            if (!cancelled) main.post { onDone(audio) }
        }.start()
    }

    /** Stop now and send what was recorded. */
    fun stop() {
        stopRequested = true
    }

    /** Stop and throw the recording away. */
    fun cancel() {
        cancelled = true
        stopRequested = true
    }
}
