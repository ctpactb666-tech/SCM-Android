package com.scm.party

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.util.UUID
import java.io.File
import androidx.core.content.FileProvider

internal fun participationAmountLabel(data:JSONObject):String {
    if(data.str("role")=="ruby"){
        val amount=listOf("diamonds","amount","quantity").map{data.optLong(it,0)}.firstOrNull{it>0}
        return amount?.let{"Алмазы: $it"}?:"Денежный перевод не требуется"
    }
    return "Сумма: ${data.optLong("price")} ₽"
}

@Composable internal fun GoldCollection(token:String,row:JSONObject,role:String?,onStaffReceipts:(Int)->Unit={},changed:()->Unit){
    val slot=row.optInt("slot");val ctx=LocalContext.current;val scope=rememberCoroutineScope();var offer by remember(slot){mutableStateOf<JSONObject?>(null)};var error by remember{mutableStateOf("")};var busy by remember{mutableStateOf(false)};var confirm by remember{mutableStateOf<Pair<String,JSONObject>?>(null)};var paid by remember{mutableStateOf<Pair<String,Boolean>?>(null)};var draft by rememberSaveable(stateSaver=Saver<JSONObject?,String>(save={it?.toString().orEmpty()},restore={it.takeIf(String::isNotEmpty)?.let(::JSONObject)})){mutableStateOf<JSONObject?>(null)};var quote by remember{mutableStateOf<JSONObject?>(null)};var quantity by rememberSaveable{mutableStateOf("")};var remaining by remember{mutableLongStateOf(0)};var roster by remember{mutableStateOf<List<JSONObject>?>(null)};var topups by remember{mutableStateOf<List<JSONObject>?>(null)};var tab by rememberSaveable(slot){mutableIntStateOf(0)};var participation by remember(token,slot){mutableStateOf<JSONObject?>(null)};var ownProof by remember(token,slot){mutableStateOf<ReceiptBytes?>(null)}
    var liveRound by remember(token,slot){mutableStateOf<JSONObject?>(null)}
    var selectedParticipant by remember(token,slot){mutableStateOf<JSONObject?>(null)}
    val currentRound=liveRound?:row
    val diamondsOnly=diamondOnlyRound(currentRound)
    var compatibility by remember(token,slot){mutableStateOf("")}
    suspend fun load(){
        val warnings=mutableListOf<String>()
        roster=goldAction(token,"collections","public_roster",json("slot" to slot)).rows("participants")
        try{liveRound=goldAction(token,"collections","round_details",json("slot" to slot))}catch(e:ApiError){if(!e.isMissingApi())throw e;warnings.add("Подробные условия требуют обновления сервера.")}
        val o=goldAction(token,"collections","guest_offer",json("slot" to slot));offer=o
        participation=null;topups=null
        if(o.str("round").isNotBlank()&&(liveRound?:row).optBoolean("open")){
            try{participation=goldAction(token,"payment","state",json("slot" to slot,"round" to o.str("round"),"profile" to o.optLong("profile_id")));topups=participation?.rows("topups")}
            catch(e:ApiError){if(!e.isMissingApi())throw e;warnings.add("Для оформления участия обновите сервер SCM Bot.")}
        }
        compatibility=warnings.joinToString(" ")
    }
    suspend fun operation(f:suspend ()->Unit){if(busy)return;busy=true;try{f();error=""}catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}finally{busy=false}}
    fun base():JSONObject {val o=requireNotNull(offer);return json("slot" to slot,"round" to o.str("round"),"profile" to o.optLong("profile_id"))}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null)scope.launch{operation{val d=requireNotNull(draft);val path="/payment/upload?slot=$slot&profile=${d.optLong("profile")}&round=${enc(d.str("round"))}&draft=${enc(d.str("draft"))}"+(if(d.optLong("topup_id")>0)"&topup_id=${d.optLong("topup_id")}" else "");goldHttp(path,token,raw=goldFile(ctx,uri,20*1024*1024));draft=null;changed();load()}}}
    var cameraUri by rememberSaveable { mutableStateOf<Uri?>(null) }; var cameraFile by rememberSaveable(stateSaver=Saver<File?,String>(save={it?.absolutePath.orEmpty()},restore={it.takeIf(String::isNotEmpty)?.let(::File)})) { mutableStateOf<File?>(null) }
    val camera=rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()){ok->val file=cameraFile;val uri=cameraUri;cameraFile=null;cameraUri=null;if(ok&&file!=null&&uri!=null)scope.launch{try{operation{val d=requireNotNull(draft);val path="/payment/upload?slot=$slot&profile=${d.optLong("profile")}&round=${enc(d.str("round"))}&draft=${enc(d.str("draft"))}"+(if(d.optLong("topup_id")>0)"&topup_id=${d.optLong("topup_id")}" else "");goldHttp(path,token,raw=goldFile(ctx,uri,20*1024*1024));draft=null;changed();load()}}finally{file.delete()}}else file?.delete()}
    LaunchedEffect(token,slot,currentRound.optBoolean("open")){while(true){if(draft==null&&quote==null&&paid==null&&confirm==null&&ownProof==null)operation{load()};delay(12000)}}
    LaunchedEffect(draft){while(draft!=null){remaining=(draft!!.optDouble("deadline",Double.NaN).let{if(it.isNaN())Long.MAX_VALUE else (it.toLong()-System.currentTimeMillis()/1000).coerceAtLeast(0)});delay(1000)}}
    ScmSection("Сбор №$slot (${if(slot==1)"Дневной" else "Вечерний"})");if(tab==0)ScmRoundArtwork(slot,token=token);if(error.isNotBlank())ScmBanner(error,true);if(compatibility.isNotBlank())ScmBanner(compatibility)
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth(),color=GoldMid)
    ScmTabStrip(listOf("Информация",roster?.let{"Участники (${it.size})"}?:"Участники","Чеки"),tab,!busy){tab=it}
    Column(Modifier.fillMaxWidth().then(scmReveal(tab,6f)),verticalArrangement=Arrangement.spacedBy(9.dp)){
    if(tab==0){
    val o=offer
    ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
        GoldRoundSummary(currentRound)
        HorizontalDivider(color=GoldMid.copy(alpha=.35f))
        GoldRoundTerms(currentRound)
        if(!diamondsOnly)GoldDetailLine(R.drawable.ic_scm_info,"Правила","За ебалы или пропуск — не чаще одного раза в 14 суток")
    }}
    if(currentRound.optBoolean("open")){
        ScmSection("Участие")
        val state=participation
        val phase=state?.str("state").orEmpty()
        val currentRole=state?.str("role").orEmpty()
        val isNew=phase=="new"
        val canAct=!busy&&draft==null&&quote==null
        if(state==null)ScmBanner("Проверяем вашу заявку и доступные места…")
        if(state!=null&&!isNew){
            ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text("Ваше участие · ${roleLabel(currentRole)}",color=GoldLight,style=MaterialTheme.typography.titleMedium)
                Text(when(phase){"confirmed"->"Участие подтверждено";"review"->"Чек отправлен. Ожидайте решения администратора";"rejected"->"Чек отклонён. Отправьте исправленный документ";"draft"->"Заявка создана. Ожидается чек";"expired"->"Срок отправки истёк. Если уже оплатили, обратитесь к администрации";else->"Статус участия обновляется"})
                if(state.optInt("tickets")>0)Text("Билеты: ${state.optInt("tickets")}")
                if(state.optInt("diamonds")>0)Text("Алмазы: ${state.optInt("diamonds")}")
                if(state.optLong("price")>0)Text("Сумма: ${state.optLong("price")} ₽")
                if(state.optBoolean("has_receipt"))ScmOutline({scope.launch{operation{val media=goldHttp("/receipts/own_media",token,json("slot" to slot,"uid" to o?.optLong("profile_id")),max=20*1024*1024);ownProof=ReceiptBytes(media.bytes,media.mime)}}},Modifier.fillMaxWidth(),!busy){Text("Посмотреть отправленный чек")}
            }}
        }
        val full=roundRecruitmentFull(currentRound)
        if(full)ScmBanner("Все места заняты. Новые заявки недоступны. Ранее созданные заявки остаются доступны по своему статусу.")
        if(isNew&&!full){
        if(!diamondsOnly){ScmSection("Дилер","Билеты")
        ScmActionTile("Купить билеты",if(isNew&&state?.optBoolean("can_dealer")==true)"Выбрать количество билетов" else if(isNew)"Места или билеты недоступны" else "Недоступно при текущей заявке",R.drawable.ic_scm_receipt,canAct&&isNew&&state?.optBoolean("can_dealer")==true){paid="donat" to false;quantity=""}
        }
        ScmSection("Спонсор",if(diamondsOnly)diamondMinimumLabel(currentRound) else "Алмазы")
        ScmActionTile("Участвовать за алмазы",if(isNew&&state?.optBoolean("can_sponsor")==true)"Выбрать количество алмазов" else if(isNew)"Места недоступны" else "Недоступно при текущей заявке",R.drawable.ic_scm_diamond,canAct&&isNew&&state?.optBoolean("can_sponsor")==true){paid="ruby" to false;quantity=""}
        if(!diamondsOnly){ScmSection("Гость","Е-баллы или пропуск")
        if(o!=null){
            val available=isNew&&o.optInt("available")>0&&o.str("wait_message").isBlank()&&o.str("round").isNotBlank()
            if(isNew&&o.str("wait_message").isNotBlank())ScmBanner(o.str("wait_message"))
            if(isNew&&o.optInt("available")<=0)Text("Свободных гостевых мест нет",color=MaterialTheme.colorScheme.onSurfaceVariant)
            ScmButton(enabled=canAct&&available&&o.optLong("cost")>0&&o.optLong("balance")>=o.optLong("cost"),onClick={confirm="guest_e" to json("slot" to slot,"round" to o.str("round"),"profile_id" to o.optLong("profile_id"),"cost" to o.optLong("cost"),"confirm" to true)},modifier=Modifier.fillMaxWidth()){Text("Участвовать за ${o.optLong("cost")} Е")}
            o.rows("passes").forEach{pass->ScmOutline(enabled=canAct&&available,onClick={confirm="guest_pass" to json("slot" to slot,"round" to o.str("round"),"profile_id" to o.optLong("profile_id"),"pass_id" to pass.optLong("id"),"confirm" to true)},modifier=Modifier.fillMaxWidth()){Text("Использовать пропуск: ${pass.str("title")}")}}
        }
        }
        }
        if(phase=="confirmed"&&state?.optBoolean("can_topup")==true&&currentRole in listOf("donat","ruby"))ScmOutline({paid=currentRole to true;quantity=""},Modifier.fillMaxWidth(),canAct){Text(if(currentRole=="donat")"Докупить билеты" else "Добавить алмазы")}
        if(state?.optBoolean("can_resume")==true&&draft==null)ScmButton({scope.launch{operation{draft=goldAction(token,"payment","draft",base().put("consent",true))}}},Modifier.fillMaxWidth(),!busy){Text(if(phase=="rejected")"Отправить исправленный чек" else "Продолжить отправку чека")}
        topups.orEmpty().forEach{p->ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){Text("Докупка №${p.optLong("topup_id")}");ScmReceiptStatus(p.str("status"));if(p.str("status") in listOf("awaiting_receipt","rejected"))ScmOutline({scope.launch{operation{draft=goldAction(token,"payment","topup_draft",base().put("topup_id",p.optLong("topup_id")).put("consent",true))}}},Modifier.fillMaxWidth(),canAct){Text(if(p.str("status")=="rejected")"Отправить исправленный чек" else "Отправить чек")}}}}
    } else ScmBanner("Сбор закрыт. Участие недоступно.")
    draft?.let{d->ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){Text("Подтверждение участия",style=MaterialTheme.typography.titleMedium);Text(d.str("details").ifBlank{"Денежный перевод не требуется. Отправьте скриншот алмазов."});Text(participationAmountLabel(d));if(remaining!=Long.MAX_VALUE)Text("Осталось: ${remaining/60}:${(remaining%60).toString().padStart(2,'0')}");ScmButton({picker.launch(arrayOf("image/jpeg","image/png","image/webp","application/pdf"))},Modifier.fillMaxWidth(),!busy&&remaining>0){Text("Выбрать чек")};ScmOutline({val dir=File(ctx.cacheDir,"captures").apply{mkdirs()};val f=File.createTempFile("proof-",".jpg",dir);val u=FileProvider.getUriForFile(ctx,"${ctx.packageName}.files",f);cameraFile=f;cameraUri=u;try{camera.launch(u)}catch(_:Exception){f.delete();cameraFile=null;cameraUri=null;error="Камера недоступна"}},Modifier.fillMaxWidth(),!busy&&remaining>0){Text("Сфотографировать чек")};Text("При неопределённом результате не оплачивайте повторно. Проверьте статус чека.")}}}
    }
    if(tab==1){
        ScmSection("Участники",roster?.let{"Подтверждённых: ${it.size}"}?:"Загрузка списка")
        ScmOutline({scope.launch{operation{load()}}},Modifier.fillMaxWidth(),!busy){ScmGlyph(R.drawable.ic_scm_refresh);Spacer(Modifier.width(6.dp));Text("Обновить список")}
        (if(diamondsOnly)listOf("ruby") else listOf("donat","ruby","guest")).forEach{kind->
            val group=roster.orEmpty().filter{it.str("role")==kind}
            if(group.isNotEmpty()){
                ScmSection(when(kind){"donat"->"Дилеры";"ruby"->"Спонсоры";else->"Гости"},"Участников: ${group.size}")
                group.forEach{r->ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    ScmParticipant(r.str("nick"),r.str("tag"),r.str("role"),r.str("source"),staffRole=r.str("staff_role"))
                    ScmOutline({selectedParticipant=r},Modifier.fillMaxWidth()){Text("Открыть профиль")}
                }}}
            }
        }
        if(roster?.isEmpty()==true)Text("Нет подтверждённых участников")
    }
    if(tab==2){
        if(isStaffRole(role))ScmActionTile("Чеки текущего сбора","Просмотр и проверка документов · сбор №$slot",R.drawable.ic_scm_receipt){onStaffReceipts(slot)}
        GoldMyReceipts(token,slot)
    }
    }
    selectedParticipant?.let{r->GoldRosterProfile(r,isStaffRole(role),token){selectedParticipant=null}}
    ownProof?.let{proof->GoldOwnReceiptDialog(ctx,proof){ownProof=null}}
    confirm?.let{(a,p)->ScmDialog(onDismissRequest={confirm=null},title={Text("Подтвердить участие")},text={Text(if(a=="guest_e")"Будет списано ${p.optLong("cost")} Е. Участие не чаще одного раза в 14 суток." else "Будет использован выбранный пропуск.")},confirmButton={ScmButton({confirm=null;scope.launch{operation{goldAction(token,"collections",a,p);changed();load()}}},enabled=!busy){Text("Подтвердить")}},dismissButton={TextButton(onClick={confirm=null}){Text("Отмена")}})}
    paid?.let{(r,top)->ScmDialog(onDismissRequest={paid=null;quote=null},title={Text(if(top)"Докупка" else "Участие: ${roleLabel(r)}")},text={Column{OutlinedTextField(quantity,{quantity=it.filter(Char::isDigit).take(6)},label={Text(if(r=="donat")"Количество билетов" else "Количество алмазов")},singleLine=true);if(!top)currentRound.optJSONObject("terms")?.let{terms->Text("Минимум: ${terms.optInt(if(r=="donat")"min_tickets" else "min_diamonds")}")};Text(if(r=="ruby")"Количество алмазов и доступность мест проверяются на сервере." else "Цена и доступность проверяются на сервере.")}},confirmButton={ScmButton(enabled=!busy&&quantity.toIntOrNull()?.let{it>0}==true,onClick={scope.launch{operation{val p=base();if(top&&slot==2){p.put("quantity",quantity.toInt());quote=goldAction(token,"payment","topup_quote",p).put("client_topup",true)}else{p.put("role",r).put("amount",quantity.toInt()).put("topup",top);quote=goldAction(token,"payment","quote",p)};paid=null}}}){Text(if(r=="ruby")"Продолжить" else "Рассчитать")}})}
    quote?.let{q->ScmDialog(onDismissRequest={quote=null},title={Text("Условия участия")},text={Column{Text(q.str("terms"));Text(participationAmountLabel(q));Text("На отправку чека — 5 минут.")}},confirmButton={ScmButton(enabled=!busy,onClick={scope.launch{operation{val p=JSONObject(q.toString()).put("consent",true);val top=q.optBoolean("client_topup");if(top)p.put("request_key",UUID.randomUUID().toString().replace("-",""));draft=goldAction(token,"payment",if(top)"topup_begin" else "begin",p);quote=null;load()}}}){Text("Согласен · продолжить")}},dismissButton={TextButton(onClick={quote=null}){Text("Отмена")}})}
}

@Composable private fun GoldDetailLine(icon:Int,label:String,value:String){
    Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        ScmGoldMedallion(icon,diameter=36)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
            Text(label,color=MaterialTheme.colorScheme.onSurfaceVariant,style=MaterialTheme.typography.labelMedium)
            Text(value,color=GoldLight,style=MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable internal fun GoldRoundTerms(row:JSONObject){
    if(!row.optBoolean("open"))return
    val terms=row.optJSONObject("terms")
    val mode=row.str("guest_mode")
    if(diamondOnlyRound(row))return // Minimum is already displayed prominently in GoldRoundSummary.
    GoldDetailLine(R.drawable.ic_scm_ticket,"Минимум для дилера",terms?.optInt("min_tickets",0)?.takeIf{it>0}?.let{"$it бил."}?:"Уточняется")
    GoldDetailLine(R.drawable.ic_scm_coins,"Цена одного билета",terms?.optLong("ticket_price",0)?.takeIf{it>0}?.let{"$it ₽"}?:"Не указана")
    GoldDetailLine(R.drawable.ic_scm_diamond,"Минимум для спонсора",terms?.optInt("min_diamonds",0)?.takeIf{it>0}?.let{"$it алмазов"}?:"Уточняется")
    GoldDetailLine(R.drawable.ic_scm_coins,"Стоимость гостевого участия",when(mode){"none"->"Гости отключены";"random"->"Рандомайзер";"e","legacy"->row.optLong("guest_cost_e",0).takeIf{it>0}?.let{"$it Е"}?:"Не указана";else->"Уточняется"})
}

@Composable internal fun GoldRosterProfile(r:JSONObject,staff:Boolean,token:String,onClose:()->Unit){
    ScmDialog(onDismissRequest=onClose,title={Text("Профиль участника")},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
        ScmParticipant(r.str("nick"),r.str("tag"),r.str("role"),r.str("source"),staffRole=r.str("staff_role"))
        if(staff){
            if(r.str("name").isNotBlank()){Text("Имя");ScmCopyText(r.str("name"),"Имя")}
            if(r.optLong("telegram_uid")>0){Text("Telegram ID");ScmCopyText(r.optLong("telegram_uid").toString(),"Telegram ID");ScmTelegramContact(r.str("username"),r.optLong("telegram_uid"))}
            if(r.optLong("user_id")!=0L)GoldStaffContact(token,r.optLong("user_id"))
            if(r.str("status").isNotBlank())Text(r.str("status"))
            if(r.optInt("amount")>0&&r.str("role")!="guest")Text((if(r.str("role")=="donat")"Билетов: " else "Алмазов: ")+r.optInt("amount"))
        }
    }},confirmButton={TextButton(onClick=onClose){Text("Закрыть")}})
}
