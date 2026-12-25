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

import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalConfiguration

/** One gesture surface for both rooms. Transport is supplied by the caller. */
@Composable internal fun ScmPrivateVoice(context:Context,enabled:Boolean,privateRoom:Boolean=true,foreground:Boolean=true,onStartRecording:()->Unit={},recordState:(Boolean)->Unit={},onTranscript:(String)->Unit={},onSave:suspend (GoldVoiceRecorder.Recording)->Unit,showSend:Boolean=false,sendEnabled:Boolean=false,onSend:()->Unit={},composer:@Composable RowScope.()->Unit={}){
    val recorder=remember(context,privateRoom){GoldVoiceRecorder(context,direct=privateRoom)}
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
        if(!foreground||!enabled||saving||recording||draft!=null)return
        try{onStartRecording();error="";wave=List(24){0f};elapsed=0;locked=false;recordPaused=false;recorder.start{finish()};recording=true}catch(_:Exception){error="Микрофон недоступен"}
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->error=if(granted)"Удерживайте микрофон для записи" else "Разрешите доступ к микрофону"}
    DisposableEffect(recorder,player){onDispose{recorder.close();player.close()}}
    LaunchedEffect(foreground){
        if(!foreground){
            if(recording){recorder.close();recording=false;locked=false;recordPaused=false}
            player.close();playing=false;paused=false
        }
    }
    DisposableEffect(recording,recordPaused){
        recordState(recording&&!recordPaused)
        onDispose{recordState(false)}
    }
    LaunchedEffect(recording,recordPaused){
        while(recording){elapsed=recorder.elapsedMs();if(!recordPaused)wave=(wave+(recorder.amplitude()/32767f).coerceIn(0f,1f)).takeLast(24);delay(100)}
    }
    LaunchedEffect(playing,paused){while(playing&&!paused){position=player.positionMs();delay(100)}}
    val begin by rememberUpdatedState(newValue={
        if(ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)start()else permission.launch(Manifest.permission.RECORD_AUDIO)
    })
    val cancel by rememberUpdatedState(newValue={recorder.close();recording=false;locked=false;recordPaused=false})
    val complete by rememberUpdatedState(newValue={finish()})
    fun enqueue(audio:GoldVoiceRecorder.Recording){
        if(saving||!foreground||!enabled)return
        saving=true;error="";player.close();playing=false;paused=false
        scope.launch{try{onSave(audio);draft=null}catch(e:CancellationException){throw e}catch(_:Exception){error="Не удалось отправить. Запись сохранена для повтора."}finally{saving=false}}
    }
    val release by rememberUpdatedState(newValue={finish();draft?.let{enqueue(it)}})
    val previewRecording by rememberUpdatedState(newValue={finish()})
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
                if(!saving)ScmLocalSpeech(audio={audio.audio},onText={value->
                    player.close();playing=false;draft=null;onTranscript(value)
                })
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                    TextButton(enabled=!saving,onClick={player.close();playing=false;draft=null}){Text("Удалить")}
                    FilledIconButton(modifier=Modifier.testTag("chat_voice_send"),enabled=enabled&&!saving,onClick={enqueue(audio)}){GoldChatSendGlyph(!saving)}
                }
            }
        }
        else->Unit
    }
    // Keep the gesture surface composed while recording, so state changes do not cancel the pointer.
    val voiceMotion=LocalScmMotion.current&&foreground
    val voicePulse by androidx.compose.animation.core.animateFloatAsState(if(recording&&!recordPaused)wave.lastOrNull()?:0f else 0f,androidx.compose.animation.core.tween(if(voiceMotion)100 else 0),label="voicePulse")
    val width=LocalConfiguration.current.screenWidthDp
    val threshold=with(androidx.compose.ui.platform.LocalDensity.current){minOf(140f,width*.35f).dp.toPx()}
    val lockDistance=with(androidx.compose.ui.platform.LocalDensity.current){57.dp.toPx()}
    if(draft==null){
        Row(Modifier.fillMaxWidth().padding(horizontal=5.dp,vertical=3.dp).heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
            if(recording){
                Row(Modifier.weight(1f).background(MaterialTheme.colorScheme.surfaceVariant,CircleShape).heightIn(min=44.dp).padding(horizontal=9.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(3.dp)){
                    Text(if(recordPaused)"Ⅱ" else "●",color=if(recordPaused)MaterialTheme.colorScheme.onSurfaceVariant else Color(0xFFE56B70))
                    Text("%d:%02d,%d".format(elapsed/60000,elapsed/1000%60,elapsed/100%10),style=MaterialTheme.typography.labelMedium)
                    if(locked){
                        IconButton(onClick={cancel()},modifier=Modifier.size(40.dp)){Icon(painterResource(R.drawable.ic_scm_delete),"Удалить запись")}
                        IconButton(onClick={try{if(recordPaused)recorder.resume()else recorder.pause();recordPaused=!recordPaused}catch(_:Exception){error="Не удалось изменить запись"}},modifier=Modifier.size(40.dp)){Icon(painterResource(if(recordPaused)R.drawable.ic_scm_voice_play else R.drawable.ic_scm_voice_pause),if(recordPaused)"Продолжить запись" else "Пауза записи")}
                        IconButton(onClick={complete()},modifier=Modifier.size(36.dp)){Icon(painterResource(R.drawable.ic_scm_voice_stop),"Предпрослушивание",Modifier.size(21.dp))}
                    }else Column(Modifier.weight(1f)){
                        Canvas(Modifier.fillMaxWidth().height(18.dp)){
                            val step=size.width/wave.size.coerceAtLeast(1)
                            wave.forEachIndexed{i,a->val h=size.height*(.1f+.9f*kotlin.math.sqrt(a.coerceIn(0f,1f)));drawLine(GoldLight,Offset((i+.5f)*step,(size.height-h)/2),Offset((i+.5f)*step,(size.height+h)/2),minOf(2.dp.toPx(),step*.55f),StrokeCap.Round)}
                        }
                        Text(if(travel.y < -lockDistance*.25f)"↑ Зафиксировать" else "‹ Сдвиньте для отмены",style=MaterialTheme.typography.labelSmall,maxLines=1)
                        LinearProgressIndicator(progress={maxOf(-travel.x/threshold,-travel.y/lockDistance,0f).coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth().height(2.dp))
                    }
                }
            }else composer()
            if(showSend&&!recording)IconButton(onClick=onSend,enabled=sendEnabled,modifier=Modifier.align(Alignment.Bottom).size(46.dp).background(Color(0xFF176044),CircleShape).testTag("chat_send")){GoldChatSendGlyph(sendEnabled)}
            else Box(Modifier.align(Alignment.Bottom).size(46.dp).drawBehind{
                if(recording&&!locked){
                    val p=(-travel.y/lockDistance).coerceIn(0f,1f)
                    val x=size.width/2
                    val y=-68.dp.toPx()
                    drawRoundRect(Color(0xff174937),Offset(x-17.dp.toPx(),y-20.dp.toPx()),androidx.compose.ui.geometry.Size(34.dp.toPx(),58.dp.toPx()),androidx.compose.ui.geometry.CornerRadius(17.dp.toPx()))
                    val r=5.dp.toPx()
                    drawCircle(GoldLight,r,Offset(x,y-r*.4f),style=androidx.compose.ui.graphics.drawscope.Stroke(1.7.dp.toPx()))
                    drawRoundRect(GoldLight,Offset(x-7.dp.toPx(),y),androidx.compose.ui.geometry.Size(14.dp.toPx(),11.dp.toPx()),androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
                    val arrow=y+(24-10*p).dp.toPx()
                    for(sign in listOf(-1,1))drawLine(GoldLight,Offset(x,arrow),Offset(x+sign*r,arrow+r),2.dp.toPx(),StrokeCap.Round)
                }
                if(recording&&!recordPaused)drawCircle(Color(0xFFE56B70).copy(alpha=.30f),size.width*(.78f+if(voiceMotion)voicePulse*.42f else 0f))
                drawCircle(Color(0xff176044),size.width*if(recording&&!locked).71f else .5f)
            }
                .semantics{contentDescription=if(locked)"Сохранить голосовое" else "Микрофон";onClick{if(enabled){if(recording&&locked){previewRecording()}else{begin();if(recording)locked=true};true}else false}}
                .pointerInput(enabled,foreground,threshold,lockDistance){
                    if(enabled&&foreground)awaitEachGesture{
                        val down=awaitFirstDown(requireUnconsumed=false)
                        if(recordingNow&&lockedNow){down.consume();previewRecording();return@awaitEachGesture}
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
                                if(!fixed&&(change.isConsumed||offset.x < -threshold)){cancel();cancelled=true;break}
                                if(!fixed&&offset.y < -lockDistance){fixed=true;locked=true}
                                if(!change.pressed){if(!fixed&&!cancelled){if(change.isConsumed)cancel() else release()};break}
                                change.consume()
                            }
                        }finally{if(!fixed&&!cancelled&&recording)cancel()}
                    }
                },contentAlignment=Alignment.Center){
                if(recording&&locked)Icon(painterResource(R.drawable.ic_scm_voice_stop),"Предпрослушивание",Modifier.size(24.dp),tint=GoldLight)else Icon(painterResource(R.drawable.ic_scm_voice_mic),"Запись",Modifier.size(26.dp),tint=GoldLight)
            }
        }
    }
}
