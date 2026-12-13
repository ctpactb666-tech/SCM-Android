package com.scm.party

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Review is intentionally unavailable until server-side attestation is ready. */
@Composable internal fun GoldAppReviewAdmin(token:String){
    val scope=rememberCoroutineScope()
    var result by remember(token){mutableStateOf<JSONObject?>(null)}
    var error by remember(token){mutableStateOf("")}
    var success by remember(token){mutableStateOf("")}
    var busy by remember(token){mutableStateOf(false)}
    var revision by remember(token){mutableIntStateOf(0)}
    LaunchedEffect(token,revision){
        try{result=gold("/security/app-review/queue",token);error=""}
        catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}
    }
    val ready=result?.optBoolean("enforcement_ready",false)==true
    ScmSection("SCM Security · проверка приложений","Очередь суперадминистратора")
    if(!ready)ScmBanner("Серверная проверка приложения ещё не подключена. Решения по заявкам и предоставление доступа недоступны.")
    ScmOutline({revision++},Modifier.fillMaxWidth(),!busy){Text("Обновить заявки")}
    if(error.isNotBlank())ScmBanner(error,true)
    if(success.isNotBlank())ScmBanner(success)
    if(result==null&&error.isBlank())LinearProgressIndicator(Modifier.fillMaxWidth())
    val rows=result?.rows("requests").orEmpty()
    if(result!=null&&rows.isEmpty())Text("Активных заявок нет.")
    rows.forEach{item->
        key(item.str("request_id")){
            var reason by remember{mutableStateOf("")}
            val id=item.str("request_id")
            ScmCard(Modifier.fillMaxWidth()){
                Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
                    Text("Проверка устройства",style=MaterialTheme.typography.titleMedium)
                    Text("Telegram ID: ${item.optLong("user_id")}")
                    Text("Устройство: ${item.str("device_label")}")
                    Text("Отпечаток ключа: ${item.str("key_fingerprint")}",style=MaterialTheme.typography.bodySmall)
                    OutlinedTextField(reason,{reason=it.take(500)},Modifier.fillMaxWidth(),
                        label={Text("Причина решения")},maxLines=3,enabled=ready&&!busy)
                    fun decide(decision:String){
                        busy=true;error="";success=""
                        scope.launch{
                            try{
                                val response=gold("/security/app-review/decision",token,json(
                                    "request_id" to id,"decision" to decision,"reason" to reason.trim()))
                                success=if(response.optBoolean("access_granted",false))"Решение сохранено." else "Решение сохранено; доступ не предоставлен."
                                revision++
                            }catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}finally{busy=false}
                        }
                    }
                    ScmButton({decide("approve")},Modifier.fillMaxWidth(),ready&&!busy&&reason.isNotBlank()){Text("Подтвердить")}
                    ScmOutline({decide("reject")},Modifier.fillMaxWidth(),ready&&!busy&&reason.isNotBlank()){Text("Отклонить")}
                }
            }
        }
    }
}
