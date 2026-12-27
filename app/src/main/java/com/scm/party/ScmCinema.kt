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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import android.view.WindowManager.LayoutParams
import kotlinx.coroutines.*
import org.json.JSONObject


internal class CinemaState {
    var info by mutableStateOf(JSONObject())
    var show by mutableStateOf(false)
}

internal fun viewerLabel(count:Int):String=when{
    count<=0->"Пока нет зрителей"
    count%100 in 11..14->"Смотрят $count человек"
    count%10==1->"Смотрит $count человек"
    count%10 in 2..4->"Смотрят $count человека"
    else->"Смотрят $count человек"
}

@Composable internal fun CinemaMark(modifier:Modifier=Modifier){
    androidx.compose.foundation.Canvas(modifier){
        val u=size.width/24f
        val ink=Color(0xFFFFDB88)
        fun p(x:Int,y:Int)=androidx.compose.ui.geometry.Offset(x*u,y*u)
        fun line(x:Int,y:Int,a:Int,b:Int)=drawLine(ink,p(x,y),p(a,b),1.45f*u,androidx.compose.ui.graphics.StrokeCap.Round)
        line(2,10,22,10);line(22,10,22,22);line(22,22,2,22);line(2,22,2,10)
        line(2,10,1,6);line(1,6,20,1);line(20,1,21,5);line(21,5,2,10)
        line(6,5,10,8);line(13,3,17,6)
        drawPath(androidx.compose.ui.graphics.Path().apply{moveTo(10*u,12*u);lineTo(16*u,16*u);lineTo(10*u,20*u);close()},ink)
    }
}

@Composable internal fun CinemaButton(cinema:CinemaState,compact:Boolean=false){
    val info=cinema.info
    val state=info.optString("state","empty")
    val active=state=="playing"||state=="paused"
    val start=java.text.SimpleDateFormat("HH:mm",java.util.Locale.getDefault()).format(java.util.Date(info.optLong("starts")*1000))
    val label=scmTr("Кинотеатр")
    if(compact){
        val status=when{
            active&&info.has("viewers")->viewerLabel(info.optInt("viewers"))
            state=="planned"->start
            else->""
        }
        IconButton(onClick={cinema.show=true},modifier=Modifier.size(48.dp).testTag("scm_cinema_action")
            .semantics{contentDescription=label;if(status.isNotBlank())stateDescription=status}){
            Surface(shape=CircleShape,color=if(active)Color(0xFF146346)else Color(0xFF0B3028),
                border=androidx.compose.foundation.BorderStroke(1.dp,Color(if(active)0xFF77DEAF else 0xFFC9A458))){
                Box(Modifier.size(38.dp),contentAlignment=Alignment.Center){CinemaMark(Modifier.size(22.dp))}
            }
        }
        return
    }
    FilledTonalButton(onClick={cinema.show=true},shape=CircleShape,
        border=androidx.compose.foundation.BorderStroke(1.dp,Color(if(active)0xFF77DEAF else 0xFFC9A458)),
        contentPadding=PaddingValues(horizontal=10.dp,vertical=0.dp),modifier=Modifier.testTag("scm_cinema_action").heightIn(min=42.dp),
        colors=ButtonDefaults.filledTonalButtonColors(containerColor=if(active)Color(0xFF146346)else Color(0xFF0B3028),contentColor=if(active)Color.White else Color(0xFFFFDE94))){
        CinemaMark(Modifier.size(21.dp))
        Spacer(Modifier.width(6.dp))
        Column{
            Text(if(state=="planned")"$label · $start" else label,color=Color(0xFFFFDB88),style=MaterialTheme.typography.labelLarge,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if(active&&info.has("viewers"))Text("● "+info.optInt("viewers")+" онлайн",style=MaterialTheme.typography.labelSmall,color=Color(0xFF9FF4CC),maxLines=1)
        }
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
    var refreshed by remember(token,show,foreground){mutableStateOf(!foreground)}
    var watching by remember(show,foreground,active,settings,info.optDouble("starts",0.0)){mutableStateOf(false)}
    val occupied=state!="empty"
    fun applyState(value:JSONObject){
        if(value.optLong("revision")>=info.optLong("revision")&&value.optDouble("server_time",0.0)>=info.optDouble("server_time",0.0)){
            if(value.optBoolean("chat_unchanged")&&value.optDouble("starts")==info.optDouble("starts")){
                info.optJSONArray("chat")?.let{value.put("chat",it)}
            }
            info=value;stamp=android.os.SystemClock.elapsedRealtime();refreshed=true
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
    LaunchedEffect(token,show,foreground,active,settings,watching){
        if(!foreground)return@LaunchedEffect
        while(true){
            try{
                val request=JSONObject().put("chat",show)
                if(show&&active){
                    val starts=info.optDouble("starts",0.0)
                    if(!settings&&watching)request.put("watching",starts)
                    info.optJSONArray("chat")?.let{messages->
                        request.put("chat_starts",starts).put("chat_cursor",messages.optJSONObject(0)?.optLong("id")?:0L)
                    }
                }
                applyState(goldHttp("/chat/cinema_state",token,request).json())
                if(error=="Нет связи с кинозалом")error=""
            }catch(e:CancellationException){throw e}catch(_:Exception){error="Нет связи с кинозалом"}
            delay(if(show)2000L else if(active||info.optString("state")=="planned")10000L else 30000L)
        }
    }

    if(!show)return
    CinemaDialog(onDismissRequest={if(settings)settings=false else show=false}){
        Surface(Modifier.fillMaxSize()){
            if(!refreshed){
                Column(Modifier.fillMaxSize().safeDrawingPadding(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                    CircularProgressIndicator()
                    Text(error.ifBlank{"Подключаемся к кинозалу…"})
                    TextButton(onClick={show=false}){Text("Выйти")}
                }
            }else if(active&&!settings)key(info.optString("url"),info.optDouble("starts")){
                CinemaScreen(info,stamp,foreground,busy,host,error,draft,{draft=it.take(500)},
                    {change("post",JSONObject().put("starts",info.getDouble("starts")).put("nonce",nonce).put("body",draft.trim()))},
                    {cmd,pos->control(cmd,pos)},{confirm=true},{show=false},
                    if(staff)({settings=true;error=""}) else null,onWatching={watching=it},onEpisode=if(host&&info.optBoolean("can_replace"))({movie->pending=movie}) else null,
                    onAutoEpisode=if(host&&info.optBoolean("can_replace")&&pending==null&&!confirm)({movie->change("schedule",movie)}) else null)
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

/** Keep the player independent of the host activity's IME pan and scroll state.
 * Match the current window (also when folded or in split screen), not display metrics.
 * The player and chat consume their own safe drawing / IME insets exactly once. */
@Composable internal fun CinemaDialog(onDismissRequest:()->Unit,content:@Composable ()->Unit){
    Dialog(onDismissRequest=onDismissRequest,
        properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)){
        val view=androidx.compose.ui.platform.LocalView.current
        SideEffect{
            val window=(view.parent as? DialogWindowProvider)?.window
            if(window!=null){
                val attrs=window.attributes
                val anchor=android.view.Gravity.TOP or android.view.Gravity.START
                val needsInsets=android.os.Build.VERSION.SDK_INT>=30 &&
                    (attrs.fitInsetsTypes!=0 || attrs.layoutInDisplayCutoutMode!=LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS)
                if(attrs.width!=LayoutParams.MATCH_PARENT || attrs.height!=LayoutParams.MATCH_PARENT ||
                    attrs.gravity!=anchor || needsInsets)window.attributes=attrs.apply{
                    width=LayoutParams.MATCH_PARENT
                    height=LayoutParams.MATCH_PARENT
                    gravity=anchor
                    if(android.os.Build.VERSION.SDK_INT>=30){
                        setFitInsetsTypes(0)
                        layoutInDisplayCutoutMode=LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    }
                }
                if(android.os.Build.VERSION.SDK_INT>=31 && attrs.softInputMode!=LayoutParams.SOFT_INPUT_ADJUST_NOTHING){
                    window.setSoftInputMode(LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
                }
            }
        }
        Surface(Modifier.fillMaxSize(),color=Color(0xFF061C17)){content()}
    }
}
