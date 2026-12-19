package com.scm.party

import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalDensity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Local history viewer. Sending stays unavailable until authenticated transport is connected. */
@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun ColumnScope.ScmPrivateConversation(context:Context,uid:Long,dialog:ScmPrivateDialog,onBack:()->Unit){
    val scope=rememberCoroutineScope()
    val history=remember(context,uid){ScmPrivateHistory(context,uid)}
    val voicePlayer=remember(context,uid,dialog.room){GoldVoicePlayer(context)}
    var activeVoice by remember(uid,dialog.room){mutableStateOf<java.util.UUID?>(null)}
    DisposableEffect(voicePlayer){onDispose{voicePlayer.close()}}
    var messages by remember(uid,dialog.room){mutableStateOf<List<ScmPrivateMessage>>(emptyList())}
    var input by remember(uid,dialog.room){mutableStateOf("")}
    var actionMessage by remember(uid,dialog.room){mutableStateOf<ScmPrivateMessage?>(null)}
    var reply by remember(uid,dialog.room){mutableStateOf<ScmPrivateMessage?>(null)}
    var editing by remember(uid,dialog.room){mutableStateOf<ScmPrivateMessage?>(null)}
    val clipboard=LocalClipboardManager.current
    val swipeThreshold=with(LocalDensity.current){64.dp.toPx()}
    var savingText by remember(uid,dialog.room){mutableStateOf(false)}
    var textError by remember(uid,dialog.room){mutableStateOf(false)}
    var searchOpen by remember(uid,dialog.room){mutableStateOf(false)}
    var query by remember(uid,dialog.room){mutableStateOf("")}
    var resultIndex by remember(uid,dialog.room,query){mutableIntStateOf(0)}
    val chatListState=androidx.compose.foundation.lazy.rememberLazyListState()
    var clearBoth by remember(uid,dialog.room){mutableStateOf(false)}
    var confirmClear by remember(uid,dialog.room){mutableStateOf(false)}
    var menu by remember(uid,dialog.room){mutableStateOf(false)}
    var clearing by remember(uid,dialog.room){mutableStateOf(false)}
    var loading by remember(uid,dialog.room){mutableStateOf(true)}
    var more by remember(uid,dialog.room){mutableStateOf(false)}
    var error by remember(uid,dialog.room){mutableStateOf(false)}
    val drafts=remember(context,uid,dialog.room){ScmDirectDraft(context,uid,dialog.room)}
    var draftEntries by remember(uid,dialog.room){mutableStateOf<List<ScmDirectDraft.Entry>>(emptyList())}
    var importJob by remember(uid,dialog.room){mutableStateOf<Job?>(null)}
    var progressBytes by remember(uid,dialog.room){mutableStateOf(0L)}
    var importing by remember(uid,dialog.room){mutableStateOf(false)}
    var importError by remember(uid,dialog.room){mutableStateOf(false)}
    suspend fun refreshDrafts(){try{draftEntries=withContext(Dispatchers.IO){drafts.entries()}}catch(e:CancellationException){throw e}catch(_:Exception){importError=true}}
    LaunchedEffect(drafts){refreshDrafts()}
    var attachmentMenu by remember{mutableStateOf(false)}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->
        if(!importing&&uris.isNotEmpty())importJob=scope.launch{
            importing=true;importError=false;progressBytes=0L
            try{withContext(Dispatchers.IO){uris.forEach{uri->drafts.add(uri){bytes->progressBytes=bytes}}}}
            catch(e:CancellationException){throw e}catch(_:Exception){importError=true}
            finally{importing=false;scope.launch{refreshDrafts()}}
        }
    }
    var capturePath by androidx.compose.runtime.saveable.rememberSaveable(uid,dialog.room){mutableStateOf<String?>(null)}
    val camera=rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()){ok->
        val file=capturePath?.let{java.io.File(it)}
        capturePath=null
        if(file!=null){
            if(ok&&file.length()>0&&!importing){
                importJob=scope.launch{
                    importing=true;importError=false;progressBytes=0L
                    try{withContext(Dispatchers.IO){
                        val uri=androidx.core.content.FileProvider.getUriForFile(context,context.packageName+".files",file)
                        drafts.add(uri){bytes->progressBytes=bytes}
                    };refreshDrafts()}catch(e:CancellationException){throw e}catch(_:Exception){importError=true}
                    finally{file.delete();importing=false}
                }
            }else file.delete()
        }
    }
    fun launchCamera(){
        try{
            val dir=java.io.File(context.cacheDir,"direct_captures").apply{mkdirs()}
            val file=java.io.File.createTempFile("photo_",".jpg",dir)
            capturePath=file.absolutePath
            camera.launch(androidx.core.content.FileProvider.getUriForFile(context,context.packageName+".files",file))
        }catch(_:Exception){capturePath?.let{java.io.File(it).delete()};capturePath=null;importError=true}
    }
    val cameraPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->if(granted)launchCamera()else importError=true}
    suspend fun load(older:Boolean){
        loading=true;error=false
        try{
            val cursor=if(older)messages.lastOrNull()?.id else null
            val term=query.trim()
            val page=withContext(Dispatchers.IO){if(term.isBlank())history.page(dialog.room,cursor)else history.search(dialog.room,term,cursor)}
            messages=if(older)(messages+page).distinctBy{it.id}else page
            more=page.size==50
        }catch(e:CancellationException){throw e}catch(_:Exception){error=true}finally{loading=false}
    }
    fun updateLocal(message:ScmPrivateMessage){
        if(savingText||clearing||importing)return
        savingText=true
        scope.launch{
            try{withContext(Dispatchers.IO){history.save(message)};load(false)}
            catch(e:CancellationException){throw e}catch(_:Exception){textError=true}finally{savingText=false}
        }
    }
    LaunchedEffect(uid,dialog.room,query){if(query.isNotBlank())kotlinx.coroutines.delay(300);load(false)}
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        FilledTonalIconButton(onClick=onBack,shape=CircleShape){Text("‹",style=MaterialTheme.typography.headlineMedium)}
        Surface(Modifier.weight(1f).padding(horizontal=4.dp),shape=RoundedCornerShape(28.dp),color=MaterialTheme.colorScheme.surface.copy(alpha=.92f)){
            Row(Modifier.padding(6.dp),verticalAlignment=Alignment.CenterVertically){
                Surface(Modifier.size(40.dp),shape=CircleShape,color=MaterialTheme.colorScheme.primaryContainer){Box(contentAlignment=Alignment.Center){Text(dialog.nickname.firstOrNull()?.uppercaseChar()?.toString()?:"SCM")}}
                Column(Modifier.weight(1f).padding(start=8.dp)){
                    Text(dialog.nickname.ifBlank{"Личная переписка"},maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleMedium)
                    Text("Личная переписка",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Box{TextButton(onClick={menu=true}){Text("⋮")};DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
            DropdownMenuItem(text={Text("Поиск сообщений")},onClick={menu=false;searchOpen=true})
            DropdownMenuItem(text={Text("Очистить мою историю")},enabled=!loading&&!savingText&&!importing&&!clearing,onClick={menu=false;clearBoth=false;confirmClear=true})
        }}
    }
    if(searchOpen)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){OutlinedTextField(value=query,onValueChange={query=it.take(200)},modifier=Modifier.weight(1f),singleLine=true,placeholder={Text("Поиск сообщений")});TextButton(onClick={query="";searchOpen=false}){Text("Закрыть")}}
    if(confirmClear)AlertDialog(onDismissRequest={confirmClear=false},title={Text("Очистить историю?")},text={Column{Text("Сообщения и локальные записи этой переписки будут удалены только на этом устройстве. Подготовленные вложения сохранятся.");Row(verticalAlignment=Alignment.CenterVertically){Checkbox(checked=clearBoth,onCheckedChange={clearBoth=it});Text("Также очистить у собеседника")};if(clearBoth)Text("Защищённая доставка команд ещё не подключена.",color=MaterialTheme.colorScheme.error)}},confirmButton={TextButton(enabled=!clearBoth,onClick={confirmClear=false;scope.launch{clearing=true;try{voicePlayer.close();activeVoice=null;withContext(Dispatchers.IO){check(history.clearRoom(dialog.room))};load(false)}catch(e:CancellationException){throw e}catch(_:Exception){error=true}finally{clearing=false}}}){Text("Очистить")}},dismissButton={TextButton(onClick={confirmClear=false}){Text("Отмена")}})
    val dateFormat=remember{java.text.SimpleDateFormat("yyyyMMdd",java.util.Locale.getDefault())}
    val dateLabel=remember{java.text.SimpleDateFormat("d MMMM yyyy",java.util.Locale.getDefault())}
    Box(Modifier.weight(1f).fillMaxWidth()){
    LazyColumn(Modifier.fillMaxSize().padding(8.dp),state=chatListState,reverseLayout=true,verticalArrangement=Arrangement.spacedBy(4.dp)){
        itemsIndexed(messages,key={_,message->message.id.toString()}){index,message->
            Column{
            val day=java.util.Date(message.createdMillis)
            if(index==messages.lastIndex||dateFormat.format(day)!=dateFormat.format(java.util.Date(messages[index+1].createdMillis))){
                Box(Modifier.fillMaxWidth().padding(vertical=6.dp),contentAlignment=Alignment.Center){
                    Surface(shape=CircleShape,color=MaterialTheme.colorScheme.surfaceVariant.copy(alpha=.88f)){Text(dateLabel.format(day),Modifier.padding(horizontal=12.dp,vertical=4.dp),style=MaterialTheme.typography.labelSmall)}
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=if(message.sender==uid)Arrangement.End else Arrangement.Start){
                val glass=(LocalScmChatStyle.current?:LocalScmStyle.current)==ScmStyle.LIQUID_GLASS
                val shape=RoundedCornerShape(topStart=18.dp,topEnd=18.dp,bottomStart=if(message.sender==uid)18.dp else 4.dp,bottomEnd=if(message.sender==uid)4.dp else 18.dp)
                Surface(modifier=if(glass)Modifier.clip(shape).then(scmGlassSurface()).background(if(message.sender==uid)Color(0x334CA98A)else Color(0x223C657A)).border(.75.dp,Color.White.copy(alpha=.28f),shape)else Modifier,shape=shape,color=if(glass)Color.Transparent else if(message.sender==uid)MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant){
                    Column(Modifier.widthIn(max=300.dp).combinedClickable(onClick={},onLongClick={if(!savingText&&!clearing&&!importing)actionMessage=message}).pointerInput(message.id,savingText,clearing,importing,swipeThreshold){
                        var distance=0f
                        detectHorizontalDragGestures(onDragStart={distance=0f},onDragEnd={if(distance>swipeThreshold&&!savingText&&!clearing&&!importing){reply=message;editing=null};distance=0f},onDragCancel={distance=0f}){change,amount->distance+=amount;change.consume()}
                    }.padding(horizontal=10.dp,vertical=5.dp)){
                        message.replyTo?.let{target->
                            val quoted=messages.firstOrNull{it.id==target}
                            Surface(shape=RoundedCornerShape(6.dp),color=MaterialTheme.colorScheme.secondaryContainer){
                                Text(quoted?.text?.take(100)?:if(quoted?.voice!=null)"Голосовое сообщение" else "Ответ на сообщение",Modifier.padding(6.dp),style=MaterialTheme.typography.labelMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                            }
                        }
                        if(message.voice!=null)ScmPrivateVoiceBubble(history,dialog.room,message.voice,voicePlayer,activeVoice,{activeVoice=it},onFinished={finished->
                            val index=messages.indexOfFirst{it.voice==finished}
                            val next=if(index>0)messages[index-1].voice else null
                            if(next!=null&&query.isBlank()&&!clearing){
                                scope.launch{chatListState.scrollToItem(index-1);activeVoice=next}
                            }
                        })
                        else Text(scmPrivateHighlight(message.text.orEmpty(),query,MaterialTheme.colorScheme.tertiaryContainer,MaterialTheme.colorScheme.onTertiaryContainer),style=MaterialTheme.typography.bodyLarge)
                        message.reaction?.let{Text(it,style=MaterialTheme.typography.bodyMedium)}
                        Row(Modifier.align(Alignment.End),verticalAlignment=Alignment.CenterVertically){
                            if(message.edited)Text("изм. ",style=MaterialTheme.typography.labelSmall)
                            Text(java.text.SimpleDateFormat("HH:mm",java.util.Locale.getDefault()).format(java.util.Date(message.createdMillis)),style=MaterialTheme.typography.labelSmall)
                            if(message.sender==uid)Text("  ◷",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        }
        if(more)item{TextButton(onClick={scope.launch{load(true)}},enabled=!loading){Text("Загрузить предыдущие")}}
    }
    if(chatListState.firstVisibleItemIndex>1&&query.isBlank())FilledTonalIconButton(onClick={scope.launch{chatListState.animateScrollToItem(0)}},modifier=Modifier.align(Alignment.BottomEnd).padding(10.dp),shape=CircleShape){Text("↓",style=MaterialTheme.typography.titleLarge)}
    }
    if(searchOpen&&query.isNotBlank())Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        val current=resultIndex.coerceIn(0,(messages.size-1).coerceAtLeast(0))
        Text(if(messages.isEmpty())"Нет совпадений" else "${current+1} / ${messages.size}"+if(more)"+" else "",Modifier.weight(1f).padding(start=12.dp),style=MaterialTheme.typography.labelMedium)
        TextButton(enabled=!loading&&current>0,onClick={resultIndex=current-1;scope.launch{chatListState.animateScrollToItem(resultIndex)}}){Text("↓")}
        TextButton(enabled=!loading&&current<messages.lastIndex,onClick={resultIndex=current+1;scope.launch{chatListState.animateScrollToItem(resultIndex)}}){Text("↑")}
    }
    if(loading)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(error)Text("Не удалось прочитать локальную историю",color=MaterialTheme.colorScheme.error)
    if(importing){
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Row(verticalAlignment=Alignment.CenterVertically){
            Text("Подготовлено: "+android.text.format.Formatter.formatFileSize(context,progressBytes),Modifier.weight(1f))
            TextButton(onClick={importJob?.cancel()}){Text("Отмена")}
        }
    }
    if(importError)Text("Не удалось обработать все вложения. Проверьте доступ и свободную память.",color=MaterialTheme.colorScheme.error)
    if(draftEntries.isNotEmpty()){
        Text("Вложения: "+draftEntries.size+" · "+android.text.format.Formatter.formatFileSize(context,draftEntries.sumOf{it.size}),style=MaterialTheme.typography.labelLarge)
        LazyColumn(Modifier.fillMaxWidth().heightIn(max=144.dp)){
            items(draftEntries){entry->
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Text(entry.name,maxLines=1)
                        Text(android.text.format.Formatter.formatFileSize(context,entry.size),style=MaterialTheme.typography.labelSmall)
                    }
                    if(entry.id!=null)TextButton(enabled=!importing,onClick={scope.launch{
                        importing=true
                        try{withContext(Dispatchers.IO){drafts.delete(entry.id)};refreshDrafts()}catch(e:CancellationException){throw e}catch(_:Exception){importError=true}finally{importing=false}
                    }}){Text("Удалить")}
                }
            }
        }
        TextButton(enabled=!importing,onClick={scope.launch{
            importing=true
            try{withContext(Dispatchers.IO){drafts.clear()};refreshDrafts()}catch(e:CancellationException){throw e}catch(_:Exception){importError=true}finally{importing=false}
        }}){Text("Очистить вложения")}
    }
    actionMessage?.let{m->
        AlertDialog(onDismissRequest={actionMessage=null},title={Text("Действия с сообщением")},text={Column{
            Row(horizontalArrangement=Arrangement.SpaceEvenly,modifier=Modifier.fillMaxWidth()){
                listOf("👍","❤️","🔥","😂","👏").forEach{emoji->TextButton(contentPadding=PaddingValues(0.dp),onClick={actionMessage=null;updateLocal(m.copy(reaction=if(m.reaction==emoji)null else emoji))}){Text(emoji)}}
            }
            TextButton(onClick={reply=m;editing=null;actionMessage=null}){Text("Ответить")}
            m.text?.let{value->
                TextButton(onClick={clipboard.setText(AnnotatedString(value));actionMessage=null}){Text("Копировать")}
                if(m.sender==uid&&System.currentTimeMillis()-m.createdMillis in 0L..300000L)TextButton(onClick={editing=m;reply=null;input=value;actionMessage=null}){Text("Редактировать")}
            }
        }},confirmButton={TextButton(onClick={actionMessage=null}){Text("Закрыть")}})
    }
    (editing?:reply)?.let{m->
        Surface(shape=RoundedCornerShape(12.dp),color=MaterialTheme.colorScheme.surfaceVariant){
            Row(Modifier.fillMaxWidth().padding(8.dp),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){Text(if(editing!=null)"Редактирование" else "Ответ",style=MaterialTheme.typography.labelMedium);Text(m.text?:"Голосовое сообщение",maxLines=1,overflow=TextOverflow.Ellipsis)}
                TextButton(onClick={if(editing!=null)input="";editing=null;reply=null}){Text("×")}
            }
        }
    }
    ScmPrivateVoice(context,enabled=!importing&&!clearing&&!savingText,onSave={recording->
        importing=true
        try{
            withContext(Dispatchers.IO){history.saveRecording(dialog.room,uid,recording)}
            load(false)
            try{withContext(Dispatchers.IO){ScmPrivateDirectory(context,uid).upsert(dialog.copy(updatedMillis=System.currentTimeMillis()))}}
            catch(e:CancellationException){throw e}catch(_:Exception){textError=true}
        }finally{importing=false}
    },showSend=input.isNotBlank(),sendEnabled=input.isNotBlank()&&!savingText&&!loading&&!clearing&&!importing,onSend={scope.launch{
            savingText=true;textError=false
            val value=input.trim()
            try{
                val edit=editing
                if(edit!=null)require(edit.sender==uid&&System.currentTimeMillis()-edit.createdMillis in 0L..300000L)
                withContext(Dispatchers.IO){history.save(if(edit!=null)edit.copy(text=value,edited=true) else ScmPrivateMessage(java.util.UUID.randomUUID(),dialog.room,uid,System.currentTimeMillis(),value,null,replyTo=reply?.id))}
                input="";editing=null;reply=null;load(false)
                withContext(Dispatchers.IO){ScmPrivateDirectory(context,uid).upsert(dialog.copy(updatedMillis=System.currentTimeMillis()))}
            }catch(e:CancellationException){throw e}catch(_:Exception){textError=true}finally{savingText=false}
        }}){
        Box{
            IconButton(enabled=!importing,onClick={attachmentMenu=true},modifier=Modifier.size(40.dp)){Text("📎")}
            DropdownMenu(expanded=attachmentMenu,onDismissRequest={attachmentMenu=false}){
                DropdownMenuItem(text={Text("Камера")},onClick={attachmentMenu=false;if(context.checkSelfPermission(android.Manifest.permission.CAMERA)==android.content.pm.PackageManager.PERMISSION_GRANTED)launchCamera()else cameraPermission.launch(android.Manifest.permission.CAMERA)})
                listOf("Фотографии" to "image/*","Видео" to "video/*","Аудио" to "audio/*","Документы и файлы" to "*/*").forEach{(label,mime)->
                    DropdownMenuItem(text={Text(label)},onClick={attachmentMenu=false;picker.launch(arrayOf(mime))})
                }
            }
        }
        OutlinedTextField(value=input,onValueChange={input=it.take(16000)},modifier=Modifier.weight(1f),placeholder={Text("Сообщение")},maxLines=4,enabled=!savingText,shape=androidx.compose.foundation.shape.RoundedCornerShape(24.dp))
    }
    if(textError)Text("Не удалось обновить локальную переписку",color=MaterialTheme.colorScheme.error)
    Text("◷ Ожидает доставки · SCM Direct пока не подключён",style=MaterialTheme.typography.labelSmall)
}

private fun scmPrivateHighlight(text:String,query:String,background:Color,foreground:Color)=buildAnnotatedString{
    val term=query.trim()
    if(term.isEmpty()){append(text);return@buildAnnotatedString}
    var start=0
    while(start<text.length){
        val match=text.indexOf(term,start,ignoreCase=true)
        if(match<0){append(text.substring(start));break}
        append(text.substring(start,match))
        withStyle(SpanStyle(background=background,color=foreground)){append(text.substring(match,match+term.length))}
        start=match+term.length
    }
}
