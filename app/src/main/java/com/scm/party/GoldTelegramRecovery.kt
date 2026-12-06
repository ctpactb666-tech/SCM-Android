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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/** New Telegram ownership proof, not an account transfer or login. */
@Composable internal fun GoldTelegramRecovery(onClose:()->Unit){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var login by remember{mutableStateOf("")}
    var password by remember{mutableStateOf("")}
    var proof by remember{mutableStateOf<JSONObject?>(null)}
    var status by remember{mutableStateOf<JSONObject?>(null)}
    var request by remember{mutableStateOf<JSONObject?>(null)}
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf("")}

    ScmSection("Восстановление SCM","Привязка аккаунта к новому Telegram")
    Text("Если старый Telegram утрачен, подтвердите новый Telegram через SCM Bot. "
        +"Заявка будет ожидать 72 часа либо решения суперадминистратора. "
        +"Баланс, игровой тег и история не изменяются на этом этапе.",
        style=MaterialTheme.typography.bodyMedium)
    if(request!=null){
        ScmBanner("Заявка создана. Перенос аккаунта ещё не выполнен.")
        Text("Статус: "+request!!.str("state"),style=MaterialTheme.typography.bodySmall)
        Text("Ожидание: "+request!!.optLong("remaining_seconds").toString()+" секунд",
            style=MaterialTheme.typography.bodySmall)
        ScmOutline(onClose,Modifier.fillMaxWidth()){Text("Закрыть")}
        return
    }
    val current=proof
    if(current==null){
        OutlinedTextField(login,{login=it.take(40)},Modifier.fillMaxWidth(),
            label={Text("Логин SCM")},singleLine=true,enabled=!busy)
        OutlinedTextField(password,{password=it.take(128)},Modifier.fillMaxWidth(),
            label={Text("Пароль SCM")},singleLine=true,enabled=!busy,
            visualTransformation=PasswordVisualTransformation(),
            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password))
        ScmButton({
            val entered=password
            password=""
            scope.launch{
                busy=true;error=""
                try{
                    proof=gold("/auth/recovery/begin",data=json(
                        "login" to login.trim().lowercase(java.util.Locale.ROOT),"password" to entered))
                }catch(e:CancellationException){throw e}
                catch(e:Exception){error=passwordError(e)}
                finally{busy=false}
            }
        },Modifier.fillMaxWidth(),!busy&&login.isNotBlank()&&password.isNotBlank()){Text("Начать восстановление")}
    }else{
        Text("Контрольный код: "+current.str("verification_code"),
            style=MaterialTheme.typography.titleLarge,color=MaterialTheme.colorScheme.secondary)
        Text("Новый Telegram должен открыть ссылку и подтвердить этот код "
            +"в личном чате SCM Bot. Он не должен быть зарегистрирован заранее.",
            style=MaterialTheme.typography.bodySmall)
        ScmButton({
            try{
                val uri=Uri.parse(current.str("telegram_url"))
                require(uri.scheme=="https"&&uri.host=="t.me"&&uri.port==-1
                    &&uri.userInfo==null&&uri.fragment==null&&uri.pathSegments.size==1)
                ctx.startActivity(Intent(Intent.ACTION_VIEW,uri))
            }catch(e:Exception){error=passwordError(e)}
        },Modifier.fillMaxWidth(),!busy){Text("Открыть новый Telegram")}
        LaunchedEffect(current.str("challenge")){
            while(true){
                delay(3000)
                try{
                    status=gold("/auth/recovery/status",data=json(
                        "challenge" to current.str("challenge"),
                        "device_secret" to current.str("device_secret")))
                }catch(e:CancellationException){throw e}
                catch(e:Exception){error=passwordError(e);break}
                if(status?.optBoolean("target_confirmed")==true)break
            }
        }
        Text(if(status?.optBoolean("target_confirmed")==true)
                "Новый Telegram подтверждён." else "Ожидаем подтверждения в Telegram…",
            style=MaterialTheme.typography.bodySmall)
        ScmButton({
            scope.launch{
                busy=true;error=""
                try{
                    request=gold("/auth/recovery/submit",data=json(
                        "challenge" to current.str("challenge"),
                        "device_secret" to current.str("device_secret")))
                    proof=null
                }catch(e:CancellationException){throw e}
                catch(e:Exception){error=passwordError(e)}
                finally{busy=false}
            }
        },Modifier.fillMaxWidth(),!busy&&status?.optBoolean("target_confirmed")==true){
            Text("Отправить заявку на перенос")
        }
        ScmOutline({proof=null;status=null;error=""},Modifier.fillMaxWidth(),!busy){Text("Начать заново")}
    }
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(error.isNotBlank())ScmBanner(error,true)
    ScmOutline(onClose,Modifier.fillMaxWidth(),!busy){Text("Назад ко входу")}
}
