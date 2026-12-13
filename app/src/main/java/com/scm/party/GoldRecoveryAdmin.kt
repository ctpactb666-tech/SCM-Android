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

/** Superadmin-only view. Server rechecks actual superadmin ownership on each action. */
@Composable internal fun GoldRecoveryAdmin(token:String){
    val scope=rememberCoroutineScope()
    var result by remember(token){mutableStateOf<JSONObject?>(null)}
    var error by remember(token){mutableStateOf("")}
    var success by remember(token){mutableStateOf("")}
    var busy by remember(token){mutableStateOf(false)}
    var revision by remember(token){mutableIntStateOf(0)}
    var transferReady by remember(token){mutableStateOf<Boolean?>(null)}
    LaunchedEffect(token,revision){
        transferReady=try{gold("/auth/recovery/capability").optBoolean("transfer_ready",false)}
        catch(e:CancellationException){throw e}catch(_:Exception){null}
        try{
            result=gold("/security/recovery/queue",token)
            error=""
        }catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}
    }
    ScmSection("SCM Security · восстановление","Досрочное подтверждение и отклонение заявок")
    Text("Подтверждение снимает ожидание 72 часов, но не отменяет проверку пароля, владения новым Telegram и игрового тега.",
        style=MaterialTheme.typography.bodySmall)
    if(transferReady==false)ScmBanner("Перенос данных пока не подключён. Одобрение заявки не переносит аккаунт и не открывает доступ.")
    if(transferReady==null)ScmBanner("Не удалось проверить готовность переноса. Считайте перенос недоступным до подтверждения сервером.")
    ScmOutline({revision++},Modifier.fillMaxWidth(),!busy){Text("Обновить заявки")}
    if(error.isNotBlank())ScmBanner(error,true)
    if(success.isNotBlank())ScmBanner(success)
    val rows=result?.rows("requests").orEmpty().filter{it.str("state") in listOf("waiting","ready")}
    if(result==null&&error.isBlank())LinearProgressIndicator(Modifier.fillMaxWidth())
    if(result!=null&&rows.isEmpty())Text("Активных заявок на восстановление нет.")
    rows.forEach{item->
        key(item.str("request_id")){
            var reason by remember{mutableStateOf("")}
            val id=item.str("request_id")
            ScmCard(Modifier.fillMaxWidth()){
                Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
                    Text("Заявка на восстановление",style=MaterialTheme.typography.titleMedium,
                        color=MaterialTheme.colorScheme.secondary)
                    Text("Старый Telegram ID: ${item.optLong("source_uid")}")
                    Text("Новый Telegram ID: ${item.optLong("target_uid")}")
                    Text("Игровой тег: ${item.str("original_tag")}")
                    Text(if(item.str("state")=="waiting")"Ожидание 72 часов" else if(transferReady==true)"Ожидание завершения владельцем" else "Ожидает готовности переноса",
                        style=MaterialTheme.typography.bodySmall)
                    if(item.str("state")=="waiting"){
                        ScmButton({
                            busy=true;error=""
                            scope.launch{
                                try{
                                    gold("/security/recovery/decision",token,json(
                                        "request_id" to id,"decision" to "approve"))
                                    success=if(transferReady==true)"Досрочное подтверждение выполнено. Проверки владельца сохраняются." else "Ожидание снято. Перенос данных ещё не подключён."
                                    revision++
                                }catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}finally{busy=false}
                            }
                        },Modifier.fillMaxWidth(),!busy){Text("Подтвердить досрочно")}
                    }
                    OutlinedTextField(reason,{reason=it.take(500)},Modifier.fillMaxWidth(),
                        label={Text("Причина отказа")},maxLines=3,enabled=!busy)
                    ScmOutline({
                        busy=true;error=""
                        scope.launch{
                            try{
                                gold("/security/recovery/decision",token,json(
                                    "request_id" to id,"decision" to "reject","reason" to reason.trim()))
                                success="Заявка отклонена. Решение сохранено в журнале."
                                revision++
                            }catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}finally{busy=false}
                        }
                    },Modifier.fillMaxWidth(),!busy&&reason.isNotBlank()){Text("Отклонить заявку")}
                }
            }
        }
    }
}
