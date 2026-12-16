package com.scm.party

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/** Local recording only. Upload requires the authenticated SCM server voice API. */
internal class ScmVoiceRecorder(private val context: Context): AutoCloseable {
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    val recording: Boolean get() = recorder != null

    @Suppress("DEPRECATION")
    fun start(onLimit: () -> Unit) {
        check(!recording)
        check(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
        discard()
        val output = File.createTempFile("scm_voice_", ".m4a", context.cacheDir)
        file = output
        try {
            val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
            recorder = r
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(24000)
            r.setAudioEncodingBitRate(32000)
            r.setMaxDuration(180000)
            r.setOutputFile(output.absolutePath)
            r.setOnInfoListener { source, what, _ ->
                if (source === recorder && what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) onLimit()
            }
            r.prepare()
            r.start()
        } catch (e: Exception) {
            discard()
            throw e
        }
    }

    fun finish(): File? {
        val r = recorder ?: return null
        recorder = null
        val ok = try { r.stop(); true } catch (_: RuntimeException) { false }
        finally { runCatching { r.release() } }
        if (!ok || file?.length() == 0L) { discard(); return null }
        return file
    }

    fun discard() {
        val r = recorder
        recorder = null
        if (r != null) {
            runCatching { r.stop() }
            runCatching { r.release() }
        }
        file?.delete()
        file = null
    }

    override fun close() = discard()
}
