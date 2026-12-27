package com.scm.party

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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

internal fun passwordError(e:Exception):String = if(e is ApiError) when(e.detail){
    "reset_stale"->"Запрос изменился или истёк. Обновите статус."
    "reset_exists"->"Заявка уже подана. Обновите статус."
    "try_later_reset"->"Повторный запрос возможен через 15 минут."
    "reset_unavailable"->"Сначала завершите активацию SCM ID."
    "superadmin_required"->"Для этого действия нужен суперадминистратор."
    "activate_via_telegram"->"Для первого входа нажмите «Активировать SCM ID». Подтвердите свой Telegram и замените временный пароль."
    "forbidden"->"Недостаточно прав для этого действия."
    "telegram_identity_unconfirmed"->"Telegram не подтвердил пользователя. Проверьте ID."
    "activation_expired"->"Прошло 24 часа. Запросите новый временный пароль у администратора."
    "no_trusted_device"->"Первый вход на телефоне. Нажмите «Войти через Telegram», затем «Сделать устройство доверенным». Код с другого телефона не нужен."
    "device_confirmation_required"->"Сначала подтвердите доверенный телефон."
    "new_password_required"->"Придумайте новый пароль, отличный от временного."
    "already_configured"->"Постоянный логин уже есть. Заменить чужой пароль нельзя."
    "already_issued"->"Временный пароль уже выдан. Он действует 24 часа."
    "registration_required"->"Сначала подтвердите регистрацию пользователя."
    "invalid_credentials"->"Неверный логин или пароль."
    "invalid_code"->"Неверный код. Проверьте код на доверенном телефоне."
    "request_inactive"->"Запрос истёк. Начните вход заново."
    "attempts_exhausted"->"Слишком много неверных попыток. Начните вход заново."
    "current_password_required"->"Введите текущий пароль."
    "login_taken"->"Этот логин уже занят. Выберите другой."
    "invalid_login"->"Логин: от 4 до 24 латинских букв, цифр или знаков подчёркивания."
    "invalid_password"->"Пароль должен содержать от 12 до 128 символов."
    "try_later"->"После трёх ошибок вход по паролю блокируется на час. Попробуйте позже."
    "busy"->"Сервер занят. Повторите попытку."
    "access_denied"->"Доступ запрещён. Проверьте регистрацию или обратитесь к администратору."
    else->goldError(e)
} else goldError(e)

/** Forget typed credentials when the application is no longer visible. */
@Composable private fun ForgetSecretsOnStop(forget:()->Unit){
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val current=rememberUpdatedState(forget)
    DisposableEffect(lifecycle){
        val observer=androidx.lifecycle.LifecycleEventObserver{_,event->
            if(event==androidx.lifecycle.Lifecycle.Event.ON_STOP)current.value()
        }
        lifecycle.addObserver(observer)
        onDispose{lifecycle.removeObserver(observer)}
    }
}

@Composable internal fun GoldPasswordLogin(busy:Boolean,onLogin:(String,String)->Unit){
    val window=(LocalContext.current as? android.app.Activity)?.window
    DisposableEffect(window){
        val flag=android.view.WindowManager.LayoutParams.FLAG_SECURE
        val protectedBefore=((window?.attributes?.flags?:0) and flag)!=0
        window?.addFlags(flag)
        onDispose{if(!protectedBefore)window?.clearFlags(flag)}
    }
    var login by remember{mutableStateOf("")}
    var password by remember{mutableStateOf("")}
    ForgetSecretsOnStop{password=""}
    OutlinedTextField(login,{login=it.take(40)},label={Text("Логин")},singleLine=true,enabled=!busy,modifier=Modifier.fillMaxWidth())
    OutlinedTextField(password,{password=it.take(128)},label={Text("Пароль")},singleLine=true,visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),enabled=!busy,modifier=Modifier.fillMaxWidth())
    ScmButton({val secret=password;password="";onLogin(login.trim().lowercase(java.util.Locale.ROOT),secret)},Modifier.fillMaxWidth(),!busy&&login.isNotBlank()&&password.isNotEmpty()){Text("Войти")}
}

@Composable internal fun GoldPermanentLogin(login:String){
    val ctx=LocalContext.current
    ScmCard(Modifier.fillMaxWidth()){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            Text("Логин для входа",style=MaterialTheme.typography.labelMedium)
            Text(login,style=MaterialTheme.typography.bodyMedium)
            Text("Пароль · ••••••••",style=MaterialTheme.typography.bodyMedium)
            Text("Сохранённый пароль нельзя посмотреть. Вы можете установить новый.",style=MaterialTheme.typography.bodySmall)
            ScmOutline({val clip=ClipData.newPlainText("SCM login",login);clip.description.extras=android.os.PersistableBundle().apply{putBoolean("android.content.extra.IS_SENSITIVE",true)};ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)},Modifier.fillMaxWidth()){Text("Копировать логин")}
        }
    }
}

@Composable internal fun GoldPasswordSettings(token:String,status:JSONObject,onChanged:(JSONObject)->Unit){
    val scope=rememberCoroutineScope()
    val configured=status.optBoolean("configured")
    val reset=status.str("reset_id").isNotBlank()
    val savedLogin=status.str("login")
    val personalReady=status.optBoolean("personal_login_ready")
    val personalFormat=remember{Regex("[a-zA-Z0-9_]{4,24}")}
    var login by remember(token,savedLogin){mutableStateOf(savedLogin.takeIf{personalFormat.matches(it)}.orEmpty())}
    val normalizedLogin=login.trim().lowercase(java.util.Locale.ROOT)
    val loginValid=personalFormat.matches(normalizedLogin)
    var current by remember(token,configured){mutableStateOf("")}
    var password by remember(token,configured){mutableStateOf("")}
    var confirm by remember(token,configured){mutableStateOf("")}
    var busy by remember(token){mutableStateOf(false)}
    var message by remember(token){mutableStateOf("")}
    var failed by remember(token){mutableStateOf(false)}
    val temporary=status.optBoolean("temporary")
    var editing by remember(token,configured,temporary){mutableStateOf(!configured||temporary||reset)}
    var showPassword by remember(token){mutableStateOf(false)}
    ForgetSecretsOnStop{current="";password="";confirm="";showPassword=false}
    ScmSection("Логин и пароль SCM","Личные данные для входа")
    ScmBanner("Это ваши данные для входа. Будьте осторожны. Не делайте скриншоты и никому не передавайте пароль, даже администраторам.")
    if(!configured)Text("Ваш профиль уже зарегистрирован. Задайте логин и пароль для этого же аккаунта.",style=MaterialTheme.typography.bodyMedium)
    LaunchedEffect(showPassword){
        if(showPassword){delay(15000);showPassword=false}
    }
    if(temporary){
        if(status.optBoolean("expired")){ScmBanner("Срок временного пароля истёк. Запросите новый у администратора.",true);return}
        ScmBanner("Введите временный пароль и установите собственный. Логин можно изменить.")
    }
    if(configured && !editing){
        if(savedLogin.isNotBlank()) GoldPermanentLogin(savedLogin)
        else ScmBanner("Используется технический логин. Создайте удобный персональный логин.")
        ScmOutline({editing=true},Modifier.fillMaxWidth()){Text("Изменить логин и пароль")}
        if(message.isNotBlank())ScmBanner(message,failed)
        return
    }
    ScmSection(if(configured)"Изменение данных" else "Создание данных","")
    ScmSettingSwitch("Показать пароль","Скрыть автоматически через 15 секунд",showPassword,{showPassword=it})
    if(personalReady){
        OutlinedTextField(login,{login=it.take(24)},label={Text("Ваш уникальный логин")},singleLine=true,enabled=!busy,isError=login.isNotEmpty()&&!loginValid,supportingText={Text("От 4 до 24 символов: латинские буквы, цифры и _")},modifier=Modifier.fillMaxWidth())
    }else{
        Text("Персональные логины станут доступны после обновления сервера.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if(configured&&!reset)OutlinedTextField(current,{current=it.take(128)},label={Text(if(temporary)"Временный пароль" else "Текущий пароль")},singleLine=true,visualTransformation=if(showPassword) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),enabled=!busy,modifier=Modifier.fillMaxWidth())
    OutlinedTextField(password,{password=it.take(128)},label={Text("Новый пароль (от 12 символов)")},singleLine=true,visualTransformation=if(showPassword) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),enabled=!busy,modifier=Modifier.fillMaxWidth())
    OutlinedTextField(confirm,{confirm=it.take(128)},label={Text("Повторите пароль")},singleLine=true,visualTransformation=if(showPassword) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),enabled=!busy,modifier=Modifier.fillMaxWidth())
    ScmButton({
        val secret=password;val old=current;val requested=normalizedLogin
        current="";password="";confirm="";busy=true;message=""
        scope.launch{
            try{
                val body=json("password" to secret,"current_password" to old)
                if(reset)body.put("reset_id",status.str("reset_id"))
                if(personalReady)body.put("login",requested)
                val result=gold("/auth/password/configure",token,body)
                require(result.optBoolean("configured")&&result.str("login").isNotBlank())
                onChanged(result)
                editing=false
                showPassword=false
                failed=personalReady&&result.str("login")!=requested
                message=if(failed)"Пароль сохранён, но сервер не изменил логин. Проверьте обновление сервера." else "Данные для входа сохранены. Другие сеансы завершены."
            }catch(e:CancellationException){throw e}catch(e:Exception){failed=true;message=passwordError(e)}finally{busy=false}
        }
    },Modifier.fillMaxWidth(),!busy&&password.length>=12&&password==confirm&&(!configured||reset||current.isNotEmpty())&&(!personalReady||loginValid)){Text(if(personalReady)"Сохранить логин и пароль" else if(configured)"Сменить пароль" else "Создать пароль")}
    if(!busy){
        val hint=when{
            personalReady&&!loginValid->"Введите логин от 4 до 24 символов."
            configured&&!reset&&current.isEmpty()->"Введите действующий пароль."
            password.length<12->"Пароль должен содержать минимум 12 символов."
            password!=confirm->"Пароли должны совпадать."
            else->""
        }
        if(hint.isNotBlank())Text(hint,style=MaterialTheme.typography.bodySmall)
    }
    if(configured&&!temporary&&!reset)ScmOutline({current="";password="";confirm="";showPassword=false;editing=false},Modifier.fillMaxWidth(),!busy){Text("Отмена")}
    if(message.isNotBlank())ScmBanner(message,failed)
}

/** SCM Security: explicit enrollment of this phone using a cryptographic key.
 * Enrollment is available only while the server allows legacy-session migration.
 * The private signing key never leaves Android Keystore.
 */
@Composable internal fun GoldTrustedDeviceSettings(token:String, uid:Long, vault:TokenVault){
    val scope=rememberCoroutineScope()
    var devices by remember(token){mutableStateOf<JSONObject?>(null)}
    var pending by remember(token){mutableStateOf<JSONObject?>(null)}
    var securityCode by remember(token){mutableStateOf("")}
    var codeRequestId by remember(token){mutableStateOf("")}
    var codeUntil by remember(token){mutableLongStateOf(0L)}
    var error by remember(token){mutableStateOf("")}
    var message by remember(token){mutableStateOf("")}
    var busy by remember(token){mutableStateOf(false)}
    var refresh by remember(token){mutableIntStateOf(0)}
    var revoke by remember(token){mutableStateOf<JSONObject?>(null)}
    val fingerprint=remember{runCatching{ScmTrustedDeviceKey.fingerprint()}.getOrNull()}
    LaunchedEffect(token){while(true){delay(10000);refresh++}}
    LaunchedEffect(token,codeUntil,codeRequestId){
        if(codeUntil>0L){
            delay((codeUntil-System.currentTimeMillis()).coerceAtLeast(0L))
            securityCode="";codeRequestId="";codeUntil=0L
        }
    }

    LaunchedEffect(token,refresh){
        try{
            devices=gold("/auth/device/enroll/list",token)
            pending=try{gold("/auth/security/pending",token)}catch(e:CancellationException){throw e}catch(e:Exception){null}
            error=""
        }catch(e:CancellationException){throw e}catch(e:Exception){error=passwordError(e)}
    }
    ScmSection("Доверенные устройства","Для защищённого входа с нового телефона")
    if(devices==null&&error.isBlank())LinearProgressIndicator(Modifier.fillMaxWidth())
    val rows=devices?.optJSONArray("devices")
    if(rows!=null&&rows.length()==0)Text("Нет доверенных устройств",style=MaterialTheme.typography.bodyMedium)
    LaunchedEffect(devices,uid,fingerprint){
        if(uid>0 && fingerprint!=null && rows!=null && (0 until rows.length()).any{rows.optJSONObject(it)?.str("fingerprint")==fingerprint}){
            vault.rememberTrusted(uid)
        }
    }
    if(rows!=null){
        for(i in 0 until rows.length()){
            val item=rows.optJSONObject(i)?:continue
            val trusted=item.str("fingerprint")==fingerprint
            ScmCard(Modifier.fillMaxWidth()){
                Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    Text(item.str("label"),style=MaterialTheme.typography.titleSmall)
                    Text(if(trusted)"Это устройство · доверенное" else "Доверенное устройство",color=MaterialTheme.colorScheme.secondary)
                    Text(item.str("fingerprint").take(12)+"…",style=MaterialTheme.typography.labelSmall)
                    TextButton(onClick={revoke=item},enabled=!busy){Text("Удалить устройство")}
                }
            }
        }
    }
    revoke?.let{item->
        ScmDialog(onDismissRequest={if(!busy)revoke=null},title={Text("Удалить доверенное устройство?")},
            text={Text("${item.str("label")}: вход с этого устройства будет прекращён. Старые сеансы, для которых устройство не определено, тоже будут завершены.")},
            confirmButton={ScmButton(onClick={
                busy=true;error=""
                scope.launch{
                    try{
                        gold("/auth/device/enroll/revoke",token,json("fingerprint" to item.str("fingerprint")))
                        if(item.str("fingerprint")==fingerprint)vault.forgetTrusted()
                        revoke=null;message="Устройство удалено из доверенных.";refresh++
                    }catch(e:CancellationException){throw e}catch(e:Exception){error=passwordError(e)}finally{busy=false}
                }
            },enabled=!busy){Text("Удалить")}},
            dismissButton={TextButton(onClick={revoke=null},enabled=!busy){Text("Отмена")}})
    }
    if(fingerprint==null)ScmBanner("Android Keystore недоступен. Проверьте блокировку устройства.",true)
    else if(rows!=null&&!(0 until rows.length()).any{rows.optJSONObject(it)?.str("fingerprint")==fingerprint}){
        ScmButton({
            busy=true;error="";message=""
            scope.launch{
                try{
                    val key=ScmTrustedDeviceKey.publicKey()
                    val challenge=gold("/auth/device/enroll/start",token,json("public_key" to key))
                    val signed=ScmTrustedDeviceKey.sign(
                        challenge.getLong("uid"),challenge.str("generation"),challenge.str("purpose"),
                        challenge.str("request_id"),challenge.str("nonce"))
                    val label=(android.os.Build.MANUFACTURER+" "+android.os.Build.MODEL).trim().take(100).ifBlank{"Android"}
                    val result=gold("/auth/device/enroll/complete",token,json(
                        "request_id" to challenge.str("request_id"),"public_key" to key,
                        "signature" to signed,"label" to label))
                    require(result.str("status")=="trusted")
                    vault.rememberTrusted(uid)
                    message="Это устройство добавлено в доверенные."
                    refresh++
                }catch(e:CancellationException){throw e}catch(e:Exception){error=passwordError(e)}finally{busy=false}
            }
        },Modifier.fillMaxWidth(),!busy){Text("Сделать этот телефон доверенным")}
    }
    val requests=pending?.optJSONArray("requests")
    if(devices!=null&&pending==null)ScmBanner("Не удалось получить запросы на вход. Повторная проверка выполняется автоматически.")
    if(requests!=null&&requests.length()==0)Text("Нет ожидающих запросов на вход",style=MaterialTheme.typography.bodyMedium)
    if(requests!=null&&requests.length()>0){
        ScmSection("Запросы на вход","Новый телефон ожидает подтверждения")
        for(i in 0 until requests.length()){
            val request=requests.optJSONObject(i)?:continue
            val rid=request.str("request_id")
            ScmCard(Modifier.fillMaxWidth()){
                Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
                    Text("Вход с нового устройства",style=MaterialTheme.typography.titleSmall)
                    if(securityCode.isNotBlank()&&codeRequestId==rid&&System.currentTimeMillis()<codeUntil){
                        Text("Защитный код: $securityCode",style=MaterialTheme.typography.titleLarge,color=MaterialTheme.colorScheme.secondary)
                        Text("Введите этот код на новом устройстве. Никому другому его не сообщайте.",
                            style=MaterialTheme.typography.bodySmall)
                    }else{
                        ScmButton({
                            busy=true;error=""
                            scope.launch{
                                try{
                                    val key=ScmTrustedDeviceKey.publicKey()
                                    val ch=gold("/auth/security/approval_challenge",token,json("public_key" to key))
                                    val sig=ScmTrustedDeviceKey.sign(ch.getLong("uid"),ch.str("generation"),ch.str("purpose"),ch.str("request_id"),ch.str("nonce"))
                                    val code=gold("/auth/security/issue",token,json("request_id" to rid,
                                        "approval_challenge_id" to ch.str("request_id"),"public_key" to key,"signature" to sig))
                                    securityCode=code.str("code")
                                    codeRequestId=rid
                                    codeUntil=System.currentTimeMillis()+code.optLong("expires_in",0L).coerceIn(0L,300L)*1000L
                                    refresh++
                                }catch(e:CancellationException){throw e}catch(e:Exception){error=passwordError(e)}finally{busy=false}
                            }
                        },Modifier.fillMaxWidth(),!busy){Text("Показать защитный код")}
                    }
                }
            }
        }
    }
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(error.isNotBlank())ScmBanner(error,true)
    if(message.isNotBlank())ScmBanner(message)
    ScmOutline({refresh++},Modifier.fillMaxWidth(),!busy){Text("Обновить устройства и запросы")}
}

@Composable internal fun GoldNewDeviceApproval(
    busy:Boolean,
    approval:JSONObject,
    onSubmit:(String)->Unit,
    onReset:()->Unit
){
    var code by remember(approval.str("request_id")){mutableStateOf("")}
    ScmSection("SCM Security","Подтвердите новый телефон")
    ScmCard(Modifier.fillMaxWidth()){
        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
            Text("Мы отправили запрос на ваше доверенное устройство.",style=MaterialTheme.typography.bodyMedium)
            Text("Откройте SCM Party на старом телефоне → Настройки → Вход и безопасность → Защитный код.",style=MaterialTheme.typography.bodySmall)
            OutlinedTextField(code,{code=it.filter(Char::isDigit).take(6)},Modifier.fillMaxWidth(),
                label={Text("Шестизначный защитный код")},singleLine=true,
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.NumberPassword),enabled=!busy)
            ScmButton({val entered=code;code="";onSubmit(entered)},Modifier.fillMaxWidth(),!busy&&code.length==6){Text("Подтвердить новое устройство")}
            ScmOutline(onReset,Modifier.fillMaxWidth(),!busy){Text("Отменить и начать заново")}
            Text("Код действует 5 минут. Если старый телефон недоступен, потребуется восстановление аккаунта.",
                style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable internal fun GoldCredentialSettings(token:String){
    var status by remember(token){mutableStateOf<JSONObject?>(null)}
    var error by remember(token){mutableStateOf("")}
    var retry by remember(token){mutableIntStateOf(0)}
    LaunchedEffect(token,retry){
        try{status=gold("/auth/password/status",token);error=""}
        catch(e:CancellationException){throw e}catch(e:Exception){error=passwordError(e)}
    }
    val current=status
    if(current!=null){
        GoldPasswordSettings(token,current){status=it}
        if(current.optBoolean("configured")&&!current.optBoolean("temporary")){
            GoldResetRequest(token){status=it}
        }
    }
    else{
        ScmSection("Логин и пароль SCM")
        if(error.isNotBlank()){ScmBanner(error,true);TextButton(onClick={retry++}){Text("Повторить")}}
        else LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}
