package com.scm.party

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Recovery request only. Never consumes or stores a bearer token. */
@Composable internal fun GoldRecoveryAccess(loginBusy:Boolean){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var available by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    var login by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var proof by remember { mutableStateOf<JSONObject?>(null) }
    var confirmed by remember { mutableStateOf(false) }
    var request by remember { mutableStateOf<JSONObject?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit){
        try{
            val capability=gold("/auth/recovery/capability")
            available=capability.optBoolean("requests_ready")&&!capability.optBoolean("transfer_ready")
        }catch(e:CancellationException){throw e}catch(_:Exception){available=false}
    }
    if(!available)return
    val enabled=!loginBusy&&!busy
    ScmOutline({
        expanded=!expanded
        password=""
        if(!expanded){proof=null;confirmed=false;message="";request=null}
    },Modifier.fillMaxWidth(),enabled){
        Text(if(expanded)"Скрыть восстановление" else "Восстановить через новый Telegram")
    }
    if(!expanded)return
    ScmSection("Восстановление аккаунта","Подтвердите новый Telegram. Заявка не переносит данные и не выдаёт доступ автоматически.")
    fun run(action:suspend ()->Unit){
        busy=true;failed=false;message=""
        scope.launch{
            try{action()}catch(e:CancellationException){throw e}catch(e:Exception){
                failed=true
                message=if(e is ApiError)when(e.detail){
                    "invalid_proof","proof_inactive"->"Подтверждение истекло или ещё не завершено. Проверьте Telegram."
                    "recovery_pending"->"Заявка уже есть. Проверьте её статус с логином и паролем."
                    "target_registered","target_reserved"->"Новый Telegram уже связан с другим аккаунтом или заявкой."
                    "source_unavailable"->"Исходный аккаунт недоступен для восстановления."
                    else->passwordError(e)
                }else goldError(e)
            }finally{busy=false}
        }
    }
    val current=proof
    if(current==null){
        OutlinedTextField(login,{login=it.take(40)},label={Text("Логин SCM")},singleLine=true,enabled=enabled,modifier=Modifier.fillMaxWidth())
        OutlinedTextField(password,{password=it.take(128)},label={Text("Пароль SCM")},singleLine=true,enabled=enabled,visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),modifier=Modifier.fillMaxWidth())
        val valid=enabled&&login.isNotBlank()&&password.isNotEmpty()
        ScmButton({
            val secret=password;password=""
            val account=login.trim().lowercase()
            run{
                val result=gold("/auth/recovery/begin",data=json("login" to account,"password" to secret))
                require(Regex("[A-Za-z0-9_-]{32}").matches(result.str("challenge")))
                require(Regex("[A-Za-z0-9_-]{43}").matches(result.str("device_secret")))
                require(Regex("[0-9]{6}").matches(result.str("verification_code")))
                proof=result;confirmed=false;request=null
            }
        },Modifier.fillMaxWidth(),valid){Text("Начать восстановление")}
        ScmOutline({
            val secret=password;password=""
            val account=login.trim().lowercase()
            run{
                request=gold("/auth/recovery/request_status",data=json("login" to account,"password" to secret))
            }
        },Modifier.fillMaxWidth(),valid){Text("Проверить существующую заявку")}
    }else{
        Text("Код: "+current.str("verification_code"),style=MaterialTheme.typography.titleLarge)
        Text("Откройте ссылку именно в новом Telegram, сверьте код и подтвердите запрос в боте.",style=MaterialTheme.typography.bodySmall)
        ScmButton({
            run{
                val u=Uri.parse(current.str("telegram_url"))
                require(u.scheme=="https"&&u.host=="t.me"&&u.userInfo==null&&u.port==-1&&u.fragment==null&&u.pathSegments.size==1)
                require(Regex("[A-Za-z0-9_]{5,32}").matches(u.pathSegments.single()))
                require(u.encodedQuery=="start=rc_"+current.str("challenge"))
                ctx.startActivity(Intent(Intent.ACTION_VIEW,u))
            }
        },Modifier.fillMaxWidth(),enabled){Text("Открыть Telegram")}
        ScmOutline({
            run{
                val result=gold("/auth/recovery/status",data=json("challenge" to current.str("challenge"),"device_secret" to current.str("device_secret")))
                confirmed=result.optBoolean("target_confirmed")&&result.str("state")=="confirmed"
                message=if(confirmed)"Новый Telegram подтверждён." else "Ждём подтверждения в Telegram."
            }
        },Modifier.fillMaxWidth(),enabled){Text("Проверить подтверждение")}
        ScmButton({
            run{
                val result=gold("/auth/recovery/submit",data=json("challenge" to current.str("challenge"),"device_secret" to current.str("device_secret")))
                require(result.str("request_id").matches(Regex("[0-9a-f]{32}")))
                request=result;proof=null;confirmed=false
            }
        },Modifier.fillMaxWidth(),enabled&&confirmed){Text("Отправить заявку")}
        ScmOutline({proof=null;confirmed=false;message=""},Modifier.fillMaxWidth(),enabled){Text("Начать заново")}
    }
    request?.let{r->
        val status=when(r.str("state")){
            "waiting"->"Ожидает проверки. Обычный срок ожидания — 72 часа."
            "ready"->"Заявка готова к проверке переноса. Автоматический перенос пока закрыт."
            "rejected"->"Заявка отклонена."
            "cancelled"->"Заявка отменена."
            "expired"->"Срок заявки истёк."
            "none"->"Активная заявка не найдена."
            else->"Статус уточняется."
        }
        ScmCard(Modifier.fillMaxWidth()){
            Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text("Статус восстановления",style=MaterialTheme.typography.labelMedium)
                Text(status)
            }
        }
    }
    if(message.isNotBlank())ScmBanner(message,failed)
}
