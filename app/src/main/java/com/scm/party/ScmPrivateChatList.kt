package com.scm.party

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun ColumnScope.ScmPrivateChatList(context:Context,uid:Long,dialogs:List<ScmPrivateDialog>,failed:Boolean,onCommon:()->Unit,onOpen:(ScmPrivateDialog)->Unit){
    val prefs=remember(context,uid){context.getSharedPreferences("scm_private_chat_options_$uid",Context.MODE_PRIVATE)}
    var revision by remember(uid){mutableIntStateOf(0)}
    val scope=rememberCoroutineScope()
    var removed by remember(uid,dialogs){mutableStateOf<Set<java.util.UUID>>(emptySet())}
    var deleting by remember(uid){mutableStateOf<ScmPrivateDialog?>(null)}
    var both by remember(uid){mutableStateOf(false)}
    var deleteBusy by remember(uid){mutableStateOf(false)}
    var deleteError by remember(uid){mutableStateOf(false)}
    var directory by remember(uid){mutableStateOf(false)}
    var participantQuery by remember(uid){mutableStateOf("")}
    var chatQuery by remember(uid){mutableStateOf("")}
    var archive by remember(uid){mutableStateOf(false)}
    var menu by remember(uid){mutableStateOf<ScmPrivateDialog?>(null)}
    var muteMenu by remember(uid){mutableStateOf<ScmPrivateDialog?>(null)}
    var previews by remember(uid){mutableStateOf<Map<java.util.UUID,ScmPrivateMessage?>>(emptyMap())}
    var previewError by remember(uid){mutableStateOf(false)}
    LaunchedEffect(uid,dialogs){
        previewError=false
        try{previews=withContext(Dispatchers.IO){
            val history=ScmPrivateHistory(context,uid)
            dialogs.associate{it.room to history.page(it.room,limit=1).firstOrNull()}
        }}catch(e:CancellationException){throw e}catch(_:Exception){previewError=true}
    }
    fun flag(d:ScmPrivateDialog,key:String)=prefs.getBoolean("${d.room}:$key",false)
    fun set(d:ScmPrivateDialog,key:String,value:Boolean){prefs.edit().putBoolean("${d.room}:$key",value).apply();revision++}
    fun muted(d:ScmPrivateDialog)=prefs.getLong("${d.room}:mute",0L)>System.currentTimeMillis()
    fun mute(d:ScmPrivateDialog,until:Long){prefs.edit().putLong("${d.room}:mute",until).apply();revision++}
    val visible=remember(dialogs,archive,revision,removed,chatQuery){dialogs.filter{it.room !in removed&&flag(it,"archive")==archive&&(it.nickname.contains(chatQuery.trim(),true)||it.tag.contains(chatQuery.trim(),true))}.sortedWith(compareByDescending<ScmPrivateDialog>{flag(it,"pin")}.thenByDescending{it.updatedMillis})}
    BackHandler(archive||directory){archive=false;directory=false;participantQuery=""}
    if(directory){
        ScmSection("Участники SCM","Поиск по никнейму и игровому тегу")
        OutlinedTextField(value=participantQuery,onValueChange={participantQuery=it.take(100)},modifier=Modifier.fillMaxWidth(),singleLine=true,placeholder={Text("Никнейм или тег")})
        Text("Пока доступны только участники из ваших локальных переписок. Полный каталог будет подключён на серверном этапе.",style=MaterialTheme.typography.bodySmall)
        TextButton(onClick={directory=false;participantQuery=""}){Text("Вернуться к чатам")}
        val matches=dialogs.filter{it.room !in removed&&(it.nickname.contains(participantQuery.trim(),ignoreCase=true)||it.tag.contains(participantQuery.trim(),ignoreCase=true))}.distinctBy{it.room}
        LazyColumn(Modifier.weight(1f).fillMaxWidth()){
            if(matches.isEmpty())item{Text("Нет локальных совпадений")}
            items(matches,key={it.room.toString()}){d->ScmRoomTile(d.nickname.ifBlank{"Участник SCM"},d.tag,R.drawable.ic_scm_support,0,true){onOpen(d)}}
        }
        return
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth()){
        item{Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Text(if(archive)"Архив" else "Чаты",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
            if(!archive)IconButton(onClick={directory=true}){Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_scm_edit),"Новый чат")}
            else TextButton(onClick={archive=false;chatQuery=""}){Text("Назад")}
        }}
        item{OutlinedTextField(chatQuery,{chatQuery=it.take(100)},Modifier.fillMaxWidth(),singleLine=true,placeholder={Text("Поиск чатов")})}
        if(!archive&&dialogs.any{it.room !in removed&&flag(it,"archive")})item{
            ScmRoomTile("Архив",dialogs.count{it.room !in removed&&flag(it,"archive")}.toString()+" чатов",R.drawable.ic_scm_support,0,true){archive=true;chatQuery=""}
        }
        if(deleteError)item{Text("Не удалось полностью удалить локальную переписку",color=MaterialTheme.colorScheme.error)}
        if(failed||previewError)item{Text("Не удалось прочитать часть локальных данных",color=MaterialTheme.colorScheme.error)}
        val pinnedCount=if(archive)visible.size else visible.count{flag(it,"pin")}
        items(visible.take(pinnedCount),key={it.room.toString()}){d->
            val last=previews[d.room]
            Row(Modifier.fillMaxWidth().combinedClickable(onClick={if(flag(d,"unread"))set(d,"unread",false);onOpen(d)},onLongClick={menu=d}).padding(horizontal=12.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                ScmCityIcon(R.drawable.scm_city_profile,Modifier.size(42.dp))
                Column(Modifier.weight(1f)){
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Text(d.nickname.ifBlank{"Участник SCM"},Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleMedium)
                        if(flag(d,"pin"))Text(" · Закреплён",style=MaterialTheme.typography.labelSmall)
                        if(muted(d))Text(" · Без звука",style=MaterialTheme.typography.labelSmall)
                    }
                    Text(last?.text?:if(last?.voice!=null)"Голосовое сообщение" else d.tag.ifBlank{"Личная переписка"},maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodySmall)
                }
                Column(horizontalAlignment=Alignment.End){
                    if(last!=null)Text(java.text.SimpleDateFormat("HH:mm",java.util.Locale.getDefault()).format(java.util.Date(last.createdMillis)),style=MaterialTheme.typography.labelSmall)
                    if(last?.sender==uid)Text("◷",style=MaterialTheme.typography.labelSmall)
                    if(flag(d,"unread"))Badge{Text("•")}
                }
            }
            HorizontalDivider()
        }
        if(!archive&&("Общий чат SCM".contains(chatQuery.trim(),true)))item{ScmRoomTile("Общий чат SCM","Общение участников SCM Party",R.drawable.ic_scm_support,0,true,onCommon)}
        items(visible.drop(pinnedCount),key={it.room.toString()}){d->
            val last=previews[d.room]
            Row(Modifier.fillMaxWidth().combinedClickable(onClick={if(flag(d,"unread"))set(d,"unread",false);onOpen(d)},onLongClick={menu=d}).padding(horizontal=12.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                ScmCityIcon(R.drawable.scm_city_profile,Modifier.size(42.dp))
                Column(Modifier.weight(1f)){
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Text(d.nickname.ifBlank{"Участник SCM"},Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleMedium)
                        if(flag(d,"pin"))Text(" · Закреплён",style=MaterialTheme.typography.labelSmall)
                        if(muted(d))Text(" · Без звука",style=MaterialTheme.typography.labelSmall)
                    }
                    Text(last?.text?:if(last?.voice!=null)"Голосовое сообщение" else d.tag.ifBlank{"Личная переписка"},maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodySmall)
                }
                Column(horizontalAlignment=Alignment.End){
                    if(last!=null)Text(java.text.SimpleDateFormat("HH:mm",java.util.Locale.getDefault()).format(java.util.Date(last.createdMillis)),style=MaterialTheme.typography.labelSmall)
                    if(last?.sender==uid)Text("◷",style=MaterialTheme.typography.labelSmall)
                    if(flag(d,"unread"))Badge{Text("•")}
                }
            }
            HorizontalDivider()
        }
    }
    menu?.let{d->AlertDialog(onDismissRequest={menu=null},title={Text(d.nickname.ifBlank{"Личная переписка"})},text={Column{
        TextButton(onClick={set(d,"pin",!flag(d,"pin"));menu=null}){Text(if(flag(d,"pin"))"Открепить" else "Закрепить")}
        TextButton(onClick={menu=null;if(muted(d))mute(d,0L)else muteMenu=d}){Text(if(muted(d))"Включить звук" else "Отключить звук")}
        TextButton(onClick={set(d,"unread",!flag(d,"unread"));menu=null}){Text(if(flag(d,"unread"))"Отметить прочитанным" else "Отметить непрочитанным")}
        TextButton(onClick={set(d,"archive",!flag(d,"archive"));menu=null}){Text(if(flag(d,"archive"))"Вернуть из архива" else "В архив")}
        TextButton(onClick={menu=null;both=false;deleting=d},enabled=!deleteBusy){Text("Удалить чат",color=MaterialTheme.colorScheme.error)}
        Text("Настройки локальные. Доставка уведомлений SCM Direct ещё не подключена.",style=MaterialTheme.typography.bodySmall)
    }},confirmButton={TextButton(onClick={menu=null}){Text("Закрыть")}})}
    deleting?.let{d->AlertDialog(onDismissRequest={if(!deleteBusy)deleting=null},title={Text("Удалить чат?")},text={Column{
        Text("Удалить переписку и подготовленные вложения на этом устройстве?")
        Row(verticalAlignment=Alignment.CenterVertically){Checkbox(checked=both,onCheckedChange={both=it},enabled=!deleteBusy);Text("Также удалить у собеседника")}
        if(both)Text("Удаление у обоих пока недоступно: защищённая доставка не подключена.",color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
    }},confirmButton={TextButton(enabled=!both&&!deleteBusy,onClick={deleteBusy=true;deleteError=false;scope.launch{
        try{withContext(Dispatchers.IO){ScmDirectDraft(context,uid,d.room).clear();check(ScmPrivateHistory(context,uid).clearRoom(d.room));ScmPrivateDirectory(context,uid).remove(d.room)};removed=removed+d.room;deleting=null}
        catch(e:CancellationException){throw e}catch(_:Exception){deleteError=true}finally{deleteBusy=false}
    }}){Text("Удалить",color=MaterialTheme.colorScheme.error)}},dismissButton={TextButton(enabled=!deleteBusy,onClick={deleting=null}){Text("Отмена")}})}
    muteMenu?.let{d->AlertDialog(onDismissRequest={muteMenu=null},title={Text("Отключить звук")},text={Column{
        listOf("На час" to 3600000L,"На 8 часов" to 28800000L,"На 2 дня" to 172800000L,"Бессрочно" to Long.MAX_VALUE).forEach{(label,duration)->TextButton(onClick={mute(d,if(duration==Long.MAX_VALUE)duration else System.currentTimeMillis()+duration);muteMenu=null}){Text(label)}}
    }},confirmButton={TextButton(onClick={muteMenu=null}){Text("Отмена")}})}
}
