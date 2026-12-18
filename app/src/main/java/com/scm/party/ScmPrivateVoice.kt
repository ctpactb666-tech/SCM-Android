package com.scm.party

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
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
@Composable internal fun ScmPrivateVoice(context:Context,enabled:Boolean,onSave:suspend (GoldVoiceRecorder.Recording)->Unit){
    val recorder=remember(context){GoldVoiceRecorder(context)}
    val player=remember(context){GoldVoicePlayer(context)}
    val scope=rememberCoroutineScope()
    var recording by remember{mutableStateOf(false)}
    var draft by remember{mutableStateOf<GoldVoiceRecorder.Recording?>(null)}
    var playing by remember{mutableStateOf(false)}
    var paused by remember{mutableStateOf(false)}
    var saving by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf("")}
    var elapsed by remember{mutableStateOf(0L)}
    var position by remember{mutableStateOf(0)}
    var wave by remember{mutableStateOf(List(24){0f})}
    fun finish(){
        if(!recording)return
        recording=false
        try{draft=recorder.finish();position=0}catch(_:Exception){error="Не удалось сохранить запись"}
    }
    fun start(){
        if(!enabled||recording||draft!=null)return
        try{error="";wave=List(24){0f};elapsed=0;recorder.start{finish()};recording=true}catch(_:Exception){error="Микрофон недоступен"}
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->if(granted)start()else error="Разрешите доступ к микрофону"}
    DisposableEffect(recorder,player){onDispose{recorder.close();player.close()}}
    LaunchedEffect(recording){
        while(recording){elapsed=recorder.elapsedMs();wave=(wave+(recorder.amplitude()/32767f).coerceIn(0f,1f)).takeLast(24);delay(100)}
    }
    LaunchedEffect(playing,paused){while(playing&&!paused){position=player.positionMs();delay(100)}}
    if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
    when{
        recording->Column{
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Text("●",color=Color(0xFFE56B70))
                Text("%d:%02d".format(elapsed/60000,elapsed/1000%60))
                Canvas(Modifier.weight(1f).height(24.dp)){
                    val step=size.width/wave.size
                    wave.forEachIndexed{i,a->val h=size.height*(.1f+.9f*kotlin.math.sqrt(a));drawLine(GoldLight,Offset((i+.5f)*step,(size.height-h)/2),Offset((i+.5f)*step,(size.height+h)/2),minOf(2.dp.toPx(),step*.55f),StrokeCap.Round)}
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                TextButton(onClick={recorder.close();recording=false}){Text("Отмена")}
                TextButton(onClick={finish()}){Text("Завершить")}
            }
        }
        draft!=null->{
            val audio=draft!!
            Column{
                Slider(value=position.toFloat().coerceIn(0f,audio.durationMs.toFloat()),onValueChange={position=it.toInt();if(playing)player.seek(position)},valueRange=0f..audio.durationMs.toFloat().coerceAtLeast(1f),enabled=playing&&!saving)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                    TextButton(enabled=!saving,onClick={
                        try{if(playing){paused=player.togglePause()?:paused}else{playing=true;paused=false;position=0;player.play(audio.audio,{playing=false;position=0},{playing=false;error="Ошибка воспроизведения"})}}catch(_:Exception){playing=false;error="Ошибка воспроизведения"}
                    }){Text(if(playing&&!paused)"Пауза" else "Слушать")}
                    TextButton(enabled=!saving,onClick={player.close();playing=false;draft=null}){Text("Удалить")}
                    TextButton(enabled=enabled&&!saving,onClick={scope.launch{
                        saving=true;player.close();playing=false
                        try{onSave(audio);draft=null}catch(e:CancellationException){throw e}catch(_:Exception){error="Не удалось сохранить голосовое"}finally{saving=false}
                    }}){Text("Подготовить")}
                }
            }
        }
        else->TextButton(enabled=enabled,onClick={if(ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)start()else permission.launch(Manifest.permission.RECORD_AUDIO)}){Text("Записать голосовое")}
    }
}
