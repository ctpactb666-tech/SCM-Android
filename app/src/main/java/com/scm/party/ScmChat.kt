package com.scm.party

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.util.UUID
import java.net.URLEncoder

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.ScmChat(token: String, foreground: Boolean) {
    val scope = rememberCoroutineScope()
    val gate = remember { Mutex() }
    var state by remember { mutableStateOf<JSONObject?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchInput by remember { mutableStateOf("") }
    var searchTerm by remember { mutableStateOf<String?>(null) }
    var before by remember { mutableStateOf<Int?>(null) }
    var more by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    var reply by remember { mutableStateOf<JSONObject?>(null) }
    var edit by remember { mutableStateOf<JSONObject?>(null) }
    var pending by remember { mutableStateOf<JSONObject?>(null) }
    var selected by remember { mutableStateOf<JSONObject?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var blocked by remember { mutableStateOf(false) }
    // Old servers can continue using the five-second history endpoint.
    var liveSupported by remember { mutableStateOf(true) }
    var lastRefresh by remember { mutableStateOf(0L) }
    val list = rememberLazyListState()
    val rows = remember(state) { state?.optJSONArray("messages").objects() }
    fun failed(e: Exception) {
        if(e is CancellationException) throw e
        if(e is ApiError && e.status in listOf(401,403)) { state=null; before=null; blocked=true; selected=null }
        error = if(e is ApiError) e.detail.ifBlank { when(e.status){401,403->"Доступ ограничен";429->"Подождите перед отправкой";else->"Не удалось выполнить запрос"} } else "Нет связи с чатом. Повторите позже."
    }
    suspend fun reload() = gate.withLock {
        val params = listOfNotNull(before?.let { "before=$it" }, searchTerm?.let { "q=" + URLEncoder.encode(it, "UTF-8") })
        val next=request("/chat" + if(params.isEmpty()) "" else "?" + params.joinToString("&"),token)
        state=next; more=next.optBoolean("more"); blocked=false; error=""; lastRefresh=android.os.SystemClock.elapsedRealtime()
    }
    suspend fun perform(payload: JSONObject) {
        if(busy || blocked || !foreground) return
        busy=true
        try {
            gate.withLock { request("/chat/action",token,true,payload) }
            if(payload.optString("kind") in listOf("send","edit")) { pending=null; input=""; reply=null; edit=null }
            selected=null
            reload()
        } catch(e: Exception) { failed(e) }
        finally { busy=false }
    }
    LaunchedEffect(token,foreground) {
        if(!foreground) return@LaunchedEffect
        while(true) {
            if(busy) { delay(250L); continue }
            try {
                val current = state
                val live = liveSupported && searchTerm == null && before == null && current?.has("revision") == true && error.isEmpty()
                if(live) {
                    val rev = current!!.optLong("revision")
                    // No mutex while waiting: sending a message must remain instant.
                    val update = try { request("/chat/wait?revision=$rev", token) }
                    catch(e: ApiError) {
                        if(e.status == 404 || e.status == 405) { liveSupported=false; null }
                        else throw e
                    }
                    if(!busy && searchTerm == null && before == null &&
                        (update == null || update.optBoolean("changed") ||
                         android.os.SystemClock.elapsedRealtime() - lastRefresh >= 20000L)) reload()
                    delay(250L)
                } else {
                    reload()
                    delay(if(searchTerm == null && before == null) 5000L else 15000L)
                }
            } catch(e:Exception) { failed(e); delay(15000L) }
        }
    }
    val lastId=rows.lastOrNull()?.optInt("id") ?: 0
    LaunchedEffect(lastId) { if(rows.isNotEmpty() && before==null && searchTerm==null) list.scrollToItem(rows.lastIndex + if(more) 1 else 0) }
    ScmSection("SCM Chat", state?.let { "Общий чат приложения · ${it.optInt("online")} онлайн (за 45 сек.)" } ?: "Общий чат приложения · подключение")
    if(error.isNotEmpty()) ScmBanner(error,true)
    Row(verticalAlignment=Alignment.CenterVertically) {
        TextButton(enabled=!busy,onClick={
            if(searchOpen) {
                searchOpen=false;searchInput=""
                if(searchTerm!=null) { busy=true;scope.launch { try { gate.withLock {searchTerm=null;before=null;state=null;more=false};reload() } catch(e:Exception){failed(e)} finally{busy=false} } }
            } else searchOpen=true
        }) { Text(if(searchOpen) "Закрыть поиск" else "Поиск по чату") }
        if(searchTerm!=null) Text(scmTr("Последние 5 000 номеров сообщений"),style=MaterialTheme.typography.labelSmall,modifier=Modifier.weight(1f))
    }
    if(searchOpen) Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(searchInput,{searchInput=it.take(100)},modifier=Modifier.weight(1f),enabled=!busy,singleLine=true,placeholder={Text(scmTr("Найти сообщение"))})
        TextButton(enabled=!busy && searchInput.trim().length>=2,onClick={
            val term=searchInput.trim();busy=true
            scope.launch { try { gate.withLock {searchTerm=term;before=null;state=null;more=false};reload();list.scrollToItem(0) } catch(e:Exception){failed(e)} finally{busy=false} }
        }){Text(scmTr("Найти"))}
    }
    if(searchTerm!=null) Text(scmTr("Результаты: ")+"${searchTerm.orEmpty()}",style=MaterialTheme.typography.labelMedium)
    if(before!=null) TextButton(enabled=!busy,onClick={scope.launch{before=null;try{reload()}catch(e:Exception){failed(e)}}}) { Text(if(searchTerm==null) "К новым сообщениям" else "К последним результатам") }
    state?.optJSONObject("pinned")?.takeIf { searchTerm==null }?.let { pin ->
        ScmCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(8.dp)) { Text(scmTr("Закреплено · ")+"${pin.optString("nickname")}",color=MaterialTheme.colorScheme.secondary); Text(pin.optString("body").take(160)) } }
    }
    if(state?.optString("role")=="superadmin") FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        TextButton(enabled=!busy,onClick={scope.launch{perform(JSONObject().put("kind","slow").put("seconds",if(state?.optInt("slow_seconds")==0) 15 else 0))}}) { Text(if(state?.optInt("slow_seconds")==0) "Медленный режим" else "Выключить медленный режим") }
        if(state?.optJSONObject("pinned")!=null) TextButton(enabled=!busy,onClick={scope.launch{perform(JSONObject().put("kind","unpin"))}}){Text(scmTr("Открепить"))}
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=list,verticalArrangement=Arrangement.spacedBy(6.dp)) {
        if(more && rows.isNotEmpty()) item { TextButton(enabled=!busy,onClick={scope.launch {
            busy=true
            try { before=rows.first().optInt("id"); reload(); list.scrollToItem(0) } catch(e:Exception){failed(e)} finally {busy=false}
        }}) { Text(scmTr("Более ранние сообщения")) } }
        if(rows.isEmpty()) item { Text(if(state==null) "Подключение к чату…" else if(searchTerm!=null) "Ничего не найдено" else "Пока нет сообщений") }
        items(rows,key={it.optInt("id")}) { message ->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=if(message.optBoolean("own")) Arrangement.End else Arrangement.Start) {
                Card(Modifier.widthIn(max=540.dp).fillMaxWidth(.90f),colors=CardDefaults.cardColors(containerColor=if(message.optBoolean("own")) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            ScmAvatar(token,message.avatarRef(),32.dp)
                            ScmName(message.optString("nickname"),message.optString("role"))
                        }
                        message.optJSONObject("reply")?.let { quoted -> Text("↳ ${quoted.optString("nickname")}: ${quoted.optString("body")}",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary) }
                        Text(message.optString("body"))
                        val reactions=message.optJSONArray("reactions").objects()
                        if(reactions.isNotEmpty()) FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                            reactions.forEach { reaction ->
                                FilterChip(selected=reaction.optBoolean("own"),enabled=!busy && !blocked,onClick={scope.launch {perform(JSONObject().put("kind","react").put("id",message.optInt("id")).put("emoji",if(reaction.optBoolean("own")) JSONObject.NULL else reaction.optString("emoji"))) }},label={Text("${reaction.optString("emoji")} ${reaction.optInt("count")}")})
                            }
                        }
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text(message.optString("at").replace('T',' ').removeSuffix("Z")+" UTC"+if(message.optBoolean("edited")) " · изм." else "",style=MaterialTheme.typography.labelSmall,modifier=Modifier.weight(1f))
                            TextButton(enabled=!busy && pending==null,onClick={selected=message}) { Text(scmTr("Действия")) }
                        }
                    }
                }
            }
        }
    }
    selected?.let { message ->
        ScmDialog(onDismissRequest={selected=null},title={Text(message.optString("nickname"))},text={Column {
            Text(message.optString("body").take(160))
            Text(scmTr("Реакция"),style=MaterialTheme.typography.labelMedium)
            val ownReaction=message.optJSONArray("reactions").objects().firstOrNull{it.optBoolean("own")}?.optString("emoji")
            FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                listOf("👍","❤️","😂","🔥","👏","😮").forEach { emoji ->
                    FilterChip(selected=ownReaction==emoji,enabled=!busy && !blocked,onClick={scope.launch{perform(JSONObject().put("kind","react").put("id",message.optInt("id")).put("emoji",if(ownReaction==emoji) JSONObject.NULL else emoji))}},label={Text(emoji)})
                }
            }
            TextButton(onClick={reply=message;edit=null;selected=null}){Text(scmTr("Ответить"))}
            if(message.optBoolean("own")) TextButton(onClick={edit=message;reply=null;input=message.optString("body");selected=null}){Text(scmTr("Редактировать"))}
            if(message.optBoolean("can_delete")) TextButton(enabled=!busy,onClick={scope.launch{perform(JSONObject().put("kind","delete").put("id",message.optInt("id")))}}){Text(scmTr("Удалить сообщение"))}
            if(message.optBoolean("can_mute")) {
                TextButton(enabled=!busy,onClick={scope.launch{perform(JSONObject().put("kind","mute").put("id",message.optInt("id")).put("minutes",30))}}){Text(scmTr("Мут на 30 минут"))}
                TextButton(enabled=!busy,onClick={scope.launch{perform(JSONObject().put("kind","unmute").put("id",message.optInt("id")))}}){Text(scmTr("Снять мут"))}
            }
            if(state?.optString("role")=="superadmin") TextButton(enabled=!busy,onClick={scope.launch{perform(JSONObject().put("kind","pin").put("id",message.optInt("id")))}}){Text(scmTr("Закрепить"))}
        }},confirmButton={TextButton(onClick={selected=null}){Text(scmTr("Закрыть"))}})
    }
    (reply ?: edit)?.let { message -> Row(verticalAlignment=Alignment.CenterVertically) {
        Text(if(edit!=null) "Редактирование" else "Ответ: ${message.optString("nickname")}",modifier=Modifier.weight(1f))
        TextButton(enabled=pending==null,onClick={if(edit!=null) input="";reply=null;edit=null}){Text(scmTr("Отмена"))}
    } }
    val muted=state?.let{!it.isNull("muted_until")}==true
    if(muted) Text(scmTr("Чат временно ограничен до ")+"${state?.optString("muted_until")}",color=MaterialTheme.colorScheme.error)
    if(pending!=null) Text(scmTr("Результат отправки не подтверждён. Повтор использует тот же ключ."),style=MaterialTheme.typography.labelSmall)
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(input,{input=it.take(2000)},modifier=Modifier.weight(1f),enabled=!busy && !muted && !blocked && pending==null && state!=null,placeholder={Text(scmTr("Сообщение…"))},maxLines=3)
        ScmButton(enabled=!busy && !blocked && state!=null && (pending!=null || (!muted && input.isNotBlank())),onClick={
            val payload=pending ?: JSONObject().put("kind",if(edit!=null) "edit" else "send").put("body",input.trim()).apply {
                if(edit!=null) put("id",edit!!.optInt("id")) else {put("request_id",UUID.randomUUID().toString().replace("-",""));reply?.let{put("reply_id",it.optInt("id"))}}
            }
            if(payload.optString("kind")=="send") pending=payload
            scope.launch {perform(payload)}
        }){Text(if(pending!=null) "Повтор" else "Отпр.")}
    }
    if(pending!=null && !busy) TextButton(onClick={pending=null;input="";reply=null;edit=null}){Text(scmTr("Сбросить неподтверждённую отправку"))}
}
