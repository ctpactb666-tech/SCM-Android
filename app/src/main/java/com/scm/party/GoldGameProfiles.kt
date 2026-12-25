package com.scm.party

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable internal fun GoldProfileRow(title:String,subtitle:String,icon:Int,enabled:Boolean=true,onClick:()->Unit){
    Row(Modifier.fillMaxWidth().heightIn(min=56.dp).clickable(enabled=enabled,onClick=onClick).padding(horizontal=10.dp,vertical=7.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        ScmCityIcon(icon,Modifier.size(32.dp))
        Column(Modifier.weight(1f)){Text(scmTr(title),style=MaterialTheme.typography.titleSmall,color=if(enabled)MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant);if(subtitle.isNotBlank())Text(scmTr(subtitle),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
        if(enabled)Icon(painterResource(R.drawable.ic_scm_arrow),null,Modifier.size(18.dp),tint=MaterialTheme.colorScheme.secondary)
    }
}

@Composable internal fun GoldApplicationsButton(count:Int?,open:()->Unit){
    ScmActionTile("Заявки на сборы"+(if(count!=null&&count>0)"  +$count" else ""),
        if(count==null)"Открыть очередь" else if(count==0)"Нет новых заявок" else "Ожидают проверки: $count",
        R.drawable.ic_scm_receipt,onClick=open)
}

@Composable internal fun GoldGameProfiles(token:String,changed:(JSONObject)->Unit){
    var data by remember(token){mutableStateOf<JSONObject?>(null)}
    var error by remember(token){mutableStateOf("")}
    var busy by remember(token){mutableStateOf(false)}
    var editMain by remember(token){mutableStateOf(false)}
    var create by remember(token){mutableStateOf(false)}
    var nickname by remember(token){mutableStateOf("")}
    var tag by remember(token){mutableStateOf("")}
    val scope=rememberCoroutineScope()
    suspend fun action(name:String,body:JSONObject=JSONObject()){
        if(busy)return
        busy=true
        try{
            val result=goldAction(token,"collections",name,body)
            data=result;error=""
            if(name!="game_profiles"){create=false;changed(result)}
        }catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}finally{busy=false}
    }
    LaunchedEffect(token){action("game_profiles")}
    ScmSection("Игровые профили")
    if(error.isNotBlank())ScmBanner(error,true)
    data?.let{d->
        val active=d.optInt("active")
        d.rows("profiles").forEach{r->
            val slot=r.optInt("slot")
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Box(Modifier.weight(1f)){
                    GoldProfileRow((if(slot==1)"Основной" else "Второй")+" · "+r.str("nickname"),
                        r.str("tag")+(if(slot==active)" · Активен" else " · Переключиться"),R.drawable.scm_city_profile,!busy&&slot!=active){
                        scope.launch{action("game_profile_switch",json("slot" to slot))}
                    }
                }
                if(slot==1)IconButton(enabled=!busy,onClick={editMain=true;nickname=r.str("nickname");tag=r.str("tag");error="";create=true}){
                    Icon(painterResource(R.drawable.ic_scm_edit),"Изменить основной игровой профиль",Modifier.size(20.dp))
                }
            }
        }
        if(d.rows("profiles").none{it.optInt("slot")==2})TextButton(onClick={editMain=false;nickname="";tag="";error="";create=true},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp),enabled=!busy){Text(scmTr("+ Добавить второй профиль"))}
    }?:ScmOutline({scope.launch{action("game_profiles")}},Modifier.fillMaxWidth(),!busy){Text(scmTr("Загрузить игровые профили"))}
    if(create)ScmDialog(onDismissRequest={if(!busy)create=false},title={Text(scmTr(if(editMain)"Основной игровой профиль" else "Второй игровой профиль"))},text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
        if(editMain)Text("Ник и тег изменятся также в боте и в текущих сборах.") else Text(scmTr("Отдельный игровой ник и тег. Аккаунт Telegram и баланс остаются общими."))
        OutlinedTextField(nickname,{nickname=it.take(30)},label={Text(scmTr("Игровой ник"))},singleLine=true)
        OutlinedTextField(tag,{tag=it.take(20)},label={Text(scmTr("Игровой тег"))},singleLine=true)
        if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
    }},confirmButton={ScmButton({scope.launch{action(if(editMain)"game_profile_edit" else "game_profile_create",json("slot" to (if(editMain)1 else 2),"nickname" to nickname.trim(),"tag" to tag.trim()))}},enabled=!busy&&nickname.isNotBlank()&&tag.isNotBlank()){Text(scmTr(if(editMain)"Сохранить" else "Создать"))}},dismissButton={TextButton(onClick={create=false},enabled=!busy){Text(scmTr("Отмена"))}})
}

@Composable internal fun GoldQuickGameSwitch(token:String,changed:(JSONObject)->Unit){
    var data by remember(token){mutableStateOf<JSONObject?>(null)}
    var opened by remember(token){mutableStateOf(false)}
    var busy by remember(token){mutableStateOf(false)}
    var error by remember(token){mutableStateOf("")}
    var notice by remember(token){mutableStateOf("")}
    val scope=rememberCoroutineScope()
    LaunchedEffect(token){
        try{data=goldAction(token,"collections","game_profiles")}
        catch(e:CancellationException){throw e}catch(_:Exception){}
    }
    LaunchedEffect(notice){if(notice.isNotBlank()){kotlinx.coroutines.delay(3000);notice=""}}
    val profiles=data?.rows("profiles").orEmpty()
    if(profiles.size>=2){
        Column(horizontalAlignment=Alignment.CenterHorizontally){
            IconButton(onClick={opened=true},enabled=!busy){
                Text("⇄",style=MaterialTheme.typography.headlineMedium,color=MaterialTheme.colorScheme.secondary)
            }
            Text("${data?.optInt("active")}/2",style=MaterialTheme.typography.labelSmall)
            if(notice.isNotBlank())Text(notice,style=MaterialTheme.typography.labelSmall)
        }
    }
    if(opened)ScmDialog(onDismissRequest={if(!busy)opened=false},title={Text("Игровой профиль")},text={
        Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
            profiles.forEach{row->
                val slot=row.optInt("slot")
                GoldProfileRow("Профиль №$slot · "+row.str("nickname"),row.str("tag")+(if(slot==data?.optInt("active"))" · Активен" else ""),R.drawable.scm_city_profile,!busy){
                    if(slot==data?.optInt("active"))opened=false
                    else scope.launch{
                        busy=true;error=""
                        try{
                            val result=goldAction(token,"collections","game_profile_switch",json("slot" to slot))
                            check(result.optInt("active")==slot){"Сервер не подтвердил переключение"}
                            data=result;changed(result);opened=false;notice="Профиль №$slot"
                        }catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}finally{busy=false}
                    }
                }
            }
            Text("Активный профиль для участия в сборах",style=MaterialTheme.typography.bodySmall)
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(error.isNotBlank())ScmBanner(error,true)
        }
    },confirmButton={TextButton(onClick={opened=false},enabled=!busy){Text("Закрыть")}})
}

@Composable internal fun GoldProfileAccounts(profiles:List<JSONObject>,active:Int?=null,onSwitch:((Int)->Unit)?=null){
    val rows=profiles.filter{it.optInt("slot") in 1..2&&it.str("nickname").isNotBlank()}.distinctBy{it.optInt("slot")}.sortedBy{it.optInt("slot")}
    if(rows.isEmpty())return
    Row(Modifier.fillMaxWidth().padding(vertical=6.dp),horizontalArrangement=Arrangement.spacedBy(8.dp,Alignment.CenterHorizontally)){
        rows.forEach{row->
            val slot=row.optInt("slot")
            Column(Modifier.weight(1f).padding(top=if(rows.size==2&&slot==2)8.dp else 0.dp),horizontalAlignment=Alignment.CenterHorizontally){
                Text(if(rows.size==1)"Игровой аккаунт" else if(slot==1)"Основной" else "Второй",style=MaterialTheme.typography.labelSmall)
                Text(row.str("nickname"),style=MaterialTheme.typography.titleMedium,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                if(row.str("tag").isNotBlank())ScmCopyText(row.str("tag"),"Игровой тег")
                if(active==slot)Text("Активен",color=MaterialTheme.colorScheme.secondary,style=MaterialTheme.typography.labelSmall)
                else if(onSwitch!=null)TextButton(onClick={onSwitch(slot)}){Text("Выбрать")}
            }
        }
    }
}

@Composable internal fun GoldOwnProfileAccounts(token:String,fallback:JSONObject,changed:(JSONObject)->Unit){
    var data by remember(token){mutableStateOf<JSONObject?>(null)}
    var busy by remember(token){mutableStateOf(false)}
    var error by remember(token){mutableStateOf("")}
    val scope=rememberCoroutineScope()
    LaunchedEffect(token){
        try{data=goldAction(token,"collections","game_profiles")}
        catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}
    }
    val rows=data?.rows("profiles").orEmpty()
    if(rows.isNotEmpty())GoldProfileAccounts(rows,data?.optInt("active"),if(busy)null else {slot:Int->
        scope.launch{
            busy=true;error=""
            try{
                val result=goldAction(token,"collections","game_profile_switch",json("slot" to slot))
                check(result.optInt("active")==slot)
                data=result;changed(result)
            }catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}finally{busy=false}
        }
    }) else if(fallback.str("nickname").isNotBlank()){
        Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally){
            Text("Текущий игровой аккаунт",style=MaterialTheme.typography.labelSmall)
            Text(fallback.str("nickname"));if(fallback.str("tag").isNotBlank())ScmCopyText(fallback.str("tag"),"Игровой тег")
        }
    }
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(error.isNotBlank())ScmBanner(error,true)
}
