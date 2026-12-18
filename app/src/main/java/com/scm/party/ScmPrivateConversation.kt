package com.scm.party

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Local history viewer. Sending stays unavailable until authenticated transport is connected. */
@Composable internal fun ColumnScope.ScmPrivateConversation(context:Context,uid:Long,dialog:ScmPrivateDialog,onBack:()->Unit){
    val scope=rememberCoroutineScope()
    val history=remember(context,uid){ScmPrivateHistory(context,uid)}
    var messages by remember(uid,dialog.room){mutableStateOf<List<ScmPrivateMessage>>(emptyList())}
    var loading by remember(uid,dialog.room){mutableStateOf(true)}
    var more by remember(uid,dialog.room){mutableStateOf(false)}
    var error by remember(uid,dialog.room){mutableStateOf(false)}
    val drafts=remember(context,uid,dialog.room){ScmDirectDraft(context,uid,dialog.room)}
    var draftNames by remember(uid,dialog.room){mutableStateOf<List<String>>(emptyList())}
    var importing by remember(uid,dialog.room){mutableStateOf(false)}
    var importError by remember(uid,dialog.room){mutableStateOf(false)}
    LaunchedEffect(drafts){draftNames=withContext(Dispatchers.IO){drafts.names()}}
    var attachmentMenu by remember{mutableStateOf(false)}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->
        if(!importing&&uris.isNotEmpty())scope.launch{
            importing=true;importError=false
            try{withContext(Dispatchers.IO){uris.forEach{drafts.add(it)}}}
            catch(e:CancellationException){throw e}catch(_:Exception){importError=true}
            finally{importing=false}
            draftNames=withContext(Dispatchers.IO){drafts.names()}
        }
    }
    suspend fun load(older:Boolean){
        loading=true;error=false
        try{
            val cursor=if(older)messages.lastOrNull()?.id else null
            val page=withContext(Dispatchers.IO){history.page(dialog.room,cursor)}
            messages=if(older)(messages+page).distinctBy{it.id}else page
            more=page.size==50
        }catch(e:CancellationException){throw e}catch(_:Exception){error=true}finally{loading=false}
    }
    LaunchedEffect(uid,dialog.room){load(false)}
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        TextButton(onClick=onBack){Text("Назад")}
        Text("Личная переписка",style=MaterialTheme.typography.titleMedium)
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(8.dp),reverseLayout=true,verticalArrangement=Arrangement.spacedBy(4.dp)){
        items(messages,key={it.id.toString()}){message->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=if(message.sender==uid)Arrangement.End else Arrangement.Start){
                val glass=(LocalScmChatStyle.current?:LocalScmStyle.current)==ScmStyle.LIQUID_GLASS
                val shape=MaterialTheme.shapes.medium
                Surface(modifier=if(glass)Modifier.clip(shape).then(scmGlassSurface()).background(if(message.sender==uid)Color(0x334CA98A)else Color(0x223C657A)).border(.75.dp,Color.White.copy(alpha=.28f),shape)else Modifier,shape=shape,color=if(glass)Color.Transparent else if(message.sender==uid)MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant){
                    Text(message.text?:"Голосовое сообщение",Modifier.widthIn(max=300.dp).padding(10.dp))
                }
            }
        }
        if(more)item{TextButton(onClick={scope.launch{load(true)}},enabled=!loading){Text("Загрузить предыдущие")}}
    }
    if(loading)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(error)Text("Не удалось прочитать локальную историю",color=MaterialTheme.colorScheme.error)
    if(importing)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(importError)Text("Не удалось сохранить все вложения. Проверьте доступ к файлам и свободную память.",color=MaterialTheme.colorScheme.error)
    if(draftNames.isNotEmpty()){
        Text("Локальные вложения: "+draftNames.size,style=MaterialTheme.typography.labelLarge)
        Text(draftNames.take(3).joinToString("\n"),maxLines=3,style=MaterialTheme.typography.bodySmall)
        TextButton(enabled=!importing,onClick={scope.launch{withContext(Dispatchers.IO){drafts.clear()};draftNames=emptyList()}}){Text("Очистить вложения")}
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Box{
            TextButton(enabled=!importing,onClick={attachmentMenu=true}){Text("📎 Вложения")}
            DropdownMenu(expanded=attachmentMenu,onDismissRequest={attachmentMenu=false}){
                listOf("Фотографии" to "image/*","Видео" to "video/*","Аудио" to "audio/*","Документы и файлы" to "*/*").forEach{(label,mime)->
                    DropdownMenuItem(text={Text(label)},onClick={attachmentMenu=false;picker.launch(arrayOf(mime))})
                }
            }
        }
        Text("SCM Direct: доставка пока не подключена",Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
    }
}
