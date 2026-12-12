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
            GoldProfileRow((if(slot==1)"Основной" else "Второй")+" · "+r.str("nickname"),
                r.str("tag")+(if(slot==active)" · Активен" else " · Переключиться"),R.drawable.scm_city_profile,!busy&&slot!=active){
                scope.launch{action("game_profile_switch",json("slot" to slot))}
            }
        }
        if(d.rows("profiles").none{it.optInt("slot")==2})TextButton(onClick={create=true},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp),enabled=!busy){Text(scmTr("+ Создать второй профиль"))}
    }?:ScmOutline({scope.launch{action("game_profiles")}},Modifier.fillMaxWidth(),!busy){Text(scmTr("Загрузить игровые профили"))}
    if(create)ScmDialog(onDismissRequest={if(!busy)create=false},title={Text(scmTr("Второй игровой профиль"))},text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
        Text(scmTr("Отдельный игровой ник и тег. Аккаунт Telegram и баланс остаются общими."))
        OutlinedTextField(nickname,{nickname=it.take(30)},label={Text(scmTr("Игровой ник"))},singleLine=true)
        OutlinedTextField(tag,{tag=it.take(20)},label={Text(scmTr("Игровой тег"))},singleLine=true)
        if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
    }},confirmButton={ScmButton({scope.launch{action("game_profile_create",json("nickname" to nickname.trim(),"tag" to tag.trim()))}},enabled=!busy&&nickname.isNotBlank()&&tag.isNotBlank()){Text(scmTr("Создать"))}},dismissButton={TextButton(onClick={create=false},enabled=!busy){Text(scmTr("Отмена"))}})
}
