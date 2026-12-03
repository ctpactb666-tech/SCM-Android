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
import org.json.JSONObject
import java.time.LocalDate
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts

private data class StaffCommand(val group:String,val action:String,val body:JSONObject,val title:String)
@Composable internal fun GoldStaff(token:String,role:String,actorId:Long=0,notice:StaffNoticeTarget?=null,initialSection:String="",initialSlot:Int=1,collectionOnly:Boolean=false,onReceiptTask:(StaffNoticeTarget)->Unit={},onSectionChanged:(String)->Unit={},artworkSelection:Pair<Int,android.net.Uri>?=null,onArtworkConsumed:()->Unit={},pickArtwork:(Int)->Unit={},back:()->Unit,moderation:()->Unit,notifications:()->Unit,onReviewed:()->Unit={},changed:()->Unit){
    if(collectionOnly&&!collectionWorkAllowed(role,initialSection)){ScmBanner("Доступ запрещён",true);return}
    val ctx=LocalContext.current;val scope=rememberCoroutineScope();var slot by remember(notice,initialSlot){mutableIntStateOf(notice?.slot?:initialSlot)};var section by remember(initialSection,notice){mutableStateOf(if(initialSection.isNotBlank()||notice==null)initialSection else if(notice.topupId>0)"topup" else "receipts")};var data by remember{mutableStateOf<JSONObject?>(null)};var error by remember{mutableStateOf("")};var busy by remember{mutableStateOf(false)};var command by remember{mutableStateOf<StaffCommand?>(null)};var editor by remember{mutableStateOf<JSONObject?>(null)};var proof by remember{mutableStateOf<ReceiptBytes?>(null)};var proofRow by remember{mutableStateOf<JSONObject?>(null)};var query by remember{mutableStateOf("")};var noRegistration by remember{mutableStateOf(false)};var page by remember{mutableIntStateOf(0)};var from by remember{mutableStateOf(LocalDate.now().minusMonths(1).toString())};var to by remember{mutableStateOf(LocalDate.now().toString())};var reason by remember{mutableStateOf("")};var chosenUser by remember{mutableStateOf<JSONObject?>(null)};var createRound by remember(initialSection){mutableStateOf(initialSection=="create")};var manualRound by remember{mutableStateOf<String?>(null)};var report by remember{mutableStateOf<Pair<String,GoldResponse>?>(null)}
    var roundInfo by remember(token,slot){mutableStateOf<JSONObject?>(null)}
    var rosterProfile by remember(token,slot){mutableStateOf<JSONObject?>(null)}
    fun base()=json("slot" to slot)
    var legacyApplications by remember(token){mutableStateOf(false)}
    suspend fun loadApplications():JSONObject{
        try{
            val result=goldAction(token,"receipts","applications")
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
    var refreshGeneration by remember{mutableLongStateOf(0L)}
    var inlineApplication by remember{mutableStateOf<JSONObject?>(null)}
    var preferredDecision by remember{mutableStateOf<Boolean?>(null)}
    val thumbnailCache=remember(token,role,section,slot){android.util.LruCache<String,android.graphics.Bitmap>(24)}
    DisposableEffect(thumbnailCache){onDispose{thumbnailCache.evictAll()}}
    suspend fun load(background:Boolean=false){val epoch=refreshGeneration;val selectedSection=section;val selectedSlot=slot;val fetched=when(section){"inbox","current_receipts"->loadApplications();"roster"->goldAction(token,"collections","roster",base());"settings"->goldAction(token,"collections","settings",base());"live"->goldAction(token,"collections","live_settings",base());"receipts"->goldAction(token,"receipts","pending",base());"topup"->goldAction(token,"receipts","topup_pending",base());"users","security"->goldAction(token,"collections","users",json("section" to if(noRegistration)"no_registration" else "telegram","page" to page).apply{if(query.isNotBlank())put("query",query.trim())});"archive"->goldAction(token,"receipts","archive");"discipline"->goldAction(token,"receipts","discipline");"audit"->goldAction(token,"collections","audit");"reports"->null;else->null};if(background&&(busy||epoch!=refreshGeneration||selectedSection!=section||selectedSlot!=slot))return;if(fetched?.toString()!=data?.toString())data=fetched;if(section=="roster"){try{roundInfo=goldAction(token,"collections","round_details",base())}catch(e:ApiError){if(!e.isMissingApi())throw e;roundInfo=null}}}
    suspend fun task(f:suspend ()->Unit){if(busy)return;refreshGeneration++;busy=true;try{f();error=""}catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}finally{busy=false}}
    LaunchedEffect(token,slot,section,page,noRegistration,notice){data=null;proof=null;proofRow=null;inlineApplication=null;task{load()}}
    val liveChanges=LocalScmCollectionChanges.current
    LaunchedEffect(token,section,slot,notice,liveChanges){
        if(section in listOf("inbox","current_receipts","receipts","topup","roster"))while(true){
            val seen=liveChanges.value
            scmAwaitCollectionChange(liveChanges,seen,20000)
            if(!busy&&command==null&&editor==null&&proof==null&&report==null){
                try{load(background=true)}catch(e:CancellationException){throw e}catch(_:Exception){/* keep last successful data */}
            }
        }
    }
    var noticeHandled by remember(notice){mutableStateOf(false)}
    var noticeRetry by remember(notice){mutableIntStateOf(0)}
    var noticeRow by remember(notice){mutableStateOf<JSONObject?>(null)}
    LaunchedEffect(data,notice,noticeRetry){
        val d=data?:return@LaunchedEffect;val target=notice?:return@LaunchedEffect
        while(busy)kotlinx.coroutines.delay(50)
        if(noticeHandled||section !in listOf("receipts","topup")||slot!=target.slot)return@LaunchedEffect
        noticeHandled=true
        val row=(d.rows("receipts")+d.rows("topups")).firstOrNull{if(target.topupId>0)it.optLong("topup_id")==target.topupId else it.optLong("uid")==target.uid}
        if(row==null){error="Заявка уже обработана или недоступна";onReviewed();return@LaunchedEffect}
        val prefix=if(target.topupId>0)"topup_" else ""
        task{if(target.eventId.isNotBlank()){val current=goldAction(token,"collections","staff_inbox").rows("tasks");if(current.none{staffApplicationTarget(it).let{candidate->candidate.eventId==target.eventId&&candidate.uid==target.uid&&candidate.slot==target.slot&&candidate.topupId==target.topupId}}){throw IllegalStateException("Заявка уже обработана или заменена")}};val request=json("slot" to target.slot,"round" to d.str("round"),"receipt_token" to row.str("receipt_token")).apply{if(target.topupId>0)put("topup_id",target.topupId)else put("uid",target.uid)};val media=goldHttp("/receipts/${prefix}media",token,request,max=20*1024*1024);noticeRow=row;proofRow=request;proof=ReceiptBytes(media.bytes,media.mime)}
    }
    fun open(s:String){if(collectionOnly&&!collectionWorkAllowed(role,s)){back();return};if(s=="moderation"){moderation();return};if(s=="notifications"){notifications();return};noticeHandled=true;section=s;onSectionChanged(s);page=0;data=null;error=""}
    if(section.isBlank())ScmSection("Рабочая панель");ScmCard(Modifier.fillMaxWidth()){Row(Modifier.fillMaxWidth().padding(10.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){ScmGoldMedallion(if(role=="superadmin")R.drawable.ic_scm_crown else R.drawable.ic_scm_staff,diameter=38);Column(Modifier.weight(1f)){Text(staffRoleLabel(role),color=GoldLight,fontWeight=androidx.compose.ui.text.font.FontWeight.Bold);Text(scmTr("Управление SCM Party"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}}};if(error.isNotBlank())ScmBanner(error,true)
    if(section.isBlank()){
        GoldStaffMenu(role, false, {open(it)}, back)
    }else if(section=="super"&&role=="superadmin"){
        GoldStaffMenu(role,true,{open(it)},{open("")})
    }else if(section=="events_admin"&&role=="superadmin"){
        GoldEventAdmin(token){section="artwork";onSectionChanged("artwork")}
        ScmOutline({open("super")},Modifier.fillMaxWidth()){Text(scmTr("Назад"))}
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
            ScmTileSpec("Время и реквизиты","Текущий сбор",R.drawable.ic_scm_ticket){open("live")}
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
        ScmOutline({if(collectionOnly){if(section in listOf("receipts","topup"))open("inbox") else back()}else open(parent)},Modifier.fillMaxWidth()){ScmGlyph(R.drawable.ic_scm_back);Spacer(Modifier.width(6.dp));Text(scmTr(if(collectionOnly&&section in listOf("receipts","topup"))"Назад к заявкам" else "Назад в раздел"))}
        if((!collectionOnly||notice==null)&&section in listOf("roster","settings","live","receipts","current_receipts","reports"))ScmTabStrip(listOf("Сбор №1","Сбор №2"),slot-1,!busy){slot=it+1}
        if(section !in listOf("artwork","releases","shortlists","staff_settings"))ScmOutline({scope.launch{task{load()}}},Modifier.fillMaxWidth(),!busy){Text(scmTr("Обновить"))}
    }
    Column(Modifier.fillMaxWidth().then(scmReveal(section,6f)),verticalArrangement=Arrangement.spacedBy(9.dp)){
    if(collectionOnly&&notice!=null&&section in listOf("receipts","topup")&&proof==null){
        if(busy||!noticeHandled)Text("Открываем чек сбора №${notice.slot}…",style=MaterialTheme.typography.bodyMedium)
        if(!busy&&error.isNotBlank())ScmOutline({scope.launch{task{load()};noticeHandled=false;noticeRetry++}},Modifier.fillMaxWidth()){Text("Повторить открытие чека")}
    }
    when(section){
        "inbox","current_receipts"->{
            val single=section=="current_receipts"
            val tasks=data?.rows("tasks").orEmpty().filter{!single||it.optInt("slot")==slot}
            var status by remember(section){mutableIntStateOf(0)}
            val fresh=tasks.count{it.str("status")=="pending"}
            val approved=tasks.count{it.str("status")=="approved"}
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp),verticalAlignment=Alignment.CenterVertically){
                ScmGlyph(R.drawable.ic_scm_receipt,Modifier.size(30.dp))
                Text(if(single)"Чеки текущего сбора" else "Чеки на проверку",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,fontWeight=androidx.compose.ui.text.font.FontWeight.Bold,color=MaterialTheme.colorScheme.secondary)
            }
            if(data==null)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(legacyApplications)ScmBanner("Старый сервер: сведения о проверяющих и выговорах могут быть недоступны.")
            ScmTabStrip(listOf("Новые ($fresh)","Подтверждено ($approved)"),status,!busy){status=it}
            val visible=tasks.filter{it.str("status")==(if(status==0)"pending" else "approved")}
            if(data!=null&&visible.isEmpty())ScmBanner("Нет заявок в этой категории")
            visible.forEach{r->
                fun openReview(choice:Boolean?){scope.launch{task{
                        val target=staffApplicationTarget(r);val s=r.optInt("slot");val top=r.optLong("topup_id")
                        val prefix=if(top>0)"topup_" else ""
                        val fresh=goldAction(token,"receipts",prefix+"pending",json("slot" to s))
                        require(fresh.str("round")==r.str("round")){"Сбор изменился"}
                        val exact=fresh.rows("receipts").firstOrNull{if(top>0)it.optLong("topup_id")==top else it.optLong("uid")==r.optLong("uid")}?:error("Заявка уже обработана")
                        if(!r.optBoolean("legacy")&&target.eventId.isNotBlank()){
                            require(goldAction(token,"collections","staff_inbox").rows("tasks").any{staffApplicationTarget(it).eventId==target.eventId}){"Заявка уже обработана или заменена"}
                        }
                        val p=json("slot" to s,"round" to fresh.str("round"),"receipt_token" to exact.str("receipt_token")).apply{if(top>0)put("topup_id",top)else put("uid",r.optLong("uid"))}
                        val media=goldHttp("/receipts/"+prefix+"media",token,p,max=20*1024*1024)
                        preferredDecision=choice;inlineApplication=r;proofRow=p;proof=ReceiptBytes(media.bytes,media.mime)
                }}}
                GoldApplicationCard(r,role,!busy,
                    review={openReview(null)},
                    preview={scope.launch{task{
                        val res=goldHttp(if(r.optBoolean("legacy"))"/receipts/current_media" else "/receipts/application_media",token,json("slot" to r.optInt("slot"),"round" to r.str("round"),"uid" to r.optLong("uid"),"decision_id" to r.optLong("decision_id"),"topup_id" to r.optLong("topup_id"),"view_token" to r.str("view_token")),max=20*1024*1024)
                        report="Чек текущего сбора" to res
                    }}},
                    warn={command=StaffCommand("receipts","warn",json("approval_id" to r.optLong("approval_id"),"confirm" to true),"Вынести выговор модератору ${r.str("reviewer_name")}? Третье взыскание снимает должность и аннулирует Е.")},
                    token=token,thumbnailCache=thumbnailCache,decision={choice->openReview(choice)}
                )
            }
        }
        "shortlists"->GoldShortlists(token,role,actorId)
        "staff_settings"->{ScmSection("Настройки рабочей панели");GoldOverlayPermission(actorId)}
        "roster"->{roundInfo?.let{info->ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){GoldRoundSummary(info);GoldRoundTerms(info)}}};data?.let{d->val round=d.optJSONArray("rounds")?.optString(slot-1).orEmpty();val target=d.optJSONArray("rounds")?.optString(2-slot).orEmpty();d.rows("participants").forEach{r->ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp)){ScmParticipant(r.str("nick"),r.str("tag"),r.str("role"),r.str("source"),staffRole=r.str("staff_role"));Text(r.str("status"));if(r.str("role")!="guest")Text((if(r.str("role")=="donat")"Билетов: " else "Алмазов: ")+r.optInt("amount"));ScmOutline({rosterProfile=r},Modifier.fillMaxWidth()){Text(scmTr("Открыть профиль"))};val p=base().put("round",round).put("uid",r.optLong("user_id")).put("role",r.str("role")).put("amount",r.optInt("amount")).put("status",r.str("raw_status")).put("confirm",true);GoldRosterActions(!busy,target.isNotBlank(),{command=StaffCommand("collections","remove",p,"Удалить участника с положенным возвратом?")},{command=StaffCommand("collections","move",JSONObject(p.toString()).put("target_round",target),"Перенести в сбор №${3-slot}?")})}}};if(slot==2&&!d.optBoolean("open"))ScmOutline({scope.launch{task{val q=goldAction(token,"collections","open_preview",base());command=StaffCommand("collections","open_round",base().put("revision",q.str("revision")).put("confirm",true),"Открыть подготовленный сбор №2? ${q.str("time")}")}}},Modifier.fillMaxWidth(),!busy){Text(scmTr("Открыть подготовленный сбор №2"))};if(round.isNotBlank()&&d.optBoolean("open")){ScmButton({manualRound=round},Modifier.fillMaxWidth(),!busy){Text(scmTr("Добавить участника"))};ScmOutline({command=StaffCommand("collections","random_draw",base().put("round",round).put("confirm",true),"Запустить рандомайзер?")},Modifier.fillMaxWidth(),!busy){Text(scmTr("Рандомайзер"))};for((a,label) in listOf("cancel_round" to "Отменить сбор с возвратами","finish_round" to "Завершить сбор"))ScmOutline({reason="";command=StaffCommand("collections",a,base().put("round",round).put("confirm",true).put("manual_refunds_ack",true),label)},Modifier.fillMaxWidth(),!busy){Text(label)}}}}
        "receipts","topup"->{val s=if(section=="topup")2 else slot;val prefix=if(section=="topup")"topup_" else "";data?.let{d->(d.rows("receipts")+d.rows("topups")).filter{r->notice==null||!collectionOnly||if(notice.topupId>0)r.optLong("topup_id")==notice.topupId else r.optLong("uid")==notice.uid}.forEach{r->ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){GoldReceiptSummary(r,s);ScmButton(enabled=!busy&&!(collectionOnly&&notice?.eventId?.isNotBlank()==true&&proof==null&&noticeHandled&&error.isNotBlank()),onClick={scope.launch{task{val p=json("slot" to s,"round" to d.str("round"),"receipt_token" to r.str("receipt_token")).apply{if(prefix.isNotEmpty())put("topup_id",r.optLong("topup_id"))else put("uid",r.optLong("uid"))};val media=goldHttp("/receipts/${prefix}media",token,p,max=20*1024*1024);proofRow=p;proof=ReceiptBytes(media.bytes,media.mime)}}}){Text(scmTr("Открыть чек"))}}}}};proof?.let{b->ReceiptDialog(ctx,b,"Чек сбор №$s",noticeRow?.let{applicationReviewDetails(it)}?:"Проверьте документ перед решением",busy,{proof=null;proofRow=null},failure=error){approve->scope.launch{task{try{goldAction(token,"receipts","${prefix}review",requireNotNull(proofRow).put("approve",approve).put("confirm",true))}catch(e:ApiError){if(e.status!=409)throw e;proof=null;proofRow=null;load();changed();onReviewed();return@task};proof=null;proofRow=null;load();GoldPush.enqueue(ctx);changed();onReviewed()}}}}}
        "settings"->{data?.let{d->val v=d.optJSONObject("values")?:JSONObject();listOf("max_donat" to "Места дилеров","max_ruby" to "Места спонсоров","max_guest" to "Места гостей","max_tickets" to "Всего билетов","min_tickets" to "Минимум билетов","min_ruby" to "Минимум алмазов","price_per_ticket" to "Цена билета").forEach{(k,label)->ScmActionTile(label,v.optInt(k).toString(),R.drawable.ic_scm_calendar,!busy){editor=json("type" to "threshold","code" to k,"label" to label,"previous" to v.optInt(k),"round" to d.str("round"))}};d.optJSONObject("guest_config")?.let{g->ScmActionTile("Режим гостей",g.str("mode"),R.drawable.ic_scm_guests,!busy){editor=json("type" to "guest","previous" to g,"round" to d.str("round"))}}}}
        "live"->{data?.let{d->
            ScmSection("Время и реквизиты","Сбор №$slot")
            val locked=d.str("locked_reason")
            val paymentLocked=d.str("payment_locked_reason")
            if(locked.isNotBlank())ScmBanner("$locked. Доступен просмотр сохранённых настроек.")
            ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text(scmTr("Время начала"),color=GoldLight,style=MaterialTheme.typography.titleSmall)
                Text(d.str("time").ifBlank{"Не настроено"})
                Text(scmTr("Анонс"),color=GoldLight,style=MaterialTheme.typography.titleSmall)
                Text(d.str("announcement").ifBlank{"Не настроен"},style=MaterialTheme.typography.bodyMedium)
                ScmOutline({editor=JSONObject(d.toString()).put("type","announcement")},Modifier.fillMaxWidth(),!busy&&d.optBoolean("can_edit_announcement",true)){Text(scmTr("Изменить время и анонс"))}
            }}
            ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text(scmTr("Реквизиты"),color=GoldLight,style=MaterialTheme.typography.titleSmall)
                Text(when(d.str("method")){"sbp"->"СБП";"ip"->"ИП";"self_employed"->"Самозанятый";else->d.str("method").ifBlank{"Не настроено"}})
                Text(d.str("details").ifBlank{"Реквизиты не указаны"},style=MaterialTheme.typography.bodyMedium)
                if(paymentLocked.isNotBlank()&&paymentLocked!=locked)ScmBanner(paymentLocked)
                ScmOutline({editor=JSONObject(d.toString()).put("type","payment")},Modifier.fillMaxWidth(),!busy&&d.optBoolean("can_edit_payment",true)){Text(scmTr("Изменить реквизиты"))}
            }}
        }}
        "users","security"->{OutlinedTextField(query,{query=it.take(80)},label={Text(scmTr("Ник / тег / ID"))},modifier=Modifier.fillMaxWidth());ScmSettingSwitch("Без регистрации","Внешние профили",noRegistration){noRegistration=it;page=0};ScmButton({page=0;scope.launch{task{load()}}},Modifier.fillMaxWidth(),!busy){Text(scmTr("Найти"))};data?.rows("rows")?.forEach{u->ScmActionTile(u.str("nick").ifBlank{u.str("name")},"${u.str("tag")} · ${staffRoleLabel(u.str("role"))}${if(u.optBoolean("blocked"))" · Заблокирован" else ""}",R.drawable.ic_scm_profile){chosenUser=u;reason=""}};Row{TextButton(enabled=page>0&&!busy,onClick={page--}){Text(scmTr("Назад"))};TextButton(enabled=page+1<(data?.optInt("pages")?:0)&&!busy,onClick={page++}){Text(scmTr("Далее"))}}}
        "artwork"->{if(role=="superadmin")GoldArtworkAdmin(token,artworkSelection,onArtworkConsumed,pickArtwork)}
        "archive"->{if(role=="superadmin")ScmOutline({open("reports")},Modifier.fillMaxWidth()){Text(scmTr("Отчёты"))};data?.rows("receipts")?.forEach{r->ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp)){GoldReceiptSummary(r,r.optInt("slot"),true);if(!r.optBoolean("has_receipt"))Text(scmTr("Файл чека не сохранён"),style=MaterialTheme.typography.bodySmall);if(r.optBoolean("has_receipt"))ScmOutline({scope.launch{task{val res=goldHttp("/receipts/archive_media",token,json("id" to r.optLong("id")),max=20*1024*1024);report="Архивный чек" to res}}},enabled=!busy){Text(scmTr("Открыть чек"))}}}}}
        "discipline"->{data?.rows("approvals")?.forEach{r->ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp)){Text(scmTr("Одобрение №")+"${r.optLong("id")} · администратор ${r.optLong("admin")}");Text(scmTr("Уровень: ")+"${r.optInt("level")}");ScmOutline({command=StaffCommand("receipts","warn",json("approval_id" to r.optLong("id"),"confirm" to true),"Вынести выговор? Третье взыскание снимает должность и аннулирует Е.")},enabled=!busy){Text(scmTr("Выговор"))}}}}}
        "audit"->{data?.rows("audit")?.forEach{r->Text("${r.str("action")} · Сбор №${r.optInt("slot")} · ${r.optLong("actor")}");HorizontalDivider()}}
        "reports"->{OutlinedTextField(from,{from=it},label={Text(scmTr("С даты (ГГГГ-ММ-ДД)"))});OutlinedTextField(to,{to=it},label={Text(scmTr("По дату (ГГГГ-ММ-ДД)"))});ScmButton({scope.launch{task{report="Реестр сборов" to goldHttp("/reports/round_archive_pdf",token,base().put("from",from).put("to",to),max=50*1024*1024)}}},Modifier.fillMaxWidth(),!busy){Text(scmTr("PDF реестр сбора №")+"$slot")};ScmOutline({scope.launch{task{data=goldAction(token,"reports","round_snapshots",base().put("from",from).put("to",to))}}},Modifier.fillMaxWidth(),!busy){Text(scmTr("Снимки сборов"))};data?.rows("rows")?.forEach{r->ScmOutline({scope.launch{task{report="Снимок сбора" to goldHttp("/reports/round_snapshot_pdf",token,base().put("backup_id",r.optLong("id")),max=50*1024*1024)}}},Modifier.fillMaxWidth(),!busy){Text(scmTr("Снимок №")+"${r.optLong("id")}")}};ScmOutline({scope.launch{task{report="Отчёт для банка" to goldHttp("/reports/bank_period",token,json("from" to from,"to" to to),max=100*1024*1024)}}},Modifier.fillMaxWidth(),!busy){Text(scmTr("Отдельный отчёт для банка"))}}
        "releases"->GoldUpdatePanel(token,role)
    }
    }
    if(section in listOf("inbox","current_receipts"))inlineApplication?.let{r->proof?.let{b->
        val s=r.optInt("slot");val prefix=if(r.optLong("topup_id")>0)"topup_" else ""
        val details=applicationReviewDetails(r)
        ReceiptDialog(ctx,b,scmTr("Сбор №")+s+" · "+scmTr(roleLabel(r.str("role"))),details,busy,{proof=null;proofRow=null;inlineApplication=null;preferredDecision=null},failure=error,preferredDecision=preferredDecision){approve->scope.launch{task{
            try{goldAction(token,"receipts",prefix+"review",requireNotNull(proofRow).put("approve",approve).put("confirm",true))}
            catch(e:ApiError){
                if(e.status!=409)throw e
                proof=null;proofRow=null;inlineApplication=null;load();changed();onReviewed()
                throw IllegalStateException("Заявка уже обработана или изменена. Список обновлён.")
            }
            proof=null;proofRow=null;inlineApplication=null;load();GoldPush.enqueue(ctx);changed();onReviewed()
        }}}
    }}
    rosterProfile?.let{r->GoldRosterProfile(r,true,token){rosterProfile=null}}
    chosenUser?.let{u->ScmDialog(onDismissRequest={chosenUser=null},title={Text(u.str("nick"))},text={Column(Modifier.verticalScroll(rememberScrollState())){Text(u.str("name").ifBlank{u.str("nick")});Text(scmTr("Игровой ник"));ScmCopyText(u.str("nick"),"Игровой ник");Text(scmTr("Игровой тег"));ScmCopyText(u.str("tag"),"Игровой тег");Text("Telegram ID");ScmCopyText(u.optLong("uid").toString(),"ID");if(!noRegistration&&u.optLong("uid")>0)ScmTelegramContact(u.str("username"),u.optLong("uid"));GoldStaffContact(token,u.optLong("uid"));if(role=="superadmin"&&section=="security")OutlinedTextField(reason,{reason=it.take(500)},label={Text(scmTr("Причина"))});if(role=="superadmin"&&section=="security"&&u.str("role")=="user"&&!u.optBoolean("blocked")&&u.optLong("uid")>0)TextButton(enabled=reason.isNotBlank(),onClick={chosenUser=null;command=StaffCommand("collections","block",json("uid" to u.optLong("uid"),"reason" to reason,"confirm" to true),"Заблокировать? Обе заявки и Е будут аннулированы без возврата.")}){Text(scmTr("Заблокировать"))};if(role=="superadmin"&&section=="security"&&u.optBoolean("blocked")&&u.optLong("uid")>0)TextButton(enabled=reason.isNotBlank(),onClick={chosenUser=null;command=StaffCommand("collections","unblock",json("uid" to u.optLong("uid"),"reason" to reason,"confirm" to true),"Снять блокировку? Это доступно только тому, кто её установил. Заявки и баллы не восстанавливаются.")}){Text(scmTr("Разблокировать"))};if(role=="superadmin"&&section=="security"&&u.str("role")!="superadmin"&&u.optLong("uid")>0)TextButton(enabled=reason.isNotBlank(),onClick={chosenUser=null;val old=u.str("role")=="admin";command=StaffCommand("collections","staff_role",json("uid" to u.optLong("uid"),"reason" to reason,"previous" to old,"value" to !old,"confirm" to true),if(old)"Снять модератора?" else "Назначить модератора?")}){Text(scmTr(if(u.str("role")=="admin")"Снять модератора" else "Назначить модератором"))}}},confirmButton={TextButton(onClick={chosenUser=null}){Text(scmTr("Закрыть"))}})}
    command?.let{c->val lifecycle=c.action in listOf("cancel_round","finish_round");ScmDialog(onDismissRequest={command=null},title={Text(c.title)},text={Column{if(lifecycle){OutlinedTextField(reason,{reason=it.take(500)},label={Text(scmTr("Причина"))});if(c.action=="cancel_round")Text(scmTr("Е и пропуска возвращаются автоматически. Денежные возвраты выполняются вручную."))}else Text(scmTr("Подтвердите операцию. Не повторяйте при неопределённом результате до проверки состояния."))}},confirmButton={ScmButton(enabled=!busy&&(!lifecycle||reason.isNotBlank()),onClick={command=null;scope.launch{task{if(lifecycle)c.body.put("reason",reason.trim());goldAction(token,c.group,c.action,c.body);load();changed()}}}){Text(scmTr("Подтвердить"))}},dismissButton={TextButton(onClick={command=null}){Text(scmTr("Отмена"))}})}
    editor?.let{e->GoldStaffEditor(e,slot,{editor=null}){c->editor=null;command=c}}
    manualRound?.let{round->GoldManualAdd(token,slot,round,{manualRound=null}){manualRound=null;command=it}}
    if(createRound)GoldWizard(token,slot,{createRound=false}){createRound=false;command=it}
    report?.let{(name,res)->val extension=when(res.mime){"application/pdf"->"pdf";"application/zip"->"zip";"image/png"->"png";"image/webp"->"webp";else->"jpg"};val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(res.mime.ifBlank{"application/octet-stream"})){uri->if(uri!=null)scope.launch{task{kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){ctx.contentResolver.openOutputStream(uri)?.use{it.write(res.bytes)}?:error("Не удалось сохранить")};report=null}}};ScmDialog(onDismissRequest={report=null},wide=true,title={Text(name)},text={Column{if(name=="Архивный чек"||name=="Чек текущего сбора")GoldArchivedProof(ctx,ReceiptBytes(res.bytes,res.mime)) else Text(scmTr("Документ готов к сохранению"))}},confirmButton={ScmButton({save.launch("SCM-report.$extension")}){Text(scmTr("Сохранить"))}},dismissButton={TextButton(onClick={report=null}){Text(scmTr("Закрыть"))}})}
}
@Composable private fun GoldStaffEditor(e:JSONObject,slot:Int,close:()->Unit,submit:(StaffCommand)->Unit){
    val type=e.str("type");val old=e.optJSONObject("previous")?:JSONObject();var value by remember{mutableStateOf(e.optInt("previous").toString())};var mode by remember{mutableStateOf(old.str("mode").ifBlank{"none"})};var limit by remember{mutableStateOf(old.optInt("limit").toString())};var cost by remember{mutableStateOf(old.optInt("cost").toString())};var auto by remember{mutableStateOf(old.optBoolean("auto"))};var time by remember{mutableStateOf(e.str("time"))};var text by remember{mutableStateOf(e.str("announcement"))};var method by remember{mutableStateOf(e.str("method").ifBlank{"sbp"})};var phone by remember{mutableStateOf("")};var bank by remember{mutableStateOf("")};var comment by remember{mutableStateOf("")}
    ScmDialog(onDismissRequest=close,title={Text(scmTr("Настройки сбора №")+"$slot")},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){when(type){"threshold"->OutlinedTextField(value,{value=it.filter(Char::isDigit)},label={Text(e.str("label"))});"guest"->{listOf("e" to "За ебалы","random" to "Рандомайзер","none" to "Без гостей").forEach{(k,label)->Row{RadioButton(mode==k,{mode=k});Text(label)}};OutlinedTextField(limit,{limit=it.filter(Char::isDigit)},label={Text(scmTr("Мест"))});OutlinedTextField(cost,{cost=it.filter(Char::isDigit)},label={Text(scmTr("Стоимость Е"))});ScmSettingSwitch("Авторандомайзер","",auto){auto=it}};"announcement"->{OutlinedTextField(time,{time=it},label={Text(scmTr("ЧЧ:ММ"))});OutlinedTextField(text,{text=it.take(2400)},label={Text(scmTr("Анонс"))})};"payment"->{Text(scmTr("Текущие реквизиты: ")+"${e.str("details")}");OutlinedTextField(method,{method=it},label={Text(scmTr("Способ оплаты"))});OutlinedTextField(phone,{phone=it},label={Text(scmTr("Телефон / счёт"))});OutlinedTextField(bank,{bank=it},label={Text(scmTr("Банк"))});OutlinedTextField(comment,{comment=it},label={Text(scmTr("Комментарий"))})}}}},confirmButton={ScmButton(enabled=when(type){"threshold"->value.toIntOrNull()!=null;"guest"->mode=="none"||(limit.toIntOrNull()!=null&&cost.toIntOrNull()!=null);"announcement"->time.matches(Regex("[0-2][0-9]:[0-5][0-9]"))&&text.isNotBlank();else->phone.isNotBlank()&&bank.isNotBlank()},onClick={val p=json("slot" to slot,"round" to e.str("round"),"confirm" to true);val a=when(type){"threshold"->{p.put("code",e.str("code")).put("previous",e.optInt("previous")).put("value",value.toInt());"threshold"};"guest"->{p.put("previous",old).put("value",json("mode" to mode,"limit" to if(mode=="none")0 else limit.toInt(),"cost" to if(mode=="e")cost.toInt() else 0,"auto" to (mode=="random"&&auto)));"guest_config"};"announcement"->{p.put("revision",e.str("revision")).put("time",time).put("announcement",text);"live_announcement"};else->{p.put("revision",e.str("revision")).put("method",method).put("phone",phone).put("bank",bank).put("comment",comment);"live_payment"}};submit(StaffCommand("collections",a,p,"Сохранить настройки?"))}){Text(scmTr("Сохранить"))}},dismissButton={TextButton(onClick=close){Text(scmTr("Отмена"))}})
}
@Composable private fun GoldWizard(token:String,initial:Int,close:()->Unit,submit:(StaffCommand)->Unit){
    var slot by remember{mutableIntStateOf(initial)};var mode by remember{mutableStateOf("manual")};var guest by remember{mutableStateOf("none")};var auto by remember{mutableStateOf(false)};val fields=remember{mutableStateMapOf<String,String>()};var preview by remember{mutableStateOf<JSONObject?>(null)};var error by remember{mutableStateOf("")};var busy by remember{mutableStateOf(false)};val scope=rememberCoroutineScope()
    val names=listOf("start_time" to "Время ЧЧ:ММ","announcement_text" to "Анонс","collector_nick" to "Ник собирателя","collector_tag" to "Тег собирателя","max_donat" to "Места дилеров","max_ruby" to "Места спонсоров","max_guest" to "Места гостей","min_tickets" to "Минимум билетов","min_ruby" to "Минимум алмазов","max_tickets" to "Всего билетов","payment_method" to "Способ оплаты (sbp/ip/self_employed)","payment_phone" to "Телефон / счёт","payment_bank" to "Банк","payment_comment" to "Комментарий","ticket_price" to "Цена билета","party_count" to "Номер вечеринки","guest_e_cost" to "Цена гостя Е")
    val numeric=setOf("max_donat","max_ruby","max_guest","min_tickets","min_ruby","max_tickets","ticket_price","party_count","guest_e_cost")
    fun payload():JSONObject{val s=json("mode" to mode,"guest_admission_mode" to guest,"auto_randomizer_enabled" to (guest=="random"&&auto));names.forEach{(k,_)->val v=fields[k].orEmpty();s.put(k,if(k in numeric)v.toIntOrNull()?:0 else v)};return json("slot" to slot,"settings" to s)}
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
                    Text(scmTr("Сбор №")+"$slot · ${if(mode=="manual")"Ручной" else "Автоматический"}")
                    names.filter{it.first!="payment_phone"&&it.first!="payment_comment"}.forEach{(k,label)->val value=fields[k].orEmpty();if(value.isNotBlank())Text("$label: $value")}
                    Text(if(slot==1)scmTr("Будет опубликован анонс") else scmTr("Будет сохранён черновик"))
                }else{
                    if(step==0){
                        ScmTabStrip(listOf("Дневной №1","Вечерний №2"),slot-1){slot=it+1}
                        ScmTabStrip(listOf("Ручной","Авто"),if(mode=="manual")0 else 1){mode=if(it==0)"manual" else "auto"}
                    }
                    val selected=when(step){0->names.take(4);1->names.subList(4,10);else->names.drop(10)}
                    selected.forEach{(k,label)->
                        if(k=="payment_method"){
                            Text(scmTr("Способ оплаты"),color=GoldLight)
                            listOf("sbp" to "СБП","ip" to "ИП","self_employed" to "Самозанятый").forEach{(key,name)->Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){RadioButton(fields[k]==key,{fields[k]=key});Text(name)}}
                        }else if(k!="guest_e_cost"||guest=="e"){
                            OutlinedTextField(fields[k].orEmpty(),{fields[k]=if(k in numeric)it.filter(Char::isDigit).take(10)else it.take(2400)},label={Text(label)},modifier=Modifier.fillMaxWidth(),singleLine=k !in listOf("announcement_text","payment_comment"))
                        }
                    }
                    if(step==2){
                        Text(scmTr("Режим гостей"),color=GoldLight)
                        listOf("none" to "Без гостей","e" to "За ебалы","random" to "Рандомайзер").forEach{(k,label)->Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){RadioButton(guest==k,{guest=k});Text(label)}}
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
@Composable private fun GoldManualAdd(token:String,slot:Int,round:String,close:()->Unit,submit:(StaffCommand)->Unit){
    var tag by remember{mutableStateOf("")};var nick by remember{mutableStateOf("")};var user by remember{mutableStateOf<JSONObject?>(null)};var matches by remember{mutableStateOf<List<JSONObject>>(emptyList())};var external by remember{mutableStateOf(false)};var role by remember{mutableStateOf("guest")};var amount by remember{mutableStateOf("1")};var reason by remember{mutableStateOf("")};var checked by remember{mutableStateOf(false)};var error by remember{mutableStateOf("")};val scope=rememberCoroutineScope()
    ScmDialog(onDismissRequest=close,title={Text(scmTr("Добавить участника в сбор №")+"$slot")},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){if(error.isNotBlank())ScmBanner(error,true);ScmSettingSwitch("Без регистрации","Новый внешний профиль",external){external=it;user=null;matches=emptyList()};OutlinedTextField(tag,{tag=it.take(50);user=null;matches=emptyList()},label={Text(scmTr("Игровой тег"))});if(external)OutlinedTextField(nick,{nick=it.take(64)},label={Text(scmTr("Игровой ник"))})else{ScmOutline({scope.launch{try{matches=goldAction(token,"collections","find_participant",json("slot" to slot,"tag" to tag.trim())).rows("rows");error=""}catch(e:Exception){error=goldError(e)}}},enabled=tag.isNotBlank()){Text(scmTr("Найти профиль"))};matches.forEach{r->TextButton(onClick={user=r}){Text("${if(user==r)"✓ " else ""}${r.str("nick")} · ${r.str("tag")}")}}};listOf("guest" to "Гость","donat" to "Дилер","ruby" to "Спонсор").forEach{(k,label)->Row{RadioButton(role==k,{role=k;checked=false});Text(label)}};if(role!="guest"){OutlinedTextField(amount,{amount=it.filter(Char::isDigit)},label={Text(scmTr("Количество"))});ScmSettingSwitch("Оплата / подтверждение проверены","Проверка выполнена отдельно",checked){checked=it}};OutlinedTextField(reason,{reason=it.take(500)},label={Text(scmTr("Причина ручного добавления"))})}},confirmButton={ScmButton(enabled=tag.isNotBlank()&&reason.isNotBlank()&&(if(external)nick.isNotBlank()else user!=null)&&(role=="guest"||(checked&&amount.toIntOrNull()?.let{it>0}==true)),onClick={val p=json("slot" to slot,"round" to round,"role" to role,"amount" to if(role=="guest")1 else amount.toInt(),"tag" to tag.trim(),"reason" to reason.trim(),"confirm" to true,"external_payment_confirmed" to checked,"new_unregistered" to external);if(external)p.put("nick",nick.trim())else p.put("uid",user!!.optLong("uid"));submit(StaffCommand("collections","manual_add",p,"Подтвердить ручное добавление?"))}){Text(scmTr("Добавить"))}},dismissButton={TextButton(onClick=close){Text(scmTr("Отмена"))}})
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
            ScmTileSpec("Пользователи и права","Блокировки, назначения",R.drawable.ic_scm_lock){open("security")},
            ScmTileSpec("Архив чеков","Документы",R.drawable.ic_scm_folder){open("archive")},
            ScmTileSpec("Отчёты","PDF и реестры",R.drawable.ic_scm_ranking){open("reports")},
            ScmTileSpec("Дисциплина","Выговоры",R.drawable.ic_scm_warning){open("discipline")},
            ScmTileSpec("Оформление сборов","Фото и видео",R.drawable.ic_scm_palette){open("artwork")},
            ScmTileSpec("Мероприятия","Розыгрыш · Мегапати",R.drawable.ic_scm_gold_calendar){open("events_admin")},
            ScmTileSpec("Релизы приложения","Закрытые APK",R.drawable.ic_scm_download){open("releases")},
            ScmTileSpec("Журнал действий","История операций",R.drawable.ic_scm_log){open("audit")}
        ),dense=true)
    }else{
        ScmTileGrid(listOf(
            ScmTileSpec("Управление сборами","Создание и запуск",R.drawable.ic_scm_calendar){open("rounds")},
            ScmTileSpec("Заявки на сборы","Проверка и докупки",R.drawable.ic_scm_receipt){open("inbox")},
            ScmTileSpec("Пользователи","Поиск и контакты",R.drawable.ic_scm_guests){open("users")},
            ScmTileSpec("Модерация чата","Сообщения SCM CHAT",R.drawable.ic_scm_moderation){open("moderation")},
            ScmTileSpec("Уведомления","Заявки и настройки",R.drawable.ic_scm_notification){open("notifications")},
            ScmTileSpec("Настройки панели","Игровой оверлей",R.drawable.ic_scm_settings){open("staff_settings")}
        ),dense=true)
        if(!root){
            ScmActionTile("Архив чеков","Сохранённые документы",R.drawable.ic_scm_folder){open("archive")}
            ScmActionTile("Журнал действий","История операций",R.drawable.ic_scm_log){open("audit")}
        }
        if(root)ScmButton({open("super")},Modifier.fillMaxWidth()){ScmGlyph(R.drawable.ic_scm_crown);Spacer(Modifier.width(8.dp));Text(scmTr("Режим суперадминистратора"))}
    }
    ScmOutline(back,Modifier.fillMaxWidth()){ScmGlyph(R.drawable.ic_scm_back);Spacer(Modifier.width(8.dp));Text(if(advanced)scmTr("Назад в режим модератора") else scmTr("Назад в приложение"))}
}

internal fun staffParentSection(section:String,role:String?):String=when{
    section in listOf("roster","settings","live","shortlists")->"rounds"
    section in listOf("receipts","current_receipts","topup","inbox")->"proofs"
    role=="superadmin"&&section in listOf("reports","discipline","artwork","releases","audit","archive","security","events_admin")->"super"
    else->""
}
