package com.scm.party

import android.content.Context
import android.media.MediaPlayer
import java.io.File

internal class GoldVoicePlayer(private val context: Context) : AutoCloseable {
    private var player: MediaPlayer? = null
    private var file: File? = null
    private var prepared = false
    var speed = 1f
        private set
    fun togglePause(): Boolean? {
        if(!prepared)return null
        val p=player?:return null
        return if(p.isPlaying){p.pause();true}else{p.start();false}
    }
    fun positionMs(): Int = if(prepared) runCatching { player?.currentPosition ?: 0 }.getOrDefault(0) else 0
    fun durationMs(): Int = if(prepared) runCatching { player?.duration ?: 0 }.getOrDefault(0) else 0
    fun seek(ms: Int) { if(prepared) player?.seekTo(ms.coerceIn(0,durationMs())) }
    fun changeSpeed(value: Float) { require(value in listOf(1f,1.5f,2f)); speed=value; if(prepared) player?.let { val wasPlaying=it.isPlaying; it.playbackParams=it.playbackParams.setSpeed(value); if(!wasPlaying)it.pause() } }

    fun play(audio: ByteArray, onEnd: () -> Unit, onError: () -> Unit) {
        GoldVoiceStore.cleanInterruptedFiles(context)
        close()
        require(audio.isNotEmpty() && audio.size <= GoldVoiceApi.MAX_BYTES)
        try {
            val target = File.createTempFile("scm_play_", ".m4a", context.cacheDir)
            file = target
            target.writeBytes(audio)
            val p = MediaPlayer()
            player = p
            p.setDataSource(target.absolutePath)
            p.setOnPreparedListener { if (player === it) { try { prepared=true; it.start(); changeSpeed(speed) } catch(e: Exception) { close(); onError() } } }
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
        prepared = false
        if (p != null) runCatching { p.release() }
        file?.delete()
        file = null
    }
}
