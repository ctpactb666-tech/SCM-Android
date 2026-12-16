package com.scm.party

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.UUID
import java.io.File
import androidx.core.content.FileProvider

internal fun proofMime(raw:ByteArray):String {
    require(raw.isNotEmpty()){"Файл пуст."}
    if(raw.size>=5&&raw.copyOfRange(0,5).contentEquals("%PDF-".toByteArray()))return "application/pdf"
    if(raw.size>=3&&raw[0]==0xff.toByte()&&raw[1]==0xd8.toByte()&&raw[2]==0xff.toByte())return "image/jpeg"
    if(raw.size>=8&&raw.copyOfRange(0,8).contentEquals(byteArrayOf(0x89.toByte(),0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a)))return "image/png"
    if(raw.size>=12&&raw.copyOfRange(0,4).contentEquals("RIFF".toByteArray())&&raw.copyOfRange(8,12).contentEquals("WEBP".toByteArray()))return "image/webp"
    error("Поддерживаются JPG, PNG, WEBP и PDF.")
}

internal fun participationAmountLabel(data:JSONObject):String {
    if(data.str("role")=="ruby"){
        val amount=listOf("diamonds","amount","quantity").map{data.optLong(it,0)}.firstOrNull{it>0}
        return amount?.let{"Алмазы: $it"}?:"Денежный перевод не требуется"
    }
    return "Сумма: ${data.optLong("price")} ₽"
}

@Composable internal fun GoldCollection(token:String,row:JSONObject,role:String?,onStaffReceipts:(Int)->Unit={},autoResume:Boolean=false,changed:()->Unit){
    val slot=row.optInt("slot");val ctx=LocalContext.current;val scope=rememberCoroutineScope();var offer by remember(token,slot){mutableStateOf<JSONObject?>(null)};var error by remember(token,slot){mutableStateOf("")};var busy by remember(token,slot){mutableStateOf(false)};var confirm by remember(token,slot){mutableStateOf<Pair<String,JSONObject>?>(null)};var paid by remember(token,slot){mutableStateOf<Pair<String,Boolean>?>(null)};var draft by rememberSaveable(token,slot,stateSaver=Saver<JSONObject?,String>(save={it?.toString().orEmpty()},restore={it.takeIf(String::isNotEmpty)?.let(::JSONObject)})){mutableStateOf<JSONObject?>(null)};var quote by remember(token,slot){mutableStateOf<JSONObject?>(null)};var quantity by rememberSaveable(token,slot){mutableStateOf("")};var remaining by remember(token,slot){mutableLongStateOf(0)};var roster by remember(token,slot){mutableStateOf<List<JSONObject>?>(null)};var topups by remember(token,slot){mutableStateOf<List<JSONObject>?>(null)};var tab by rememberSaveable(token,slot){mutableIntStateOf(0)};var participation by remember(token,slot){mutableStateOf<JSONObject?>(null)};var ownProof by remember(token,slot){mutableStateOf<ReceiptBytes?>(null)}
    var liveRound by remember(token,slot){mutableStateOf<JSONObject?>(null)}
    var selectedParticipant by remember(token,slot){mutableStateOf<JSONObject?>(null)}
    val currentRound=liveRound?:row
    val diamondsOnly=diamondOnlyRound(currentRound)
    var compatibility by remember(token,slot){mutableStateOf("")}
    var loadGeneration by remember(token,slot){mutableLongStateOf(0L)}
    var receiptRefresh by remember(token,slot){mutableLongStateOf(0L)}
    var rosterError by remember(token,slot){mutableStateOf("")}
    var refreshError by remember(token,slot){mutableStateOf("")}
    suspend fun load(background:Boolean=false)=coroutineScope{
        val epoch=loadGeneration
        fun current()=epoch==loadGeneration&&(!background||(!busy&&draft==null))
        // Independent, read-only requests run concurrently; the roster does not block participation.
        val rosterJob=launch{
            try{
                val fetched=goldAction(token,"collections","public_roster",json("slot" to slot)).rows("participants")
                if(current()){if(roster?.toString()!=fetched.toString())roster=fetched;rosterError=""}
            }catch(e:CancellationException){throw e}catch(e:Exception){
                if(current()){if(e is ApiError&&e.status in listOf(401,403))roster=null;rosterError=goldError(e)}
            }
        }
        val roundJob=async{
            try{
                val fetched=goldAction(token,"collections","round_details",json("slot" to slot))
                if(current()&&liveRound?.toString()!=fetched.toString())liveRound=fetched
                fetched to ""
            }catch(e:ApiError){if(!e.isMissingApi())throw e;(liveRound?:row) to "Подробные условия требуют обновления сервера."}
        }
        val o=goldAction(token,"collections","guest_offer",json("slot" to slot))
        var fetchedParticipation:JSONObject?=null
        var paymentWarning=""
        // A nonempty server round token is required; state is read-only and validates the exact profile.
        if(o.str("round").isNotBlank()&&((liveRound?:row).optBoolean("open")||roundJob.await().first.optBoolean("open"))){
            try{fetchedParticipation=goldAction(token,"payment","state",json("slot" to slot,"round" to o.str("round"),"profile" to o.optLong("profile_id")))}
            catch(e:ApiError){if(!e.isMissingApi())throw e;paymentWarning="Для оформления участия обновите сервер SCM Bot."}
        }
        if(current()){
            if(offer?.toString()!=o.toString())offer=o
            if(participation?.toString()!=fetchedParticipation?.toString())participation=fetchedParticipation
            val freshTopups=fetchedParticipation?.rows("topups")
            if(topups?.toString()!=freshTopups?.toString())topups=freshTopups
        }
        val (fetchedRound,warning)=roundJob.await()
        rosterJob.join()
        if(current()){
            if(!fetchedRound.optBoolean("open")){roster=emptyList();rosterError="";participation=null;topups=null}
            compatibility=listOf(warning,paymentWarning).filter{it.isNotBlank()}.joinToString(" ")
        }
    }
    suspend fun operation(f:suspend ()->Unit){if(busy)return;loadGeneration++;busy=true;try{f();error=""}catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}finally{busy=false}}
    fun base():JSONObject {val o=requireNotNull(offer);return json("slot" to slot,"round" to o.str("round"),"profile" to o.optLong("profile_id"))}
    var selected by rememberSaveable(token,slot){mutableStateOf<String?>(null)}
    var selectedDraft by rememberSaveable(token,slot){mutableStateOf("")}
    var capturePath by rememberSaveable(token,slot){mutableStateOf<String?>(null)}
    var proof by remember(token,slot){mutableStateOf<ReceiptBytes?>(null)}
    var preview by remember(token,slot){mutableStateOf<ReceiptPage?>(null)}
    var proofError by rememberSaveable(token,slot){mutableStateOf("")}
    var proofNotice by rememberSaveable(token,slot){mutableStateOf("")}
    var preparing by remember(token,slot){mutableStateOf(false)}
    var sending by remember(token,slot){mutableStateOf(false)}
    var checkingProof by remember(token,slot){mutableStateOf(false)}
    var proofDiagnostic by rememberSaveable(token,slot){mutableStateOf("")}
    var resumedFromHome by remember(token,slot){mutableStateOf(false)}
    var uncertainProof by rememberSaveable(token,slot){mutableStateOf(false)}
    var cameraUri by rememberSaveable(token,slot){mutableStateOf<String?>(null)}
    var cameraPath by rememberSaveable(token,slot){mutableStateOf<String?>(null)}
    fun clearProof(){
        selected?.let{try{ctx.contentResolver.releasePersistableUriPermission(Uri.parse(it),Intent.FLAG_GRANT_READ_URI_PERMISSION)}catch(_:Exception){}}
        capturePath?.let{File(it).delete()};capturePath=null;selected=null;proof=null;preview=null;selectedDraft="";uncertainProof=false
    }
    fun chosen(uri:Uri,captured:String?=null){
        val fingerprint=draft?.str("draft").orEmpty()
        if(fingerprint.isBlank()){proofError="Заявка больше недоступна. Откройте её заново.";captured?.let{File(it).delete()};return}
        clearProof();proofError="";proofDiagnostic="";proofNotice="";selectedDraft=fingerprint;capturePath=captured;selected=uri.toString()
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null){
            chosen(uri)
            try{ctx.contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)}catch(_:Exception){}
        }else proofError="Файл не выбран. Можно повторить."
    }
    val camera=rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()){ok->
        val file=cameraPath;val uri=cameraUri;cameraPath=null;cameraUri=null
        if(ok&&file!=null&&uri!=null)chosen(Uri.parse(uri),file)
        else{file?.let{File(it).delete()};proofError="Съёмка отменена. Можно повторить."}
    }
    LaunchedEffect(selected,selectedDraft){
        val uri=selected?:return@LaunchedEffect
        preparing=true;proof=null;preview=null;proofError=""
        try{
            val raw=goldFile(ctx,Uri.parse(uri),20*1024*1024)
            val mime=proofMime(raw)
            require(draft?.str("draft")==selectedDraft){"Заявка изменилась. Выберите файл заново."}
            val value=ReceiptBytes(raw,mime)
            preview=renderReceipt(ctx,value,0);proof=value
        }catch(e:CancellationException){throw e}
        catch(e:Exception){proofError=e.message?.take(180)?:"Не удалось открыть выбранный файл"}
        finally{preparing=false}
    }
    fun copyPaymentNumber(number:String){
        val clipboard=ctx.getSystemService(android.content.ClipboardManager::class.java)
        val clip=android.content.ClipData.newPlainText(ScmTranslation.text(ctx,"Номер для оплаты"),number)
        if(android.os.Build.VERSION.SDK_INT>=33)clip.description.extras=android.os.PersistableBundle().apply{putBoolean("android.content.extra.IS_SENSITIVE",true)}
        clipboard.setPrimaryClip(clip)
        android.widget.Toast.makeText(ctx,ScmTranslation.text(ctx,"Номер скопирован"),android.widget.Toast.LENGTH_SHORT).show()
    }
    fun paymentStateArgs(d:JSONObject)=json("slot" to slot,"round" to d.str("round"),"profile" to d.optLong("profile"))
    fun installDraft(d:JSONObject){
        draft=d
        remaining=d.optDouble("deadline",Double.NaN).let{if(it.isNaN())Long.MAX_VALUE else (it.toLong()-System.currentTimeMillis()/1000).coerceAtLeast(0)}
        if(d.optLong("topup_id")==0L&&!d.optBoolean("topup")){
            participation=json("state" to "draft","role" to d.str("role"),"tickets" to d.optInt("tickets"),"diamonds" to d.optInt("diamonds"),"price" to d.optLong("price"),"can_resume" to true)
        }
    }
    fun proofReceived(d:JSONObject){
        loadGeneration++;receiptRefresh++
        if(d.optLong("topup_id")==0L&&!d.optBoolean("topup")){
            participation=json("state" to "review","role" to d.str("role"),"tickets" to d.optInt("tickets"),"diamonds" to d.optInt("diamonds"),"price" to d.optLong("price"),"has_receipt" to true)
        }
        draft=null;clearProof();proofError="";proofDiagnostic="";proofNotice=if(d.str("role")=="ruby")"Скриншот отправлен на проверку." else "Чек отправлен на проверку."
        changed()
    }
    fun sharedProofReceived(d:JSONObject,state:JSONObject):Boolean{
        val top=d.optLong("topup_id")
        if(top>0)return state.rows("topups").any{it.optLong("topup_id")==top&&it.str("status") in listOf("pending_review","approved")}
        if(!state.optBoolean("has_receipt")||state.str("role")!=d.str("role"))return false
        return if(d.optBoolean("topup"))state.str("state")=="review"
               else state.str("state") in listOf("review","confirmed")
    }
    suspend fun checkProofStatus(d:JSONObject){
        if(checkingProof||sending)return
        checkingProof=true
        try{
            val state=withTimeoutOrNull(12000){goldHttp("/payment/state",token,paymentStateArgs(d),connectMs=5000,readMs=8000).json()}
            if(state==null){proofError="Статус не подтверждён. Проверьте ещё раз. Не оплачивайте повторно.";uncertainProof=true;return}
            participation=state;topups=state.rows("topups")
            val top=d.optLong("topup_id")
            if(sharedProofReceived(d,state)){proofReceived(d);participation=state;return}
            val action=if(top>0)"topup_draft" else "draft"
            val args=paymentStateArgs(d).put("consent",true).apply{if(top>0)put("topup_id",top)}
            val fresh=try{withTimeoutOrNull(12000){goldHttp("/payment/"+action,token,args,connectMs=5000,readMs=8000).json()}}catch(e:ApiError){
                if(e.status==409){
                    proofError="Заявка больше не принимает этот чек. Если вы оплатили, обратитесь в поддержку. Не оплачивайте повторно."
                    uncertainProof=true
                    return
                }
                throw e
            }
            if(fresh!=null&&fresh.str("draft")==d.str("draft")){
                installDraft(fresh);uncertainProof=false;proofError="Чек не принят. Можно повторить отправку того же файла без повторной оплаты."
            }else{uncertainProof=true;proofError="Статус не подтверждён. Проверьте ещё раз. Не оплачивайте повторно."}
        }catch(e:CancellationException){throw e}
        catch(e:Exception){uncertainProof=true;proofError=goldError(e)+" Не оплачивайте повторно."}
        finally{checkingProof=false}
    }
    suspend fun sendProof(){
        if(sending||busy||preparing||checkingProof||uncertainProof||remaining<=0)return
        val d=draft?:return;val value=proof?:return
        if(d.str("draft")!=selectedDraft){proofError="Заявка изменилась. Выберите файл заново.";return}
        sending=true;proofError="";proofDiagnostic="";proofNotice="";uncertainProof=true
        var verify=false
        try{
            val path="/payment/upload?slot=$slot&profile=${d.optLong("profile")}&round=${enc(d.str("round"))}&draft=${enc(d.str("draft"))}"+(if(d.optLong("topup_id")>0)"&topup_id=${d.optLong("topup_id")}" else "")
            val result=goldHttp(path,token,raw=value.bytes).json()
            check(result.optBoolean("ok")&&result.str("status")==if(d.optLong("topup_id")>0)"pending_review" else "pending"){"Сервер не подтвердил отправку. Проверьте статус."}
            proofReceived(d)
        }catch(e:CancellationException){throw e}
        catch(e:Exception){
            proofError=if(e is ApiError)goldError(e) else "Сервер не подтвердил отправку. Сначала проверьте статус заявки."
            proofDiagnostic=if(e is ApiError)listOf("HTTP "+e.status,e.detail.takeIf{it.matches(Regex("[a-z_]{1,60}"))}.orEmpty(),e.phase,e.trace).filter{it.isNotBlank()}.joinToString(" · ") else e.javaClass.simpleName
            verify=true
        }finally{sending=false}
        if(verify)checkProofStatus(d)
    }
    val liveChanges=LocalScmCollectionChanges.current
    LaunchedEffect(token,slot,currentRound.optBoolean("open"),liveChanges,receiptRefresh){
        while(true){
            snapshotFlow{!sending&&!checkingProof&&!preparing&&!busy&&draft==null&&quote==null&&paid==null&&confirm==null&&ownProof==null}.first{it}
            val seen=liveChanges.value
            try{load(background=true);refreshError=""}catch(e:CancellationException){throw e}catch(e:Exception){refreshError=if(offer==null)goldError(e) else "Не удалось обновить сбор. Показаны последние полученные данные."}
            scmAwaitCollectionChange(liveChanges,seen,20000)
        }
    }
    LaunchedEffect(autoResume,offer?.str("round"),participation?.str("state"),busy){
        if(autoResume&&!resumedFromHome&&!busy&&draft==null&&offer!=null&&participation?.optBoolean("can_resume")==true){
            resumedFromHome=true
            operation{installDraft(goldAction(token,"payment","draft",base().put("consent",true)))}
        }
    }
    LaunchedEffect(token,slot,draft?.str("draft")){
        val d=draft?:return@LaunchedEffect
        while(draft?.str("draft")==d.str("draft")){
            delay(8000)
            if(sending||checkingProof||preparing||busy)continue
            try{
                val state=withTimeoutOrNull(12000){goldHttp("/payment/state",token,paymentStateArgs(d),connectMs=5000,readMs=8000).json()}?:continue
                if(sending||checkingProof||preparing||busy||draft?.str("draft")!=d.str("draft"))continue
                participation=state;topups=state.rows("topups")
                if(sharedProofReceived(d,state)){proofReceived(d);participation=state;break}
            }catch(e:CancellationException){throw e}catch(_:Exception){}
        }
    }
    LaunchedEffect(draft){while(draft!=null){remaining=(draft!!.optDouble("deadline",Double.NaN).let{if(it.isNaN())Long.MAX_VALUE else (it.toLong()-System.currentTimeMillis()/1000).coerceAtLeast(0)});delay(1000)}}
    ScmSection("Сбор №$slot (${if(slot==1)"Дневной" else "Вечерний"})");if(tab==0)ScmRoundArtwork(slot,token=token);if(error.isNotBlank())ScmBanner(error,true);if(refreshError.isNotBlank())ScmBanner(refreshError,true);if(compatibility.isNotBlank())ScmBanner(compatibility)
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth(),color=GoldMid)
    ScmTabStrip(listOf("Информация",roster?.let{"Участники (${it.size})"}?:"Участники","Чеки"),tab,!busy){tab=it}
    Column(Modifier.fillMaxWidth().then(scmReveal(tab,6f)),verticalArrangement=Arrangement.spacedBy(9.dp)){
    if(tab==0){
    val o=offer
    ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
        GoldRoundSummary(currentRound)
        HorizontalDivider(color=GoldMid.copy(alpha=.35f))
        GoldRoundTerms(currentRound)
        if(roundRoleEnabled(currentRound,"guest"))GoldDetailLine(R.drawable.ic_scm_info,"Правила","За ебалы или пропуск — не чаще одного раза в 14 суток")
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
                Text(scmTr("Ваше участие · ")+"${roleLabel(currentRole)}",color=GoldLight,style=MaterialTheme.typography.titleMedium)
                Text(when(phase){"test_registered"->"Предварительная запись. Оплата и чек после перевода в реальный сбор";"confirmed"->"Участие подтверждено";"review"->"Чек отправлен. Ожидайте решения администратора";"rejected"->"Чек отклонён. Отправьте исправленный документ";"draft"->"Заявка создана. Ожидается чек";"expired"->"Срок отправки истёк. Если уже оплатили, обратитесь к администрации";else->"Статус участия обновляется"})
                if(state.optInt("tickets")>0)Text(scmTr("Билеты: ")+"${state.optInt("tickets")}")
                if(state.optInt("diamonds")>0)Text(scmTr("Алмазы: ")+"${state.optInt("diamonds")}")
                if(state.optLong("price")>0)Text(scmTr("Сумма: ")+"${state.optLong("price")} ₽")
                if(state.optBoolean("has_receipt"))ScmOutline({scope.launch{operation{val media=goldHttp("/receipts/own_media",token,json("slot" to slot,"uid" to o?.optLong("profile_id")),max=20*1024*1024);ownProof=ReceiptBytes(media.bytes,media.mime)}}},Modifier.fillMaxWidth(),!busy){Text(scmTr("Посмотреть отправленный чек"))}
            }}
        }
        val full=roundRecruitmentFull(currentRound)
        if(full)ScmBanner("Все места заняты. Новые заявки недоступны. Ранее созданные заявки остаются доступны по своему статусу.")
        if(isNew&&!full){
        if(roundRoleEnabled(currentRound,"dealer")){ScmSection("Дилер","Билеты")
        ScmActionTile("Купить билеты",if(isNew&&state?.optBoolean("can_dealer")==true)"Выбрать количество билетов" else if(isNew)"Места или билеты недоступны" else "Недоступно при текущей заявке",R.drawable.ic_scm_receipt,canAct&&isNew&&state?.optBoolean("can_dealer")==true){paid="donat" to false;quantity=""}
        }
        if(roundRoleEnabled(currentRound,"sponsor")){
        ScmSection("Спонсор",if(diamondsOnly)diamondMinimumLabel(currentRound) else "Алмазы")
        ScmActionTile("Участвовать за алмазы",if(isNew&&state?.optBoolean("can_sponsor")==true)"Выбрать количество алмазов" else if(isNew)"Места недоступны" else "Недоступно при текущей заявке",R.drawable.ic_scm_diamond,canAct&&isNew&&state?.optBoolean("can_sponsor")==true){paid="ruby" to false;quantity=""}
        }
        if(roundRoleEnabled(currentRound,"guest")){ScmSection("Гость","Е-баллы или пропуск")
        if(o!=null){
            val available=isNew&&o.optInt("available")>0&&o.str("wait_message").isBlank()&&o.str("round").isNotBlank()
            if(isNew&&o.str("wait_message").isNotBlank())ScmBanner(o.str("wait_message"))
            if(isNew&&o.optInt("available")<=0)Text(scmTr("Свободных гостевых мест нет"),color=MaterialTheme.colorScheme.onSurfaceVariant)
            ScmButton(enabled=canAct&&available&&o.optLong("cost")>0&&o.optLong("balance")>=o.optLong("cost"),onClick={confirm="guest_e" to json("slot" to slot,"round" to o.str("round"),"profile_id" to o.optLong("profile_id"),"cost" to o.optLong("cost"),"confirm" to true)},modifier=Modifier.fillMaxWidth()){Text(scmTr("Участвовать за ")+"${o.optLong("cost")} Е")}
            o.rows("passes").forEach{pass->ScmOutline(enabled=canAct&&available,onClick={confirm="guest_pass" to json("slot" to slot,"round" to o.str("round"),"profile_id" to o.optLong("profile_id"),"pass_id" to pass.optLong("id"),"confirm" to true)},modifier=Modifier.fillMaxWidth()){Text(scmTr("Использовать пропуск: ")+"${pass.str("title")}")}}
        }
        }
        }
        if(phase=="confirmed"&&state?.optBoolean("can_topup")==true&&currentRole in listOf("donat","ruby"))ScmOutline({paid=currentRole to true;quantity=""},Modifier.fillMaxWidth(),canAct){Text(if(currentRole=="donat")scmTr("Докупить билеты") else scmTr("Добавить алмазы"))}
        if(state?.optBoolean("can_resume")==true&&draft==null)ScmButton({scope.launch{operation{installDraft(goldAction(token,"payment","draft",base().put("consent",true)))}}},Modifier.fillMaxWidth(),!busy){Text(scmTr(if(currentRole=="ruby")"Отправить скриншот алмазов" else if(phase=="rejected")"Отправить исправленный чек" else "Продолжить отправку чека"))}
        topups.orEmpty().forEach{p->ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){Text(scmTr("Докупка №")+"${p.optLong("topup_id")}");ScmReceiptStatus(p.str("status"));if(p.str("status") in listOf("awaiting_receipt","rejected"))ScmOutline({scope.launch{operation{installDraft(goldAction(token,"payment","topup_draft",base().put("topup_id",p.optLong("topup_id")).put("consent",true)))}}},Modifier.fillMaxWidth(),canAct){Text(if(p.str("status")=="rejected")scmTr("Отправить исправленный чек") else scmTr("Отправить чек"))}}}}
    } else ScmBanner("Сбор закрыт. Участие недоступно.")
    if(proofNotice.isNotBlank())ScmBanner(proofNotice)
    draft?.let{d->ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        val diamond=d.str("role")=="ruby"
        val label=if(diamond)"скриншот" else "чек"
        Text(scmTr("Подтверждение участия"),style=MaterialTheme.typography.titleMedium)
        val details=d.str("details")
        if(details.isBlank())Text(scmTr(if(diamond)"Денежный перевод не требуется. Отправьте скриншот алмазов." else "Отправьте документ об оплате."))
        else details.lineSequence().filter{it.isNotBlank()}.forEach{line->
            val number=Regex("""(?<!\d)\+?\d(?:[\s()\-]*\d){9,19}(?!\d)""").find(line)?.value?.filter{it.isDigit()||it=='+'}
            if(number!=null)Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Text(line,Modifier.weight(1f).clickable{copyPaymentNumber(number)}.padding(vertical=8.dp),color=GoldLight);ScmOutline({copyPaymentNumber(number)},Modifier.wrapContentWidth()){Text(scmTr("Копировать"))}}
            else Text(line)
        }
        Text(participationAmountLabel(d))
        if(remaining!=Long.MAX_VALUE)Text(scmTr("Осталось: ")+"${remaining/60}:${(remaining%60).toString().padStart(2,'0')}")
        if(preparing||sending||checkingProof){LinearProgressIndicator(Modifier.fillMaxWidth());Text(scmTr(if(sending)"Отправка на сервер…" else if(checkingProof)"Проверяем статус заявки…" else "Открываем файл…"))}
        preview?.let{GoldReceiptZoom(it.image,if(diamond)"Скриншот алмазов" else "Выбранный чек")}
        if(proofError.isNotBlank())ScmBanner(proofError,true)
        if(proofDiagnostic.isNotBlank()){Text(scmTr("Код ошибки"));ScmCopyText(proofDiagnostic,scmTr("Код ошибки"))}
        val ready=!busy&&!preparing&&!sending&&!checkingProof&&!uncertainProof&&remaining>0
        if(!sending&&!preparing)ScmOutline({scope.launch{checkProofStatus(d)}},Modifier.fillMaxWidth(),!checkingProof&&!busy){Text(scmTr("Проверить статус заявки"))}
        ScmButton({try{picker.launch(if(diamond)arrayOf("image/jpeg","image/png","image/webp") else arrayOf("image/jpeg","image/png","image/webp","application/pdf"))}catch(_:Exception){proofError="Не удалось открыть выбор файлов."}},Modifier.fillMaxWidth(),ready){Text(if(selected==null)"Выбрать $label" else "Заменить $label")}
        ScmOutline({
            try{
                val dir=File(ctx.cacheDir,"captures").apply{mkdirs()}
                val file=File.createTempFile("proof-",".jpg",dir)
                cameraPath=file.absolutePath
                val uri=FileProvider.getUriForFile(ctx,"${ctx.packageName}.files",file)
                cameraUri=uri.toString();camera.launch(uri)
            }catch(_:Exception){cameraPath?.let{File(it).delete()};cameraPath=null;cameraUri=null;proofError="Камера недоступна."}
        },Modifier.fillMaxWidth(),ready){Text(scmTr("Сфотографировать ")+"$label")}
        if(proof!=null)ScmButton({scope.launch{sendProof()}},Modifier.fillMaxWidth(),ready){Text(scmTr("Отправить на проверку"))}
        if(selected!=null)ScmOutline({clearProof();proofError=""},Modifier.fillMaxWidth(),!sending&&!preparing&&!checkingProof&&!uncertainProof){Text(scmTr("Удалить выбранный файл"))}
        if(remaining==0L)ScmBanner("Срок заявки истёк. Если уже оплатили, передайте этот же чек администратору через поддержку. Не оплачивайте повторно.",true)
        Text(if(diamond)scmTr("После отправки дождитесь решения модератора.") else scmTr("При неопределённом результате не оплачивайте повторно. Проверьте статус заявки."))
    }}}

    }
    if(tab==1){
        ScmSection("Участники",roster?.let{"Подтверждённых: ${it.size}"}?:if(rosterError.isBlank())"Загрузка списка" else "Список недоступен")
        Text("В списке только подтверждённые участники. Места по чекам на проверке учитываются отдельно.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        if(rosterError.isNotBlank())ScmBanner(if(roster!=null)"Не удалось обновить список. Показаны последние полученные данные." else rosterError,true)
        ScmOutline({scope.launch{operation{load()}}},Modifier.fillMaxWidth(),!busy){ScmGlyph(R.drawable.ic_scm_refresh);Spacer(Modifier.width(6.dp));Text(scmTr("Обновить список"))}
        listOf("donat","ruby","guest").filter{roundRoleEnabled(currentRound,when(it){"donat"->"dealer";"ruby"->"sponsor";else->"guest"})}.forEach{kind->
            val group=roster.orEmpty().filter{it.str("role")==kind}
            if(group.isNotEmpty()){
                ScmSection(when(kind){"donat"->"Дилеры";"ruby"->"Спонсоры";else->"Гости"},"Участников: ${group.size}")
                group.forEach{r->ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    ScmParticipant(r.str("nick"),r.str("tag"),r.str("role"),r.str("source"),staffRole=r.str("staff_role"))
                    ScmOutline({selectedParticipant=r},Modifier.fillMaxWidth()){Text(scmTr("Открыть профиль"))}
                }}}
            }
        }
        if(roster?.isEmpty()==true)Text(scmTr("Нет подтверждённых участников"))
    }
    if(tab==2){
        if(isStaffRole(role))ScmActionTile("Чеки текущего сбора","Просмотр и проверка документов · сбор №$slot",R.drawable.ic_scm_receipt){onStaffReceipts(slot)}
        GoldMyReceipts(token,slot,listOf(currentRound),onOpen={_,resume->tab=0;if(resume&&draft==null)scope.launch{operation{installDraft(goldAction(token,"payment","draft",base().put("consent",true)))}}})
    }
    }
    selectedParticipant?.let{r->GoldRosterProfile(r,isStaffRole(role),token){selectedParticipant=null}}
    ownProof?.let{proof->GoldOwnReceiptDialog(ctx,proof){ownProof=null}}
    confirm?.let{(a,p)->ScmDialog(onDismissRequest={confirm=null},title={Text(scmTr("Подтвердить участие"))},text={Text(if(a=="guest_e")"Будет списано ${p.optLong("cost")} Е. Участие не чаще одного раза в 14 суток." else "Будет использован выбранный пропуск.")},confirmButton={ScmButton({confirm=null;scope.launch{operation{goldAction(token,"collections",a,p);changed();load()}}},enabled=!busy){Text(scmTr("Подтвердить"))}},dismissButton={TextButton(onClick={confirm=null}){Text(scmTr("Отмена"))}})}
    paid?.let{(r,top)->ScmDialog(onDismissRequest={paid=null;quote=null},title={Text(if(top)"Докупка" else "Участие: ${roleLabel(r)}")},text={Column{OutlinedTextField(quantity,{quantity=it.filter(Char::isDigit).take(6)},label={Text(if(r=="donat")scmTr("Количество билетов") else scmTr("Количество алмазов"))},singleLine=true);if(!top)currentRound.optJSONObject("terms")?.let{terms->Text(scmTr("Минимум: ")+"${terms.optInt(if(r=="donat")"min_tickets" else "min_diamonds")}")};Text(if(r=="ruby")scmTr("Количество алмазов и доступность мест проверяются на сервере.") else scmTr("Цена и доступность проверяются на сервере."))}},confirmButton={ScmButton(enabled=!busy&&quantity.toIntOrNull()?.let{it>0}==true,onClick={scope.launch{operation{val p=base();if(top&&slot==2){p.put("quantity",quantity.toInt());quote=goldAction(token,"payment","topup_quote",p).put("client_topup",true)}else{p.put("role",r).put("amount",quantity.toInt()).put("topup",top);quote=goldAction(token,"payment","quote",p)};paid=null}}}){Text(if(r=="ruby")"Продолжить" else "Рассчитать")}})}
    quote?.let{q->ScmDialog(onDismissRequest={if(!busy)quote=null},title={Text(scmTr("Условия участия"))},text={Column{Text(q.str("terms"));Text(participationAmountLabel(q));Text(if(q.optBoolean("test_mode"))"Сейчас ничего оплачивать не нужно." else if(q.str("role")=="ruby")scmTr("На отправку скриншота — 5 минут.") else scmTr("На отправку чека — 5 минут."))}},confirmButton={ScmButton(enabled=!busy,onClick={scope.launch{operation{val p=JSONObject(q.toString()).put("consent",true);val top=q.optBoolean("client_topup");if(top)p.put("request_key",UUID.randomUUID().toString().replace("-",""));val result=goldAction(token,"payment",if(top)"topup_begin" else "begin",p);quote=null;if(result.optBoolean("test_mode")){changed();load()}else installDraft(result)}}}){Text(scmTr(if(busy)"Оформляем заявку…" else "Согласен · продолжить"))}},dismissButton={TextButton(enabled=!busy,onClick={quote=null}){Text(scmTr("Отмена"))}})}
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
    if(roundRoleEnabled(row,"dealer"))GoldDetailLine(R.drawable.ic_scm_ticket,"Минимум для дилера",terms?.optInt("min_tickets",0)?.takeIf{it>0}?.let{"$it бил."}?:"Уточняется")
    if(roundRoleEnabled(row,"dealer"))GoldDetailLine(R.drawable.ic_scm_coins,"Цена одного билета",terms?.optLong("ticket_price",0)?.takeIf{it>0}?.let{"$it ₽"}?:"Не указана")
    if(roundRoleEnabled(row,"sponsor"))GoldDetailLine(R.drawable.ic_scm_diamond,"Минимум для спонсора",terms?.optInt("min_diamonds",0)?.takeIf{it>0}?.let{"$it алмазов"}?:"Уточняется")
    if(roundRoleEnabled(row,"guest"))GoldDetailLine(R.drawable.ic_scm_coins,"Стоимость гостевого участия",when(mode){"none"->"Гости отключены";"random"->"Рандомайзер";"e","legacy"->row.optLong("guest_cost_e",0).takeIf{it>0}?.let{"$it Е"}?:"Не указана";else->"Уточняется"})
}

@Composable internal fun GoldRosterProfile(r:JSONObject,staff:Boolean,token:String,onClose:()->Unit){
    ScmDialog(onDismissRequest=onClose,title={Text(scmTr("Профиль участника"))},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
        ScmParticipant(r.str("nick"),r.str("tag"),r.str("role"),r.str("source"),staffRole=r.str("staff_role"))
        if(staff){
            if(r.str("name").isNotBlank()){Text(scmTr("Имя"));ScmCopyText(r.str("name"),"Имя")}
            if(r.optLong("telegram_uid")>0){Text("Telegram ID");ScmCopyText(r.optLong("telegram_uid").toString(),"Telegram ID");ScmTelegramContact(r.str("username"),r.optLong("telegram_uid"))}
            if(r.optLong("user_id")!=0L)GoldStaffContact(token,r.optLong("user_id"))
            if(r.str("status").isNotBlank())Text(r.str("status"))
            if(r.optInt("amount")>0&&r.str("role")!="guest")Text((if(r.str("role")=="donat")"Билетов: " else "Алмазов: ")+r.optInt("amount"))
        }
    }},confirmButton={TextButton(onClick=onClose){Text(scmTr("Закрыть"))}})
}
