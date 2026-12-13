package com.scm.party

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Guest usage follows the bot's shared server report and its existing access checks. */
@Composable internal fun GoldGuestStats(token:String){
    var days by remember { mutableIntStateOf(14) }
    var slot by remember { mutableIntStateOf(0) }
    var periodOffset by remember { mutableIntStateOf(0) }
    var method by remember { mutableIntStateOf(0) }
    var page by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var searched by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    var data by remember { mutableStateOf<JSONObject?>(null) }
    var history by remember { mutableStateOf<JSONObject?>(null) }
    var selected by remember { mutableStateOf<JSONObject?>(null) }
    var historyPage by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    fun request()=json("days" to days,"offset" to periodOffset,"slot" to slot,"method" to method,"page" to page,"query" to searched)
    LaunchedEffect(token,days,periodOffset,slot,method,page,searched,refresh){
        data=null;error="";busy=true
        try{data=goldAction(token,"reports","guest_usage",request())}
        catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}finally{busy=false}
    }
    fun loadHistory(row:JSONObject,targetPage:Int){
        scope.launch{
            busy=true
            try{
                val result=goldAction(token,"reports","guest_history",request().put("uid",row.optLong("uid")).put("page",targetPage))
                if(selected?.optLong("uid")==row.optLong("uid")){history=result;historyPage=targetPage}
            }catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e);selected=null}finally{busy=false}
        }
    }
    fun localDateTime(value:String):String=try{
        val timezone=data?.str("timezone").orEmpty().ifBlank{"Europe/Moscow"}
        java.time.Instant.parse(value).atZone(java.time.ZoneId.of(timezone)).format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
    }catch(_:Exception){value}
    ScmSection("Статистика гостей","Участие за выбранный период")
    ScmOutline({refresh++},Modifier.fillMaxWidth(),!busy){Text("Обновить")}
    ScmTabStrip(listOf("7 дней","14 дней","30 дней"),listOf(7,14,30).indexOf(days),!busy){days=listOf(7,14,30)[it];periodOffset=0;page=0}
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
        TextButton(onClick={periodOffset++;page=0},enabled=periodOffset<12&&!busy){Text("Предыдущий период")}
        TextButton(onClick={periodOffset--;page=0},enabled=periodOffset>0&&!busy){Text("Следующий период")}
    }
    ScmTabStrip(listOf("Оба сбора","Сбор №1","Сбор №2"),slot,!busy){slot=it;page=0}
    ScmTabStrip(listOf("Все","За Е","Пропуск"),method,!busy){method=it;page=0}
    OutlinedTextField(query,{query=it.take(80)},Modifier.fillMaxWidth(),label={Text("Ник, тег или ID")},singleLine=true)
    ScmButton({page=0;searched=query.trim();refresh++},Modifier.fillMaxWidth(),!busy){Text("Найти")}
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(error.isNotBlank())ScmBanner(error,true)
    data?.let{d->
        val totals=d.optJSONObject("totals")
        Text("Период: ${localDateTime(d.str("start"))} — ${localDateTime(d.str("end"))} · ${d.str("timezone").ifBlank{"Europe/Moscow"}}",style=MaterialTheme.typography.bodySmall)
        Text("Участников: ${d.optInt("total")} · За Е: ${totals?.optInt("e")?:0} · Пропуски: ${totals?.optInt("pass")?:0} · Возвраты: ${totals?.optInt("returned")?:0}")
        if(d.rows("rows").isEmpty())Text("Нет записей за выбранный период")
        d.rows("rows").forEach{row->
            ScmActionTile(row.str("name"),"${row.str("tag")} · За Е: ${row.optInt("e")} · Пропуск: ${row.optInt("pass")} · Возврат: ${row.optInt("returned")}",R.drawable.ic_scm_guests,!busy){
                selected=row;history=null;historyPage=0;error="";loadHistory(row,0)
            }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
            TextButton(onClick={page--},enabled=page>0&&!busy){Text("Назад")}
            TextButton(onClick={page++},enabled=!d.isNull("next_page")&&d.has("next_page")&&!busy){Text("Далее")}
        }
    }
    selected?.let{user->
        ScmDialog(onDismissRequest={selected=null},title={Text(user.str("name"))},text={
            Column(Modifier.heightIn(max=400.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                if(history==null)LinearProgressIndicator(Modifier.fillMaxWidth())
                history?.rows("rows")?.forEach{row->
                    Text("${localDateTime(row.str("at"))} · Сбор №${row.optInt("slot")} · ${if(row.str("kind")=="pass")"Пропуск" else "За Е: ${row.optLong("amount")} Е"}${if(row.optBoolean("returned"))" · Возврат" else ""}")
                }
                history?.let{h->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                    TextButton(onClick={loadHistory(user,historyPage-1)},enabled=historyPage>0&&!busy){Text("Назад")}
                    TextButton(onClick={loadHistory(user,historyPage+1)},enabled=h.has("next_page")&&!h.isNull("next_page")&&!busy){Text("Далее")}
                }}
            }
        },confirmButton={TextButton(onClick={selected=null}){Text("Закрыть")}})
    }
}
