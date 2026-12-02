package com.scm.party

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Local audio only: bounded PCM memory, no files, no socket and no transmission. */
internal object ScmMicLoopback {
    data class Clip(val rate:Int,val samples:ShortArray) {
        val peak:Int get()=samples.maxOfOrNull{abs(it.toInt())}?:0
    }

    @SuppressLint("MissingPermission")
    suspend fun record(held:()->Boolean,onRecording:()->Unit):Clip {
        var lastFailure:Exception?=null
        for(source in listOf(MediaRecorder.AudioSource.MIC,MediaRecorder.AudioSource.VOICE_RECOGNITION,MediaRecorder.AudioSource.VOICE_COMMUNICATION)){
            for(rate in listOf(48000,44100,16000)){
                currentCoroutineContext().ensureActive()
                if(!held())return Clip(rate,ShortArray(0))
                var recorder:AudioRecord?=null
                try{
                    val minimum=AudioRecord.getMinBufferSize(rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
                    if(minimum<=0)continue
                    val input=AudioRecord(source,rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,max(minimum*2,rate/5))
                    recorder=input
                    check(input.state==AudioRecord.STATE_INITIALIZED){"Устройство записи не инициализировано"}
                    input.startRecording()
                    check(input.recordingState==AudioRecord.RECORDSTATE_RECORDING){"Микрофон занят или недоступен"}
                    val samples=ShortArray(rate*8)
                    var size=0
                    var emptyReads=0
                    onRecording()
                    while(held()&&size<samples.size){
                        currentCoroutineContext().ensureActive()
                        val n=input.read(samples,size,min(rate/50,samples.size-size),AudioRecord.READ_BLOCKING)
                        check(n>=0){"Ошибка AudioRecord: "+n}
                        if(n==0){check(++emptyReads<25){"Микрофон не передал данные"};delay(20)}else{size+=n;emptyReads=0}
                    }
                    return Clip(rate,samples.copyOf(size))
                }catch(e:CancellationException){throw e}
                catch(e:Exception){lastFailure=e}
                finally{runCatching{recorder?.stop()};runCatching{recorder?.release()}}
            }
        }
        throw IllegalStateException(lastFailure?.message?:"Не найден поддерживаемый режим записи",lastFailure)
    }

    suspend fun play(clip:Clip,volume:Float){
        val minimum=AudioTrack.getMinBufferSize(clip.rate,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT)
        check(minimum>0){"Неподдерживаемая частота воспроизведения"}
        val track=AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(clip.rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(max(minimum*2,clip.rate/5))
            .setTransferMode(AudioTrack.MODE_STREAM).build()
        try{
            check(track.state==AudioTrack.STATE_INITIALIZED){"Устройство воспроизведения не инициализировано"}
            track.setVolume(volume.coerceIn(0f,1f))
            track.play()
            check(track.playState==AudioTrack.PLAYSTATE_PLAYING){"Воспроизведение не запущено"}
            var sent=0
            while(sent<clip.samples.size){
                currentCoroutineContext().ensureActive()
                val count=track.write(clip.samples,sent,min(clip.rate/10,clip.samples.size-sent),AudioTrack.WRITE_BLOCKING)
                check(count>0){"Ошибка AudioTrack: "+count}
                sent+=count
            }
            // Do not truncate the last queued samples by stopping immediately after write.
            val deadline=android.os.SystemClock.elapsedRealtime()+clip.samples.size*1000L/clip.rate+1500L
            while(track.playbackHeadPosition.toLong()<clip.samples.size&&android.os.SystemClock.elapsedRealtime()<deadline){
                currentCoroutineContext().ensureActive()
                delay(25)
            }
            check(track.playbackHeadPosition.toLong()>=clip.samples.size){"Звуковой поток остановился до окончания записи"}
        }finally{runCatching{track.stop()};runCatching{track.release()}}
    }
}
