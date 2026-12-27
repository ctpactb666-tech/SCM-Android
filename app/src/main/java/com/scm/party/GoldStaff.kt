package com.scm.party

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts

internal fun validStaffTime(value:String):Boolean = value.matches(Regex("(?:[01][0-9]|2[0-3]):[0-5][0-9]"))
internal fun validGuestEditor(mode:String,limit:String,cost:String):Boolean = when(mode){
    "none"->true
    "random"->limit.toIntOrNull()?.let{it in 1..1000}==true
    "e"->limit.toIntOrNull()?.let{it in 1..1000}==true && cost.toLongOrNull()?.let{it in 1..1_000_000_000L}==true
    else->false
}

internal fun staffWizardFieldEnabled(mode:String,category:String,guest:String,key:String):Boolean {
    if(key=="max_guest"&&guest=="none")return false
    if(key=="guest_e_cost"&&guest!="e")return false
    val dealerFields=setOf("max_donat","min_tickets","max_tickets","ticket_price","payment_method","payment_phone","payment_bank","payment_comment")
    val sponsorFields=setOf("max_ruby","min_ruby")
    return mode=="auto"||((category!="ruby"||key !in dealerFields)&&(category!="donat"||key !in sponsorFields))
}

private data class StaffCommand(val group:String,val action:String,val body:JSONObject,val title:String)
@Composable internal fun GoldStaff(token:String,role:String,actorId:Long=0,notice:StaffNoticeTarget?=null,initialSection:String="",initialSlot:Int=1,collectionOnly:Boolean=false,onReceiptTask:(StaffNoticeTarget)->Unit={},onSectionChanged:(String)->Unit={},artworkSelection:Pair<Int,android.net.Uri>?=null,onArtworkConsumed:()->Unit={},pickArtwork:(Int)->Unit={},back:()->Unit,moderation:()->Unit,notifications:()->Unit,onReviewed:()->Unit={},changed:()->Unit){
    if(!isStaffRole(role)){ScmBanner("Доступ запрещён",true);return}
    if(collectionOnly&&!collectionWorkAllowed(role,initialSection)){ScmBanner("Доступ запрещён",true);return}
    val snapshots=LocalReceiptSessionSnapshots.current
    val ctx=LocalContext.current;val scope=rememberCoroutineScope();var slot by remember(token,role,notice,initialSlot){mutableIntStateOf(notice?.slot?:initialSlot)};var section by remember(token,role,initialSection,notice){mutableStateOf(if(initialSection.isNotBlank()||notice==null)initialSection else "inbox")};var data by remember(token,role){mutableStateOf(if(initialSection in listOf("inbox","current_receipts","receipts","topup"))snapshots?.staff else null)};var error by remember(token,role){mutableStateOf("")};var busy by remember(token,role){mutableStateOf(false)};var command by remember(token,role,slot,section){mutableStateOf<StaffCommand?>(null)};var editor by remember(token,role,slot,section){mutableStateOf<JSONObject?>(null)};var query by remember(token,role){mutableStateOf("")};var noRegistration by remember(token,role){mutableStateOf(false)};var page by remember(token,role){mutableIntStateOf(0)};var reason by remember(token,role,slot,section){mutableStateOf("")};var chosenUser by remember(token,role,slot,section){mutableStateOf<JSONObject?>(null)};var createRound by remember(token,initialSection){mutableStateOf(initialSection=="create")};var manualRound by remember(token,role,slot,section){mutableStateOf<String?>(null)};var report by remember(token,role,slot,section){mutableStateOf<Pair<String,GoldResponse>?>(null)}
    var exportSlot by remember(token){mutableStateOf<Pair<Int,String>?>(null)}
    fun saveRoster(uri:android.net.Uri?,excel:Boolean){
        val selected=exportSlot
        exportSlot=null
        if(uri!=null&&selected!=null)scope.launch{
            try{
                val (selectedSlot,expectedRound)=selected
                val fresh=goldAction(token,"collections","roster",json("slot" to selectedSlot))
                require(fresh.optBoolean("open")&&fresh.optJSONArray("rounds")?.optString(selectedSlot-1)==expectedRound){"Сбор изменился. Повторите экспорт."}
                val confirmed=fresh.rows("participants").filter{it.optBoolean("confirmed")}
                val rows=org.json.JSONArray()
                confirmed.forEach{r->rows.put(json("nick" to r.str("nick"),"tag" to r.str("tag"),"role" to r.str("role"),"amount" to r.optInt("amount")))}
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
                    ctx.contentResolver.openOutputStream(uri,"wt")?.use{out->
                        if(excel)writeRosterWorkbook(out,confirmed) else out.write(json("slot" to selectedSlot,"participants" to rows).toString(2).toByteArray(Charsets.UTF_8))
                    }?:kotlin.error("Не удалось открыть файл")
                }
                error=""
            }catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}
        }
    }
    val exportRoster=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")){saveRoster(it,false)}
    val exportExcel=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")){saveRoster(it,true)}
    var roundInfo by remember(token,role,slot,section){mutableStateOf<JSONObject?>(null)}
    var rosterProfile by remember(token,role,slot,section){mutableStateOf<JSONObject?>(null)}
    fun base()=json("slot" to slot)
    var legacyApplications by remember(token){mutableStateOf(false)}
    var receiptReady by remember(token,section,slot,notice){mutableStateOf(false)}
    suspend fun loadApplications():JSONObject{
        try{
            val result=snapshots?.staff{goldAction(token,"receipts","applications").also{require(it.optJSONArray("tasks")!=null)}}?:goldAction(token,"receipts","applications")
            require(result.optJSONArray("tasks")!=null){"Сервер не вернул список заявок"}
            legacyApplications=false
            return result
        }catch(e:ApiError){
            if(!e.isMissingApi()&&e.detail !in listOf("invalid_slot","invalid slot"))throw e
        }
        // Older deployed API: explicitly request each collection. Do not invent
        // reviewer identity, history or a warning capability from these rows.
        val tasks=org.json.JSONArray()
        for(n in 1..2){
            val request=json("slot" to n)
            val pending=goldAction(token,"receipts","pending",request)
            val current=try{goldAction(token,"receipts","current",request)}
                catch(e:ApiError){if(e.isMissingApi()||e.detail in listOf("invalid_slot","invalid slot","unknown_action"))null else throw e}
            val seen=mutableSetOf<Long>()
            pending.rows("receipts").forEach{r->
                seen.add(r.optLong("uid"))
                tasks.put(JSONObject(r.toString()).put("slot",n).put("round",pending.str("round")).put("status","pending").put("nickname",r.str("nick")).put("legacy",true))
            }
            current?.rows("receipts")?.filter{it.optLong("uid") !in seen&&it.str("status") in listOf("approved","rejected")}?.forEach{r->
                tasks.put(JSONObject(r.toString()).put("slot",n).put("round",current.str("round")).put("can_warn",false).put("legacy",true))
            }
        }
        try{
            val top=goldAction(token,"receipts","topup_pending",json("slot" to 2))
            top.rows("receipts").forEach{r->tasks.put(JSONObject(r.toString()).put("slot",2).put("round",top.str("round")).put("status","pending").put("legacy",true))}
        }catch(e:ApiError){if(!e.isMissingApi()&&e.detail !in listOf("invalid_slot","invalid slot","unknown_action"))throw e}
        legacyApplications=true
        return json("tasks" to tasks,"count" to (0 until tasks.length()).count{tasks.optJSONObject(it)?.str("status")=="pending"})
    }
    var refreshGeneration by remember(token,role){mutableLongStateOf(0L)}
    var settingsGeneration by remember(token){mutableLongStateOf(0L)}
    var cardPreview by remember(token,section,slot){mutableStateOf<ReceiptBytes?>(null)}
    val thumbnailCache=remember(token,role){object:android.util.LruCache<String,android.graphics.Bitmap>(8*1024*1024){override fun sizeOf(key:String,value:android.graphics.Bitmap)=value.allocationByteCount.coerceAtLeast(1)}}
    val mediaCache=remember(token,role){ReceiptMediaCache()}
    DisposableEffect(thumbnailCache,mediaCache){onDispose{thumbnailCache.evictAll();mediaCache.evictAll()}}
    suspend fun load(background:Boolean=false){val epoch=refreshGeneration;val selectedSection=section;val selectedSlot=slot;val fetched=when(section){"inbox","current_receipts","receipts","topup"->loadApplications();"roster"->goldAction(token,"collections","roster",base());"settings"->goldAction(token,"collections","settings",base());"live"->goldAction(token,"collections","live_settings",base());"staff_directory"->if(role=="superadmin")goldAction(token,"collections","staff_list",JSONObject()) else null;"users","security"->goldAction(token,"collections","users",json("section" to if(noRegistration)"no_registration" else "telegram","page" to page).apply{if(query.isNotBlank())put("query",query.trim())});"archive"->goldAction(token,"receipts","archive");"discipline"->goldAction(token,"receipts","discipline");"audit"->goldAction(token,"collections","audit");else->null};if(epoch!=refreshGeneration||selectedSection!=section||selectedSlot!=slot||(background&&busy))return;if(fetched?.toString()!=data?.toString())data=fetched;if(section in listOf("inbox","current_receipts","receipts","topup"))receiptReady=true;if(selectedSection=="roster"){
            val info=try{goldAction(token,"collections","round_details",json("slot" to selectedSlot))}catch(e:ApiError){if(!e.isMissingApi())throw e;null}
            if(epoch==refreshGeneration&&selectedSection==section&&selectedSlot==slot&&(!background||!busy))roundInfo=info
        }}
    suspend fun task(f:suspend ()->Unit){if(busy)return;refreshGeneration++;busy=true;try{f();error=""}catch(e:CancellationException){throw e}catch(e:Exception){if(e is ApiError&&e.status in listOf(401,403)){snapshots?.forgetStaff();data=null;receiptReady=false};error=goldError(e)}finally{busy=false}}
    LaunchedEffect(token,role,slot,section,page,noRegistration,notice){
        data=if(section in listOf("inbox","current_receipts","receipts","topup"))snapshots?.staff else null;cardPreview=null
        receiptReady=false
        snapshotFlow{busy}.first{!it}
        task{load()}
    }
    val liveChanges=LocalScmCollectionChanges.current
    LaunchedEffect(token,role,section,slot,notice,liveChanges){
        if(section in listOf("inbox","current_receipts","receipts","topup","roster")){
            var seen=liveChanges.value
            while(true){
                scmAwaitCollectionChange(liveChanges,seen,20000)
                // Preserve pending invalidations while a review or viewer is active.
                snapshotFlow{!busy&&command==null&&editor==null&&report==null&&cardPreview==null}.first{it}
                val requested=liveChanges.value
                val epoch=refreshGeneration
                try{load(background=true)}catch(e:CancellationException){throw e}catch(e:Exception){if(e is ApiError&&e.status in listOf(401,403)){snapshots?.forgetStaff();data=null;receiptReady=false}}
                if(epoch==refreshGeneration&&!busy)seen=requested
            }
        }
    }
    fun open(s:String){if(collectionOnly&&!collectionWorkAllowed(role,s)){back();return};if(s=="moderation"){moderation();return};if(s=="notifications"){notifications();return};section=s;onSectionChanged(s);page=0;data=null;error=""}
    val receiptSection=section in listOf("inbox","current_receipts","receipts","topup")
    if(!receiptSection){
    if(section.isBlank())ScmSection("Рабочая панель");ScmCard(Modifier.fillMaxWidth()){Row(Modifier.fillMaxWidth().padding(10.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){ScmGoldMedallion(if(role=="superadmin")R.drawable.ic_scm_crown else R.drawable.ic_scm_staff,diameter=38);Column(Modifier.weight(1f)){Text(staffRoleLabel(role),color=GoldLight,fontWeight=androidx.compose.ui.text.font.FontWeight.Bold);Text(scmTr("Управление SCM Party"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}}}
    };if(error.isNotBlank())ScmBanner(error,true)
    if(section.isBlank()){
        if(isStaffRole(role))GoldInviteAccess(token)
        if(role!="superadmin")GoldProfileRow("Блокировки входа","Ограничения на час",R.drawable.scm_city_lock){open("member_locks")}
        ScmOutline({slot=2;open("roster")},Modifier.fillMaxWidth()){Text("Сбор №2 · состав и запуск черновика")}
        GoldStaffMenu(role, false, {open(it)}, back)
    }else if(section=="super"&&role=="superadmin"){
        GoldInviteAccess(token)
        ScmActionTile("Создать сбор","Режим, состав и публикация",R.drawable.ic_scm_calendar){open("create")}
        ScmOutline({slot=2;open("roster")},Modifier.fillMaxWidth()){Text("Сбор №2 · состав и запуск черновика")}
        GoldLoginLocks(token)
        GoldProfileRow("Сброс логина и пароля","Заявки владельцев SCM ID",R.drawable.scm_city_lock){open("credential_review")}
        StudioButton(token,0L,JSONObject(),null,true)
        GoldStaffMenu(role,true,{open(it)},{open("")})
    }else if(section=="events_admin"&&isStaffRole(role)){
        GoldEventAdmin(token){if(role=="superadmin"){section="artwork";onSectionChanged("artwork")}}
        ScmOutline(back,Modifier.fillMaxWidth()){Text(scmTr("Назад"))}
    }else if(section=="create"){
        ScmSection("Создание сбора");ScmButton({createRound=true},Modifier.fillMaxWidth()){Text(scmTr("Открыть мастер создания"))};ScmOutline(back,Modifier.fillMaxWidth()){Text(scmTr("Назад к сборам"))}
    }else if(section=="rounds"){
        ScmSection("Управление сборами","Выберите действие")
        GoldInviteControls(token)
        ScmTileGrid(listOf(
            ScmTileSpec("Создать сбор","Мастер подготовки",R.drawable.ic_scm_calendar){createRound=true},
            ScmTileSpec("Участники","Перенос, завершение",R.drawable.ic_scm_guests){open("roster")},
            ScmTileSpec("Короткие списки","Теги, игровой оверлей",R.drawable.ic_scm_log){open("shortlists")},
            ScmTileSpec("Места и режимы","Лимиты, билеты и гости",R.drawable.ic_scm_settings){open("settings")},
            ScmTileSpec("Время и реквизиты","Текущий сбор",R.drawable.ic_scm_ticket){open("live")},
            ScmTileSpec("Чеки и заявки","Проверка и докупки",R.drawable.ic_scm_receipt){open("proofs")},
            ScmTileSpec("Пользователи","Поиск и контакты",R.drawable.ic_scm_profile){open("users")},
            ScmTileSpec("Архив чеков","Сохранённые документы",R.drawable.ic_scm_folder){open("archive")}
        ))
        ScmOutline({open("")},Modifier.fillMaxWidth()){Text(scmTr("Назад в панель"))}
    }else if(section=="proofs"){
        ScmSection("Чеки и заявки","Оба сбора и докупки")
        ScmActionTile("Заявки на сборы","Все заявки текущих сборов",R.drawable.ic_scm_receipt){open("inbox")}
        ScmActionTile("Чеки текущего сбора","Новые и подтверждённые",R.drawable.ic_scm_receipt){open("current_receipts")}
        ScmActionTile("Проверка чеков","Выберите сбор №1 или №2",R.drawable.ic_scm_receipt){open("receipts")}
        ScmActionTile("Докупки №2","Дополнительные заявки",R.drawable.ic_scm_ticket){slot=2;open("topup")}
        ScmOutline({open("")},Modifier.fillMaxWidth()){Text(scmTr("Назад в панель"))}
    }else{
        val parent=staffParentSection(section,role)
        if(!receiptSection){
        ScmOutline({if(collectionOnly){if(section in listOf("receipts","topup")||notice!=null)open("inbox") else back()}else open(parent)},Modifier.fillMaxWidth()){ScmGlyph(R.drawable.ic_scm_back);Spacer(Modifier.width(6.dp));Text(scmTr(if(collectionOnly&&(section in listOf("receipts","topup")||notice!=null))"Назад к заявкам" else "Назад в раздел"))}
        }
        if((!collectionOnly||notice==null)&&section in listOf("roster","settings","live","receipts","current_receipts"))ScmTabStrip(listOf("Сбор №1","Сбор №2"),slot-1,!busy){slot=it+1}
        if(!receiptSection&&section !in listOf("member_locks","artwork","releases","shortlists","staff_settings","points","credential_review","recovery_admin","app_review_admin"))ScmOutline({scope.launch{task{snapshots?.invalidate();load()}}},Modifier.fillMaxWidth(),!busy){Text(scmTr("Обновить"))}
    }
    Column(Modifier.fillMaxWidth().then(scmReveal(section,6f)),verticalArrangement=Arrangement.spacedBy(9.dp)){
    when(section){
        "inbox","current_receipts","receipts","topup"->{
            val single=section in listOf("current_receipts","receipts")
            val tasks=data?.rows("tasks").orEmpty().filter{r->(!single||r.optInt("slot")==slot)&&(section!="topup"||r.optLong("topup_id")>0)&&(section!="receipts"||r.optLong("topup_id")==0L)&&(notice==null||staffReceiptMatchesNotice(r,notice))}
            var status by remember(section,notice){mutableIntStateOf(0)}
            val fresh=tasks.count{it.str("status")=="pending"}
            val approved=tasks.count{it.str("status")=="approved"}
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp),verticalAlignment=Alignment.CenterVertically){
                IconButton(onClick={if(collectionOnly){if(section in listOf("receipts","topup")||notice!=null)open("inbox") else back()}else open(staffParentSection(section,role))},modifier=Modifier.size(44.dp)){Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_scm_back),"Назад",Modifier.size(22.dp),tint=MaterialTheme.colorScheme.secondary)}
                Text(when{notice!=null->"Заявка на сбор";section=="topup"->"Докупки №2";single->"Чеки текущего сбора";else->"Чеки на проверку"},Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,fontWeight=androidx.compose.ui.text.font.FontWeight.Bold,color=MaterialTheme.colorScheme.secondary)
                TextButton(onClick={scope.launch{task{snapshots?.invalidate();load()}}},enabled=!busy){Text("Обновить",style=MaterialTheme.typography.labelSmall)}
            }
            if(!receiptReady)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(legacyApplications)ScmBanner("Старый сервер: сведения о проверяющих и выговорах могут быть недоступны.")
            if(data==null){Text("Загружаем заявки…",style=MaterialTheme.typography.bodyMedium)}
            else if(notice==null)ReceiptReviewFilters(fresh,approved,status,!busy&&receiptReady){status=it}
            val visible=if(notice!=null)tasks else tasks.filter{it.str("status")==(if(status==0)"pending" else "approved")}
            if(receiptReady&&data!=null&&visible.isEmpty())ScmBanner(if(notice!=null)"Заявка уже обработана, заменена или недоступна" else "Нет заявок в этой категории")
            visible.distinctBy(::receiptCardKey).forEach{r->key(receiptCardKey(r)){
                val prefix=if(r.optLong("topup_id")>0)"topup_" else ""
                fun openMedia(){scope.launch{task{
                    val mediaKey=applicationMediaArgs(r).toString()
                    if(!r.optBoolean("legacy"))mediaCache.get(mediaKey)?.let{cardPreview=it;return@task}
                    val media=if(!r.optBoolean("legacy")){
                        goldHttp("/receipts/application_media",token,applicationMediaArgs(r),max=20*1024*1024)
                    }else if(r.str("status")=="pending"){
                        val p=staffCardReviewRequest(r){action,args->goldAction(token,"receipts",action,args)}
                        goldHttp("/receipts/"+prefix+"media",token,p,max=20*1024*1024)
                    }else goldHttp("/receipts/current_media",token,applicationMediaArgs(r),max=20*1024*1024)
                    cardPreview=ReceiptBytes(media.bytes,media.mime).also{if(!r.optBoolean("legacy"))mediaCache.put(mediaKey,it)}
                }}}
                fun decide(approve:Boolean){scope.launch{task{
                    var submitted=false
                    try{
                        snapshots?.invalidate()
                        val request=staffCardReviewRequest(r){action,args->goldAction(token,"receipts",action,args)}
                        submitted=true
                        goldAction(token,"receipts",prefix+"review",request.put("approve",approve).put("confirm",true))
                        snapshots?.forgetStaff()
                        // Server accepted the decision; do not keep an actionable stale pending card if the reload fails.
                        data=data?.let{previous->
                            val rows=previous.rows("tasks").filterNot{receiptCardKey(it)==receiptCardKey(r)}
                            JSONObject(previous.toString()).put("tasks",org.json.JSONArray().apply{rows.forEach{put(it)}}).put("count",rows.count{it.str("status")=="pending"})
                        }
                    }catch(e:ApiError){
                        if(e.status!=409){
                            if(submitted){receiptReady=false;snapshots?.forgetStaff();try{load()}catch(cancel:CancellationException){throw cancel}catch(_:Exception){}}
                            throw e
                        }
                        receiptReady=false;snapshots?.forgetStaff();load();changed();onReviewed()
                        throw IllegalStateException("Заявка уже обработана или изменена. Список обновлён.")
                    }catch(e:StaleReceiptCard){
                        snapshots?.forgetStaff();load();changed();onReviewed();throw e
                    }catch(e:CancellationException){throw e}catch(e:Exception){
                        if(submitted){
                            receiptReady=false;snapshots?.forgetStaff()
                            try{load()}catch(cancel:CancellationException){throw cancel}catch(_:Exception){}
                            throw IllegalStateException("Не удалось подтвердить результат операции. Проверьте обновлённый список перед повтором.",e)
                        }
                        throw e
                    }
                    receiptReady=false
                    try{load()}finally{GoldPush.enqueue(ctx);changed();onReviewed()}
                }}}
                GoldApplicationCard(r,role,!busy&&receiptReady,
                    review={openMedia()},
                    preview={openMedia()},
                    warn={command=StaffCommand("receipts","warn",json("approval_id" to r.optLong("approval_id"),"confirm" to true),"Вынести выговор модератору ${r.str("reviewer_name")}? Третье взыскание снимает должность и аннулирует Е.")},
                    token=token,thumbnailCache=thumbnailCache,decision={choice->decide(choice)},mediaCache=mediaCache
                )
            }}
        }
        "activity_summary"->if(role=="superadmin"){
            var activity by remember(token){mutableStateOf<JSONObject?>(null)}
            LaunchedEffect(token,section,settingsGeneration){snapshotFlow{busy}.first{!it};task{activity=goldAction(token,"collections","activity_summary",JSONObject())}}
            ScmSection("Активность участников","Ежедневные отметки «Я здесь»")
            ScmOutline({scope.launch{task{activity=goldAction(token,"collections","activity_summary",JSONObject())}}},Modifier.fillMaxWidth(),!busy){Text("Обновить статистику")}
            activity?.let{d->
                if(d.has("activity_enabled")) Text("Модуль активности: "+if(d.optBoolean("activity_enabled")) "включён" else "выключен")
                if(d.has("gate_enabled")){
                    val gate=d.optBoolean("gate_enabled")
                    Text("Барьер: "+if(gate) "включён" else "выключен")
                    ScmOutline({command=StaffCommand("collections","activity_gate_set",json("enabled" to !gate,"confirm" to true),if(gate) "Выключить барьер «Я здесь»?" else "Включить барьер «Я здесь»?")},Modifier.fillMaxWidth(),!busy){Text(if(gate) "Выключить барьер" else "Включить барьер")}
                }
                Text(d.optString("summary"))
            }
            var checkins by remember(token){mutableStateOf<JSONObject?>(null)}
            fun loadCheckins(page:Int){scope.launch{task{checkins=goldAction(token,"collections","activity_checkins",json("page" to page))}}}
            ScmOutline({loadCheckins(0)},Modifier.fillMaxWidth(),!busy){Text("Список отметившихся сегодня")}
            checkins?.let{d->
                val page=d.optInt("page")
                val pages=d.optInt("pages",1)
                Text("Всего: "+d.optInt("total")+" · Страница "+(page+1)+"/"+pages)
                val rows=d.optJSONArray("rows")
                for(i in 0 until (rows?.length()?:0)){
                    val item=rows?.optJSONObject(i)?:continue
                    val name=item.optString("name","").takeUnless{it.isBlank()||it=="null"}?:item.optString("id")
                    val username=item.optString("username","").takeUnless{it.isBlank()||it=="null"}
                    Text(name+(username?.let{" · @"+it}?:""))
                }
                ScmOutline({loadCheckins(page-1)},Modifier.fillMaxWidth(),!busy&&page>0){Text("Предыдущая страница")}
                ScmOutline({loadCheckins(page+1)},Modifier.fillMaxWidth(),!busy&&page+1<pages){Text("Следующая страница")}
            }
        }
        "broadcast_preview"->if(role=="superadmin"){
            var mode by remember(token){mutableStateOf("normal")}
            var preview by remember(token){mutableStateOf<JSONObject?>(null)}
            ScmSection("Рассылки","Предварительная проверка аудитории")
            listOf("normal" to "Обычная рассылка","update" to "Рассылка обновлений").forEach{(key,label)->
                ScmOutline({mode=key;preview=null},Modifier.fillMaxWidth(),!busy){Text((if(mode==key) "✓ " else "")+label)}
            }
            ScmOutline({scope.launch{task{preview=goldAction(token,"collections","broadcast_preview",json("mode" to mode))}}},Modifier.fillMaxWidth(),!busy){Text("Проверить аудиторию")}
            var savedMedia by remember(token){mutableStateOf(false)}
            var mediaInfo by remember(token){mutableStateOf<JSONObject?>(null)}
            var attachment by remember(token){mutableStateOf<JSONObject?>(null)}
            val pickAttachment=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
                if(uri!=null)scope.launch{task{
                    val mime=ctx.contentResolver.getType(uri).orEmpty()
                    val kind=when{mime.startsWith("image/")->"photo";mime.startsWith("video/")->"video";else->"document"}
                    val bytes=goldFile(ctx,uri,8*1024*1024)
                    attachment=goldHttp("/broadcast/upload?kind="+kind+"&name="+enc("attachment."+when(kind){"photo"->"jpg";"video"->"mp4";else->"bin"}),token,raw=bytes).json()
                    savedMedia=false
                }}
            }
            ScmOutline({pickAttachment.launch(arrayOf("*/*"))},Modifier.fillMaxWidth(),!busy){Text("Загрузить файл (до 8 МБ)")}
            attachment?.let{m->Text("Вложение загружено: "+m.str("kind"));ScmOutline({attachment=null},Modifier.fillMaxWidth(),!busy){Text("Удалить вложение из рассылки")}}
            if(mode=="update"){
                ScmOutline({scope.launch{task{mediaInfo=goldAction(token,"collections","broadcast_saved_media",json())}}},Modifier.fillMaxWidth(),!busy){Text("Проверить сохранённые вложения Telegram")}
                mediaInfo?.let{m->val available=m.optJSONArray("media")?.length()?:0;Text("Сохранённых вложений: $available");ScmOutline({savedMedia=!savedMedia;if(savedMedia)attachment=null},Modifier.fillMaxWidth(),!busy&&available>0){Text(if(savedMedia) "✓ Использовать сохранённое вложение" else "Использовать сохранённое вложение")}}
            }
            var body by remember(token){mutableStateOf("")}
            var sending by remember(token){mutableStateOf(false)}
            var delivery by remember(token){mutableStateOf<JSONObject?>(null)}
            OutlinedTextField(body,{body=it.take(3000);delivery=null},label={Text("Текст рассылки")},modifier=Modifier.fillMaxWidth())
            preview?.let{p->
                Text("Получателей в личных сообщениях: "+p.optInt("recipients"))
                Text(if(p.optString("mode")=="normal") "Дополнительно: основная группа и топик рассылок" else "Дополнительно: топик «Ники и теги»")
                if(p.optInt("recipients")>200) Text("Для большой рассылки используйте Telegram-бота.")
                ScmOutline({sending=true},Modifier.fillMaxWidth(),!busy&&body.isNotBlank()&&p.optInt("recipients")<=200&&(delivery==null||delivery?.optString("status")=="not_started")){Text("Отправить рассылку")}
                if(sending) ScmDialog(onDismissRequest={sending=false},title={Text("Подтвердить рассылку?")},text={Text(body)},confirmButton={ScmButton(onClick={sending=false;val request=json("mode" to p.optString("mode"),"text" to body,"recipients" to p.optInt("recipients"),"saved_media" to (p.optString("mode")=="update"&&savedMedia),"attachment" to attachment?.str("attachment"),"confirm" to true);preview=null;delivery=json("status" to "unknown");scope.launch{task{delivery=goldAction(token,"collections","broadcast_send",request)}}},enabled=!busy){Text("Отправить")}},dismissButton={TextButton(onClick={sending=false}){Text("Отмена")}})
            }
            ScmOutline({scope.launch{task{delivery=goldAction(token,"collections","broadcast_status",json("mode" to mode,"text" to body))}}},Modifier.fillMaxWidth(),!busy&&body.isNotBlank()){Text("Проверить состояние отправки")}
            delivery?.let{r->Text(when(r.optString("status")){"completed"->"Рассылка завершена";"claimed"->"Рассылка принята сервером. Проверьте состояние позже.";"running"->"Рассылка выполняется в фоне";"incomplete"->"Доставка прервана. Требуется проверка.";"not_started"->"Рассылка не запускалась";"unknown"->"Результат неизвестен. Проверьте состояние перед повторной отправкой." ;else->"Результат отправки"});if(r.has("processed"))Text("Обработано: "+r.optInt("processed")+" из "+r.optInt("total"));if(r.has("sent"))Text("Доставлено в личку: "+r.optInt("sent")+" из "+r.optInt("total"));r.rows("destinations").forEach{d->Text("Группа "+d.optLong("chat")+" / "+d.optInt("topic")+": "+if(d.optBoolean("sent")) "доставлено" else "ошибка")}}
        }
        "invite_by_id"->if(role=="superadmin"){
            var target by remember(token){mutableStateOf("")}
            var result by remember(token){mutableStateOf<JSONObject?>(null)}
            var confirmInvite by remember(token){mutableStateOf(false)}
            ScmSection("Приглашение по ID","Одноразовая ссылка на группу SCM Party")
            OutlinedTextField(target,{target=it.filter(Char::isDigit).take(16);result=null},label={Text("Telegram ID")},modifier=Modifier.fillMaxWidth())
            ScmOutline({confirmInvite=true},Modifier.fillMaxWidth(),!busy&&result==null&&(target.toLongOrNull()?:0L)>0L){Text("Пригласить")}
            if(confirmInvite) ScmDialog(onDismissRequest={confirmInvite=false},title={Text("Пригласить $target?")},text={Text("Ссылка действует один час.")},confirmButton={ScmButton(onClick={confirmInvite=false;val uid=target.toLongOrNull();if(uid!=null)scope.launch{task{result=goldAction(token,"collections","invite_by_id",json("uid" to uid,"confirm" to true))}}},enabled=!busy){Text("Подтвердить")}},dismissButton={TextButton(onClick={confirmInvite=false}){Text("Отмена")}})
            result?.let{r->if(r.optBoolean("delivered")) Text("Приглашение отправлено") else {Text("Личное сообщение не доставлено. Отправьте ссылку вручную.");ScmCopyText(r.optString("link"),"Ссылка")}}
        }
        "telegram_bindings"->if(role=="superadmin"){
            var bindings by remember(token){mutableStateOf<JSONObject?>(null)}
            LaunchedEffect(token,section,settingsGeneration){snapshotFlow{busy}.first{!it};task{bindings=goldAction(token,"collections","telegram_bindings",JSONObject())}}
            var bindingKind by remember(token){mutableStateOf("welcome")}
            var bindingChat by remember(token){mutableStateOf("")}
            var bindingTopic by remember(token){mutableStateOf("")}
            var bindingPreview by remember(token){mutableStateOf<JSONObject?>(null)}
            Text("Проверка новой привязки",style=MaterialTheme.typography.titleMedium)
            listOf("welcome" to "Сбор №1","collection_two" to "Сбор №2","nickname" to "Ники и теги","broadcast" to "Рассылки","giveaway" to "Розыгрыши","plus_points" to "Е-баллы").forEach{(kind,label)->
                ScmOutline({bindingKind=kind;bindingPreview=null},Modifier.fillMaxWidth(),!busy){Text((if(bindingKind==kind) "✓ " else "")+label)}
            }
            OutlinedTextField(bindingChat,{bindingChat=it.take(17);bindingPreview=null},label={Text("Полный ID группы (-100…)")},modifier=Modifier.fillMaxWidth())
            OutlinedTextField(bindingTopic,{bindingTopic=it.take(10);bindingPreview=null},label={Text("ID топика")},modifier=Modifier.fillMaxWidth())
            ScmOutline({val chat=bindingChat.toLongOrNull();val topic=bindingTopic.toIntOrNull();if(chat!=null&&topic!=null){scope.launch{task{bindingPreview=goldAction(token,"collections","telegram_binding_preview",json("kind" to bindingKind,"chat" to chat,"topic" to topic))}}}},Modifier.fillMaxWidth(),!busy&&(bindingChat.toLongOrNull()?:0L)<0L&&(bindingTopic.toIntOrNull()?:0)>0){Text("Проверить группу")}
            bindingPreview?.let{p->
                Text("Группа: "+p.optString("title"))
                Text("Права бота проверены. Существование топика отдельно не подтверждено.")
                val matches=p.optString("kind")==bindingKind&&p.optLong("chat")==bindingChat.toLongOrNull()&&p.optInt("topic")==bindingTopic.toIntOrNull()
                ScmOutline({command=StaffCommand("collections","telegram_binding_save",json("kind" to p.optString("kind"),"chat" to p.optLong("chat"),"topic" to p.optInt("topic"),"confirm" to true),"Сохранить привязку "+p.optString("title")+" / "+p.optInt("topic")+"?")},Modifier.fillMaxWidth(),!busy&&matches&&p.optBoolean("forum_verified")){Text("Сохранить привязку")}
            }

            ScmSection("Группы и топики Telegram","Текущие привязки бота")
            ScmOutline({scope.launch{task{bindings=goldAction(token,"collections","telegram_bindings",JSONObject())}}},Modifier.fillMaxWidth(),!busy){Text("Обновить привязки")}
            bindings?.let{b->
                Text("Группа подписки: "+b.optString("subscription_chat","—"))
                listOf("primary" to "Сбор №1","secondary" to "Сбор №2","broadcast" to "Рассылки","nickname" to "Ники и теги","giveaway" to "Розыгрыши","points" to "Е-баллы").forEach{(key,label)->
                    val item=b.optJSONObject(key)
                    Text(label,style=MaterialTheme.typography.titleMedium)
                    Text("Группа: "+(item?.optString("chat","—")?:"—"))
                    Text("Топик: "+(item?.optString("topic","—")?:"—"))
                }
            }
        }
        "combined_backup"->if(role=="superadmin"){
            var confirmBackup by remember(token){mutableStateOf(false)}
            var validation by remember(token){mutableStateOf<JSONObject?>(null)}
            val pickBackup=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
                if(uri!=null)scope.launch{task{
                    validation=null
                    val bytes=goldFile(ctx,uri,48_000_000)
                    validation=goldHttp("/backup/validate",token,raw=bytes,readMs=120000).json()
                }}
            }
            ScmOutline({pickBackup.launch(arrayOf("application/zip","application/octet-stream"))},Modifier.fillMaxWidth(),!busy){Text("Проверить ZIP-архив")}
            validation?.let{v->Text(if(v.optBoolean("valid")) "Архив проверен. Таблиц: "+v.optInt("tables")+", записей: "+v.optLong("rows") else "Архив не подтверждён")}
            Text("Проверка не восстанавливает и не изменяет данные.")
            Text("Единый архив SCM Bot + Clicker",style=MaterialTheme.typography.titleMedium)
            Text("Архив содержит конфиденциальные данные. Храните его приватно. Снимки двух баз не являются единым атомарным снимком.")
            ScmOutline({confirmBackup=true},Modifier.fillMaxWidth(),!busy){Text("Создать ZIP")}
            if(confirmBackup)ScmDialog(onDismissRequest={confirmBackup=false},title={Text("Создать резервную копию?")},text={Text("Данные сервера не изменяются.")},confirmButton={ScmButton(onClick={confirmBackup=false;scope.launch{task{report="SCM Bot + Clicker ZIP" to goldHttp("/reports/combined_backup",token,json("confirm" to true),max=48_000_000,readMs=120000)}}},enabled=!busy){Text("Создать")}},dismissButton={TextButton(onClick={confirmBackup=false}){Text("Отмена")}})
        }
        "bank_reports"->if(role=="superadmin"){
            var from by remember{mutableStateOf(java.time.LocalDate.now().minusDays(7).toString())}
            var to by remember{mutableStateOf(java.time.LocalDate.now().toString())}
            var records by remember(token){mutableStateOf<List<JSONObject>>(emptyList())}
            var cursor by remember(token){mutableStateOf<Long?>(null)}
            val valid=runCatching{java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.parse(from),java.time.LocalDate.parse(to)) in 0L..1096L}.getOrDefault(false)
            ScmSection("Банковская отчётность","Отчёты по взносам; доступ проверяется сервером")
            ScmOutline({scope.launch{task{val r=goldAction(token,"reports","bank_list",JSONObject());records=r.rows("rows");cursor=if(r.isNull("next_before"))null else r.optLong("next_before")}}},Modifier.fillMaxWidth(),!busy){Text("Загрузить список сборов")}
            records.forEach{r->ScmOutline({scope.launch{task{report="Банковский отчёт" to goldHttp("/reports/bank_collection",token,json("collection_id" to r.optLong("id")),max=50_000_000)}}},Modifier.fillMaxWidth(),!busy){Text(r.str("name")+" · "+r.str("created_at"))}}
            if(cursor!=null)ScmOutline({scope.launch{task{val r=goldAction(token,"reports","bank_list",json("before" to cursor));records=records+r.rows("rows");cursor=if(r.isNull("next_before"))null else r.optLong("next_before")}}},Modifier.fillMaxWidth(),!busy){Text("Ещё сборы")}
            OutlinedTextField(from,{from=it.take(10)},label={Text("С даты (ГГГГ-ММ-ДД)")},enabled=!busy)
            OutlinedTextField(to,{to=it.take(10)},label={Text("По дату (ГГГГ-ММ-ДД)")},enabled=!busy)
            ScmOutline({scope.launch{task{report="Банковский отчёт за период" to goldHttp("/reports/bank_period",token,json("from" to from,"to" to to),max=50_000_000)}}},Modifier.fillMaxWidth(),valid&&!busy){Text("Скачать отчёт ZIP")}
        }
        "round_reports"->if(role=="superadmin"){
            var from by remember{mutableStateOf(java.time.LocalDate.now().minusDays(7).toString())}
            var to by remember{mutableStateOf(java.time.LocalDate.now().toString())}
            var before by remember(slot,from,to){mutableStateOf<Long?>(null)}
            var records by remember(slot,from,to){mutableStateOf<List<JSONObject>>(emptyList())}
            val valid=runCatching{java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.parse(from),java.time.LocalDate.parse(to)) in 0L..1096L}.getOrDefault(false)
            ScmSection("Архив сборов","Снимки и история событий")
            ScmTabStrip(listOf("Сбор №1","Сбор №2"),slot-1,!busy){slot=it+1}
            OutlinedTextField(from,{from=it.take(10)},label={Text("С даты (ГГГГ-ММ-ДД)")},enabled=!busy)
            OutlinedTextField(to,{to=it.take(10)},label={Text("По дату (ГГГГ-ММ-ДД)")},enabled=!busy)
            ScmOutline({scope.launch{task{val r=goldAction(token,"reports","round_snapshots",json("slot" to slot,"from" to from,"to" to to));records=r.rows("rows");before=if(r.isNull("next_before"))null else r.optLong("next_before")}}},Modifier.fillMaxWidth(),valid&&!busy){Text("Найти снимки")}
            records.forEach{r->ScmOutline({scope.launch{task{report="Снимок сбора №$slot" to goldHttp("/reports/round_snapshot_pdf",token,json("slot" to slot,"backup_id" to r.optLong("id")),max=50_000_000)}}},Modifier.fillMaxWidth(),!busy){Text(r.str("created_at")+" · "+r.str("label"))}}
            if(before!=null)ScmOutline({scope.launch{task{val r=goldAction(token,"reports","round_snapshots",json("slot" to slot,"from" to from,"to" to to,"before" to before));records=records+r.rows("rows");before=if(r.isNull("next_before"))null else r.optLong("next_before")}}},Modifier.fillMaxWidth(),valid&&!busy){Text("Ещё снимки")}
            ScmOutline({scope.launch{task{report="Архив событий сбора №$slot" to goldHttp("/reports/round_archive_pdf",token,json("slot" to slot,"from" to from,"to" to to),max=50_000_000)}}},Modifier.fillMaxWidth(),valid&&!busy){Text("Скачать архив событий PDF")}
            ScmBanner("Архив событий не является банковским отчётом.")
        }
        "shortlists"->GoldShortlists(token,role,actorId)
        "staff_settings"->{ScmSection("Настройки рабочей панели");GoldOverlayPermission(actorId)}
        "roster"->{ScmOutline({val round=data?.optJSONArray("rounds")?.optString(slot-1).orEmpty();if(round.isNotBlank()&&data?.optBoolean("open")==true){exportSlot=slot to round;exportRoster.launch("SCM-round-$slot.json")}},Modifier.fillMaxWidth(),!busy&&data?.optBoolean("open")==true&&exportSlot==null){Text("Экспорт подтверждённых участников (JSON)")};ScmOutline({val round=data?.optJSONArray("rounds")?.optString(slot-1).orEmpty();if(round.isNotBlank()&&data?.optBoolean("open")==true){exportSlot=slot to round;exportExcel.launch("SCM-round-$slot.xlsx")}},Modifier.fillMaxWidth(),!busy&&data?.optBoolean("open")==true&&exportSlot==null){Text("Экспорт подтверждённых участников (Excel)")};roundInfo?.let{info->ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){GoldRoundSummary(info);GoldRoundTerms(info)}}};data?.let{d->val round=d.optJSONArray("rounds")?.optString(slot-1).orEmpty();val target=d.optJSONArray("rounds")?.optString(2-slot).orEmpty();d.rows("participants").forEach{r->ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp)){ScmParticipant(r.str("nick"),r.str("tag"),r.str("role"),r.str("source"),staffRole=r.str("staff_role"));Text(r.str("status"));if(r.str("role")!="guest")Text((if(r.str("role")=="donat")"Билетов: " else "Алмазов: ")+r.optInt("amount"));ScmOutline({rosterProfile=r},Modifier.fillMaxWidth()){Text(scmTr("Открыть профиль"))};val p=base().put("round",round).put("uid",r.optLong("user_id")).put("role",r.str("role")).put("amount",r.optInt("amount")).put("status",r.str("raw_status")).put("confirm",true);GoldRosterActions(!busy,target.isNotBlank(),{command=StaffCommand("collections","remove",p,"Удалить участника с положенным возвратом?")},{command=StaffCommand("collections","move",JSONObject(p.toString()).put("target_round",target),"Перенести в сбор №${3-slot}?")})}}};if(slot==1&&!d.optBoolean("open"))ScmOutline({createRound=true},Modifier.fillMaxWidth(),!busy){Text(scmTr("Открыть сбор №1"))};if(slot==2&&!d.optBoolean("open"))ScmOutline({createRound=true},Modifier.fillMaxWidth(),!busy){Text(scmTr("Подготовить сбор №2"))};if(slot==2&&!d.optBoolean("open"))ScmOutline({scope.launch{task{val q=goldAction(token,"collections","open_preview",base());command=StaffCommand("collections","open_round",base().put("revision",q.str("revision")).put("confirm",true),"Открыть подготовленный сбор №2? ${q.str("time")}")}}},Modifier.fillMaxWidth(),!busy){Text(scmTr("Открыть подготовленный сбор №2"))};if(round.isNotBlank()&&d.optBoolean("open")){if(role=="superadmin")ScmButton({manualRound=round},Modifier.fillMaxWidth(),!busy){Text(scmTr("Добавить участника"))};ScmOutline({command=StaffCommand("collections","random_draw",base().put("round",round).put("confirm",true),"Запустить рандомайзер?")},Modifier.fillMaxWidth(),!busy){Text(scmTr("Рандомайзер"))};if(d.optBoolean("test_mode")){ScmBanner("Тестовый сбор · предварительная запись");ScmButton({command=StaffCommand("collections","test_to_real",base().put("round",round).put("confirm",true),"Перевести сбор №$slot в реальный и запросить чеки?")},Modifier.fillMaxWidth(),!busy){Text("Перевести в реальный сбор")}};for((a,label) in if(d.optBoolean("test_mode"))listOf("cancel_round" to "Отменить тестовый сбор") else listOf("cancel_round" to "Отменить сбор с возвратами","finish_round" to "Завершить сбор"))ScmOutline({reason="";command=StaffCommand("collections",a,base().put("round",round).put("confirm",true).put("manual_refunds_ack",true),label)},Modifier.fillMaxWidth(),!busy){Text(label)}}}}

        "settings"->{data?.let{d->val v=d.optJSONObject("values")?:JSONObject();listOf("max_donat" to "Места дилеров","max_ruby" to "Места спонсоров","max_guest" to "Места гостей","max_tickets" to "Всего билетов","min_tickets" to "Минимум билетов","min_ruby" to "Минимум алмазов","price_per_ticket" to "Цена билета").forEach{(k,label)->ScmActionTile(label,v.optInt(k).toString(),R.drawable.ic_scm_calendar,!busy){editor=json("type" to "threshold","code" to k,"label" to label,"previous" to v.optInt(k),"round" to d.str("round"))}};d.optJSONObject("guest_config")?.let{g->ScmActionTile("Режим гостей",g.str("mode"),R.drawable.ic_scm_guests,!busy){editor=json("type" to "guest","previous" to g,"round" to d.str("round"))}}}}
        "live"->{data?.let{d->
            ScmSection("Время и реквизиты","Сбор №$slot")
            ScmOutline({scope.launch{task{editor=goldAction(token,"collections","collector_get",base()).put("type","collector")}}},Modifier.fillMaxWidth(),!busy&&d.optBoolean("can_edit_announcement",true)){Text(scmTr("Изменить собирателя"))}
            val locked=d.str("locked_reason")
            val paymentLocked=d.str("payment_locked_reason")
            if(locked.isNotBlank())ScmBanner("$locked. Доступен просмотр сохранённых настроек.")
            ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text(scmTr("Время начала"),color=GoldLight,style=MaterialTheme.typography.titleSmall)
                Text(d.str("time").ifBlank{"Не настроено"})
                Text(scmTr("Анонс"),color=GoldLight,style=MaterialTheme.typography.titleSmall)
                Text(d.str("announcement").ifBlank{"Не настроен"},style=MaterialTheme.typography.bodyMedium)
                ScmOutline({editor=JSONObject(d.toString()).put("type","announcement")},Modifier.fillMaxWidth(),!busy&&d.optBoolean("can_edit_announcement",true)){Text(scmTr("Изменить время и анонс"))}
                ScmOutline({command=StaffCommand("collections","live_republish",json("slot" to slot,"round" to d.str("round"),"revision" to d.str("revision"),"confirm" to true),"Повторно опубликовать анонс сбора №$slot в Telegram?")},Modifier.fillMaxWidth(),!busy&&d.optBoolean("can_edit_announcement")&&d.str("round").isNotBlank()){Text(scmTr("Повторить анонс в Telegram"))}
            }}
            ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text(scmTr("Реквизиты"),color=GoldLight,style=MaterialTheme.typography.titleSmall)
                Text(when(d.str("method")){"sbp"->"СБП";"ip"->"ИП";"self_employed"->"Самозанятый";else->d.str("method").ifBlank{"Не настроено"}})
                Text(d.str("details").ifBlank{"Реквизиты не указаны"},style=MaterialTheme.typography.bodyMedium)
                if(paymentLocked.isNotBlank()&&paymentLocked!=locked)ScmBanner(paymentLocked)
                ScmOutline({editor=JSONObject(d.toString()).put("type","payment")},Modifier.fillMaxWidth(),!busy&&d.optBoolean("can_edit_payment",true)){Text(scmTr("Изменить реквизиты"))}
            }}
        }}
        "users","security"->{
            if(role=="superadmin")GoldManualRegistration(token,busy){registeredId->
                query=registeredId.toString()
                noRegistration=false
                page=0
                scope.launch{task{load()}}
            }
            OutlinedTextField(query,{query=it.take(80)},label={Text(scmTr("Ник / тег / ID"))},modifier=Modifier.fillMaxWidth());ScmSettingSwitch("Без регистрации","Внешние профили",noRegistration){noRegistration=it;page=0};ScmButton({page=0;scope.launch{task{load()}}},Modifier.fillMaxWidth(),!busy){Text(scmTr("Найти"))};data?.rows("rows")?.forEach{u->ScmActionTile(u.str("nick").ifBlank{u.str("name")},"${u.str("tag")} · ${staffRoleLabel(u.str("role"))}${if(u.optBoolean("blocked"))" · Заблокирован" else ""}",R.drawable.ic_scm_profile){chosenUser=u;reason=""}};Row{TextButton(enabled=page>0&&!busy,onClick={page--}){Text(scmTr("Назад"))};TextButton(enabled=page+1<(data?.optInt("pages")?:0)&&!busy,onClick={page++}){Text(scmTr("Далее"))}}}
        "staff_directory"->{if(role=="superadmin"){ScmSection("Состав администрации");data?.let{d->Text("Суперадминистраторов: ${d.optJSONArray("superadmins")?.length()?:0} · Администраторов: ${d.optJSONArray("moderators")?.length()?:0}");for(key in listOf("superadmins","moderators")){ScmSection(if(key=="superadmins")"Суперадминистраторы" else "Администраторы");val ids=d.optJSONArray(key);for(i in 0 until (ids?.length()?:0)){val uid=ids!!.optLong(i);ScmCopyText(uid.toString(),"Telegram ID");ScmOutline({query=uid.toString();noRegistration=false;open("security")},Modifier.fillMaxWidth(),!busy){Text(scmTr("Открыть профиль")+" · "+uid)}}}};ScmOutline({open("security")},Modifier.fillMaxWidth()){Text(scmTr("Назначения и блокировки"))}}}
        "points"->{if(isStaffRole(role))GoldPointsList(token)}
        "credential_review"->if(role=="superadmin")GoldReviewQueue(token)
        "member_locks"->if(isStaffRole(role))GoldReviewQueue(token,locksOnly=true)
        "recovery_admin"->{if(role=="superadmin")GoldRecoveryAdmin(token)}
        "app_review_admin"->{if(role=="superadmin")GoldAppReviewAdmin(token)}
        "artwork"->{if(role=="superadmin")GoldArtworkAdmin(token,artworkSelection,onArtworkConsumed,pickArtwork)}
        "archive"->{data?.rows("receipts")?.forEach{r->ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp)){GoldReceiptSummary(r,r.optInt("slot"),true);if(!r.optBoolean("has_receipt"))Text(scmTr("Файл чека не сохранён"),style=MaterialTheme.typography.bodySmall);if(r.optBoolean("has_receipt"))ScmOutline({scope.launch{task{val res=goldHttp("/receipts/archive_media",token,json("id" to r.optLong("id")),max=20*1024*1024);report="Архивный чек" to res}}},enabled=!busy){Text(scmTr("Открыть чек"))}}}}}
        "discipline"->{data?.rows("approvals")?.forEach{r->ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp)){Text(scmTr("Одобрение №")+"${r.optLong("id")} · администратор ${r.optLong("admin")}");Text(scmTr("Уровень: ")+"${r.optInt("level")}");ScmOutline({command=StaffCommand("receipts","warn",json("approval_id" to r.optLong("id"),"confirm" to true),"Вынести выговор? Третье взыскание снимает должность и аннулирует Е.")},enabled=!busy){Text(scmTr("Выговор"))}}}}}
        "audit"->{data?.rows("audit")?.forEach{r->Text("${r.str("action")} · Сбор №${r.optInt("slot")} · ${r.optLong("actor")}");HorizontalDivider()}}
        "releases"->GoldUpdatePanel(token,role)
    }
    }
    cardPreview?.let{GoldCardReceiptViewer(ctx,it){cardPreview=null}}
    rosterProfile?.let{r->GoldRosterProfile(r,true,token){rosterProfile=null}}
    chosenUser?.let{u->ScmDialog(onDismissRequest={chosenUser=null},title={Text(u.str("nick"))},text={Column(Modifier.verticalScroll(rememberScrollState())){Text(u.str("name").ifBlank{u.str("nick")});Text(scmTr("Игровой ник"));ScmCopyText(u.str("nick"),"Игровой ник");Text(scmTr("Игровой тег"));ScmCopyText(u.str("tag"),"Игровой тег");Text("Telegram ID");ScmCopyText(u.optLong("uid").toString(),"ID");if(!noRegistration&&u.optLong("uid")>0)ScmTelegramContact(u.str("username"),u.optLong("uid"));GoldStaffContact(token,u.optLong("uid"));if(role=="superadmin"&&u.optLong("uid")>0&&u.str("role")!="superadmin")GoldDeviceReview(token,u.optLong("uid"));if(!noRegistration&&!u.optBoolean("blocked")&&u.optLong("uid")>0&&u.str("role")=="user")GoldIssueLogin(token,u.optLong("uid"));if(role=="superadmin"&&section=="security"&&u.optBoolean("blocked")){Text(scmTr("Доступ ко всем сервисам SCM заблокирован"));Text(scmTr("Причина блокировки")+": "+u.str("block_reason").ifBlank{"Не указана"});if(u.optLong("block_actor")>0){Text(scmTr("Автор блокировки"));ScmCopyText(u.optLong("block_actor").toString(),"ID")};if(u.has("can_unblock")&&!u.optBoolean("can_unblock"))Text(scmTr("Снять блокировку может только её инициатор"))};if(role=="superadmin"&&section=="security")OutlinedTextField(reason,{reason=it.take(500)},label={Text(scmTr("Причина"))});if(role=="superadmin"&&section=="security"&&u.str("role")=="user"&&!u.optBoolean("blocked")&&u.optLong("uid")>0)TextButton(enabled=reason.isNotBlank(),onClick={chosenUser=null;command=StaffCommand("collections","block",json("uid" to u.optLong("uid"),"reason" to reason,"confirm" to true),"Заблокировать? Обе заявки и Е будут аннулированы без возврата.")}){Text(scmTr("Заблокировать"))};if(role=="superadmin"&&section=="security"&&u.optBoolean("blocked")&&u.optLong("uid")>0&&(!u.has("can_unblock")||u.optBoolean("can_unblock")))TextButton(enabled=reason.isNotBlank(),onClick={chosenUser=null;command=StaffCommand("collections","unblock",json("uid" to u.optLong("uid"),"reason" to reason,"confirm" to true),"Снять блокировку? Это доступно только тому, кто её установил. Заявки и баллы не восстанавливаются.")}){Text(scmTr("Разблокировать"))};if(role=="superadmin"&&section=="security"&&u.str("role")!="superadmin"&&u.optLong("uid")>0)TextButton(enabled=reason.isNotBlank(),onClick={chosenUser=null;val old=u.str("role")=="admin";command=StaffCommand("collections","staff_role",json("uid" to u.optLong("uid"),"reason" to reason,"previous" to old,"value" to !old,"confirm" to true),if(old)"Снять модератора?" else "Назначить модератора?")}){Text(scmTr(if(u.str("role")=="admin")"Снять модератора" else "Назначить модератором"))}}},confirmButton={TextButton(onClick={chosenUser=null}){Text(scmTr("Закрыть"))}})}
    command?.let{c->val lifecycle=c.action in listOf("cancel_round","finish_round");ScmDialog(onDismissRequest={command=null},title={Text(c.title)},text={Column{if(lifecycle){OutlinedTextField(reason,{reason=it.take(500)},label={Text(scmTr("Причина"))});if(c.action=="cancel_round")Text(scmTr("Е и пропуска возвращаются автоматически. Денежные возвраты выполняются вручную."))}else Text(scmTr("Подтвердите операцию. Не повторяйте при неопределённом результате до проверки состояния."))}},confirmButton={ScmButton(enabled=!busy&&(c.action!="manual_add"||role=="superadmin")&&(!lifecycle||reason.isNotBlank()),onClick={command=null;scope.launch{task{if(lifecycle)c.body.put("reason",reason.trim());goldAction(token,c.group,c.action,c.body);if(c.action in listOf("activity_gate_set","telegram_binding_save"))settingsGeneration++;load();changed()}}}){Text(scmTr("Подтвердить"))}},dismissButton={TextButton(onClick={command=null}){Text(scmTr("Отмена"))}})}
    editor?.let{e->GoldStaffEditor(e,slot,{editor=null}){c->editor=null;command=c}}
    if(role=="superadmin")manualRound?.let{round->GoldManualAdd(token,slot,round,roundInfo,{manualRound=null}){manualRound=null;command=it}}
    if(createRound)GoldWizard(token,slot,{createRound=false}){createRound=false;command=it}
    report?.let{(name,res)->val extension=when(res.mime){"application/pdf"->"pdf";"application/zip"->"zip";"image/png"->"png";"image/webp"->"webp";else->"jpg"};val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(res.mime.ifBlank{"application/octet-stream"})){uri->if(uri!=null)scope.launch{task{kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){ctx.contentResolver.openOutputStream(uri)?.use{it.write(res.bytes)}?:error("Не удалось сохранить")};report=null}}};ScmDialog(onDismissRequest={report=null},wide=true,title={Text(name)},text={Column{if(name=="Архивный чек"||name=="Чек текущего сбора")GoldArchivedProof(ctx,ReceiptBytes(res.bytes,res.mime)) else Text(scmTr("Документ готов к сохранению"))}},confirmButton={ScmButton({save.launch(if(name=="SCM Bot + Clicker ZIP") "SCM_Bot_Clicker_"+java.text.SimpleDateFormat("yyyyMMdd_HHmmss",java.util.Locale.US).format(java.util.Date())+".zip" else "SCM-report.$extension")}){Text(scmTr("Сохранить"))}},dismissButton={TextButton(onClick={report=null}){Text(scmTr("Закрыть"))}})}
}
@Composable private fun GoldStaffEditor(e:JSONObject,slot:Int,close:()->Unit,submit:(StaffCommand)->Unit){
    val type=e.str("type");val old=e.optJSONObject("previous")?:JSONObject();var value by remember{mutableStateOf(e.optInt("previous").toString())};var mode by remember{mutableStateOf(old.str("mode").ifBlank{"none"})};var limit by remember{mutableStateOf(old.optInt("limit").toString())};var cost by remember{mutableStateOf(old.optInt("cost").toString())};var auto by remember{mutableStateOf(old.optBoolean("auto"))};var time by remember{mutableStateOf(e.str("time"))};var text by remember{mutableStateOf(e.str("announcement"))};var method by remember{mutableStateOf(e.str("method").ifBlank{"sbp"})};var phone by remember{mutableStateOf("")};var bank by remember{mutableStateOf("")};var comment by remember{mutableStateOf("")};var collectorNick by remember{mutableStateOf(e.str("nick"))};var collectorTag by remember{mutableStateOf(e.str("tag"))}
    ScmDialog(onDismissRequest=close,title={Text(scmTr("Настройки сбора №")+"$slot")},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){when(type){"collector"->{OutlinedTextField(collectorNick,{collectorNick=it.take(64)},label={Text(scmTr("Игровой ник собирателя"))});OutlinedTextField(collectorTag,{collectorTag=it.take(64)},label={Text(scmTr("Игровой тег собирателя"))})};"threshold"->OutlinedTextField(value,{value=it.filter(Char::isDigit)},label={Text(e.str("label"))});"guest"->{listOf("e" to "За ебалы","random" to "Рандомайзер","none" to "Без гостей").forEach{(k,label)->Row{RadioButton(mode==k,{mode=k});Text(label)}};if(mode!="none")OutlinedTextField(limit,{limit=it.filter(Char::isDigit).take(4)},label={Text(scmTr("Мест"))});if(mode=="e")OutlinedTextField(cost,{cost=it.filter(Char::isDigit).take(10)},label={Text(scmTr("Стоимость Е"))});if(mode=="random")ScmSettingSwitch("Авторандомайзер","",auto){auto=it}};"announcement"->{OutlinedTextField(time,{time=it},label={Text(scmTr("ЧЧ:ММ"))});OutlinedTextField(text,{text=it.take(2400)},label={Text(scmTr("Анонс"))})};"payment"->{Text(scmTr("Текущие реквизиты: ")+"${e.str("details")}");OutlinedTextField(method,{method=it},label={Text(scmTr("Способ оплаты"))});OutlinedTextField(phone,{phone=it},label={Text(scmTr("Телефон / счёт"))});OutlinedTextField(bank,{bank=it},label={Text(scmTr("Банк"))});OutlinedTextField(comment,{comment=it},label={Text(scmTr("Комментарий"))})}}}},confirmButton={ScmButton(enabled=when(type){"collector"->collectorNick.trim().length in 2..64&&collectorTag.trim().length in 1..64;"threshold"->value.toIntOrNull()!=null;"guest"->validGuestEditor(mode,limit,cost);"announcement"->validStaffTime(time)&&text.isNotBlank();else->phone.isNotBlank()&&bank.isNotBlank()},onClick={val p=json("slot" to slot,"round" to e.str("round"),"confirm" to true);val a=when(type){"collector"->{p.put("round_token",e.str("round_token")).put("nick",collectorNick.trim()).put("tag",collectorTag.trim());"collector_set"};"threshold"->{p.put("code",e.str("code")).put("previous",e.optInt("previous")).put("value",value.toInt());"threshold"};"guest"->{p.put("previous",old).put("value",json("mode" to mode,"limit" to if(mode=="none")0 else limit.toInt(),"cost" to if(mode=="e")cost.toInt() else 0,"auto" to (mode=="random"&&auto)));"guest_config"};"announcement"->{p.put("revision",e.str("revision")).put("time",time).put("announcement",text);"live_announcement"};else->{p.put("revision",e.str("revision")).put("method",method).put("phone",phone).put("bank",bank).put("comment",comment);"live_payment"}};submit(StaffCommand("collections",a,p,"Сохранить настройки?"))}){Text(scmTr("Сохранить"))}},dismissButton={TextButton(onClick=close){Text(scmTr("Отмена"))}})
}
@Composable private fun GoldWizard(token:String,initial:Int,close:()->Unit,submit:(StaffCommand)->Unit){
    var slot by remember{mutableIntStateOf(initial)};var mode by remember{mutableStateOf("manual")};var category by remember{mutableStateOf("both")};var guest by remember{mutableStateOf("none")};var auto by remember{mutableStateOf(false)};val fields=remember{mutableStateMapOf<String,String>()};var preview by remember{mutableStateOf<JSONObject?>(null)};var error by remember{mutableStateOf("")};var busy by remember{mutableStateOf(false)};val scope=rememberCoroutineScope()
    val names=listOf("start_time" to "Время ЧЧ:ММ","announcement_text" to "Анонс","collector_nick" to "Ник собирателя","collector_tag" to "Тег собирателя","max_donat" to "Места дилеров","max_ruby" to "Места спонсоров","max_guest" to "Места гостей","min_tickets" to "Минимум билетов","min_ruby" to "Минимум алмазов","max_tickets" to "Всего билетов","payment_method" to "Способ оплаты (sbp/ip/self_employed)","payment_phone" to "Телефон / счёт","payment_bank" to "Банк","payment_comment" to "Комментарий","ticket_price" to "Цена билета","party_count" to "Номер вечеринки","guest_e_cost" to "Цена гостя Е")
    val numeric=setOf("max_donat","max_ruby","max_guest","min_tickets","min_ruby","max_tickets","ticket_price","party_count","guest_e_cost")
    fun fieldEnabled(k:String)=staffWizardFieldEnabled(mode,category,guest,k)
    fun payload():JSONObject{val s=json("mode" to mode,"guest_admission_mode" to guest,"auto_randomizer_enabled" to (guest=="random"&&auto));names.forEach{(k,_)->val v=if(fieldEnabled(k))fields[k].orEmpty() else "";s.put(k,if(k in numeric)v.toIntOrNull()?:0 else v)};return json("slot" to slot,"settings" to s)}
    var step by remember{mutableIntStateOf(0)}
    val groups=listOf("Расписание и организатор","Места и условия","Оплата и гости")
    val scroll=rememberScrollState()
    LaunchedEffect(step,preview){scroll.scrollTo(0)}
    ScmDialog(onDismissRequest={if(!busy)close()},wide=true,title={Text(if(preview!=null)"Проверка сбора №$slot" else "Подготовка сбора")},text={
        Column(Modifier.fillMaxWidth().heightIn(max=(androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp*.48f).dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(if(preview!=null)"Итоговые параметры" else "Шаг ${step+1} из 3 · ${groups[step]}",color=GoldLight,style=MaterialTheme.typography.titleMedium)
            LinearProgressIndicator(progress={if(preview!=null)1f else (step+1)/4f},modifier=Modifier.fillMaxWidth())
            Column(Modifier.weight(1f,fill=false).verticalScroll(scroll),verticalArrangement=Arrangement.spacedBy(8.dp)){
                if(error.isNotBlank())ScmBanner(error,true)
                if(preview!=null){
                    Text(scmTr("Настройки проверены сервером"),color=GoldLight)
                    Text(scmTr("Сбор №")+"$slot · ${when(mode){"manual"->"Ручной";"test"->"Тестовый";else->"Автоматический"}}")
                    names.filter{fieldEnabled(it.first)&&it.first!="payment_phone"&&it.first!="payment_comment"}.forEach{(k,label)->val value=fields[k].orEmpty();if(value.isNotBlank())Text("$label: $value")}
                    Text(if(slot==1)scmTr("Будет опубликован анонс") else scmTr("Будет сохранён черновик"))
                }else{
                    if(step==0){
                        ScmTabStrip(listOf("Дневной №1","Вечерний №2"),slot-1){slot=it+1}
                        ScmTabStrip(listOf("Ручной","Авто","Тестовый"),listOf("manual","auto","test").indexOf(mode)){mode=listOf("manual","auto","test")[it];if(mode!="auto"&&category=="ruby"&&guest=="random")guest="none"}
                        if(mode=="test")ScmBanner("Предварительная запись без оплаты и чеков. После перевода в реальный сбор потребуется подтверждение оплаты.")
                        if(mode!="auto"){
                            Text("Тип сбора",color=GoldLight)
                            listOf("donat" to "Только дилеры","ruby" to "Только спонсоры","both" to "Дилеры и спонсоры").forEach{(key,label)->Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){RadioButton(category==key,{category=key;if(key=="ruby"&&guest=="random")guest="none"});Text(label)}}
                        }
                    }
                    val selected=when(step){0->names.take(4);1->names.subList(4,10).filter{it.first!="max_guest"};else->names.drop(10)}
                    selected.filter{fieldEnabled(it.first)}.forEach{(k,label)->
                        if(k=="payment_method"){
                            Text(scmTr("Способ оплаты"),color=GoldLight)
                            listOf("sbp" to "СБП","ip" to "ИП","self_employed" to "Самозанятый").forEach{(key,name)->Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){RadioButton(fields[k]==key,{fields[k]=key});Text(name)}}
                        }else if(k!="guest_e_cost"||guest=="e"){
                            OutlinedTextField(fields[k].orEmpty(),{fields[k]=if(k in numeric)it.filter(Char::isDigit).take(10)else it.take(2400)},label={Text(label)},modifier=Modifier.fillMaxWidth(),singleLine=k !in listOf("announcement_text","payment_comment"))
                        }
                    }
                    if(step==2){
                        Text(scmTr("Режим гостей"),color=GoldLight)
                        listOf("none" to "Без гостей","e" to "За ебалы","random" to "Рандомайзер").filter{it.first!="random"||mode=="auto"||category!="ruby"}.forEach{(k,label)->Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){RadioButton(guest==k,{guest=k});Text(label)}}
                        if(guest!="none")OutlinedTextField(fields["max_guest"].orEmpty(),{fields["max_guest"]=it.filter(Char::isDigit).take(4)},label={Text("Места гостей")},modifier=Modifier.fillMaxWidth())
                        if(guest=="random")ScmSettingSwitch("Авторандомайзер","",auto){auto=it}
                    }
                }
                if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
    },confirmButton={ScmButton(enabled=!busy,onClick={
        if(preview!=null){val p=payload().put("revision",preview!!.str("revision")).put("confirm",true);submit(StaffCommand("collections",if(slot==1)"open_round" else "wizard_save",p,if(slot==1)"Опубликовать сбор №1?" else "Сохранить черновик №2?"))}
        else if(step<2){step++;error=""}
        else scope.launch{busy=true;try{preview=goldAction(token,"collections","wizard_preview",payload());error=""}catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}finally{busy=false}}
    }){Text(if(preview!=null)"Продолжить" else if(step<2)"Далее" else "Предпросмотр")}},dismissButton={TextButton(enabled=!busy,onClick={if(preview!=null)preview=null else if(step>0){step--;error=""}else close()}){Text(if(step==0&&preview==null)scmTr("Отмена") else scmTr("Назад"))}})
}
@Composable private fun GoldManualAdd(token:String,slot:Int,round:String,roundInfo:JSONObject?,close:()->Unit,submit:(StaffCommand)->Unit){
    val roles=listOf("guest" to "Гость","donat" to "Дилер","ruby" to "Спонсор").filter{(key,_)->roundInfo!=null&&roundRoleEnabled(roundInfo,when(key){"donat"->"dealer";"ruby"->"sponsor";else->"guest"})}
    var tag by remember{mutableStateOf("")};var user by remember{mutableStateOf<JSONObject?>(null)};var matches by remember{mutableStateOf<List<JSONObject>>(emptyList())};var searching by remember{mutableStateOf(false)};var role by remember(round,roles){mutableStateOf(roles.firstOrNull()?.first.orEmpty())};var amount by remember{mutableStateOf("1")};var reason by remember{mutableStateOf("")};var checked by remember{mutableStateOf(false)};var error by remember{mutableStateOf("")};val scope=rememberCoroutineScope()
    ScmDialog(onDismissRequest=close,title={Text(scmTr("Добавить участника в сбор №")+"$slot")},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){if(error.isNotBlank())ScmBanner(error,true);OutlinedTextField(tag,{tag=it.take(50);user=null;matches=emptyList();error=""},label={Text(scmTr("Игровой тег"))});ScmOutline({scope.launch{if(searching)return@launch;searching=true;user=null;matches=emptyList();error="";try{val requestedTag=tag.trim();val found=goldAction(token,"collections","find_participant",json("slot" to slot,"tag" to requestedTag)).rows("rows");if(tag.trim()==requestedTag){user=null;matches=found;error=""}}catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}finally{searching=false}}},enabled=tag.isNotBlank()&&!searching){Text(scmTr("Найти профиль"))};matches.forEach{r->TextButton(onClick={user=r}){Text("${if(user==r)"✓ " else ""}${r.str("nick")} · ${r.str("tag")} · ID ${r.optLong("uid")}")}};roles.forEach{(k,label)->Row{RadioButton(role==k,{role=k;checked=false});Text(label)}};if(role!="guest"){OutlinedTextField(amount,{amount=it.filter(Char::isDigit)},label={Text(scmTr("Количество"))});ScmSettingSwitch("Оплата / подтверждение проверены","Проверка выполнена отдельно",checked){checked=it}};OutlinedTextField(reason,{reason=it.take(500)},label={Text(scmTr("Причина ручного добавления"))})}},confirmButton={ScmButton(enabled=!searching&&roles.any{it.first==role}&&tag.isNotBlank()&&reason.isNotBlank()&&((user?.optLong("uid")?:0L)>0L)&&(role=="guest"||(checked&&amount.toIntOrNull()?.let{it>0}==true)),onClick={val p=json("slot" to slot,"round" to round,"role" to role,"amount" to if(role=="guest")1 else amount.toInt(),"tag" to tag.trim(),"reason" to reason.trim(),"confirm" to true,"external_payment_confirmed" to checked,"uid" to user!!.optLong("uid"));submit(StaffCommand("collections","manual_add",p,"Подтвердить ручное добавление?"))}){Text(scmTr("Добавить"))}},dismissButton={TextButton(onClick=close){Text(scmTr("Отмена"))}})
}

@Composable internal fun GoldRosterActions(enabled:Boolean,canMove:Boolean,remove:()->Unit,move:()->Unit){
    BoxWithConstraints(Modifier.fillMaxWidth()){
        if(maxWidth>=250.dp&&androidx.compose.ui.platform.LocalDensity.current.fontScale<=1.3f){
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                ScmOutline(remove,Modifier.weight(1f),enabled){Text(scmTr("Удалить"))}
                ScmOutline(move,Modifier.weight(1f),enabled&&canMove){Text(scmTr("Перенести"))}
            }
        }else Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
            ScmOutline(remove,Modifier.fillMaxWidth(),enabled){Text(scmTr("Удалить"))}
            ScmOutline(move,Modifier.fillMaxWidth(),enabled&&canMove){Text(scmTr("Перенести"))}
        }
    }
}

@Composable internal fun GoldStaffMenu(role:String,advanced:Boolean,open:(String)->Unit,back:()->Unit){
    if(!isStaffRole(role))return
    val root=role=="superadmin"
    if(advanced&&!root)return
    ScmSection(if(advanced)"Суперадминистратор" else "Режим модератора",if(advanced)"Расширенные инструменты и безопасность" else "Ежедневная работа со сборами")
    if(root)ScmTabStrip(listOf("Администратор","Суперадмин"),if(advanced)1 else 0){open(if(it==1)"super" else "")}
    if(advanced){
        ScmTileGrid(listOf(
            ScmTileSpec("Состав администрации","Список администраторов",R.drawable.ic_scm_staff){open("staff_directory")},
            ScmTileSpec("Пользователи и права","Блокировки, назначения",R.drawable.ic_scm_lock){open("security")},
            ScmTileSpec("SCM Security","Заявки на восстановление",R.drawable.ic_scm_lock){open("recovery_admin")},
            ScmTileSpec("Проверка приложений","Заявки на проверку устройства",R.drawable.ic_scm_lock){open("app_review_admin")},
            ScmTileSpec("Архив чеков","Документы",R.drawable.ic_scm_folder){open("archive")},
            ScmTileSpec("Архив сборов","Снимки и PDF",R.drawable.ic_scm_folder){open("round_reports")},
            ScmTileSpec("Активность участников","Ежедневные отметки",R.drawable.ic_scm_folder){open("activity_summary")},
            ScmTileSpec("Рассылки","Проверка аудитории",R.drawable.ic_scm_folder){open("broadcast_preview")},
            ScmTileSpec("Приглашение по ID","Одноразовая ссылка",R.drawable.ic_scm_folder){open("invite_by_id")},
            ScmTileSpec("Группы и топики","Привязки Telegram",R.drawable.ic_scm_folder){open("telegram_bindings")},
            ScmTileSpec("Дисциплина","Выговоры",R.drawable.ic_scm_warning){open("discipline")},
            ScmTileSpec("Оформление сборов","Фото и видео",R.drawable.ic_scm_palette){open("artwork")},
            ScmTileSpec("Релизы приложения","Закрытые APK",R.drawable.ic_scm_download){open("releases")},
            ScmTileSpec("Журнал действий","История операций",R.drawable.ic_scm_log){open("audit")}
        ),dense=true)
    }else{
        ScmSection("Быстрые действия")
        ScmActionTile("Создать сбор","Мастер подготовки",R.drawable.ic_scm_calendar){open("create")}
        ScmActionTile("Мероприятия, розыгрыши и мегапати","Управление мероприятиями SCM",R.drawable.ic_scm_gold_calendar){open("events_admin")}
        ScmTileGrid(listOf(
            ScmTileSpec("Управление сборами","Создание и запуск",R.drawable.ic_scm_calendar){open("rounds")},
            ScmTileSpec("Заявки на сборы","Проверка и докупки",R.drawable.ic_scm_receipt){open("inbox")},
            ScmTileSpec("Пользователи","Поиск и контакты",R.drawable.ic_scm_guests){open("users")},
            ScmTileSpec("Список Е-баллов","Остатки участников",R.drawable.ic_scm_ticket){open("points")},
            ScmTileSpec("Модерация чата","Сообщения SCM CHAT",R.drawable.ic_scm_moderation){open("moderation")},
            ScmTileSpec("Уведомления","Заявки и настройки",R.drawable.ic_scm_notification){open("notifications")}
        ),dense=true)
        if(!root){
            ScmActionTile("Архив чеков","Сохранённые документы",R.drawable.ic_scm_folder){open("archive")}
            ScmActionTile("Журнал действий","История операций",R.drawable.ic_scm_log){open("audit")}
        }
    }
    ScmOutline(back,Modifier.fillMaxWidth()){ScmGlyph(R.drawable.ic_scm_back);Spacer(Modifier.width(8.dp));Text(if(advanced)scmTr("Назад в режим модератора") else scmTr("Назад в приложение"))}
}

internal fun staffParentSection(section:String,role:String?):String=when{
    section in listOf("roster","settings","live","shortlists")->"rounds"
    section in listOf("receipts","current_receipts","topup","inbox")->"proofs"
    role=="superadmin"&&section in listOf("discipline","artwork","releases","audit","archive","security","staff_directory","credential_review","recovery_admin","app_review_admin","round_reports","bank_reports","combined_backup","telegram_bindings","activity_summary","invite_by_id","broadcast_preview" )->"super"
    else->""
}

private fun rosterXml(value:String):String=buildString{
    value.codePoints().forEach{cp->
        when(cp){
            38->append("&amp;")
            60->append("&lt;")
            62->append("&gt;")
            else->if(cp==9||cp==10||cp==13||cp in 32..0xD7FF||cp in 0xE000..0xFFFD||cp in 0x10000..0x10FFFF)appendCodePoint(cp)
        }
    }
}

internal fun writeRosterWorkbook(out:java.io.OutputStream,rows:List<JSONObject>){
    val ns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    val rel="http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    java.util.zip.ZipOutputStream(out).use{zip->
        fun part(name:String,xml:String){
            zip.putNextEntry(java.util.zip.ZipEntry(name))
            zip.write(("<?xml version=\"1.0\" encoding=\"UTF-8\"?>"+xml).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        part("[Content_Types].xml","""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>""")
        part("_rels/.rels","""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="$rel/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
        part("xl/workbook.xml","""<workbook xmlns="$ns" xmlns:r="$rel"><sheets><sheet name="SCM" sheetId="1" r:id="rId1"/></sheets></workbook>""")
        part("xl/_rels/workbook.xml.rels","""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="$rel/worksheet" Target="worksheets/sheet1.xml"/></Relationships>""")
        val sheet=buildString{
            append("""<worksheet xmlns="$ns"><sheetData>""")
            fun row(index:Int,values:List<String>,amount:Int?=null){
                append("<row r=\"$index\">")
                values.forEachIndexed{i,v->append("""<c r="${'A'+i}$index" t="inlineStr"><is><t xml:space="preserve">${rosterXml(v)}</t></is></c>""")}
                if(amount!=null)append("""<c r="D$index"><v>$amount</v></c>""")
                append("</row>")
            }
            row(1,listOf("Ник","Тег","Роль","Количество"))
            rows.forEachIndexed{i,r->row(i+2,listOf(r.str("nick"),r.str("tag"),r.str("role")),r.optInt("amount"))}
            append("</sheetData></worksheet>")
        }
        part("xl/worksheets/sheet1.xml",sheet)
    }
}

@Composable private fun GoldManualRegistration(token:String,parentBusy:Boolean,onRegistered:(Long)->Unit){
    val scope=rememberCoroutineScope()
    var opened by remember(token){mutableStateOf(false)}
    var saving by remember(token){mutableStateOf(false)}
    var saved by remember(token){mutableLongStateOf(0L)}
    ScmOutline({opened=true;saved=0L},Modifier.fillMaxWidth(),!parentBusy&&!saving){Text("Зарегистрировать основной профиль")}
    if(saved>0L)Text("Профиль зарегистрирован · ID $saved")
    if(!opened)return
    var identity by remember(token){mutableStateOf("")}
    var nickname by remember(token){mutableStateOf("")}
    var tag by remember(token){mutableStateOf("")}
    var failure by remember(token){mutableStateOf("")}
    var reviewing by remember(token){mutableStateOf(false)}
    ScmDialog(onDismissRequest={if(!saving)opened=false},title={Text("Регистрация участника")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            if(reviewing){
                Text("Telegram · "+identity.trim())
                Text(nickname.trim()+" · "+tag.trim())
                Text("Будет создан основной профиль без записи на сбор.")
            }else{
                OutlinedTextField(identity,{identity=it.take(64)},singleLine=true,label={Text("Telegram ID или @username")})
                OutlinedTextField(nickname,{nickname=it.take(30)},singleLine=true,label={Text("Игровой ник")})
                OutlinedTextField(tag,{tag=it.take(20)},singleLine=true,label={Text("Игровой тег")})
            }
            if(saving)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(failure.isNotBlank())ScmBanner(failure,true)
        }
    },confirmButton={
        TextButton(enabled=!saving&&!parentBusy&&identity.isNotBlank()&&nickname.isNotBlank()&&tag.isNotBlank(),onClick={
            if(!reviewing)reviewing=true
            else {
                saving=true
                failure=""
                scope.launch{
                    try{
                        val result=goldAction(token,"collections","manual_register",json(
                            "identity" to identity.trim(),"nickname" to nickname.trim(),"tag" to tag.trim(),"confirm" to true))
                        val registeredId=result.getLong("uid")
                        check(registeredId>0&&result.optBoolean("ok"))
                        saved=registeredId
                        opened=false
                        onRegistered(registeredId)
                    }catch(e:CancellationException){throw e}
                    catch(e:Exception){
                        failure=when((e as? ApiError)?.detail){
                            "invalid_telegram_identity"->"Введите положительный ID или @username."
                            "telegram_identity_unconfirmed"->"Telegram не подтвердил аккаунт. Проверьте ID или попросите участника написать боту."
                            "tag_taken"->"Этот тег уже занят."
                            "profile_conflict"->"Профиль уже существует. Проверьте список участников."
                            else->goldError(e)
                        }
                    }finally{saving=false}
                }
            }
        }){Text(if(reviewing)"Зарегистрировать" else "Далее")}
    },dismissButton={TextButton(enabled=!saving,onClick={if(reviewing){reviewing=false;failure=""}else opened=false}){Text(if(reviewing)"Назад" else "Отмена")}})
}

@Composable private fun GoldLoginLocks(token:String){
    var open by remember(token){mutableStateOf(false)}
    var rows by remember(token){mutableStateOf<List<JSONObject>>(emptyList())}
    var selected by remember(token){mutableStateOf<JSONObject?>(null)}
    var loading by remember(token){mutableStateOf(false)}
    var error by remember(token){mutableStateOf("")}
    val scope=rememberCoroutineScope()
    suspend fun refresh(lock:JSONObject?=null){
        if(loading)return
        loading=true
        error=""
        try{
            val data=if(lock==null)goldAction(token,"chat","login_locks")
                else goldAction(token,"chat","login_unlock",json("uid" to lock.getLong("uid"),"until" to lock.getDouble("until")))
            rows=data.rows("locks")
        }catch(e:CancellationException){throw e}
        catch(e:Exception){error=if((e as? ApiError)?.detail=="lock_changed")"Ограничение изменилось. Обновите список." else goldError(e)}
        finally{loading=false}
    }
    GoldProfileRow("Блокировки входа","Три ошибки подряд · один час",R.drawable.scm_city_lock){open=!open}
    if(!open)return
    LaunchedEffect(token){refresh()}
    if(error.isNotBlank())ScmBanner(error,true)
    if(loading)LinearProgressIndicator(Modifier.fillMaxWidth())
    else{
        if(rows.isEmpty()&&error.isBlank())Text("Активных блокировок входа нет")
        rows.forEach{item->
            GoldProfileRow("ID "+item.optLong("uid"),"Осталось до "+((item.optInt("seconds")+59)/60)+" мин · Снять блокировку",R.drawable.scm_city_lock){selected=item}
        }
        TextButton(onClick={scope.launch{refresh()}}){Text("Обновить список")}
    }
    selected?.let{lock->
        AlertDialog(onDismissRequest={selected=null},title={Text("Разрешить повторный вход?")},
            text={Text("Проверьте владельца ID "+lock.optLong("uid")+". Будет снято только ограничение входа по паролю.")},
            confirmButton={TextButton(onClick={selected=null;scope.launch{refresh(lock)}}){Text("Снять блокировку")}},
            dismissButton={TextButton(onClick={selected=null}){Text("Отмена")}})
    }
}

@Composable private fun GoldInviteAccess(token:String){
    var open by remember(token){mutableStateOf(false)}
    var raw by remember(token){mutableStateOf("")}
    GoldProfileRow("Регистрация пользователя","Выдать доступ SCM новому или существующему участнику",R.drawable.scm_city_lock){open=!open}
    if(open){
        OutlinedTextField(raw,{raw=it.filter{c->c in '0'..'9'}.take(18)},Modifier.fillMaxWidth(),singleLine=true,label={Text("Telegram ID участника")})
        Text("Для нового участника будет создано приглашение. Ник и тег он укажет сам. Если профиль уже есть, история и балансы сохранятся.",style=MaterialTheme.typography.bodySmall)
        raw.toLongOrNull()?.takeIf{it>0}?.let{uid->key(uid){GoldIssueLogin(token,uid,true)}}
    }
}

@Composable private fun GoldIssueLogin(token:String,uid:Long,invite:Boolean=false){
    var confirm by remember(token,uid){mutableStateOf(false)}
    var response by remember(token,uid){mutableStateOf<JSONObject?>(null)}
    var busy by remember(token,uid){mutableStateOf(false)}
    var error by remember(token,uid){mutableStateOf("")}
    val scope=rememberCoroutineScope()
    TextButton(enabled=!busy,onClick={confirm=true}){Text("Выдать доступ SCM")}
    if(error.isNotBlank())ScmBanner(error,true)
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(confirm)AlertDialog(onDismissRequest={confirm=false},title={Text("Выдать доступ для ID $uid?")},
        text={Text("Пользователь подтвердит Telegram и заменит временный пароль на своём телефоне. Действующий пароль изменить нельзя.")},
        confirmButton={TextButton(onClick={
            confirm=false;busy=true;error=""
            scope.launch{
                try{
                    val data=gold("/auth/password/issue",token,json("uid" to uid,"confirm" to true,"invite" to invite))
                    check(data.getLong("uid")==uid)
                    response=data
                }catch(e:CancellationException){throw e}
                catch(e:Exception){error=passwordError(e)}
                finally{busy=false}
            }
        }){Text("Выдать")}},dismissButton={TextButton(onClick={confirm=false}){Text("Отмена")}})
    response?.let{result->
        val context=LocalContext.current
        var copyStatus by remember(result){mutableStateOf("")}
        LaunchedEffect(result){kotlinx.coroutines.delay(60000);response=null}
        AlertDialog(onDismissRequest={response=null},properties=androidx.compose.ui.window.DialogProperties(
            securePolicy=androidx.compose.ui.window.SecureFlagPolicy.SecureOn),
            title={Text("Доступ SCM · ID $uid")},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text("Логин · "+result.str("login"))
                Text("Временный пароль")
                Text(result.str("temporary_password"),fontFamily=androidx.compose.ui.text.font.FontFamily.Monospace)
                ScmOutline({
                    val activation=if(result.optBoolean("new_user"))"Отметьте первую регистрацию." else "Оставьте первую регистрацию выключенной."
                    val message="SCM ID · Telegram ID $uid\nЛогин: ${result.getString("login")}\nВременный пароль: ${result.getString("temporary_password")}\nВ течение 24 часов откройте /scmid в боте SCM и выберите активацию. $activation Задайте свой пароль. Никому его не сообщайте."
                    copyStatus=try{
                        val clip=android.content.ClipData.newPlainText("SCM ID",message)
                        clip.description.extras=android.os.PersistableBundle().apply{
                            putBoolean("android.content.extra.IS_SENSITIVE",true)
                        }
                        checkNotNull(context.getSystemService(android.content.ClipboardManager::class.java)).setPrimaryClip(clip)
                        "Скопировано. Проверьте ID получателя, отправьте в личные сообщения и очистите буфер обмена."
                    }catch(_:Exception){"Не удалось скопировать. Проверьте разрешения устройства."}
                },Modifier.fillMaxWidth()){Text("Скопировать логин и пароль")}
                if(copyStatus.isNotEmpty())Text(copyStatus,style=MaterialTheme.typography.bodySmall)
                Text(if(result.optBoolean("new_user"))"Новый участник сам укажет ник и тег." else "Существующий аккаунт сохранён.")
                Text("Передайте только владельцу. Для активации откройте /scmid в боте. Пароль действует 24 часа. Окно закроется через минуту.")
            }},confirmButton={TextButton(onClick={response=null}){Text("Закрыть")}})
    }
}

@Composable private fun GoldDeviceReview(token:String,uid:Long){
    var open by remember(token,uid){mutableStateOf(false)}
    var rows by remember(token,uid){mutableStateOf<List<JSONObject>>(emptyList())}
    var selected by remember(token,uid){mutableStateOf<JSONObject?>(null)}
    var reason by remember(token,uid){mutableStateOf("")}
    var busy by remember(token,uid){mutableStateOf(false)}
    var error by remember(token,uid){mutableStateOf("")}
    val scope=rememberCoroutineScope()
    suspend fun refresh(item:JSONObject?=null){
        if(busy)return
        busy=true;error=""
        try{
            val body=json("uid" to uid)
            if(item!=null){
                body.put("command",if(item.optBoolean("blocked"))"release" else "block")
                    .put("reason",reason.trim()).put("confirm",true).put("fingerprint",item.getString("fingerprint"))
            }
            rows=gold("/auth/password/keys",token,body).rows("devices")
        }catch(e:CancellationException){throw e}
        catch(e:Exception){error=passwordError(e)}
        finally{busy=false}
    }
    TextButton(onClick={open=!open}){Text("Устройства и блокировки")}
    if(!open)return
    LaunchedEffect(token,uid){refresh()}
    if(error.isNotBlank())ScmBanner(error,true)
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    else if(error.isBlank()&&rows.isEmpty())Text("Нет привязанных устройств")
    else rows.forEach{item->
        GoldProfileRow(item.str("label")+" · "+item.str("fingerprint").take(8),
            if(item.optBoolean("blocked"))"Заблокировано · "+item.str("reason") else "Доверенное устройство",
            R.drawable.scm_city_lock){reason="";selected=item}
    }
    selected?.let{item->
        val blocked=item.optBoolean("blocked")
        AlertDialog(onDismissRequest={selected=null},title={Text(if(blocked)"Снять запрет?" else "Заблокировать установку?")},
            text={Column{
                Text(if(blocked)"Для повторного доступа потребуется подтвердить устройство." else "Связанные сеансы завершатся. Ключ этой установки Android будет запрещён до снятия блокировки.")
                OutlinedTextField(reason,{reason=it.take(500)},label={Text("Причина")})
            }},confirmButton={TextButton(enabled=reason.isNotBlank()&&!busy,onClick={selected=null;scope.launch{refresh(item)}}){
                Text(if(blocked)"Снять запрет" else "Заблокировать")
            }},dismissButton={TextButton(onClick={selected=null}){Text("Отмена")}})
    }
}
