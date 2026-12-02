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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable internal fun GoldStaffContact(token:String,uid:Long){
    if(uid==0L)return
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var saved by remember(token,uid){mutableStateOf<String?>(null)}
    var edit by remember(token,uid){mutableStateOf("")}
    var editing by remember(token,uid){mutableStateOf(false)}
    var busy by remember(token,uid){mutableStateOf(false)}
    var error by remember(token,uid){mutableStateOf("")}
    suspend fun load(){saved=goldAction(token,"collections","staff_contact_get",json("uid" to uid)).str("phone")}
    suspend fun task(f:suspend ()->Unit){if(busy)return;busy=true;error="";try{f()}catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}finally{busy=false}}
    LaunchedEffect(token,uid){task{load()}}
    ScmCard(Modifier.fillMaxWidth()){
        Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            Text(scmTr("Телефон для связи"),color=GoldLight,style=MaterialTheme.typography.titleMedium)
            Text(scmTr("Только администрация · не виден пользователю"),style=MaterialTheme.typography.bodySmall)
            if(error.isNotBlank())ScmBanner(error,true)
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(saved==null&&!busy)ScmOutline({scope.launch{task{load()}}},Modifier.fillMaxWidth()){Text(scmTr("Повторить загрузку"))}
            saved?.let{number->
                if(number.isBlank())Text(scmTr("Номер не указан"))else{
                    ScmCopyText(number,"Телефон")
                    ScmButton({
                        try{ctx.startActivity(Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",number,null)))}
                        catch(_:Exception){error="Не удалось открыть приложение телефона"}
                    },Modifier.fillMaxWidth()){Text(scmTr("Позвонить"))}
                }
                if(editing){
                    OutlinedTextField(edit,{edit=it.take(40)},Modifier.fillMaxWidth(),label={Text(scmTr("Номер телефона"))},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone))
                    ScmButton({scope.launch{task{
                        saved=goldAction(token,"collections","staff_contact_set",json("uid" to uid,"phone" to edit,"confirm" to true)).str("phone");editing=false
                    }}},Modifier.fillMaxWidth(),!busy){Text(if(edit.isBlank())"Удалить номер" else "Сохранить номер")}
                    TextButton(enabled=!busy,onClick={editing=false}){Text(scmTr("Отмена"))}
                }else ScmOutline({edit=number;editing=true},Modifier.fillMaxWidth(),!busy){Text(if(number.isBlank())"Добавить номер" else "Изменить номер")}
            }
        }
    }
}
