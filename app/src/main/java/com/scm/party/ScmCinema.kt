package com.scm.party

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*
import org.json.JSONObject


internal val LocalCinema=compositionLocalOf<CinemaState?>{null}

internal class CinemaState {
    var info by mutableStateOf(JSONObject())
    var show by mutableStateOf(false)
}

@Composable internal fun CinemaMark(modifier:Modifier=Modifier){
    androidx.compose.foundation.Canvas(modifier){
        val u=size.width/24f
        val ink=Color(0xFFFFDB88)
        fun p(x:Int,y:Int)=androidx.compose.ui.geometry.Offset(x*u,y*u)
        drawRoundRect(ink,p(1,3),androidx.compose.ui.geometry.Size(22*u,18*u),androidx.compose.ui.geometry.CornerRadius(3*u),androidx.compose.ui.graphics.drawscope.Stroke(1.5f*u))
        for(y in listOf(7,17))drawLine(ink,p(1,y),p(23,y),1.35f*u)
        for(x in listOf(6,12,18)){
            drawLine(ink,p(x,3),p(x,7),1.4f*u)
            drawLine(ink,p(x,17),p(x,21),1.4f*u)
        }
        drawPath(androidx.compose.ui.graphics.Path().apply{moveTo(10*u,8.5f*u);lineTo(16*u,12*u);lineTo(10*u,15.5f*u);close()},ink)
    }
}

@Composable internal fun CinemaButton(cinema:CinemaState){
    val info=cinema.info
    val state=info.optString("state","empty")
    val active=state=="playing"||state=="paused"
    val start=java.text.SimpleDateFormat("HH:mm",java.util.Locale.getDefault()).format(java.util.Date(info.optLong("starts")*1000))
    FilledTonalButton(onClick={cinema.show=true},shape=CircleShape,
        border=androidx.compose.foundation.BorderStroke(1.dp,Color(if(active)0xFF77DEAF else 0xFFC9A458)),
        contentPadding=PaddingValues(horizontal=10.dp,vertical=0.dp),modifier=Modifier.heightIn(min=42.dp),
        colors=ButtonDefaults.filledTonalButtonColors(containerColor=if(active)Color(0xFF146346)else Color(0xFF0B3028),contentColor=if(active)Color.White else Color(0xFFFFDE94))){
        CinemaMark(Modifier.size(21.dp))
        Spacer(Modifier.width(6.dp))
        Text(if(state=="planned")"Кинотеатр · $start" else "Кинотеатр",color=Color(0xFFFFDB88),style=MaterialTheme.typography.labelLarge,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

@Composable internal fun ScmCinema(token:String,role:String?,cinema:CinemaState,foreground:Boolean){
    var info by cinema::info
    var show by cinema::show
    var stamp by remember(token){mutableLongStateOf(0L)}
    var draft by remember(info.optDouble("starts",0.0)){mutableStateOf("")}
    val nonce by remember(draft){mutableStateOf(java.util.UUID.randomUUID().toString())}
    var confirm by remember(show,info.optDouble("starts",0.0)){mutableStateOf(false)}
    var error by remember(token){mutableStateOf("")}
    var busy by remember(token){mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    val state=info.optString("state","empty")
    val active=state=="playing"||state=="paused"
    val staff=info.optBoolean("staff",role in listOf("admin","moderator","superadmin"))
    val host=staff&&info.optBoolean("host")
    var settings by remember(show,info.optDouble("starts",0.0)){mutableStateOf(false)}
    var pending by remember(show,settings,info.optDouble("starts",0.0)){mutableStateOf<JSONObject?>(null)}
    val occupied=state!="empty"
    fun applyState(value:JSONObject){
        if(value.optLong("revision")>=info.optLong("revision")&&value.optDouble("server_time",0.0)>=info.optDouble("server_time",0.0)){
            info=value;stamp=android.os.SystemClock.elapsedRealtime()
        }
    }
    fun change(action:String,body:JSONObject){
        if(busy)return
        busy=true
        if(action=="schedule"&&occupied)body.put("replace",true).put("starts",info.optDouble("starts"))
        body.put("chat",true).put("revision",info.optLong("revision"))
        scope.launch{
            try{
                applyState(goldHttp("/chat/cinema_"+action,token,body).json())
                if(action=="schedule")settings=false
                if(action=="post"&&nonce==body.optString("nonce"))draft=""
                error=""
            }
            catch(e:CancellationException){throw e}
            catch(e:Exception){error=if(action=="post")"Не отправлено. Проверьте доступ к чату и повторите." else if(e is ApiError&&e.status==409)"Сеанс уже изменился. Проверьте расписание." else "Не удалось изменить сеанс. Проверьте ссылку и доступ."}
            finally{busy=false}
        }
    }
    fun control(command:String,seconds:Int=0)=change("control",JSONObject().put("command",command).put("seconds",seconds.coerceIn(0,43200)))
    LaunchedEffect(token,show,foreground){
        if(!foreground)return@LaunchedEffect
        while(true){
            try{
                applyState(goldHttp("/chat/cinema_state",token,JSONObject().put("chat",show)).json())
                if(error=="Нет связи с кинозалом")error=""
            }catch(e:CancellationException){throw e}catch(_:Exception){error="Нет связи с кинозалом"}
            delay(if(show)2000L else if(info.optString("state")=="planned")10000L else 30000L)
        }
    }

    if(!show)return
    Dialog(onDismissRequest={if(settings)settings=false else show=false},
        properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)){
        Surface(Modifier.fillMaxSize()){
            if(active&&!settings)key(info.optString("url"),info.optDouble("starts")){
                CinemaScreen(info,stamp,foreground,busy,host,error,draft,{draft=it.take(500)},
                    {change("post",JSONObject().put("starts",info.getDouble("starts")).put("nonce",nonce).put("body",draft.trim()))},
                    {cmd,pos->control(cmd,pos)},{confirm=true},{show=false},
                    if(staff)({settings=true;error=""}) else null)
            }else Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){
                    Text(if(settings||(!occupied&&staff))"Настройки трансляции" else "Кинотеатр",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                    TextButton(onClick={if(settings)settings=false else show=false}){Text(if(settings)"Назад" else "Выйти")}
                }
                if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
                if(occupied){
                    ElevatedCard(Modifier.fillMaxWidth()){
                        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                            Text(when{!active->"Запланировано";state=="paused"->"На паузе";else->"Сейчас в эфире"},color=MaterialTheme.colorScheme.primary)
                            Text(info.optString("title"),style=MaterialTheme.typography.titleLarge)
                            if(!active)Text("Начало "+java.text.SimpleDateFormat("dd.MM · HH:mm",java.util.Locale.getDefault()).format(java.util.Date(info.optLong("starts")*1000)))
                            if(host){
                                Text("Вы ведёте трансляцию")
                                if(!active)Button(enabled=!busy,onClick={control("start")}){Text("Начать сейчас")}
                                OutlinedButton(enabled=!busy,onClick={confirm=true}){Text(if(active)"Завершить сеанс" else "Отменить сеанс",color=MaterialTheme.colorScheme.error)}
                            }else if(staff)Text("Управляет тот, кто запустил сеанс. Вы сможете начать свой показ после завершения этого.")
                        }
                    }
                    if(staff&&!settings)Button(onClick={settings=true}){Text("Настройки трансляции")}
                }else if(!staff)Text("Сейчас нет сеансов")
                if(staff&&(!occupied||settings)){
                    if(occupied&&host&&!info.optBoolean("can_replace"))Text("Для смены фильма обновите сервер SCM или завершите текущий сеанс.")
                    CinemaSources(busy,occupied, !occupied||(host&&info.optBoolean("can_replace"))){body->
                        if(occupied)pending=body else change("schedule",body)
                    }
                }
            }
        }
        pending?.let{movie->
            AlertDialog(onDismissRequest={pending=null},title={Text("Сменить фильм для всех?")},
                text={Text("Текущий сеанс завершится, чат очистится. Следующий фильм — "+movie.optString("title"))},
                confirmButton={TextButton(enabled=host&&!busy,onClick={pending=null;change("schedule",movie)}){Text("Сменить фильм")}},
                dismissButton={TextButton(onClick={pending=null}){Text("Отмена")}})
        }
        if(confirm&&host)AlertDialog(onDismissRequest={confirm=false},title={Text("Завершить сеанс для всех?")},
            confirmButton={TextButton(onClick={confirm=false;control("end")}){Text("Завершить")}},
            dismissButton={TextButton(onClick={confirm=false}){Text("Назад")}})
    }
}
