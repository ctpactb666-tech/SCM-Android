package com.scm.party

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

private fun reviewTime(v:Double):String =
    java.text.SimpleDateFormat("dd.MM.yyyy HH:mm",java.util.Locale.getDefault()).format(java.util.Date((v*1000).toLong()))

private fun reviewIdentity(v:JSONObject):String =
    listOf(v.str("nickname"),v.str("tag"),"Telegram ID "+v.optLong("uid")).filter{it.isNotBlank()}.joinToString(" · ")

private suspend fun reviewCall(token:String,body:JSONObject)=gold("/auth/password/review",token,body)

@Composable internal fun GoldResetRequest(token:String,onChanged:(JSONObject)->Unit){
    var expanded by remember(token){mutableStateOf(false)}
    var data by remember(token){mutableStateOf<JSONObject?>(null)}
    var busy by remember(token){mutableStateOf(false)}
    var error by remember(token){mutableStateOf("")}
    var confirm by remember(token){mutableStateOf("")}
    val scope=rememberCoroutineScope()
    fun refresh(op:String="info"){
        if(busy)return
        busy=true
        error=""
        scope.launch{
            try{
                if(op!="info")reviewCall(token,json("op" to op,"confirm" to true,"request_id" to data?.str("request_id")))
                data=reviewCall(token,json("op" to "info"))
            }catch(e:CancellationException){throw e}
            catch(e:Exception){data=null;error=passwordError(e)}
            finally{busy=false}
        }
    }
    TextButton(onClick={expanded=!expanded;if(expanded)refresh()},enabled=!busy){
        Text(if(expanded)"Скрыть восстановление" else "Сбросить логин и пароль")
    }
    if(!expanded)return
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(error.isNotBlank())ScmBanner(error,true)
    data?.let{r->
        val state=r.str("state")
        Text(reviewIdentity(r),style=MaterialTheme.typography.bodyMedium)
        when(state){
            "none","denied"->{
                if(state=="denied")ScmBanner("Отклонено. "+r.str("reason"),true)
                Text("Суперадминистратор проверит ваш профиль. Через 24 часа после одобрения на этом телефоне можно будет задать новый пароль. Не выходите из аккаунта.")
                ScmOutline({confirm="request"},Modifier.fillMaxWidth(),!busy){Text("Запросить сброс")}
            }
            "waiting"->ScmBanner("На проверке до "+reviewTime(r.optDouble("expires")))
            "approved"->ScmBanner("Одобрено. Смена данных будет доступна "+reviewTime(r.optDouble("ready"))+" по времени телефона.")
            "ready"->if(r.optBoolean("owner")){
                Text("Смените данные до "+reviewTime(r.optDouble("expires")))
                GoldPasswordSettings(token,json("configured" to true,"personal_login_ready" to true,"reset_id" to r.str("request_id"))){
                    expanded=false;data=null;onChanged(it)
                }
            }
        }
        if(state in listOf("waiting","approved","ready")){
            if(!r.optBoolean("owner"))ScmBanner("Смена доступна только в сеансе, из которого подана заявка. Если это не вы, отмените её.",true)
            TextButton(onClick={confirm="cancel"},enabled=!busy){Text("Отменить заявку")}
        }
    }
    TextButton(onClick={refresh()},enabled=!busy){Text("Обновить статус")}
    if(confirm.isNotEmpty())AlertDialog(onDismissRequest={confirm=""},
        title={Text(if(confirm=="cancel")"Отменить заявку?" else "Отправить заявку?")},
        text={Text(if(confirm=="cancel")"Действующий пароль сохранится." else "Суперадминистратор увидит Telegram ID, игровой ник и тег. Передавать пароль не нужно.")},
        confirmButton={TextButton(onClick={refresh(confirm);confirm=""}){Text("Подтвердить")}},
        dismissButton={TextButton(onClick={confirm=""}){Text("Назад")}})
}

@Composable internal fun GoldReviewQueue(token:String,locksOnly:Boolean=false){
    val scope=rememberCoroutineScope()
    var revision by remember(token){mutableIntStateOf(0)}
    var data by remember(token){mutableStateOf<JSONObject?>(null)}
    var busy by remember(token){mutableStateOf(false)}
    var error by remember(token){mutableStateOf("")}
    var selected by remember(token){mutableStateOf<JSONObject?>(null)}
    var op by remember(token){mutableStateOf("")}
    var reason by remember(token){mutableStateOf("")}
    var success by remember(token){mutableStateOf("")}
    LaunchedEffect(token,revision,locksOnly){
        busy=true;data=null
        try{data=reviewCall(token,json("op" to if(locksOnly)"locks" else "queue"));error=""}
        catch(e:CancellationException){throw e}catch(e:Exception){error=passwordError(e)}
        finally{busy=false}
    }
    ScmSection(if(locksOnly)"Блокировки входа" else "Восстановление SCM ID",
        if(locksOnly)"Три ошибки подряд · один час" else "Перед одобрением свяжитесь с владельцем через известный вам контакт.")
    if(error.isNotBlank())ScmBanner(error,true)
    if(success.isNotEmpty())ScmBanner(success)
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    ScmOutline({revision++},Modifier.fillMaxWidth(),!busy){Text("Обновить список")}
    data?.let{snapshot->
        val rows=snapshot.rows(if(locksOnly)"locks" else "requests")
        if(rows.isEmpty())Text(if(locksOnly)"Нет активных блокировок" else "Нет активных заявок на сброс")
        rows.forEach{item->
            ScmCard(Modifier.fillMaxWidth()){
                Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Text(reviewIdentity(item))
                    Text(when{
                        locksOnly->"Вход ограничен до "+reviewTime(item.optDouble("until"))
                        item.str("state")=="waiting"->"Запрос от "+reviewTime(item.optDouble("submitted"))
                        else->"Одобрено · доступно с "+reviewTime(item.optDouble("ready"))
                    })
                    if(item.optBoolean("self"))Text("Нужен другой суперадминистратор")
                    else{
                        if(!locksOnly&&item.str("state")=="waiting")ScmButton({op="approve";selected=item},Modifier.fillMaxWidth(),!busy){Text("Одобрить")}
                        ScmOutline({reason="";op=if(locksOnly)"unlock" else "deny";selected=item},Modifier.fillMaxWidth(),!busy){
                            Text(if(locksOnly)"Снять блокировку" else if(item.str("state")=="waiting")"Отклонить" else "Отозвать одобрение")
                        }
                    }
                }
            }
        }
    }
    selected?.let{item->
        AlertDialog(onDismissRequest={selected=null},title={Text("Подтверждение действия")},
            text={Column(Modifier.verticalScroll(rememberScrollState())){
                Text(reviewIdentity(item))
                when(op){
                    "deny"->OutlinedTextField(reason,{reason=it.take(500)},label={Text("Причина для владельца")})
                    "approve"->Text("Владелец проверен. Через 24 часа он сможет изменить пароль на исходном телефоне.")
                    else->Text("Разрешить повторный ввод пароля? Блокировка аккаунта останется в силе.")
                }
            }},
            confirmButton={TextButton(enabled=!busy&&(op!="deny"||reason.isNotBlank()),onClick={
                val body=json("op" to op,"uid" to item.optLong("uid"),"confirm" to true,"request_id" to item.str("request_id"),
                    "until" to item.optDouble("until",0.0),"reason" to reason.trim())
                busy=true;selected=null;success="";error=""
                scope.launch{
                    try{reviewCall(token,body);success="Решение сохранено";revision++}
                    catch(e:CancellationException){throw e}catch(e:Exception){error=passwordError(e)}
                    finally{busy=false}
                }
            }){Text("Подтвердить")}},
            dismissButton={TextButton(onClick={selected=null}){Text("Отмена")}})
    }
}
