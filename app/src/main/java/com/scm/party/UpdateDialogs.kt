package com.scm.party

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.io.File

private fun updateError(e:Exception):String = if(e is ApiError) e.detail.ifBlank{"Ошибка сервера HTTP ${e.status}"} else e.message?.take(200) ?: "Операция не завершена"

@Composable internal fun UpdateDialog(ctx:Context,initial:JSONObject?,close:()->Unit){
    var release by remember { mutableStateOf(initial) };var busy by remember{mutableStateOf(false)}
    var loaded by remember{mutableStateOf(false)};var error by remember{mutableStateOf("")}
    var progress by remember{mutableIntStateOf(0)};var file by remember{mutableStateOf<File?>(null)}
    var allowed by remember{mutableStateOf(ScmUpdates.permission(ctx))}
    val scope=rememberCoroutineScope()
    LaunchedEffect(Unit){try{release=ScmUpdates.latest(ctx)}catch(e:Exception){if(e is CancellationException)throw e;error=updateError(e)}finally{loaded=true}}
    LaunchedEffect(Unit){while(true){delay(1000);allowed=ScmUpdates.permission(ctx)}}
    ScmDialog(onDismissRequest={if(!busy)close()},title={Text(if(release!=null)"Доступно обновление" else "Обновления SCM Party")},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
        ScmCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) { Text(scmTr("Установленная версия"),style=MaterialTheme.typography.labelMedium); Text(ScmUpdates.version(ctx),style=MaterialTheme.typography.titleLarge,color=MaterialTheme.colorScheme.secondary) } }
        if(!loaded) CircularProgressIndicator()
        if(loaded && release==null && error.isEmpty())ScmBanner("Новых стабильных версий нет")
        release?.let{r->
            ScmSection("Новая версия ${r.optString("version")}")
            Text(r.optString("notes").ifBlank{"Обновление SCM Party"})
            Text(scmTr("Размер: ")+"${r.optLong("size")/1024/1024} МБ")
            if(busy||file!=null){ val animated by androidx.compose.animation.core.animateFloatAsState(progress.coerceIn(0,100)/100f,label="updateProgress"); LinearProgressIndicator(progress={animated},modifier=Modifier.fillMaxWidth(),color=MaterialTheme.colorScheme.secondary);Text("$progress%") }
            if(!allowed){Text(scmTr("Разрешите установку из SCM Party. Android запросит подтверждение."));ScmOutline(enabled=!busy,onClick={runCatching{ScmUpdates.openPermission(ctx)}.onFailure{error="Откройте системные настройки установки APK"}}){Text(scmTr("Разрешить установку"))}}
            ScmButton(modifier=Modifier.fillMaxWidth(),enabled=!busy && loaded,onClick={scope.launch{busy=true;error="";try{file=ScmUpdates.download(ctx,r){progress=it};if(allowed)ScmUpdates.install(ctx,file!!,r)}catch(e:Exception){if(e is CancellationException)throw e;error=updateError(e)}finally{busy=false}}}){Text(if(file==null)"Скачать и установить" else "Установить обновление")}
        }
        if(error.isNotEmpty())ScmBanner(error,failure=true)
        Text(scmTr("Сохранение данных зависит от неизменной подписи и пакета. Установка подтверждается в Android."),style=MaterialTheme.typography.bodySmall)
    }},confirmButton={TextButton(enabled=!busy,onClick=close){Text(scmTr("Закрыть"))}})
}

@Composable internal fun ReleaseAdminDialog(ctx:Context,token:String,close:()->Unit){
    var rows by remember{mutableStateOf<List<JSONObject>>(emptyList())};var notes by remember{mutableStateOf("")}
    var status by remember{mutableStateOf("")};var busy by remember{mutableStateOf(false)};var progress by remember{mutableIntStateOf(0)}
    var confirm by remember{mutableStateOf<Pair<JSONObject,String>?>(null)}
    val scope=rememberCoroutineScope()
    suspend fun refresh(){val list=request("/updates/admin",token).getJSONArray("releases");rows=(0 until list.length()).map{list.getJSONObject(it)}}
    suspend fun task(block:suspend()->Unit){busy=true;status="";try{block()}catch(e:Exception){if(e is CancellationException)throw e;status=updateError(e)}finally{busy=false}}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri:Uri?->if(uri!=null)scope.launch{task{val r=ScmUpdates.upload(ctx,uri,token,notes);refresh();status="${r.optString("version")} загружена для тестирования"}}}
    LaunchedEffect(Unit){task{refresh()}}
    ScmDialog(wide=true,onDismissRequest={if(!busy)close()},title={Text(scmTr("Выпуски SCM Party"))},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
        Text(scmTr("Только суперадминистраторы видят тестовые версии. Публикация открывает стабильный выпуск всем пользователям."))
        OutlinedTextField(notes,{notes=it.take(2000)},label={Text(scmTr("Что нового"))},modifier=Modifier.fillMaxWidth())
        ScmButton(enabled=!busy,onClick={picker.launch(arrayOf("application/vnd.android.package-archive","application/octet-stream"))}){Text(scmTr("Загрузить подписанный APK"))}
        if(busy){LinearProgressIndicator(Modifier.fillMaxWidth());if(progress>0)Text("$progress%")}
        if(status.isNotEmpty())Text(status)
        for(r in rows){HorizontalDivider();Text("${r.optString("version")} (${r.optInt("code")})",style=MaterialTheme.typography.titleMedium);ScmPill(when(r.optString("state")){"draft"->"На тестировании";"published"->"Опубликована";else->"Отозвана"},r.optString("state")=="published");Text(r.optString("notes"))
            if(r.optString("state")=="draft"){
                ScmOutline(enabled=!busy && r.optLong("code")>ScmUpdates.installed(ctx),onClick={scope.launch{task{progress=0;val f=ScmUpdates.download(ctx,r,token){progress=it};if(!ScmUpdates.permission(ctx)){ScmUpdates.openPermission(ctx);status="Разрешите установку, затем повторите"}else ScmUpdates.install(ctx,f,r,token)}}}){Text(scmTr("Установить тестовую версию"))}
                ScmButton(enabled=!busy,onClick={confirm=r to "publish"}){Text(scmTr("Подтвердить и отправить всем"))}
            }
            if(r.optString("state")!="revoked")ScmOutline(enabled=!busy,onClick={confirm=r to "revoke"}){Text(scmTr("Отозвать выпуск"))}
        }
        ScmOutline(enabled=!busy,onClick={scope.launch{task{refresh()}}}){Text(scmTr("Обновить список"))}
    }},confirmButton={TextButton(enabled=!busy,onClick=close){Text(scmTr("Закрыть"))}})
    confirm?.let{(r,action)->ScmDialog(onDismissRequest={confirm=null},title={Text(if(action=="publish")"Опубликовать для всех?" else "Отозвать версию?")},text={Text(if(action=="publish")"Подтвердите, что проверили версию ${r.optString("version")} на устройстве. Пользователи получат предложение обновиться." else "Версия больше не будет предлагаться для установки. Уже установленные приложения не откатываются.")},confirmButton={ScmButton(onClick={confirm=null;scope.launch{task{request("/updates/action",token,true,JSONObject().put("code",r.getInt("code")).put("sha256",r.getString("sha256")).put("action",action));refresh();status=if(action=="publish")"Версия опубликована" else "Версия отозвана"}}}){Text(scmTr("Подтвердить"))}},dismissButton={TextButton(onClick={confirm=null}){Text(scmTr("Отмена"))}})}
}
