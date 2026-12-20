package com.scm.party

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.Presentation
import androidx.media3.transformer.*
import java.io.File
import kotlinx.coroutines.*

internal const val SCM_FILE_LIMIT=100_000_000L
internal class ScmFileTooLarge:Exception()

/** Re-encode on the phone. The temporary MP4 never leaves the private cache. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal suspend fun compactVideo(ctx:Context,uri:Uri,original:Long,progress:(Long)->Unit):File?{
    if(original in 1..524288)return null
    val tmp=File.createTempFile("scm-video-",".mp4",ctx.cacheDir)
    var keep=false
    try{
        val meta=MediaMetadataRetriever()
        val ms:Long
        val short:Int
        val displayHeight:Int
        try{
            meta.setDataSource(ctx,uri)
            ms=meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?:return null
            val width=meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()?:return null
            val height=meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()?:return null
            val rotation=meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull()?:0
            short=minOf(width,height)
            if(short<=0)return null
            displayHeight=if(rotation%180==0)height else width
        }finally{meta.release()}
        if(ms<=0)return null
        val bitrate=(SCM_FILE_LIMIT*7400L/ms-160000L).coerceIn(180000L,2300000L).toInt()
        val edge=minOf(short,if(bitrate<600000)360 else if(bitrate<1200000)540 else 720)
        if(original in 1..SCM_FILE_LIMIT && short<=720 && original*8000L/ms<=bitrate+128000L)return null
        progress(-1)
        withContext(Dispatchers.Main.immediate){
            val result=CompletableDeferred<Unit>()
            val factory=DefaultEncoderFactory.Builder(ctx).setRequestedVideoEncoderSettings(
                VideoEncoderSettings.Builder().setBitrate(bitrate).build()).build()
            val transformer=Transformer.Builder(ctx).setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC).setEncoderFactory(factory)
                .addListener(object:Transformer.Listener{
                    override fun onCompleted(composition:Composition,exportResult:ExportResult){result.complete(Unit)}
                    override fun onError(composition:Composition,exportResult:ExportResult,exportException:ExportException){
                        result.completeExceptionally(exportException)
                    }
                }).build()
            val item=EditedMediaItem.Builder(MediaItem.fromUri(uri))
                .setEffects(Effects(emptyList(),listOf(Presentation.createForHeight((edge.toLong()*displayHeight/short).coerceIn(2L,1920L).toInt()/2*2)))).build()
            try{
                transformer.start(item,tmp.absolutePath)
                val state=ProgressHolder()
                while(!result.isCompleted){
                    if(tmp.length()>SCM_FILE_LIMIT)throw ScmFileTooLarge()
                    if(transformer.getProgress(state)==Transformer.PROGRESS_STATE_AVAILABLE)progress(-1L-state.progress)
                    delay(240)
                }
                result.await()
            }finally{if(!result.isCompleted)transformer.cancel()}
        }
        if(tmp.length()>SCM_FILE_LIMIT)throw ScmFileTooLarge()
        if(tmp.length()==0L||original>0&&tmp.length()>=original)return null
        keep=true
        return tmp
    }catch(e:CancellationException){throw e}
    catch(_:Exception){if(original>SCM_FILE_LIMIT)throw ScmFileTooLarge();return null}
    finally{if(!keep)tmp.delete()}
}
