package com.scm.party

import android.net.Uri
import android.content.Intent
import android.widget.VideoView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*
import org.json.JSONObject

private fun cinemaClock(seconds:Int)="%d:%02d:%02d".format(seconds/3600,seconds/60%60,seconds%60)
private fun cinemaSource(url:String):Uri{
    val uri=Uri.parse(url)
    if(uri.host=="drive.google.com"){
        val file=Regex("/file/d/([A-Za-z0-9_-]+)").find(uri.path.orEmpty())?.groupValues?.get(1)?:uri.getQueryParameter("id")
        if(file!=null)return Uri.parse("https://drive.google.com/uc?export=download&id="+Uri.encode(file))
    }
    return uri
}

@Composable internal fun ScmCinema(token:String,role:String?){
    var info by remember(token){mutableStateOf(JSONObject())}
    var stamp by remember(token){mutableLongStateOf(0L)}
    var show by remember(token){mutableStateOf(false)}
    var title by remember(token){mutableStateOf("")}
    var url by remember(token){mutableStateOf("")}
    var minutes by remember(token){mutableStateOf("0")}
    var error by remember(token){mutableStateOf("")}
    var busy by remember(token){mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    val ctx=LocalContext.current
    val state=info.optString("state","empty")
    val active=state=="playing"||state=="paused"
    val staff=info.optBoolean("staff",role in listOf("admin","moderator","superadmin"))
    val host=info.optBoolean("host")
    fun applyState(value:JSONObject){
        if(value.optLong("revision")>=info.optLong("revision")&&value.optDouble("server_time",0.0)>=info.optDouble("server_time",0.0)){
            info=value;stamp=android.os.SystemClock.elapsedRealtime()
        }
    }
    fun change(action:String,body:JSONObject){
        if(busy)return
        busy=true
        body.put("revision",info.optLong("revision"))
        scope.launch{
            try{applyState(goldHttp("/chat/cinema_"+action,token,body).json());error=""}
            catch(e:CancellationException){throw e}
            catch(e:Exception){error=if(e is ApiError&&e.status==409)"Сеанс уже изменился. Проверьте расписание." else "Не удалось изменить сеанс. Проверьте ссылку и доступ."}
            finally{busy=false}
        }
    }
    fun control(command:String,seconds:Int=0)=change("control",JSONObject().put("command",command).put("seconds",seconds.coerceIn(0,43200)))
    LaunchedEffect(token,show){
        while(true){
            try{
                applyState(goldHttp("/chat/cinema_state",token,JSONObject()).json())
                if(error=="Нет связи с кинозалом")error=""
            }catch(e:CancellationException){throw e}catch(_:Exception){error="Нет связи с кинозалом"}
            delay(if(show)2000L else if(state=="planned")10000L else 30000L)
        }
    }
    val start=java.text.SimpleDateFormat("HH:mm",java.util.Locale.getDefault()).format(java.util.Date(info.optLong("starts")*1000))
    FilledTonalButton(enabled=staff||state!="empty",onClick={show=true},shape=CircleShape,
        contentPadding=PaddingValues(horizontal=10.dp,vertical=0.dp),modifier=Modifier.height(36.dp),
        colors=ButtonDefaults.filledTonalButtonColors(containerColor=if(active)Color(0xFF146346)else MaterialTheme.colorScheme.surfaceVariant,contentColor=if(active)Color.White else MaterialTheme.colorScheme.onSurface)){
        Text(when(state){"planned"->"Кинотеатр · $start";"playing"->"▶ Кинотеатр";"paused"->"Ⅱ Кинотеатр";else->"Кинотеатр"},style=MaterialTheme.typography.labelMedium,maxLines=1)
    }
    if(!show)return
    Dialog(onDismissRequest={show=false},properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize()){
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(14.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){
                    Text("Кинотеатр",Modifier.weight(1f),style=MaterialTheme.typography.headlineSmall)
                    TextButton(onClick={show=false}){Text("Выйти")}
                }
                if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
                if(state=="empty"){
                    if(staff){
                        OutlinedTextField(title,{title=it.take(120)},Modifier.fillMaxWidth(),label={Text("Название фильма")},singleLine=true)
                        OutlinedTextField(url,{url=it.take(2048)},Modifier.fillMaxWidth(),label={Text("Ссылка HTTPS или Google Drive")},maxLines=3)
                        Text("Для совместного просмотра нужна прямая ссылка на видео, доступная всем участникам. Ссылка станет видна зрителям.")
                        OutlinedTextField(minutes,{minutes=it.filter{c->c.isDigit()}.take(5)},label={Text("Через сколько минут начать")},singleLine=true)
                        Button(enabled=!busy&&title.isNotBlank()&&url.trim().startsWith("https://")&&(minutes.toIntOrNull()?:-1) in 0..10080,
                            onClick={change("schedule",JSONObject().put("title",title.trim()).put("url",url.trim()).put("delay",minutes.toInt()*60))}){
                            Text(if(minutes.toIntOrNull()==0)"Начать показ" else "Запланировать")
                        }
                    }else Text("Сейчас нет сеансов")
                }else{
                    Text(info.optString("title"),style=MaterialTheme.typography.titleLarge)
                    if(!active){
                        Text("Начало "+java.text.SimpleDateFormat("dd.MM · HH:mm",java.util.Locale.getDefault()).format(java.util.Date(info.optLong("starts")*1000)))
                        if(host)Button(enabled=!busy,onClick={control("start")}){Text("Начать сейчас")}
                    }else{
                        val source=info.getString("url")
                        key(source){
                            var player by remember{mutableStateOf<VideoView?>(null)}
                            var ready by remember{mutableStateOf(false)}
                            var failed by remember{mutableStateOf(false)}
                            var ended by remember{mutableStateOf(false)}
                            var seconds by remember{mutableIntStateOf(0)}
                            DisposableEffect(Unit){onDispose{player?.stopPlayback()}}
                            AndroidView(factory={context->VideoView(context).also{v->
                                player=v
                                v.setOnPreparedListener{ready=true}
                                v.setOnErrorListener{_,_,_->failed=true;ready=false;true}
                                v.setOnCompletionListener{ended=true}
                                v.setVideoURI(cinemaSource(source))
                            }},modifier=Modifier.fillMaxWidth().aspectRatio(16f/9))
                            LaunchedEffect(ready,info,stamp){
                                while(true){
                                    val elapsed=(android.os.SystemClock.elapsedRealtime()-stamp).coerceAtLeast(0)
                                    val target=(info.optDouble("seconds",0.0)*1000).toInt()+if(state=="playing")elapsed.toInt() else 0
                                    seconds=target/1000
                                    player?.takeIf{ready}?.let{v->
                                        if(v.duration>0&&target>=v.duration)ended=true
                                        else{
                                            if(ended)ended=false
                                            if(kotlin.math.abs(v.currentPosition-target)>if(state=="paused")350 else 1700)v.seekTo(target)
                                            if(state=="playing"&&!v.isPlaying)v.start()
                                            if(state=="paused"&&v.isPlaying)v.pause()
                                        }
                                    }
                                    delay(900)
                                }
                            }
                            if(failed)Text("Источник не открылся в плеере. В браузере синхронизация недоступна.")
                            else Text((if(ended)"Показ окончен" else if(state=="paused")"Пауза" else "Сеанс идёт")+" · "+cinemaClock(seconds))
                            if(host)Row(verticalAlignment=Alignment.CenterVertically){
                                TextButton(enabled=!busy,onClick={control("seek",seconds-30)}){Text("−30 с")}
                                Button(enabled=!busy,onClick={control(if(state=="paused")"resume" else "pause")}){Text(if(state=="paused")"Продолжить" else "Пауза")}
                                TextButton(enabled=!busy,onClick={control("seek",seconds+30)}){Text("+30 с")}
                            }
                            TextButton(onClick={runCatching{ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(source)))}.onFailure{error="Нет браузера"}}){Text("Открыть источник в браузере")}
                        }
                    }
                    if(host||role=="superadmin")TextButton(enabled=!busy,onClick={control("end")}){Text(if(active)"Завершить сеанс" else "Отменить сеанс")}
                }
            }
        }
    }
}
