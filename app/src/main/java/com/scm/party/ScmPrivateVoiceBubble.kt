package com.scm.party

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** Encrypted local voice history. A single player is shared by the conversation. */
@Composable internal fun ScmPrivateVoiceBubble(history:ScmPrivateHistory,room:UUID,id:UUID,player:GoldVoicePlayer,active:UUID?,setActive:(UUID?)->Unit,onFinished:(UUID)->Unit){
    val scope=rememberCoroutineScope()
    var bars by remember(room,id){mutableStateOf<List<Float>>(emptyList())}
    var duration by remember(room,id){mutableIntStateOf(0)}
    var position by remember(room,id){mutableIntStateOf(0)}
    var paused by remember(room,id){mutableStateOf(false)}
    var loading by remember(room,id){mutableStateOf(false)}
    var failed by remember(room,id){mutableStateOf(false)}
    var speed by remember(room,id){mutableFloatStateOf(1f)}
    val current=active==id
    val finished by rememberUpdatedState(onFinished)
    LaunchedEffect(room,id){
        delay(150)
        try{
            val preview=withContext(previewDispatcher){
                var length=0
                val audio=checkNotNull(history.loadVoice(room,id))
                val samples=scmVoicePeaks(audio,onDuration={length=(it/1000).toInt()})
                length to samples
            }
            if(duration==0)duration=preview.first
            bars=preview.second
        }catch(e:CancellationException){throw e}catch(_:Exception){failed=true}
    }
    LaunchedEffect(current){
        if(!current){position=0;paused=false}
        while(current){
            position=player.positionMs()
            val value=player.durationMs()
            if(value>0)duration=value
            delay(100)
        }
    }
    LaunchedEffect(current){
        if(current&&playerOwner[player]!=id&&!loading){
            loading=true;failed=false
            try{
                val audio=withContext(Dispatchers.IO){checkNotNull(history.loadVoice(room,id))}
                if(playerOwner[player]==null){
                    playerOwner[player]=id;player.changeSpeed(speed)
                    player.play(audio,{if(playerOwner[player]==id){playerOwner.remove(player);setActive(null);finished(id)}},{if(playerOwner[player]==id){playerOwner.remove(player);setActive(null);failed=true}})
                    if(bars.isEmpty())bars=withContext(Dispatchers.IO){scmVoicePeaks(audio)}
                }
            }catch(e:CancellationException){throw e}catch(_:Exception){if(playerOwner[player]==id){player.close();playerOwner.remove(player)};setActive(null);failed=true}finally{loading=false}
        }
    }
    DisposableEffect(room,id,player){
        onDispose{if(playerOwner[player]==id){player.close();playerOwner.remove(player);setActive(null)}}
    }
    Row(Modifier.widthIn(min=168.dp,max=229.dp).fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        FilledIconButton(modifier=Modifier.size(44.dp),shape=CircleShape,enabled=!loading,onClick={
            if(current&&playerOwner[player]==id){
                try{paused=player.togglePause()?:paused}catch(_:Exception){failed=true}
            }else{
                loading=true;failed=false
                scope.launch{
                    try{
                        val audio=withContext(Dispatchers.IO){checkNotNull(history.loadVoice(room,id))}
                        player.close();playerOwner[player]=id;setActive(id);paused=false;position=0
                        player.changeSpeed(speed)
                        player.play(audio,{if(playerOwner[player]==id){playerOwner.remove(player);setActive(null);finished(id)}},{if(playerOwner[player]==id){playerOwner.remove(player);setActive(null);failed=true}})
                        if(bars.isEmpty())bars=withContext(Dispatchers.IO){scmVoicePeaks(audio)}
                    }catch(e:CancellationException){throw e}catch(_:Exception){if(playerOwner[player]==id){player.close();playerOwner.remove(player);setActive(null)};failed=true}finally{loading=false}
                }
            }
        }){Icon(painterResource(if(current&&!paused)R.drawable.ic_scm_voice_pause else R.drawable.ic_scm_voice_play),if(current&&!paused)"Пауза голосового" else "Прослушать голосовое")}
        Column(Modifier.weight(1f).padding(start=8.dp)){
            val waveform=bars.ifEmpty{List(40){0f}}
            val color=MaterialTheme.colorScheme.secondary
            Canvas(Modifier.fillMaxWidth().height(28.dp).pointerInput(current,duration){
                if(current&&duration>0)detectTapGestures{p->player.seek((p.x/size.width.coerceAtLeast(1)*duration).toInt().coerceIn(0,duration))}
            }.pointerInput(current,duration){
                if(current&&duration>0)detectDragGestures{change,_->player.seek((change.position.x/size.width.coerceAtLeast(1)*duration).toInt().coerceIn(0,duration));change.consume()}
            }){
                val count=(size.width/3.dp.toPx()).toInt().coerceAtLeast(1)
                val step=size.width/count
                repeat(count){i->
                    val a=waveform[i*waveform.size/count]
                    val height=size.height*(.12f+.88f*a.coerceIn(0f,1f))
                    drawLine(color.copy(alpha=if((i+.5f)/count<=position.toFloat()/duration.coerceAtLeast(1))1f else .4f),Offset((i+.5f)*step,(size.height-height)/2),Offset((i+.5f)*step,(size.height+height)/2),minOf(2.dp.toPx(),step*.55f),StrokeCap.Round)
                }
            }
            Text(if(failed)"Не удалось открыть запись" else if(loading)"Загрузка…" else if(duration==0)"Голосовое сообщение" else if(!current)"%d:%02d".format(duration/60000,duration/1000%60) else "%d:%02d / %d:%02d".format(position/60000,position/1000%60,duration/60000,duration/1000%60),style=MaterialTheme.typography.labelSmall)
        }
        if(!current)ScmTranscriptButton{checkNotNull(history.loadVoice(room,id))}
        if(current)TextButton(contentPadding=PaddingValues(2.dp),onClick={
            speed=when(speed){1f->1.5f;1.5f->2f;else->1f}
            if(current&&playerOwner[player]==id)try{player.changeSpeed(speed)}catch(_:Exception){failed=true}
        }){Text("${speed}×")}
    }
}
internal fun scmStopPrivateVoice(player:GoldVoicePlayer){playerOwner.remove(player);player.close()}
private val previewDispatcher=Dispatchers.IO.limitedParallelism(1)
private val playerOwner=java.util.WeakHashMap<GoldVoicePlayer,UUID>()
