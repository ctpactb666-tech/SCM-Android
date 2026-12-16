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
    @Volatile private var level=0f
    @Volatile private var levelAt=0L
    fun voiceLevel():Float=if(android.os.SystemClock.elapsedRealtime()-levelAt<300L)level else 0f
    private fun measureLevel(bytes:ByteArray,count:Int=bytes.size){
        var total=0.0;var samples=0;var i=0
        while(i+1<count){val s=((bytes[i].toInt() and 255) or (bytes[i+1].toInt() shl 8)).toShort().toInt();total+=s.toDouble()*s;samples++;i+=2}
        if(samples>0){level=(kotlin.math.sqrt(total/samples).toFloat()/8192f).coerceIn(0f,1f);levelAt=android.os.SystemClock.elapsedRealtime()}
    }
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
    var transmitting=false;private set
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
                        override fun onMessage(webSocket:WebSocket,bytes:ByteString){scope.launch{if(id==generation&&connected&&!testMode){val pcm=bytes.toByteArray();measureLevel(pcm);if(sound)frames?.trySend(pcm)}}}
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
        startPlayback(q)
    }
    private var playbackCleanup:Job?=null
    private fun startPlayback(q:Channel<ByteArray>){
        if(!active||testMode||playback?.isActive==true)return
        playback=scope.launch(Dispatchers.IO){
            var track:AudioTrack?=null
            try{
                // Do not occupy an audio output when the radio is silent.
                while(isActive){
                    val first=q.receiveCatching().getOrNull()?:break
                    try{
                        val buffer=max(AudioTrack.getMinBufferSize(16000,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT),8192)
                        val outputTrack=AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).setAudioFormat(AudioFormat.Builder().setSampleRate(16000).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()).setBufferSizeInBytes(buffer).setTransferMode(AudioTrack.MODE_STREAM).build()
                        track=outputTrack
                        check(outputTrack.state==AudioTrack.STATE_INITIALIZED)
                        outputTrack.play()
                        var data:ByteArray?=first
                        while(isActive&&data!=null){
                            val frame=data
                            outputTrack.setVolume(output)
                            val written=outputTrack.write(frame,0,frame.size)
                            if(written<0)break
                            data=withTimeoutOrNull(450){q.receiveCatching().getOrNull()}
                        }
                    }finally{runCatching{track?.stop()};track?.release();track=null}
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){android.util.Log.w("SCMRadio","Radio playback failed",e)}
            finally{runCatching{track?.stop()};track?.release()}
        }
    }
    private fun stopPlayback(){
        playback?.let{it.cancel();playbackCleanup=it};playback=null
        frames?.let{q->while(q.tryReceive().isSuccess){}}
    }
    private fun resumePlayback(){
        val old=playbackCleanup
        val test=testJob
        scope.launch{
            old?.join();test?.join()
            if(active&&!testMode)frames?.let{startPlayback(it)}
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
        if(ScmMicLease.busy()){status="Микрофон занят голосовым сообщением";changed();return}
        held=true;if(!send("ptt_start"))held=false
    }
    fun up(){if(testMode){testHeld=false;return};val wasHeld=held;held=false;stopCapture();if(wasHeld||speakerId==ownId&&ownId.isNotBlank())send("ptt_stop");changed()}
    @SuppressLint("MissingPermission")
    private fun captureStart(){
        if(testMode||testJob?.isActive==true||recording.getAndSet(true))return
        val ws=socket?:run{recording.set(false);return}
        val epoch=captureEpoch.incrementAndGet()
        val previous=captureCleanup
        capture=scope.launch(Dispatchers.IO){
            previous?.join()
            var rec:AudioRecord?=null;var suppress:NoiseSuppressor?=null
            val lease=Any()
            try{
                check(ScmMicLease.acquire(lease)){"Микрофон занят голосовым сообщением"}
                val buffer=max(AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT),4096)
                val recorder=AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,buffer)
                rec=recorder
                check(recorder.state==AudioRecord.STATE_INITIALIZED)
                if(noise&&NoiseSuppressor.isAvailable())suppress=runCatching{NoiseSuppressor.create(recorder.audioSessionId)?.apply{enabled=true}}.getOrNull()
                if(captureEpoch.get()!=epoch)return@launch
                recorder.startRecording()
                check(recorder.recordingState==AudioRecord.RECORDSTATE_RECORDING){"Микрофон не запущен"}
                val b=ByteArray(640)
                while(isActive&&captureEpoch.get()==epoch&&recording.get()){
                    val n=recorder.read(b,0,b.size)
                    if(n<0)break
                    if(n>0&&captureEpoch.get()==epoch&&recording.get()){measureLevel(b,n);if(ws.queueSize()<32000){if(!ws.send(b.toByteString(0,n)))break;if(!transmitting)scope.launch{if(captureEpoch.get()==epoch&&recording.get()&&!transmitting){transmitting=true;changed()}}}}
                }
            }catch(e:CancellationException){throw e}catch(e:Exception){android.util.Log.w("SCMRadio","PTT capture failed",e);scope.launch{if(captureEpoch.get()==epoch){status="Микрофон: "+(e.message?.take(80)?:"ошибка записи");changed()}}}finally{
                runCatching{rec?.stop()};runCatching{suppress?.release()};runCatching{rec?.release()};ScmMicLease.release(lease)
                scope.launch{if(captureEpoch.get()==epoch){recording.set(false);up();changed()}}
            }
        }
    }
    private fun stopCapture(){transmitting=false;captureEpoch.incrementAndGet();recording.set(false);capture?.let{it.cancel();captureCleanup=it};capture=null}
    fun toggleTest(){
        if(testMode){cancelTest();return}
        up()
        testMode=true
        stopPlayback()
        testStatus="Удерживайте микрофон и произнесите «раз, два»"
        changed()
    }
    fun cancelTest(){
        val wasTest=testMode
        testHeld=false;testMode=false;testJob?.cancel();testStatus=""
        if(wasTest){resumePlayback();changed()}
    }
    @SuppressLint("MissingPermission")
    private fun testDown(){
        if(!testMode||testJob?.isActive==true)return
        if(ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){testStatus="Нет разрешения микрофона";changed();return}
        testHeld=true;testStatus="Подготовка микрофона…";changed()
        val previous=captureCleanup
        val oldPlayback=playbackCleanup
        testJob=scope.launch{
            var stage="Запись"
            try{
                previous?.join();oldPlayback?.join()
                if(!testHeld){testStatus="Удерживайте микрофон дольше";changed();return@launch}
                val clip=withContext(Dispatchers.IO){
                    val lease=Any()
                    check(ScmMicLease.acquire(lease)){"Микрофон занят голосовым сообщением"}
                    try { ScmMicLoopback.record({testHeld}) {
                        scope.launch{if(testMode&&testHeld){testStatus="Запись… отпустите для прослушивания";changed()}}
                    } } finally { ScmMicLease.release(lease) }
                }
                testHeld=false
                if(clip.samples.size<clip.rate/5){testStatus="Слишком короткая запись. Повторите.";changed();return@launch}
                if(clip.peak<8){testStatus="Микрофон не передал звук. Проверьте системный доступ и другие приложения.";changed();return@launch}
                stage="Воспроизведение"
                testStatus="Воспроизведение вашей записи…";changed()
                withContext(Dispatchers.IO){ScmMicLoopback.play(clip,output.coerceAtLeast(.5f))}
                testStatus="Проверка завершена. Слышно ваш голос?";changed()
            }catch(e:CancellationException){throw e}
            catch(e:Exception){
                android.util.Log.w("SCMRadio","Local microphone test: "+stage,e)
                if(testMode){testStatus=stage+": "+(e.message?.take(100)?:e.javaClass.simpleName);changed()}
            }
            finally{testHeld=false}
        }
    }
    fun moderate(uid:String,mute:Boolean,minutes:Int=15){
        if(connected&&isStaffRole(role))send(if(mute)"mute" else "unmute","user_id" to uid,"minutes" to minutes)
    }
    private fun resetConnection(){held=false;stopCapture();connected=false;speaker="";speakerId="";ownId="";members=emptyList();role="user";changed()}
    fun disconnect(){active=false;cancelTest();up();generation++;runner?.cancel();runner=null;socket?.cancel();socket=null;frames?.close();stopPlayback();frames=null;status="Отключено";resetConnection()}
}
