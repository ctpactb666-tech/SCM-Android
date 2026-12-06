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
import kotlinx.coroutines.launch
import org.json.JSONObject

internal fun passwordError(e:Exception):String = if(e is ApiError) when(e.detail){
    "invalid_login"->"Логин: от 4 до 24 латинских букв, цифр или знаков подчёркивания."
    "login_taken"->"Этот логин уже занят."
    "invalid_credentials"->"Неверный логин или пароль."
    "current_password_required"->"Введите текущий пароль."
    "invalid_password"->"Пароль должен содержать от 12 до 128 символов."
    "try_later"->"Слишком много попыток. Повторите через 5 минут."
    "busy"->"Сервер занят. Повторите попытку."
    "access_denied"->"Доступ запрещён. Проверьте регистрацию или обратитесь к администратору."
    else->goldError(e)
} else goldError(e)

@Composable internal fun GoldPasswordLogin(busy:Boolean,onLogin:(String,String)->Unit){
    var login by remember{mutableStateOf("")}
    var password by remember{mutableStateOf("")}
    OutlinedTextField(login,{login=it.take(40)},label={Text("Логин")},singleLine=true,enabled=!busy,modifier=Modifier.fillMaxWidth())
    OutlinedTextField(password,{password=it.take(128)},label={Text("Пароль")},singleLine=true,visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),enabled=!busy,modifier=Modifier.fillMaxWidth())
    ScmButton({val secret=password;password="";onLogin(login.trim().lowercase(),secret)},Modifier.fillMaxWidth(),!busy&&login.isNotBlank()&&password.isNotEmpty()){Text("Войти")}
}

@Composable internal fun GoldPermanentLogin(login:String){
    val ctx=LocalContext.current
    ScmCard(Modifier.fillMaxWidth()){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            Text("Ваш постоянный логин",style=MaterialTheme.typography.labelMedium)
            Text(login,style=MaterialTheme.typography.bodyMedium)
            ScmOutline({ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("SCM login",login))},Modifier.fillMaxWidth()){Text("Копировать логин")}
        }
    }
}

@Composable internal fun GoldPasswordSettings(token:String,status:JSONObject,onChanged:(JSONObject)->Unit){
    val scope=rememberCoroutineScope()
    val configured=status.optBoolean("configured")
    val personalReady=status.optBoolean("personal_login_ready")
    var personalLogin by remember(token,configured){mutableStateOf("")}
    val validLogin=personalLogin.isBlank()||Regex("[a-z0-9_]{4,24}").matches(personalLogin)
    var current by remember(token,configured){mutableStateOf("")}
    var password by remember(token,configured){mutableStateOf("")}
    var confirm by remember(token,configured){mutableStateOf("")}
    var busy by remember(token){mutableStateOf(false)}
    var message by remember(token){mutableStateOf("")}
    var failed by remember(token){mutableStateOf(false)}
    ScmSection(if(configured)"Смена пароля" else "Создайте пароль",if(personalReady)"Можно выбрать личный логин или сохранить текущий." else "Логин присваивается автоматически и остаётся постоянным.")
    if(status.str("login").isNotBlank())GoldPermanentLogin(status.str("login"))
    if(personalReady)OutlinedTextField(personalLogin,{personalLogin=it.lowercase().take(24)},label={Text("Новый логин (необязательно)")},isError=!validLogin,singleLine=true,enabled=!busy,modifier=Modifier.fillMaxWidth())
    if(configured)OutlinedTextField(current,{current=it.take(128)},label={Text("Текущий пароль")},singleLine=true,visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),enabled=!busy,modifier=Modifier.fillMaxWidth())
    OutlinedTextField(password,{password=it.take(128)},label={Text("Новый пароль (от 12 символов)")},singleLine=true,visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),enabled=!busy,modifier=Modifier.fillMaxWidth())
    OutlinedTextField(confirm,{confirm=it.take(128)},label={Text("Повторите пароль")},singleLine=true,visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),enabled=!busy,modifier=Modifier.fillMaxWidth())
    ScmButton({
        val secret=password;val old=current;val requested=personalLogin.trim()
        current="";password="";confirm="";busy=true;message=""
        scope.launch{
            try{
                val payload=json("password" to secret,"current_password" to old)
                if(personalReady&&requested.isNotBlank())payload.put("login",requested)
                val result=gold("/auth/password/configure",token,payload)
                require(result.optBoolean("configured")&&result.str("login").isNotBlank())
                personalLogin="";failed=false;message="Пароль сохранён. Другие сеансы завершены.";onChanged(result)
            }catch(e:CancellationException){throw e}catch(e:Exception){failed=true;message=passwordError(e)}finally{busy=false}
        }
    },Modifier.fillMaxWidth(),!busy&&(!personalReady||validLogin)&&password.length>=12&&password==confirm&&(!configured||current.isNotEmpty())){Text(if(configured)"Сменить пароль" else "Создать пароль")}
    if(message.isNotBlank())ScmBanner(message,failed)
}
