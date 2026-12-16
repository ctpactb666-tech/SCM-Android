package com.scm.party

import android.util.Base64
import org.json.JSONObject

internal object GoldVoiceApi {
    const val MAX_BYTES = 720000
    const val MIN_DURATION_MS = 250
    const val MAX_DURATION_MS = 180000

    fun isVoice(message: JSONObject): Boolean =
        message.optString("kind") == "voice" || message.optInt("voice_duration_ms") > 0

    suspend fun send(token: String, room: String, audio: ByteArray, durationMs: Int,
                     clientKey: String, replyTo: Long? = null): JSONObject {
        require(audio.isNotEmpty() && audio.size <= MAX_BYTES)
        require(durationMs in MIN_DURATION_MS..MAX_DURATION_MS)
        require(clientKey.matches(Regex("[a-f0-9]{32}")))
        val payload = JSONObject().put("room", room)
            .put("audio", Base64.encodeToString(audio, Base64.NO_WRAP))
            .put("duration_ms", durationMs).put("client_key", clientKey)
        if (replyTo != null && replyTo > 0) payload.put("reply_to", replyTo)
        // Retry only transient transport/server failures with the identical idempotency key.
        repeat(3) { attempt ->
            try {
                return goldHttp("/chat/voice_send", token, payload, readMs=75000).json()
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                val transient = e is java.io.IOException && e !is javax.net.ssl.SSLException ||
                    e is ApiError && e.status in listOf(502,503,504)
                if (!transient || attempt == 2) throw e
                kotlinx.coroutines.delay(1000L * (attempt + 1))
            }
        }
        error("Voice retry exhausted")
    }

    suspend fun receive(token: String, room: String, id: Long): ByteArray {
        require(id > 0)
        val response = goldHttp("/chat/voice_get", token,
            JSONObject().put("room", room).put("id", id), max = 1024 * 1024).json()
        require(response.optString("mime") == "audio/mp4")
        val encoded = response.getString("audio")
        require(encoded.length <= ((MAX_BYTES + 2) / 3) * 4)
        return Base64.decode(encoded, Base64.DEFAULT).also {
            require(it.isNotEmpty() && it.size <= MAX_BYTES)
        }
    }
}
