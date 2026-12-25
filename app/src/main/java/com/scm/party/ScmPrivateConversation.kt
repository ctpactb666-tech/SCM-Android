package com.scm.party

import androidx.compose.animation.core.animateFloat

import android.content.Context
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Local history viewer. Sending stays unavailable until authenticated transport is connected. */
@OptIn(ExperimentalFoundationApi::class,ExperimentalMaterial3Api::class)
@Composable internal fun ColumnScope.ScmPrivateConversation(context:Context,uid:Long,dialog:ScmPrivateDialog,token:String="",foreground:Boolean=true,onBack:()->Unit){
    val scope=rememberCoroutineScope()
    val history=remember(context,uid){ScmPrivateHistory(context,uid)}
    val live=remember(token,uid,dialog.room,foreground){ScmDirectDelivery.room(context,uid,token,dialog)}
    val session=live.session
    DisposableEffect(live,foreground){
        if(foreground){
            live.focus(true)
            ScmDirectDelivery.seen(context,uid,dialog.room)
        }
        onDispose{live.focus(false)}
    }
    var remote by remember(session){mutableStateOf<DirectPeer?>(null)}
    var showProfile by remember(session){mutableStateOf(false)}
    var person by remember(session){mutableStateOf(dialog.person())}
    var directPanel by remember(session){mutableStateOf(false)}
    var remoteKeys by remember(session){mutableStateOf<List<DirectPeer>>(emptyList())}
    var directStatus by remember(session){mutableStateOf("не в сети")}
    var states by remember(session){mutableStateOf<Map<String,String>>(emptyMap())}
    var refreshKeys by remember(session){mutableIntStateOf(0)}
    var blocked by remember(session){mutableStateOf(false)}
    val linked by live.connected.collectAsState()
    val progress=remember(session){mutableStateMapOf<java.util.UUID,Long>()}
    val cancellingTransfers=remember(session){mutableStateMapOf<java.util.UUID,Boolean>()}
    var directReady by remember(session){mutableStateOf(false)}
    val voicePlayer=remember(context,uid,dialog.room){GoldVoicePlayer(context)}
    var activeVoice by remember(uid,dialog.room){mutableStateOf<java.util.UUID?>(null)}
    DisposableEffect(voicePlayer){onDispose{voicePlayer.close()}}
    var messages by remember(uid,dialog.room){mutableStateOf<List<ScmPrivateMessage>>(emptyList())}
    var input by remember(uid,dialog.room){mutableStateOf("")}
    var actionMessage by remember(uid,dialog.room){mutableStateOf<ScmPrivateMessage?>(null)}
    var reply by remember(uid,dialog.room){mutableStateOf<ScmPrivateMessage?>(null)}
    var editing by remember(uid,dialog.room){mutableStateOf<ScmPrivateMessage?>(null)}
    var beforeEdit by remember(uid,dialog.room){mutableStateOf("")}
    fun cancelEdit(){if(editing!=null)input=beforeEdit;editing=null}
    var selected by remember(uid,dialog.room){mutableStateOf(emptySet<java.util.UUID>())}
    var deleteBoth by remember(uid,dialog.room){mutableStateOf(false)}
    var deletePrompt by remember(uid,dialog.room){mutableStateOf(false)}
    var destinations by remember(uid,dialog.room){mutableStateOf<List<ScmPrivateDialog>?>(null)}
    var notice by remember(uid,dialog.room){mutableStateOf("")}
    var emojiOpen by remember(uid,dialog.room){mutableStateOf(false)}
    fun toggle(m:ScmPrivateMessage){selected=if(m.id in selected)selected-m.id else selected+m.id}
    val clipboard=LocalClipboardManager.current
    val swipeThreshold=with(LocalDensity.current){64.dp.toPx()}
    var savingText by remember(uid,dialog.room){mutableStateOf(false)}
    var textError by remember(uid,dialog.room){mutableStateOf(false)}
    var searchOpen by remember(uid,dialog.room){mutableStateOf(false)}
    var query by remember(uid,dialog.room){mutableStateOf("")}
    var resultIndex by remember(uid,dialog.room,query){mutableIntStateOf(0)}
    val chatListState=androidx.compose.foundation.lazy.rememberLazyListState()
    val jump=rememberJumpScroll(dialog.room)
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
    var tooLarge by remember(uid,dialog.room){mutableStateOf(false)}
    suspend fun refreshDrafts(){try{draftEntries=withContext(Dispatchers.IO){drafts.entries()}}catch(e:CancellationException){throw e}catch(_:ScmFileTooLarge){tooLarge=true}catch(_:Exception){importError=true}}
    LaunchedEffect(drafts){refreshDrafts()}
    var attachmentMenu by remember{mutableStateOf(false)}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->
        if(!importing&&uris.isNotEmpty())importJob=scope.launch{
            importing=true;importError=false;tooLarge=false;progressBytes=0L
            try{withContext(Dispatchers.IO){uris.forEach{uri->drafts.add(uri){bytes->scope.launch(Dispatchers.Main.immediate){progressBytes=bytes}}}}}
            catch(e:CancellationException){throw e}catch(_:ScmFileTooLarge){tooLarge=true}catch(_:Exception){importError=true}
            finally{try{refreshDrafts()}finally{importing=false}}
        }
    }
    var capturePath by androidx.compose.runtime.saveable.rememberSaveable(uid,dialog.room){mutableStateOf<String?>(null)}
    var videoCapture by androidx.compose.runtime.saveable.rememberSaveable(uid,dialog.room){mutableStateOf(false)}
    fun finishCapture(ok:Boolean){
        val file=capturePath?.let{java.io.File(it)}
        capturePath=null
        if(file!=null){
            if(ok&&file.length()>0&&!importing){
                importJob=scope.launch{
                    importing=true;importError=false;tooLarge=false;progressBytes=0L
                    try{withContext(Dispatchers.IO){
                        val uri=androidx.core.content.FileProvider.getUriForFile(context,context.packageName+".files",file)
                        drafts.add(uri){bytes->scope.launch(Dispatchers.Main.immediate){progressBytes=bytes}}
                    }}catch(e:CancellationException){throw e}catch(_:ScmFileTooLarge){tooLarge=true}catch(_:Exception){importError=true}
                    finally{try{refreshDrafts()}finally{file.delete();importing=false}}
                }
            }else file.delete()
        }
    }
    val camera=rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()){finishCapture(it)}
    val movieCamera=rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()){finishCapture(it)}
    fun launchCamera(){
        try{
            val dir=java.io.File(context.cacheDir,"direct_captures").apply{mkdirs()}
            val file=if(videoCapture)java.io.File.createTempFile("video_",".mp4",dir)else java.io.File.createTempFile("photo_",".jpg",dir)
            capturePath=file.absolutePath
            val output=androidx.core.content.FileProvider.getUriForFile(context,context.packageName+".files",file)
            if(videoCapture)movieCamera.launch(output)else camera.launch(output)
        }catch(_:Exception){capturePath?.let{java.io.File(it).delete()};capturePath=null;importError=true}
    }
    val cameraPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->if(granted)launchCamera()else importError=true}
    var generation by remember(uid,dialog.room){mutableLongStateOf(0L)}
    suspend fun load(older:Boolean){
        if(older&&loading)return
        val request=++generation
        loading=true;error=false
        try{
            val cursor=if(older)messages.lastOrNull()?.id else null
            val term=query.trim()
            val page=withContext(Dispatchers.IO){if(term.isBlank())history.page(dialog.room,cursor)else history.search(dialog.room,term,cursor)}
            withContext(Dispatchers.Main.immediate){
                if(request==generation&&term==query.trim()){
                    messages=if(older)(messages+page).distinctBy{it.id}else page
                    more=page.size==50
                    error=false
                }
            }
        }catch(e:CancellationException){throw e}catch(_:Exception){if(request==generation)error=true}finally{if(request==generation)loading=false}
    }
    val receiptVersion by session.receiptVersion.collectAsState()
    LaunchedEffect(session,messages,receiptVersion){
        val snapshot=messages
        try{states=withContext(Dispatchers.IO){session.savedReceipts(snapshot)}}
        catch(e:CancellationException){throw e}catch(_:Exception){error=true}
    }
    suspend fun queueNew(message:ScmPrivateMessage){
        withContext(Dispatchers.IO){session.queue(message)}
        live.typed("")
        live.outgoing()
        states=states+(message.id.toString().replace("-","") to "pending")
    }
    val peerActivity by live.peerStatus.collectAsState()
    val connectionLabel by live.status.collectAsState()
    var activeOnScm by remember(session){mutableStateOf<Boolean?>(null)}
    LaunchedEffect(session,foreground,linked,blocked){
        activeOnScm=null
        if(!foreground||blocked||token.isBlank())return@LaunchedEffect
        while(true){
            activeOnScm=try{
                goldAction(token,"chat","user_profile",json("room" to "scm","uid" to dialog.peer,"compact" to true)).also{p->
                    check(p.optLong("uid")==dialog.peer)
                    person=p
                }.optBoolean("online")
            }catch(e:CancellationException){throw e}catch(_:Exception){null}
            if(linked)break
            kotlinx.coroutines.delay(20000)
        }
    }
    val revision by live.revision.collectAsState()
    LaunchedEffect(session,foreground,refreshKeys,directPanel,linked,if(directReady)0L else revision){
        if(!foreground||token.isBlank())return@LaunchedEffect
        try{
            remote=withContext(Dispatchers.IO){session.pin()}
            directReady=remote!=null
            blocked=withContext(Dispatchers.IO){session.isBlocked()}
            if(directPanel){
                withContext(Dispatchers.IO){session.prepare()}
                remoteKeys=if(blocked)emptyList()else withContext(Dispatchers.IO){session.keys()}
            }
        }catch(e:CancellationException){throw e}catch(_:Exception){directStatus="Нет связи"}
    }
    val transferState by live.transfers.collectAsState()
    var observedTransfers by remember(session){mutableStateOf(emptySet<java.util.UUID>())}
    LaunchedEffect(transferState,linked){
        if(!linked){
            progress.clear()
            observedTransfers=emptySet()
        }else{
            (observedTransfers-transferState.keys).forEach{progress.remove(it)}
            progress.putAll(transferState)
            observedTransfers=transferState.keys.toSet()
        }
    }
    // A single owner for initial history, incoming revisions and search.
    // Avoid competing first-page loads and remeasure only after the list is committed.
    var lastQuery by remember(uid,dialog.room){mutableStateOf<String?>(null)}
    LaunchedEffect(live,revision,foreground,query){
        if(!foreground)return@LaunchedEffect
        val changed=lastQuery!=query
        if(changed){
            selected=emptySet()
            if(query.isNotBlank())kotlinx.coroutines.delay(300)
        }
        val bottom=!chatListState.canScrollBackward&&!chatListState.isScrollInProgress
        load(false)
        lastQuery=query
        if(!error&&(changed||bottom&&!chatListState.isScrollInProgress)&&messages.isNotEmpty()){
            chatListState.requestScrollToItem(0)
        }
    }
    LaunchedEffect(live,directReady,remote,linked,foreground){
        if(foreground&&directReady&&!linked){
            live.nextPoll=0
            directStatus="Ожидаем прямого соединения…"
        }
    }
    var recordingVoice by remember(live){mutableStateOf(false)}
    val autoplayKey by remember(chatListState,dialog.room){derivedStateOf{
        val layout=chatListState.layoutInfo
        layout.visibleItemsInfo.mapNotNull{item->
            val msg=messages.getOrNull(item.index)?:return@mapNotNull null
            if(msg.id.toString()!=item.key||!msg.downloaded||msg.attachment?.mime?.startsWith("video/")!=true)return@mapNotNull null
            val visible=minOf(item.offset+item.size,layout.viewportEndOffset)-maxOf(item.offset,layout.viewportStartOffset)
            if(visible*2<minOf(item.size,layout.viewportEndOffset-layout.viewportStartOffset))null else msg.id to visible
        }.maxByOrNull{it.second}?.first
    }}
    val chatWindow=androidx.compose.ui.platform.LocalWindowInfo.current
    LaunchedEffect(session,foreground,remote,directReady,linked,blocked){
        val verified=remote?:return@LaunchedEffect
        if(!directReady||!foreground||token.isBlank()||blocked)return@LaunchedEffect
        while(true){
            try{
                if(!clearing&&!savingText&&!importing){
                    run{
                        val snapshot=messages.filter{it.sender!=uid||states[it.id.toString().replace("-","")]!="read"}
                        val visible=if(!chatWindow.isWindowFocused||!live.visible||loading||error||selected.isNotEmpty()||menu||attachmentMenu||destinations!=null||searchOpen||directPanel||showProfile||actionMessage!=null||confirmClear||deletePrompt)emptySet()
                            else chatListState.layoutInfo.visibleItemsInfo.map{it.key.toString()}.toSet()
                        withContext(Dispatchers.IO){session.receipts(verified,snapshot,visible)}
                    }
                }
                kotlinx.coroutines.delay(if(linked)1250L else 2500L)
            }catch(_:kotlinx.coroutines.TimeoutCancellationException){kotlinx.coroutines.delay(1500)}catch(e:CancellationException){throw e}catch(_:Exception){
                directStatus="Доставка приостановлена · повтор через 10 с"
                kotlinx.coroutines.delay(10000)
            }
        }
    }
    if(showProfile)ScmPublicPerson(token,person,viewer=uid,close={showProfile=false},write={showProfile=false},
        options={showProfile=false;directPanel=true;refreshKeys++})
    if(directPanel)ModalBottomSheet(onDismissRequest={directPanel=false}){
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)){
            Text("Настройки переписки",style=MaterialTheme.typography.titleLarge)
            if(linked)Text(connectionLabel)
            if(!linked&&!blocked){Text(connectionLabel);TextButton(onClick={live.retry();refreshKeys++}){Text("Подключиться повторно")}}
            if(directStatus.startsWith("Не удалось"))Text(directStatus)
            if(remoteKeys.isNotEmpty()&&remote!=null&&remoteKeys.none{it==remote}){
                Text("У собеседника изменилось устройство. Проверьте новое устройство перед подключением.")
                remoteKeys.forEach{candidate->
                    Text(directCode(candidate.bundle))
                    TextButton(onClick={scope.launch{
                        withContext(Dispatchers.IO){live.job?.cancel();live.job?.join();session.trust(candidate)}
                        remote=candidate;live.nextPoll=0;directPanel=false
                    }}){Text("Подключить устройство")}
                }
            }
            Row{
                TextButton(onClick={refreshKeys++}){Text("Обновить")}
                TextButton(onClick={scope.launch{
                    try{
                        withContext(Dispatchers.IO){live.job?.cancel();live.job?.join();session.block(!blocked)}
                        remote=null;remoteKeys=emptyList();blocked=!blocked;refreshKeys++
                    }catch(e:CancellationException){throw e}catch(_:Exception){directStatus="Не удалось изменить блокировку"}
                }}){Text(if(blocked)"Разблокировать" else "Заблокировать")}
            }
            TextButton(onClick={directPanel=false}){Text("Закрыть")}
        }
    }
    fun updateReaction(message:ScmPrivateMessage){
        val verified=remote
        if(verified==null||!directReady||blocked||!foreground){notice="Реакции пока недоступны";return}
        if(savingText||clearing||importing)return
        savingText=true
        scope.launch{
            try{withContext(Dispatchers.IO){session.react(verified,message.id,message.reaction)};load(false)}
            catch(_:IllegalArgumentException){notice="Реакции доступны для сообщений версии 303"}
            catch(e:CancellationException){throw e}catch(_:Exception){textError=true}finally{savingText=false}
        }
    }

    androidx.activity.compose.BackHandler(enabled=selected.isNotEmpty()||searchOpen||editing!=null||reply!=null){
        when{selected.isNotEmpty()->selected=emptySet();searchOpen->{query="";searchOpen=false};editing!=null->cancelEdit();else->reply=null}
    }
    val dissolveMotion=LocalScmMotion.current&&foreground&&androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState().value==androidx.lifecycle.Lifecycle.State.RESUMED
    var dissolvedIds by remember(uid,dialog.room){mutableStateOf<Set<java.util.UUID>>(emptySet())}
    if(deletePrompt)AlertDialog(onDismissRequest={deletePrompt=false},
        title={Text("Удалить выбранные сообщения?")},
        text={Column{
            Text("Выбрано сообщений — ${selected.size}. Вложения и записи тоже будут удалены.")
            if(directReady&&remote!=null&&selected.all{id->messages.any{it.id==id&&it.sender==uid}}){
                Row(verticalAlignment=Alignment.CenterVertically){
                    Checkbox(checked=deleteBoth,onCheckedChange={deleteBoth=it})
                    Text("Удалить также у собеседника")
                }
                if(deleteBoth)Text("Запрос будет передан при прямом соединении. Нужна версия 303 или новее.",style=MaterialTheme.typography.bodySmall)
            }
        }},
        confirmButton={TextButton(enabled=!savingText&&!clearing&&!importing&&selected.isNotEmpty(),onClick={
            if(savingText||clearing||importing||selected.isEmpty())return@TextButton
            deletePrompt=false
            val ids=selected
            savingText=true
            scope.launch{
                try{
                    scmStopPrivateVoice(voicePlayer);activeVoice=null
                    val other=if(deleteBoth)checkNotNull(remote) else null
                    withContext(Dispatchers.IO){session.remove(ids,other)}
                    if(other!=null)notice="Запрос на удаление в очереди"
                    if(reply?.id?.let{it in ids}==true)reply=null
                    if(editing?.id?.let{it in ids}==true)cancelEdit()
                    if(dissolveMotion){dissolvedIds=ids;kotlinx.coroutines.delay(220)}
                    selected=emptySet();load(false)
                }catch(e:CancellationException){throw e}catch(_:Exception){textError=true}finally{dissolvedIds=emptySet();savingText=false}
            }
        }){Text("Удалить")}},dismissButton={TextButton(onClick={deletePrompt=false}){Text("Отмена")}})
    destinations?.let{choices->
        ModalBottomSheet(onDismissRequest={destinations=null}){
            Text("Переслать в чат",Modifier.padding(16.dp),style=MaterialTheme.typography.titleMedium)
            if(choices.isEmpty())Text("Других личных диалогов пока нет",Modifier.padding(16.dp))
            LazyColumn(Modifier.fillMaxWidth().heightIn(max=400.dp)){
                items(choices){target->
                    TextButton(modifier=Modifier.fillMaxWidth(),enabled=!savingText&&selected.isNotEmpty(),onClick={
                        if(savingText||selected.isEmpty())return@TextButton
                        val ids=selected
                        destinations=null;savingText=true
                        scope.launch{
                            try{
                                val sent=withContext(Dispatchers.IO){
                                    val destination=ScmDirectDelivery.room(context,uid,token,target)
                                    val outgoing=destination.session
                                    if(outgoing.isBlocked())return@withContext false
                                    val copies=history.forwardLocal(dialog.room,target.room,uid,ids)
                                    try{
                                        copies.forEach{outgoing.queue(it)}
                                        destination.outgoing()
                                    }catch(e:Exception){
                                        history.deleteSelected(target.room,copies.map{it.id}.toSet())
                                        throw e
                                    }
                                    true
                                }
                                if(!sent){notice="Собеседник заблокирован";return@launch}
                                selected=emptySet()
                                notice="В очереди. Передадим при прямом соединении"
                                withContext(Dispatchers.IO){ScmPrivateDirectory(context,uid).upsert(target.copy(updatedMillis=System.currentTimeMillis()))}
                            }catch(e:CancellationException){throw e}catch(_:Exception){textError=true}finally{savingText=false}
                        }
                    }){Text(target.nickname.ifBlank{target.tag}+" · "+target.peer)}
                }
            }
        }
    }
    LaunchedEffect(notice){if(notice.isNotEmpty()){kotlinx.coroutines.delay(3000);notice=""}}
    if(notice.isNotEmpty())Text(notice)
    androidx.activity.compose.BackHandler(enabled=emojiOpen){emojiOpen=false}
    if(selected.isNotEmpty()){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            IconButton(onClick={selected=emptySet()}){Text("×")}
            Text(selected.size.toString(),Modifier.weight(1f))
            TextButton(enabled=!savingText&&!importing&&messages.none{it.id in selected&&!it.downloaded},onClick={scope.launch{
                try{destinations=withContext(Dispatchers.IO){ScmPrivateDirectory(context,uid).list().filter{it.room!=dialog.room}}}
                catch(e:CancellationException){throw e}catch(_:Exception){textError=true}
            }}){Text("Переслать")}
            TextButton(enabled=!savingText&&!importing,onClick={deleteBoth=false;deletePrompt=true}){Text("Удалить")}
        }
    } else {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            FilledTonalIconButton(onClick=onBack,shape=CircleShape){Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_scm_back),"Назад",Modifier.size(21.dp))}
            Surface(Modifier.weight(1f).padding(horizontal=4.dp).clickable(onClickLabel="Профиль участника"){showProfile=true},shape=RoundedCornerShape(28.dp),color=MaterialTheme.colorScheme.surface.copy(alpha=.92f)){
                Row(Modifier.padding(6.dp),verticalAlignment=Alignment.CenterVertically){
                    ScmPersonAvatar(token,person,40.dp)
                    Column(Modifier.weight(1f).padding(start=8.dp)){
                        StudioName(person.optJSONObject("mark"),token){Text(person.str("nickname").ifBlank{dialog.nickname.ifBlank{"Личная переписка"}},maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleMedium)}
                        Text(when{
                            blocked->"Заблокирован"
                            !linked&&activeOnScm==true&&connectionLabel=="Подключаемся…"->"В сети · устанавливаем связь"
                            !linked&&activeOnScm==false&&connectionLabel=="Подключаемся…"->"Не в сети · подключаемся…"
                            !linked->connectionLabel
                            peerActivity=="typing"->"печатает…"
                            peerActivity=="recording"->"записывает голосовое…"
                            peerActivity=="online"->"в сети"
                            else->"не в сети"
                        },maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.labelSmall,color=if(linked&&peerActivity!="offline")MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Box{FilledTonalIconButton(onClick={menu=true}){Text("⋮",fontSize=22.sp)};DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
                DropdownMenuItem(text={Text("Настройки переписки")},onClick={menu=false;directPanel=true;refreshKeys++})
                DropdownMenuItem(text={Text("Поиск сообщений")},onClick={menu=false;searchOpen=true})
                DropdownMenuItem(text={Text("Очистить мою историю")},enabled=!loading&&!savingText&&!importing&&!clearing,onClick={menu=false;clearBoth=false;confirmClear=true})
            }}
        }
    }
    val privateSearchMotion=LocalScmMotion.current&&foreground&&androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState().value==androidx.lifecycle.Lifecycle.State.RESUMED
    androidx.compose.animation.AnimatedVisibility(visible=searchOpen&&selected.isEmpty(),enter=if(privateSearchMotion)androidx.compose.animation.expandVertically()+androidx.compose.animation.fadeIn() else androidx.compose.animation.EnterTransition.None,exit=if(privateSearchMotion)androidx.compose.animation.shrinkVertically()+androidx.compose.animation.fadeOut() else androidx.compose.animation.ExitTransition.None){
        val searchFocus=remember{androidx.compose.ui.focus.FocusRequester()}
        val searchMotion=LocalScmMotion.current&&foreground&&androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState().value==androidx.lifecycle.Lifecycle.State.RESUMED
        val searchReveal=remember{androidx.compose.animation.core.Animatable(if(searchMotion).8f else 1f)}
        LaunchedEffect(searchOpen){if(searchOpen)searchFocus.requestFocus()}
        LaunchedEffect(searchMotion){if(searchMotion)searchReveal.animateTo(1f,androidx.compose.animation.core.tween(160))else searchReveal.snapTo(1f)}
        Row(Modifier.graphicsLayer{alpha=if(searchMotion)searchReveal.value else 1f;scaleX=alpha}.fillMaxWidth().padding(horizontal=8.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
            OutlinedTextField(value=query,onValueChange={query=it.take(200)},modifier=Modifier.weight(1f).focusRequester(searchFocus),enabled=searchOpen,singleLine=true,shape=RoundedCornerShape(24.dp),placeholder={Text("Поиск сообщений")},trailingIcon={
                if(query.isNotEmpty())IconButton(onClick={query=""}){Text("×",Modifier.semantics{contentDescription="Очистить поиск"},fontSize=24.sp)}
            })
            TextButton(onClick={query="";searchOpen=false}){Text("Закрыть")}
        }
    }
    if(confirmClear)AlertDialog(onDismissRequest={confirmClear=false},title={Text("Очистить историю?")},text={Column{Text("Сообщения и локальные записи этой переписки будут удалены только на этом устройстве. Подготовленные вложения сохранятся.");Row(verticalAlignment=Alignment.CenterVertically){Checkbox(checked=clearBoth,onCheckedChange={clearBoth=it});Text("Также очистить у собеседника")};if(clearBoth)Text("Защищённая доставка команд ещё не подключена.",color=MaterialTheme.colorScheme.error)}},confirmButton={TextButton(enabled=!clearBoth&&!clearing&&!savingText&&!importing,onClick={if(clearing||savingText||importing)return@TextButton;confirmClear=false;clearing=true;scope.launch{try{scmStopPrivateVoice(voicePlayer);activeVoice=null;withContext(Dispatchers.IO){live.job?.cancel();live.job?.join();session.clear()};remote=null;directReady=false;directStatus="не в сети";states=emptyMap();cancelEdit();reply=null;load(false)}catch(e:CancellationException){throw e}catch(_:Exception){error=true}finally{clearing=false}}}){Text("Очистить")}},dismissButton={TextButton(onClick={confirmClear=false}){Text("Отмена")}})
    val dateFormat=remember{java.text.SimpleDateFormat("yyyyMMdd",java.util.Locale.getDefault())}
    val dateLabel=remember{java.text.SimpleDateFormat("d MMMM yyyy",java.util.Locale.forLanguageTag("ru"))}
    val displayedMessages=messages
    Box(Modifier.weight(1f).fillMaxWidth()){
    LazyColumn(Modifier.fillMaxSize().padding(8.dp).jumpScroll(jump),state=chatListState,reverseLayout=true,verticalArrangement=Arrangement.spacedBy(4.dp,Alignment.Bottom)){
        itemsIndexed(displayedMessages,key={_,message->message.id.toString()}){index,message->
            Column{
            val day=java.util.Date(message.createdMillis)
            if(index==displayedMessages.lastIndex||dateFormat.format(day)!=dateFormat.format(java.util.Date(displayedMessages[index+1].createdMillis))){
                Box(Modifier.fillMaxWidth().padding(vertical=6.dp),contentAlignment=Alignment.Center){
                    Surface(shape=CircleShape,color=MaterialTheme.colorScheme.surfaceVariant.copy(alpha=.88f)){Text(dateLabel.format(day),Modifier.padding(horizontal=12.dp,vertical=4.dp),style=MaterialTheme.typography.labelSmall)}
                }
            }
            val dissolveAlpha by androidx.compose.animation.core.animateFloatAsState(if(message.id in dissolvedIds)0f else 1f,androidx.compose.animation.core.tween(if(dissolveMotion)200 else 0),label="messageDissolve")
            Row(Modifier.fillMaxWidth().graphicsLayer{val p=if(dissolveMotion)dissolveAlpha else if(message.id in dissolvedIds)0f else 1f;alpha=p;scaleX=if(dissolveMotion).92f+.08f*p else 1f;scaleY=scaleX;translationY=if(dissolveMotion)(1f-p)*4.dp.toPx() else 0f}.background(if(message.id in selected)MaterialTheme.colorScheme.primary.copy(alpha=.24f) else Color.Transparent),horizontalArrangement=if(message.sender==uid)Arrangement.End else Arrangement.Start){
                val glass=LocalScmStyle.current==ScmStyle.LIQUID_GLASS
                val shape=RoundedCornerShape(topStart=18.dp,topEnd=18.dp,bottomStart=if(message.sender==uid)18.dp else 4.dp,bottomEnd=if(message.sender==uid)4.dp else 18.dp)
                val mark=person.optJSONObject("mark")?.takeIf{message.sender!=uid&&it.optBoolean("server_collectible",false)}
                val giftContour=when(mark?.str("rarity")?.lowercase(java.util.Locale.ROOT)){
                    "rare"->Color(0xFF579DFF)
                    "epic"->Color(0xFFAD75F4)
                    "legendary"->Color(0xFFF06464)
                    else->null
                }
                val giftBorder=if(giftContour!=null){
                    val stroke=when(mark?.str("rarity")?.lowercase(java.util.Locale.ROOT)){"legendary"->2.5.dp;"epic"->2.dp;else->1.5.dp}
                    if(foreground&&LocalScmMotion.current&&mark?.optBoolean("motion",true)==true&&androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState().value==androidx.lifecycle.Lifecycle.State.RESUMED){
                        val transition=androidx.compose.animation.core.rememberInfiniteTransition(label="privateCollectible")
                        val phase=transition.animateFloat(initialValue=0f,targetValue=1f,animationSpec=androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1600),androidx.compose.animation.core.RepeatMode.Reverse),label="privateCollectiblePhase")
                        Modifier.border(stroke,androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(giftContour.copy(alpha=.65f),giftContour.copy(alpha=.65f+.35f*phase.value),Color.White.copy(alpha=.15f+.55f*phase.value),giftContour)),shape)
                    }else Modifier.border(stroke,giftContour.copy(alpha=.85f),shape)
                }else Modifier
                Surface(modifier=(if(glass)Modifier.clip(shape).then(scmGlassSurface()).background(if(message.sender==uid)Color(0x334CA98A)else Color(0x223C657A)).border(.75.dp,Color.White.copy(alpha=.28f),shape)else Modifier).then(giftBorder),shape=shape,color=if(glass)Color.Transparent else if(message.sender==uid)MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant){
                    Column(Modifier.widthIn(max=if(message.attachment!=null)420.dp else 300.dp).combinedClickable(onClick={if(selected.isNotEmpty()&&!savingText&&!clearing&&!importing)toggle(message)},onDoubleClick={if(selected.isEmpty()&&!savingText&&!clearing&&!importing)updateReaction(message.copy(reaction=if(message.reaction=="👍")null else "👍"))},onLongClick={if(!savingText&&!clearing&&!importing){if(selected.isEmpty())actionMessage=message else toggle(message)}}).pointerInput(message,savingText,clearing,importing,swipeThreshold){
                        var distance=0f
                        detectHorizontalDragGestures(onDragStart={distance=0f},onDragEnd={if(kotlin.math.abs(distance)>swipeThreshold&&selected.isEmpty()&&!savingText&&!clearing&&!importing){cancelEdit();reply=message};distance=0f},onDragCancel={distance=0f}){change,amount->distance+=amount;change.consume()}
                    }.padding(horizontal=10.dp,vertical=5.dp)){
                        if(message.forwarded)Text("Переслано",style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
                        message.replyTo?.let{target->
                            val loaded=messages.firstOrNull{it.id==target}
                            val quoted by produceState(loaded,dialog.room,target,loaded,messages.size){
                                value=loaded
                                if(loaded==null)try{
                                    value=withContext(Dispatchers.IO){history.load(dialog.room,target)}
                                }catch(e:CancellationException){throw e}catch(_:Exception){value=null}
                            }
                            Surface(shape=RoundedCornerShape(6.dp),color=MaterialTheme.colorScheme.secondaryContainer){
                                Text(quoted?.text?.take(100)?:if(quoted?.voice!=null)"Голосовое сообщение" else "Сообщение недоступно",Modifier.padding(6.dp),style=MaterialTheme.typography.labelMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                            }
                        }
                        val timestamp:@Composable ()->Unit={
                            Row(Modifier,verticalAlignment=Alignment.CenterVertically){
                            if(message.edited)Text("изм. ",style=MaterialTheme.typography.labelSmall)
                            Text(java.text.SimpleDateFormat("HH:mm",java.util.Locale.getDefault()).format(java.util.Date(message.createdMillis)),style=MaterialTheme.typography.labelSmall)
                            if(message.sender==uid)ScmReceiptMark(states[message.id.toString().replace("-","")])
                        }
                        }
                        if(message.attachment!=null){
                            val file=message.attachment
                            val transferred=progress[message.id]?.takeIf{it>=0L}
                            if(message.downloaded){
                                when{
                                    file.mime.startsWith("image/")||file.mime.startsWith("video/")->ScmDraftPreview(drafts,file,large=true,author=if(message.sender==uid)"Вы" else dialog.nickname.ifBlank{"Собеседник"},sentAt=message.createdMillis,
                                        autoplay=foreground&&chatWindow.isWindowFocused&&!recordingVoice&&activeVoice==null&&selected.isEmpty()&&autoplayKey==message.id)
                                    file.mime.startsWith("audio/")->ScmAudioTrack(drafts,file)
                                    else->{Text(file.name,maxLines=2);ScmFileExport(drafts,file)}
                                }
                                if(message.sender==uid&&transferred!=null&&transferred<file.size){
                                    LinearProgressIndicator(progress={(transferred.toFloat()/file.size.coerceAtLeast(1L)).coerceIn(0f,1f)},modifier=Modifier.widthIn(max=220.dp).fillMaxWidth())
                                    Text("Отправка · "+((transferred.toDouble()/file.size.coerceAtLeast(1L)*100).coerceIn(0.0,100.0).toInt())+"%",style=MaterialTheme.typography.labelSmall)
                                }
                            }else{
                                Text(file.name,maxLines=2,overflow=TextOverflow.Ellipsis)
                                if(progress[message.id]==-1L)Text("Вложение недоступно. Попробуйте ещё раз",style=MaterialTheme.typography.labelSmall)
                                val size=android.text.format.Formatter.formatFileSize(context,file.size)
                                if(transferred!=null){
                                    LinearProgressIndicator(progress={(transferred.toFloat()/file.size.coerceAtLeast(1L)).coerceIn(0f,1f)},modifier=Modifier.width(220.dp))
                                    TextButton(enabled=cancellingTransfers[message.id]!=true,onClick={
                                        if(cancellingTransfers[message.id]==true)return@TextButton
                                        cancellingTransfers[message.id]=true
                                        scope.launch{
                                            try{
                                                withContext(Dispatchers.IO){session.cancel(message.id)}
                                                live.transfers.value=live.transfers.value-message.id
                                                progress.remove(message.id)
                                            }catch(e:CancellationException){throw e}catch(_:Exception){notice="Не удалось отменить передачу"}finally{cancellingTransfers.remove(message.id)}
                                        }
                                    }){Text(if(cancellingTransfers[message.id]==true)"Отмена…" else "Отмена · $size")}
                                }else TextButton(enabled=foreground&&remote!=null&&!blocked&&cancellingTransfers[message.id]!=true,onClick={
                                    if(!foreground||blocked||cancellingTransfers[message.id]==true||progress[message.id]?.let{it>=0L}==true)return@TextButton
                                    val verified=remote?:return@TextButton
                                    progress[message.id]=0L
                                    scope.launch{
                                        try{
                                            withContext(Dispatchers.IO){session.download(message,verified)}
                                            if(!linked){progress.remove(message.id);live.outgoing();notice="Загрузка начнётся при подключении собеседника"}
                                            load(false)
                                        }
                                        catch(e:CancellationException){throw e}catch(_:Exception){progress.remove(message.id);notice="Не удалось загрузить вложение"}
                                    }
                                }){Text(if(linked)"↓ Скачать · $size" else "Скачать при подключении · $size")}
                            }
                            if(message.text!=file.name)Text(message.text.orEmpty())
                        }else if(message.voice!=null)ScmPrivateVoiceBubble(history,dialog.room,message.voice,voicePlayer,activeVoice,{activeVoice=it},onFinished={finished->
                            val index=messages.indexOfFirst{it.voice==finished}
                            val next=if(index>0)messages[index-1].voice else null
                            if(next!=null&&query.isBlank()&&!clearing){
                                scope.launch{chatListState.scrollToItem(index-1);activeVoice=next}
                            }
                        })
                        else {
                            val value=message.text.orEmpty()
                            val emojiOnly=value.codePointCount(0,value.length)<=6&&value.codePoints().allMatch{it in 0x1f000..0x1faff||it in 0x2600..0x27bf||it==0xfe0f||it==0x200d||it==32}
                            if(message.reaction!=null||message.peerReaction!=null){
                            Text(scmPrivateHighlight(value,query,MaterialTheme.colorScheme.tertiaryContainer,MaterialTheme.colorScheme.onTertiaryContainer),style=MaterialTheme.typography.bodyLarge,fontSize=if(emojiOnly)38.sp else 16.sp,lineHeight=if(emojiOnly)44.sp else 21.sp)
                            }else androidx.compose.ui.layout.Layout(content={
                            Text(scmPrivateHighlight(value,query,MaterialTheme.colorScheme.tertiaryContainer,MaterialTheme.colorScheme.onTertiaryContainer),style=MaterialTheme.typography.bodyLarge,fontSize=if(emojiOnly)38.sp else 16.sp,lineHeight=if(emojiOnly)44.sp else 21.sp)
                                timestamp()
                            }){children,bounds->
                                val clock=children[1].measure(bounds.copy(minWidth=0,minHeight=0))
                                val body=children[0].measure(bounds.copy(minWidth=0,minHeight=0))
                                val gap=7.dp.roundToPx()
                                val together=body.width+gap+clock.width
                                val inline=together<=bounds.maxWidth
                                val w=if(inline)together else maxOf(body.width,clock.width)
                                val h=if(inline)maxOf(body.height,clock.height)else body.height+clock.height
                                layout(w,h){
                                    body.placeRelative(0,0)
                                    clock.placeRelative(w-clock.width,h-clock.height)
                                }
                            }
                        }
                        if(message.reaction!=null||message.peerReaction!=null)Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                            listOfNotNull(message.reaction,message.peerReaction).groupingBy{it}.eachCount().forEach{(icon,count)->
                                Text(if(count>1)"$icon $count" else icon,Modifier.background(if(icon==message.reaction)MaterialTheme.colorScheme.primary.copy(.2f)else Color.Black.copy(.1f),CircleShape).clickable{updateReaction(message.copy(reaction=if(icon==message.reaction)null else icon))}.padding(horizontal=7.dp,vertical=2.dp),style=MaterialTheme.typography.bodyMedium)
                            }
                        }
                        if(message.voice!=null||message.attachment!=null||message.reaction!=null||message.peerReaction!=null)Box(Modifier.align(Alignment.End)){timestamp()}
                    }
                }
            }
        }
        }
        if(more)item{TextButton(onClick={scope.launch{load(true)}},enabled=!loading){Text("Загрузить предыдущие")}}
    }
    ScmJumpButton(chatListState,jump,true,
        foreground&&!searchOpen&&query.isBlank()&&selected.isEmpty()&&!recordingVoice,
        if(query.isBlank())remember(messages,uid){messages.map{it.id.toString() to (it.sender!=uid)}} else emptyList())
    }
    if(searchOpen&&query.isNotBlank())Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        val current=resultIndex.coerceIn(0,(messages.size-1).coerceAtLeast(0))
        Text(if(loading)"Поиск…" else if(messages.isEmpty())"Нет совпадений" else "${current+1} / ${messages.size}"+if(more)"+" else "",Modifier.weight(1f).padding(start=12.dp),style=MaterialTheme.typography.labelMedium)
        TextButton(enabled=!loading&&current>0,onClick={resultIndex=current-1;scope.launch{chatListState.animateScrollToItem(resultIndex)}}){Text("↓")}
        TextButton(enabled=!loading&&(current<messages.lastIndex||more),onClick={scope.launch{
            if(current==messages.lastIndex&&more)load(true)
            if(current<messages.lastIndex){resultIndex=current+1;chatListState.animateScrollToItem(resultIndex)}
        }}){Text("↑")}
    }
    if(loading)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(error)Text("Не удалось прочитать локальную историю",color=MaterialTheme.colorScheme.error)
    if(importing){
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Row(verticalAlignment=Alignment.CenterVertically){
            Text(if(progressBytes<0)"Сжатие видео · ${-progressBytes-1}%" else "Подготовлено "+android.text.format.Formatter.formatFileSize(context,progressBytes),Modifier.weight(1f))
            TextButton(onClick={importJob?.cancel()}){Text("Отмена")}
        }
    }
    if(tooLarge)Text("Максимум 100 МБ на файл. Для большого видео выберите более короткий фрагмент.",color=MaterialTheme.colorScheme.error)
    if(importError)Text("Не удалось обработать все вложения. Проверьте доступ и свободную память.",color=MaterialTheme.colorScheme.error)
    if(draftEntries.isNotEmpty()&&editing==null)ScmVideoTray(drafts,draftEntries){entry->
        if(!importing&&!savingText)scope.launch{
            importing=true
            try{
                withContext(Dispatchers.IO){if(entry.id!=null)drafts.delete(entry.id)else drafts.clear()}
                refreshDrafts()
            }catch(e:CancellationException){throw e}catch(_:ScmFileTooLarge){tooLarge=true}catch(_:Exception){importError=true}finally{importing=false}
        }
    }
    actionMessage?.let{m->
        val reactionEnabled=foreground&&remote!=null&&directReady&&!blocked&&!savingText&&!clearing&&!importing
        var expandedReactions by remember(m.id){mutableStateOf(false)}
        val menuMotion=LocalScmMotion.current&&foreground&&androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState().value==androidx.lifecycle.Lifecycle.State.RESUMED
        val menuReveal=remember(m.id){androidx.compose.animation.core.Animatable(if(menuMotion).85f else 1f)}
        LaunchedEffect(m.id,menuMotion){if(menuMotion)menuReveal.animateTo(1f,androidx.compose.animation.core.tween(180))else menuReveal.snapTo(1f)}
        androidx.compose.ui.window.Dialog(onDismissRequest={actionMessage=null}){
            Column(Modifier.graphicsLayer{val p=if(menuMotion)menuReveal.value else 1f;scaleX=p;scaleY=p;alpha=p}.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Surface(shape=RoundedCornerShape(24.dp),color=MaterialTheme.colorScheme.surface){
                    Column(Modifier.padding(6.dp)){

            Row(horizontalArrangement=Arrangement.SpaceEvenly,modifier=Modifier.fillMaxWidth()){
                listOf("👍","❤️","😂","🔥","👑","👎").forEach{emoji->TextButton(enabled=reactionEnabled,modifier=Modifier.weight(1f).heightIn(min=44.dp),contentPadding=PaddingValues(0.dp),colors=ButtonDefaults.textButtonColors(containerColor=if(m.reaction==emoji)MaterialTheme.colorScheme.secondaryContainer else Color.Transparent),onClick={actionMessage=null;updateReaction(m.copy(reaction=if(m.reaction==emoji)null else emoji))}){Text(emoji,color=if(m.reaction==emoji)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)}}
            }
            TextButton(onClick={expandedReactions=!expandedReactions},modifier=Modifier.fillMaxWidth()){Text(if(expandedReactions)"Свернуть реакции" else "Ещё реакции ⌄")}
            androidx.compose.animation.AnimatedVisibility(visible=expandedReactions,enter=if(menuMotion)androidx.compose.animation.expandVertically()+androidx.compose.animation.fadeIn() else androidx.compose.animation.EnterTransition.None,exit=if(menuMotion)androidx.compose.animation.shrinkVertically()+androidx.compose.animation.fadeOut() else androidx.compose.animation.ExitTransition.None){Column{
            listOf("👏","😁","🤝","🥰","😍","😢","😡","🎉","😎","🤔","💯","🙏").chunked(4).forEach{group->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){
                    group.forEach{emoji->TextButton(enabled=reactionEnabled,modifier=Modifier.weight(1f).heightIn(min=44.dp),contentPadding=PaddingValues(0.dp),colors=ButtonDefaults.textButtonColors(containerColor=if(m.reaction==emoji)MaterialTheme.colorScheme.secondaryContainer else Color.Transparent),onClick={actionMessage=null;updateReaction(m.copy(reaction=if(m.reaction==emoji)null else emoji))}){Text(emoji)}}
                }
            }
            }}
                    }
                }
                Surface(shape=RoundedCornerShape(16.dp),color=MaterialTheme.colorScheme.surface){
                    Column(Modifier.padding(10.dp)){
            TextButton(onClick={toggle(m);actionMessage=null}){Text("Выделить")}
            TextButton(onClick={cancelEdit();reply=m;actionMessage=null}){Text("Ответить")}
            m.voice?.let{id->ScmLocalSpeech(audio={checkNotNull(history.loadVoice(dialog.room,id))})}
            m.text?.let{value->
                TextButton(onClick={clipboard.setText(AnnotatedString(value));actionMessage=null}){Text("Копировать")}
                if(m.attachment==null&&m.sender==uid&&System.currentTimeMillis()-m.createdMillis in 0L..300000L)TextButton(onClick={if(editing==null)beforeEdit=input;editing=m;reply=null;input=value;actionMessage=null}){Text("Редактировать")}
            }
                        TextButton(onClick={actionMessage=null}){Text("Закрыть")}
                    }
                }
            }
        }
    }
    (editing?:reply)?.let{m->
        Surface(shape=RoundedCornerShape(12.dp),color=MaterialTheme.colorScheme.surfaceVariant){
            Row(Modifier.fillMaxWidth().padding(8.dp),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){Text(if(editing!=null)"Редактирование" else "Ответ",style=MaterialTheme.typography.labelMedium);Text(m.text?:"Голосовое сообщение",maxLines=1,overflow=TextOverflow.Ellipsis)}
                TextButton(onClick={cancelEdit();reply=null}){Text("×")}
            }
        }
    }
    val hasFiles=draftEntries.isNotEmpty()&&editing==null
    key(uid,dialog.room){
    ScmPrivateVoice(context,foreground=foreground,enabled=!blocked&&!importing&&!clearing&&!savingText&&!loading&&editing==null&&selected.isEmpty(),recordState={live.recording=it;recordingVoice=it},onStartRecording={scmStopPrivateVoice(voicePlayer);activeVoice=null},onTranscript={input=it.take(16000)},onSave={recording->
        if(blocked||savingText||clearing||importing||loading||editing!=null||selected.isNotEmpty())throw IllegalStateException("Отправка голосового сообщения сейчас недоступна")
        importing=true;textError=false
        try{
            val quote=reply?.id
            val created=withContext(Dispatchers.IO){history.saveRecording(dialog.room,uid,recording,quote)}
            queueNew(created)
            reply=null;query="";searchOpen=false;load(false)
            if(messages.isNotEmpty())chatListState.requestScrollToItem(0)
            try{withContext(Dispatchers.IO){ScmPrivateDirectory(context,uid).upsert(dialog.copy(updatedMillis=System.currentTimeMillis()))}}
            catch(e:CancellationException){throw e}catch(_:Exception){textError=true}
        }finally{importing=false}
    },showSend=input.isNotBlank()||hasFiles,sendEnabled=!blocked&&selected.isEmpty()&&(input.isNotBlank()||hasFiles)&&!savingText&&!loading&&!clearing&&!importing,onSend={scope.launch{
            if(blocked||selected.isNotEmpty()||savingText||loading||clearing||importing||(input.isBlank()&&!hasFiles))return@launch
            savingText=true;textError=false
            val value=input.trim()
            val targetId=reply?.id
            try{
                val edit=editing
                if(edit!=null)require(edit.sender==uid&&System.currentTimeMillis()-edit.createdMillis in 0L..300000L)
                if(hasFiles){
                    for((index,file) in draftEntries.withIndex()){
                        val id=checkNotNull(file.id)
                        if(file.size>SCM_FILE_LIMIT){tooLarge=true;return@launch}
                        require(file.size>0)
                        val message=ScmPrivateMessage(id,dialog.room,uid,System.currentTimeMillis(),if(index==0&&value.isNotBlank())value else file.name,null,replyTo=targetId,attachment=file)
                        withContext(Dispatchers.IO){
                            history.save(message)
                            drafts.publish(id)
                        }
                        queueNew(message)
                        draftEntries=draftEntries.filterNot{it.id==id}
                    }
                }else{
                    if(edit!=null){
                        withContext(Dispatchers.IO){session.edit(checkNotNull(remote),edit.id,value)}
                    }else{
                        val created=ScmPrivateMessage(java.util.UUID.randomUUID(),dialog.room,uid,System.currentTimeMillis(),value,null,replyTo=targetId)
                        withContext(Dispatchers.IO){history.save(created)}
                        queueNew(created)
                    }
                }
                emojiOpen=false
                input=if(edit!=null)beforeEdit else "";editing=null;reply=null
                if(edit==null){query="";searchOpen=false}
                load(false)
                if(edit==null&&messages.isNotEmpty())chatListState.requestScrollToItem(0)
                withContext(Dispatchers.IO){ScmPrivateDirectory(context,uid).upsert(dialog.copy(updatedMillis=System.currentTimeMillis()))}
            }catch(e:CancellationException){throw e}catch(_:Exception){textError=true}finally{savingText=false}
        }}){
        ScmMessageBar(input,{input=it;live.typed(it)},!savingText&&!importing,if(editing==null)({emojiOpen=false;attachmentMenu=true})else null,hasFiles,emojiOpen,{emojiOpen=it})
        Box{
            if(attachmentMenu)ModalBottomSheet(onDismissRequest={attachmentMenu=false},sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),containerColor=MaterialTheme.colorScheme.surface){
                Column(Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal=8.dp,vertical=10.dp)){
                    val options=listOf("🌄" to "Галерея","📷" to "Камера","🎥" to "Снять видео","🎵" to "Аудио","🎬" to "Видео","📄" to "Файл")
                    options.chunked(3).forEach{line->
                        Row(Modifier.fillMaxWidth()){
                            line.forEach{(icon,label)->
                                Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable{
                                    attachmentMenu=false
                                    when(label){
                                        "Камера","Снять видео"->{
                                            videoCapture=label=="Снять видео"
                                            if(context.checkSelfPermission(android.Manifest.permission.CAMERA)==android.content.pm.PackageManager.PERMISSION_GRANTED)launchCamera()else cameraPermission.launch(android.Manifest.permission.CAMERA)
                                        }
                                        "Галерея"->picker.launch(arrayOf("image/*","video/*"))
                                        "Видео"->picker.launch(arrayOf("video/*"))
                                        "Аудио"->picker.launch(arrayOf("audio/*"))
                                        else->picker.launch(arrayOf("*/*"))
                                    }
                                }.padding(vertical=10.dp),horizontalAlignment=Alignment.CenterHorizontally){
                                    Box(Modifier.size(52.dp).background(MaterialTheme.colorScheme.secondaryContainer,CircleShape),contentAlignment=Alignment.Center){Text(icon,fontSize=24.sp)}
                                    Text(label,Modifier.padding(top=6.dp),style=MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    }

    if(textError)Text("Не удалось обновить переписку",color=MaterialTheme.colorScheme.error)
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

@Composable internal fun ScmReceiptMark(state:String?){
    val label=when(state){
        "pending"->"Ожидает отправки"
        "sent"->"Отправлено"
        "delivered"->"Доставлено"
        "read"->"Прочитано"
        else->return
    }
    val tint=if(state=="read")androidx.compose.ui.graphics.Color(0xFF35A9FF) else LocalContentColor.current.copy(alpha=.78f)
    val modifier=Modifier.padding(start=4.dp).semantics{contentDescription=label}
    if(state=="pending")androidx.compose.foundation.Canvas(modifier.size(16.dp)){
        val px=size.minDimension/16f
        val cap=androidx.compose.ui.graphics.StrokeCap.Round
        drawCircle(tint,6.65f*px,style=androidx.compose.ui.graphics.drawscope.Stroke(1.55f*px))
        drawLine(tint,center,androidx.compose.ui.geometry.Offset(8*px,4*px),1.55f*px,cap)
        drawLine(tint,center,androidx.compose.ui.geometry.Offset(11*px,9.8f*px),1.55f*px,cap)
    }
    else androidx.compose.foundation.Canvas(modifier.size(if(state=="sent")14.dp else 20.dp,14.dp)){
        val px=size.height/14f
        fun tick(x:Float,short:Boolean){
            val joint=androidx.compose.ui.geometry.Offset((x+4)*px,10.5f*px)
            val cap=androidx.compose.ui.graphics.StrokeCap.Round
            drawLine(tint,androidx.compose.ui.geometry.Offset((x+if(short)2.5f else 1f)*px,(if(short)9f else 7.5f)*px),joint,1.7f*px,cap)
            drawLine(tint,joint,androidx.compose.ui.geometry.Offset((x+12)*px,2.5f*px),1.7f*px,cap)
        }
        tick(0f,false)
        if(state!="sent")tick(5.5f,true)
    }
}
