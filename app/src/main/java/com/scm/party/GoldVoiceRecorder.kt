package com.scm.party

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import java.io.File

internal class GoldVoiceRecorder(private val context: Context, private val direct:Boolean=false) : AutoCloseable {
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var started = 0L
    private var pausedAt = 0L
    private var pausedTotal = 0L

    fun elapsedMs(): Long = if (started == 0L) 0L else ((if (pausedAt > 0) pausedAt else SystemClock.elapsedRealtime()) - started - pausedTotal).coerceAtLeast(0L)
    fun amplitude(): Int = if (pausedAt > 0) 0 else runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)
    fun pause() { check(pausedAt == 0L); checkNotNull(recorder).pause(); pausedAt = SystemClock.elapsedRealtime() }
    fun resume() { check(pausedAt > 0L); checkNotNull(recorder).resume(); pausedTotal += SystemClock.elapsedRealtime() - pausedAt; pausedAt = 0L }

    data class Recording(val audio: ByteArray, val durationMs: Int)

    @Suppress("DEPRECATION")
    fun start(onLimit: () -> Unit) {
        GoldVoiceStore.cleanInterruptedFiles(context)
        close()
        check(ScmMicLease.acquire(this)) {"Микрофон занят рацией"}
        try {
            val target = File.createTempFile("scm_voice_", ".m4a", context.cacheDir)
            file = target
            val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
            recorder = r
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(16000)
            r.setAudioEncodingBitRate(24000)
            if(!direct) r.setMaxDuration(GoldVoiceApi.MAX_DURATION_MS - 1000)
            r.setMaxFileSize(((if(direct) DIRECT_BYTES else GoldVoiceApi.MAX_BYTES) - 16000).toLong())
            r.setOutputFile(target.absolutePath)
            r.setOnInfoListener { source, what, _ ->
                if (recorder === source && (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED ||
                    what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED)) onLimit()
            }
            r.prepare()
            r.start()
            started = SystemClock.elapsedRealtime()
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    fun finish(): Recording {
        val r = checkNotNull(recorder)
        val target = checkNotNull(file)
        val duration = elapsedMs().coerceAtMost(if(direct) Int.MAX_VALUE.toLong() else GoldVoiceApi.MAX_DURATION_MS.toLong()).toInt()
        try {
            r.stop()
            require(duration >= GoldVoiceApi.MIN_DURATION_MS)
            require(target.length() in 1L..(if(direct) DIRECT_BYTES else GoldVoiceApi.MAX_BYTES).toLong())
            return Recording(target.readBytes(), duration)
        } finally {
            close()
        }
    }

    companion object { const val DIRECT_BYTES = 2 * 1024 * 1024 }

    override fun close() {
        val r = recorder
        recorder = null
        if (r != null) {
            runCatching { r.reset() }
            runCatching { r.release() }
        }
        file?.delete()
        file = null
        started = 0L
        pausedAt = 0L
        pausedTotal = 0L
        ScmMicLease.release(this)
    }
}
