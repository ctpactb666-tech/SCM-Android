package com.scm.party

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject

internal fun announcementTitle(giveaway:JSONObject):String = giveaway.str("title").ifBlank{
    giveaway.str("description").lineSequence().map{it.trim()}.firstOrNull{it.isNotBlank()}?:"Мероприятие"
}

private fun eventTelegram(ctx:android.content.Context,username:String,arg:String){
    if(!username.matches(Regex("[A-Za-z0-9_]{5,32}")))return
    try{ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://t.me/$username?start=$arg")))}
    catch(_:Exception){Toast.makeText(ctx,"Не удалось открыть Telegram",Toast.LENGTH_SHORT).show()}
}

@Composable internal fun GoldEvents(token:String,home:JSONObject, refresh:()->Unit){
    val ctx=LocalContext.current
    val events=home.optJSONObject("events")
    val giveaway=events?.optJSONObject("giveaway")
    LaunchedEffect(token,events!=null,giveaway?.optLong("id")){if(events!=null&&giveaway==null)kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){GoldArtworkCache(ctx).clear(0)}}
    ScmSection("Мероприятия","Специальные события SCM Party")
    ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            ScmGoldMedallion(R.drawable.ic_scm_gold_calendar,diameter=46)
            Column(Modifier.weight(1f)){
                Text(giveaway?.let(::announcementTitle)?:"Мероприятия",style=MaterialTheme.typography.titleLarge,color=GoldLight,fontWeight=FontWeight.Bold)
                Text(if(giveaway!=null)"Опубликованный анонс" else if(events==null)"Данные сервера недоступны" else "Нет активных мероприятий",style=MaterialTheme.typography.bodySmall)
            }
            if(giveaway!=null)ScmPill("Активен",true)
        }
        if(giveaway!=null){
            if(giveaway.optLong("id")>0)Box(Modifier.fillMaxWidth().height(180.dp)){
                GoldArtworkLayer(token,0,Modifier.matchParentSize(),eventId=giveaway.optLong("id"))
            }
            val description=giveaway.str("description").trim()
            val title=announcementTitle(giveaway)
            val body=if(description.lineSequence().firstOrNull()?.trim()==title)description.lineSequence().drop(1).joinToString("\n").trim() else description
            if(body.isNotBlank())Text(body)
            val day=giveaway.optInt("day");val month=giveaway.optInt("month");val year=giveaway.optInt("year")
            if(day>0&&month>0&&year>0)Text("Дата: %02d.%02d.%04d %s".format(day,month,year,giveaway.str("time")).trim(),color=GoldLight)
            Text("Минимум для покупки: ${giveaway.optInt("min_tickets")} вечеринок")
            Text("Участие в розыгрыше от ${giveaway.optInt("raffle_threshold")} вечеринок")
            val total=giveaway.optInt("total_tickets")
            val paid=giveaway.optInt("confirmed_tickets")
            if(total>0)ScmCapacity("Подтверждено билетов",paid,total)
            else Text("Подтверждено билетов: $paid")
            Text("Участников: ${giveaway.optInt("participants")} · Достигли порога: ${giveaway.optInt("eligible")}",style=MaterialTheme.typography.bodySmall)
            val username=giveaway.str("bot_username")
            if(username.matches(Regex("[A-Za-z0-9_]{5,32}"))&&giveaway.optLong("id")>0)ScmButton({
                eventTelegram(ctx,username,"giveaway"+giveaway.optLong("id"))
            },Modifier.fillMaxWidth()){Text(scmTr("Участвовать через SCM Bot"))}
        }else if(events==null)Text(scmTr("Требуется совместимое обновление сервера SCM Bot."),style=MaterialTheme.typography.bodySmall)
        else Text("Анонс появится здесь после публикации мероприятия.",style=MaterialTheme.typography.bodySmall)
    }}
    ScmOutline(refresh,Modifier.fillMaxWidth()){Text(scmTr("Обновить мероприятия"))}
}

@Composable internal fun GoldEventAdmin(token:String,openArtwork:()->Unit={}){
    var events by remember(token){mutableStateOf<JSONObject?>(null)}
    var error by remember(token){mutableStateOf("")}
    var reload by remember{mutableIntStateOf(0)}
    LaunchedEffect(token,reload){
        try{events=gold("/home",token).optJSONObject("events");error=""}
        catch(e:CancellationException){throw e}
        catch(e:Exception){error=goldError(e)}
    }
    ScmSection("Управление мероприятиями","Единый мастер розыгрыша и Мегапати")
    val current=events?.optJSONObject("giveaway")
    current?.let{ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){
        Text(announcementTitle(it),color=GoldLight,style=MaterialTheme.typography.titleLarge)
        if(it.optLong("id")>0)Box(Modifier.fillMaxWidth().height(180.dp)){
            GoldArtworkLayer(token,0,Modifier.matchParentSize(),eventId=it.optLong("id"))
        }
        Text(scmTr("Активное мероприятие"))
    }}}
    var creating by rememberSaveable(token){mutableStateOf(false)}
    if(current==null){
        if(!creating)ScmButton({creating=true},Modifier.fillMaxWidth()){Text("Создать мероприятие")}
        else GoldEventWizard(token,onCancel={creating=false},onPublished={creating=false;reload++})
    }else Text("Чтобы создать новое мероприятие, сначала завершите текущее.",style=MaterialTheme.typography.bodySmall)
    if(current!=null)ScmOutline(openArtwork,Modifier.fillMaxWidth()){Text(scmTr("Оформление мероприятия · фото или видео"))}
    if(current!=null)GoldEventDirectory(token,current.optLong("id")){reload++}
    if(current!=null)Text("Фото и видео можно настроить отдельно в Android.",style=MaterialTheme.typography.bodySmall)
    ScmOutline({reload++},Modifier.fillMaxWidth()){Text(scmTr("Обновить"))}
    if(error.isNotBlank())ScmBanner(error,true)
}

private fun eventCreationError(e:Exception):String=when((e as? ApiError)?.detail){
    "event_already_active"->"Уже есть активное мероприятие. Сначала завершите его."
    "event_topic_missing"->"Сначала привяжите тему мероприятий в настройках суперадминистратора."
    "event_publication_pending"->"Предыдущая публикация не подтверждена. Проверьте её состояние перед повтором."
    "event_publish_failed"->"Сервер не подтвердил публикацию. Проверьте состояние мероприятия и тему Telegram."
    "invalid_event_date"->"Проверьте дату и время."
    "invalid_event_tickets"->"Проверьте количество билетов и порог розыгрыша."
    "invalid_event_fields"->"Проверьте заполнение полей."
    "stale_selection"->"Настройки изменились. Повторите предпросмотр."
    else->if((e as? ApiError)?.status==404)"Для создания мероприятий требуется обновление сервера SCM." else goldError(e)
}

@Composable internal fun GoldEventWizard(token:String,onCancel:()->Unit,onPublished:()->Unit){
    val scope=rememberCoroutineScope()
    var step by rememberSaveable(token){mutableIntStateOf(0)}
    var title by rememberSaveable(token){mutableStateOf("")}
    var description by rememberSaveable(token){mutableStateOf("")}
    var date by rememberSaveable(token){mutableStateOf(java.time.LocalDate.now(java.time.ZoneId.of("Europe/Moscow")).toString())}
    var time by rememberSaveable(token){mutableStateOf("19:00")}
    var method by rememberSaveable(token){mutableStateOf("sbp")}
    var phone by rememberSaveable(token){mutableStateOf("")}
    var bank by rememberSaveable(token){mutableStateOf("")}
    var comment by rememberSaveable(token){mutableStateOf("")}
    var total by rememberSaveable(token){mutableStateOf("")}
    var minimum by rememberSaveable(token){mutableStateOf("1")}
    var threshold by rememberSaveable(token){mutableStateOf("1")}
    var busy by remember(token){mutableStateOf(false)}
    var error by remember(token){mutableStateOf("")}
    var preview by remember(token){mutableStateOf<JSONObject?>(null)}
    fun draft()=json("title" to title.trim(),"description" to description.trim(),"date" to date.trim(),"time" to time.trim(),
        "payment_method" to method,"payment_phone" to phone.trim(),"payment_bank" to bank.trim(),"payment_comment" to comment.trim(),
        "total_tickets" to (total.toIntOrNull()?:0),"min_tickets" to (minimum.toIntOrNull()?:0),"raffle_threshold" to (threshold.toIntOrNull()?:0))
    val validDate=runCatching{java.time.LocalDate.parse(date).year in 2020..2100}.getOrDefault(false)
    val timeValid=time.matches(Regex("(?:[01][0-9]|2[0-3]):[0-5][0-9]"))
    val count=total.toIntOrNull()?:0
    val valid=when(step){
        0->title.isNotBlank()&&validDate&&timeValid
        1->phone.isNotBlank()&&bank.isNotBlank()
        else->count in 1..1000000&&(minimum.toIntOrNull()?:0) in 1..count&&(threshold.toIntOrNull()?:0) in 1..count
    }
    ScmSection("Создать мероприятие","Шаг ${step+1} из 3")
    LinearProgressIndicator(progress={(step+1)/3f},modifier=Modifier.fillMaxWidth())
    when(step){
        0->{
            OutlinedTextField(title,{title=it.take(100).replace("\n"," ")},Modifier.fillMaxWidth(),label={Text("Название мероприятия")},singleLine=true,enabled=!busy)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                TextButton(onClick={title="Мегапати"},enabled=!busy){Text("Мегапати")}
                TextButton(onClick={title="Розыгрыш"},enabled=!busy){Text("Розыгрыш")}
            }
            OutlinedTextField(description,{description=it.take(350)},Modifier.fillMaxWidth(),label={Text("Описание")},minLines=3,enabled=!busy)
            OutlinedTextField(date,{date=it.take(10)},Modifier.fillMaxWidth(),label={Text("Дата · ГГГГ-ММ-ДД")},singleLine=true,enabled=!busy)
            OutlinedTextField(time,{time=it.take(5)},Modifier.fillMaxWidth(),label={Text("Время · ЧЧ:ММ (МСК)")},singleLine=true,enabled=!busy)
        }
        1->{
            Text("Способ оплаты")
            listOf("sbp" to "СБП","self_employed" to "Самозанятый","ip" to "ИП").forEach{(key,label)->
                Row(verticalAlignment=Alignment.CenterVertically){RadioButton(method==key,{method=key},enabled=!busy);Text(label)}
            }
            OutlinedTextField(phone,{phone=it.take(100)},Modifier.fillMaxWidth(),label={Text("Реквизиты / телефон")},singleLine=true,enabled=!busy)
            OutlinedTextField(bank,{bank=it.take(100)},Modifier.fillMaxWidth(),label={Text("Банк")},singleLine=true,enabled=!busy)
            OutlinedTextField(comment,{comment=it.take(300)},Modifier.fillMaxWidth(),label={Text("Комментарий к оплате (необязательно)")},enabled=!busy)
        }
        else->{
            @Composable fun Quantity(value:String,change:(String)->Unit,label:String){
                OutlinedTextField(value,{change(it.filter{c->c in '0'..'9'}.take(7))},Modifier.fillMaxWidth(),label={Text(label)},singleLine=true,
                    enabled=!busy,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
            }
            Quantity(total,{total=it},"Всего вечеринок")
            Quantity(minimum,{minimum=it},"Минимум для покупки")
            Quantity(threshold,{threshold=it},"Порог участия в розыгрыше")
        }
    }
    if(error.isNotBlank())ScmBanner(error,true)
    ScmButton({
        error=""
        if(step<2)step++ else {busy=true;scope.launch{
            try{
                val body=draft()
                val response=goldAction(token,"collections","event_preview",body)
                preview=body.put("revision",response.getString("revision")).put("confirm",true)
            }catch(e:CancellationException){throw e}
            catch(e:Exception){error=eventCreationError(e)}
            finally{busy=false}
        }}
    },Modifier.fillMaxWidth(),!busy&&valid){Text(if(step<2)"Далее" else "Предпросмотр")}
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    ScmOutline({if(step>0)step-- else onCancel()},Modifier.fillMaxWidth(),!busy){Text(if(step>0)"Назад" else "Отмена")}
    preview?.let{data->
        ScmDialog(onDismissRequest={if(!busy)preview=null},title={Text("Проверить и опубликовать")},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){
            Text(data.str("title"),style=MaterialTheme.typography.titleLarge)
            Text(data.str("description"))
            Text(data.str("date")+" · "+data.str("time")+" МСК")
            Text("Оплата: "+when(data.str("payment_method")){"sbp"->"СБП";"self_employed"->"Самозанятый";else->"ИП"})
            Text(data.str("payment_phone")+" · "+data.str("payment_bank"))
            if(data.str("payment_comment").isNotBlank())Text(data.str("payment_comment"))
            Text("Всего: "+data.optInt("total_tickets")+" · Минимум: "+data.optInt("min_tickets")+" · Розыгрыш от: "+data.optInt("raffle_threshold"))
            Text("Анонс и список участников будут опубликованы в настроенной теме Telegram. Вы останетесь в Android.")
        }},confirmButton={TextButton(enabled=!busy,onClick={
            busy=true;scope.launch{
                try{
                    val result=goldAction(token,"collections","event_create",data)
                    check(result.optBoolean("ok")&&result.optLong("event_id")>0)
                    preview=null;onPublished()
                }catch(e:CancellationException){throw e}
                catch(e:Exception){preview=null;error=eventCreationError(e)}
                finally{busy=false}
            }
        }){Text("Опубликовать")}},dismissButton={TextButton(enabled=!busy,onClick={preview=null}){Text("Редактировать")}})
    }
}

@Composable private fun GoldEventDirectory(token:String,eventId:Long,onFinished:()->Unit){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var mode by remember(token,eventId){mutableIntStateOf(0)}
    var page by remember(token,eventId){mutableIntStateOf(0)}
    var data by remember(token,eventId){mutableStateOf<JSONObject?>(null)}
    var error by remember(token,eventId){mutableStateOf("")}
    var loading by remember(token,eventId){mutableStateOf(false)}
    var reload by remember(token,eventId){mutableIntStateOf(0)}
    var preview by remember(token,eventId){mutableStateOf<ReceiptBytes?>(null)}
    var mediaLoading by remember(token,eventId){mutableStateOf(false)}
    var review by remember(token,eventId){mutableStateOf<Pair<JSONObject,Boolean>?>(null)}
    var reviewing by remember(token,eventId){mutableStateOf(false)}
    var finishPending by remember(token,eventId){mutableStateOf<Int?>(null)}
    LaunchedEffect(token,eventId,mode,page,reload){
        data=null;loading=true
        try{data=goldAction(token,"collections",if(mode==0)"event_roster" else "event_applications",json("page" to page))}
        catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}finally{loading=false}
    }
    ScmSection("Участники мероприятия")
    ScmTabStrip(listOf("Список", "Заявки"),mode){mode=it;page=0;error=""}
    ScmOutline({error="";reload++},Modifier.fillMaxWidth(),!loading){Text("Обновить список")}
    if(loading)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(error.isNotBlank())ScmBanner(error,true)
    data?.let{result->
        if(!result.optBoolean("active")||result.optLong("event_id")!=eventId){
            ScmBanner("Мероприятие изменилось. Обновите экран мероприятий.")
        }else{
            Text(if(mode==0)"Подтверждённых участников: ${result.optInt("total")}" else "Заявок: ${result.optInt("total")}")
            if(result.rows("rows").isEmpty())Text("Записей пока нет")
            result.rows("rows").forEach{row->
                ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    Text(row.str("name")+if(row.str("tag").isNotBlank())" · ${row.str("tag")}" else "",color=GoldLight,fontWeight=FontWeight.Bold)
                    Text("Вечеринок: ${row.optInt("tickets")}"+if(mode==0&&row.optBoolean("eligible"))" · участвует в розыгрыше ⭐" else "")
                    if(mode==1){val status=when(row.str("status")){"pending"->"Ожидает проверки";"paid"->"Подтверждена";"rejected"->"Отклонена";else->"Неизвестный статус"};Text(status+if(row.optBoolean("has_receipt"))" · чек приложен" else " · без чека")}
                    if(mode==1&&row.optBoolean("has_receipt"))ScmOutline({scope.launch{
                        mediaLoading=true;error=""
                        try{val res=goldHttp("/receipts/event_media",token,json("event_id" to eventId,"id" to row.optLong("id"),"view_token" to row.str("view_token")),max=20*1024*1024);preview=ReceiptBytes(res.bytes,res.mime)}
                        catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}finally{mediaLoading=false}
                    }},Modifier.fillMaxWidth(),!mediaLoading){Text("Открыть чек")}
                    if(mode==1&&row.str("status")=="pending"&&row.optBoolean("has_receipt")){
                        ScmButton({review=row to true},Modifier.fillMaxWidth(),!reviewing){Text("Принять чек")}
                        ScmOutline({review=row to false},Modifier.fillMaxWidth(),!reviewing){Text("Отклонить чек")}
                    }
                }}
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                TextButton(onClick={page--},enabled=page>0&&!loading){Text("Назад")}
                Text("Страница ${page+1}",Modifier.padding(top=12.dp))
                TextButton(onClick={page++},enabled=result.optBoolean("has_more")&&!loading){Text("Далее")}
            }
            ScmOutline({finishPending=result.optInt("pending_count")},Modifier.fillMaxWidth(),!reviewing){Text("Завершить мероприятие")}
        }
    }
    preview?.let{proof->ScmDialog(onDismissRequest={preview=null},wide=true,title={Text("Чек мероприятия")},text={GoldArchivedProof(context,proof)},confirmButton={TextButton(onClick={preview=null}){Text("Закрыть")}})}
    review?.let{(row,approve)->ScmDialog(onDismissRequest={if(!reviewing)review=null},title={Text(if(approve)"Принять чек?" else "Отклонить чек?")},text={Text("${row.str("name")} · вечеринок: ${row.optInt("tickets")}")},confirmButton={ScmButton({scope.launch{
        reviewing=true;error=""
        try{goldAction(token,"collections","event_review",json("event_id" to eventId,"id" to row.optLong("id"),"view_token" to row.str("view_token"),"approve" to approve,"confirm" to true));review=null;reload++}
        catch(e:CancellationException){throw e}catch(e:Exception){review=null;reload++;error=goldError(e)}finally{reviewing=false}
    }},enabled=!reviewing){Text("Подтвердить")}},dismissButton={TextButton(onClick={review=null},enabled=!reviewing){Text("Отмена")}})}
    finishPending?.let{pending->ScmDialog(onDismissRequest={if(!reviewing)finishPending=null},title={Text("Завершить мероприятие?")},text={Text("Покупка станет недоступна, список участников сохранится."+if(pending>0)" Не обработано чеков: $pending. После завершения принять их будет нельзя." else "")},confirmButton={ScmButton({scope.launch{
        reviewing=true;error=""
        try{goldAction(token,"collections","event_finish",json("event_id" to eventId,"pending_count" to pending,"confirm" to true));finishPending=null;onFinished()}
        catch(e:CancellationException){throw e}catch(e:Exception){finishPending=null;reload++;error=goldError(e)}finally{reviewing=false}
    }},enabled=!reviewing){Text("Завершить")}},dismissButton={TextButton(onClick={finishPending=null},enabled=!reviewing){Text("Отмена")}})}
}
