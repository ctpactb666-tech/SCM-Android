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

@Composable internal fun CinemaButton(cinema:CinemaState){
    val info=cinema.info
    val state=info.optString("state","empty")
    val active=state=="playing"||state=="paused"
    val start=java.text.SimpleDateFormat("HH:mm",java.util.Locale.getDefault()).format(java.util.Date(info.optLong("starts")*1000))
    FilledTonalButton(onClick={cinema.show=true},shape=CircleShape,
        contentPadding=PaddingValues(horizontal=10.dp,vertical=0.dp),modifier=Modifier.height(36.dp),
        colors=ButtonDefaults.filledTonalButtonColors(containerColor=if(active)Color(0xFF146346)else MaterialTheme.colorScheme.surfaceVariant,contentColor=if(active)Color.White else MaterialTheme.colorScheme.onSurface)){
        Text(when(state){"planned"->"Кинотеатр · $start";"playing"->"▶ Кинотеатр";"paused"->"Ⅱ Кинотеатр";else->"Кинотеатр"},style=MaterialTheme.typography.labelMedium,maxLines=1)
    }
}

@Composable internal fun ScmCinema(token:String,role:String?,cinema:CinemaState,foreground:Boolean){
    var info by cinema::info
    var show by cinema::show
    var stamp by remember(token){mutableLongStateOf(0L)}
    var draft by remember(info.optDouble("starts",0.0)){mutableStateOf("")}
    val nonce by remember(draft){mutableStateOf(java.util.UUID.randomUUID().toString())}
    var confirm by remember(show){mutableStateOf(false)}
    var error by remember(token){mutableStateOf("")}
    var busy by remember(token){mutableStateOf(false)}
    val scope=rememberCoroutineScope()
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
        body.put("chat",true).put("revision",info.optLong("revision"))
        scope.launch{
            try{
                applyState(goldHttp("/chat/cinema_"+action,token,body).json())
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
    Dialog(onDismissRequest={show=false},properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)){
        Surface(Modifier.fillMaxSize()){
            if(active)key(info.optString("url"),info.optDouble("starts")){
                CinemaScreen(info,stamp,foreground,busy,host||role=="superadmin",error,draft,{draft=it.take(500)},
                    {change("post",JSONObject().put("starts",info.getDouble("starts")).put("nonce",nonce).put("body",draft.trim()))},
                    {cmd,pos->control(cmd,pos)},{confirm=true},{show=false})
            }else Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(14.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){
                    Text("Кинотеатр",Modifier.weight(1f),style=MaterialTheme.typography.headlineSmall)
                    TextButton(onClick={show=false}){Text("Выйти")}
                }
                if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
                if(state=="empty"){
                    if(staff)CinemaSources(busy){change("schedule",it)}
                    else Text("Сейчас нет сеансов")
                }else{
                    Text(info.optString("title"),style=MaterialTheme.typography.titleLarge)
                    Text("Начало "+java.text.SimpleDateFormat("dd.MM · HH:mm",java.util.Locale.getDefault()).format(java.util.Date(info.optLong("starts")*1000)))
                    if(host)Button(enabled=!busy,onClick={control("start")}){Text("Начать сейчас")}
                    if(host||role=="superadmin")TextButton(enabled=!busy,onClick={confirm=true}){Text("Отменить сеанс")}
                }
            }
        }
        if(confirm)AlertDialog(onDismissRequest={confirm=false},title={Text("Завершить сеанс для всех?")},
            confirmButton={TextButton(onClick={confirm=false;control("end")}){Text("Завершить")}},
            dismissButton={TextButton(onClick={confirm=false}){Text("Назад")}})
    }
}
