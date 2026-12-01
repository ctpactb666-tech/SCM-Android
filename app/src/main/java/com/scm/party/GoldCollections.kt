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

@Composable internal fun GoldCollection(token:String,row:JSONObject,role:String?,changed:()->Unit){
    val slot=row.optInt("slot");val ctx=LocalContext.current;val scope=rememberCoroutineScope();var offer by remember(slot){mutableStateOf<JSONObject?>(null)};var error by remember{mutableStateOf("")};var busy by remember{mutableStateOf(false)};var confirm by remember{mutableStateOf<Pair<String,JSONObject>?>(null)};var paid by remember{mutableStateOf<Pair<String,Boolean>?>(null)};var draft by rememberSaveable(stateSaver=Saver<JSONObject?,String>(save={it?.toString().orEmpty()},restore={it.takeIf(String::isNotEmpty)?.let(::JSONObject)})){mutableStateOf<JSONObject?>(null)};var quote by remember{mutableStateOf<JSONObject?>(null)};var quantity by rememberSaveable{mutableStateOf("")};var remaining by remember{mutableLongStateOf(0)};var roster by remember{mutableStateOf<List<JSONObject>?>(null)};var topups by remember{mutableStateOf<List<JSONObject>?>(null)};var tab by rememberSaveable(slot){mutableIntStateOf(0)}
    suspend fun load(){offer=goldAction(token,"collections","guest_offer",json("slot" to slot));roster=goldAction(token,"collections","public_roster",json("slot" to slot)).rows("participants")}
    suspend fun operation(f:suspend ()->Unit){if(busy)return;busy=true;try{f();error=""}catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}finally{busy=false}}
    fun base():JSONObject {val o=requireNotNull(offer);return json("slot" to slot,"round" to o.str("round"),"profile" to o.optLong("profile_id"))}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null)scope.launch{operation{val d=requireNotNull(draft);val path="/payment/upload?slot=$slot&profile=${d.optLong("profile")}&round=${enc(d.str("round"))}&draft=${enc(d.str("draft"))}"+(if(d.optLong("topup_id")>0)"&topup_id=${d.optLong("topup_id")}" else "");goldHttp(path,token,raw=goldFile(ctx,uri,20*1024*1024));draft=null;changed();load()}}}
    var cameraUri by rememberSaveable { mutableStateOf<Uri?>(null) }; var cameraFile by rememberSaveable(stateSaver=Saver<File?,String>(save={it?.absolutePath.orEmpty()},restore={it.takeIf(String::isNotEmpty)?.let(::File)})) { mutableStateOf<File?>(null) }
    val camera=rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()){ok->val file=cameraFile;val uri=cameraUri;cameraFile=null;cameraUri=null;if(ok&&file!=null&&uri!=null)scope.launch{try{operation{val d=requireNotNull(draft);val path="/payment/upload?slot=$slot&profile=${d.optLong("profile")}&round=${enc(d.str("round"))}&draft=${enc(d.str("draft"))}"+(if(d.optLong("topup_id")>0)"&topup_id=${d.optLong("topup_id")}" else "");goldHttp(path,token,raw=goldFile(ctx,uri,20*1024*1024));draft=null;changed();load()}}finally{file.delete()}}else file?.delete()}
    LaunchedEffect(token,slot){operation{load()}}
    LaunchedEffect(draft){while(draft!=null){remaining=(draft!!.optDouble("deadline",Double.NaN).let{if(it.isNaN())Long.MAX_VALUE else (it.toLong()-System.currentTimeMillis()/1000).coerceAtLeast(0)});delay(1000)}}
    ScmSection("Сбор №$slot (${if(slot==1)"Дневной" else "Вечерний"})");if(tab==0)ScmRoundArtwork(slot);if(error.isNotBlank())ScmBanner(error,true)
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth(),color=GoldMid)
    ScmTabStrip(listOf("Информация",roster?.let{"Участники (${it.size})"}?:"Участники","Чеки"),tab,!busy){tab=it}
    Column(Modifier.fillMaxWidth().then(scmReveal(tab,6f)),verticalArrangement=Arrangement.spacedBy(9.dp)){
    if(tab==0){
    val o=offer
    ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
        GoldRoundSummary(row)
        HorizontalDivider(color=GoldMid.copy(alpha=.35f))
        GoldDetailLine(R.drawable.ic_scm_coins,"Стоимость гостевого участия",o?.takeIf{it.has("cost")&&!it.isNull("cost")}?.let{"${it.optLong("cost")} Е"}?:"Не указана")
        GoldDetailLine(R.drawable.ic_scm_info,"Правила","За ебалы или пропуск — не чаще одного раза в 14 суток")
    }}
    ScmSection("Участие")
    if(o!=null&&row.optBoolean("open")){
        val available=o.optInt("available")>0&&o.str("wait_message").isBlank()&&o.str("round").isNotBlank()
        if(o.str("wait_message").isNotBlank())ScmBanner(o.str("wait_message"))
        ScmButton(enabled=!busy&&available&&o.optLong("balance")>=o.optLong("cost"),onClick={confirm="guest_e" to json("slot" to slot,"round" to o.str("round"),"profile_id" to o.optLong("profile_id"),"cost" to o.optLong("cost"),"confirm" to true)},modifier=Modifier.fillMaxWidth()){Text("Принять участие (${o.optLong("cost")} Е)")}
        o.rows("passes").forEach{p->ScmOutline(enabled=!busy&&available,onClick={confirm="guest_pass" to json("slot" to slot,"round" to o.str("round"),"profile_id" to o.optLong("profile_id"),"pass_id" to p.optLong("id"),"confirm" to true)},modifier=Modifier.fillMaxWidth()){Text("Использовать пропуск: ${p.str("title")}")}}
        ScmSection("Дилеры и спонсоры","Билеты, алмазы и докупки")
        listOf("donat" to "Дилер · билеты","ruby" to "Спонсор · алмазы").forEach{(r,label)->ScmActionTile(label,"Стоимость и условия с сервера",if(r=="donat")R.drawable.ic_scm_receipt else R.drawable.ic_scm_diamond,!busy){paid=r to false;quantity=""};ScmOutline({paid=r to true;quantity=""},Modifier.fillMaxWidth(),!busy){Text(if(r=="donat")"Докупить билеты" else "Добавить алмазы")}}
        ScmOutline({scope.launch{operation{draft=goldAction(token,"payment","draft",base().put("consent",true))}}},Modifier.fillMaxWidth(),!busy){Text("Продолжить / повторить отправку чека")}
        if(slot==2)ScmOutline({scope.launch{operation{topups=goldAction(token,"payment","topup_mine",base()).rows("rows")}}},Modifier.fillMaxWidth(),!busy){Text("Мои докупки")}
    }
    topups?.forEach{p->ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp)){Text("Докупка №${p.optLong("topup_id")} · ${p.str("status")}");ScmOutline({scope.launch{operation{draft=goldAction(token,"payment","topup_draft",base().put("topup_id",p.optLong("topup_id")).put("consent",true))}}},enabled=!busy){Text("Продолжить")}}}}
    draft?.let{d->ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){Text("Подтверждение участия",style=MaterialTheme.typography.titleMedium);Text(d.str("details").ifBlank{"Денежный перевод не требуется. Отправьте скриншот алмазов."});Text("Сумма: ${d.optLong("price")} ₽");if(remaining!=Long.MAX_VALUE)Text("Осталось: ${remaining/60}:${(remaining%60).toString().padStart(2,'0')}");ScmButton({picker.launch(arrayOf("image/jpeg","image/png","image/webp","application/pdf"))},Modifier.fillMaxWidth(),!busy&&remaining>0){Text("Выбрать чек")};ScmOutline({val dir=File(ctx.cacheDir,"captures").apply{mkdirs()};val f=File.createTempFile("proof-",".jpg",dir);val u=FileProvider.getUriForFile(ctx,"${ctx.packageName}.files",f);cameraFile=f;cameraUri=u;try{camera.launch(u)}catch(_:Exception){f.delete();cameraFile=null;cameraUri=null;error="Камера недоступна"}},Modifier.fillMaxWidth(),!busy&&remaining>0){Text("Сфотографировать чек")};Text("При неопределённом результате не оплачивайте повторно. Проверьте статус чека.")}}}
    }
    if(tab==1){ScmSection("Участники",roster?.let{"Подтверждённых: ${it.size}"}?:"Загрузка списка");ScmOutline({scope.launch{operation{load()}}},Modifier.fillMaxWidth(),!busy){ScmGlyph(R.drawable.ic_scm_refresh);Spacer(Modifier.width(6.dp));Text("Обновить список")};roster?.forEach{r->ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp)){ScmParticipant(r.str("nick"),r.str("tag"),r.str("role"),r.str("source"))}}};if(roster?.isEmpty()==true)Text("Нет подтверждённых участников")}
    if(tab==2)GoldMyReceipts(token,slot)
    }
    confirm?.let{(a,p)->ScmDialog(onDismissRequest={confirm=null},title={Text("Подтвердить участие")},text={Text(if(a=="guest_e")"Будет списано ${p.optLong("cost")} Е. Участие не чаще одного раза в 14 суток." else "Будет использован выбранный пропуск.")},confirmButton={ScmButton({confirm=null;scope.launch{operation{goldAction(token,"collections",a,p);changed();load()}}},enabled=!busy){Text("Подтвердить")}},dismissButton={TextButton(onClick={confirm=null}){Text("Отмена")}})}
    paid?.let{(r,top)->ScmDialog(onDismissRequest={paid=null;quote=null},title={Text(if(top)"Докупка" else "Участие: ${roleLabel(r)}")},text={Column{OutlinedTextField(quantity,{quantity=it.filter(Char::isDigit).take(6)},label={Text("Количество")},singleLine=true);Text("Цена и доступность проверяются на сервере.")}},confirmButton={ScmButton(enabled=!busy&&quantity.toIntOrNull()?.let{it>0}==true,onClick={scope.launch{operation{val p=base();if(top&&slot==2){p.put("quantity",quantity.toInt());quote=goldAction(token,"payment","topup_quote",p).put("client_topup",true)}else{p.put("role",r).put("amount",quantity.toInt()).put("topup",top);quote=goldAction(token,"payment","quote",p)};paid=null}}}){Text("Рассчитать")}})}
    quote?.let{q->ScmDialog(onDismissRequest={quote=null},title={Text("Условия участия")},text={Column{Text(q.str("terms"));Text("Сумма: ${q.optLong("price")} ₽");Text("На отправку чека — 5 минут.")}},confirmButton={ScmButton(enabled=!busy,onClick={scope.launch{operation{val p=JSONObject(q.toString()).put("consent",true);val top=q.optBoolean("client_topup");if(top)p.put("request_key",UUID.randomUUID().toString().replace("-",""));draft=goldAction(token,"payment",if(top)"topup_begin" else "begin",p);quote=null}}}){Text("Согласен · продолжить")}},dismissButton={TextButton(onClick={quote=null}){Text("Отмена")}})}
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
