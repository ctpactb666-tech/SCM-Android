package com.scm.party

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/** Same staff-facing E ledger as the Telegram bot, with bounded pages. */
@Composable internal fun GoldPointsList(token:String){
    var page by remember(token){mutableIntStateOf(0)}
    var data by remember(token){mutableStateOf<JSONObject?>(null)}
    var loading by remember(token){mutableStateOf(false)}
    var error by remember(token){mutableStateOf("")}
    var refresh by remember{mutableIntStateOf(0)}
    LaunchedEffect(token,page,refresh){
        data=null;error="";loading=true
        try{data=goldAction(token,"collections","points_list",json("page" to page))}
        catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}finally{loading=false}
    }
    ScmSection("Список Е-баллов","Баланс участников группы")
    ScmOutline({refresh++},Modifier.fillMaxWidth(),!loading){Text("Обновить")}
    if(loading)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(error.isNotBlank())ScmBanner(error,true)
    data?.let{result->
        Text("Участников с ненулевым балансом: ${result.optInt("total")}")
        if(result.rows("rows").isEmpty())Text("Нет записей")
        result.rows("rows").forEach{row->
            ScmCard(Modifier.fillMaxWidth()){Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween){
                Text("${row.optInt("rank")}. ${row.str("name")}",Modifier.weight(1f))
                Spacer(Modifier.width(8.dp));Text("${row.optLong("points")} Е",color=GoldLight)
            }}
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
            TextButton(onClick={page--},enabled=page>0&&!loading){Text("Назад")}
            Text("Страница ${page+1}",modifier=Modifier.padding(top=12.dp))
            TextButton(onClick={page++},enabled=result.optBoolean("has_more")&&!loading){Text("Далее")}
        }
    }
}
