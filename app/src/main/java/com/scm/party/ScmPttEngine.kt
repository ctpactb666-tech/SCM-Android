package com.scm.party

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.*
import android.media.audiofx.NoiseSuppressor
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.BufferOverflow
import okhttp3.*
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max

/** One PTT session. Audio stays on the dedicated Assistant host. UI operations run on Main. */
internal class ScmPttEngine(
    private val context:Context, private val token:String, private val scope:CoroutineScope,
    private val changed:()->Unit, private val denied:()->Unit
){
    companion object{
        private const val URL="wss://bot-1789416187-8030-ivan-amen.bothost.tech/ws/party-radio"
        private val http=OkHttpClient.Builder().connectTimeout(12,TimeUnit.SECONDS).readTimeout(0,TimeUnit.SECONDS).pingInterval(20,TimeUnit.SECONDS).build()
    }
    var connected=false;private set
    var status="Отключено";private set
    var speaker="";private set
    var speakerId="";private set
    var ownId="";private set
    var role="user";private set
    var members=emptyList<JSONObject>();private set
    var mic=true;private set
    var sound=true;private set
    @Volatile private var output=0.75f
    @Volatile var noise=true
    var active=false;private set
    private var held=false
    var testMode=false;private set
    var testStatus="";private set
    @Volatile private var testHeld=false
    private var testJob:Job?=null
    private var captureCleanup:Job?=null
    private var socket:WebSocket?=null
    private var runner:Job?=null
    private var playback:Job?=null
    private var capture:Job?=null
    private var generation=0
    private val captureEpoch=AtomicInteger()
    private val recording=AtomicBoolean(false)
    private var frames:Channel<ByteArray>?=null
    private fun send(type:String,vararg fields:Pair<String,Any?>)=socket?.send(json("type" to type,*fields).toString())==true
    fun volume(value:Int){output=value.coerceIn(0,100)/100f}
    fun mic(value:Boolean){mic=value;if(!value)up();sendAudio();changed()}
    fun sound(value:Boolean){sound=value;if(!value)frames?.let{q->while(q.tryReceive().isSuccess){}};sendAudio();changed()}
    private fun sendAudio(){if(connected)send("audio_state","mic_enabled" to mic,"speaker_enabled" to sound)}
    fun toggle(){if(active)disconnect() else connect()}
    fun connect(){
        if(active)return
        active=true;status="Подключение…";changed()
        runner=scope.launch{
            var backoff=1500L
            while(isActive&&active&&goldVault(context).read()==token){
                try{
                    val ticket=gold("/radio/grant",token,JSONObject()).str("ticket")
                    require(ticket.isNotBlank())
                    val end=CompletableDeferred<Unit>()
                    val id=++generation
                    val ws=http.newWebSocket(Request.Builder().url(URL).header("Authorization","Bearer $ticket").build(),object:WebSocketListener(){
                        override fun onOpen(webSocket:WebSocket,response:Response){scope.launch{if(id==generation){status="Проверка подключения…";changed()}else webSocket.cancel()}}
                        override fun onMessage(webSocket:WebSocket,text:String){scope.launch{if(id==generation)runCatching{handle(JSONObject(text))}}}
                        override fun onMessage(webSocket:WebSocket,bytes:ByteString){scope.launch{if(id==generation&&sound&&connected&&!testMode)frames?.trySend(bytes.toByteArray())}}
                        override fun onFailure(webSocket:WebSocket,t:Throwable,response:Response?){end.complete(Unit)}
                        override fun onClosing(webSocket:WebSocket,code:Int,reason:String){webSocket.close(code,reason);end.complete(Unit)}
                        override fun onClosed(webSocket:WebSocket,code:Int,reason:String){end.complete(Unit)}
                    })
                    socket=ws
                    try{
                        while(isActive&&active&&!end.isCompleted){
                            val closed=withTimeoutOrNull(45000){end.await();true}?:false
                            if(closed)break
                            val fresh=gold("/radio/grant",token,JSONObject()).str("ticket")
                            if(!ws.send(json("type" to "refresh","ticket" to fresh).toString()))break
                        }
                    }finally{ws.cancel();if(generation==id){generation++;socket=null;resetConnection()}}
                    backoff=1500L
                }catch(e:CancellationException){throw e}
                catch(e:ApiError){if(e.status==401||e.status==403){active=false;denied();return@launch}}
                catch(_:Exception){}
                if(active){status="Переподключение…";changed();delay(backoff);backoff=(backoff*2).coerceAtMost(30000L)}
            }
        }
        val q=Channel<ByteArray>(5,BufferOverflow.DROP_OLDEST);frames=q
        playback=scope.launch(Dispatchers.IO){
            var track:AudioTrack?=null
            try{
                val buffer=max(AudioTrack.getMinBufferSize(16000,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT),8192)
                track=AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).setAudioFormat(AudioFormat.Builder().setSampleRate(16000).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()).setBufferSizeInBytes(buffer).setTransferMode(AudioTrack.MODE_STREAM).build()
                track.play()
                for(data in q){track.setVolume(output);track.write(data,0,data.size)}
            }catch(e:CancellationException){throw e}catch(_:Exception){}finally{runCatching{track?.stop()};track?.release()}
        }
    }
    private fun handle(o:JSONObject){
        when(o.str("type")){
            "welcome"->{connected=true;ownId=o.str("user_id");role=o.str("role");status="Подключено";sendAudio()}
            "members"->{members=o.rows("members");val own=members.firstOrNull{it.str("user_id")==ownId};if(own!=null)role=own.str("role");val s=members.firstOrNull{it.optBoolean("speaking")};speakerId=s?.str("user_id").orEmpty();speaker=s?.str("name").orEmpty();if(own?.optLong("muted_until")?.let{it>System.currentTimeMillis()/1000}==true)up()}
            "speaker"->{if(o.optBoolean("speaking")){speakerId=o.str("user_id");speaker=o.str("name");if(speakerId==ownId){if(held&&mic&&!testMode)captureStart()else send("ptt_stop")}}else if(speakerId==o.str("user_id")){speakerId="";speaker="";stopCapture()}}
            "muted","channel_busy"->{held=false;stopCapture();status=if(o.str("type")=="muted")"Микрофон ограничен" else "Эфир занят"}
        }
        changed()
    }
    fun down(){
        if(testMode){testDown();return}
        if(testJob?.isActive==true)return
        if(held||!connected||!mic||speakerId.isNotBlank()&&speakerId!=ownId)return
        if(ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)return
        held=true;if(!send("ptt_start"))held=false
    }
    fun up(){if(testMode){testHeld=false;return};val wasHeld=held;held=false;stopCapture();if(wasHeld||speakerId==ownId&&ownId.isNotBlank())send("ptt_stop")}
    @SuppressLint("MissingPermission")
    private fun captureStart(){
        if(recording.getAndSet(true))return
        val ws=socket?:run{recording.set(false);return}
        val epoch=captureEpoch.incrementAndGet()
        capture=scope.launch(Dispatchers.IO){
            var rec:AudioRecord?=null;var suppress:NoiseSuppressor?=null
            try{
                val buffer=max(AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT),4096)
                val recorder=AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,buffer)
                rec=recorder
                check(recorder.state==AudioRecord.STATE_INITIALIZED)
                if(noise&&NoiseSuppressor.isAvailable())suppress=runCatching{NoiseSuppressor.create(recorder.audioSessionId)?.apply{enabled=true}}.getOrNull()
                if(captureEpoch.get()!=epoch)return@launch
                recorder.startRecording()
                val b=ByteArray(640)
                while(isActive&&captureEpoch.get()==epoch&&recording.get()){
                    val n=recorder.read(b,0,b.size)
                    if(n<0)break
                    if(n>0&&captureEpoch.get()==epoch&&recording.get()&&ws.queueSize()<32000&&!ws.send(b.toByteString(0,n)))break
                }
            }catch(_:Exception){}finally{
                runCatching{rec?.stop()};suppress?.release();rec?.release()
                scope.launch{if(captureEpoch.get()==epoch){recording.set(false);up();changed()}}
            }
        }
    }
    private fun stopCapture(){captureEpoch.incrementAndGet();recording.set(false);capture?.let{it.cancel();captureCleanup=it};capture=null}
    fun toggleTest(){
        if(testMode){cancelTest();return}
        up();testMode=true;testStatus="Удерживайте микрофон и произнесите «раз, два»"
        frames?.let{q->while(q.tryReceive().isSuccess){}}
        changed()
    }
    fun cancelTest(){
        testHeld=false;testMode=false;testJob?.cancel();testStatus="";changed()
    }
    @SuppressLint("MissingPermission")
    private fun testDown(){
        if(!testMode||testJob?.isActive==true)return
        if(ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){testStatus="Нет разрешения микрофона";changed();return}
        testHeld=true;testStatus="Запись… отпустите для прослушивания";changed()
        val previous=captureCleanup
        testJob=scope.launch{
            try{
                previous?.join()
                val pcm=withContext(Dispatchers.IO){
                    val result=java.io.ByteArrayOutputStream()
                    val buffer=max(AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT),4096)
                    val rec=AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,buffer)
                    try{
                        check(rec.state==AudioRecord.STATE_INITIALIZED)
                        if(!testHeld)return@withContext ByteArray(0)
                        rec.startRecording()
                        val frame=ByteArray(640)
                        while(isActive&&testHeld&&result.size()<256000){
                            val n=rec.read(frame,0,frame.size)
                            if(n<0)error("AudioRecord read failed")
                            if(n>0)result.write(frame,0,n)
                        }
                        result.toByteArray()
                    }finally{runCatching{rec.stop()};rec.release()}
                }
                testHeld=false
                if(pcm.size<3200){testStatus="Слишком короткая запись. Повторите.";changed();return@launch}
                testStatus="Воспроизведение вашей записи…";changed()
                withContext(Dispatchers.IO){
                    val track=AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).setAudioFormat(AudioFormat.Builder().setSampleRate(16000).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()).setBufferSizeInBytes(max(pcm.size,AudioTrack.getMinBufferSize(16000,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT))).setTransferMode(AudioTrack.MODE_STATIC).build()
                    try{
                        check(track.state==AudioTrack.STATE_INITIALIZED)
                        check(track.write(pcm,0,pcm.size)==pcm.size)
                        track.setVolume(output);track.play()
                        delay(pcm.size*1000L/32000+150L)
                    }finally{runCatching{track.stop()};track.release()}
                }
                testStatus="Проверка завершена. Слышно ваш голос?";changed()
            }catch(e:CancellationException){throw e}
            catch(_:Exception){testStatus="Не удалось записать или воспроизвести звук";changed()}
            finally{testHeld=false}
        }
    }
    fun moderate(uid:String,mute:Boolean,minutes:Int=15){
        if(connected&&isStaffRole(role))send(if(mute)"mute" else "unmute","user_id" to uid,"minutes" to minutes)
    }
    private fun resetConnection(){held=false;stopCapture();connected=false;speaker="";speakerId="";ownId="";members=emptyList();role="user";changed()}
    fun disconnect(){cancelTest();active=false;up();generation++;runner?.cancel();runner=null;socket?.cancel();socket=null;frames?.close();frames=null;playback?.cancel();playback=null;status="Отключено";resetConnection()}
}
