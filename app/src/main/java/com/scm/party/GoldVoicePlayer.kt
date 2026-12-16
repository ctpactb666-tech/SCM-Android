package com.scm.party

import android.content.Context
import android.media.MediaPlayer
import java.io.File

internal class GoldVoicePlayer(private val context: Context) : AutoCloseable {
    private var player: MediaPlayer? = null
    private var file: File? = null

    fun play(audio: ByteArray, onEnd: () -> Unit, onError: () -> Unit) {
        close()
        require(audio.isNotEmpty() && audio.size <= GoldVoiceApi.MAX_BYTES)
        try {
            val target = File.createTempFile("scm_play_", ".m4a", context.cacheDir)
            file = target
            target.writeBytes(audio)
            val p = MediaPlayer()
            player = p
            p.setDataSource(target.absolutePath)
            p.setOnPreparedListener { if (player === it) it.start() }
            p.setOnCompletionListener { if (player === it) { close(); onEnd() } }
            p.setOnErrorListener { source, _, _ ->
                if (player === source) { close(); onError() }
                true
            }
            p.prepareAsync()
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    override fun close() {
        val p = player
        player = null
        if (p != null) runCatching { p.release() }
        file?.delete()
        file = null
    }
}
