package com.scm.party

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException

/** Local recording and preview only; never invokes the common-chat API. */
@Composable internal fun ScmPrivateVoice(context:Context,enabled:Boolean,onStartRecording:()->Unit={},onTranscript:(String)->Unit={},onSave:suspend (GoldVoiceRecorder.Recording)->Unit,showSend:Boolean=false,sendEnabled:Boolean=false,onSend:()->Unit={},composer:@Composable RowScope.()->Unit={}){
    val recorder=remember(context){GoldVoiceRecorder(context,direct=true)}
    val player=remember(context){GoldVoicePlayer(context)}
    val scope=rememberCoroutineScope()
    var recording by remember{mutableStateOf(false)}
    var locked by remember{mutableStateOf(false)}
    var recordPaused by remember{mutableStateOf(false)}
    var draft by remember{mutableStateOf<GoldVoiceRecorder.Recording?>(null)}
    var playing by remember{mutableStateOf(false)}
    var paused by remember{mutableStateOf(false)}
    var saving by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf("")}
    var elapsed by remember{mutableStateOf(0L)}
    var position by remember{mutableStateOf(0)}
    var speed by remember{mutableStateOf(1f)}
    var peaks by remember{mutableStateOf<List<Float>>(emptyList())}
    LaunchedEffect(draft){peaks=emptyList();draft?.let{audio->peaks=withContext(Dispatchers.IO){scmVoicePeaks(audio.audio)}}}
    var wave by remember{mutableStateOf(List(24){0f})}
    fun finish(){
        if(!recording)return
        recording=false;locked=false;recordPaused=false
        try{draft=recorder.finish();position=0}catch(_:Exception){error="Не удалось сохранить запись"}
    }
    fun start(){
        if(!enabled||recording||draft!=null)return
        try{onStartRecording();error="";wave=List(24){0f};elapsed=0;locked=false;recordPaused=false;recorder.start{finish()};recording=true}catch(_:Exception){error="Микрофон недоступен"}
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->error=if(granted)"Удерживайте микрофон для записи" else "Разрешите доступ к микрофону"}
    DisposableEffect(recorder,player){onDispose{recorder.close();player.close()}}
    LaunchedEffect(recording){
        while(recording){elapsed=recorder.elapsedMs();if(!recordPaused)wave=(wave+(recorder.amplitude()/32767f).coerceIn(0f,1f)).takeLast(24);delay(100)}
    }
    LaunchedEffect(playing,paused){while(playing&&!paused){position=player.positionMs();delay(100)}}
    val begin by rememberUpdatedState(newValue={
        if(ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)start()else permission.launch(Manifest.permission.RECORD_AUDIO)
    })
    val cancel by rememberUpdatedState(newValue={recorder.close();recording=false;locked=false;recordPaused=false})
    val complete by rememberUpdatedState(newValue={finish()})
    fun enqueue(audio:GoldVoiceRecorder.Recording){
        if(saving)return
        saving=true;player.close();playing=false
        scope.launch{try{onSave(audio);draft=null}catch(e:CancellationException){throw e}catch(_:Exception){error="Не удалось сохранить голосовое"}finally{saving=false}}
    }
    val release by rememberUpdatedState(newValue={finish();draft?.let{enqueue(it)}})
    val recordingNow by rememberUpdatedState(recording)
    var travel by remember{mutableStateOf(Offset.Zero)}
    LaunchedEffect(recording){if(!recording)travel=Offset.Zero}
    val lockedNow by rememberUpdatedState(locked)
    if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
    when{
        draft!=null->{
            val audio=draft!!
            Column{
                val bars=if(peaks.isEmpty())List(40){0f}else peaks
                val seekEnabled=playing&&!saving
                Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant,RoundedCornerShape(20.dp)).padding(horizontal=8.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically){
                    IconButton(enabled=!saving,onClick={
                        try{if(playing){paused=player.togglePause()?:paused}else{playing=true;paused=false;position=0;player.changeSpeed(speed);player.play(audio.audio,{playing=false;position=0},{playing=false;error="Ошибка воспроизведения"})}}catch(_:Exception){playing=false;error="Ошибка воспроизведения"}
                    }){Icon(painterResource(if(playing&&!paused)R.drawable.ic_scm_voice_pause else R.drawable.ic_scm_voice_play),if(playing&&!paused)"Пауза" else "Слушать",tint=GoldLight)}
                    Column(Modifier.weight(1f)){
                        Canvas(Modifier.fillMaxWidth().height(28.dp).pointerInput(seekEnabled,audio){
                            if(seekEnabled)detectTapGestures{p->position=(p.x/size.width.coerceAtLeast(1)*audio.durationMs).toInt().coerceIn(0,audio.durationMs);player.seek(position)}
                        }.pointerInput(seekEnabled,audio){
                            if(seekEnabled)detectDragGestures{change,_->position=(change.position.x/size.width.coerceAtLeast(1)*audio.durationMs).toInt().coerceIn(0,audio.durationMs);player.seek(position);change.consume()}
                        }){
                            val step=size.width/bars.size
                            val fraction=position.toFloat()/audio.durationMs.coerceAtLeast(1)
                            bars.forEachIndexed{i,a->
                                val h=size.height*(.12f+.88f*a.coerceIn(0f,1f))
                                drawLine(GoldLight.copy(alpha=if((i+.5f)/bars.size<=fraction)1f else .38f),Offset((i+.5f)*step,(size.height-h)/2),Offset((i+.5f)*step,(size.height+h)/2),minOf(2.dp.toPx(),step*.55f),StrokeCap.Round)
                            }
                        }
                        Text("%d:%02d / %d:%02d".format(position/60000,position/1000%60,audio.durationMs/60000,audio.durationMs/1000%60),style=MaterialTheme.typography.labelSmall)
                    }
                    TextButton(enabled=!saving,onClick={val next=when(speed){1f->1.5f;1.5f->2f;else->1f};try{player.changeSpeed(next);speed=next}catch(_:Exception){error="Не удалось изменить скорость"}}){Text("${speed}×")}
                }
                ScmLocalSpeech(audio={audio.audio},onText={value->
                    player.close();playing=false;draft=null;onTranscript(value)
                })
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                    TextButton(enabled=!saving,onClick={player.close();playing=false;draft=null}){Text("Удалить")}
                    TextButton(enabled=enabled&&!saving,onClick={enqueue(audio)}){Text("Сохранить")}
                }
            }
        }
        else->Unit
    }
    // Keep the gesture surface composed while recording, so state changes do not cancel the pointer.
    val threshold=with(androidx.compose.ui.platform.LocalDensity.current){80.dp.toPx()}
    if(draft==null){
        Row(Modifier.fillMaxWidth().heightIn(min=56.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
            if(recording){
                Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    Text("●",color=Color(0xFFE56B70))
                    Text("%d:%02d,%d".format(elapsed/60000,elapsed/1000%60,elapsed/100%10),style=MaterialTheme.typography.labelMedium)
                    if(locked){
                        IconButton(onClick={cancel()},modifier=Modifier.size(40.dp)){Icon(painterResource(R.drawable.ic_scm_delete),"Удалить запись")}
                        IconButton(onClick={try{if(recordPaused)recorder.resume()else recorder.pause();recordPaused=!recordPaused}catch(_:Exception){error="Не удалось изменить запись"}},modifier=Modifier.size(40.dp)){Icon(painterResource(if(recordPaused)R.drawable.ic_scm_voice_play else R.drawable.ic_scm_voice_pause),if(recordPaused)"Продолжить запись" else "Пауза записи")}
                        TextButton(onClick={complete()},contentPadding=PaddingValues(2.dp)){Text("Стоп")}
                    }else Column(Modifier.weight(1f)){
                        Canvas(Modifier.fillMaxWidth().height(18.dp)){
                            val step=size.width/wave.size
                            wave.forEachIndexed{i,a->val h=size.height*(.1f+.9f*kotlin.math.sqrt(a));drawLine(GoldLight,Offset((i+.5f)*step,(size.height-h)/2),Offset((i+.5f)*step,(size.height+h)/2),minOf(2.dp.toPx(),step*.55f),StrokeCap.Round)}
                        }
                        Text(if(travel.y < -threshold*.25f)"↑ Зафиксировать" else "← Отмена   ↑ Замок",style=MaterialTheme.typography.labelSmall,maxLines=1)
                        LinearProgressIndicator(progress={maxOf(-travel.x,-travel.y,0f).div(threshold).coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth().height(2.dp))
                    }
                }
            }else composer()
            if(showSend&&!recording)IconButton(onClick=onSend,enabled=sendEnabled,modifier=Modifier.size(48.dp)){Text("➤",style=MaterialTheme.typography.headlineSmall,color=GoldLight)}
            else Box(Modifier.size(48.dp).background(if(recording)Color(0xFF9A383F) else Color(0xFF176044),RoundedCornerShape(24.dp))
                .semantics{contentDescription=if(locked)"Сохранить голосовое" else "Микрофон";onClick{if(enabled){if(recording&&locked){release()}else{begin();if(recording)locked=true};true}else false}}
                .pointerInput(enabled){
                    if(enabled)awaitEachGesture{
                        val down=awaitFirstDown(requireUnconsumed=false)
                        if(recordingNow&&lockedNow){release();return@awaitEachGesture}
                        down.consume()
                        begin()
                        var fixed=false
                        var cancelled=false
                        try{
                            while(true){
                                val event=awaitPointerEvent()
                                val change=event.changes.firstOrNull{it.id==down.id}?:break
                                val offset=change.position-down.position
                                if(!fixed)travel=offset
                                if(!fixed&&offset.x < -80.dp.toPx()){cancel();cancelled=true;break}
                                if(!fixed&&offset.y < -80.dp.toPx()){fixed=true;locked=true}
                                if(!change.pressed){if(!fixed&&!cancelled){if(change.isConsumed)cancel() else release()};break}
                                change.consume()
                            }
                        }finally{if(!fixed&&!cancelled&&recording)cancel()}
                    }
                },contentAlignment=Alignment.Center){
                if(recording&&locked)Text("➤",style=MaterialTheme.typography.headlineSmall,color=GoldLight)else Icon(painterResource(R.drawable.ic_scm_voice_mic),"Запись",Modifier.size(26.dp),tint=GoldLight)
            }
        }
    }
}
