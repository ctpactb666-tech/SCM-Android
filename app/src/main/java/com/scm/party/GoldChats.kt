package com.scm.party

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.json.JSONArray

@Composable internal fun ColumnScope.GoldChats(token:String,role:String?,foreground:Boolean,supportOnly:Boolean=false){
    var rooms by remember(token,supportOnly){mutableStateOf<List<JSONObject>>(emptyList())};var loaded by remember(token){mutableStateOf(false)};var active by remember(token,supportOnly){mutableStateOf<JSONObject?>(null)};var uid by remember(token){mutableLongStateOf(0)};var error by remember{mutableStateOf("")};var busy by remember{mutableStateOf(false)};var create by remember{mutableStateOf(false)};var archived by remember{mutableStateOf<List<JSONObject>?>(null)};var deleteArchived by remember{mutableStateOf<JSONObject?>(null)};val scope=rememberCoroutineScope()
    suspend fun load(){val r=goldAction(token,"chat","rooms").rows("rooms");rooms=r;loaded=true;active?.let{a->active=r.firstOrNull{it.str("id")==a.str("id")}}}
    LaunchedEffect(token,foreground){if(!foreground)return@LaunchedEffect;while(true){try{uid=goldAction(token,"chat","profile").optLong("uid");goldAction(token,"chat","heartbeat");load();error=""}catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)};delay(15000)}}
    BackHandler(active!=null){active=null}
    if(active!=null){val r=active!!;key(r.str("id")){GoldRoom(token,r,uid,role,foreground,{active=null},{scope.launch{try{load()}catch(e:Exception){error=goldError(e)}}})};return}
    val ownSupport=rooms.firstOrNull{it.str("kind")=="support"&&it.optLong("owner")==uid}
    val common=rooms.firstOrNull{it.str("id")=="scm"}
    LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp),contentPadding=PaddingValues(bottom=8.dp)){
        item{ScmSection(if(supportOnly)"Поддержка" else "Чаты",if(supportOnly)"Личные обращения к администрации" else "Общение участников SCM")}
        if(error.isNotBlank())item{ScmBanner(error,true)}
        if(!loaded)item{LinearProgressIndicator(Modifier.fillMaxWidth())}
        if(!supportOnly&&common!=null)item(key="scm"){common?.let{r->ScmRoomTile("SCM CHAT","Общий чат участников",R.drawable.ic_scm_chat,r.optInt("unread"),!busy){active=r}}}
        if(supportOnly)item(key="support"){ScmRoomTile("Поддержка","Личное обращение к администрации",R.drawable.ic_scm_support,ownSupport?.optInt("unread")?:0,!busy){scope.launch{busy=true;try{val id=goldAction(token,"chat","support").str("room");load();active=rooms.firstOrNull{it.str("id")==id}}catch(e:Exception){error=goldError(e)}finally{busy=false}}}}
        if(!supportOnly&&role=="superadmin")item(key="staff-actions"){Column(verticalArrangement=Arrangement.spacedBy(6.dp)){if(role=="superadmin"){ScmButton({create=true},Modifier.fillMaxWidth()){Text("+ Создать комнату")};ScmOutline({scope.launch{try{archived=goldAction(token,"chat","archived_rooms").rows("rooms")}catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}}},Modifier.fillMaxWidth()){Text("Скрытые комнаты")}}}}
        items(rooms.filter{if(supportOnly)it.str("kind")=="support"&&it.str("id")!=ownSupport?.str("id") else it.str("id")!="scm"&&it.str("kind")!="support"},key={it.str("id")}){r->ScmRoomTile(if(r.str("kind")=="support")"Поддержка · ${r.optLong("owner")}" else r.str("title"),r.str("description").ifBlank{when(r.str("kind")){"closed"->"Закрытая комната";"private"->"Личная комната";"support"->"Обращение";else->"Общий чат"}},when(r.str("kind")){"support"->R.drawable.ic_scm_support;"private","closed"->R.drawable.ic_scm_lock;else->R.drawable.ic_scm_chat},r.optInt("unread"),!busy){active=r}}
    }
    archived?.let{rows->ScmDialog(onDismissRequest={archived=null},title={Text("Скрытые комнаты")},text={Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())){if(rows.isEmpty())Text("Нет скрытых комнат");rows.forEach{r->ScmOutline({deleteArchived=r;archived=null},Modifier.fillMaxWidth()){Text("Удалить: ${r.str("title")}")}}}},confirmButton={TextButton(onClick={archived=null}){Text("Закрыть")}})}
    deleteArchived?.let{r->ScmDialog(onDismissRequest={deleteArchived=null},title={Text("Удалить скрытую комнату?")},text={Text("Комната «${r.str("title")}» и её сообщения будут удалены для всех.")},confirmButton={ScmButton({deleteArchived=null;scope.launch{try{goldAction(token,"chat","delete_room",json("room" to r.str("id"),"confirm" to true));load()}catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}}}){Text("Удалить")}},dismissButton={TextButton(onClick={deleteArchived=null}){Text("Отмена")}})}
    if(create){var name by remember{mutableStateOf("")};var kind by remember{mutableStateOf("public")};var members by remember{mutableStateOf("")};ScmDialog(onDismissRequest={if(!busy)create=false},title={Text("Создать комнату")},text={Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){OutlinedTextField(name,{name=it.take(100)},label={Text("Название")});listOf("public" to "Публичная","closed" to "Закрытая","private" to "Личная").forEach{(k,label)->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(kind==k,{kind=k});Text(label)}};OutlinedTextField(members,{members=it},label={Text("Telegram ID участников через запятую")})}},confirmButton={ScmButton(enabled=!busy&&name.isNotBlank(),onClick={scope.launch{busy=true;try{val ids=if(members.isBlank())emptyList()else members.split(',').map{it.trim().toLong().also{v->require(v>0)}};val id=goldAction(token,"chat","create",json("title" to name.trim(),"kind" to kind,"members" to JSONArray(ids))).str("room");load();active=rooms.firstOrNull{it.str("id")==id};create=false}catch(e:Exception){error=goldError(e)}finally{busy=false}}}){Text("Создать")}})}
}
@Composable private fun ColumnScope.GoldRoom(token:String,room:JSONObject,uid:Long,role:String?,foreground:Boolean,back:()->Unit,changed:()->Unit){
    val id=room.str("id");val scope=rememberCoroutineScope();var messages by remember{mutableStateOf<List<JSONObject>>(emptyList())};var pinned by remember{mutableLongStateOf(0)};var input by rememberSaveable(id){mutableStateOf("")};var reply by remember{mutableStateOf<JSONObject?>(null)};var edit by remember{mutableStateOf<JSONObject?>(null)};var selected by remember{mutableStateOf<JSONObject?>(null)};var search by remember{mutableStateOf("")};var searchOpen by rememberSaveable(id){mutableStateOf(false)};var query by remember{mutableStateOf("")};var before by remember{mutableLongStateOf(0)};var next by remember{mutableLongStateOf(0)};var busy by remember{mutableStateOf(false)};var error by remember{mutableStateOf("")};var confirm by remember{mutableStateOf<Pair<String,JSONObject>?>(null)};var manage by remember{mutableStateOf(false)};var audit by remember{mutableStateOf<List<JSONObject>?>(null)};var moderation by remember{mutableStateOf(false)};var moderationTab by remember{mutableIntStateOf(0)};val list=rememberLazyListState()
    val ctx=LocalContext.current
    val chatPrefs=remember{ctx.getSharedPreferences("scm_chat_appearance",android.content.Context.MODE_PRIVATE)}
    var textSize by remember{mutableFloatStateOf(chatPrefs.getFloat("size",15f).coerceIn(12f,24f))}
    var appearance by remember{mutableStateOf(false)}
    var roomMenu by remember{mutableStateOf(false)}
    var pending by remember{mutableStateOf<JSONObject?>(null)}
    var messagesLoaded by remember(id){mutableStateOf(false)}
    var revision by remember{mutableLongStateOf(-1)}
    var generation by remember{mutableLongStateOf(0)}
    var lastRead by remember{mutableLongStateOf(0)}
    val displayMessages=if(pending!=null&&before==0L&&query.isBlank())messages+listOf(pending!!) else messages
    fun body(vararg pairs:Pair<String,Any?>)=json("room" to id,*pairs)
    suspend fun reload(){
        val epoch=generation;val q=query;val b=before
        val p=body("limit" to 50);if(q.isNotBlank())p.put("search",q);if(b>0)p.put("before",b)
        val r=goldAction(token,"chat","messages",p)
        if(epoch!=generation||q!=query||b!=before)return
        messages=r.rows("messages");messagesLoaded=true;pinned=r.optLong("pinned");next=r.optLong("next_before");revision=r.optLong("revision",-1)
        val mid=messages.lastOrNull()?.optLong("id")?:0
        if(foreground&&q.isBlank()&&b==0L&&mid>lastRead){
            try{goldAction(token,"chat","mark_read",body("id" to mid));lastRead=maxOf(lastRead,mid)}catch(e:CancellationException){throw e}catch(_:Exception){}
        }
    }
    suspend fun action(a:String,p:JSONObject){
        if(busy)return
        busy=true;generation++;error=""
        val draft=input;val outgoing=a=="send"
        if(outgoing){
            pending=json("id" to -1L,"uid" to uid,"nickname" to "Вы","current_role" to role,"body" to p.str("body"),"created" to System.currentTimeMillis()/1000.0,"pending" to true).apply{if(p.has("reply_to"))put("reply_to",p.optLong("reply_to"))}
            input=""
        }
        try{
            val result=goldAction(token,"chat",a,p);selected=null
            if(a in listOf("archive","delete_room")){back();changed();return}
            if(outgoing){
                val mid=result.optLong("id")
                val local=pending
                if(mid>0&&local!=null&&query.isBlank()&&before==0L){local.put("id",mid);local.remove("pending");messages=(messages.filter{it.optLong("id")!=mid}+local).takeLast(50)}
                pending=null;reply=null
            }else if(a=="edit"){input="";reply=null;edit=null}
            revision=-1
            if(!outgoing){reload();changed()}
        }catch(e:CancellationException){throw e}catch(e:Exception){
            pending=null
            if(outgoing&&input.isEmpty())input=draft
            error=if(outgoing&&e !is ApiError)"Отправка не подтверждена. Проверьте чат перед повтором." else goldError(e)
            revision=-1
            if(e is ApiError&&e.status==401){messages=emptyList();selected=null}
        }finally{busy=false}
    }
    LaunchedEffect(id,foreground,query,before){
        if(!foreground)return@LaunchedEffect
        revision=-1;var cycles=0
        while(true){
            if(!busy)try{
                if(revision<0||cycles%12==0||query.isNotBlank()||before>0L){
                    reload()
                }else{
                    val epoch=generation
                    val sync=goldAction(token,"chat","sync",body("revision" to revision))
                    if(epoch==generation&&!busy&&sync.optBoolean("changed"))reload()
                }
                cycles++
            }catch(e:CancellationException){throw e}catch(e:Exception){
                if(e is ApiError&&e.status==404&&e.detail=="not_found"){back();changed();return@LaunchedEffect}
                if(error.isBlank())error=goldError(e)
                if(e is ApiError&&e.status in listOf(401,403))messages=emptyList()
                delay(3000)
            }
            delay(if(query.isBlank()&&before==0L)1200 else 5000)
        }
    }
    val motion=LocalScmMotion.current
    val configuration=LocalConfiguration.current
    val compactHeight=configuration.screenHeightDp<480
    val last=displayMessages.lastOrNull()?.optLong("id")?:0
    var previousLast by remember(id){mutableLongStateOf(0)}
    LaunchedEffect(last,before,query){
        if(displayMessages.isNotEmpty()&&before==0L&&query.isBlank()){
            val visible=list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            if(previousLast==0L||last<0)list.scrollToItem(displayMessages.lastIndex)
            else if(visible>=displayMessages.lastIndex-2 && last!=previousLast){if(motion)list.animateScrollToItem(displayMessages.lastIndex)else list.scrollToItem(displayMessages.lastIndex)}
            previousLast=last
        } else previousLast=0
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(3.dp)){
        IconButton(onClick=back){Icon(painterResource(R.drawable.ic_scm_back),"Назад",Modifier.size(20.dp),tint=GoldLight)}
        if(!compactHeight&&configuration.screenWidthDp>=340)ScmGoldMedallion(if(room.str("kind")=="support")R.drawable.ic_scm_support else R.drawable.ic_scm_chat,diameter=30)
        Column(Modifier.weight(1f)){
            Text(room.str("title"),style=MaterialTheme.typography.titleMedium,color=MaterialTheme.colorScheme.secondary,maxLines=1,overflow=TextOverflow.Ellipsis)
            if(!compactHeight)Text(if(room.has("members_count"))"Участников: ${room.optInt("members_count")}" else "Текстовый чат",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        IconButton(onClick={searchOpen=!searchOpen}){Icon(painterResource(R.drawable.ic_scm_search),"Поиск по чату",Modifier.size(20.dp),tint=GoldLight)}
        Box{
            IconButton(onClick={roomMenu=true}){Icon(painterResource(R.drawable.ic_scm_more),"Меню чата",Modifier.size(21.dp),tint=GoldLight)}
            DropdownMenu(expanded=roomMenu,onDismissRequest={roomMenu=false}){
                DropdownMenuItem(text={Text("Размер текста")},leadingIcon={Text("Aa",color=GoldLight)},onClick={roomMenu=false;appearance=true})
                if(isStaffRole(role))DropdownMenuItem(text={Text("Модерация чата")},leadingIcon={Icon(painterResource(R.drawable.ic_scm_staff),null,tint=GoldLight)},enabled=!busy,onClick={roomMenu=false;moderation=true;moderationTab=0})
                if(isStaffRole(role)&&room.str("kind") in listOf("public","closed","private")&&id!="scm")DropdownMenuItem(text={Text("Настройки комнаты")},onClick={roomMenu=false;manage=true})
            }
        }
    }
    if(appearance)ScmDialog(onDismissRequest={appearance=false},title={Text("Размер текста чата")},text={Column{Text("${textSize.toInt()} sp");Slider(value=textSize,onValueChange={textSize=it},valueRange=12f..24f,steps=11,onValueChangeFinished={chatPrefs.edit().putFloat("size",textSize).apply()});Text("Пример сообщения SCM",fontSize=textSize.sp)}},confirmButton={TextButton(onClick={chatPrefs.edit().putFloat("size",textSize).apply();appearance=false}){Text("Готово")}})
    if(error.isNotBlank())Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text(error,Modifier.weight(1f),color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall);TextButton(onClick={error=""}){Text("Закрыть")}}
    if(searchOpen||query.isNotBlank())Row(verticalAlignment=Alignment.CenterVertically){OutlinedTextField(search,{search=it.take(100)},modifier=Modifier.weight(1f),singleLine=true,placeholder={Text("Поиск")});TextButton(onClick={query=search.trim();before=0}){Text("Найти")}}
    if(query.isNotBlank()||before>0)TextButton(onClick={query="";search="";before=0}){Text("К новым сообщениям")}
    if(pinned>0)Text("Закреплено: сообщение №$pinned",color=MaterialTheme.colorScheme.secondary)
    if(next>0)TextButton(onClick={before=next}){Text("Предыдущие сообщения")}
    if(!messagesLoaded&&displayMessages.isEmpty())LinearProgressIndicator(Modifier.fillMaxWidth())
    LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=list,verticalArrangement=Arrangement.spacedBy(4.dp),contentPadding=PaddingValues(vertical=4.dp)){
        if(messagesLoaded&&displayMessages.isEmpty())item(key="empty-chat"){Column(Modifier.fillMaxWidth().padding(vertical=24.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)){Icon(painterResource(R.drawable.ic_scm_chat),null,Modifier.size(36.dp),tint=GoldMid);Text(if(query.isNotBlank())"Ничего не найдено" else "Пока нет сообщений",style=MaterialTheme.typography.titleSmall);Text(if(query.isNotBlank())"Попробуйте другой запрос" else "Напишите первое сообщение",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}}
        items(displayMessages,key={it.optLong("id")}){m->
            val own=uid>0&&m.optLong("uid")==uid
            val shape=RoundedCornerShape(topStart=12.dp,topEnd=12.dp,bottomStart=if(own)12.dp else 4.dp,bottomEnd=if(own)4.dp else 12.dp)
            BoxWithConstraints(Modifier.fillMaxWidth()){
            val bubbleMax=(maxWidth * if(own) .80f else .76f).coerceAtMost(420.dp)
            Row(Modifier.fillMaxWidth().then(scmReveal(m.optLong("id"),4f)),horizontalArrangement=if(own)Arrangement.End else Arrangement.Start,verticalAlignment=Alignment.Top){
                if(!own){GoldAvatar(token,m.str("avatar_version"),m.optLong("uid"),id,28.dp);Spacer(Modifier.width(5.dp))}
                Surface(Modifier.widthIn(max=bubbleMax).width(IntrinsicSize.Max).border(1.dp,if(own)Color(0xFFAA8A38)else Color(0xFF65562E),shape),shape=shape,color=if(own)Color(0xFF15492C)else Color(0xFF0E291B),contentColor=Color(0xFFF8F5EB)){
                    Column(Modifier.background(if(own)androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFF215436),Color(0xFF10321F))) else emeraldFill()).padding(horizontal=8.dp,vertical=4.dp),verticalArrangement=Arrangement.spacedBy(2.dp)){
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){Column(Modifier.weight(1f,fill=false)){if(own)Text("Вы",color=GoldLight,fontSize=(textSize*.82f).coerceIn(11f,19f).sp,fontWeight=FontWeight.SemiBold)else ScmName(m.str("nickname"),m.str("current_role"));if(m.optBoolean("online")&&!own)Text("онлайн",color=Color(0xFF71E9A1),style=MaterialTheme.typography.labelSmall,fontSize=(textSize*.75f).coerceIn(10f,16f).sp)};IconButton(enabled=!busy&&!m.optBoolean("pending"),onClick={selected=m},modifier=Modifier.size(32.dp)){Icon(painterResource(R.drawable.ic_scm_more),"Действия с сообщением",Modifier.size(16.dp),tint=GoldLight)}}
                        if(!m.isNull("reply_to"))Text("↳ Ответ на сообщение №${m.optLong("reply_to")}",style=MaterialTheme.typography.labelSmall,color=GoldLight)
                        Text(m.str("body"),style=MaterialTheme.typography.bodyMedium,fontSize=textSize.sp,lineHeight=(textSize*1.32f).sp)
                        m.optJSONObject("reactions")?.takeIf{it.length()>0}?.let{r->r.keys().asSequence().toList().chunked(3).forEach{group->Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){group.forEach{emoji->Surface(shape=RoundedCornerShape(8.dp),color=EmeraldBlack,contentColor=GoldLight){Text("$emoji ${r.optInt(emoji)}",Modifier.padding(horizontal=6.dp,vertical=3.dp),style=MaterialTheme.typography.labelSmall)}}}}}
                        val time=m.optDouble("created",0.0)
                        if(time>0&&time.isFinite())Text(java.text.SimpleDateFormat("HH:mm",java.util.Locale.getDefault()).format(java.util.Date((time*1000).toLong()))+(if(!m.isNull("edited"))" · изм." else "")+(if(m.optBoolean("pending"))" · …" else if(own)" · ✓" else ""),Modifier.align(Alignment.End),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=(textSize*.75f).coerceIn(10f,16f).sp)
                    }
                }
            }
        }
    }
    }
    (reply?:edit)?.let{Row(verticalAlignment=Alignment.CenterVertically){Text(if(edit!=null)"Редактирование" else "Ответ: ${it.str("nickname")}",Modifier.weight(1f));TextButton(onClick={reply=null;edit=null;input=""}){Text("Отмена")}}}
    val composerShape=RoundedCornerShape(16.dp)
    Surface(Modifier.fillMaxWidth().border(1.dp,GoldMid.copy(alpha=.65f),composerShape),shape=composerShape,color=EmeraldBlack){
        Row(Modifier.padding(horizontal=7.dp,vertical=2.dp),verticalAlignment=Alignment.Bottom,horizontalArrangement=Arrangement.spacedBy(4.dp)){
            val inputColor=MaterialTheme.colorScheme.onSurface
            BasicTextField(value=input,onValueChange={input=it.take(2000)},modifier=Modifier.weight(1f).heightIn(min=44.dp),
                textStyle=MaterialTheme.typography.bodyMedium.copy(color=inputColor,fontSize=textSize.sp,lineHeight=(textSize*1.32f).sp),cursorBrush=SolidColor(GoldLight),maxLines=if(compactHeight)2 else 4,
                decorationBox={inner->Box(Modifier.fillMaxWidth().padding(horizontal=5.dp,vertical=9.dp),contentAlignment=Alignment.CenterStart){if(input.isEmpty())Text("Сообщение…",style=MaterialTheme.typography.bodyMedium,fontSize=textSize.sp,color=MaterialTheme.colorScheme.onSurfaceVariant);inner()}})
            IconButton(modifier=Modifier.size(48.dp),enabled=!busy&&input.isNotBlank()&&uid>0,onClick={
                val p=body("body" to input.trim());val a=if(edit!=null){p.put("id",edit!!.optLong("id"));"edit"}else{reply?.let{p.put("reply_to",it.optLong("id"))};"send"};scope.launch{action(a,p)}
            },colors=IconButtonDefaults.iconButtonColors(contentColor=GoldLight,disabledContentColor=GoldLight.copy(alpha=.35f))){Icon(painterResource(R.drawable.ic_scm_send),"Отправить",Modifier.size(23.dp))}
        }
    }
    selected?.let{m->val mid=m.optLong("id");val own=m.optLong("uid")==uid;ScmDialog(onDismissRequest={selected=null},title={Text(m.str("nickname"))},text={Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())){Text(m.str("body"));Column{listOf("👍","❤️","😂","🔥","👑","👎").chunked(3).forEach{group->Row(Modifier.fillMaxWidth()){group.forEach{emoji->TextButton(modifier=Modifier.weight(1f),onClick={scope.launch{action("reaction",body("id" to mid,"emoji" to emoji,"add" to true))}}){Text(emoji)}}}}};TextButton(onClick={reply=m;edit=null;selected=null}){Text("Ответить")};if(own)TextButton(onClick={edit=m;reply=null;input=m.str("body");selected=null}){Text("Редактировать")};if(own||isStaffRole(role))TextButton(onClick={selected=null;confirm="delete" to body("id" to mid)}){Text("Удалить сообщение",color=MaterialTheme.colorScheme.error)};if(isStaffRole(role)){TextButton(onClick={scope.launch{action("pin",body("id" to mid))}}){Text("Закрепить / открепить")};if(!own){TextButton(onClick={selected=null;confirm="mute" to body("uid" to m.optLong("uid"),"seconds" to 1800)}){Text("Мут на 30 минут")};TextButton(onClick={scope.launch{action("mute",body("uid" to m.optLong("uid"),"seconds" to 0))}}){Text("Снять мут")}}}}},confirmButton={TextButton(onClick={selected=null}){Text("Закрыть")}})}
    confirm?.let{(a,p)->ScmDialog(onDismissRequest={confirm=null},title={Text(when(a){"clear"->"Очистить весь выбранный чат?";"delete_room"->"Удалить комнату навсегда?";"archive"->"Скрыть комнату для всех?";else->"Подтвердите действие"})},text={Text(if(a=="delete_room")"Сообщения, реакции и участники комнаты будут удалены. Восстановление из приложения невозможно." else "Действие будет применено на сервере к этой комнате.")},confirmButton={ScmButton({confirm=null;scope.launch{action(a,p)}}){Text("Подтвердить")}},dismissButton={TextButton(onClick={confirm=null}){Text("Отмена")}})}
    if(moderation&&isStaffRole(role))ScmDialog(onDismissRequest={moderation=false},title={Text("Модерация чата")},text={
        Column(Modifier.fillMaxWidth().heightIn(max=420.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()),verticalArrangement=Arrangement.spacedBy(7.dp)){
            ScmTabStrip(listOf("Сообщения","Участники","Журнал"),moderationTab){tab->moderationTab=tab;if(tab==2){audit=null;scope.launch{try{audit=goldAction(token,"chat","audit",body()).rows("audit")}catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}}}}
            when(moderationTab){
                0->{ScmActionTile("Очистить чат","Удалить все сообщения комнаты",R.drawable.ic_scm_delete,!busy){moderation=false;confirm="clear" to body("confirm" to true)}
                    Text("Выберите сообщение для удаления или закрепления",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    messages.takeLast(30).asReversed().forEach{m->ScmActionTile(m.str("nickname"),m.str("body").take(80),R.drawable.ic_scm_chat,!busy){moderation=false;selected=m}}
                }
                1->{Text("Авторы загруженных сообщений",style=MaterialTheme.typography.labelMedium,color=GoldLight)
                    messages.filter{it.optLong("uid")>0}.distinctBy{it.optLong("uid")}.forEach{m->ScmActionTile(m.str("nickname"),"Мут и действия с сообщением",R.drawable.ic_scm_profile,!busy){moderation=false;selected=m}}
                }
                2->{val rows=audit
                    if(rows==null)Text("Загрузка журнала…")else if(rows.isEmpty())Text("Записей нет")
                    rows.orEmpty().forEach{r->ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                        val name=when(r.str("action")){"clear"->"Очистка чата";"mute"->"Мут";"unmute"->"Снятие мута";"delete"->"Удаление";"pin"->"Закрепление";else->r.str("action")}
                        Text(name,color=GoldLight);Text("Администратор: ${r.optLong("actor")}",style=MaterialTheme.typography.bodySmall);if(!r.isNull("target"))Text("Объект: ${r.optLong("target")}",style=MaterialTheme.typography.bodySmall)
                        val stamp=r.optDouble("created",0.0);if(stamp>0&&stamp.isFinite())Text(java.text.SimpleDateFormat("dd.MM.yyyy HH:mm",java.util.Locale.getDefault()).format(java.util.Date((stamp*1000).toLong())),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }}}
                }
            }
        }
    },confirmButton={TextButton(onClick={moderation=false}){Text("Закрыть")}})
    if(manage){var name by remember{mutableStateOf(room.str("title"))};var desc by remember{mutableStateOf(room.str("description"))};var member by remember{mutableStateOf("")};ScmDialog(onDismissRequest={manage=false},title={Text("Настройки комнаты")},text={Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())){if(role=="superadmin"){OutlinedTextField(name,{name=it.take(100)},label={Text("Название")});TextButton(onClick={scope.launch{action("rename",body("title" to name))}}){Text("Сохранить название")};OutlinedTextField(desc,{desc=it.take(500)},label={Text("Описание")});TextButton(onClick={scope.launch{action("room_details",body("description" to desc))}}){Text("Сохранить описание")};OutlinedTextField(member,{member=it},label={Text("Telegram ID участника")});Row{TextButton(enabled=member.toLongOrNull()!=null,onClick={scope.launch{action("members",body("uid" to member.toLong(),"add" to true))}}){Text("Добавить")};TextButton(enabled=member.toLongOrNull()!=null,onClick={scope.launch{action("members",body("uid" to member.toLong(),"add" to false))}}){Text("Исключить")}};TextButton(onClick={manage=false;confirm="archive" to body()}){Text("Скрыть комнату")}};TextButton(onClick={manage=false;confirm="delete_room" to body("confirm" to true)}){Text("Удалить комнату",color=MaterialTheme.colorScheme.error)}}},confirmButton={TextButton(onClick={manage=false}){Text("Закрыть")}})}
}
