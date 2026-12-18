package com.scm.party

import androidx.compose.animation.animateContentSize
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import org.json.JSONArray

@Composable internal fun ColumnScope.GoldChats(token:String,role:String?,foreground:Boolean,supportOnly:Boolean=false,actorId:Long=0,onBack:()->Unit={},noticeRoom:String="",noticeMessage:Long=0,onApplications:()->Unit={},pendingApplications:Int=0,openModeration:Boolean=false){
    if(!supportOnly){
        if(actorId<=0){LinearProgressIndicator(Modifier.fillMaxWidth());return}
        val common=remember(token){json("id" to "scm","kind" to "public","title" to "SCM CHAT")}
        var commonOpen by rememberSaveable(token,actorId){mutableStateOf(noticeMessage>0||openModeration||noticeRoom=="scm")}
        val privateContext=LocalContext.current
        val privateScope=rememberCoroutineScope()
        var privateDialogs by remember(token,actorId){mutableStateOf<List<ScmPrivateDialog>>(emptyList())}
        var privateError by remember(token,actorId){mutableStateOf(false)}
        var privateOpen by remember(token,actorId){mutableStateOf<ScmPrivateDialog?>(null)}
        LaunchedEffect(token,actorId,foreground,commonOpen,privateOpen){
            if(!foreground||commonOpen||privateOpen!=null)return@LaunchedEffect
            try{
                privateDialogs=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){ScmPrivateDirectory(privateContext,actorId).list()}
                privateError=false
            }catch(e:CancellationException){throw e}catch(_:Exception){privateError=true}
        }
        BackHandler(commonOpen||privateOpen!=null){commonOpen=false;privateOpen=null}
        if(privateOpen!=null){
            ScmPrivateConversation(privateContext,actorId,privateOpen!!){privateOpen=null}
        }else if(commonOpen){
            key(token,actorId){GoldRoom(token,common,actorId,role,foreground,{commonOpen=false},{},focusMessage=noticeMessage,onApplications=onApplications,pendingApplications=pendingApplications,openModeration=openModeration,onPrivate={person->
                privateScope.launch{try{
                    val dialog=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){ScmPrivateDirectory(privateContext,actorId).open(person.optLong("uid"),person.str("nickname"),person.str("tag"))}
                    commonOpen=false;privateOpen=dialog
                }catch(e:CancellationException){throw e}catch(_:Exception){privateError=true}}
            })}
        }else{
            LazyColumn(Modifier.weight(1f).fillMaxWidth()){
                item{ScmSection("Чаты","")}
                item{ScmRoomTile("Общий чат SCM","Общение участников SCM Party",R.drawable.ic_scm_support,0,true){commonOpen=true}}
                if(privateError)item{Text("Не удалось открыть локальный список личных переписок",color=MaterialTheme.colorScheme.error)}
                items(privateDialogs.size){index->
                    val dialog=privateDialogs[index]
                    ScmRoomTile(dialog.nickname.ifBlank{"Участник SCM"},dialog.tag.ifBlank{"Личная переписка"},R.drawable.ic_scm_support,0,true){privateOpen=dialog}
                }
            }
        }
        return
    }
    var rooms by remember(token,supportOnly){mutableStateOf<List<JSONObject>>(emptyList())};var loaded by remember(token){mutableStateOf(false)};var active by remember(token,supportOnly){mutableStateOf<JSONObject?>(null)};var uid by remember(token,actorId){mutableLongStateOf(actorId.coerceAtLeast(0L))};var error by remember{mutableStateOf("")};var busy by remember{mutableStateOf(false)};var create by remember{mutableStateOf(false)};var archived by remember{mutableStateOf<List<JSONObject>?>(null)};var deleteArchived by remember{mutableStateOf<JSONObject?>(null)};val scope=rememberCoroutineScope()
    suspend fun load(){val r=goldAction(token,"chat","rooms").rows("rooms");if(rooms.toString()!=r.toString())rooms=r;loaded=true;active?.let{a->val next=r.firstOrNull{it.str("id")==a.str("id")};if(a.toString()!=next?.toString())active=next}}
    LaunchedEffect(token,foreground){if(!foreground)return@LaunchedEffect;while(true){try{if(actorId>0)uid=actorId else if(uid<=0)uid=goldAction(token,"chat","profile").optLong("uid");load();goldAction(token,"chat","heartbeat");error=""}catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)};delay(5000)}}
    var noticeHandled by remember(noticeRoom,noticeMessage){mutableStateOf(false)}
    LaunchedEffect(loaded,noticeRoom,noticeMessage){if(loaded&&!noticeHandled&&noticeRoom.isNotBlank()){noticeHandled=true;active=rooms.firstOrNull{it.str("kind")=="support"&&it.str("id")==noticeRoom}}}
    BackHandler(active!=null){active=null}
    if(active!=null){val r=active!!;key(token,uid,r.str("id")){GoldRoom(token,r,uid,role,foreground,{active=null},{scope.launch{try{load()}catch(e:Exception){error=goldError(e)}}},focusMessage=if(noticeRoom==r.str("id"))noticeMessage else 0L)};return}
    val ownSupport=rooms.firstOrNull{it.str("kind")=="support"&&it.optLong("owner")==uid}
    LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp),contentPadding=PaddingValues(bottom=8.dp)){
        item{ScmSection("Поддержка","Личные обращения к администрации")}
        if(error.isNotBlank())item{ScmBanner(error,true)}
        if(!loaded)item{LinearProgressIndicator(Modifier.fillMaxWidth())}
        item(key="support"){ScmRoomTile("Поддержка","Личное обращение к администрации",R.drawable.ic_scm_support,ownSupport?.optInt("unread")?:0,!busy){scope.launch{busy=true;try{val id=goldAction(token,"chat","support").str("room");load();active=rooms.firstOrNull{it.str("kind")=="support"&&it.str("id")==id}}catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}finally{busy=false}}}}
        items(rooms.filter{it.str("kind")=="support"&&it.str("id")!=ownSupport?.str("id")},key={it.str("id")}){r->ScmRoomTile("Поддержка · ${r.optLong("owner")}",r.str("description").ifBlank{"Обращение"},R.drawable.ic_scm_support,r.optInt("unread"),!busy){active=r}}
    }

}
@Composable private fun ColumnScope.GoldRoom(token:String,room:JSONObject,uid:Long,role:String?,foreground:Boolean,back:()->Unit,changed:()->Unit,focusMessage:Long=0,onApplications:()->Unit={},pendingApplications:Int=0,openModeration:Boolean=false,onPrivate:((JSONObject)->Unit)?=null){
    val id=room.str("id");val scope=rememberCoroutineScope();var messages by remember{mutableStateOf<List<JSONObject>>(emptyList())};var pinned by remember{mutableLongStateOf(0)};var input by rememberSaveable(id){mutableStateOf("")};var reply by remember{mutableStateOf<JSONObject?>(null)};var edit by remember{mutableStateOf<JSONObject?>(null)};var selected by remember{mutableStateOf<JSONObject?>(null)};var search by remember{mutableStateOf("")};var searchOpen by rememberSaveable(id){mutableStateOf(false)};var query by remember{mutableStateOf("")};var before by remember{mutableLongStateOf(0)};var next by remember{mutableLongStateOf(0)};var busy by remember{mutableStateOf(false)};var error by remember{mutableStateOf("")};var confirm by remember{mutableStateOf<Pair<String,JSONObject>?>(null)};var manage by remember{mutableStateOf(false)};var audit by remember{mutableStateOf<List<JSONObject>?>(null)};var moderation by remember(id,openModeration){mutableStateOf(openModeration&&isStaffRole(role))};var moderationTab by remember{mutableIntStateOf(0)};val list=rememberLazyListState()
    var publicProfile by remember(id,uid){mutableStateOf<JSONObject?>(null)}
    publicProfile?.let{person->
        var expandedAvatar by remember(person.optLong("uid")){mutableStateOf(false)}
        Dialog(onDismissRequest={publicProfile=null},properties=DialogProperties(usePlatformDefaultWidth=false)){
            Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background){
                Column(Modifier.fillMaxSize().systemBarsPadding()){
                    Row(Modifier.fillMaxWidth().padding(8.dp),verticalAlignment=Alignment.CenterVertically){
                        TextButton(onClick={publicProfile=null}){Text("Назад")}
                        Text("Профиль участника",style=MaterialTheme.typography.titleMedium)
                    }
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(14.dp)){
                        Box(Modifier.clickable{expandedAvatar=!expandedAvatar}){
                            GoldAvatar(token,person.str("avatar_version"),person.optLong("uid"),id,if(expandedAvatar)220.dp else 120.dp)
                        }
                        ScmProfileIdentity(person.str("nickname"),person.str("tag"),person.str("current_role"),person.optBoolean("online"))
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){
                            TextButton(onClick={publicProfile=null;onPrivate?.invoke(person)},enabled=onPrivate!=null&&person.optLong("uid")>0&&person.optLong("uid")!=uid){Text("Написать")}
                            TextButton(onClick={},enabled=false){Text("Поделиться")}
                            var moreProfile by remember{mutableStateOf(false)}
                            Box{TextButton(onClick={moreProfile=true}){Text("⋮")};DropdownMenu(expanded=moreProfile,onDismissRequest={moreProfile=false}){listOf("Отключить звук","Заблокировать","Очистить историю","Удалить чат").forEach{label->DropdownMenuItem(text={Text(label)},onClick={},enabled=false)}}}
                        }
                        Text("Локальная переписка доступна. Защищённая доставка ещё не подключена.",style=MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
    val ctx=LocalContext.current
    val voiceRecorder=remember(id,uid){GoldVoiceRecorder(ctx)}
    val voicePlayer=remember(id,uid){GoldVoicePlayer(ctx)}
    var playingVoice by remember(id,uid){mutableLongStateOf(0)}
    var voiceLoadJob by remember(id,uid){mutableStateOf<kotlinx.coroutines.Job?>(null)}
    var playbackPosition by remember(id,uid){mutableIntStateOf(0)}
    var voicePeaks by remember(id,uid){mutableStateOf<Map<Long,List<Float>>>(emptyMap())}
    var playbackDuration by remember(id,uid){mutableIntStateOf(0)}
    var playbackSpeed by remember(id,uid){mutableFloatStateOf(1f)}
    LaunchedEffect(playingVoice){
        playbackPosition=0;playbackDuration=0
        while(playingVoice>0){playbackPosition=voicePlayer.positionMs();playbackDuration=voicePlayer.durationMs();delay(150)}
    }
    var playbackPaused by remember(id,uid){mutableStateOf(false)}
    var previewVoice by remember(id,uid){mutableStateOf(false)}
    val voiceGeneration=remember(token,uid){GoldVoiceStore.sessionGeneration()}
    fun stopVoice(){
        previewVoice=false
        playbackPaused=false
        voiceLoadJob?.cancel();voiceLoadJob=null;voicePlayer.close();playingVoice=0
    }
    fun playVoice(mid:Long){
        if(playingVoice==mid){try{voicePlayer.togglePause()?.let{playbackPaused=it}}catch(e:Exception){stopVoice();error="Не удалось продолжить воспроизведение"};return}
        stopVoice()
        if(!foreground||mid<=0)return
        if(ScmMicLease.busy()){error="Микрофон занят";return}
        playingVoice=mid
        voiceLoadJob=scope.launch{
            try{
                val audio=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){GoldVoiceStore.read(ctx,uid,id,mid)}
                    ?:GoldVoiceApi.receive(token,id,mid).also{bytes->
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){runCatching{GoldVoiceStore.write(ctx,uid,id,mid,bytes,voiceGeneration)}}
                    }
                if(playingVoice==mid)voicePlayer.play(audio,{
                    if(playingVoice==mid){
                        val index=messages.indexOfFirst{it.optLong("id")==mid}
                        val following=if(index>=0)messages.drop(index+1).firstOrNull{GoldVoiceApi.isVoice(it)&&!it.optBoolean("deleted")&&!it.optBoolean("pending")&&it.optLong("id")>mid} else null
                        playingVoice=0
                        if(following!=null&&foreground&&!ScmMicLease.busy()){
                            playVoice(following.optLong("id"))
                        }
                    }
                },{if(playingVoice==mid){playingVoice=0;error="Не удалось воспроизвести запись"}})
                if(mid !in voicePeaks){val peaks=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){scmVoicePeaks(audio)};if(peaks.isNotEmpty())voicePeaks=(voicePeaks+ (mid to peaks)).entries.toList().takeLast(64).associate{it.key to it.value}}
            }catch(e:CancellationException){throw e}
            catch(e:Exception){if(playingVoice==mid){playingVoice=0;error=goldError(e)}}
        }
    }
    DisposableEffect(voicePlayer){onDispose{voicePlayer.close()}}
    LaunchedEffect(foreground, messages, playingVoice){
        if(!foreground||(playingVoice>0&&messages.none{it.optLong("id")==playingVoice&&!it.optBoolean("deleted")}))stopVoice()
    }
    var voiceRecording by remember(id,uid){mutableStateOf(false)}
    var voiceLocked by remember(id,uid){mutableStateOf(false)}
    var voiceSeconds by remember(id,uid){mutableIntStateOf(0)}
    var voicePaused by remember(id,uid){mutableStateOf(false)}
    var voiceWave by remember(id,uid){mutableStateOf(List(24){0f})}
    LaunchedEffect(voiceRecording){
        voiceSeconds=0;voiceWave=List(24){0f}
        while(voiceRecording){
            voiceSeconds=(voiceRecorder.elapsedMs()/1000).toInt()
            if(!voicePaused)voiceWave=(voiceWave+ (voiceRecorder.amplitude()/32767f).coerceIn(0f,1f)).takeLast(24)
            delay(100)
        }
    }
    var voiceDraft by remember(id,uid){mutableStateOf<GoldVoiceRecorder.Recording?>(null)}
    var voiceKey by remember(id,uid){mutableStateOf("")}
    var voiceReply by remember(id,uid){mutableStateOf<Long?>(null)}
    var voiceSending by remember(id,uid){mutableStateOf(false)}
    fun finishVoice(){
        if(!voiceRecording)return
        voiceRecording=false;voiceLocked=false;voicePaused=false
        try{voiceDraft=voiceRecorder.finish();voiceKey=java.util.UUID.randomUUID().toString().replace("-","")}
        catch(e:Exception){error="Не удалось сохранить запись"}
    }
    fun beginVoice(){
        if(!foreground||voiceRecording||voiceDraft!=null||voiceSending||uid<=0)return
        try{stopVoice();voiceReply=reply?.optLong("id");voiceRecorder.start{finishVoice()};voiceLocked=false;voicePaused=false;voiceRecording=true}
        catch(e:Exception){error="Не удалось включить микрофон"}
    }
    val voicePermission=androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ){granted->if(!granted)error="Разрешите доступ к микрофону" else error="Удерживайте микрофон для записи"}
    DisposableEffect(voiceRecorder){onDispose{voiceRecorder.close()}}
    LaunchedEffect(foreground){if(!foreground){if(voiceRecording){voiceRecorder.close();voiceRecording=false;voiceLocked=false;voicePaused=false};previewVoice=false}}

    val cache=remember(ctx,id,uid){if(id=="scm"&&uid>0)GoldChatCache(ctx) else null}
    DisposableEffect(cache){onDispose{cache?.close()}}
    var cacheEpoch by remember(id,uid){mutableLongStateOf(0)}
    var cacheReady by remember(id,uid){mutableStateOf(false)}
    var liveConnected by remember(id){mutableStateOf(false)}
    var connectionError by remember(id){mutableStateOf("")}
    var retryConnection by remember(id,uid){mutableIntStateOf(0)}
    var deltaRetryAt by remember(id,uid){mutableLongStateOf(0L)}
    suspend fun readChat(action:String,p:JSONObject)=goldHttp("/chat/$action",token,p,connectMs=7000,readMs=12000).json()
    var voiceReconciledAt by remember(id,uid){mutableLongStateOf(-60000L)}
    suspend fun reconcileVoice(){
        val now=android.os.SystemClock.elapsedRealtime()
        if(now-voiceReconciledAt<60000L)return
        try{
            val ids=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){GoldVoiceStore.ids(ctx,uid,id)}
            for(batch in ids.chunked(200)){
                val result=readChat("voice_status",JSONObject().put("room",id).put("ids",org.json.JSONArray(batch)))
                val gone=result.getJSONArray("deleted")
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){GoldVoiceStore.remove(ctx,uid,id,(0 until gone.length()).map{gone.getLong(it)}.filter{it in batch})}
            }
            voiceReconciledAt=now
        }catch(e:CancellationException){throw e}catch(_:Exception){voiceReconciledAt=now-45000L}
    }
    val reloadLock=remember(id,uid){Mutex()}
    var serverOffset by remember(id){mutableDoubleStateOf(0.0)}
    var outbox by remember(id,uid){mutableStateOf(GoldChatOutbox.load(ctx,uid,id))}
    var sendingKey by remember(id,uid){mutableStateOf("")}
    var selection by remember(id,uid){mutableStateOf<Set<Long>>(emptySet())}
    fun toggleSelection(mid:Long){if(mid>0)selection=if(mid in selection)selection-mid else if(selection.size<100)selection+mid else selection}
    BackHandler(selection.isNotEmpty()){selection=emptySet()}
    fun saveOutbox(rows:List<JSONObject>){outbox=rows;GoldChatOutbox.save(ctx,uid,id,rows)}
    DisposableEffect(id,foreground){if(foreground)GoldChatPresence.enter(id);onDispose{GoldChatPresence.leave(id)}}
    var latestHeard by remember(id){mutableLongStateOf(0)}
    var heardInitialized by remember(id,foreground){mutableStateOf(false)}
    val composerFocus=remember{FocusRequester()}
    val keyboard=LocalSoftwareKeyboardController.current
    val imeVisible=WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current)>0
    fun startReply(m:JSONObject){if(busy||m.optLong("id")<=0)return;reply=m;edit=null;selected=null;composerFocus.requestFocus();keyboard?.show()}
    val chatPrefs=remember{ctx.getSharedPreferences("scm_chat_appearance",android.content.Context.MODE_PRIVATE)}
    var textSize by remember{mutableFloatStateOf(chatPrefs.getFloat("size",15f).coerceIn(12f,24f))}
    var appearance by remember{mutableStateOf(false)}
    var backgroundMenu by remember{mutableStateOf(false)}
    val contour=0
    val paletteHue=-1f
    val tuning=ScmChatTuning.decode("")
    val animationMode=0
    val winterPhase=remember{mutableFloatStateOf(0f)}
    val chatStyle=LocalScmStyle.current
    val changeChatStyle=LocalScmChatStyleChange.current
    var roomMenu by remember{mutableStateOf(false)}
    var messagesLoaded by remember(id){mutableStateOf(false)}
    var revision by remember{mutableLongStateOf(-1)}
    var generation by remember{mutableLongStateOf(0)}
    var lastRead by remember{mutableLongStateOf(0)}
    var pendingRead by remember(id,uid){mutableLongStateOf(0)}
    var pendingSound by remember(id,uid){mutableLongStateOf(0)}
    val displayMessages=if(before==0L&&query.isBlank())messages+outbox else messages
    fun body(vararg pairs:Pair<String,Any?>)=json("room" to id,*pairs)
    // The local database is disposable. A disk/Keystore failure must not
    // prevent displaying messages successfully returned by the server.
    suspend fun persistCache(rows:List<JSONObject>,deleted:List<Long>,rev:Long,epoch:Long,pin:Long,reset:Boolean=false):Boolean{
        val local=cache?:return false
        return try{
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){local.apply(uid,rows,deleted,rev,epoch,pin,reset)}
            true
        }catch(e:CancellationException){throw e}catch(e:Exception){
            android.util.Log.w("SCM_CHAT_CACHE","Local cache write failed",e)
            false
        }
    }
    suspend fun reloadLocked(forceSnapshot:Boolean=false){
        val epoch=generation;val q=query;val b=before
        val p=body("limit" to 50);if(q.isNotBlank())p.put("search",q);if(b>0)p.put("before",b)
        val canDelta=cache!=null&&q.isBlank()&&b==0L&&cacheReady&&revision>=0&&!forceSnapshot&&android.os.SystemClock.elapsedRealtime()>=deltaRetryAt
        if(canDelta){
            do{
                val delta=try{
                    readChat("chat_delta",body("revision" to revision,"epoch" to cacheEpoch)).also{
                        require(it.optBoolean("reset")||(it.has("revision")&&it.has("epoch"))){"Invalid chat delta"}
                    }
                }catch(e:CancellationException){throw e}catch(e:Exception){
                    if(e is ApiError&&!chatMayFallback(e.status))throw e
                    deltaRetryAt=android.os.SystemClock.elapsedRealtime()+if(e is ApiError&&e.isMissingApi())300000L else 30000L
                    android.util.Log.w("SCM_CHAT_SYNC","Delta unavailable: "+e.javaClass.simpleName)
                    reloadLocked(true);return
                }
                if(epoch!=generation||q!=query||b!=before)return
                if(delta.optBoolean("reset")){voiceReconciledAt=-60000L;reloadLocked(true);return}
                val previousRevision=revision;val previousEpoch=cacheEpoch
                val changes=delta.rows("messages")
                val gone=delta.optJSONArray("deleted")
                val deleted=(0 until (gone?.length()?:0)).map{gone!!.optLong(it)}
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){GoldVoiceStore.remove(ctx,uid,id,deleted+changes.filter{it.optBoolean("deleted")}.map{it.optLong("id")})}
                val rev=delta.optLong("revision");val ep=delta.optLong("epoch");val pin=delta.optLong("pinned")
                if(changes.isNotEmpty()||deleted.isNotEmpty()||rev!=revision||ep!=cacheEpoch||pin!=pinned){
                    cacheReady=persistCache(changes,deleted,rev,ep,pin)
                }
                if(epoch!=generation||q!=query||b!=before)return
                if(changes.isNotEmpty()||deleted.isNotEmpty()){
                    val removed=deleted.toSet()+changes.map{it.optLong("id")}
                    messages=(messages.filter{it.optLong("id") !in removed}+changes).sortedBy{it.optLong("id")}.takeLast(500)
                }
                revision=rev;cacheEpoch=ep;pinned=pin
                if(delta.optBoolean("more")&&(!cacheReady||!chatDeltaAdvanced(previousRevision,previousEpoch,rev,ep))){reloadLocked(true);return}
                serverOffset=delta.optDouble("server_time",System.currentTimeMillis()/1000.0)-System.currentTimeMillis()/1000.0
                messagesLoaded=true
            }while(delta.optBoolean("more"))
        }else{
            val r=readChat("messages",p)
            require(r.optJSONArray("messages")!=null){"Invalid chat history"}
            if(epoch!=generation||q!=query||b!=before)return
            val rows=r.rows("messages")
            val rev=r.optLong("revision",-1)
            if(cache!=null&&q.isBlank()&&b==0L&&r.has("epoch")){
                val ep=r.optLong("epoch");val pin=r.optLong("pinned")
                if(cacheReady&&ep!=cacheEpoch)voiceReconciledAt=-60000L
                cacheReady=persistCache(rows,emptyList(),rev,ep,pin,reset=true)
                cacheEpoch=ep
            }
            if(epoch!=generation||q!=query||b!=before)return
            if(messages.toString()!=rows.toString())messages=rows
            messagesLoaded=true;pinned=r.optLong("pinned");next=r.optLong("next_before");revision=rev
            serverOffset=r.optDouble("server_time",System.currentTimeMillis()/1000.0)-System.currentTimeMillis()/1000.0
        }
        if(foreground&&q.isBlank()&&b==0L)reconcileVoice()
        val mid=messages.lastOrNull()?.optLong("id")?:0
        if(foreground&&q.isBlank()&&b==0L){
            val incoming=messages.any{it.optLong("id")>latestHeard&&it.optLong("uid")!=uid}
            if(heardInitialized&&incoming&&mid>latestHeard)pendingSound=mid
            latestHeard=maxOf(latestHeard,mid);heardInitialized=true
        }
        if(foreground&&q.isBlank()&&b==0L&&mid>lastRead){
            pendingRead=maxOf(pendingRead,mid)
        }
    }
    suspend fun reload(forceSnapshot:Boolean=false){reloadLock.withLock{reloadLocked(forceSnapshot)}}
    // Receipt acknowledgements and sound preferences must never hold the message refresh lock.
    LaunchedEffect(token,id,uid,foreground){
        if(!foreground)return@LaunchedEffect
        while(true){
            val mid=snapshotFlow{pendingRead.takeIf{it>lastRead}}.filterNotNull().first()
            try{goldAction(token,"chat","mark_read",body("id" to mid));lastRead=maxOf(lastRead,mid)}
            catch(e:CancellationException){throw e}catch(e:ApiError){if(e.status in listOf(401,403,404))lastRead=maxOf(lastRead,mid)else delay(2000)}catch(_:Exception){delay(2000)}
        }
    }
    LaunchedEffect(token,id,uid,foreground){
        if(!foreground)return@LaunchedEffect
        var handled=pendingSound
        var soundAllowed=false
        var settingsAt=0L
        while(true){
            val mid=snapshotFlow{pendingSound.takeIf{it>handled}}.filterNotNull().first()
            handled=mid
            try{
                val now=android.os.SystemClock.elapsedRealtime()
                if(settingsAt==0L||now-settingsAt>=5000L){
                    val settings=goldAction(token,"chat","notification_settings").optJSONObject("settings")
                    soundAllowed=settings?.optBoolean("sound",true)==true&&settings.optBoolean(if(id=="scm")"chat" else "support",true)
                    settingsAt=now
                }
                if(soundAllowed)GoldChatPresence.sound(ctx,id)
            }catch(e:CancellationException){throw e}catch(_:Exception){}
        }
    }
    fun enqueueSend(p:JSONObject){
        if(uid<=0||outbox.size>=GoldChatOutbox.LIMIT||p.str("body").isBlank())return
        val key=java.util.UUID.randomUUID().toString().replace("-","")
        val localId=(outbox.minOfOrNull{it.optLong("id")}?:0L).coerceAtMost(0)-1
        val local=json("id" to localId,"uid" to uid,"nickname" to "Вы","current_role" to role,
            "body" to p.str("body"),"created" to System.currentTimeMillis()/1000.0,"pending" to true,"client_key" to key)
        if(p.has("reply_to"))local.put("reply_to",p.optLong("reply_to"))
        saveOutbox(outbox+local)
        input="";reply=null;selected=null;error=""
    }
    // One writer per open room; the composer is independent of network acknowledgement.
    LaunchedEffect(token,id,uid){
        while(uid>0){
            val queued=snapshotFlow{outbox.firstOrNull{!it.optBoolean("failed")}}.filterNotNull().first()
            val key=queued.str("client_key")
            sendingKey=key
            val request=body("body" to queued.str("body"),"client_key" to key)
            if(queued.has("reply_to"))request.put("reply_to",queued.optLong("reply_to"))
            try{
                val result=goldAction(token,"chat","send",request)
                val mid=result.optLong("id")
                require(mid>0){"Отправка не подтверждена"}
                if(!result.optBoolean("cleared")&&query.isBlank()&&before==0L&&messages.none{it.optLong("id")==mid}){
                    val local=JSONObject(queued.toString()).apply{put("id",mid);remove("pending");remove("client_key");remove("failed")}
                    messages=(messages+local).sortedBy{it.optLong("id")}.takeLast(500)
                }
                saveOutbox(outbox.filter{it.str("client_key")!=key})
                if(!cacheReady)revision=-1
            }catch(e:CancellationException){throw e}catch(e:Exception){
                if(e is ApiError&&e.status==429){
                    // Respect server anti-spam; preserve the same key and queue order.
                    delay(2000)
                }else{
                    saveOutbox(outbox.map{if(it.str("client_key")==key)JSONObject(it.toString()).put("failed",true)else it})
                    error=if(e is ApiError)goldError(e) else "Сообщение не подтверждено. Нажмите «Повторить» рядом с ним."
                    if(e is ApiError&&e.status in listOf(401,403)){
                        saveOutbox(outbox.map{JSONObject(it.toString()).put("failed",true)})
                    }
                }
            }finally{sendingKey=""}
        }
    }
    suspend fun action(a:String,p:JSONObject){
        if(a=="send"){enqueueSend(p);return}
        if(busy)return
        busy=true;generation++;error=""
        try{
            goldAction(token,"chat",a,p);selected=null
            if(a=="delete_many"||a=="delete"){
                val ids=if(a=="delete")setOf(p.optLong("id")) else (0 until (p.optJSONArray("ids")?.length()?:0)).map{p.optJSONArray("ids")!!.optLong(it)}.toSet()
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){GoldVoiceStore.remove(ctx,uid,id,ids)}
                messages=messages.filter{it.optLong("id") !in ids}
                selection=emptySet()
            }
            if(a in listOf("clear","delete_room"))kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){GoldVoiceStore.clearRoom(ctx,uid,id)}
            if(a in listOf("archive","delete_room")){back();changed();return}
            if(a=="edit"){input="";reply=null;edit=null}
            if(!cacheReady)revision=-1
            try{reload()}catch(e:CancellationException){throw e}catch(_:Exception){
                // The mutation was already acknowledged. Do not report it as failed
                // merely because refreshing the conversation failed.
            }
            changed()
        }catch(e:CancellationException){throw e}catch(e:Exception){
            error=goldError(e)
            if(!cacheReady)revision=-1
            if(e is ApiError&&e.status==401){messages=emptyList();selected=null}
        }finally{busy=false}
    }
    LaunchedEffect(token,id,uid,foreground,query,before,retryConnection){
        if(!foreground)return@LaunchedEffect
        val mainChat=cache!=null&&query.isBlank()&&before==0L
        if(mainChat){
            // Serialize initial disk restore with network refresh and edits. Retain the live list on foreground resume.
            reloadLock.withLock{
                if(!cacheReady){
                    val saved=try{kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){cache!!.load(uid)}}catch(e:CancellationException){throw e}catch(_:Exception){null}
                    if(saved!=null&&saved.revision>=0){messages=saved.rows;revision=saved.revision;cacheEpoch=saved.epoch;pinned=saved.pinned;cacheReady=true;messagesLoaded=true}
                }
            }
        }else{revision=-1;cacheReady=false}
        var socket:GoldChatLive?=null
        var reconnectAt=0L
        var reconnectFailures=0
        var historyFailures=0
        try{
            while(true){
                if(mainChat&&socket==null&&android.os.SystemClock.elapsedRealtime()>=reconnectAt){
                    socket=runCatching{GoldChatLive(token)}.getOrNull()
                    reconnectAt=android.os.SystemClock.elapsedRealtime()+chatReconnectDelay(reconnectFailures)
                    if(socket==null)reconnectFailures=(reconnectFailures+1).coerceAtMost(3)
                }
                if(!busy)try{
                    if(mainChat||revision<0||query.isNotBlank()||before>0L)reload()
                    else{
                        val epoch=generation
                        val sync=readChat("sync",body("revision" to revision))
                        if(epoch==generation&&!busy&&sync.optBoolean("changed"))reload()
                    }
                    connectionError="";historyFailures=0
                }catch(e:CancellationException){throw e}catch(e:Exception){
                    if(e is ApiError&&e.status in listOf(401,403)){messages=emptyList();messagesLoaded=false;cacheReady=false;kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){runCatching{cache?.clear(uid)}}}
                    if(e is ApiError&&e.status==404&&e.detail=="not_found"){back();changed();return@LaunchedEffect}
                    connectionError=goldError(e)
                    android.util.Log.w("SCM_CHAT_SYNC","History unavailable: "+e.javaClass.simpleName+(if(e is ApiError)" HTTP "+e.status else ""))
                    historyFailures=(historyFailures+1).coerceAtMost(4)
                    delay(chatHistoryRetryDelay(historyFailures))
                }
                liveConnected=socket?.connected==true
                if(liveConnected)reconnectFailures=0
                if(socket!=null){
                    val signal=kotlinx.coroutines.withTimeoutOrNull(if(liveConnected)5000L else 1200L){socket!!.changes.receiveCatching()}
                    if(signal?.isClosed==true){socket?.close();socket=null;liveConnected=false;reconnectAt=android.os.SystemClock.elapsedRealtime()+chatReconnectDelay(reconnectFailures);reconnectFailures=(reconnectFailures+1).coerceAtMost(3)}
                }else delay(if(query.isBlank()&&before==0L)1200 else 5000)
            }
        }finally{socket?.close();liveConnected=false}
    }
    val motion=LocalScmMotion.current
    val configuration=LocalConfiguration.current
    val compactHeight=configuration.screenHeightDp<480
    var highlightedReply by remember(id){mutableLongStateOf(0L)}
    var quoteJump by remember(id){mutableLongStateOf(0L)}
    var viewedReplies by remember(id,uid){mutableStateOf(setOf<Long>())}
    val ownMessageIds=messages.filter{it.optLong("uid")==uid&&uid>0}.map{it.optLong("id")}.toSet()
    val replyTargets=if(id=="scm"&&query.isBlank()&&before==0L)messages.filter{
        it.optLong("uid")!=uid&&!it.optBoolean("deleted")&&it.optLong("reply_to") in ownMessageIds&&it.optLong("id")>0
    }.map{it.optLong("id")}.filterNot{it in viewedReplies} else emptyList()
    LaunchedEffect(id,uid,foreground,replyTargets){
        if(!foreground||replyTargets.isEmpty())return@LaunchedEffect
        snapshotFlow{list.layoutInfo.visibleItemsInfo.mapNotNull{displayMessages.getOrNull(it.index)?.optLong("id")}.toSet()}.collect{visible->
            viewedReplies=viewedReplies+replyTargets.filter{it in visible}
        }
    }

    LaunchedEffect(highlightedReply){if(highlightedReply>0L){delay(2400);highlightedReply=0L}}
    LaunchedEffect(quoteJump,displayMessages,before,query){
        if(quoteJump<=0L)return@LaunchedEffect
        val index=displayMessages.indexOfFirst{it.optLong("id")==quoteJump}
        if(index>=0){
            val target=quoteJump
            list.animateScrollToItem(index)
            highlightedReply=target
            quoteJump=0L
        }
    }
    val last=displayMessages.lastOrNull()?.optLong("id")?:0
    var previousLast by remember(token,id){mutableLongStateOf(0)}
    var initialBottomReached by remember(token,id){mutableStateOf(false)}
    var focusHandled by remember(focusMessage){mutableStateOf(false)}
    LaunchedEffect(id,last,displayMessages.size,before,query,focusMessage,messagesLoaded){
        if(displayMessages.isNotEmpty()&&before==0L&&query.isBlank()){
            if(!focusHandled&&focusMessage>0){focusHandled=true;val index=displayMessages.indexOfFirst{it.optLong("id")==focusMessage};if(index>=0){list.scrollToItem(index);previousLast=last;initialBottomReached=true;return@LaunchedEffect}}
            val visible=list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            if(!initialBottomReached||previousLast==0L||last<0){list.scrollToItem(displayMessages.lastIndex);initialBottomReached=true}
            else if(visible>=displayMessages.lastIndex-2 && last!=previousLast){if(motion)list.animateScrollToItem(displayMessages.lastIndex)else list.scrollToItem(displayMessages.lastIndex)}
            previousLast=last
        } else {previousLast=0;initialBottomReached=false}
    }
    if(selection.isNotEmpty()){
        val chosen=messages.filter{it.optLong("id") in selection}
        val canDelete=isStaffRole(role)||(chosen.size==selection.size&&chosen.all{it.optLong("uid")==uid&&System.currentTimeMillis()/1000.0+serverOffset-it.optDouble("created",0.0)<=172800})
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            IconButton(onClick={selection=emptySet()}){Icon(painterResource(R.drawable.ic_scm_back),"Отменить выделение")}
            Text(scmTr("Выбрано: ")+"${selection.size}",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
            IconButton(enabled=!busy&&canDelete,onClick={confirm="delete_many" to body("ids" to JSONArray(selection.toList()))}){Icon(painterResource(R.drawable.ic_scm_delete),"Удалить выбранные",tint=MaterialTheme.colorScheme.error)}
        }
        if(!canDelete)Text(scmTr("Удалять можно свои сообщения не старше 48 часов."),style=MaterialTheme.typography.bodySmall)
    }else Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(3.dp)){
        IconButton(onClick={if(imeVisible)keyboard?.hide()else back()}){Icon(painterResource(R.drawable.ic_scm_back),"Назад",Modifier.size(20.dp),tint=MaterialTheme.colorScheme.secondary)}
        if(!compactHeight&&configuration.screenWidthDp>=340)ScmGoldMedallion(if(room.str("kind")=="support")R.drawable.ic_scm_support else R.drawable.ic_scm_chat,diameter=30)
        Column(Modifier.weight(1f)){
            Text(if(id=="scm")"CHAT" else room.str("title"),style=MaterialTheme.typography.titleMedium,color=MaterialTheme.colorScheme.secondary,maxLines=1,overflow=TextOverflow.Ellipsis)
            if(!compactHeight&&id!="scm")Text(if(room.has("members_count"))scmTr("Участников: ")+room.optInt("members_count") else scmTr(if(connectionError.isNotBlank())"Восстановление связи" else if(id=="scm"&&liveConnected)"В реальном времени" else "Синхронизация"),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        IconButton(onClick={if(searchOpen){search="";query="";before=0L;searchOpen=false}else searchOpen=true}){Icon(painterResource(R.drawable.ic_scm_search),"Поиск по чату",Modifier.size(20.dp),tint=MaterialTheme.colorScheme.secondary)}
        Box{
            IconButton(onClick={roomMenu=true}){Icon(painterResource(R.drawable.ic_scm_more),"Меню чата",Modifier.size(21.dp).rotate(90f),tint=MaterialTheme.colorScheme.secondary)}
            DropdownMenu(expanded=roomMenu,onDismissRequest={roomMenu=false}){
                DropdownMenuItem(text={Text(scmTr("Внешний вид чата"))},onClick={roomMenu=false;backgroundMenu=true})
                DropdownMenuItem(text={Text(scmTr("Размер текста"))},leadingIcon={Text("Aa",color=MaterialTheme.colorScheme.secondary)},onClick={roomMenu=false;appearance=true})
                if(isStaffRole(role)&&id=="scm")DropdownMenuItem(text={Text(scmTr("Заявки на сборы")+" · "+pendingApplications)},leadingIcon={Icon(painterResource(R.drawable.ic_scm_receipt),null,tint=MaterialTheme.colorScheme.secondary)},onClick={roomMenu=false;onApplications()})
                if(isStaffRole(role))DropdownMenuItem(text={Text(scmTr("Модерация чата"))},leadingIcon={Icon(painterResource(R.drawable.ic_scm_staff),null,tint=MaterialTheme.colorScheme.secondary)},enabled=!busy,onClick={roomMenu=false;moderation=true;moderationTab=0})
                if(isStaffRole(role)&&room.str("kind") in listOf("public","closed","private")&&id!="scm")DropdownMenuItem(text={Text(scmTr("Настройки комнаты"))},onClick={roomMenu=false;manage=true})
            }
        }
    }
    if(selection.isEmpty()&&id=="scm"&&isStaffRole(role)&&pendingApplications>0)ScmOutline(onApplications,Modifier.fillMaxWidth()){ScmGlyph(R.drawable.ic_scm_receipt);Spacer(Modifier.width(6.dp));Text(scmTr("Заявки на сборы")+" · "+pendingApplications)}
    if(backgroundMenu)ScmDialog(onDismissRequest={backgroundMenu=false},title={Text(scmTr("Тема чата"))},text={Column{ScmStyleChoices(chatStyle){changeChatStyle(it);backgroundMenu=false};TextButton(onClick={changeChatStyle(null);backgroundMenu=false}){Text(scmTr("Как в приложении"))}}},confirmButton={TextButton(onClick={backgroundMenu=false}){Text(scmTr("Закрыть"))}})
    if(appearance)ScmDialog(onDismissRequest={appearance=false},title={Text(scmTr("Размер текста чата"))},text={Column{Text("${textSize.toInt()} sp");Slider(value=textSize,onValueChange={textSize=it},valueRange=12f..24f,steps=11,onValueChangeFinished={chatPrefs.edit().putFloat("size",textSize).apply()});Text(scmTr("Пример сообщения SCM"),fontSize=textSize.sp)}},confirmButton={TextButton(onClick={chatPrefs.edit().putFloat("size",textSize).apply();appearance=false}){Text(scmTr("Готово"))}})
    if(connectionError.isNotBlank())Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Text(if(messagesLoaded)"Нет связи · сохранённые сообщения" else "Не удалось загрузить чат",Modifier.weight(1f),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick={retryConnection++;deltaRetryAt=0L;connectionError=""}){Text("Повторить")}
    }
    if(error.isNotBlank())Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text(error,Modifier.weight(1f),color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall);TextButton(onClick={error=""}){Text(scmTr("Закрыть"))}}
    LaunchedEffect(search,searchOpen){
        if(searchOpen){delay(350);val q=search.trim();if(q!=query){before=0L;query=q}}
    }
    if(searchOpen||query.isNotBlank())Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant,RoundedCornerShape(24.dp)).padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically){
        Icon(painterResource(R.drawable.ic_scm_search),null,Modifier.size(20.dp),tint=GoldLight)
        BasicTextField(search,{search=it.take(100)},modifier=Modifier.weight(1f).then(if(chatStyle==ScmStyle.LIQUID_GLASS)Modifier.clip(RoundedCornerShape(18.dp)).then(scmGlassSurface()).border(1.dp,Color.White.copy(alpha=.28f),RoundedCornerShape(18.dp))else Modifier).padding(horizontal=8.dp,vertical=12.dp),singleLine=true,textStyle=MaterialTheme.typography.bodyMedium.copy(color=MaterialTheme.colorScheme.onSurface),cursorBrush=SolidColor(GoldLight),decorationBox={inner->Box{if(search.isEmpty())Text("Поиск сообщений",color=MaterialTheme.colorScheme.onSurfaceVariant);inner()}})
        IconButton(onClick={search="";query="";before=0L;searchOpen=false;keyboard?.hide()},modifier=Modifier.size(44.dp)){Icon(painterResource(R.drawable.ic_scm_close_small),"Закрыть поиск",Modifier.size(20.dp),tint=GoldLight)}
    }
    if(before>0)TextButton(onClick={query="";search="";before=0;searchOpen=false}){Text(scmTr("К новым сообщениям"))}
    if(pinned>0)Text(scmTr("Закреплено: сообщение №")+"$pinned",color=MaterialTheme.colorScheme.secondary)
    if(next>0)TextButton(onClick={before=next}){Text(scmTr("Предыдущие сообщения"))}
    if(!messagesLoaded&&displayMessages.isEmpty()&&connectionError.isBlank())LinearProgressIndicator(Modifier.fillMaxWidth())
    Box(Modifier.weight(1f).fillMaxWidth()){

    LazyColumn(Modifier.fillMaxSize(),state=list,verticalArrangement=Arrangement.spacedBy(3.dp),contentPadding=PaddingValues(vertical=4.dp)){
        if(messagesLoaded&&displayMessages.isEmpty())item(key="empty-chat"){Column(Modifier.fillMaxWidth().padding(vertical=24.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)){Icon(painterResource(R.drawable.ic_scm_chat),null,Modifier.size(36.dp),tint=GoldMid);Text(if(query.isNotBlank())scmTr("Ничего не найдено") else scmTr("Пока нет сообщений"),style=MaterialTheme.typography.titleSmall);Text(if(query.isNotBlank())scmTr("Попробуйте другой запрос") else scmTr("Напишите первое сообщение"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}}
        itemsIndexed(displayMessages,key={_,m->m.optLong("id")}){index,m->
            val own=uid>0&&m.optLong("uid")==uid
            val customInk=if(id=="scm"&&(paletteHue>=0f||tuning.brightness>=0f))scmTunedInk(tuning) else null
            val previous=displayMessages.getOrNull(index-1)
            val following=displayMessages.getOrNull(index+1)
            fun grouped(other:JSONObject?):Boolean=other!=null&&other.optLong("uid")==m.optLong("uid")&&m.optDouble("created",0.0)>0&&other.optDouble("created",0.0)>0&&kotlin.math.abs(other.optDouble("created")-m.optDouble("created"))<=120
            val time=m.optDouble("created",0.0)
            val timeLabel=if(time>0&&time.isFinite()) java.text.SimpleDateFormat("HH:mm",java.util.Locale.getDefault()).apply{timeZone=java.util.TimeZone.getTimeZone("Europe/Moscow")}.format(java.util.Date((time*1000).toLong()))+(if(!m.isNull("edited"))" · изм." else "")+(if(m.optBoolean("failed"))" · Не отправлено" else if(m.optBoolean("pending"))(if(m.str("client_key")==sendingKey)" · Отправка" else " · В очереди") else "") else ""
            val dayFormat=java.text.SimpleDateFormat("dd MMMM yyyy",java.util.Locale("ru")).apply{timeZone=java.util.TimeZone.getTimeZone("Europe/Moscow")}
            val day=if(time>0&&time.isFinite())dayFormat.format(java.util.Date((time*1000).toLong())) else ""
            val previousTime=previous?.optDouble("created",0.0)?:0.0
            val previousDay=if(previousTime>0&&previousTime.isFinite())dayFormat.format(java.util.Date((previousTime*1000).toLong())) else ""
            if(day.isNotEmpty()&&day!=previousDay)Box(Modifier.fillMaxWidth().padding(vertical=5.dp),contentAlignment=Alignment.Center){Surface(shape=RoundedCornerShape(14.dp),color=MaterialTheme.colorScheme.surfaceVariant.copy(alpha=.85f)){Text(day,Modifier.padding(horizontal=12.dp,vertical=4.dp),fontSize=11.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)}}
            val joinedTop=grouped(previous)&&day==previousDay
            val joinedBottom=grouped(following)
            val shape=RoundedCornerShape(topStart=if(!own&&joinedTop)4.dp else 14.dp,topEnd=if(own&&joinedTop)4.dp else 14.dp,bottomStart=if(!own) (if(joinedBottom)4.dp else 3.dp) else 14.dp,bottomEnd=if(own) (if(joinedBottom)4.dp else 3.dp) else 14.dp)
            BoxWithConstraints(Modifier.fillMaxWidth()){
            val bubbleMax=(maxWidth * if(GoldVoiceApi.isVoice(m)) .82f else if(own) .78f else .74f).coerceAtMost(if(GoldVoiceApi.isVoice(m)) 300.dp else 380.dp)
            Row(Modifier.fillMaxWidth().then(scmReveal(m.optLong("id"),4f)).background(if(m.optLong("id")==highlightedReply)GoldLight.copy(alpha=.30f) else if(m.optLong("id") in selection)MaterialTheme.colorScheme.primary.copy(alpha=.14f) else Color.Transparent),horizontalArrangement=if(own)Arrangement.End else Arrangement.Start,verticalAlignment=Alignment.Top){
                if(selection.isNotEmpty()&&m.optLong("id")>0)Checkbox(checked=m.optLong("id") in selection,onCheckedChange={toggleSelection(m.optLong("id"))},modifier=Modifier.size(36.dp))
                if(!own&&!GoldVoiceApi.isVoice(m)){if(!joinedBottom)Box(Modifier.clickable(enabled=m.optLong("uid")>0){publicProfile=m}){GoldAvatar(token,m.str("avatar_version"),m.optLong("uid"),id,28.dp)} else Spacer(Modifier.width(28.dp));Spacer(Modifier.width(5.dp))}
                GoldMessageGesture(enabled=selection.isEmpty()&&!busy&&!m.optBoolean("pending")&&m.optLong("id")>0,onMenu={selected=m},onReply={startReply(m)},modifier=Modifier.widthIn(max=bubbleMax)){
                Surface((if(GoldVoiceApi.isVoice(m))Modifier.width(bubbleMax) else Modifier.width(IntrinsicSize.Max)),shape=shape,color=Color.Transparent,contentColor=if(id=="scm"&&(paletteHue>=0f||tuning.brightness>=0f))scmTunedInk(tuning) else MaterialTheme.colorScheme.onSurface){
                    Column((if(chatStyle==ScmStyle.LIQUID_GLASS)Modifier.then(scmGlassSurface()).background(if(own)Color(0x334CA98A)else Color(0x223C657A)).border(.75.dp,Color.White.copy(alpha=.28f),shape) else if(id=="scm"&&(paletteHue>=0f||tuning.brightness>=0f))Modifier.background(scmTunedFill(paletteHue,contour,own,m.optLong("uid"),tuning)) else if(id=="scm"&&contour==9)Modifier.background(androidx.compose.ui.graphics.Brush.verticalGradient(if(own)listOf(Color(0xFF542B3B),Color(0xFF281923)) else listOf(Color(0xFF235C48),Color(0xFF0A2624)))) else if(id=="scm"&&contour>0)Modifier.background(scmThemeBrush(contour,own,m.optLong("uid"))) else Modifier.background(chatBubbleFill(own))).then(if(id=="scm"&&contour==9)Modifier.scmWinterOrnament(m.optLong("id"),animationMode){winterPhase.floatValue} else if(id=="scm"&&contour>0)Modifier.scmThemeOrnament(contour) else Modifier).padding(horizontal=8.dp,vertical=3.dp),verticalArrangement=Arrangement.spacedBy(1.dp)){
                        if(!own&&!joinedTop)Box(Modifier.clickable(enabled=m.optLong("uid")>0){publicProfile=m}){GoldMessageHeader(own,m.str("nickname"),m.str("current_role"),m.optBoolean("online"),textSize)}
                        if(!m.isNull("reply_to")){
                            val target=messages.firstOrNull{it.optLong("id")==m.optLong("reply_to")}
                            GoldChatQuote(target?.str("nickname")?.ifBlank{"Участник"}?:"Ответ",target?.str("body")?:"Сообщение №${m.optLong("reply_to")}",Modifier.fillMaxWidth().clickable{
                                val targetId=m.optLong("reply_to")
                                if(displayMessages.any{it.optLong("id")==targetId}){
                                    highlightedReply=0L;quoteJump=targetId
                                }else if(targetId>0L&&targetId<Long.MAX_VALUE){
                                    highlightedReply=0L;quoteJump=targetId
                                    search="";searchOpen=false;query="";before=targetId+1L
                                }
                            })
                        }
                        if(GoldVoiceApi.isVoice(m)){
                            val active=playingVoice==m.optLong("id")
                            val duration=m.optInt("voice_duration_ms").coerceAtLeast(1)
                            val position=if(active)playbackPosition.coerceIn(0,duration) else 0
                            Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically){
                                
                                IconButton(enabled=foreground&&!voiceRecording,onClick={playVoice(m.optLong("id"))},modifier=Modifier.size(44.dp)){
                                    Box(Modifier.size(36.dp).background((customInk?:GoldLight).copy(alpha=.22f),RoundedCornerShape(50)),contentAlignment=Alignment.Center){Icon(painterResource(if(active&&!playbackPaused)R.drawable.ic_scm_voice_pause else R.drawable.ic_scm_voice_play),if(active&&!playbackPaused)"Пауза" else "Воспроизвести",Modifier.size(22.dp),tint=customInk?:GoldLight)}
                                }
                                Column(Modifier.weight(1f),verticalArrangement=Arrangement.Center){
                                    val actualPeaks=voicePeaks[m.optLong("id")]
                                    val peaks=actualPeaks?.takeIf{it.isNotEmpty()} ?: List(40){0f}
                                    run {
                                        val ink=customInk?:GoldLight
                                        val seekEnabled=active&&playbackDuration>0
                                        Box(Modifier.fillMaxWidth().height(24.dp).semantics{
                                            contentDescription="Звуковая волна"
                                            if(seekEnabled){
                                                progressBarRangeInfo=androidx.compose.ui.semantics.ProgressBarRangeInfo(position.toFloat(),0f..duration.toFloat())
                                                setProgress{value->playbackPosition=value.toInt().coerceIn(0,duration);voicePlayer.seek(playbackPosition);true}
                                            }
                                        }.pointerInput(m.optLong("id"),seekEnabled,duration){
                                            if(seekEnabled) detectTapGestures{offset->
                                                playbackPosition=(offset.x/size.width.coerceAtLeast(1)*duration).toInt().coerceIn(0,duration)
                                                voicePlayer.seek(playbackPosition)
                                            }
                                        }.pointerInput(m.optLong("id"),seekEnabled,duration){
                                            if(seekEnabled) detectHorizontalDragGestures{change,_->
                                                change.consume()
                                                playbackPosition=(change.position.x/size.width.coerceAtLeast(1)*duration).toInt().coerceIn(0,duration)
                                                voicePlayer.seek(playbackPosition)
                                            }
                                        },contentAlignment=Alignment.Center){
                                            androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(18.dp)){
                                                val count=(size.width/3.5.dp.toPx()).toInt().coerceIn(1,peaks.size)
                                                val step=size.width/count
                                                List(count){i->val start=i*peaks.size/count;val end=(i+1)*peaks.size/count;peaks.subList(start,end).maxOrNull()?:0f}.forEachIndexed{i,p->val h=size.height*(.08f+.92f*kotlin.math.sqrt(p));drawLine(if(active&&i.toFloat()/count<position.toFloat()/duration)ink else ink.copy(alpha=.42f),Offset((i+.5f)*step,(size.height-h)/2),Offset((i+.5f)*step,(size.height+h)/2),strokeWidth=minOf(2.dp.toPx(),step*.65f),cap=androidx.compose.ui.graphics.StrokeCap.Round)}
                                                
                                            }
                                        }
                                    }
                                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                                        Text(if(active)"%d:%02d / %d:%02d".format(position/60000,position/1000%60,duration/60000,duration/1000%60) else "%d:%02d".format(duration/60000,duration/1000%60),color=customInk?:GoldLight,fontSize=10.sp,maxLines=1)
                                        if(!m.optBoolean("pending")&&!m.optBoolean("failed"))Text(timeLabel,color=customInk?:MaterialTheme.colorScheme.onSurfaceVariant,fontSize=10.sp,maxLines=1)
                                    }
                                }
                                if(!active){Spacer(Modifier.width(4.dp));Box(Modifier.clickable(enabled=!own&&m.optLong("uid")>0){publicProfile=m}){GoldAvatar(token,m.str("avatar_version"),m.optLong("uid"),id,32.dp)}}
                                if(active)TextButton(enabled=active,onClick={val speed=when(playbackSpeed){1f->1.5f;1.5f->2f;else->1f};try{voicePlayer.changeSpeed(speed);playbackSpeed=speed}catch(e:Exception){error="Не удалось изменить скорость"}},modifier=Modifier.width(44.dp),contentPadding=PaddingValues(0.dp)){Text(if(active)"${playbackSpeed}×" else "1×",fontSize=12.sp,maxLines=1,softWrap=false)}
                            }
                        }else {
                            val bodyText=m.str("body")
                            val matchColor=MaterialTheme.colorScheme.secondary.copy(alpha=.30f)
                            val marked=buildAnnotatedString{var cursor=0;val needle=query.trim();if(needle.isNotEmpty()){while(cursor<bodyText.length){val hit=bodyText.indexOf(needle,cursor,ignoreCase=true);if(hit<0)break;append(bodyText.substring(cursor,hit));withStyle(SpanStyle(background=matchColor)){append(bodyText.substring(hit,hit+needle.length))};cursor=hit+needle.length}};append(bodyText.substring(cursor))}
                            Text(marked,style=MaterialTheme.typography.bodyMedium,fontSize=textSize.sp,lineHeight=(textSize*1.24f).sp)
                        }
                        m.optJSONObject("reactions")?.takeIf{it.length()>0}?.let{r->r.keys().asSequence().toList().chunked(3).forEach{group->Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){group.forEach{emoji->Surface(shape=RoundedCornerShape(8.dp),color=MaterialTheme.colorScheme.surface,contentColor=MaterialTheme.colorScheme.secondary){Text("$emoji ${r.optInt(emoji)}",Modifier.padding(horizontal=6.dp,vertical=3.dp),style=MaterialTheme.typography.labelSmall)}}}}}
                        if(!GoldVoiceApi.isVoice(m)||m.optBoolean("failed")||m.optBoolean("pending")){if(timeLabel.isNotEmpty())Text(timeLabel,Modifier.align(Alignment.End),style=MaterialTheme.typography.labelSmall,color=customInk?:MaterialTheme.colorScheme.onSurfaceVariant,fontSize=(textSize*.75f).coerceIn(10f,16f).sp)}
                        if(m.optBoolean("failed")){
                            Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                                if(!m.optBoolean("expired"))TextButton(onClick={saveOutbox(outbox.map{if(it.str("client_key")==m.str("client_key"))JSONObject(it.toString()).apply{remove("failed")} else it})}){Text(scmTr("Повторить"))}
                                TextButton(onClick={saveOutbox(outbox.filter{it.str("client_key")!=m.str("client_key")})}){Text(scmTr("Убрать"))}
                            }
                        }
                    }
                }
                }
            }
        }
    }
    }
    if(replyTargets.isNotEmpty()){
        Surface(onClick={quoteJump=replyTargets.first()},modifier=Modifier.align(Alignment.BottomEnd).padding(end=10.dp,bottom=60.dp).size(48.dp),shape=androidx.compose.foundation.shape.CircleShape,color=MaterialTheme.colorScheme.surfaceVariant,contentColor=MaterialTheme.colorScheme.secondary,shadowElevation=4.dp){
            Box(contentAlignment=Alignment.Center){
                Column(horizontalAlignment=Alignment.CenterHorizontally){
                    Text("♥",fontSize=19.sp,modifier=Modifier.semantics{contentDescription="Непросмотренные ответы"})
                    Text(replyTargets.size.toString(),fontSize=11.sp)
                }
            }
        }
    }
    if(query.isBlank()&&before==0L&&displayMessages.isNotEmpty()&&list.canScrollForward){
        Surface(onClick={scope.launch{list.scrollToItem(displayMessages.lastIndex)}},
            modifier=Modifier.align(Alignment.BottomEnd).padding(end=10.dp,bottom=8.dp).size(44.dp),
            shape=androidx.compose.foundation.shape.CircleShape,color=Color(0xFF12372B),
            contentColor=GoldLight,border=androidx.compose.foundation.BorderStroke(1.dp,GoldLight.copy(alpha=.8f)),shadowElevation=4.dp){
            Box(contentAlignment=Alignment.Center){
                androidx.compose.foundation.Canvas(Modifier.size(18.dp).then(Modifier.semantics{contentDescription="К последнему сообщению"})){
                    val w=size.width;val h=size.height;val stroke=2.dp.toPx()
                    drawLine(GoldLight,androidx.compose.ui.geometry.Offset(w*.5f,h*.12f),androidx.compose.ui.geometry.Offset(w*.5f,h*.84f),strokeWidth=stroke,cap=androidx.compose.ui.graphics.StrokeCap.Round)
                    drawLine(GoldLight,androidx.compose.ui.geometry.Offset(w*.18f,h*.52f),androidx.compose.ui.geometry.Offset(w*.5f,h*.84f),strokeWidth=stroke,cap=androidx.compose.ui.graphics.StrokeCap.Round)
                    drawLine(GoldLight,androidx.compose.ui.geometry.Offset(w*.82f,h*.52f),androidx.compose.ui.geometry.Offset(w*.5f,h*.84f),strokeWidth=stroke,cap=androidx.compose.ui.graphics.StrokeCap.Round)
                }
            }
        }
    }
    }
    (reply?:edit)?.let{m->
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant,RoundedCornerShape(10.dp)).padding(horizontal=5.dp,vertical=2.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
            ScmGlyph(if(edit!=null)R.drawable.ic_scm_edit else R.drawable.ic_scm_reply,Modifier.size(21.dp))
            GoldChatQuote(if(edit!=null)"Редактирование" else "Ответ: "+m.str("nickname").ifBlank{"Участник"},m.str("body"),Modifier.weight(1f))
            IconButton(onClick={if(edit!=null)input="";reply=null;edit=null},modifier=Modifier.size(44.dp)){Icon(painterResource(R.drawable.ic_scm_close_small),"Отменить ответ",Modifier.size(19.dp),tint=MaterialTheme.colorScheme.secondary)}
        }
    }
    if(outbox.size>=GoldChatOutbox.LIMIT)Text(scmTr("Очередь заполнена. Дождитесь отправки или удалите неотправленные сообщения."),style=MaterialTheme.typography.bodySmall)
    fun sendVoiceDraft(){
        val draft=voiceDraft?:return
        if(voiceSending)return
        stopVoice()
        voiceSending=true
        scope.launch{
            try{
                val result=GoldVoiceApi.send(token,id,draft.audio,draft.durationMs,voiceKey,voiceReply)
                require(result.optLong("id")>0)
                if(!result.optBoolean("cleared"))kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){runCatching{GoldVoiceStore.write(ctx,uid,id,result.optLong("id"),draft.audio,voiceGeneration)}}
                voiceDraft=null;voiceKey="";reply=null
                try{reload()}catch(e:CancellationException){throw e}catch(e:Exception){error="Голосовое отправлено. Не удалось обновить чат"}
            }catch(e:CancellationException){throw e}
            catch(e:Exception){error=goldError(e)}
            finally{voiceSending=false}
        }
    }
    val startGesture by rememberUpdatedState(newValue={
        if(androidx.core.content.ContextCompat.checkSelfPermission(ctx,android.Manifest.permission.RECORD_AUDIO)==android.content.pm.PackageManager.PERMISSION_GRANTED)beginVoice()
        else voicePermission.launch(android.Manifest.permission.RECORD_AUDIO)
    })
    val cancelGesture by rememberUpdatedState(newValue={voiceRecorder.close();voiceRecording=false;voiceLocked=false;voicePaused=false})
    val lockGesture by rememberUpdatedState(newValue={if(voiceRecording)voiceLocked=true})
    val releaseGesture by rememberUpdatedState(newValue={if(voiceRecording&&!voiceLocked){finishVoice();sendVoiceDraft()}})
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Box(Modifier.weight(1f)){
            when{
                voiceRecording->Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal=10.dp,vertical=3.dp)){
                    Row(Modifier.fillMaxWidth().heightIn(min=38.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
                        Text("●",color=if(voicePaused)GoldLight else Color(0xFFE56B70))
                        Text("%d:%02d".format(voiceSeconds/60,voiceSeconds%60),color=MaterialTheme.colorScheme.onSurface,maxLines=1)
                        androidx.compose.foundation.Canvas(Modifier.weight(1f).height(22.dp)){
                            val step=size.width/voiceWave.size
                            voiceWave.forEachIndexed{i,a->
                                val h=(size.height*(.10f+.90f*kotlin.math.sqrt(a))).coerceAtMost(size.height)
                                drawLine(GoldLight.copy(alpha=if(voicePaused).45f else .9f),androidx.compose.ui.geometry.Offset((i+.5f)*step,(size.height-h)/2),androidx.compose.ui.geometry.Offset((i+.5f)*step,(size.height+h)/2),strokeWidth=minOf(2.dp.toPx(),step*.55f),cap=androidx.compose.ui.graphics.StrokeCap.Round)
                            }
                        }
                    }
                    if(voiceLocked){
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){
                            IconButton(onClick={cancelGesture()},modifier=Modifier.size(44.dp)){Icon(painterResource(R.drawable.ic_scm_delete),"Удалить запись",Modifier.size(22.dp))}
                            IconButton(onClick={try{if(voicePaused)voiceRecorder.resume() else voiceRecorder.pause();voicePaused=!voicePaused}catch(e:Exception){error="Не удалось изменить запись"}},modifier=Modifier.size(44.dp)){Icon(painterResource(if(voicePaused)R.drawable.ic_scm_voice_play else R.drawable.ic_scm_voice_pause),if(voicePaused)"Продолжить" else "Пауза",Modifier.size(22.dp))}
                            IconButton(onClick={finishVoice()},modifier=Modifier.size(44.dp)){Icon(painterResource(R.drawable.ic_scm_voice_stop),"Завершить запись",Modifier.size(22.dp))}
                        }
                    }else Text("← Отмена   ↑ Фиксация",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=1)
                }
                voiceDraft!=null->Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically){
                    Text("%d:%02d".format(voiceDraft!!.durationMs/60000,voiceDraft!!.durationMs/1000%60),Modifier.weight(1f),maxLines=1)
                    TextButton(enabled=!voiceSending,onClick={if(previewVoice){voicePlayer.close();previewVoice=false}else{val draft=voiceDraft;if(draft!=null){stopVoice();try{previewVoice=true;voicePlayer.play(draft.audio,{previewVoice=false},{previewVoice=false;error="Не удалось прослушать запись"})}catch(e:Exception){previewVoice=false;error="Не удалось прослушать запись"}}}}){Icon(painterResource(if(previewVoice)R.drawable.ic_scm_voice_stop else R.drawable.ic_scm_voice_play),"Прослушать",Modifier.size(24.dp))}
                    IconButton(enabled=!voiceSending,onClick={voicePlayer.close();previewVoice=false;voiceDraft=null;voiceKey=""},modifier=Modifier.size(44.dp)){Icon(painterResource(R.drawable.ic_scm_delete),"Удалить запись",Modifier.size(22.dp))}
                    IconButton(enabled=!voiceSending,onClick={sendVoiceDraft()},modifier=Modifier.size(48.dp).then(if(chatStyle==ScmStyle.LIQUID_GLASS)Modifier.clip(RoundedCornerShape(24.dp)).then(scmGlassSurface()).border(1.dp,Color.White.copy(alpha=.4f),RoundedCornerShape(24.dp)) else Modifier.background(Color(0xFF176044),RoundedCornerShape(24.dp))).testTag("chat_voice_send")){GoldChatSendGlyph(!voiceSending)}
                }
                else->BasicTextField(
                    value=input,onValueChange={input=it.take(2000)},
                    modifier=Modifier.fillMaxWidth().focusRequester(composerFocus).testTag("chat_input"),
                    textStyle=MaterialTheme.typography.bodyMedium.copy(color=MaterialTheme.colorScheme.onSurface,fontSize=textSize.sp),
                    cursorBrush=SolidColor(GoldLight),maxLines=if(compactHeight)2 else 4,
                    decorationBox={inner->
                        Box(Modifier.fillMaxWidth().animateContentSize().heightIn(min=44.dp).then(if(chatStyle==ScmStyle.LIQUID_GLASS)Modifier.clip(RoundedCornerShape(24.dp)).then(scmGlassSurface()).border(1.dp,Color.White.copy(alpha=.38f),RoundedCornerShape(24.dp)) else Modifier.background(MaterialTheme.colorScheme.surfaceVariant,RoundedCornerShape(24.dp)).border(1.dp,GoldLight.copy(alpha=.55f),RoundedCornerShape(24.dp))).padding(horizontal=14.dp,vertical=12.dp),contentAlignment=Alignment.CenterStart){
                            if(input.isEmpty())Text(scmTr("Сообщение…"),color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=textSize.sp)
                            inner()
                        }
                    }
                )
            }
        }
        if(!voiceRecording&&voiceDraft==null&&(input.isNotBlank()||edit!=null)){
            val canSend=uid>0&&input.isNotBlank()&&(if(edit!=null)!busy else outbox.size<GoldChatOutbox.LIMIT)
            IconButton(enabled=canSend,onClick={
                val p=body("body" to input.trim());val a=if(edit!=null){p.put("id",edit!!.optLong("id"));"edit"}else{reply?.let{p.put("reply_to",it.optLong("id"))};"send"};if(a=="send")enqueueSend(p)else scope.launch{action(a,p)}
            },modifier=Modifier.size(48.dp).then(if(chatStyle==ScmStyle.LIQUID_GLASS)Modifier.clip(RoundedCornerShape(24.dp)).then(scmGlassSurface()).border(1.dp,Color.White.copy(alpha=.4f),RoundedCornerShape(24.dp)) else Modifier.background(Color(0xFF176044),RoundedCornerShape(24.dp))).testTag("chat_send")){
                GoldChatSendGlyph(canSend)
            }
        }else if(foreground&&uid>0&&edit==null&&input.isBlank()&&voiceDraft==null&&!voiceLocked){
            Box(Modifier.size(48.dp).then(if(chatStyle==ScmStyle.LIQUID_GLASS)Modifier.clip(RoundedCornerShape(24.dp)).then(scmGlassSurface()).border(1.dp,Color.White.copy(alpha=.4f),RoundedCornerShape(24.dp)) else Modifier.background(Color(0xFF176044),RoundedCornerShape(24.dp)))
                .semantics{contentDescription="Удерживайте для записи голосового"}
                .pointerInput(id,uid){
                    awaitEachGesture{
                        val down=awaitFirstDown(requireUnconsumed=false)
                        down.consume()
                        startGesture()
                        var locked=false
                        var cancelled=false
                        var released=false
                        try{
                            do{
                                val event=awaitPointerEvent()
                                val change=event.changes.firstOrNull{it.id==down.id}?:break
                                if(change.isConsumed){cancelGesture();cancelled=true;break}
                                val offset=change.position-down.position
                                if(!locked&&!cancelled&&offset.x < -80.dp.toPx()){cancelGesture();cancelled=true}
                                else if(!locked&&!cancelled&&offset.y < -80.dp.toPx()){lockGesture();locked=true}
                                released=!change.pressed
                                change.consume()
                            }while(change.pressed)
                            if(released&&!locked&&!cancelled)releaseGesture()
                        }finally{if(!locked&&!cancelled)cancelGesture()}
                    }
                },contentAlignment=Alignment.Center){
                Icon(painterResource(R.drawable.ic_scm_voice_mic),null,Modifier.size(26.dp),tint=GoldLight)
            }
        }
    }
    selected?.let{m->
        val mid=m.optLong("id");val own=m.optLong("uid")==uid
        GoldMessageMenu(m,own,isStaffRole(role),pinned==mid,busy,serverNow=System.currentTimeMillis()/1000.0+serverOffset,
            dismiss={selected=null},
            react={emoji->selected=null;scope.launch{action("reaction",body("id" to mid,"emoji" to emoji,"add" to true))}},
            choose={choice->
                selected=null
                when(choice){
                    "select"->{toggleSelection(mid);keyboard?.hide()}
                    "reply"->startReply(m)
                    "edit"->{edit=m;reply=null;input=m.str("body");composerFocus.requestFocus();keyboard?.show()}
                    "delete"->confirm="delete" to body("id" to mid)
                    "pin"->scope.launch{action("pin",body("id" to mid))}
                    "mute"->confirm="mute" to body("uid" to m.optLong("uid"),"seconds" to 1800)
                    "unmute"->scope.launch{action("mute",body("uid" to m.optLong("uid"),"seconds" to 0))}
                }
            })
    }
    confirm?.let{(a,p)->ScmDialog(onDismissRequest={confirm=null},title={Text(when(a){"delete_many"->"Удалить выбранные сообщения?";"clear"->"Очистить весь выбранный чат?";"delete_room"->"Удалить комнату навсегда?";"archive"->"Скрыть комнату для всех?";else->"Подтвердите действие"})},text={Text(if(a=="delete_room")"Сообщения, реакции и участники комнаты будут удалены. Восстановление из приложения невозможно." else "Действие будет применено на сервере к этой комнате.")},confirmButton={ScmButton({confirm=null;scope.launch{action(a,p)}}){Text(scmTr("Подтвердить"))}},dismissButton={TextButton(onClick={confirm=null}){Text(scmTr("Отмена"))}})}
    if(moderation&&isStaffRole(role))ScmDialog(onDismissRequest={moderation=false},title={Text(scmTr("Модерация чата"))},text={
        Column(Modifier.fillMaxWidth().heightIn(max=420.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()),verticalArrangement=Arrangement.spacedBy(7.dp)){
            ScmTabStrip(listOf("Сообщения","Участники","Журнал"),moderationTab){tab->moderationTab=tab;if(tab==2){audit=null;scope.launch{try{audit=goldAction(token,"chat","audit",body()).rows("audit")}catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}}}}
            when(moderationTab){
                0->{ScmActionTile("Очистить чат","Удалить все сообщения комнаты",R.drawable.ic_scm_broom,!busy){moderation=false;confirm="clear" to body("confirm" to true)}
                    Text(scmTr("Выберите сообщение для удаления или закрепления"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    messages.takeLast(30).asReversed().forEach{m->ScmActionTile(m.str("nickname"),m.str("body").take(80),R.drawable.ic_scm_chat,!busy){moderation=false;selected=m}}
                }
                1->{Text(scmTr("Авторы загруженных сообщений"),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.secondary)
                    messages.filter{it.optLong("uid")>0}.distinctBy{it.optLong("uid")}.forEach{m->ScmActionTile(m.str("nickname"),"Мут и действия с сообщением",R.drawable.ic_scm_mute,!busy){moderation=false;selected=m}}
                }
                2->{val rows=audit
                    if(rows==null)Text(scmTr("Загрузка журнала…"))else if(rows.isEmpty())Text(scmTr("Записей нет"))
                    rows.orEmpty().forEach{r->ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                        val name=when(r.str("action")){"auto_clear"->"Автоматическая очистка";"clear"->"Очистка чата";"mute"->"Мут";"unmute"->"Снятие мута";"delete"->"Удаление";"pin"->"Закрепление";else->r.str("action")}
                        Text(name,color=MaterialTheme.colorScheme.secondary);Text(scmTr("Администратор: ")+"${r.optLong("actor")}",style=MaterialTheme.typography.bodySmall);if(!r.isNull("target"))Text(scmTr("Объект: ")+"${r.optLong("target")}",style=MaterialTheme.typography.bodySmall)
                        val stamp=r.optDouble("created",0.0);if(stamp>0&&stamp.isFinite())Text(java.text.SimpleDateFormat("dd.MM.yyyy HH:mm",java.util.Locale.getDefault()).apply{timeZone=java.util.TimeZone.getTimeZone("Europe/Moscow")}.format(java.util.Date((stamp*1000).toLong())),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }}}
                }
            }
        }
    },confirmButton={TextButton(onClick={moderation=false}){Text(scmTr("Закрыть"))}})
    if(manage){var name by remember{mutableStateOf(room.str("title"))};var desc by remember{mutableStateOf(room.str("description"))};var member by remember{mutableStateOf("")};ScmDialog(onDismissRequest={manage=false},title={Text(scmTr("Настройки комнаты"))},text={Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())){if(role=="superadmin"){OutlinedTextField(name,{name=it.take(100)},label={Text(scmTr("Название"))});TextButton(onClick={scope.launch{action("rename",body("title" to name))}}){Text(scmTr("Сохранить название"))};OutlinedTextField(desc,{desc=it.take(500)},label={Text(scmTr("Описание"))});TextButton(onClick={scope.launch{action("room_details",body("description" to desc))}}){Text(scmTr("Сохранить описание"))};OutlinedTextField(member,{member=it},label={Text(scmTr("Telegram ID участника"))});Row{TextButton(enabled=member.toLongOrNull()!=null,onClick={scope.launch{action("members",body("uid" to member.toLong(),"add" to true))}}){Text(scmTr("Добавить"))};TextButton(enabled=member.toLongOrNull()!=null,onClick={scope.launch{action("members",body("uid" to member.toLong(),"add" to false))}}){Text(scmTr("Исключить"))}};TextButton(onClick={manage=false;confirm="archive" to body()}){Text(scmTr("Скрыть комнату"))}};TextButton(onClick={manage=false;confirm="delete_room" to body("confirm" to true)}){Text(scmTr("Удалить комнату"),color=MaterialTheme.colorScheme.error)}}},confirmButton={TextButton(onClick={manage=false}){Text(scmTr("Закрыть"))}})}
}

private fun scmPaletteColor(hue:Float,own:Boolean,sender:Long):Color =
    Color.hsv((hue.coerceIn(0f,359f)+if(own)0f else (sender%7).toFloat()*4f+12f)%360f,.55f,if(own).38f else .27f)

@Composable private fun ScmChatPaletteDialog(initial:Float,onDismiss:()->Unit,onApply:(Float)->Unit){
    var hue by remember{mutableFloatStateOf(if(initial>=0f)initial.coerceIn(0f,359f) else 145f)}
    ScmDialog(onDismissRequest=onDismiss,title={Text("Моя палитра")},text={
        Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
            for(own in listOf(false,true)){
                Box(Modifier.fillMaxWidth(),contentAlignment=if(own)Alignment.CenterEnd else Alignment.CenterStart){
                    Column(Modifier.widthIn(max=240.dp).background(scmPaletteColor(hue,own,17L),RoundedCornerShape(14.dp)).padding(12.dp)){
                        Text(if(own)"Вы" else "SCM Chat",color=Color(0xFFE5CA87),fontSize=12.sp)
                        Text(if(own)"Всем привет!" else "Доброе утро!",color=Color.White)
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(10.dp).background(androidx.compose.ui.graphics.Brush.horizontalGradient((0..6).map{Color.hsv((it*60f).coerceAtMost(359f),.85f,.9f)}),RoundedCornerShape(8.dp)))
            Slider(value=hue,onValueChange={hue=it},valueRange=0f..359f,modifier=Modifier.testTag("chat_palette_hue"))
            TextButton(onClick={onApply(-1f)}){Text("Вернуть цвета темы")}
        }
    },confirmButton={TextButton(onClick={onApply(hue)}){Text("Сохранить")}},dismissButton={TextButton(onClick=onDismiss){Text("Отмена")}})
}

private val scmContourNames=listOf("Классическая","Ледяной кристалл","Императорская","Киберпанк","Морской бриз","Древний свиток","Чёрный бриллиант","Ар-деко","Лунная ночь","Новогодняя сказка","Золотая осень","Сакура","Огненная стихия","Северное сияние","Тропический рай","Лаванда","Галактика","Красный бархат","Изумрудный дракон","Голограмма","Хэллоуин","Весенний сад","Грозовое небо","Жемчужина","SCM Legendary")

private fun scmContourShape(kind:Int,own:Boolean):androidx.compose.ui.graphics.Shape {
    if(kind==0)return RoundedCornerShape(topStart=12.dp,topEnd=12.dp,bottomStart=if(own)12.dp else 4.dp,bottomEnd=if(own)4.dp else 12.dp)
    return androidx.compose.foundation.shape.GenericShape { size,_ ->
        val w=size.width;val h=size.height
        val d=minOf(w*.10f,h*.23f,24f)
        when(kind){
            1->{moveTo(d,0f);lineTo(w-d*2,0f);lineTo(w,d*1.5f);lineTo(w-d*.35f,h-d);lineTo(w-d*1.4f,h);lineTo(d*.6f,h);lineTo(0f,h-d*1.3f);lineTo(0f,d)}
            2->{moveTo(d,0f);lineTo(w-d,0f);quadraticBezierTo(w-d,d,w,d);lineTo(w,h-d);quadraticBezierTo(w-d,h-d,w-d,h);lineTo(d,h);quadraticBezierTo(d,h-d,0f,h-d);lineTo(0f,d);quadraticBezierTo(d,d,d,0f)}
            3->{moveTo(d,0f);lineTo(w,0f);lineTo(w,h-d);lineTo(w-d,h);lineTo(0f,h);lineTo(0f,d)}
            4->{moveTo(d,0f);lineTo(w-d,0f);quadraticBezierTo(w,0f,w,d);lineTo(w,h-d);quadraticBezierTo(w*.75f,h+d*.4f,w*.5f,h-d*.35f);quadraticBezierTo(w*.25f,h-d,0f,h-d*.4f);lineTo(0f,d);quadraticBezierTo(0f,0f,d,0f)}
            5->{moveTo(d,0f);lineTo(w-d,0f);quadraticBezierTo(w,d*.5f,w-d*.35f,d*1.4f);lineTo(w-d*.35f,h-d);quadraticBezierTo(w,h-d*.4f,w-d,h);lineTo(d,h);quadraticBezierTo(0f,h-d*.4f,d*.35f,h-d);lineTo(d*.35f,d*1.4f);quadraticBezierTo(0f,d*.5f,d,0f)}
            6->{moveTo(d*2,0f);lineTo(w-d*2,0f);lineTo(w,h*.5f);lineTo(w-d*2,h);lineTo(d*2,h);lineTo(0f,h*.5f)}
            7->{moveTo(d,0f);lineTo(w-d,0f);lineTo(w-d,d*.5f);lineTo(w,d*.5f);lineTo(w,h-d*.5f);lineTo(w-d,h-d*.5f);lineTo(w-d,h);lineTo(d,h);lineTo(d,h-d*.5f);lineTo(0f,h-d*.5f);lineTo(0f,d*.5f);lineTo(d,d*.5f)}
            in 10..24->{
                val top=if(kind%3==0)d*.45f else 0f
                moveTo(d,top)
                for(i in 1..6){
                    val x=d+(w-2*d)*i/6f
                    val prev=d+(w-2*d)*(i-1)/6f
                    val lift=when(kind%5){0->d*.55f;1->d*.25f;2->0f;3->d*.75f;else->d*.12f}
                    quadraticBezierTo((x+prev)/2,if(i%2==0)top else top+lift,x,top)
                }
                quadraticBezierTo(w,top,w-d*.15f,d)
                lineTo(w-d*.15f,h-d)
                quadraticBezierTo(w,h,w-d,h)
                for(i in 5 downTo 0){
                    val x=d+(w-2*d)*i/6f
                    val prev=d+(w-2*d)*(i+1)/6f
                    quadraticBezierTo((x+prev)/2,h-if(i%2==0)d*.35f else 0f,x,h)
                }
                quadraticBezierTo(0f,h,d*.15f,h-d)
                lineTo(d*.15f,d)
                quadraticBezierTo(0f,top,d,top)
            }
            else->{moveTo(d*2,0f);lineTo(w-d,0f);quadraticBezierTo(w,0f,w,d);lineTo(w,h-d);quadraticBezierTo(w,h,w-d*2,h);lineTo(d,h);quadraticBezierTo(0f,h,0f,h-d);lineTo(0f,d*2);quadraticBezierTo(0f,0f,d*2,0f)}
        }
        close()
    }
}

@Composable private fun ScmContourPicker(initial:Int,onDismiss:()->Unit,onApply:(Int)->Unit){
    var chosen by remember{mutableIntStateOf(initial)}
    ScmDialog(onDismissRequest=onDismiss,title={Text("Художественные формы")},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(scmContourNames[chosen],style=MaterialTheme.typography.titleMedium)
            for(own in listOf(false,true)){
                Box(Modifier.fillMaxWidth(),contentAlignment=if(own)Alignment.CenterEnd else Alignment.CenterStart){
                    val shape=scmContourShape(chosen,own)
                    Surface(shape=shape,color=Color.Transparent,modifier=Modifier.border(1.dp,GoldLight,shape)){
                        Text(if(own)"Всем привет!" else "Доброе утро!",modifier=Modifier.background(scmThemeBrush(chosen,own,17L)).then(if(chosen==9)Modifier.scmWinterOrnament(17L,0){0f} else if(chosen>0)Modifier.scmThemeOrnament(chosen) else Modifier).padding(horizontal=24.dp,vertical=16.dp),color=Color.White)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                TextButton(onClick={chosen=(chosen+scmContourNames.size-1)%scmContourNames.size}){Text("Назад")}
                Text("${chosen+1} / ${scmContourNames.size}",modifier=Modifier.align(Alignment.CenterVertically))
                TextButton(onClick={chosen=(chosen+1)%scmContourNames.size}){Text("Далее")}
            }
        }
    },confirmButton={TextButton(onClick={onApply(chosen)}){Text("Применить")}},dismissButton={TextButton(onClick=onDismiss){Text("Отмена")}})
}

private fun Modifier.scmWinterOrnament(seed:Long,mode:Int,phase:()->Float):Modifier=drawWithContent{
    drawContent()
    val inset=12.dp.toPx()
    if(size.width<=inset*2||size.height<24.dp.toPx())return@drawWithContent
    val y=7.dp.toPx()
    val span=size.width-inset*2
    val count=(span/17.dp.toPx()).toInt().coerceIn(2,22)
    val colors=listOf(Color(0xFFFF7770),Color(0xFF7BFFC2),Color(0xFFFFDA86),Color(0xFF86C9FF),Color(0xFFE2AAFF))
    val time=if(mode==0)0f else phase()
    for(i in 0 until count){
        val x=inset+span*i/(count-1)
        val center=Offset(x,y+1.dp.toPx()*kotlin.math.sin(i*.8f))
        for(k in -2..2){
            drawLine(if(k%2==0)Color(0xFF719A7B) else Color(0xFF315D46),center+Offset(k*1.6.dp.toPx(),3.dp.toPx()),center+Offset(k*2.7.dp.toPx(),-3.dp.toPx()),strokeWidth=.8.dp.toPx())
        }
        val index=((seed%5+5+i)%5).toInt()
        val c=colors[index]
        val period=2.2f+(i*7%11)*.23f
        val wave=(.5f+.5f*kotlin.math.sin(time*6.283185f/period+i*1.7f+index))
        val brightness=when(mode){0->.8f;1->.65f+.35f*wave;else->.35f+.65f*wave}
        drawCircle(c.copy(alpha=.12f*brightness),5.dp.toPx(),center)
        drawCircle(c.copy(alpha=.25f*brightness),3.dp.toPx(),center)
        drawCircle(c.copy(alpha=brightness),1.6.dp.toPx(),center)
        drawCircle(Color.White.copy(alpha=.65f*brightness),.55.dp.toPx(),center-Offset(.4.dp.toPx(),.4.dp.toPx()))
    }
    val corner=Offset(size.width-inset,size.height-7.dp.toPx())
    for(i in 0..2){
        val a=i*1.0471976f
        val v=Offset(kotlin.math.cos(a),kotlin.math.sin(a))*3.dp.toPx()
        drawLine(Color(0xFFB8D5CC).copy(alpha=.65f),corner-v,corner+v,.7.dp.toPx())
    }
}

private val scmThemeHues=listOf(150f,195f,42f,280f,185f,32f,215f,45f,235f,155f,24f,330f,8f,165f,95f,265f,250f,350f,145f,290f,22f,110f,220f,205f,48f)
private fun scmThemeBrush(kind:Int,own:Boolean,sender:Long):androidx.compose.ui.graphics.Brush{
    val hue=(scmThemeHues[kind.coerceIn(0,scmThemeHues.lastIndex)]+if(own)0f else ((sender%7+7)%7).toFloat()*3f)%360f
    return androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.hsv(hue,.56f,if(own).38f else .29f),Color.hsv((hue+12f)%360f,.48f,.12f)))
}
private fun Modifier.scmThemeOrnament(kind:Int):Modifier=drawWithContent{
    drawContent()
    val inset=15.dp.toPx()
    if(size.width<=inset*2||size.height<24.dp.toPx())return@drawWithContent
    val accent=Color.hsv(scmThemeHues[kind.coerceIn(0,scmThemeHues.lastIndex)],.38f,.9f)
    val y=7.dp.toPx()
    val count=((size.width-2*inset)/22.dp.toPx()).toInt().coerceIn(2,18)
    val radius=2.4.dp.toPx()
    for(i in 0 until count){
        val x=inset+(size.width-2*inset)*i/(count-1)
        val p=Offset(x,y)
        when(kind%5){
            0->{drawCircle(accent.copy(alpha=.45f),radius,p);drawCircle(Color.White.copy(alpha=.5f),radius*.35f,p)}
            1->{for(k in 0..2){val a=k*1.0471976f;val v=Offset(kotlin.math.cos(a),kotlin.math.sin(a))*radius;drawLine(accent,p-v,p+v,.7.dp.toPx())}}
            2->{val path=androidx.compose.ui.graphics.Path().apply{moveTo(x,y-radius);lineTo(x+radius,y);lineTo(x,y+radius);lineTo(x-radius,y);close()};drawPath(path,accent.copy(alpha=.65f))}
            3->{drawLine(accent.copy(alpha=.7f),p-Offset(radius,radius),p+Offset(radius,radius),.8.dp.toPx());drawLine(accent.copy(alpha=.7f),p-Offset(radius,-radius),p+Offset(radius,-radius),.8.dp.toPx())}
            else->{for(k in 0..4){val a=k*1.256637f;drawCircle(accent.copy(alpha=.55f),radius*.65f,p+Offset(kotlin.math.cos(a),kotlin.math.sin(a))*radius)}}
        }
    }
    drawLine(accent.copy(alpha=.25f),Offset(inset,size.height-6.dp.toPx()),Offset(size.width-inset,size.height-6.dp.toPx()),.7.dp.toPx())
}

@Composable private fun ScmChatStudio(initial:Int,initialHue:Float,initialTab:Int,favorites:Set<Int>,initialMode:Int,foreground:Boolean,initialTuning:ScmChatTuning,initialDarkness:Float,initialWallpaper:android.graphics.Bitmap?,onDismiss:()->Unit,onFavorites:(Set<Int>)->Unit,onApply:(Int,Float,Int,ScmChatTuning,Float,android.graphics.Bitmap?)->Unit){
    var tab by remember{mutableIntStateOf(1)}
    var darkness by remember{mutableFloatStateOf(initialDarkness)}
    var photo by remember{mutableStateOf(initialWallpaper)}
    var loadingPhoto by remember{mutableStateOf(false)}
    var photoError by remember{mutableStateOf("")}
    var standardIndex by remember{mutableIntStateOf(-1)}
    val standardNames=listOf("Рассвет","День","Закат","Ночь")
    val standardFiles=listOf("dawn.jpg","day.jpg","sunset.jpg","night.jpg")
    val context=LocalContext.current
    val photoScope=rememberCoroutineScope()
    fun chooseStandard(delta:Int){
        if(loadingPhoto)return
        val index=if(standardIndex<0){if(delta<0)standardFiles.lastIndex else 0}else (standardIndex+delta+standardFiles.size)%standardFiles.size
        photoScope.launch{
            loadingPhoto=true;photoError=""
            try{
                val bitmap=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
                    val asset="scm_city_photos/"+standardFiles[index]
                    val bounds=android.graphics.BitmapFactory.Options().apply{inJustDecodeBounds=true}
                    context.assets.open(asset).use{android.graphics.BitmapFactory.decodeStream(it,null,bounds)}
                    require(bounds.outWidth>0&&bounds.outHeight>0)
                    var sample=1
                    while(maxOf(bounds.outWidth,bounds.outHeight)/sample>2048)sample*=2
                    context.assets.open(asset).use{android.graphics.BitmapFactory.decodeStream(it,null,android.graphics.BitmapFactory.Options().apply{inSampleSize=sample})}?:error("Invalid wallpaper")
                }
                photo=bitmap;standardIndex=index
            }catch(e:CancellationException){throw e}catch(e:Exception){photoError="Встроенная фотография недоступна"}finally{loadingPhoto=false}
        }
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->
        if(uri!=null)photoScope.launch{
            loadingPhoto=true;photoError=""
            try{
                photo=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
                    val bounds=android.graphics.BitmapFactory.Options().apply{inJustDecodeBounds=true}
                    context.contentResolver.openInputStream(uri)?.use{android.graphics.BitmapFactory.decodeStream(it,null,bounds)}
                    require(bounds.outWidth>0&&bounds.outHeight>0)
                    var sample=1
                    while(maxOf(bounds.outWidth,bounds.outHeight)/sample>2048)sample*=2
                    val options=android.graphics.BitmapFactory.Options().apply{inSampleSize=sample}
                    context.contentResolver.openInputStream(uri)?.use{android.graphics.BitmapFactory.decodeStream(it,null,options)}?:error("Invalid image")
                }
                standardIndex=-1
            }catch(e:CancellationException){throw e}catch(e:Exception){photoError="Не удалось открыть фотографию"}finally{loadingPhoto=false}
        }
    }
    Dialog(onDismissRequest=onDismiss,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background){
            Column(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    TextButton(onClick=onDismiss){Text("Назад")}
                    Text("Оформление чата",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,color=GoldLight)
                }
                if(tab==1){
                    Column(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp)){
                        Text(if(standardIndex>=0)standardNames[standardIndex] else "Обои чата")
                        Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF0A201B),RoundedCornerShape(20.dp)).pointerInput(standardIndex,loadingPhoto){
                            var drag=0f
                            detectHorizontalDragGestures(onDragStart={drag=0f},onDragEnd={if(drag>65.dp.toPx())chooseStandard(-1) else if(drag< -65.dp.toPx())chooseStandard(1)}){change,amount->change.consume();drag+=amount}
                        }){
                            photo?.let{Image(it.asImageBitmap(),null,Modifier.matchParentSize(),contentScale=ContentScale.Crop)}
                            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha=darkness)))
                            Text("Предпросмотр затемнения",Modifier.align(Alignment.Center).padding(end=56.dp),color=Color.White)
                            Column(Modifier.align(Alignment.CenterEnd).padding(8.dp).width(48.dp),horizontalAlignment=Alignment.CenterHorizontally){
                                Text("Свет",color=Color.White,fontSize=11.sp)
                                Box(Modifier.width(48.dp).height(160.dp),contentAlignment=Alignment.Center){
                                    Slider(value=1f-darkness,onValueChange={darkness=1f-it},valueRange=0f..1f,
                                        modifier=Modifier.layout{measurable,constraints->
                                            val p=measurable.measure(constraints.copy(minWidth=constraints.minHeight,maxWidth=constraints.maxHeight,minHeight=constraints.minWidth,maxHeight=constraints.maxWidth))
                                            layout(p.height,p.width){p.placeRelativeWithLayer((p.height-p.width)/2,(p.width-p.height)/2){rotationZ=-90f}}
                                        }.semantics{contentDescription="Яркость фона чата"})
                                }
                                Text("Тень",color=Color.White,fontSize=11.sp)
                                Text("${((1f-darkness)*100).toInt()}%",color=Color.White,fontSize=11.sp)
                            }
                        }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                            TextButton(onClick={chooseStandard(-1)},enabled=!loadingPhoto){Text("‹")}
                            Text(if(standardIndex>=0)"${standardIndex+1} / ${standardFiles.size}" else "Встроенные фото")
                            TextButton(onClick={chooseStandard(1)},enabled=!loadingPhoto){Text("›")}
                        }
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            Button(onClick={picker.launch("image/*")},enabled=!loadingPhoto){Text("Из галереи")}
                            TextButton(onClick={photo=null;standardIndex=-1},enabled=!loadingPhoto&&photo!=null){Text("Убрать")}
                        }
                        if(loadingPhoto)LinearProgressIndicator(Modifier.fillMaxWidth())
                        if(photoError.isNotBlank())Text(photoError,color=MaterialTheme.colorScheme.error)
                    }
                }
                Button(onClick={onApply(0,-1f,0,ScmChatTuning(),darkness,photo)},enabled=!loadingPhoto,modifier=Modifier.fillMaxWidth()){Text("Применить оформление")}
            }
        }
    }
}

private data class ScmChatTuning(val brightness:Float=-1f,val border:Int=0,val opacity:Float=.65f){
    fun encode()="$brightness,$border,$opacity"
    companion object{
        fun decode(raw:String):ScmChatTuning{
            val p=raw.split(",")
            return ScmChatTuning(p.getOrNull(0)?.toFloatOrNull()?.takeIf{it.isFinite()&&it in 0.12f..0.85f}?:-1f,p.getOrNull(1)?.toIntOrNull()?.coerceIn(0,3)?:0,p.getOrNull(2)?.toFloatOrNull()?.takeIf{it.isFinite()}?.coerceIn(0f,1f)?:.65f)
        }
    }
}
private fun scmTunedFill(hue:Float,kind:Int,own:Boolean,sender:Long,t:ScmChatTuning):Color{
    val base=if(hue>=0f)hue else scmThemeHues[kind.coerceIn(0,scmThemeHues.lastIndex)]
    val h=(base+if(own)0f else ((sender%7+7)%7).toFloat()*4f+12f)%360f
    val v=if(t.brightness<0f).38f else t.brightness
    return Color.hsv(h,if(v>.65f).22f else .55f,(v-if(own)0f else .07f).coerceIn(.1f,.95f))
}
private fun scmTunedInk(t:ScmChatTuning)=if(t.brightness>.65f)Color(0xFF14251E) else Color.White
private fun scmTunedBorder(t:ScmChatTuning,hue:Float,kind:Int):Color=when(t.border){
    1->Color(0xFFD2E1E6)
    2->Color.hsv(if(hue>=0f)hue.coerceIn(0f,359f) else scmThemeHues[kind.coerceIn(0,scmThemeHues.lastIndex)],.65f,.95f)
    3->Color.Transparent
    else->Color(0xFFE0BE73)
}.let{if(t.border==3)it else it.copy(alpha=t.opacity)}


@Composable
private fun GoldChatSendGlyph(enabled:Boolean){
                androidx.compose.foundation.Canvas(Modifier.size(26.dp).semantics{contentDescription="Отправить"}){
                    val p=androidx.compose.ui.graphics.Path().apply{moveTo(size.width*.12f,size.height*.12f);lineTo(size.width*.9f,size.height*.5f);lineTo(size.width*.12f,size.height*.88f);lineTo(size.width*.3f,size.height*.5f);close()}
                    drawPath(p,GoldLight.copy(alpha=if(enabled)1f else .4f),style=androidx.compose.ui.graphics.drawscope.Stroke(width=2.dp.toPx(),join=androidx.compose.ui.graphics.StrokeJoin.Round))
                    drawLine(GoldLight.copy(alpha=if(enabled)1f else .4f),androidx.compose.ui.geometry.Offset(size.width*.3f,size.height*.5f),androidx.compose.ui.geometry.Offset(size.width*.9f,size.height*.5f),strokeWidth=2.dp.toPx())
                }
}
