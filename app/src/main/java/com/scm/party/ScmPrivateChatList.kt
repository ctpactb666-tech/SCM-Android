package com.scm.party

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun ColumnScope.ScmPrivateChatList(context:Context,uid:Long,dialogs:List<ScmPrivateDialog>,failed:Boolean,onCommon:()->Unit,onOpen:(ScmPrivateDialog)->Unit,commonUnread:Int=0,token:String="",foreground:Boolean=true){
    val profileSlots=remember(uid,token){Semaphore(2)}
    val marks=remember(uid,token){mutableStateMapOf<Long,org.json.JSONObject?>()}
    val profiles=remember(uid,token){mutableStateMapOf<Long,ScmPrivateDialog>()}
    val prefs=remember(context,uid){context.getSharedPreferences("scm_private_chat_options_$uid",Context.MODE_PRIVATE)}
    val badges by ScmDirectDelivery.badgeRevision.collectAsState()
    var revision by remember(uid){mutableIntStateOf(0)}
    val scope=rememberCoroutineScope()
    var removed by remember(uid,dialogs){mutableStateOf<Set<java.util.UUID>>(emptySet())}
    var deleting by remember(uid){mutableStateOf<ScmPrivateDialog?>(null)}
    var deleteBusy by remember(uid){mutableStateOf(false)}
    var deleteError by remember(uid){mutableStateOf(false)}
    var directory by remember(uid){mutableStateOf(false)}
    var directorySearch by remember(uid){mutableStateOf(false)}
    var person by remember(uid,token){mutableStateOf<org.json.JSONObject?>(null)}
    var opening by remember(uid){mutableStateOf(false)}
    var openFailed by remember(uid){mutableStateOf(false)}
    var chatQuery by remember(uid){mutableStateOf("")}
    var archive by remember(uid){mutableStateOf(false)}
    var searchOpen by remember(uid){mutableStateOf(false)}
    var menu by remember(uid){mutableStateOf<ScmPrivateDialog?>(null)}
    var muteMenu by remember(uid){mutableStateOf<ScmPrivateDialog?>(null)}
    var previews by remember(uid){mutableStateOf<Map<java.util.UUID,ScmPrivateMessage?>>(emptyMap())}
    var previewError by remember(uid){mutableStateOf(false)}
    LaunchedEffect(uid,dialogs,badges){
        previewError=false
        try{previews=withContext(Dispatchers.IO){
            val history=ScmPrivateHistory(context,uid)
            dialogs.associate{it.room to history.page(it.room,limit=1).firstOrNull()}
        }}catch(e:CancellationException){throw e}catch(_:Exception){previewError=true}
    }
    fun flag(d:ScmPrivateDialog,key:String)=if(key=="unread")ScmDirectDelivery.unread(context,uid,d.room)>0 else prefs.getBoolean("${d.room}:$key",false)
    fun set(d:ScmPrivateDialog,key:String,value:Boolean){
        if(key=="unread"){
            if(value)ScmDirectDelivery.markUnread(context,uid,d.room) else ScmDirectDelivery.seen(context,uid,d.room)
        }else prefs.edit().putBoolean("${d.room}:$key",value).apply()
        revision++
    }
    fun muted(d:ScmPrivateDialog)=prefs.getLong("${d.room}:mute",0L)>System.currentTimeMillis()
    fun mute(d:ScmPrivateDialog,until:Long){prefs.edit().putLong("${d.room}:mute",until).apply();revision++}
    val visible=remember(dialogs,archive,revision,removed,chatQuery,badges){dialogs.filter{it.room !in removed&&flag(it,"archive")==archive&&(it.nickname.contains(chatQuery.trim(),true)||it.tag.contains(chatQuery.trim(),true))}.sortedWith(compareByDescending<ScmPrivateDialog>{flag(it,"pin")}.thenByDescending{it.updatedMillis})}
    BackHandler(archive||directory||searchOpen){
        when{
            directory->{directory=false;directorySearch=false}
            searchOpen->{searchOpen=false;chatQuery=""}
            else->{archive=false;chatQuery=""}
        }
    }
    person?.let{p->
        ScmPublicPerson(token,p,viewer=uid,close={person=null},write={selected->
            if(!opening){
                opening=true
                scope.launch{
                    try{
                        val d=withContext(Dispatchers.IO){
                            ScmPrivateDirectory(context,uid).open(selected.getLong("uid"),selected.str("nickname"),selected.str("tag"),selected.str("avatar_version"))
                        }
                        if(person===p){person=null;directory=false;onOpen(d)}
                    }catch(e:CancellationException){throw e}catch(_:Exception){person=null;openFailed=true}
                    finally{opening=false}
                }
            }
        })
    }
    val dialogRow:@Composable (ScmPrivateDialog)->Unit={original->
        // Only resolve rows currently composed by the lazy list. Cached photos
        // remain available immediately, including while offline.
        val d=profiles[original.peer]?.takeIf{it.room==original.room}?.copy(updatedMillis=original.updatedMillis)?:original
        LaunchedEffect(token,original.room,foreground){
            if(!foreground||token.isBlank())return@LaunchedEffect
            try{
                val p=profileSlots.withPermit{
                    goldAction(token,"chat","user_profile",json("room" to "scm","uid" to original.peer,"compact" to true))
                }
                check(p.optLong("uid")==original.peer)
                marks[original.peer]=p.optJSONObject("mark")
                val version=p.str("avatar_version")
                profiles[original.peer]=original.copy(avatarVersion=version,
                    nickname=p.str("nickname").ifBlank{original.nickname},tag=p.str("tag").ifBlank{original.tag})
                if(version!=original.avatarVersion)withContext(Dispatchers.IO){
                    if(goldVault(context).read()==token)ScmPrivateDirectory(context,uid).setAvatar(original.room,original.peer,version)
                }
            }catch(e:CancellationException){throw e}catch(_:Exception){/* Local history remains usable. */}
        }
        ScmLocalDialogRow(d,previews[d.room],uid,flag(d,"pin"),muted(d),ScmDirectDelivery.unread(context,uid,d.room),
            {if(flag(d,"unread"))set(d,"unread",false);onOpen(d)},{menu=d},{person=d.person()},token,marks[d.peer])
    }
    if(openFailed)Text(scmTr("Не удалось открыть переписку"),color=MaterialTheme.colorScheme.error)
    if(directory){
        ScmPeople(token,dialogs.filter{it.room !in removed},{directory=false},select={selected->
            if(!opening){
                opening=true
                scope.launch{
                    try{
                        val d=withContext(Dispatchers.IO){ScmPrivateDirectory(context,uid).open(selected.getLong("uid"),selected.str("nickname"),selected.str("tag"),selected.str("avatar_version"))}
                        directory=false;onOpen(d)
                    }catch(e:CancellationException){throw e}catch(_:Exception){openFailed=true}
                    finally{opening=false}
                }
            }
        },viewer=uid,openProfile={person=it},heading=if(directorySearch)"Поиск пользователей" else "Новое сообщение")
        return
    }
    Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically){
        Text(scmTr(if(archive)"Архив чатов" else "Чаты"),Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
        if(archive)TextButton(onClick={archive=false;chatQuery=""}){Text(scmTr("Назад"))}
        IconButton(onClick={if(archive){searchOpen=!searchOpen;if(!searchOpen)chatQuery=""}else{openFailed=false;directorySearch=true;directory=true}},modifier=Modifier.testTag("scm_people_search")){Text("⌕",style=MaterialTheme.typography.headlineMedium)}
    }
    val commonTitle=scmTr("Общий чат SCM")
    val mainList=androidx.compose.foundation.lazy.rememberLazyListState()
    val archiveList=androidx.compose.foundation.lazy.rememberLazyListState()
    val searchList=androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(chatQuery,archive){if(chatQuery.isNotBlank())searchList.scrollToItem(0)}
    if(searchOpen)OutlinedTextField(chatQuery,{chatQuery=it.take(100)},Modifier.fillMaxWidth().padding(horizontal=12.dp),singleLine=true,placeholder={Text(scmTr("Поиск чатов"))})
    Box(Modifier.weight(1f).fillMaxWidth()){
        LazyColumn(Modifier.fillMaxSize().then(if(!archive&&!searchOpen&&menu==null&&person==null)LocalChatListSwipe.current else Modifier),state=when{chatQuery.isNotBlank()->searchList;archive->archiveList;else->mainList},contentPadding=PaddingValues(bottom=84.dp)){
            val archived=dialogs.filter{it.room !in removed&&flag(it,"archive")}
            if(!archive&&chatQuery.isBlank())item{
                ScmCompactDialogRow(scmTr("Архив чатов"),if(archived.isEmpty())scmTr("Нет архивированных чатов") else archived.joinToString(", "){it.nickname.ifBlank{"Участник SCM"}},null,"↓",false,false,archived.sumOf{ScmDirectDelivery.unread(context,uid,it.room)},null,{archive=true;chatQuery=""},{archive=true;chatQuery=""})
            }
            if(deleteError)item{Text(scmTr("Не удалось полностью удалить локальную переписку"),color=MaterialTheme.colorScheme.error)}
            if(failed||previewError)item{Text(scmTr("Не удалось прочитать часть локальных данных"),color=MaterialTheme.colorScheme.error)}
            val pinnedCount=if(archive)visible.size else visible.count{flag(it,"pin")}
            items(visible.take(pinnedCount),key={it.room.toString()}){d->
                dialogRow(d)
            }
            if(!archive&&commonTitle.contains(chatQuery.trim(),true))item{
                ScmCompactDialogRow(scmTr("Общий чат SCM"),scmTr("Общение участников SCM Party"),null,"SCM",false,false,commonUnread,null,onCommon,onCommon)
            }
            items(visible.drop(pinnedCount),key={it.room.toString()}){d->
                dialogRow(d)
            }
            if(archive&&visible.isEmpty())item{Text(scmTr("Архив пуст"),Modifier.padding(16.dp),color=MaterialTheme.colorScheme.onSurfaceVariant)}
        }
        if(!archive)FloatingActionButton(
            onClick={openFailed=false;directorySearch=false;directory=true},
            modifier=Modifier.align(Alignment.BottomEnd).padding(end=12.dp,bottom=12.dp),
            shape=CircleShape,containerColor=Color(0xFF0A503F),contentColor=Color(0xFFFFDF93)
        ){
            Box(Modifier.size(58.dp)
                .background(Brush.linearGradient(listOf(Color(0xFF20775B),Color(0xFF054234))),CircleShape)
                .border(1.dp,Brush.linearGradient(listOf(Color(0xFFFFE6A3),Color(0xFF99804C))),CircleShape),
                contentAlignment=Alignment.Center){
                Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_scm_new_dialog),scmTr("Новое сообщение"),Modifier.size(28.dp))
            }
        }
    }
    menu?.let{d->AlertDialog(onDismissRequest={menu=null},title={Text(d.nickname.ifBlank{"Личная переписка"})},text={Column{
        TextButton(onClick={set(d,"pin",!flag(d,"pin"));menu=null}){Text(if(flag(d,"pin"))"Открепить" else "Закрепить")}
        TextButton(onClick={menu=null;if(muted(d))mute(d,0L)else muteMenu=d}){Text(if(muted(d))"Включить звук" else "Отключить звук")}
        TextButton(onClick={set(d,"unread",!flag(d,"unread"));menu=null}){Text(if(flag(d,"unread"))"Отметить прочитанным" else "Отметить непрочитанным")}
        TextButton(onClick={set(d,"archive",!flag(d,"archive"));menu=null}){Text(if(flag(d,"archive"))"Вернуть из архива" else "В архив")}
        TextButton(onClick={menu=null;deleting=d},enabled=!deleteBusy){Text("Удалить чат",color=MaterialTheme.colorScheme.error)}
        var preview by remember(d.room){mutableStateOf(prefs.getBoolean("${d.room}:preview",true))}
        TextButton(onClick={preview=!preview;prefs.edit().putBoolean("${d.room}:preview",preview).apply()}){
            Text(if(preview)"Скрыть имя и текст в уведомлениях" else "Показывать имя и текст")
        }
        Text("Личные сообщения используют отдельный канал уведомлений Android.",style=MaterialTheme.typography.bodySmall)
    }},confirmButton={TextButton(onClick={menu=null}){Text(scmTr("Закрыть"))}})}
    deleting?.let{d->AlertDialog(onDismissRequest={if(!deleteBusy)deleting=null},title={Text("Удалить чат?")},text={Column{
        Text("Удалить переписку и подготовленные вложения на этом устройстве?")
        Text("Копия у собеседника сохранится.",style=MaterialTheme.typography.bodySmall)
    }},confirmButton={TextButton(enabled=!deleteBusy,onClick={deleteBusy=true;deleteError=false;scope.launch{
        try{withContext(Dispatchers.IO){ScmDirectDelivery.remove(context,uid,d.room);ScmDirectDraft(context,uid,d.room).clear();check(ScmPrivateHistory(context,uid).clearRoom(d.room));ScmPrivateDirectory(context,uid).remove(d.room)};removed=removed+d.room;deleting=null}
        catch(e:CancellationException){throw e}catch(_:Exception){deleteError=true}finally{deleteBusy=false}
    }}){Text(scmTr("Удалить"),color=MaterialTheme.colorScheme.error)}},dismissButton={TextButton(enabled=!deleteBusy,onClick={deleting=null}){Text(scmTr("Отмена"))}})}
    muteMenu?.let{d->AlertDialog(onDismissRequest={muteMenu=null},title={Text("Отключить звук")},text={Column{
        listOf("На час" to 3600000L,"На 8 часов" to 28800000L,"На 2 дня" to 172800000L,"Бессрочно" to Long.MAX_VALUE).forEach{(label,duration)->TextButton(onClick={mute(d,if(duration==Long.MAX_VALUE)duration else System.currentTimeMillis()+duration);muteMenu=null}){Text(label)}}
    }},confirmButton={TextButton(onClick={muteMenu=null}){Text(scmTr("Отмена"))}})}
}

@Composable private fun ScmLocalDialogRow(d:ScmPrivateDialog,last:ScmPrivateMessage?,uid:Long,pinned:Boolean,muted:Boolean,unread:Int,onOpen:()->Unit,onMenu:()->Unit,onProfile:()->Unit,token:String,mark:org.json.JSONObject?){
    val title=if(d.nickname.isBlank())scmTr("Участник SCM") else d.nickname
    val context=androidx.compose.ui.platform.LocalContext.current
    val change by scmReceiptUpdates.collectAsState()
    var state by remember(d.room,last?.id,uid){mutableStateOf<String?>(null)}
    LaunchedEffect(d.room,last?.id,change,uid){
        state=if(last!=null && last.sender==uid)withContext(Dispatchers.IO){
            runCatching{ScmPrivateVault(context,uid).get(d.room,scmReceiptSlot(last.id.toString().replace("-","")))?.decodeToString()}.getOrNull()
        }else null
    }
    val initials=title.trim().split(Regex("\\s+")).take(2).mapNotNull{it.firstOrNull()?.uppercaseChar()}.joinToString("")
    val time=last?.let{
        val today=java.text.SimpleDateFormat("yyyyMMdd",java.util.Locale.getDefault())
        java.text.SimpleDateFormat(if(today.format(java.util.Date(it.createdMillis))==today.format(java.util.Date()))"HH:mm" else "dd.MM",java.util.Locale.getDefault()).format(java.util.Date(it.createdMillis))
    }
    val file=last?.attachment
    val preview=when{
        last?.voice!=null->scmTr("Голосовое сообщение")
        file!=null->{
            val kind=when(file.mime.substringBefore('/')){
                "video"->scmTr("Видео")
                "image"->scmTr("Фото")
                "audio"->scmTr("Аудио")
                else->scmTr("Файл")
            }
            val caption=last?.text.orEmpty().takeUnless{it==file.name}.orEmpty()
            if(caption.isBlank())kind else "$kind · $caption"
        }
        else->last?.text?:if(d.tag.isBlank())scmTr("Личная переписка") else d.tag
    }
    ScmCompactDialogRow(title,preview,time,initials,pinned,muted,unread,state,onOpen,onMenu,last?.voice!=null,onProfile,token,d,mark)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun ScmCompactDialogRow(title:String,preview:String,time:String?,initials:String,pinned:Boolean,muted:Boolean,unread:Int,receipt:String?,onOpen:()->Unit,onMenu:()->Unit,voice:Boolean=false,onProfile:(()->Unit)?=null,token:String="",dialog:ScmPrivateDialog?=null,mark:org.json.JSONObject?=null){
    Row(Modifier.fillMaxWidth().combinedClickable(onClick=onOpen,onLongClick=onMenu).heightIn(min=72.dp).padding(horizontal=12.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
        if(dialog==null||onProfile==null){
            val common=initials=="SCM"
            androidx.compose.foundation.Image(
                androidx.compose.ui.res.painterResource(if(common)R.drawable.scm_group_badge else R.drawable.scm_archive_badge),
                null,Modifier.size(50.dp).testTag(if(common)"scm_group_badge" else "scm_archive_badge"))
        }else{
            val label=scmTr("Профиль участника")
            Box(Modifier.size(50.dp).clip(CircleShape).testTag("peer_avatar_${dialog.peer}")
                .clickable(onClickLabel=label,onClick=onProfile).semantics{contentDescription="$label · $title"}
                .background(listOf(0xFF276A59,0xFF446B85,0xFF80577B,0xFF685A92,0xFF93603C).let{
                    Color(it[(title.hashCode() and Int.MAX_VALUE)%it.size])
                }),contentAlignment=Alignment.Center){
                if(token.isNotBlank()&&dialog.avatarVersion.isNotBlank())ScmPersonAvatar(token,dialog.person(),50.dp)
                else Text(initials,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold,color=Color.White)
            }
        }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                Box(Modifier.weight(1f)){StudioName(mark,token){Text(title,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)}}
                if(muted)Text(" ♫̸",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                if(receipt!=null)ScmReceiptMark(receipt)
                if(time!=null)Text("  "+time,style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(verticalAlignment=Alignment.CenterVertically){
                Text(preview,Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodyMedium,color=if(voice)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                if(pinned)Text("  ◆",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                if(unread>0)Badge{Text(if(unread>99)"99+" else unread.toString())}
            }
        }
    }
}
